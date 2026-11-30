# 订单/支付/取消/售后与库存 Saga 设计

> Phase 5 实现。交易、支付、售后仍位于 `mall-app`；库存独立为 `mall-inventory`。

## 1. 下单

1. 事务外读取地址（用户服务）和商品快照（商品服务）。
2. 事务外读取购物车已勾选预览；生成确定性订单号（userId + idempotencyKey）。
3. 写入 `order_creation_intent`（RESERVING，含明细 JSON）；这是持久化订单创建意图。
4. 调用库存 `Reserve`（TCC Try）；超时/失败 -> 意图 ABORTED，不创建订单。
5. 本地短事务：
   - 重新锁定购物车条目并与预览比对；
   - 写入订单、明细；
   - 清理已选购物车；
   - 订单 `inventory_status=RESERVED`；
   - 意图标记 COMPLETED。
6. 本地失败 -> 补偿 `Release`；失败补偿保留意图/预留，由对账释放。
7. 库存预留成功但调用方未收到响应：同一幂等键/订单号重试，库存操作状态机返回同一预留。

公开 API 保持原有同步创建订单：成功返回 201；库存失败返回 503；没有新增“处理中”状态。

## 2. 支付

- 支付本地事务锁定订单，写支付单、订单 PAID，`inventory_status=PENDING_CONFIRM`，并写 Outbox `INVENTORY_CONFIRM`。
- 事务提交后立即尝试一次同步库存确认；成功则订单 `CONFIRMED` 并标记 Outbox 已发布。
- 同步确认失败不把支付改成失败；Outbox/RabbitMQ 继续确认，订单保持可追踪的 PENDING_CONFIRM。
- 发货 SQL 要求 `status=PAID AND inventory_status=CONFIRMED`，库存未确认不能发货。
- 重复支付幂等返回，不重复确认。

## 3. 取消与超时

- 取消/超时在订单本地事务内标记 CANCELLED，`inventory_status=PENDING_RELEASE`，写 Outbox `INVENTORY_RELEASE`。
- 提交后立即尝试同步释放；失败保留 Outbox，订单仍关闭。
- 释放失败不把订单恢复成待支付；库存最终释放由 Outbox/对账完成。
- 支付与取消竞争仍由订单行锁和条件更新裁决；已取消订单不能支付。

## 4. 售后回补

- 退款记录、售后 COMPLETED 与 Outbox `INVENTORY_RESTORE` 在同一本地事务。
- 退款成功不因库存回补失败而回滚/伪造退款失败；回补失败保留 PENDING/Outbox。
- 售后单号作为回补业务键；重复执行不重复增加库存。
- 当前公开售后状态仍为 APPROVED/COMPLETED；未新增公开 COMPLETING 状态，避免破坏前端契约。回补补偿通过 Outbox/对账观察。

## 5. 失败与恢复

| 故障 | 行为 |
| --- | --- |
| 库存 Reserve 前不可用 | 503，无订单 |
| Reserve 成功、响应丢失 | 同一订单号重试 -> 同一预留 |
| 本地订单事务失败 | 同步 Release 补偿；失败由意图对账释放 |
| 支付确认失败 | 支付成功 + PENDING_CONFIRM + Outbox |
| 释放失败 | 订单关闭 + PENDING_RELEASE + Outbox |
| 回补失败 | 售后/退款完成 + Outbox |
| 进程宕机 | 意图/Outbox/订单状态持久化，重启继续 |

## 6. 未完成边界

- 订单本地事务内仍有地址/商品 Feign（已从 OrderService 创建事务中移出）；商品/地址查询在订单事务外，库存 Reserve 也在事务外。
- 未引入通用 Saga 框架；仅对库存命令使用业务状态机 + Outbox + 对账。
- `order_creation_intent` 只持久化订单明细，不持久化完整地址/商品展示快照；恢复策略是完成已有订单或释放孤立预留，不重新构造订单。
