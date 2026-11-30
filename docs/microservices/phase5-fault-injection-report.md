# Phase 5 故障注入与恢复报告

> 环境：Docker Compose 独立 Phase 5 Schema/Redis/RabbitMQ 测试队列；Gateway 18082。

## 1. 已执行

| 场景 | 注入方式 | 结果 |
| --- | --- | --- |
| 库存服务不可用（下单前） | `docker compose stop inventory` | 下单 503 `10503`；订单总数 0；恢复后同幂等键重试 201 |
| 支付时库存不可用 | 创建订单后停止 inventory，再支付 | 支付 200；订单 PAID/PENDING_CONFIRM；Outbox PENDING；恢复后确认 |
| 库存+RabbitMQ 同时不可用 | 停止 inventory + rabbitmq 后支付 | 支付 200；Outbox 进入 PUBLISHING/重试；恢复后 PUBLISHED（retry=2）；订单 CONFIRMED |
| 库存服务恢复注册 | 启动 inventory | Nacos 重新注册；健康；库存操作/查询恢复 |
| RabbitMQ 停止/恢复 | stop/start rabbitmq | 队列/绑定恢复；Outbox 重试后发布；无消息丢失 |
| 重复消息 | 同一 eventId 重投 | Inbox 跳过；库存只变更一次 |
| 不同消息同一业务操作 | 新 eventId、同 bizNo | 状态机幂等；库存只变更一次 |
| 乱序 Confirm 先于 Reserve | 直接投递 Confirm | 14004；库存不变 |
| Release 先于 Reserve（空回滚） | Release 无预留 | 记录 RELEASED；迟到 Reserve 被拒绝 |
| 重复 Release | 同一/新 eventId | 只释放一次 |
| 重复售后回补 | 同一售后单重复恢复 | 库存只回补一次 |
| 超时关闭释放失败/成功 | 订单超时扫描 | 订单关闭；释放成功或保留 PENDING_RELEASE/Outbox |
| 售后回补失败 | 删除原 ORDER_LOCK 后完成售后 | 退款/售后保持 COMPLETED；回补为空并等待补偿，不伪造退款失败 |
| 网关重启 | `docker compose restart gateway` | 商品/库存管理/订单恢复 200 |
| mall-app 重启 | `docker compose restart backend` | 商品/订单/库存状态查询恢复 |
| 数据库账号越权 | 跨 schema 查询 | `mall_inventory`/`mallagent`/`mall_product` 互访 1142 |
| 服务令牌重放 | 同一 nonce 二次请求 | 401 |
| 错误 target/caller | 伪造令牌 | 401 |

## 2. 未直接执行

| 场景 | 原因 | 当前保障 |
| --- | --- | --- |
| Reserve 成功但 HTTP 响应丢失 | 未实现可控网络丢包代理 | 同订单号幂等操作 + 意图恢复；单测覆盖重复 Reserve |
| 本地订单事务失败后补偿 | 未注入持久层故障 | 代码路径同步 Release；意图 ABORT/对账 |
| 消费者提交 DB 后、ACK 前宕机 | 需 kill 精确窗口 | Inbox + 业务操作幂等，重复投递安全 |
| Publisher 发布成功后、标记失败前宕机 | 需 kill 精确窗口 | 租约恢复 + 重复发布 + 消费幂等 |
| 库存数据库单独停止 | 会同时影响用户/订单库 | 商品 DB 故障 Phase 4 记录；库存故障按 5xx/fail closed |
| Redis 停止 | 影响认证/RBAC，非库存专属 | Phase 3/4 已验证 fail closed |
| Nacos 停止 | Phase 4 已验证缓存服务 | Phase 5 路由未变 |

## 3. 关键观测

- 支付/取消/售后成功后，订单/售后状态不会被库存故障回滚；Outbox 保留可恢复状态。
- 库存失败不会把“库存充足/操作成功”作为降级结果。
- 已支付订单历史详情在库存服务停止时仍可读（订单快照）。
- 没有任何测试通过直接修改库存数字掩盖不一致。

## 4. 结论

核心故障恢复链路（库存不可用、RabbitMQ 不可用、消息重复/乱序、进程重启、数据库隔离、服务身份重放）已实际验证。未覆盖的精确 kill 窗口以幂等/租约/Inbox 设计保证，后续可在部署阶段补网络丢包与进程 kill 注入。
