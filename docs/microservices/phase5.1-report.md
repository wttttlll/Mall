# Phase 5.1 执行报告：核心交易可靠性与安全补强

> 日期：2026-11-19
> 分支：`feature/microservices`
> 基线：`e028e2c` / `phase5-complete-2026-11-19`
> 结论：Reserve 响应丢失、Publisher ACK 后宕机、Consumer 提交后 ACK 前宕机、库存网络隔离、售后回补待处理均已完成真实验证；pairwise HMAC 密钥隔离已落地；HTTP method/path/body 签名绑定仍为剩余项。

---

## 1. Phase 5 原有遗留风险

- Reserve 响应丢失、Publisher/Consumer 精确 kill 窗口未实测。
- 售后 COMPLETED 与库存回补状态未持久化查询。
- 服务间共享 HMAC 主密钥。
- test-scope 本地库存实现与真实远程链路边界需证明。
- 实际数据切换未执行。

## 2. 本次实际发现的问题

1. Reserve failpoint 初始通过 Feign 拦截器无法稳定识别路径，改为 `InventoryStockApiFeignAdapter` 显式传递测试 header。
2. 订单在库存 503/未知结果时立即 ABORT 意图，无法恢复响应丢失；改为未知结果保留 RESERVING，由对账释放/完成。
3. Outbox 只按 id/status 标记，租约过期后旧 Publisher 可能覆盖新执行者；新增 `lease_token` fencing。
4. Outbox 未开启 mandatory return；已开启并检查 returned。
5. 售后 COMPLETED 无持久化库存回补状态；新增 `inventory_status/error/retry/next_retry_at` 和内部查询 API。
6. 服务间共享主密钥；改为 caller→target pair secrets。

## 3. 实际修改及新增文件

- `mall-app/src/main/java/com/mallagent/client/InventoryStockApiFeignAdapter.java`：Reserve 测试 failpoint 一次性 header。
- `mall-inventory-service/.../InternalInventoryController`：post-commit 响应丢失 failpoint（仅环境开关）。
- `mall-trade/.../OrderService`：未知远程结果保留意图；确定性 orderNo；事务外预取。
- `mall-trade/.../OrderCreationIntent*`：意图状态、payload、等待恢复。
- `mall-app/.../OutboxPublisher`：mandatory、ACK 后 failpoint、lease token。
- `mall-app/.../OutboxInventoryEventRecorder`：outbox-only 测试模式、即时同步、售后状态。
- `mall-inventory-service/.../InventoryCommandConsumer`：提交后 ACK 前 failpoint。
- `mall-inventory-service/.../InventoryCommandService`：并发 Reserve、状态机、Inbox。
- `mall-app/.../AfterSaleRestoreReconciler`、`mall-aftersale/.../AfterSaleOrderMapper`、V19。
- `mall-common-security`：pairwise HMAC、nonce。
- `scripts/migration/phase5/`、Compose、脚本、文档。

## 4. Reserve 响应丢失验证

测试环境：Phase 5 专用库、测试 MQ 拓扑、独立 Redis DB。

结果：

```text
first request: 503
order rows: 0
intent: RESERVING
inventory operation: RESERVED
retry same key: 201
orders: 1
operations: 1 RESERVED
stock locked: +1 only
```

不重试时：2 秒 stale 阈值后 intent ABORTED、operation RELEASED、库存恢复；迟到重试 503，未重复占用。

## 5. Publisher 精确故障窗口验证

实际 failpoint：Publisher Confirm ACK 后、`markPublished` 前 `halt(99)`，容器重启。

结果：

- Outbox 故障后 PUBLISHING/租约保留；
- 重启后租约过期恢复 PENDING；
- 同一 Event ID 重新发布；
- Consumer 收到两次同 Event ID；库存只 CONFIRMED 一次；
- 最终 Outbox PUBLISHED、订单 CONFIRMED。

## 6. Consumer 精确故障窗口验证

failpoint：Inbox + 库存事务提交后、监听器 ACK 前 `halt(98)`。

结果：

- RabbitMQ 重投同 Event ID；
- Inbox 命中，库存/流水不再变化；
- 最终 operation CONFIRMED、库存只扣减一次；
- 消费者日志可见同一 eventId 两次。

## 7. 库存数据库独立故障验证

通过断开 inventory 容器网络模拟仅库存依赖不可达（同时覆盖 DB/Redis/MQ/Nacos）：

- 用户登录/商品列表 200；
- 下单 503，订单 0；
- 库存管理不可用，无伪造库存；
- 恢复网络后 inventory healthy，同幂等键下单 201。

未单独停止 MySQL（共享实例会同时影响其他服务）；已在故障报告中明确区分。

## 8. 售后回补状态及恢复机制

新增列：`inventory_status/error/retry_count/next_retry_at`。

真实流程：

```text
售后完成（库存服务断开）: HTTP 200, refund=1, status=COMPLETED, inventory_status=PENDING_RESTORE, Outbox PENDING
库存恢复: operation RESTORE -> RESTORED; reconciler 更新 inventory_status=RESTORED
重复补偿: 不重复增加库存
```

内部查询：`GET /internal/after-sales/{afterSaleNo}/inventory-status`（服务令牌），返回 operationId/状态/错误/重试/下次重试。

公开售后状态仍为 COMPLETED；未改变公开枚举。`restoreStatus` 现有语义保持，内部状态用于运维可观测。

## 9. 服务间密钥隔离方案

采用方案 A：按 caller→target pair 独立 HMAC 密钥。

- 不再有一个可签发所有身份的主密钥。
- 每服务只配置需要的 pair secrets；product 不能伪造 app→user。
- target、allowlist、exp、nonce 保留。
- nonce Redis `SET NX PX 5m`，重放 401；Redis 不可用 503。
- 单测验证 `product:user` 密钥无法签 `app:user`。
- 生产 Compose 使用 `.env` 注入 pair secrets；仓库只保留 `.env.example` 占位。
- 未实现 HTTP method/path/body 签名绑定；业务参数由库存 request hash + operationId 保护。这是明确剩余项。

## 10. 核心交易状态机复核结果

- 下单：无 Reserve 不写订单；订单落库后 inventory_status=RESERVED。
- 支付：订单行锁 + 状态条件更新；发货 SQL 要求 PAID+CONFIRMED。
- 取消/超时：条件更新 CANCELLED；迟到支付/确认不能恢复；释放失败保留 PENDING_RELEASE。
- 库存：非负、条件更新、operation 唯一、流水唯一；同一订单不重复释放/扣减。
- 售后：退款/售后唯一，回补 operation 唯一；退款金额沿用原约束。
- 已确认支付/退款不被库存故障覆盖。
- 订单创建意图与补偿任务使用 stale 阈值/状态/operation 查询，避免释放正常执行中的预留。

## 11. 生产运行依赖边界证据

生产 `mall-app` JAR 检查：

- 不包含 `mall-inventory` 实现 lib；
- 不包含 `module/inventory/controller|service|mapper` 业务类；
- 包含 `mall-api-inventory` 契约和 Feign Adapter；
- 包含旧 Flyway V10/V11（历史表结构/权限），但无本地库存运行时 Service/Mapper；
- 库存关键操作通过 Feign 或 RabbitMQ。

`mall-inventory` 只访问 `mall_inventory`；`mall-app` 无权访问 `mall_inventory`（1142）。

## 12. 后端和前端测试结果

```text
mall-common-security   7
mall-user              4
mall-user-service     13
mall-product-service  25
mall-inventory-service 13
mall-gateway           9
mall-app             135
合计                 206
Failures 0, Errors 0, Skipped 0
BUILD SUCCESS
```

前端：13/13，build 成功。

## 13. OpenAPI 对比结果

新增售后内部状态接口为 `/internal/**`，不进入公开 OpenAPI；合并 user/product/inventory/app 后仍 **66** 条公开路径，零差异。

## 14. 完整 E2E 结果

Phase 5.1 专用库 + 测试 MQ 队列完成注册、商品、库存、下单/Reserve、支付/Confirm、发货、收货、收藏、评价、售后/Restore、取消/Release、幂等重试；通过。

## 15. Docker Compose 验证结果

- backend/user/product/inventory/gateway/frontend/mysql/redis/rabbitmq/nacos 全部 healthy。
- inventory 无宿主端口，只挂载公钥。
- pair secrets 通过 Compose 环境注入。
- 标准 Compose 仍混合历史开发数据与演示数据；正式运行模式/迁移未切换。

## 16. 已知剩余风险

- HTTP method/path/body 签名绑定未实现。
- pair HMAC 仍是对称密钥，持有某 pair 的调用方可在该 pair 冒充 caller。
- Publisher 多实例精确竞争未做 kill 注入（lease_token 已实现）。
- Mandatory return 测试未构造 unroutable 消息。
- 库存 DB 单独故障受共享 MySQL 限制，用网络隔离替代。
- 实际数据迁移、K8s、售公开 COMPLETING 状态未做。
- 标准开发库已有测试数据；不清理。

## 17. Git 提交及回滚方案

最终提交/标签在验收后创建。回滚到 `phase5-complete-2026-11-19`；V19/V20 为新增列/表，保留数据，不删除历史标签。

## 18. Phase 6 交易服务拆分详细计划

1. 提取 `mall-trade-service`（cart/order/timeout），独立 `mall_trade` schema。
2. 迁移 `order_creation_intent`、Outbox publisher、库存状态对账到 trade。
3. 交易服务通过 Feign 调用 user/product/inventory；订单本地事务不持有远程调用。
4. 支付/售后按依赖顺序后续拆分；先 trade 再 payment/aftersale。
5. 交易 Outbox 事件 order.created/paid/cancelled/completed，消费幂等。
6. 数据迁移含未支付订单的锁定库存关系；回滚演练。
7. 真实 E2E、并发、故障注入、OpenAPI、Compose。
8. 不引入 XA/Seata；继续 Outbox + 幂等 + 对账。
