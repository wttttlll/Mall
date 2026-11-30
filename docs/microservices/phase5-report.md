# Phase 5 执行报告：库存服务与分布式交易一致性

> 阶段：Phase 5
> 日期：2026-11-19
> 分支：`feature/microservices`
> 结论：库存独立服务、stock 数据迁移演练、订单 Saga/意图、支付/取消/售后 Outbox、RabbitMQ 消费与故障恢复、专用库 E2E 已完成真实验证；实际开发数据切换和完整交易服务拆分未执行。

---

## 1. 原有库存相关事务边界分析

Phase 4 前，订单、支付、售后、库存共享本地事务：

| 流程 | 原事务边界 |
| --- | --- |
| 下单 | 订单占位、购物车行锁、商品查询、订单明细、库存 lock、清购物车 |
| 支付 | 订单行锁、库存 deduct、支付单、订单 PAID |
| 取消/超时 | 订单行锁、库存 release、订单 CANCELLED |
| 售后完成 | 售后行锁、退款、库存 restore、售后 COMPLETED |
| 管理端调整 | 库存条件更新 + 流水 |

拆分后保留的本地事务：

- 订单本地写入/购物车清理/意图完成；
- 支付单/订单状态/Outbox；
- 取消/超时订单状态/Outbox；
- 售后/退款/Outbox；
- 库存服务自身的 stock_sku/stock_flow/operation 事务。

失效的共享事务：商品/地址/库存不再加入订单本地事务。库存 Reserve 在订单事务前执行；支付/取消/售后的库存确认/释放/回补通过 Outbox + 最终一致。

---

## 2. 实际模块和运行架构

```text
Nginx -> Gateway -> mall-user / mall-product / mall-inventory / mall-app
```

- `mall-inventory-service` 独立启动，Nacos `mall-inventory`。
- `mall-app` 仍承载 cart/order/payment/aftersale/content。
- `mall-inventory` 复用原库存 Service/Mapper/Entity，不复制实现。
- `mall-app` 生产依赖不再包含 `mall-inventory`；仅测试 scope 保留本地库存实现用于原有交易回归。
- 库存管理端路由 `lb://mall-inventory`；商品/用户路由保持不变。

---

## 3. 库存数据库及账号隔离

`mall_inventory` schema：

- `stock_sku`、`stock_flow`（保留原字段/索引/流水语义）；
- `inventory_operation`（订单/售后操作状态、request hash）；
- `inventory_inbox`（消息 eventId 幂等）。

实测：

```text
mall_inventory -> mallagent.stock_sku       : ERROR 1142
mall_inventory -> mall_product.product_sku  : ERROR 1142
mallagent    -> mall_inventory.stock_sku    : ERROR 1142
mall_inventory -> mall_inventory.stock_sku  : OK
```

`mall-app` 不再有库存控制器/Mapper/Service（生产）；管理端库存由 inventory 提供。

---

## 4. 数据迁移与回滚结果

脚本：`scripts/migration/phase5/`。

隔离演练 `mall_inventory_rehearsal`：

```text
stock_sku    64 -> 64
stock_flow  110 -> 110
available_sum_diff 0
locked_sum_diff 0
lock_orders_missing_operation 0
operation_status_mismatch 0
flow_orphan 0
```

已锁定订单关系通过 `ORDER_LOCK` 流水重建 operation：RESERVED/CONFIRMED/RELEASED；已有售后回补重建 RESTORE/RESTORED。回滚演练修改 available 后反向复制，旧库副本读回变化。

**实际开发数据切换未执行**；标准 Compose 库存库仅含验证数据。

---

## 5. 库存状态机与业务不变量

见 [`inventory-state-machine.md`](inventory-state-machine.md)。

- RESERVED -> CONFIRMED / RELEASED；
- CONFIRMED 不能释放，RELEASED 不能确认；
- 空回滚阻止迟到 Reserve；
- 相同业务键不同参数 14004；
- 多 SKU 预留整体回滚；
- 可用/锁定非负；条件更新 + 唯一约束；
- 同一售后只回补一次。

---

## 6. Saga/TCC 使用边界

- Reserve 为同步 TCC Try；Confirm/Release/Restore 由支付/取消/售后本地事务写 Outbox，异步执行。
- 不使用通用 Saga/TCC 框架，不引入 XA/Seata。
- 订单创建意图持久化 + 库存操作状态 + Outbox + 对账共同保证可恢复。
- 未把所有交易改造成事件驱动；公开 API 保持同步下单/支付/取消/售后体验。

---

## 7. 订单、支付、取消、退款一致性方案

- 下单：事务外地址/商品/购物车预览，写意图，Reserve，短本地事务落单并锁购物车比对；失败 Release。
- 支付：本地支付/订单/Outbox，事务后立即尝试 Confirm；失败保留 PENDING_CONFIRM，发货要求 CONFIRMED。
- 取消/超时：本地取消/Outbox，立即 Release；失败保留 PENDING_RELEASE。
- 售后：退款/完成/Outbox；回补失败不回滚退款，保留补偿。
- 见 [`order-saga-design.md`](order-saga-design.md)。

---

## 8. 服务间认证加固

- Phase 3/4：RS256 用户 JWT、服务令牌 target 绑定、caller 白名单。
- Phase 5：内部服务令牌 nonce 单次使用（Redis 5 分钟），重放 401。
- 库存内部写接口使用 `mall-app -> mall-inventory` 服务身份；普通 JWT 不能调用；错误 target/caller 401。
- 仍使用共享 `MALL_INTERNAL_TOKEN_SECRET`；这是未完成项：服务持有共享密钥仍可能冒充白名单调用方。后续应改每调用方独立密钥/密钥 ID。
- 密钥只通过环境变量/Secret；日志不输出令牌。

---

## 9. RabbitMQ 实际拓扑及消息语义

见 [`reliable-message-design.md`](reliable-message-design.md)。

- Exchange `mallagent.inventory.exchange`；Queue `mallagent.inventory.command.queue`；DLX/DLQ。
- 事件：CONFIRM/RELEASE/RESTORE。
- 持久化队列/消息；Publisher Confirm；自动 ACK（监听成功返回后）；3 次重试后 DLQ。
- 至少一次；业务幂等；不宣称 exactly once。
- 测试使用独立 `mallagent.inventory.phase5test.*` 拓扑。

---

## 10. Outbox 发布、重试及恢复

- 业务状态 + outbox 同事务；
- 1 秒扫描；claim 条件更新 + 30 秒租约；多实例安全；
- Publisher Confirm ACK 后 PUBLISHED；
- 失败退避重试，不静默丢弃；
- 发布后标记失败允许重复发布；
- 实测：库存+RabbitMQ 同时停止，Outbox 进入 PUBLISHING/重试，恢复后 retry=2 发布成功。

---

## 11. 消费幂等及乱序处理

- `inventory_inbox(event_id unique)` 与业务操作同事务；
- 不同消息 ID 同业务操作由 operation 状态机幂等；
- Confirm 早于 Reserve 14004；Release 先到形成空回滚；已确认不能释放；
- 消费成功提交后 ACK；失败重试/DLQ；
- 单测覆盖重复消息、重复操作、乱序。

---

## 12. 补偿任务与对账机制

见 [`reconciliation-design.md`](reconciliation-design.md)。

- `OrderCreationIntent` 恢复 RESERVING：已完成/释放孤立预留；
- `InventoryStatusReconciler` 回写 PENDING_CONFIRM/PENDING_RELEASE；
- Outbox 租约恢复；
- 不直接改库存数字；修复保留 operation/流水。
- 定时间隔不是严格最大完成时间。

---

## 13. 原有测试迁移对应关系

- mall-app 原库存/订单/支付/售后/购物车测试保存在 mall-app，使用 test-scope 本地库存实现和真实库存状态机，保留原断言；生产不依赖库存实现。
- 新增 inventory-service 13 个测试：状态机 5、并发 1、内部 API 4、事件幂等 3。
- 商品/用户测试保持 25/13；gateway 9；security 6；mall-user 4。
- 跨模块事务断言改为：订单只创建一次、无负库存、失败无流水、意图/Outbox 可恢复；两个因分布式语义变化的断言已调整（售后回补失败不回滚退款；超时释放失败仍关闭订单）。

---

## 14. 后端及前端真实测试结果

```text
mall-common-security   6
mall-user              4
mall-user-service     13
mall-product-service  25
mall-inventory-service 13
mall-gateway           9
mall-app             135
合计                 205
Failures 0, Errors 0, Skipped 0
BUILD SUCCESS
```

前端：13/13 测试通过、`npm run build` 成功（1.32s）。

---

## 15. 并发库存验证结果

`InventoryConcurrencyIntegrationTest`：库存 100，150 个不同订单并发 Reserve 1。

结果：

- 成功 100，失败 50（库存不足）；
- 最终 available=0，locked=100；
- 无负库存，无重复/部分预留；
- 成功数与锁定库存守恒。

同一业务键并发 Reserve 由 operation 唯一键/等待返回同一预留；app 原有同 key 并发下单测试保留。

---

## 16. 完整端到端验证结果

专用库：`mallagent_phase5_e2e`、`mall_user_phase5_e2e`、`mall_product_phase5_e2e`、`mall_inventory_phase5_e2e`；测试 MQ 拓扑。

通过 Gateway 完成：注册/登录、商品、管理端库存、购物车、下单 Reserve、支付 Confirm、发货、收货、收藏、评价、售后 Restore、取消/超时 Release、重复下单/幂等重试。E2E PASS。

---

## 17. 故障注入矩阵及恢复证据

见 [`phase5-fault-injection-report.md`](phase5-fault-injection-report.md)。

已实测：库存不可用、库存+MQ 同时不可用、MQ 停止/恢复、重复/乱序消息、超时释放、售后回补失败、网关/应用重启、DB 账号越权、nonce 重放。未直接执行：精确响应丢失、消费者 ACK 前 kill、Publisher 标记前 kill、库存 DB 单独故障；已标记。

---

## 18. OpenAPI 兼容性

mall-user + mall-product + mall-inventory + mall-app 合并：

- 公开路径 66；
- added/removed/changed=0；
- 无重复路径，Schema 一致；
- inventory 4 条管理端路径从 app 迁出后，合并总数不变。

内部 `/internal/**` 不纳入公开 API。

---

## 19. Docker Compose 实际验证

新增 `inventory` 服务：

- 独立 `mall_inventory` 账号；
- Nacos 注册；
- 只挂载公钥；
- RabbitMQ 连接/队列；
- 无宿主端口；
- 健康检查；
- Gateway 依赖 inventory healthy。

Compose 组件：mysql、redis、rabbitmq、nacos、backend、user、product、inventory、gateway、frontend，全部 healthy。未执行 `docker compose down -v`。

---

## 20. 已知风险及未完成事项

| 风险 | 说明 |
| --- | --- |
| 实际用户/商品/库存数据未正式切换 | 按决定留到全部服务拆分后 |
| 标准开发库有联调数据 | 不删除；统一迁移时处理 |
| 共享 HMAC 密钥 | nonce/target/allowlist 已加；仍需每调用方独立密钥 |
| 售后回补状态观测 | 公开状态仍 COMPLETED，回补失败靠 Outbox/对账，未新增公开 COMPLETING |
| 订单意图恢复 | 只完成/释放孤立预留，不重建完整订单 |
| 商品 DB 故障 500 | Phase 4 遗留，统一异常治理 |
| K8s 未适配 | 未部署；Compose 已验证 |
| 库存 DB 单独故障未注入 | 受共享 MySQL 限制；已标记 |

---

## 21. Git 提交与回滚方案

最终提交/标签在验收后创建。回滚：

- 代码回 `phase4-complete-2026-11-18`。
- 部署：Gateway 库存路由回 `lb://mall-app`；停止 inventory；生产 mall-app 恢复库存依赖（仅回滚构建）。
- 数据：旧库 stock 表保留；必要时 `migrate-inventory.ps1 -Action Rollback`。
- Outbox/MQ：停止 publisher/consumer；保留数据供排查。

不自动 push，不删除历史。

---

## 22. Phase 6 交易服务拆分计划

1. 提取 `mall-trade-service`（cart + order + timeout），独立 `mall_trade` schema；保留订单快照。
2. 把 `order_creation_intent`、Outbox publisher、订单库存状态对账迁到 trade。
3. 交易服务通过 Feign 调用 user/product/inventory；订单本地事务不持有远程调用。
4. 保留支付/售后在 mall-app 或按依赖顺序拆分；先完成 trade 再 payment/aftersale。
5. 建立交易 Outbox 事件 `order.created/paid/cancelled/completed`，consumer 幂等。
6. 迁移动态订单/购物车数据，含锁定库存对应未支付订单；回滚演练。
7. 新增交易服务独立启动、DB 隔离、Gateway 路由、E2E、故障注入。
8. 不引入 XA/Seata；继续 Outbox + 业务幂等 + 对账。
