# 模块依赖关系分析

> 适用范围：微服务拆分前的依赖盘点与边界评估。
> 分析对象：`C:\Users\20866\Desktop\Mall` 当前工作区。
> 方法：`import` 扫描 + `@RequestMapping` 扫描 + Mapper SQL 扫描 + Flyway 表归属核对。
> 结论：模块级依赖为 DAG，无循环；拆分的主要风险在事务语义、认证加载、测试耦合，而不是包依赖。

---

## 1. 依赖识别方法

1. 扫描 `src/main/java/com/mallagent/module/<m>/` 下所有 `import com.mallagent.module.<other>.*`，排除同模块。
2. 扫描所有 `@RequestMapping`，建立 HTTP 路径与模块的映射。
3. 扫描 Mapper 中的 `@Select/@Update/@Insert/@Delete` 与 XML（本项目无 XML），识别跨表 JOIN。
4. 扫描 Flyway，建立表与模块的归属。
5. 对每个 `api` 接口核对 Javadoc 与实现类的事务传播，区分“只读依赖”和“强事务依赖”。

---

## 2. 编译期依赖明细

### 2.1 按模块汇总

| 模块 | 依赖的其他模块 | 依赖类型 | 说明 |
| --- | --- | --- | --- |
| `user` | 无 | - | 根模块；只依赖 `common/framework` |
| `product` | 无 | - | 根模块；只依赖 `common/framework` |
| `cart` | `product` | 只读 | 读取 SKU 快照、可购买状态、价格 |
| `inventory` | `product` | 只读 | 管理端库存列表/详情展示 SKU 编码、SPU 名称 |
| `order` | `cart`、`product`、`inventory`、`user` | 写 + 读 | 下单编排；库存写、购物车写、商品读、地址读 |
| `payment` | `order`、`inventory` | 写 | 支付编排；订单状态写、库存扣减写 |
| `aftersale` | `order`、`payment`、`inventory`、`user` | 写 + 读 | 售后编排；退款写、库存回补写、订单/用户读 |
| `favorite` | `product` | 只读 + 枚举 | 读取 SPU 快照与 `ProductStatus` |
| `review` | `order`、`user` | 只读 | 读取订单明细资格、用户昵称 |

### 2.2 依赖强度分级

| 级别 | 判定标准 | 模块关系 |
| --- | --- | --- |
| S0 无依赖 | 不 import 其他模块 | `user`、`product` |
| S1 只读快照 | 只调用 `find*`，不要求调用方事务 | `cart→product`、`inventory→product`、`order→product`、`order→user`、`aftersale→order/user`、`favorite→product`、`review→order/user` |
| S2 写且共享事务 | 被调方使用 `REQUIRED/MANDATORY`，依赖调用方事务 | `order→cart`、`order→inventory`、`payment→order`、`payment→inventory`、`aftersale→payment`、`aftersale→inventory` |
| S3 契约泄漏 | import 对方 `enums/entity/service` 而非 `api` | `favorite→product.enums.ProductStatus` |

**S2 是拆分的关键**：这些依赖不能靠“把 Java 调用改成 Feign 调用”直接解决，必须先改业务编排和事务模型。

---

## 3. 跨模块 API 契约目录

### 3.1 只读契约

| 契约 | 提供方 | 消费方 | 返回内容 | 失败语义 |
| --- | --- | --- | --- | --- |
| `ProductSkuQueryApi.findSku/findSkus` | product | cart、inventory、order | `SkuSnapshot`：skuId、spuId、skuCode、spuName、imageUrl、price、specText、availability | 不存在返回空/缺失项 |
| `ProductSpuQueryApi.findSpu/findSpus` | product | favorite | `SpuSnapshot`：id、name、subtitle、mainImage、status | 不存在返回空/缺失项 |
| `UserQueryApi.findUser/findUsers` | user | aftersale、review | `UserBrief`：id、username、nickname | 不存在返回空 |
| `UserAddressQueryApi.findForUser` | user | order | `AddressSnapshot`：收货人、电话、省市区、详细地址、邮编 | 不属于用户/不存在返回空 |
| `OrderAfterSaleQueryApi.findOrder` | order | aftersale | `AfterSaleOrderView`：订单状态、金额、时间、收货信息、明细 | 不存在返回空 |
| `OrderReviewQueryApi.findCompletedOrderItem` | order | review | `ReviewableOrderItem`：orderItemId、orderNo、spuId、skuId、商品快照 | 非本人/非已完成/无该 SKU 返回空 |
| `PaymentRefundApi.findSuccessfulPayment` | payment | aftersale | `PaymentSnapshot`：paymentNo、orderNo、userId、amount、status、paidAt | 不存在/非成功返回空 |
| `InventoryStockApi.findStocks` | inventory | 管理端/内部 | `StockSnapshot`：skuId、available、locked、initialized | 不存在返回 `initialized=false` |

### 3.2 强事务契约

| 契约 | 提供方 | 消费方 | 传播 | 被调方行为 | 拆分后替代 |
| --- | --- | --- | --- | --- | --- |
| `CartCheckoutApi.lockSelectedItems` | cart | order | `MANDATORY` | `SELECT ... FOR UPDATE` 锁定已勾选条目 | 购物车并入交易服务，保留本地行锁；否则 Redis 结算锁 + 结算令牌 |
| `CartCheckoutApi.clearSelectedItems` | cart | order | `MANDATORY` | 删除已勾选条目 | 同上 |
| `InventoryStockApi.lock` | inventory | order | `REQUIRED` | 写 `stock_sku/stock_flow`，失败抛业务异常 | HTTP 幂等调用 + 订单 Saga 补偿 |
| `InventoryStockApi.deduct` | inventory | payment | `REQUIRED` | 锁定→扣减流水转换 | HTTP 幂等调用 + 支付 Saga |
| `InventoryStockApi.release` | inventory | order | `REQUIRED` | 锁定→释放流水转换 | HTTP 幂等调用 + 取消 Saga |
| `InventoryStockApi.restore` | inventory | aftersale | `REQUIRED` | 退货回补流水 | HTTP 幂等调用 + 售后 Saga |
| `OrderPaymentApi.lockForPayment` | order | payment | `MANDATORY` | 订单行锁 + 返回支付视图 | HTTP `beginPay` 条件更新 `pay_state` |
| `OrderPaymentApi.markPaid` | order | payment | `MANDATORY` | 条件更新订单为已支付 | HTTP `markPaid` 条件更新 |
| `PaymentRefundApi.refund` | payment | aftersale | `MANDATORY` | 支付单行锁 + 退款单插入 | HTTP 退款接口 + 幂等键 `afterSaleNo` |

### 3.3 契约设计评价

**优点**：

- 所有跨模块读写都已经收敛到 `api` 包；没有 `OrderService` 直接注入 `ProductMapper` 的情况。
- DTO 是 record，字段明确，适合直接改造成 HTTP JSON。
- 只读契约天然适合 Feign；只需补 `@FeignClient` 与内部端点。

**问题**：

1. **事务语义写在 Javadoc 里，而不是接口类型里**：`REQUIRED/MANDATORY` 是 Spring 本地事务概念，改成 Feign 后会静默失效。必须显式改造调用方。
2. **异常语义是本地异常**：`BusinessException(ErrorCode)` 在 Feign 调用中会变成 HTTP 错误；需要统一的错误码透传/映射。
3. **返回 `Optional` 在 HTTP 中不自然**：Feign 接口需要定义 404/空响应的契约。
4. **`InventoryStockApi` 的“必须匹配订单全部 SKU”约束**：跨服务调用时，订单服务必须把完整明细传给库存服务；库存服务仍需保留完整校验。
5. **`favorite` 引用 `ProductStatus` 枚举**：拆分后不能共享枚举类，否则商品服务与内容服务编译耦合；应改为 `SpuSnapshot.status` 字符串或内容服务本地判断。

### 3.4 关键契约签名（拆分前基线）

```java
// 商品：只读
Optional<SkuSnapshot> findSku(Long skuId);
List<SkuSnapshot> findSkus(Collection<Long> skuIds);
Optional<SpuSnapshot> findSpu(Long spuId);
List<SpuSnapshot> findSpus(Collection<Long> spuIds);

// 用户：只读
Optional<UserBrief> findUser(Long userId);
List<UserBrief> findUsers(Collection<Long> userIds);
Optional<AddressSnapshot> findForUser(Long userId, Long addressId);

// 购物车：MANDATORY，必须在订单事务内
List<CartCheckoutItem> lockSelectedItems(Long userId);
void clearSelectedItems(Long userId);

// 库存：写方法 REQUIRED；查询只读
void lock(StockCommand command);          // bizNo = orderNo, items 完整
void deduct(StockCommand command);
void release(StockCommand command);
void restore(StockRestoreCommand command); // bizNo = afterSaleNo, refBizNo = orderNo
List<StockSnapshot> findStocks(Collection<Long> skuIds);

// 订单：MANDATORY，必须在支付事务内
OrderPaymentView lockForPayment(String orderNo, Long userId);
void markPaid(String orderNo, Long userId, LocalDateTime paidAt);

// 订单：只读
Optional<AfterSaleOrderView> findOrder(String orderNo);
Optional<ReviewableOrderItem> findCompletedOrderItem(Long userId, String orderNo, Long skuId);

// 支付：只读 + MANDATORY 退款
Optional<PaymentSnapshot> findSuccessfulPayment(String orderNo, Long userId);
RefundResult refund(RefundCommand command);
Optional<RefundResult> findRefundByAfterSaleNo(String afterSaleNo);
```

拆分时，前 7 组只读契约可以直接映射为 Feign；后面 5 个写方法必须改造成“远程幂等接口 + 调用方 Saga”，不能保留 `MANDATORY/REQUIRED` 语义。

---

## 4. 运行时依赖与调用链

### 4.1 核心写链路

```mermaid
sequenceDiagram
    participant U as 用户
    participant O as order
    participant C as cart
    participant P as product
    participant I as inventory
    participant UA as user

    U->>O: POST /api/v1/orders
    O->>O: 插入订单占位(唯一幂等键)
    O->>UA: findForUser 地址快照
    O->>C: lockSelectedItems (FOR UPDATE)
    O->>P: findSkus 批量价格/可购买
    O->>O: 写订单明细/金额
    O->>I: lock(StockCommand)
    O->>C: clearSelectedItems
    O-->>U: 订单响应
```

```mermaid
sequenceDiagram
    participant U as 用户
    participant PAY as payment
    participant O as order
    participant I as inventory

    U->>PAY: POST /payments/orders/{orderNo}/pay
    PAY->>O: lockForPayment (订单行锁)
    PAY->>I: deduct(StockCommand)
    PAY->>PAY: 插入 payment_order
    PAY->>O: markPaid
    PAY-->>U: 支付响应
```

```mermaid
sequenceDiagram
    participant A as admin
    participant AS as aftersale
    participant PAY as payment
    participant I as inventory

    A->>AS: POST /admin/after-sales/{no}/complete
    AS->>AS: 锁售后单
    AS->>PAY: refund(RefundCommand)
    AS->>I: restore(StockRestoreCommand)
    AS->>AS: 标记 COMPLETED
    AS-->>A: 售后详情
```

### 4.2 依赖扇入/扇出

| 模块 | 扇入（被谁依赖） | 扇出（依赖谁） | 评价 |
| --- | --- | --- | --- |
| user | order、payment（间接）、aftersale、review | 0 | 基础域，适合先拆 |
| product | cart、inventory、order、favorite | 0 | 基础域，适合先拆 |
| cart | order | product | 只被订单依赖，适合并入交易域 |
| inventory | order、payment、aftersale | product | 强一致核心，独立服务合理 |
| order | payment、aftersale、review | cart、product、inventory、user | 交易编排中心 |
| payment | aftersale | order、inventory | 支付编排 |
| aftersale | 无 | order、payment、inventory、user | 叶子 |
| favorite | 无 | product | 叶子 |
| review | 无 | order、user | 叶子 |

**观察**：

- `cart` 扇入只有 `order`，扇出只有 `product`，是“订单域的前置状态”，不是独立业务域。
- `favorite` 与 `review` 都是叶子，但依赖方向不同：favorite→product，review→order/user。
- `order` 是事实上的交易聚合根；`payment` 与 `aftersale` 是围绕订单的独立流程。

---

## 5. 数据库依赖分析

### 5.1 表归属与跨模块引用

| 表 | 归属 | 被引用的逻辑键 | 引用方 |
| --- | --- | --- | --- |
| `sys_user` | user | `id` | cart、order、aftersale、review、favorite |
| `product_spu` | product | `id` | order、favorite、review |
| `product_sku` | product | `id` | cart、inventory、order、review |
| `cart_item` | cart | `user_id, sku_id` | order（读/删） |
| `stock_sku/stock_flow` | inventory | `sku_id`、`biz_no` | order、payment、aftersale |
| `order_info/order_item` | order | `order_no`、`id` | payment、aftersale、review |
| `payment_order` | payment | `order_no` | aftersale |
| `after_sale_order` | aftersale | `order_no`、`after_sale_no` | payment（退款记录） |
| `user_favorite` | favorite | `spu_id` | 无 |
| `product_review` | review | `order_item_id`、`spu_id` | 无 |

### 5.2 跨模块 JOIN 扫描结果

**结论：没有跨模块 JOIN。**

- `ProductSkuSpecMapper`：`product_sku_spec JOIN product_spec JOIN product_spec_value`，全部属于商品模块。
- `ProductSpecMapper` / `ProductSpecValueMapper`：`product_sku_spec JOIN product_sku`，全部属于商品模块。
- `ProductSpuMapper`：`product_spu JOIN product_category LEFT JOIN product_brand`，全部属于商品模块。
- `SysPermissionMapper` / `SysRoleMapper` / `SysUserRoleMapper`：`sys_*` 表之间 JOIN，全部属于用户模块。
- 迁移脚本中的 `JOIN sys_permission` 只用于权限种子，属于“数据初始化跨模块”，不是运行时查询。

**迁移含义**：每个服务可以把自己的表搬到独立 schema，不需要重写查询 SQL；唯一需要迁移的是权限种子脚本。

### 5.3 权限种子跨模块问题

| 迁移 | 写入的表 | 归属服务 | 拆分后处理 |
| --- | --- | --- | --- |
| V3 | `sys_role/sys_permission/sys_role_permission` | user | 保留在用户服务 |
| V5 | `sys_permission/sys_role_permission` | user（但内容属于 product） | 移到用户服务 |
| V8 | `sys_role_permission` | user | 移到用户服务 |
| V11 | `sys_permission/sys_role_permission` | user（内容属于 inventory） | 移到用户服务 |
| V14 | `sys_permission/sys_role_permission` | user（内容属于 order） | 移到用户服务 |
| V16 | `sys_permission/sys_role_permission` | user（内容属于 aftersale） | 移到用户服务 |

**建议**：用户服务建立“权限目录”迁移，集中所有 `*:*:*` 权限码与角色授权；其他服务只使用权限码字符串，不写权限表。新增权限时，由模块负责人在用户服务提交迁移（或后续实现权限自注册）。

---

## 6. 模块边界评估

### 6.1 用户提案的合理性

| 提案服务 | 评估 | 建议 |
| --- | --- | --- |
| `mall-common` | 合理 | 拆为 `common-core` + `common-web`（避免网关 WebFlux 依赖 Servlet） |
| `mall-api` | 合理 | 按消费方拆子模块，避免一个 API 包含所有服务导致“分布式单体” |
| `mall-gateway` | 合理 | 负责路由、JWT、Trace、CORS；不承载业务 |
| `mall-user` | 合理 | 用户、认证、RBAC、地址；**移除 favorite** |
| `mall-product` | 合理 | 分类、品牌、SPU、SKU、规格；**移除 review** |
| `mall-cart` | **不建议独立** | 与 `mall-order` 合并为 `mall-trade` |
| `mall-inventory` | 合理 | 库存是强一致核心，独立服务 |
| `mall-order` | 合理但需改名 | 与购物车合并为 `mall-trade` |
| `mall-payment` | 合理 | 支付/退款独立 |
| `mall-aftersale` | 合理 | 售后流程独立 |
| （未列出）`mall-content` | **建议新增** | favorite + review 合并为内容服务 |

### 6.2 为什么购物车应并入交易服务

**证据**：

1. `CartCheckoutApi` 的两个方法都标注 `Propagation.MANDATORY`（[`CartCheckoutApiImpl.java:26`](../../src/main/java/com/mallagent/module/cart/service/CartCheckoutApiImpl.java#L26)、`:35`），Javadoc 明确“必须在订单事务内调用”。
2. `OrderService.create` 在同一事务内先 `lockSelectedItems`（购物车行锁），再写订单、锁库存、`clearSelectedItems`（[`OrderService.java:103-130`](../../src/main/java/com/mallagent/module/order/service/OrderService.java#L103-L130)）。
3. 购物车的唯一消费方是订单；没有其他模块依赖购物车。
4. 拆分后如果购物车独立，订单无法持有购物车行锁，必须引入 Redis 结算锁、购物车结算令牌、超时释放等额外机制；这些机制不产生新的业务价值。

**结论**：`mall-cart` 独立会让最简单的下单链路变成最复杂的分布式链路。合并为 `mall-trade` 后：

- 购物车行锁、订单插入、明细插入、清购物车仍在同一本地事务；
- 只有库存锁定是远程调用；
- 同一用户并发下单的串行化仍可通过购物车行锁实现；
- 服务数量减少 1 个。

**如果必须保留独立购物车**：需要额外的 Redis 锁 `mallagent:cart:checkout:{userId}` + 结算令牌 + 失败回滚，且测试成本显著增加；见 `target-architecture.md` 的备选方案。

### 6.3 为什么 favorite/review 应独立为内容服务

**证据**：

1. `favorite` 只依赖 `product`（只读 SPU），不依赖订单/用户；`review` 只依赖 `order`（评价资格）和 `user`（昵称展示），不依赖商品。
2. 如果 `review` 放进 `product`：商品服务会新增 `product → order/user` 依赖，而订单服务已经 `order → product`，形成**服务级循环依赖**。
3. 如果 `favorite` 放进 `user`：用户服务会新增 `user → product` 依赖；虽然不构成循环，但用户域会承担商品内容展示逻辑。
4. 两者都是“用户生成内容”，生命周期相似（用户维度、商品维度、唯一约束、无强事务），合并为一个叶子服务最自然。
5. `CLAUDE.md` 已预留 `module.interaction`（点赞、评论等），内容服务可以作为其落地形态。

**结论**：新增 `mall-content`，包含 `user_favorite`、`product_review`；依赖 `product`、`order/trade`、`user`，无其他服务依赖它，是 DAG 的叶子。

### 6.4 库存是否应独立

**建议独立**，理由：

- 库存有独立的并发模型（条件更新、流水、行锁），与商品目录的读写模式不同；
- 库存被订单、支付、售后三个写链路依赖，是分布式一致性的核心；
- 管理端库存查询/调整/流水是独立后台能力；
- 如果并入商品服务，商品服务的故障会直接阻断交易链路，故障域过大。

**代价**：订单/支付/售后都需要远程调用库存，必须实现 Saga/TCC；这是本次改造最大的复杂度来源，但也是微服务架构的核心学习价值。

### 6.5 支付与售后是否合并

**不建议合并**：

- 支付是“资金单据 + 渠道交互 + 对账”，售后是“退货流程 + 审核 + 退款编排”；
- 当前代码已经分离（`payment` 提供 `PaymentRefundApi`，`aftersale` 编排）；
- 合并会形成过大的“资金域”，且售后未来会扩展换货/部分退款/物流，边界会继续膨胀。

**建议**：保持 `mall-payment` 与 `mall-aftersale` 独立；退款记录归支付服务，售后状态归售后服务。

---

## 7. 目标服务依赖图

```mermaid
flowchart TD
    GW[mall-gateway] --> U[mall-user]
    GW --> P[mall-product]
    GW --> I[mall-inventory]
    GW --> T[mall-trade]
    GW --> PAY[mall-payment]
    GW --> AS[mall-aftersale]
    GW --> CT[mall-content]

    T -->|地址/用户| U
    T -->|SKU/价格| P
    T -->|库存锁定/释放| I

    PAY -->|订单状态| T
    PAY -->|库存扣减| I

    AS -->|订单查询| T
    AS -->|退款| PAY
    AS -->|库存回补| I
    AS -->|用户展示| U

    CT -->|SPU 信息| P
    CT -->|评价资格| T
    CT -->|用户展示| U

    I -->|SKU 展示| P
```

**性质**：

- 有向无环（DAG）。
- `user`、`product` 是基础域；`inventory` 是交易支撑域；`trade` 是交易聚合；`payment`、`aftersale` 是交易流程；`content` 是叶子。
- 网关只依赖所有服务的公开 HTTP，不参与业务编排。

---

## 8. 拆分前必须完成的契约改造

| 改造 | 现状 | 目标 | 涉及文件 |
| --- | --- | --- | --- |
| 移除枚举泄漏 | `favorite` import `ProductStatus` | 内容服务用 `SpuSnapshot.status` 字符串判断，或定义自己的可用性枚举 | `FavoriteService.java`、`SpuSnapshot.java` |
| 明确 HTTP 契约 | Java `api` 接口 + 本地异常 | `mall-api-*` 中定义 Feign 接口、请求/响应 DTO、错误码 | 各 `module.*.api` |
| 拆分事务语义 | `REQUIRED/MANDATORY` | 调用方 Saga；被调方本地事务 + 幂等键 | `OrderService`、`PaymentService`、`AfterSaleService` |
| 认证改造 | 每请求查用户库 | Token 携带权限或网关内省；下游只读身份头 | `JwtAuthenticationFilter`、`UserDetailsServiceImpl`、`AuthService` |
| 权限目录集中 | 各模块迁移写 `sys_permission` | 用户服务统一迁移 | `V5/V8/V11/V14/V16` 的权限插入部分 |
| 测试解耦 | 抽象基类注入跨模块 Mapper/Service | 每服务测试基类 + HTTP 内部 API + 契约测试 | `src/test/java/com/mallagent/integration/Abstract*` |
| Trace 传播 | 单进程 MDC | 网关生成 + Feign/MQ 透传 | `TraceIdFilter`、新增 Feign 拦截器 |
| 错误码映射 | 本地 `BusinessException` | 服务间统一 `code/message/httpStatus`，Feign 解码 | `GlobalExceptionHandler`、`mall-common` |

---

## 9. 依赖治理规则（拆分后）

1. **禁止共享实体/Mapper/Service 实现**：`mall-api-*` 只允许 DTO、Feign 接口、错误码常量；不得依赖任何服务的 `entity/mapper/service`。
2. **禁止跨服务数据库访问**：每个服务只连接自己的 schema；数据库账号只授权本 schema。
3. **禁止服务级循环依赖**：新增依赖必须更新本文件的依赖图；出现循环时通过事件/编排服务解决。
4. **内部 API 只允许声明式契约**：`/internal/**` 不通过网关暴露；调用方必须带内部令牌。
5. **只读快照优先**：跨服务展示数据优先返回快照，不在每次请求时联查多个服务。
6. **同步调用只用于强一致/用户等待链路**：通知、统计、缓存失效等使用事件（Outbox + MQ）。
7. **所有写接口必须幂等**：业务单号或 `Idempotency-Key` + 数据库唯一约束；Redis 只做辅助。
8. **不允许“分布式单体”**：`mall-api` 不得成为一个包含所有服务 DTO 的大模块；按消费方拆分，服务只依赖需要的 API 子模块。

---

## 10. 依赖分析结论

1. 当前代码的**包边界质量高于一般单体项目**，已经具备按服务拆分的契约基础。
2. 真正的耦合点是**事务**：`MANDATORY/REQUIRED` 的跨模块调用必须在拆分前改成 Saga/TCC。
3. `mall-cart` 独立拆分收益低、成本高；合并为 `mall-trade` 是更合理的选择。
4. `favorite/review` 放进 user/product 都会制造不合理的依赖方向；独立 `mall-content` 更干净。
5. 建议的目标服务集合为：`gateway + user + product + inventory + trade + payment + aftersale + content`，共 8 个运行时服务。
6. 拆分顺序必须尊重依赖方向：`product → user → inventory → trade → payment → aftersale → content`；库存是第一个写链路拆分，必须在此阶段引入 Saga。
