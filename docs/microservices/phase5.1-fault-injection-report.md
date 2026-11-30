# Phase 5.1 精确故障窗口与安全验证报告

> 环境：Phase 5 专用 Schema/Redis/RabbitMQ 测试拓扑；真实 RabbitMQ；Docker Compose。
> 原则：只记录实际执行结果；未执行项明确标注。

## 1. Reserve 成功但响应丢失

Failpoint：`X-Phase5-Failpoint: RESERVE_COMMIT_DROP`；库存服务在事务提交后抛异常；订单调用方收到 500 映射的 503。仅测试环境启用。

| 项 | 实测 |
| --- | --- |
| 库存 Reserve 提交 | `inventory_operation.status=RESERVED`，stock locked +1 |
| 调用方响应 | HTTP 503 |
| 订单 | 无订单行 |
| 意图 | `order_creation_intent.status=RESERVING` |
| 同幂等键立即重试 | 201；同一 orderNo；仅一条订单、一条 RESERVED operation；stock 只锁 1 次 |
| 不重试的孤立预留 | 2 秒后 reconciler 将 intent ABORTED、operation RELEASED，stock 恢复 |
| 迟到重试 | 503（operation RELEASED，拒绝防悬挂），无重复订单/库存 |

结论：响应丢失不会重复预留；重试使用相同 orderNo/operation；孤立预留可安全释放，不会误释放仍在正常创建中的订单（stale 阈值 + intent + operation 状态）。

## 2. Outbox Publisher ACK 后、标记前宕机

Failpoint：Publisher Confirm ACK 后 `Runtime.halt(99)`；marker 保证只触发一次；backend 容器自动重启。

| 项 | 实测 |
| --- | --- |
| 故障前 | 支付本地事务提交，Outbox PENDING，事件已发布 |
| 故障后 | Outbox 仍为 PUBLISHING/租约；backend 重启 |
| 租约恢复 | 30s 后恢复 PENDING；同一 Event ID 重新发布 |
| 消费 | 同一 eventId 被消费两次；库存 operation 只 CONFIRMED 一次 |
| 最终 | Outbox PUBLISHED；订单 CONFIRMED；库存只扣减一次 |

Mandatory return 已开启；unroutable 会记失败而不是 PUBLISHED。租约带 `lease_token`，旧执行者不能覆盖新执行者的发布/失败状态（代码与条件更新）。

## 3. Consumer 提交 DB 后、ACK 前宕机

Failpoint：`commandService.handleEvent` 成功返回后、监听器返回前 `halt(98)`。

| 项 | 实测 |
| --- | --- |
| 故障前 | Inbox + 库存操作 + 库存流水已在同一事务提交 |
| 故障后 | RabbitMQ 未 ACK，消息重新投递 |
| 重投 | 同一 eventId 消费两次日志；Inbox 命中，库存不再变化 |
| 最终 | 一条 operation、一条流水、库存只变更一次 |

## 4. 库存独立故障（网络/依赖隔离）

通过 `docker network disconnect mallagent_default mallagent-inventory` 模拟库存服务仅自身不可达（同时失去 DB/Redis/MQ/Nacos）。

| 项 | 实测 |
| --- | --- |
| 用户/商品 | 登录/商品 200 |
| 下单 | 503，无订单 |
| 库存管理 | 不可用（401/503，无伪造库存） |
| 恢复网络 | inventory healthy；同幂等键下单 201 |
| 不变量 | 无负库存、无重复扣减 |

未单独停止 MySQL，因为共享实例会同时影响其他服务；此测试验证库存应用边界，不等同“共享 MySQL 单库故障”。

## 5. 售后回补观测与恢复

- 完成售后时库存服务被断开：售后 200，退款记录 1 条，售后 COMPLETED，`inventory_status=PENDING_RESTORE`，Outbox PENDING。
- 恢复库存后：Outbox 发布，operation RESTORE；reconciler 将 `inventory_status=RESTORED`。
- 重复补偿不会重复增加库存；退款事实未被回滚。
- 内部查询：`GET /internal/after-sales/{afterSaleNo}/inventory-status`（服务令牌），返回状态、operationId、错误、重试/下次重试。

## 6. 未执行项

| 场景 | 原因 |
| --- | --- |
| 修改请求体/路径后签名失败 | 未实现 method/path/body 绑定 |
| Publisher 多实例并发精确竞争 | 已实现 lease_token 条件更新，未做多进程 kill 注入 |
| Mandatory return unroutable | 已开启 mandatory，未构造路由失败消息 |
| 库存 DB 单独不可用（不共享 MySQL） | 当前单实例共享 MySQL，无法只影响库存连接；已用网络隔离 |
| Redis nonce 不可用写接口 503 | 代码 fail closed，未在本次重复执行 |

## 7. 剩余风险

- HMAC pair secret 只能防跨 caller 伪造，不能把“持有某 pair 的调用方”限制为不可冒充；升级非对称服务签名是后续项。
- 未实现 HTTP body/path 签名绑定。
- 实际用户/商品/库存数据仍未正式切换。
- 标准 Compose 混合历史开发数据与演示数据，需运行模式区分。
