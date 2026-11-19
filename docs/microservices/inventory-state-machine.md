# 库存状态机与业务不变量

> Phase 5 实现说明。库存服务：`mall-inventory-service`；schema：`mall_inventory`。

## 1. 状态

订单库存操作：

```text
(无操作)
  -> RESERVED（Reserve/Try 成功）
  -> CONFIRMED（支付确认扣减）
  -> RELEASED（取消/超时释放）
```

- `RESERVED` 可转 `CONFIRMED` 或 `RELEASED`。
- `CONFIRMED` 不能再释放；`RELEASED` 不能再确认。
- `RELEASED` 后迟到的 Reserve 被拒绝（防悬挂）。
- 从未 Reserve 的 Release 形成“空回滚”`RELEASED`，阻止后续迟到 Reserve。

售后回补：

```text
(无操作) -> RESTORED（售后完成回补）
```

## 2. 表

| 表 | 作用 |
| --- | --- |
| `stock_sku` | 可用/锁定库存，条件更新 |
| `stock_flow` | 不可变库存流水，保留原语义 |
| `inventory_operation` | 订单/售后操作状态、request hash、operation_id |
| `inventory_inbox` | 消息事件 ID 幂等 |

`inventory_operation` 唯一键 `(operation_type, biz_no)`；`operation_id` 稳定返回。

## 3. 幂等与冲突

- 业务操作标识：订单号 + 操作类型；售后单号 + `RESTORE`。
- `request_hash = SHA-256(bizNo|sku:qty,...)`，回补额外包含原订单号。
- 相同业务键、相同 hash：
  - 相同状态 -> 幂等返回；
  - 冲突状态 -> 14004。
- 相同业务键、不同 SKU/数量 -> 14004，不误判成功。
- 消息 ID 与业务操作 ID 分离：不同消息可指向同一操作；操作状态机保证只变更一次。

## 4. 原子性与不变量

- `stock_sku` 条件更新 + CHECK 约束：可用/锁定不能为负。
- 多 SKU 预留在同一数据库事务内完成；任一 SKU 不足则整体回滚，无部分预留。
- `stock_flow` 唯一键保证同一订单/SKU/操作类型只有一条流水。
- Confirm 与 Release 共用订单锁流水行作为互斥点。
- 售后回补只允许在存在 ORDER_DEDUCT 的前提下进行；同一售后单只回补一次。
- 管理端调整与库存预留使用不同的幂等键和流水类型。

## 5. 接口

内部（Gateway 不暴露）：

- `POST /internal/inventory/reservations`
- `POST /internal/inventory/confirmations`
- `POST /internal/inventory/releases`
- `POST /internal/inventory/restorations`
- `GET /internal/inventory/operations/{type}/{bizNo}`
- `POST /internal/inventory/stocks/batch`
- `GET /internal/inventory/stocks/{skuId}`

管理端：`/api/v1/admin/inventory/**` -> `lb://mall-inventory`。

## 6. 已知边界

- 未引入 Redis 预扣减；库存权威仍在 MySQL。
- 消息至少一次；重复由操作状态机和 Inbox 处理，不宣称端到端 exactly once。
- 未来增加内部写接口时必须继续使用稳定业务操作 ID、request hash 和 nonce 防重放。
