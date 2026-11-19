# 库存/订单补偿与对账设计

## 1. 对账数据源

- 订单事实：`mallagent.order_info/order_item`；
- 库存事实：`mall_inventory.stock_sku/stock_flow/inventory_operation`；
- 消息事实：`mallagent.outbox_event`、`mall_inventory.inventory_inbox`。

禁止跨 schema JOIN；对账通过各服务查询或内部 API。

## 2. 订单创建意图恢复

`order_creation_intent`：

- 远程 Reserve 前写 `RESERVING`，含明细 JSON。
- 本地订单事务成功标记 `COMPLETED`。
- 本地失败标记 `ABORTED` 并尝试 Release。
- 每 5 秒扫描超过 60 秒的 RESERVING：
  - 订单已存在 -> COMPLETED；
  - 库存操作 RESERVED -> 调用 Release，标记 ABORTED；
  - 库存操作不存在 -> ABORTED；
  - 失败保留，下轮重试。

这解决“服务崩溃后留下孤立预留”，但不重新构造订单。

## 3. 订单库存状态对账

`InventoryStatusReconciler` 每 2 秒：

- `PENDING_CONFIRM` -> 查询库存 `ORDER` 操作；CONFIRMED 后回写订单 CONFIRMED。
- `PENDING_RELEASE` -> RELEASED 后回写订单 RELEASED。

支付/取消的立即同步确认是优化；对账是兜底。

## 4. 售后回补

- 售后/退款成功与 Outbox 同事务；回补失败保留 Outbox。
- 当前未增加公开 `COMPLETING` 状态；`restoreStatus` 仍按售后状态展示，属于已知观测缺口。
- 后续可通过 Outbox 状态/库存操作 `RESTORE` 查询补充管理端观测。

## 5. 长期异常

- Outbox 长期 PENDING/PUBLISHING 超过阈值告警；
- DLQ 消息查询/人工重放；
- 订单长期 PENDING_CONFIRM/PENDING_RELEASE 告警；
- 长期 RESERVING 意图告警；
- 修复不允许直接改库存数字；必须通过库存 Release/Confirm/Restore 业务操作，保留 operation_id 和流水。

## 6. 时间边界

定时扫描间隔不是严格最大完成时间。系统只保证：

- Outbox 未发布会持续重试（不静默丢弃）；
- 已发布消息由消费者幂等处理；
- 对账任务可重复执行、多实例租约/条件更新安全；
- 故障恢复后最终状态可收敛，具体时间受扫描间隔、重试退避和人工介入影响。
