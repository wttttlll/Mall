# 库存可靠消息与 Transactional Outbox

## 1. 拓扑

```text
exchange:    mallagent.inventory.exchange (direct, durable)
routing:     inventory.command
queue:       mallagent.inventory.command.queue
dlx:         mallagent.inventory.dlx
dlq:         mallagent.inventory.command.dlq
```

Phase 5 只承载库存命令：`INVENTORY_CONFIRM` / `INVENTORY_RELEASE` / `INVENTORY_RESTORE`。Reserve 是同步 TCC Try，不走消息。

测试环境使用独立名称（如 `mallagent.inventory.phase5test.*`），通过 `INVENTORY_MQ_*` 注入；Docker Compose 测试队列与默认队列隔离。

## 2. 事件

`InventoryCommandEvent`：

- `eventId`：消息幂等 ID；
- `eventType`；
- `bizNo`：库存业务操作 ID（订单号/售后单号）；
- `refBizNo`：回补原订单号；
- `items`：SKU/数量；
- `traceId`、`occurredAt`、`version`。

`eventId` 与 `bizNo` 分离：不同消息可对应同一业务操作，库存状态机按业务操作幂等。

## 3. Outbox

表 `outbox_event`：

- 业务状态变更与 Outbox 插入在同一本地事务。
- `event_id` 唯一；状态 PENDING/PUBLISHING/PUBLISHED。
- Publisher 每 1 秒领取到期 PENDING（`claim` 条件更新 + 30 秒租约）。
- 多实例：只有 claim 成功的实例发布；租约过期的 PUBLISHING 恢复为 PENDING。
- RabbitMQ Publisher Confirm ACK 后才标记 PUBLISHED；NACK/超时记录错误、递增 retry_count、指数退避（上限 300 秒）。
- 永久失败不静默丢弃，保持 PENDING 可查询；DLQ 由消费者失败产生。
- 发布成功但标记失败：消息可能重复，消费者按 eventId/业务操作幂等。

## 4. 消费

- `InventoryCommandConsumer` 使用 durable queue、手动/自动等价确认：监听方法成功返回后容器 ACK。
- 消费业务事务提交成功后才返回；异常按 3 次退避重试，仍失败进入 DLQ。
- `inventory_inbox(event_id unique)` 与库存操作同事务；重复消息跳过。
- 操作状态机处理不同消息 ID 的同一业务操作。
- 乱序：Confirm 早于 Reserve 被拒绝；Release 先到形成空回滚，后续 Reserve 被拒绝；已确认订单不能释放。
- 不依赖消息顺序，不宣称 exactly once；语义为至少一次 + 业务幂等 + 可恢复最终一致。

## 5. 运维

- 查询：`outbox_event` 按 status/next_retry_at；`inventory_inbox` 按 event_id；DLQ 可人工重放。
- 不在数据库事务/行锁内等待 RabbitMQ 网络确认：Outbox 发布在独立调度事务后执行。
- 消息保存策略：Outbox 永久保留（学习项目）；后续可归档 PUBLISHED 90 天。
