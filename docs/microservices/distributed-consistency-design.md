# 分布式一致性设计

> Phase 5 实施状态（2026-11-19）：库存已独立为 `mall-inventory`；Reserve 为同步 TCC Try，Confirm/Release/Restore 由 mall-app 本地事务写 Transactional Outbox，经 RabbitMQ 至少一次投递，库存 Inbox + 操作状态机幂等；订单创建意图、库存状态对账、Outbox 租约恢复已实现。详见 `phase5-report.md`、`order-saga-design.md`、`reliable-message-design.md`、`reconciliation-design.md`。

# 分布式事务与一致性方案

> 适用范围：微服务拆分后订单、库存、支付、售后、购物车、评价/收藏的跨服务一致性。
> 前置文档：[`target-architecture.md`](target-architecture.md)、[`database-split-design.md`](database-split-design.md)。
> 核心结论：不引入 XA/Seata；采用 **本地事务 + Saga/TCC + 幂等键 + 事务性 Outbox + 对账**。

---

## 0. 原则

1. **服务内强一致，服务间最终一致**：单个服务内的多表写仍用本地事务；跨服务不追求 ACID。
2. **正向流程同步，补偿异步**：用户等待的关键步骤同步执行；失败/超时由重试与对账兜底。
3. **幂等是底线**：所有跨服务写接口必须有业务唯一键或 `eventId`，落数据库唯一约束；Redis 只做辅助。
4. **状态机驱动**：用条件更新 `WHERE 旧状态` 推进状态，影响行数为 0 视为冲突；不用“先查后改”。
5. **不跨服务持有数据库行锁**：拆分后原来的行锁互斥改为“状态条件更新 + 唯一约束”。
6. **不把 MQ 当事务**：需要发消息时用 Outbox，事务内只写本地表；发布器异步发送。
7. **可观测、可补偿、可对账**：每个 Saga 有状态、重试次数、最后错误、对账任务和告警指标。

---

## 1. 一致性级别定义

| 级别 | 场景 | 保证 |
| --- | --- | --- |
| L0 本地强一致 | 服务内多表写（商品、订单明细、库存流水、支付单、售后单） | 本地事务 ACID |
| L1 同步最终一致 | 下单锁库存、支付扣库存、取消释放、售后退款/回补 | 接口返回前完成；失败则补偿/重试 |
| L2 异步最终一致 | 订单事件、通知、缓存失效、统计 | Outbox + MQ + 消费幂等；允许延迟 |
| L3 对账修复 | 卡单、悬挂、部分成功 | 定时对账 + 人工/自动修复 |

---

## 2. 现有事务到新方案的映射

| 现有场景 | 现有事务 | 拆分后方案 | 新状态/字段 |
| --- | --- | --- | --- |
| 下单 | 订单 + 明细 + 库存锁 + 清购物车 | 订单本地事务 + 库存 TCC Try + 确认事务 | `order_info.stock_state`：`RESERVING → RESERVED` |
| 取消 | 订单锁 + 库存释放 + 状态 | 条件更新 `CANCELLING` + 库存 release + `CANCELLED` | `stock_state`：`RELEASING → RELEASED` |
| 超时取消 | 同上 | 同取消；扫描 `pay_deadline` | 同上 |
| 支付 | 订单锁 + 库存扣减 + 支付单 + 订单状态 | 订单 `beginPay` + 库存 deduct + 支付单 + `markPaid` | `pay_state`：`PAYING → PAID` |
| 售后完成 | 售后 + 退款 + 回补 + 完成 | 售后 `COMPLETING` + 退款 + 回补 + `COMPLETED` | `refund_state`、`restore_state` |
| 购物车添加 | 幂等表 + 购物车 | 交易服务本地事务（不变） | 无 |
| 评价 | 订单读 + 评价写 | 订单 Feign 校验 + 内容服务本地写 | 无 |
| 收藏 | 商品读 + 收藏写 | 商品 Feign 校验 + 内容服务本地写 | 无 |
| 管理端库存调整 | 库存本地事务 | 不变（库存服务内） | 无 |
| 商品缓存失效 | 本地事务提交后删除 | 不变（商品服务内） | 无 |

---

### 2.1 Saga/TCC 使用边界

不是所有链路都套 Saga/TCC。只有**跨服务写操作且需要补偿**的链路才使用：

| 链路 | 是否需要 Saga/TCC | 机制 | 说明 |
| --- | --- | --- | --- |
| 下单锁库存 | 是 | TCC 的 Try（库存 lock） | 订单本地事务 + 远程库存预留 |
| 取消/超时释放 | 是（轻量） | 条件更新 + 幂等 release | 失败重试/对账 |
| 支付扣库存 | 是 | 编排 Saga | beginPay → deduct → payment → markPaid |
| 售后完成 | 是 | 编排 Saga | COMPLETING → refund → restore → COMPLETED |
| 购物车增删改查 | 否 | trade 本地事务 | 不跨服务写 |
| 收藏/评价 | 否 | 只读 Feign + 本地事务 | 无跨服务写 |
| 商品/库存管理端写 | 否 | 单服务本地事务 | 只读 Feign 补展示 |
| 商品上下架通知 | 否 | Outbox + MQ | 异步，不影响主流程 |
| 缓存失效 | 否 | 本地提交后删除 | 不跨服务 |

**规则**：

- 读操作直接 Feign，不要为了“统一”套 Saga。
- 单服务本地多表写继续用 `@Transactional`。
- 跨服务写必须有幂等键、状态机、补偿、对账。
- TCC 只用于库存预留；订单/支付/售后使用编排 Saga，不引入 Seata TCC。

---

## 3. 订单创建 Saga

### 3.1 为什么选 TCC 而不是“先建订单再锁库存”

- 库存 `lock` 本身已经是“资源预留”（Try），`deduct` 是 Confirm，`release` 是 Cancel；天然适合 TCC。
- 先锁库存再建订单，如果订单创建失败，需要补偿释放；如果先建订单再锁库存，订单会短暂存在但无库存，需要隐藏。
- 需要一条**本地 Saga 记录**用于崩溃恢复：订单行就是这条记录。因此采用“插入订单（RESERVING）→ 远程锁库存 → 本地确认（RESERVED + 清购物车）”。

### 3.2 状态

`order_info`：

| 字段 | 值 | 含义 |
| --- | --- | --- |
| `status` | `PENDING_PAYMENT` | 用户可见状态；仅在 `stock_state=RESERVED` 后对用户可见 |
| `stock_state` | `NONE` | 初始 |
| | `RESERVING` | 订单已落库，等待库存锁定 |
| | `RESERVED` | 库存已锁定，订单可用 |
| | `DEDUCTED` | 支付成功，库存已扣减 |
| | `RELEASING` | 正在释放库存 |
| | `RELEASED` | 库存已释放（取消完成） |
| | `FAILED` | 库存锁定失败/补偿失败，需对账 |
| `pay_state` | `NONE` | 未发起支付 |

### 3.3 正向流程

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant T as mall-trade
    participant P as mall-product
    participant I as mall-inventory
    participant R as Redis(可选)

    U->>T: POST /api/v1/orders (Idempotency-Key)
    T->>T: 校验幂等键；查已有订单
    T->>R: 可选：SET NX PX 获取用户结算锁
    T->>T: 读取购物车已选条目（本地只读）
    T->>P: 批量查询 SKU 快照/价格/可购买
    T->>T: 本地事务 A：插入 order_info(RESERVING) + order_item + 快照
    T->>I: POST /internal/stocks/lock (orderNo, items)
    I-->>T: 锁定成功 / 库存不足
    alt 锁定成功
        T->>T: 本地事务 B：stock_state=RESERVED, status=PENDING_PAYMENT, 删除已选购物车
        T-->>U: 订单详情
    else 库存不足/失败
        T->>T: 本地事务 B'：stock_state=FAILED, status=CANCELLED（购物车保留）
        T-->>U: 409 库存不足
    end
    T->>R: 释放结算锁
```

### 3.4 关键细节

- **幂等**：`UNIQUE(user_id, idempotency_key)`；重复请求返回同一订单。若订单处于 `RESERVING`，返回 409 `ORDER_OPERATION_CONFLICT` 或等待短时间；推荐返回“处理中”错误码，客户端用同一 Key 重试。
- **购物车归属**：购物车在交易服务内，插入订单和清购物车仍是本地事务；但“插入订单”和“清购物车”分在两个本地事务（A/B），中间隔着远程库存调用，避免事务内 HTTP。
- **购物车行锁**：事务 A 可以 `SELECT ... FOR UPDATE` 读取已选条目并插入订单，但锁在 A 提交后释放；两个不同幂等键的并发下单可能都读到同一批条目。解决：
  - 推荐：Redis 用户结算锁 `mallagent:trade:checkout:{userId}`（`SET NX PX 30000`），锁住整个 Saga；失败释放，TTL 兜底。
  - 备选：`cart_item` 增加 `checkout_token`/`checkout_at`，事务 A 占用条目，事务 B 清除；其他请求排除未过期占用。
  - 现有单体的购物车行锁语义保留在事务 A 内，但不能覆盖远程调用期间；Redis 锁是必要的补充。
- **价格快照**：商品价格在事务 A 之前读取；如果价格在读取后变化，订单使用读取时价格。与现有“下单事务内重读价格”相比，存在毫秒级窗口差异；可接受，需在文档/测试中说明。若要更强，商品服务提供带 TTL 的报价单，订单携带 `quoteId`。
- **库存不足**：库存服务返回明确错误码（`14002/14003`）；交易服务把订单置 `CANCELLED`，购物车保留，用户可修改后重试。
- **可见性**：订单列表/详情必须过滤 `stock_state=RESERVING` 的订单（或使用内部 `CREATING` 状态），不能依赖前端过滤；否则用户会看到“无库存的待支付订单”。
- **超时**：Feign 读超时 3s；超时后订单停在 `RESERVING`，由对账任务处理（查询库存状态：已锁则确认，未锁则取消）。

### 3.5 崩溃恢复

`OrderSagaReconciler` 定时扫描：

```sql
SELECT order_no FROM order_info
WHERE stock_state = 'RESERVING'
  AND updated_at < NOW() - INTERVAL 2 MINUTE
ORDER BY id LIMIT 100;
```

对每笔订单：

1. 查询库存服务 `GET /internal/stocks/orders/{orderNo}`：
   - 已锁定且明细一致 → 执行事务 B（确认）。
   - 未锁定 → 执行事务 B'（取消）。
   - 部分锁定/不一致 → 标记 `FAILED`，告警，人工处理。
2. 重试有上限（如 10 次），超过后告警。

---

## 4. 取消与超时 Saga

### 4.1 状态

`order_info`：

| 字段 | 值 |
| --- | --- |
| `status` | `PENDING_PAYMENT`、`CANCELLED` |
| `stock_state` | `RESERVED → RELEASING → RELEASED` |
| `pay_state` | `NONE`（取消只允许未支付） |

### 4.2 流程

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户/定时任务
    participant T as mall-trade
    participant I as mall-inventory

    U->>T: POST /orders/{orderNo}/cancel
    T->>T: 条件更新 status=PENDING_PAYMENT AND pay_state=NONE
    Note over T: 成功 → stock_state=RELEASING；失败 → 409
    T->>I: POST /internal/stocks/release (orderNo, items)
    I-->>T: 释放成功 / 已释放（幂等）
    T->>T: 条件更新 stock_state=RELEASED, status=CANCELLED
    T-->>U: 订单详情
```

### 4.3 支付/取消竞态

支付与取消不再共享订单行锁，改为条件更新：

```sql
-- 支付开始（必须同时满足库存已就绪）
UPDATE order_info
SET pay_state = 'PAYING', updated_at = NOW(3)
WHERE order_no = ?
  AND status = 'PENDING_PAYMENT'
  AND pay_state = 'NONE'
  AND stock_state = 'RESERVED'
  AND pay_deadline > NOW(3);

-- 取消开始（必须同时满足库存已就绪）
UPDATE order_info
SET stock_state = 'RELEASING', updated_at = NOW(3)
WHERE order_no = ?
  AND status = 'PENDING_PAYMENT'
  AND pay_state = 'NONE'
  AND stock_state = 'RESERVED';
```

两条更新互斥：只有一条影响行数为 1。

- 支付先成功：`pay_state=PAYING`，取消更新影响 0 行，返回 409“订单支付中/已支付”。
- 取消先成功：`stock_state=RELEASING`，支付更新影响 0 行，返回 409“订单已取消/取消中”。
- 超时任务只扫描 `status=PENDING_PAYMENT AND pay_state=NONE AND stock_state=RESERVED AND pay_deadline <= NOW()`；不会抢走 `PAYING` 订单，也不会抢 `RESERVING` 订单（由订单 Saga 对账处理）。
- `markPaid` 成功时同时把 `stock_state` 置为 `DEDUCTED`（或由支付服务在扣减成功后调用 `markStockDeducted`）；若该更新失败，订单停在 `PAYING`，由支付对账根据库存实际状态补齐。

### 4.4 失败处理

- 库存释放失败/超时：订单停在 `RELEASING`；对账任务重试 release（幂等）。
- 库存返回“已扣减”而不是“已锁定”：说明支付已扣减但订单未标记；转支付对账，不强行取消。
- 释放成功但本地更新失败：重试本地更新；库存已释放，重复 release 幂等。

### 4.5 超时任务

- 使用 `pay_deadline` 列（创建时固化），不再依赖各服务配置计算。
- 每单独立事务；多实例通过条件更新保证只有一个执行取消。
- 单笔失败不影响同批其他订单。
- 扫描索引：`(status, pay_state, pay_deadline)`。

---

## 5. 支付 Saga

### 5.1 状态

`payment_order.status`：`PENDING → SUCCESS`，失败 `FAILED`，关闭 `CLOSED`。

`order_info.pay_state`：`NONE → PAYING → PAID`；失败回 `NONE` 或 `FAILED`；关闭 `CLOSED`。

### 5.2 正向流程

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant PAY as mall-payment
    participant T as mall-trade
    participant I as mall-inventory
    participant DB as mall_payment

    U->>PAY: POST /api/v1/payments/orders/{orderNo}/pay
    PAY->>DB: 本地事务：插入/读取 payment_order(PENDING)
    PAY->>T: POST /internal/orders/{orderNo}/begin-pay
    T->>T: 条件更新 PENDING_PAYMENT + pay_state=NONE + 未过期 → PAYING
    T-->>PAY: OrderPaymentView(items, amount, payDeadline)
    PAY->>I: POST /internal/stocks/deduct (orderNo, items)
    I-->>PAY: 扣减成功/幂等
    PAY->>DB: 更新 payment_order=SUCCESS, paid_at=now
    PAY->>T: POST /internal/orders/{orderNo}/mark-paid
    T->>T: 条件更新 pay_state=PAYING → PAID, status=PAID, stock_state=DEDUCTED
    PAY-->>U: 支付成功
```

### 5.3 失败与补偿

| 失败点 | 处理 |
| --- | --- |
| `beginPay` 失败（已取消/已支付/过期） | 支付单置 `FAILED`/`CLOSED`；返回 409 对应错误码 |
| 库存扣减失败 | 调用 `failPay` 把 `PAYING → NONE`（订单仍待支付）；支付单 `FAILED`；返回库存错误 |
| 库存扣减超时 | 重试 deduct（幂等）；若仍未知，查询库存订单状态 |
| 支付单更新失败 | 订单停在 `PAYING`；对账任务重试/补单 |
| `markPaid` 失败 | 订单停在 `PAYING`；对账任务重试 `markPaid`（幂等）；超过阈值告警 |
| `markPaid` 超时但已提交 | 重试 `markPaid` 返回幂等成功 |
| 用户重复支付 | `UNIQUE(order_no)` + 订单 `pay_state=PAID` 幂等返回已有支付单 |

### 5.4 关键约束

- 支付金额只来自订单服务返回的 `OrderPaymentView.totalAmount`，不接受客户端金额。
- `beginPay` 必须在订单服务本地事务内完成条件更新，并返回完整明细；支付服务不再直接读订单表。
- 库存 `deduct` 必须携带订单全部 SKU 与原始锁定数量；库存服务校验完整匹配。
- 支付单先 `PENDING` 后 `SUCCESS`，避免“支付成功但无记录”。
- 同一订单重复支付：已有 `SUCCESS` 直接幂等返回；已有 `FAILED/CLOSED` 且订单仍可支付时，复用该行重置为 `PENDING`，不得插入第二条 `payment_order`（`UNIQUE(order_no)` 是最终防线）。
- 若业务要求“支付失败必须恢复库存”，在 `markPaid` 永久失败时调用库存 `reverse-deduct`（新增操作）；否则订单保持 `PAYING`，由对账人工处理。本项目模拟支付默认认为 `markPaid` 可重试成功。

### 5.5 支付超时

- 支付服务不负责订单超时取消；订单服务超时任务只处理 `pay_state=NONE`。
- 对 `PAYING` 超过阈值（如 5 分钟）的订单，支付对账任务查询 `payment_order`：
  - `SUCCESS` → 重试 `markPaid`。
  - `FAILED`/不存在 → 调用 `failPay` 回 `NONE`，订单可被超时任务取消。
- 这避免了“支付中”订单永久卡住。

### 5.6 迟到支付

未来接入真实支付渠道后，可能出现“订单已取消/超时，但支付渠道成功”：

1. **不得**把订单从 `CANCELLED` 改回 `PAID`。
2. 支付服务记录成功支付 + 创建 `payment_refund`，原因标记 `LATE_PAYMENT`，金额等于支付金额。
3. 订单保持 `CANCELLED`，库存保持已释放；退款完成后通知用户。
4. 若退款失败，进入 `LATE_PAYMENT_REFUND_PENDING` 对账队列，告警并重试；不得重新占用库存或恢复订单。
5. 该规则同时适用于“取消与支付并发但支付渠道先成功、系统后收到回调”的场景。

---

## 6. 售后完成 Saga

### 6.1 状态

`after_sale_order.status`：`APPLIED → APPROVED → COMPLETING → COMPLETED`；`APPLIED → REJECTED`；异常 `FAILED`。

新增字段：

- `refund_state`：`NONE → PENDING → SUCCESS/FAILED`
- `restore_state`：`NONE → PENDING → SUCCESS/FAILED`
- `retry_count`、`last_error`

`active_order_no` 生成列包含 `COMPLETING` 和 `FAILED`，保证一个订单最多一个有效售后；只有 `REJECTED` 释放订单号，允许重新申请。这样即使“退款成功但回补失败”进入 `FAILED`，用户也不能再次申请造成重复退款。

### 6.2 流程

```mermaid
sequenceDiagram
    autonumber
    participant A as 管理员
    participant AS as mall-aftersale
    participant PAY as mall-payment
    participant I as mall-inventory
    participant T as mall-trade

    A->>AS: POST /admin/after-sales/{no}/complete
    AS->>AS: 条件更新 APPROVED → COMPLETING
    AS->>PAY: POST /internal/refunds (afterSaleNo, orderNo, amount)
    PAY->>PAY: 本地事务：锁支付单 + 写退款单（UNIQUE afterSaleNo/orderNo）
    PAY-->>AS: RefundResult
    AS->>AS: refund_state=SUCCESS
    AS->>I: POST /internal/stocks/restore (afterSaleNo, refOrderNo, items)
    I-->>AS: 回补成功/幂等
    AS->>AS: restore_state=SUCCESS
    AS->>AS: 条件更新 COMPLETING → COMPLETED
    AS-->>A: 售后详情
```

### 6.3 失败处理

| 失败点 | 处理 |
| --- | --- |
| 订单未完成/不属于用户 | 拒绝，保持 `APPROVED` 或转 `FAILED` |
| 退款失败（不可退/金额不符） | 退款单不写；售后保持 `COMPLETING`，重试；超过阈值 `FAILED` + 告警 |
| 退款成功、回补失败 | 售后保持 `COMPLETING`；重试 restore（`afterSaleNo` 幂等）；告警 |
| 回补成功、本地完成更新失败 | 重试本地更新；restore 幂等 |
| 重复完成请求 | 售后已 `COMPLETED` 幂等返回；`refund`/`restore` 均幂等 |
| 另一个售后单试图退款同一订单 | 退款表 `UNIQUE(order_no)` 拒绝；售后申请阶段 `active_order_no` 已阻止 |

### 6.4 为什么退款先于回补

- 退款是资金动作，优先保证用户收到退款；回补失败只会导致可售库存偏少（保守），不会超卖。
- 回补先于退款则可能出现“库存已增加、退款失败”，需要撤销库存，复杂度更高。
- 若业务要求“确认收到退货后才退款”，当前 `complete` 语义已经表示“确认收到退货”，顺序仍是退款→回补；可在退款前增加“验货”步骤（未来）。

### 6.5 售后申请/审核

- 申请：Feign 查询订单（必须 `COMPLETED` 且属于当前用户）+ 支付服务查询成功支付；本地插入 `APPLIED`。
- 审核通过/拒绝：本地条件更新，无需跨服务。
- `active_order_no` 保证并发申请只有一个成功；重复申请返回 409。

---

## 7. 购物车与评价/收藏

### 7.1 购物车

- 购物车并入交易服务后，增删改查、勾选、金额计算仍是本地事务。
- 添加幂等：`UNIQUE(user_id, idempotency_key)` + `claim_token`，与现状一致。
- 下单清除购物车：事务 B 内删除已选条目；失败由订单 Saga 对账重试。
- 商品信息通过商品 Feign 实时读取；商品服务不可用时，购物车展示降级（返回不可购买原因/缓存），写操作失败并返回 503。

### 7.2 评价

- 内容服务调用交易服务 `findCompletedOrderItem`（只读）校验资格。
- 通过后本地插入 `product_review`，`UNIQUE(order_item_id)` 幂等。
- 订单服务不可用时返回 503，不降级放行（防止未购买用户评价）。
- 评价列表只查本地表，按 `spu_id` 分页；不需要商品服务。

### 7.3 收藏

- 内容服务调用商品服务 `findSpu` 校验 SPU 存在且上架。
- 通过后本地插入 `user_favorite`，`UNIQUE(user_id, spu_id)` 幂等。
- 收藏列表本地分页后批量调用商品服务补全 SPU 快照；商品缺失/下架返回不可用原因。
- 商品服务不可用时，收藏列表可返回已存快照（如果有）或降级提示；写操作失败。

---

## 8. 幂等设计矩阵

| 操作 | 幂等键 | 数据库约束 | 重复请求行为 |
| --- | --- | --- | --- |
| 创建订单 | `(user_id, idempotency_key)` | `UNIQUE` | 返回同一订单；`RESERVING` 返回处理中 |
| 订单取消 | `order_no` + 状态 | 条件更新 | 已取消返回当前订单 |
| 支付 | `order_no` | `UNIQUE(payment_order.order_no)` | 已支付返回已有支付单 |
| 库存 lock/deduct/release | `(biz_type, biz_no, sku_id)` | `UNIQUE` | 严格校验后幂等返回 |
| 库存 restore | `(RETURN_RESTORE, afterSaleNo, skuId)` | `UNIQUE` | 严格校验后幂等返回 |
| 管理端库存调整 | `admin_biz_no` | `UNIQUE` | 参数一致则幂等 |
| 售后申请 | `active_order_no` | 生成列唯一 | 已有有效售后返回 409 |
| 售后退款 | `after_sale_no` | `UNIQUE` | 返回已有退款 |
| 售后回补 | `after_sale_no` | `UNIQUE` | 返回已有回补 |
| 收藏 | `(user_id, spu_id)` | `UNIQUE` | 幂等成功 |
| 评价 | `order_item_id` | `UNIQUE` | 返回已有评价 |
| 购物车添加 | `(user_id, idempotency_key)` | `UNIQUE` | 内容一致则幂等 |
| MQ 消费 | `event_id` | `PRIMARY KEY(event_id, consumer)` | 跳过重复消息 |

**规则**：幂等判断必须与业务写入在同一本地事务内完成；不能“先查后写”跨事务。

---

## 9. 失败模式与重试策略

### 9.1 失败分类

| 类型 | 例子 | 策略 |
| --- | --- | --- |
| 业务失败 | 库存不足、订单已取消、金额不符 | 不重试；返回明确错误码；必要时补偿 |
| 瞬时失败 | 网络超时、连接拒绝、DB 死锁 | 有限重试（最多 2–3 次，指数退避） |
| 未知结果 | 调用超时但可能已提交 | 重试幂等接口；或查询状态 |
| 永久失败 | 数据不一致、约束冲突 | 标记 `FAILED`，告警，人工/对账处理 |

### 9.2 重试参数（建议）

| 场景 | 最大次数 | 退避 | 备注 |
| --- | --- | --- | --- |
| Feign 读接口 | 2 | 100ms、300ms | 只读可安全重试 |
| 库存 lock/deduct/release/restore | 3 | 200ms、500ms、1s | 均幂等 |
| 支付 beginPay/markPaid | 3 | 200ms、500ms、1s | 条件更新幂等 |
| 退款 | 3 | 500ms、1s、2s | 幂等 |
| 对账任务 | 每轮重试 | 分钟级 | 有上限，超限告警 |
| MQ 消费 | 5 | 指数退避 | 超限进 DLQ |

### 9.3 超时设置

- Feign connect 1s、read 3s；库存/支付等关键接口可单独调大 read 到 5s。
- 不允许无限等待；所有外部调用必须有超时。
- 数据库事务短；不在事务内做远程调用。

---

## 10. 事务性 Outbox

### 10.1 表结构

见 [`database-split-design.md`](database-split-design.md) 第 7.4 节。

### 10.2 写入规则

```text
本地事务 {
  UPDATE order_info SET status='PAID' ...
  INSERT INTO outbox_event(event_id, event_type, aggregate_id, payload, status='NEW')
}
```

- 业务变更与事件写入同一本地事务，保证“业务成功则事件一定可发布”。
- 发布器独立线程/任务用 `SELECT ... FOR UPDATE SKIP LOCKED` 批量取 `status='NEW'`（MySQL 8），发送 RabbitMQ。
- **生产者确认**：开启 `publisher-confirm-type=correlated`；收到 ACK 才置 `SENT`；NACK/超时视为失败。
- **路由失败**：开启 `publisher-returns` + `mandatory=true`；不可路由消息进入失败处理（`FAILED`/告警），不能静默丢弃。
- **重复投递**：允许至少一次；消费端以 `event_id` 去重，重复消息直接 ACK。
- **退避重试**：`retry_count++`、`next_retry_at` 指数退避（1s/5s/30s/2m/10m）；超过 10 次 `FAILED` + 告警。
- **死信**：队列配置 DLX `mallagent.{service}.dlx` 与 DLQ；消费重试超限进入 DLQ，人工/工具处理。
- **消费幂等**：`consumed_event(event_id, consumer)` 唯一；与业务写入同一本地事务；手动 ACK；失败 NACK/重试。
- **乱序**：按状态机/版本号处理；旧事件不回退新状态，必要时触发对账。
- **清理**：`SENT` 7 天删除；`FAILED` 保留 30 天；`consumed_event` 30 天；DLQ 人工确认后清理。
- **补偿扫描**：长期 `NEW/FAILED`、DLQ 堆积、Saga 卡单、对账差异统一进入运维告警。

### 10.3 事件目录（建议）

| 事件 | 生产方 | 消费方（未来） |
| --- | --- | --- |
| `order.created` | trade | 通知、统计 |
| `order.paid` | trade | 通知、积分、报表 |
| `order.cancelled` | trade | 通知、库存对账 |
| `order.shipped` | trade | 通知 |
| `order.completed` | trade | 通知、评价提醒 |
| `payment.succeeded` | payment | 对账、通知 |
| `refund.succeeded` | payment | 通知、财务 |
| `aftersale.completed` | aftersale | 通知 |
| `product.on-shelf/off-shelf` | product | 搜索索引（未来） |
| `stock.changed` | inventory | 报表/预警（未来） |

> 迁移阶段不要求实现所有事件；先实现 Outbox 基础设施 + `order.paid` 一个示例，验证可靠性后再扩展。

### 10.4 为什么不在事务内直接发 MQ

- DB 提交失败但消息已发 → 下游看到不存在的业务。
- DB 提交成功但消息发送失败 → 下游丢事件。
- Outbox 把“发消息”变成“本地事务写表 + 异步发布”，是可测试、可补偿的方案。

---

## 11. 对账与修复

### 11.1 对账任务

| 任务 | 频率 | 检查 | 修复 |
| --- | --- | --- | --- |
| 订单库存对账 | 1 分钟 | `stock_state=RESERVING/RELEASING` 超时 | 查询库存状态，确认/取消/释放 |
| 支付对账 | 1 分钟 | `pay_state=PAYING` 超时、支付单 `PENDING` | 查询订单/支付/库存，完成或失败 |
| 售后对账 | 1 分钟 | 售后 `COMPLETING` 超时 | 查询退款/回补记录，重试缺失步骤 |
| 库存流水对账 | 5 分钟 | 订单终态与 `stock_flow` 终态不一致 | 告警；人工修复 |
| 退款/支付对账 | 5 分钟 | 成功支付无退款/退款无支付 | 告警 |
| 内容引用对账 | 每日 | 评价/收藏引用的 SPU/订单不存在 | 标记不可用/清理（按策略） |

### 11.2 不变量

必须始终成立（可在测试/对账中断言）：

1. `stock_sku.available_stock >= 0`、`locked_stock >= 0`。
2. 同一订单的 `stock_flow` 不能同时存在 `ORDER_DEDUCT` 和 `ORDER_RELEASE` 终态。
3. 同一订单最多一条成功支付、最多一条退款。
4. 同一订单最多一个有效售后。
5. `payment_refund.amount == payment_order.amount`。
6. 订单 `status=PAID` 时，库存必须是 `DEDUCTED` 状态（或可对账修复）。
7. 订单 `status=CANCELLED` 时，库存必须是 `RELEASED` 状态。
8. 售后 `COMPLETED` 时，退款和回补都必须成功。
9. `cart_item.user_id + sku_id` 唯一；`order_item.order_id + sku_id` 唯一。
10. 已支付订单不能取消；已取消订单不能支付。

### 11.3 告警指标

- `saga_order_reserving_stuck_total`
- `saga_order_releasing_stuck_total`
- `saga_payment_paying_stuck_total`
- `saga_aftersale_completing_stuck_total`
- `compensation_total{type}`
- `reconcile_mismatch_total{type}`
- `outbox_pending_total`
- `mq_dlq_total`

---

## 12. 并发控制

### 12.1 服务内

- 库存：条件更新 + 流水唯一约束 + 行锁（保持现状）。
- 订单：状态条件更新；`version` 乐观锁用于编辑类场景（如管理端）。
- 支付：`UNIQUE(order_no)` + 状态条件更新。
- 售后：`UNIQUE(active_order_no)` + 状态条件更新。
- 购物车：`UNIQUE(user_id, sku_id)` + 原子 upsert；死锁有限重试。

### 12.2 跨服务

- 不使用跨服务行锁。
- 用“状态抢占”：
  - 支付 `PAYING` vs 取消 `RELEASING`；
  - 售后 `COMPLETING`；
  - 对账任务只处理超时状态，不抢正常流程。
- 用幂等键防重复。
- 用版本号/时间戳判断过期。

### 12.3 结算锁（购物车并入交易服务时）

- Key：`mallagent:trade:checkout:{userId}`
- `SET key token NX PX 30000`
- 释放：Lua 校验 token 后删除。
- 作用：同一用户串行化结算，避免不同幂等键并发消费同一批购物车条目。
- 失败：返回 409“结算进行中，请稍后重试”；TTL 兜底。
- 注意：这是分布式锁的合理使用场景（数据库行锁无法跨远程库存调用持有）；但仍以订单幂等键和购物车唯一约束为最终防线。

---

## 13. 为什么不用 Seata / XA

| 方案 | 优点 | 缺点 | 本项目结论 |
| --- | --- | --- | --- |
| XA | 强一致 | 性能差、连接占用、跨服务协调复杂、MySQL XA 运维成本高 | 不用 |
| Seata AT | 对业务侵入小、自动回滚 | 需要 TC 集群、全局锁、undo_log、SQL 解析限制；调试复杂 | 不用 |
| Seata TCC | 灵活 | 需手写 Try/Confirm/Cancel，仍有 TC | 不用；手写 Saga/TCC 更透明 |
| Saga/TCC + Outbox | 依赖少、可测试、可解释、适合学习项目 | 最终一致、需要补偿/对账 | **采用** |

**何时重新评估 Seata**：跨服务事务数量显著增加、业务无法接受最终一致、团队具备 TC 运维能力时；届时可先在一个非核心链路试点，不整体替换。

---

## 14. 测试策略

### 14.1 必须保留的测试语义

| 原测试 | 新测试 |
| --- | --- |
| 库存并发不超卖 | 保留；库存服务内并发测试 |
| 支付/取消并发只有一个成功 | 改为跨服务 HTTP 并发，断言 `pay_state`/`stock_state` 只有一个推进 |
| 售后重复完成幂等 | 保留；断言退款/回补记录唯一 |
| 外层事务失败库存回滚 | 改为“订单 Saga 失败后补偿，库存与流水一致” |
| 下单幂等 | 保留；断言同一 Key 只生成一个订单、一次库存锁定 |
| 超时取消 | 保留；断言 `pay_deadline` 与状态 |
| 购物车并发 | 保留；交易服务内测试 |
| 评价/收藏幂等 | 保留；内容服务测试 |

### 14.2 故障注入

- 停掉库存服务：下单返回 503/超时；订单停在 `RESERVING`；恢复后对账确认或取消。
- 停掉支付服务：订单保持 `PENDING_PAYMENT`；重试支付成功。
- 停掉订单服务：支付 `beginPay` 失败；支付单不产生成功记录。
- Feign 超时但下游已提交：用 WireMock/延迟响应模拟；断言重试幂等。
- 重复消息：同一 `eventId` 投递两次；断言只消费一次。
- 对账任务：构造 `RESERVING`/`PAYING`/`COMPLETING` 悬挂数据；断言修复。

### 14.3 不变量测试

在每个 E2E 场景结束后执行：

```sql
-- 库存非负
SELECT COUNT(*) FROM stock_sku WHERE available_stock < 0 OR locked_stock < 0; -- 必须 0

-- 订单终态与库存终态一致
SELECT o.order_no
FROM order_info o
LEFT JOIN ... -- 通过库存内部 API/对账表，不跨库 JOIN
WHERE ...
```

跨服务不变量通过各服务内部查询 API + 测试编排断言，不直接跨 schema JOIN。

---

## 15. 一致性方案验收标准

- [ ] 下单成功：订单 `RESERVED`、库存锁定流水存在、购物车已清。
- [ ] 库存不足：订单 `CANCELLED`、购物车保留、无库存变化。
- [ ] 下单过程中库存服务宕机：订单不出现“已支付无库存”；恢复后对账收敛。
- [ ] 支付成功：支付单 `SUCCESS`、订单 `PAID`、库存 `DEDUCTED`。
- [ ] 支付与取消并发：只有一个成功，另一个返回 409。
- [ ] 重复支付：不重复扣库存、不重复写支付单。
- [ ] 超时取消：`pay_deadline` 后不能支付；库存释放。
- [ ] 售后完成：退款单唯一、回补流水唯一、售后 `COMPLETED`。
- [ ] 退款成功但回补失败：售后 `COMPLETING`，重试后收敛；有告警。
- [ ] 所有跨服务写接口重复调用幂等。
- [ ] Outbox 事件不丢、不重复消费（至少一个示例事件）。
- [ ] 对账任务能修复 `RESERVING`/`PAYING`/`COMPLETING` 悬挂数据。
- [ ] 所有不变量在 E2E 后成立。
