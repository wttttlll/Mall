# MallAgent 现有架构分析

> 适用范围：微服务化改造前的现状基线。
> 分析对象：`C:\Users\20866\Desktop\Mall` 当前工作区（Git HEAD `804ce6e`，2026-11-18 读取）。
> 分析方式：静态阅读源码、迁移脚本、配置、测试与部署文件；本阶段未启动应用、未执行测试、未修改任何业务代码。
> 结论口径：标注“事实”的内容来自代码或配置；标注“推断”的内容是对运行时行为的判断，需在阶段 0 用实测确认。

---

## 0. 结论摘要

1. **当前是模块化单体，不是“伪微服务”**：253 个 Java 源文件、9 个业务包、1 个主启动应用（另有 K8s 用的 Flyway 迁移启动器）、1 个 MySQL 库、1 个 JAR。跨模块调用全部走 `module.*.api` 包，未发现跨模块 Mapper/Entity/Service 直接引用（`favorite` 对 `product.enums.ProductStatus` 的引用是唯一例外）。
2. **拆分可行性较高**：跨模块查询都已经是 Java API 契约，数据库层面没有物理外键，模块内 SQL 也没有跨模块 JOIN。主要障碍不是“代码耦合”，而是**共享本地事务**和**测试基类直接注入跨模块 Mapper/Service**。
3. **最难的三个事务边界**：
   - 下单：订单 + 明细 + 购物车清理 + 库存锁定在同一本地事务；
   - 支付：订单行锁 + 库存扣减 + 支付单 + 订单状态在同一本地事务；
   - 售后完成：售后单 + 退款单 + 库存回补在同一本地事务。
   这三个场景在拆分后无法保留原子性，必须改成 Saga/TCC + 幂等 + 对账。
4. **RabbitMQ 目前没有实际消息生产/消费**：只有 `RabbitMQConfig` 的 JSON 转换器和 `spring-boot-starter-amqp` 依赖；`grep` 未发现 `RabbitTemplate`、`@RabbitListener` 或 `convertAndSend`。readiness 也明确不依赖 RabbitMQ。微服务阶段不能把“已有 MQ”当成既成事实。
5. **Redis 目前只承担四类职责**：JWT 黑名单、Refresh Token 轮换、登录失败计数、商品缓存。没有分布式锁，没有购物车缓存，没有库存缓存。
6. **认证是“每请求回库加载权限”**：`JwtAuthenticationFilter` 只解析 JWT，随后 `UserDetailsServiceImpl` 从 `sys_user/sys_role/sys_permission` 加载角色权限。拆分后如果每个服务都这么做，会直接跨库读取用户数据；必须先改认证模型。
7. **测试是迁移的最大隐性成本**：168 个 `@Test` 注解，Phase 0 实测 `mvn clean verify` 为 **168 个测试全部通过**（README/CLAUDE 旧记录 167 已过时）；测试基类大量直接注入 `SysUserMapper`、`OrderInfoMapper`、`InventoryService` 等跨模块对象。拆分后这些测试不能原样保留，但也不能删除或降低断言。
8. **建议不要按原提案 1:1 拆分**：`mall-cart` 与 `mall-order` 应合并为 `mall-trade`；`favorite`/`review` 建议独立为 `mall-content`。理由见 `module-dependency-analysis.md` 与 `target-architecture.md`。

---

## 1. 运行时与部署现状

### 1.1 进程与端口

| 组件 | 形态 | 端口 | 说明 |
| --- | --- | --- | --- |
| 后端 | 单个 Spring Boot JAR | 业务 8080；管理 8081 | `application.yml` 分离业务/管理端口 |
| 前端 | Vue 3 + Vite 开发服务器 | 5173 | `/api` 代理到 `localhost:8080` |
| 前端（Docker） | Nginx 静态资源 | 容器 80，宿主 8088 | `/api/` 反代到 `backend:8080` |
| MySQL | 单实例单库 `mallagent` | 宿主 3307 → 容器 3306 | Flyway 在应用启动时执行 V1–V16 |
| Redis | 单实例 | 6379 | 生产库 database 0，测试库 database 1 |
| RabbitMQ | 单实例 | 5672 / 15672 | 当前无业务消息 |
| Kubernetes | 后端 2 副本、前端、MySQL/Redis/RabbitMQ | NodePort/port-forward | `k8s/` 目录，Flyway 独立 Job |

事实来源：`docker-compose.yml`、`src/main/resources/application.yml`、`frontend/vite.config.js`、`frontend/nginx.conf`、`k8s/*.yaml`。

### 1.2 当前请求链路

```mermaid
flowchart LR
    B[Browser Vue 3] -->|/api/v1| V[Vite 5173 或 Nginx 8088]
    V -->|proxy| A[Spring Boot 单进程 8080]
    A --> M[(MySQL mallagent)]
    A --> R[(Redis)]
    A -.未使用.-> Q[(RabbitMQ)]
    A --> S[Actuator 8081]
```

### 1.3 代码与数据规模

| 维度 | 数量 | 来源 |
| --- | --- | --- |
| 主代码 Java 文件 | 253 | `find src/main/java -name '*.java' \| wc -l` |
| 业务包 | 9 个（user/product/cart/inventory/order/payment/aftersale/favorite/review） | `com.mallagent.module.*` |
| Flyway 迁移 | 16 个（V1–V16） | `src/main/resources/db/migration` |
| 数据库表 | 26 张 | V1–V16 的 `CREATE TABLE` |
| 测试文件 | 37 个（32 个具体测试类 + 5 个抽象基类） | `src/test/java/com/mallagent/integration` |
| `@Test` 注解 | 168 | 源码扫描；README 记录 167 |
| 前端页面 | 16 个用户端 + 10 个管理端 | `frontend/src/views` |
| 前端 API 模块 | 14 个 | `frontend/src/api` |

> 测试数量差异说明：README/CLAUDE 与 `development-plan.md` 旧记录“167 个测试”；Phase 0 实测 `mvn clean verify` 为 **168 个测试，0 失败、0 错误、0 跳过**，以 168 为准。证据见 [`baseline-report.md`](baseline-report.md)。

---

## 2. 业务模块与职责

| 包 | 职责 | 对外 HTTP 前缀 | 数据表 |
| --- | --- | --- | --- |
| `module.user` | 用户、RBAC、JWT 签发/刷新/登出、收货地址、管理员用户/角色/权限 | `/api/v1/auth/**`、`/api/v1/users/me/**`、`/api/v1/admin/users|roles|permissions/**` | `sys_config`、`sys_user`、`sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission`、`user_address` |
| `module.product` | 分类、品牌、SPU、SKU、规格、商品查询、管理端商品维护、商品缓存 | `/api/v1/products/**`、`/api/v1/admin/product/**` | `product_category`、`product_brand`、`product_spu`、`product_spu_image`、`product_spec`、`product_spec_value`、`product_sku`、`product_sku_spec` |
| `module.cart` | 购物车增删改查、勾选、金额计算、添加幂等 | `/api/v1/cart/**` | `cart_item`、`cart_idempotency` |
| `module.inventory` | 库存锁定/扣减/释放/回补、库存流水、管理端调整与查询 | `/api/v1/admin/inventory/**` | `stock_sku`、`stock_flow` |
| `module.order` | 购物车下单、订单列表/详情、取消、超时取消、发货、确认收货、管理端订单 | `/api/v1/orders/**`、`/api/v1/admin/orders/**` | `order_info`、`order_item` |
| `module.payment` | 模拟支付、重复支付幂等、模拟退款 | `/api/v1/payments/**` | `payment_order`、`payment_refund` |
| `module.aftersale` | 整单售后申请、审核、拒绝、确认退货退款、库存回补编排 | `/api/v1/after-sales/**`、`/api/v1/admin/after-sales/**` | `after_sale_order` |
| `module.favorite` | 商品收藏、状态查询、取消收藏 | `/api/v1/favorites/**` | `user_favorite` |
| `module.review` | 已完成订单评价、商品评价列表、我的评价 | `/api/v1/reviews/**`、`/api/v1/products/{spuId}/reviews` | `product_review` |

公共包：

| 包 | 职责 |
| --- | --- |
| `common` | `Result<T>`、`PageResult<T>`、`ErrorCode`、`BusinessException`、通用错误码 |
| `framework` | Web、Security、MyBatis-Plus、Redis、RabbitMQ、OpenAPI、TraceId、全局异常 |
| `bootstrap` | 启动类、系统健康检查、Flyway 独立启动器 |

事实来源：各模块 `controller`、`mapper`、`entity` 包；`CLAUDE.md` 第 3 节。

---

## 3. 模块间调用现状

### 3.1 编译期依赖（import 扫描）

| 调用方 | 被调用方 | 依赖的 API/DTO | 调用性质 |
| --- | --- | --- | --- |
| `cart` | `product` | `ProductSkuQueryApi`、`SkuSnapshot`、`SkuAvailability` | 只读 |
| `inventory` | `product` | `ProductSkuQueryApi`、`SkuSnapshot` | 只读（管理端展示 SKU 编码/名称） |
| `order` | `cart` | `CartCheckoutApi`、`CartCheckoutItem` | **强事务**（MANDATORY，加入订单事务） |
| `order` | `product` | `ProductSkuQueryApi`、`SkuSnapshot` | 只读（下单时重读价格/可购买状态） |
| `order` | `inventory` | `InventoryStockApi`、`StockCommand`、`StockItem` | **强事务**（REQUIRED，加入订单事务） |
| `order` | `user` | `UserAddressQueryApi`、`AddressSnapshot` | 只读 |
| `payment` | `order` | `OrderPaymentApi`、`OrderPaymentView` | **强事务**（MANDATORY，支付事务内锁订单） |
| `payment` | `inventory` | `InventoryStockApi`、`StockCommand`、`StockItem` | **强事务**（REQUIRED，支付事务内扣减） |
| `aftersale` | `order` | `OrderAfterSaleQueryApi`、`AfterSaleOrderView` | 只读 |
| `aftersale` | `payment` | `PaymentRefundApi`、`RefundCommand`、`RefundResult` | **强事务**（refund MANDATORY，加入售后事务） |
| `aftersale` | `inventory` | `InventoryStockApi`、`StockRestoreCommand`、`StockItem` | **强事务**（REQUIRED，加入售后事务） |
| `aftersale` | `user` | `UserQueryApi`、`UserBrief` | 只读（管理端展示用户） |
| `favorite` | `product` | `ProductSpuQueryApi`、`SpuSnapshot` | 只读 |
| `favorite` | `product` | `ProductStatus`（**枚举，不是 api DTO**） | **契约泄漏** |
| `review` | `order` | `OrderReviewQueryApi`、`ReviewableOrderItem` | 只读 |
| `review` | `user` | `UserQueryApi`、`UserBrief` | 只读（评价展示昵称） |

事实来源：

- [`OrderService.java`](../../src/main/java/com/mallagent/module/order/service/OrderService.java)
- [`PaymentService.java`](../../src/main/java/com/mallagent/module/payment/service/PaymentService.java)
- [`AfterSaleService.java`](../../src/main/java/com/mallagent/module/aftersale/service/AfterSaleService.java)
- [`CartCheckoutApiImpl.java`](../../src/main/java/com/mallagent/module/cart/service/CartCheckoutApiImpl.java)
- [`PaymentRefundService.java`](../../src/main/java/com/mallagent/module/payment/service/PaymentRefundService.java)
- [`InventoryService.java`](../../src/main/java/com/mallagent/module/inventory/service/InventoryService.java)
- [`FavoriteService.java`](../../src/main/java/com/mallagent/module/favorite/service/FavoriteService.java)

### 3.2 运行时调用图

```mermaid
flowchart TD
    direction TB
    G[Gateway 不存在]
    U[user]
    P[product]
    C[cart]
    I[inventory]
    O[order]
    PAY[payment]
    AS[aftersale]
    F[favorite]
    R[review]

    C -->|ProductSkuQueryApi 只读| P
    I -->|ProductSkuQueryApi 只读| P
    O -->|CartCheckoutApi MANDATORY| C
    O -->|ProductSkuQueryApi 只读| P
    O -->|InventoryStockApi REQUIRED| I
    O -->|UserAddressQueryApi 只读| U
    PAY -->|OrderPaymentApi MANDATORY| O
    PAY -->|InventoryStockApi REQUIRED| I
    AS -->|OrderAfterSaleQueryApi 只读| O
    AS -->|PaymentRefundApi MANDATORY| PAY
    AS -->|InventoryStockApi REQUIRED| I
    AS -->|UserQueryApi 只读| U
    F -->|ProductSpuQueryApi 只读| P
    R -->|OrderReviewQueryApi 只读| O
    R -->|UserQueryApi 只读| U
```

### 3.3 模块级依赖矩阵

行 = 调用方，列 = 被调用方；`R` 只读，`W` 写且依赖调用方事务，`-` 无依赖。

| 调用方\被调 | user | product | cart | inventory | order | payment | aftersale | favorite | review |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| user | - | - | - | - | - | - | - | - | - |
| product | - | - | - | - | - | - | - | - | - |
| cart | - | R | - | - | - | - | - | - | - |
| inventory | - | R | - | - | - | - | - | - | - |
| order | R | R | W | W | - | - | - | - | - |
| payment | - | - | - | W | W | - | - | - | - |
| aftersale | R | - | - | W | R | W | - | - | - |
| favorite | - | R | - | - | - | - | - | - | - |
| review | R | - | - | - | R | - | - | - | - |

**结论**：模块级依赖图是有向无环图（DAG），没有循环。`user` 与 `product` 是根；`order/payment/aftersale` 是编排层；`favorite/review` 是叶子。

---

## 4. 各模块 API 包设计

| API | 位置 | 方法 | 事务语义 | 说明 |
| --- | --- | --- | --- | --- |
| `ProductSkuQueryApi` | `module.product.api` | `findSku`、`findSkus` | 只读 | 批量快照，含价格、规格文本、可购买状态 |
| `ProductSpuQueryApi` | `module.product.api` | `findSpu`、`findSpus` | 只读 | SPU 基础信息 |
| `CartCheckoutApi` | `module.cart.api` | `lockSelectedItems`、`clearSelectedItems` | **MANDATORY** | 必须加入订单事务；行锁串行化同一用户并发下单 |
| `InventoryStockApi` | `module.inventory.api` | `lock`、`deduct`、`release`、`restore`、`findStocks` | 写方法 **REQUIRED**；查询只读 | 幂等键 `(biz_type, biz_no, sku_id)` |
| `OrderPaymentApi` | `module.order.api` | `lockForPayment`、`markPaid` | **MANDATORY** | 支付事务内锁订单行、条件更新状态 |
| `OrderAfterSaleQueryApi` | `module.order.api` | `findOrder` | 只读 | 售后读取订单与明细快照 |
| `OrderReviewQueryApi` | `module.order.api` | `findCompletedOrderItem` | 只读 | 评价资格校验 |
| `PaymentRefundApi` | `module.payment.api` | `findSuccessfulPayment`、`refund`、`findRefundByAfterSaleNo` | `refund` **MANDATORY** | 退款记录必须加入售后完成事务 |
| `UserQueryApi` | `module.user.api` | `findUser`、`findUsers` | 只读 | 用户展示信息 |
| `UserAddressQueryApi` | `module.user.api` | `findForUser` | 只读 | 订单读取当前用户地址快照 |

**关键观察**：

- 这些接口是**进程内 Java 契约**，不是 HTTP 契约。方法签名、异常、事务传播语义都是本地调用语义。
- 三个 `MANDATORY` 接口（`CartCheckoutApi`、`OrderPaymentApi`、`PaymentRefundApi`）在拆分后无法直接映射为 HTTP，因为 HTTP 调用没有“加入调用方事务”的概念。
- `InventoryStockApi` 的 Javadoc 明确要求“调用方必须在同一本地事务内完成订单/支付/售后状态变更，再调用对应库存方法”。这是拆分时最先要推翻的假设。

---

## 5. 数据模型与跨模块关联

### 5.1 表所有权

| 模块 | 表 | 关键唯一约束 |
| --- | --- | --- |
| user | `sys_user` | `username`、`phone`、`email` |
| user | `sys_role` / `sys_permission` | 角色编码、权限码 |
| user | `sys_user_role` / `sys_role_permission` | 关联唯一 |
| user | `user_address` | 用户维度索引 |
| product | `product_category` | `(parent_id, active_name)` |
| product | `product_brand` | `active_name` |
| product | `product_spu` | 状态/分类/品牌索引 |
| product | `product_sku` | `active_sku_code`、`(spu_id, active_spec_signature)` |
| product | `product_sku_spec` | `(sku_id, spec_id)` |
| cart | `cart_item` | `(user_id, sku_id)` |
| cart | `cart_idempotency` | `(user_id, idempotency_key)` |
| inventory | `stock_sku` | `sku_id` |
| inventory | `stock_flow` | `(biz_type, biz_no, sku_id)`、`admin_biz_no` |
| order | `order_info` | `order_no`、`(user_id, idempotency_key)` |
| order | `order_item` | `(order_id, sku_id)` |
| payment | `payment_order` | `payment_no`、`order_no` |
| payment | `payment_refund` | `refund_no`、`after_sale_no`、`order_no` |
| aftersale | `after_sale_order` | `after_sale_no`、`active_order_no` |
| favorite | `user_favorite` | `(user_id, spu_id)` |
| review | `product_review` | `order_item_id` |

### 5.2 跨模块逻辑关联（无物理外键）

```text
cart_item.user_id        -> sys_user.id
cart_item.sku_id         -> product_sku.id
order_info.user_id       -> sys_user.id
order_item.sku_id        -> product_sku.id
order_item.spu_id        -> product_spu.id
stock_sku.sku_id         -> product_sku.id
stock_flow.biz_no        -> order_info.order_no / after_sale_order.after_sale_no / 管理端幂等键
stock_flow.ref_biz_no    -> order_info.order_no（售后退补）
payment_order.order_no   -> order_info.order_no
payment_refund.order_no  -> order_info.order_no
payment_refund.after_sale_no -> after_sale_order.after_sale_no
after_sale_order.order_no -> order_info.order_no
user_favorite.spu_id     -> product_spu.id
product_review.order_no  -> order_info.order_no
product_review.order_item_id -> order_item.id
product_review.spu_id    -> product_spu.id
product_review.sku_id    -> product_sku.id
```

事实：整个仓库没有物理外键（`CLAUDE.md` 第 4 节明确禁止），模块内 SQL 也没有跨模块 JOIN。现有 JOIN 只出现在：

- 商品模块内部：`ProductSkuSpecMapper`、`ProductSpecMapper`、`ProductSpecValueMapper`、`ProductSpuMapper` 对 `product_*` 表的 JOIN；
- 用户模块内部：`SysPermissionMapper`、`SysRoleMapper`、`SysUserRoleMapper` 对 `sys_*` 表的 JOIN；
- 迁移脚本中的权限种子：`V8/V11/V14/V16` 通过 `sys_permission` 授予角色权限。

**这是拆分最有利的条件**：不需要拆跨库 JOIN；只需要把权限种子从各模块迁移中集中到用户服务。

### 5.3 数据所有权判断

| 数据 | 事实来源 | 是否可跨服务复制 | 说明 |
| --- | --- | --- | --- |
| 用户、角色、权限、地址 | MySQL | 否 | 用户服务唯一写入 |
| 商品、SKU、规格 | MySQL | 只读快照可复制 | 订单明细保存下单快照 |
| 购物车 | MySQL | 否 | 订单域内部状态 |
| 库存余额/流水 | MySQL | 否 | 库存服务唯一写入 |
| 订单/明细 | MySQL | 否 | 交易服务唯一写入，明细快照可被其他服务只读 |
| 支付单/退款单 | MySQL | 否 | 支付服务唯一写入 |
| 售后单 | MySQL | 否 | 售后服务唯一写入 |
| 收藏/评价 | MySQL | 否 | 内容服务唯一写入，保存商品快照 |

---

## 6. 现有事务边界

### 6.1 本地事务清单

| 场景 | 入口 | 事务范围 | 传播/隔离 | 关键文件 |
| --- | --- | --- | --- | --- |
| 下单 | `OrderService.create` | 订单占位、购物车行锁、订单明细、库存锁定、清购物车 | `REQUIRED + READ_COMMITTED` | `OrderService.java:76-133` |
| 取消订单 | `OrderService.cancel` | 订单行锁、库存释放、状态更新 | `REQUIRED + READ_COMMITTED` | `OrderService.java:171-193` |
| 超时取消 | `OrderService.cancelExpired` | 订单行锁、状态复核、库存释放、状态更新 | `REQUIRED + READ_COMMITTED` | `OrderService.java:227-240` |
| 支付 | `PaymentService.pay` | 订单行锁、库存扣减、支付单插入、订单标记已支付 | `REQUIRED + READ_COMMITTED` | `PaymentService.java:45-96` |
| 售后完成 | `AfterSaleService.complete` | 售后单行锁、退款单、库存回补、售后完成 | `REQUIRED + READ_COMMITTED` | `AfterSaleService.java:229-271` |
| 库存锁定/扣减/释放/回补 | `InventoryService` | 库存行锁、条件更新、流水占位/回填 | `REQUIRED` | `InventoryService.java` |
| 管理端库存调整 | `InventoryAdminService.adjust` | 流水幂等占位、库存条件更新/upsert、流水回填 | `READ_COMMITTED` | `InventoryAdminService.java` |
| 购物车添加 | `CartWriteService.addItem` | 幂等表占位、购物车 upsert、数量/条目上限校验 | 默认 | `CartWriteService.java` |
| 商品 SPU/SKU/规格/分类/品牌写 | `ProductService`、`SkuService`、`SpecService`、`CategoryService`、`BrandService` | 模块内多表写 + 提交后删缓存 | 默认 | 各 Service |
| 用户注册/登录 | `AuthService.register/login` | 用户、默认角色；登录写 `last_login_at` | 默认 | `AuthService.java` |
| 收藏/评价 | `FavoriteService`、`ReviewService` | 单表写 + 唯一约束幂等 | 默认 / `REQUIRED` | 各 Service |

### 6.2 事务内跨模块调用

以下调用发生在**同一个数据库事务**内：

```text
OrderService.create (tx)
  ├─ UserAddressQueryApi.findForUser      # 读 user_address
  ├─ CartCheckoutApi.lockSelectedItems    # 写 cart_item，FOR UPDATE
  ├─ ProductSkuQueryApi.findSkus          # 读 product_*
  ├─ orderInfoMapper.insert / orderItemMapper.insert
  ├─ InventoryStockApi.lock               # 写 stock_sku / stock_flow
  └─ CartCheckoutApi.clearSelectedItems   # 写 cart_item

PaymentService.pay (tx)
  ├─ OrderPaymentApi.lockForPayment       # 锁 order_info
  ├─ InventoryStockApi.deduct             # 写 stock_sku / stock_flow
  ├─ paymentOrderMapper.insert
  └─ OrderPaymentApi.markPaid             # 更新 order_info

AfterSaleService.complete (tx)
  ├─ afterSaleMapper.selectByAfterSaleNoForUpdate
  ├─ PaymentRefundApi.refund              # 锁 payment_order，写 payment_refund
  ├─ InventoryStockApi.restore            # 写 stock_sku / stock_flow
  └─ afterSaleMapper.markCompleted
```

**拆分后失去的保证**：

1. 订单创建失败时，库存锁定和购物车清理会一起回滚；拆分后只能靠补偿。
2. 支付扣库存后，支付单或订单状态失败会一起回滚；拆分后可能出现“库存已扣、订单未支付”。
3. 售后退款、库存回补、售后完成会一起提交；拆分后可能出现“已退款、未回补”或“已回补、退款失败”。
4. 支付与取消共用订单行锁，天然互斥；拆分后必须用条件更新/状态机保证只有一个成功。
5. 同一用户并发下单通过购物车行锁串行化；拆分后如果购物车不在订单服务内，需要改用 Redis 锁或购物车结算令牌。

### 6.3 加锁顺序

现有代码明确固定了加锁顺序，拆分后这些顺序不再跨服务生效：

- 售后完成：`after_sale_order` 行 → `payment_order` 行 → `stock_flow` 的 `ORDER_LOCK` 行（`AfterSaleService.java:46-47`、`PaymentRefundService.java:81-82`）。
- 支付与取消：`order_info` 行锁（`OrderPaymentApiImpl.lockForPayment`、`OrderService.cancel`）。
- 库存扣减/释放：同一订单的 `ORDER_LOCK` 流水行锁（`InventoryService.transitionTerminal`）。
- 下单：购物车行锁（`CartCheckoutApiImpl.lockSelectedItems`），按 SKU 升序。

拆分后不能在服务之间持有数据库行锁；必须把“锁”替换为“状态条件更新 + 幂等键 + 补偿”。

---

## 7. 幂等与并发控制现状

| 场景 | 幂等锚点 | 并发控制 |
| --- | --- | --- |
| 下单 | `UNIQUE(user_id, idempotency_key)`；`UNIQUE(order_no)` | 订单占位行先插入；购物车行锁；`OrderIdempotencyLookupService` 独立 `REQUIRES_NEW` 读已提交订单 |
| 取消 | 订单号 + 状态条件更新 | `SELECT ... FOR UPDATE`；仅 `PENDING_PAYMENT` 可取消；重复取消幂等 |
| 超时取消 | 订单号 + 状态复核 | 每单独立事务；多实例扫描只有一个成功 |
| 支付 | `UNIQUE(order_no)`；订单行锁 | 重复支付幂等；已取消不能支付；支付/取消共用订单行锁 |
| 库存 | `UNIQUE(biz_type, biz_no, sku_id)`；`UNIQUE(admin_biz_no)` | 条件更新 `available >= quantity`；扣减/释放共用 `ORDER_LOCK` 行锁 |
| 售后 | `UNIQUE(after_sale_no)`；`UNIQUE(active_order_no)` | 售后单行锁；一个订单最多一个有效售后 |
| 退款 | `UNIQUE(after_sale_no)`；`UNIQUE(order_no)` | 售后单行锁 + 支付单行锁；一个订单最多一条退款 |
| 收藏 | `UNIQUE(user_id, spu_id)` | 重复插入捕获 `DuplicateKeyException` 视为幂等 |
| 评价 | `UNIQUE(order_item_id)` | 并发重复插入返回已存在评价 |
| 购物车添加 | `UNIQUE(user_id, idempotency_key)`；`UNIQUE(user_id, sku_id)` | 幂等表 `claim_token`；死锁有限重试（最多 3 次） |
| 管理端库存调整 | `UNIQUE(admin_biz_no)` | 条件更新/upsert；重复请求校验参数一致 |

事实来源：各 Service 与 Flyway 迁移。

---

## 8. Redis 使用现状

| Key | 用途 | TTL | 代码 |
| --- | --- | --- | --- |
| `mallagent:auth:blacklist:{jti}` | Access Token 登出黑名单 | 令牌剩余有效期 | `TokenBlacklistService` |
| `mallagent:auth:refresh:{jti}` | Refresh Token 轮换；`GETDEL` 原子消费 | Refresh Token TTL（7d） | `AuthService` |
| `mallagent:auth:login:fail:{username}` | 登录失败计数/锁定 | 锁定时长（15m） | `AuthService` |
| `mallagent:product:category:tree:v1` | 分类树缓存 | 1h | `ProductCacheService` |
| `mallagent:product:spu:detail:v1:{spuId}` | 商品详情缓存 | 30m | `ProductCacheService` |

特点：

- 没有分布式锁；`CLAUDE.md` 只允许 `SET NX PX` + Lua 校验的简易锁，但当前未使用。
- 购物车、库存、订单、支付全部直接读写 MySQL，不使用 Redis。
- 商品缓存采用 Cache-Aside，写库提交后删除（`TransactionSynchronization.afterCommit`），读取失败降级查库。
- Redis 故障时，认证黑名单/刷新令牌/登录计数会失效；商品缓存读取会降级，但写入失败只记日志。
- 微服务拆分后，Redis 仍是共享基础设施；商品缓存只属于商品服务，认证 Key 只属于用户服务/网关。

---

## 9. RabbitMQ 使用现状

**事实**：

- `pom.xml` 引入 `spring-boot-starter-amqp`。
- `framework/config/RabbitMQConfig.java` 只定义 `Jackson2JsonMessageConverter`。
- `application.yml` 配置了 `publisher-confirm-type: correlated`、`publisher-returns: true`、`listener.simple.acknowledge-mode: manual`、`prefetch: 10`。
- 全仓库 `grep` 未发现 `RabbitTemplate`、`AmqpTemplate`、`@RabbitListener`、`convertAndSend`。
- readiness 分组为 `readinessState,db,redis`，RabbitMQ 不在核心链路必需依赖中。
- `docs/development-plan.md` 第 5.1 节写的是“跨模块异步协作使用 RabbitMQ”，但当前没有实际用例。

**结论**：RabbitMQ 目前是“已配置、未使用”的基础设施。微服务阶段如果引入事件驱动，需要从零设计 Exchange/Queue/Routing Key、生产者确认、消费者幂等、重试/DLQ、本地消息表；不能宣称“已有 MQ 能力”。

---

## 10. 认证与授权现状

### 10.1 JWT

- Access Token：30 分钟；Refresh Token：7 天；HMAC 密钥至少 32 字节（`JwtTokenProvider` 构造时校验）。
- Claims：`iss`、`sub`=userId、`jti`、`username`、`ver`（tokenVersion）、`type`（access/refresh）、`iat`、`exp`。
- 登出：Access Token 的 `jti` 写入 Redis 黑名单；Refresh Token 从 Redis 删除。
- 刷新：`GETDEL` 原子消费旧 Refresh Token，校验用户状态和 `tokenVersion`，轮换新令牌。

### 10.2 每请求鉴权链路

```text
Authorization: Bearer <token>
  -> JwtAuthenticationFilter 解析 Claims
  -> 检查 type=access
  -> 检查 Redis 黑名单
  -> UserDetailsServiceImpl.loadUserByUsername(username)
       -> 查 sys_user
       -> 查 sys_role（通过 sys_user_role）
       -> 查 sys_permission（通过 sys_role_permission）
  -> 校验 user.enabled 与 tokenVersion
  -> 写入 SecurityContext(authorities)
  -> @PreAuthorize("hasAuthority('...')") 校验
```

事实来源：`JwtAuthenticationFilter.java`、`UserDetailsServiceImpl.java`、`SecurityConfig.java`。

**拆分影响**：如果每个服务保留这条链路，商品/库存/订单/支付/售后/内容服务都会查询 `sys_user/sys_role/sys_permission`，直接违反“禁止跨服务查询数据库”。必须先改为：

- 网关统一校验 JWT；
- 用户服务在登录时把角色/权限写入 Token，或提供内省接口；
- 下游服务只信任网关注入的身份头，或使用共享的权限声明。

### 10.3 RBAC 与权限种子

- 角色：`SUPER_ADMIN`、`OPERATOR`、`CUSTOMER`（V3）。
- 权限码分散在各模块迁移：
  - V3：用户/RBAC 权限；
  - V5、V8：商品权限；
  - V11：库存权限；
  - V14：订单权限；
  - V16：售后权限。
- 权限数据存放在 `sys_permission/sys_role_permission`，由用户模块的 Mapper 读取。
- 管理端前端按 `/users/me` 返回的权限码隐藏入口；后端 `@PreAuthorize` 是最终边界。

**拆分影响**：权限目录必须归属单一服务（建议用户服务）。其他服务的迁移脚本不能再向 `sys_permission` 插入数据，否则会跨库写用户表。

### 10.4 CORS 与公开接口

- `SecurityConfig` 允许 CORS 默认配置；公开接口包括注册/登录/刷新、健康检查、OpenAPI、`GET /api/v1/products/**`。
- 商品评价 `GET /api/v1/products/{spuId}/reviews` 也被 `GET /api/v1/products/**` 放行。
- 其余接口默认要求登录；管理端接口由 `@PreAuthorize` 控制。

拆分后网关必须复刻同一份白名单，且路径匹配顺序要处理 `/products/{id}` 与 `/products/{id}/reviews` 的路由归属。

---

## 11. 订单、库存、支付、售后的一致性现状

### 11.1 订单状态机

```text
PENDING_PAYMENT --支付--> PAID --发货--> SHIPPED --确认收货--> COMPLETED
       |
       +--用户取消/超时--> CANCELLED
```

- 支付与取消共用 `order_info` 行锁，并发只有一个成功。
- 超时扫描基于 `created_at`，每单独立事务；支付接口在订单行锁内检查 `payDeadline`。
- 发货/确认收货使用订单行锁 + 条件更新；重复操作幂等。

### 11.2 库存生命周期

```text
lock:    available -= qty, locked += qty   （ORDER_LOCK 流水）
deduct:  locked -= qty                     （ORDER_DEDUCT 流水）
release: available += qty, locked -= qty   （ORDER_RELEASE 流水）
restore: available += qty                  （RETURN_RESTORE 流水，ref_biz_no=原订单号）
```

- `stock_flow` 是只追加流水，`UNIQUE(biz_type, biz_no, sku_id)` 是幂等最终防线。
- `deduct/release` 共用同一组 `ORDER_LOCK` 行锁，互斥。
- `restore` 校验原订单已 `DEDUCT` 且累计回补不超过原扣减数量。
- 管理端调整使用 `ADMIN_ADJUST` 和 `admin_biz_no` 唯一约束。

### 11.3 支付与退款

- 模拟支付：订单行锁 → 库存扣减 → 支付单插入 → 订单标记 `PAID`；重复支付幂等。
- 模拟退款：售后单行锁 → 支付单行锁 → 退款单插入；一个订单最多一条退款。
- 退款金额来自原支付单，不接受客户端金额。

### 11.4 售后

- 状态：`APPLIED → APPROVED → COMPLETED`，`APPLIED → REJECTED`，拒绝后可重新申请。
- `active_order_no` 生成列唯一约束保证一个订单最多一个有效售后。
- 完成时在同一事务内写退款记录、调用库存回补、标记 `COMPLETED`。

### 11.5 拆分后必须重新设计的保证

| 现有保证 | 拆分后 | 替代方案 |
| --- | --- | --- |
| 下单失败库存/购物车一起回滚 | 不成立 | 订单状态机 + 库存 TCC + 补偿任务 |
| 支付扣库存/支付单/订单状态一起提交 | 不成立 | 支付 Saga + 条件更新 + 对账 |
| 售后退款/回补/完成一起提交 | 不成立 | 售后 Saga + 幂等重试 + 对账 |
| 支付/取消共用行锁互斥 | 不成立 | `pay_state` 条件更新（`PENDING → PAYING` vs `PENDING → CANCELLING`） |
| 同一用户并发下单购物车行锁 | 取决于购物车归属 | 购物车并入交易服务可保留；否则 Redis 锁 + 结算令牌 |
| 库存扣减/释放共用行锁 | 库存服务内部保留 | 服务内本地事务仍然有效 |

---

## 12. 测试现状

### 12.1 测试分层

| 类型 | 位置 | 说明 |
| --- | --- | --- |
| 应用上下文测试 | `MallAgentApplicationTests` | 全量 Spring 上下文 |
| 系统健康测试 | `SystemHealthControllerTest` | MockMvc |
| 集成测试 | `src/test/java/com/mallagent/integration` | `@SpringBootTest + @AutoConfigureMockMvc + @ActiveProfiles("test")` |
| 抽象测试基类 | `AbstractIntegrationTest`、`AbstractProductIntegrationTest`、`AbstractInventoryIntegrationTest`、`AbstractOrderIntegrationTest`、`AbstractCartIntegrationTest` | 共享注册/登录、商品、库存、订单数据准备 |

### 12.2 测试依赖的真实基础设施

- MySQL：`mallagent_test` 库，Flyway V1–V16。
- Redis：database 1。
- 不使用 Testcontainers（`CLAUDE.md` 明确）。
- 测试通过 `MOCK` 环境变量连接 Docker Compose 的 MySQL/Redis。

### 12.3 迁移难点

| 测试/基类 | 当前做法 | 拆分后问题 |
| --- | --- | --- |
| `AbstractIntegrationTest` | 直接注入 `SysUserMapper`、`SysRoleMapper`、`SysPermissionMapper`、`SysUserRoleMapper` 创建管理员 | 测试代码跨服务访问用户库；需改成用户服务 HTTP/测试 API |
| `AbstractInventoryIntegrationTest` | 直接注入 `InventoryService`、`InventoryAdminService` 调用 `lock/deduct/release/restore` | 拆分后是远程调用；需要内部 API 测试客户端 + 幂等重试 |
| `AbstractOrderIntegrationTest` | 直接注入 `CartItemMapper`、`OrderInfoMapper`、`OrderItemMapper`、`PaymentOrderMapper` | 跨服务 Mapper 断言不成立；需改成服务内查询接口或测试专用查询 |
| `InventoryTransactionBoundaryIntegrationTest` | 断言外层事务失败时库存流水整体回滚 | 跨服务没有共享事务；需改为“补偿后库存与流水一致” |
| `OrderPaymentConcurrencyIntegrationTest` | 并发支付/取消，依赖订单行锁 | 需改为跨服务 HTTP 并发 + 条件更新断言 |
| `AfterSaleIntegrationTest` | 断言退款、回补、售后完成同一事务 | 需改为 Saga 最终一致 + 对账断言 |
| `ProductSkuQueryApiIntegrationTest` | 直接调用本地 API 实现 | 需改为 Feign 契约测试（WireMock/消费者契约） |
| `ProductPermissionIntegrationTest` | 依赖本地用户/RBAC 数据 | 需改为用户服务 + 网关的跨服务权限测试 |

**原则**：不删除测试、不降低断言；把“本地事务原子性”断言改为“分布式最终一致性 + 不变量”断言，并新增故障注入/补偿测试。

---

## 13. 部署与运维现状

### 13.1 Docker Compose

- 5 个服务：`mysql`、`redis`、`rabbitmq`、`backend`、`frontend`。
- 后端多阶段构建（Maven + JRE），前端多阶段构建（Node + Nginx）。
- 端口默认只绑定 `127.0.0.1`。
- 健康检查：后端 readiness（`db,redis`），前端 HTTP，MySQL/Redis/RabbitMQ 各自探针。
- 优雅停机：Spring `server.shutdown=graceful`，Compose `stop_grace_period: 45s`。

### 13.2 Kubernetes

- `k8s/00-namespace.yaml` 到 `k8s/30-pdb.yaml`。
- 后端 2 副本，PDB，滚动更新 `maxUnavailable: 0`。
- Flyway 独立 Job，后端 initContainer 等待 schema 版本。
- ConfigMap/Secret 分离；Secret 由脚本从 `.env.k8s` 创建。
- 管理端口只通过单独 Service 暴露给探针/Prometheus。

### 13.3 可观测性

- `TraceIdFilter` 生成/透传 `X-Trace-Id`，写入 MDC 和响应头。
- Actuator + Prometheus 指标。
- 日志包含 traceId；当前没有跨进程 trace 传播（单进程内 MDC 足够，拆分后需要网关/Feign/MQ 透传）。
- OpenAPI 单服务聚合；拆分后需要每服务文档 + 网关聚合。

---

## 14. 微服务化风险清单（现状视角）

| 风险 | 事实/推断 | 影响 | 缓解 |
| --- | --- | --- | --- |
| 共享本地事务被拆散 | 事实：三个核心事务跨 4–5 张表 | 数据不一致 | Saga/TCC + 幂等 + 对账；先拆读服务，最后拆写链路 |
| 认证每请求回库 | 事实：`UserDetailsServiceImpl` 查用户库 | 服务跨库读取 | 网关统一认证 + Token 携带权限或内省 |
| 权限种子分散 | 事实：V5/V8/V11/V14/V16 写 `sys_permission` | 拆分后跨库写 | 权限目录集中到用户服务 |
| 测试直接注入跨模块 Mapper/Service | 事实：5 个抽象基类 | 测试无法原样迁移 | 分服务测试基类 + HTTP 内部 API + 契约测试 |
| RabbitMQ 未使用 | 事实：无生产/消费代码 | 事件驱动需从零建设 | 先同步 Saga，后续再引入 Outbox/MQ |
| 无跨进程链路追踪 | 事实：只有本地 MDC | 排障困难 | 网关生成 TraceId，Feign/MQ 透传 |
| 单库多服务 | 计划：同实例多 schema | 资源竞争/故障域 | 先 schema 隔离 + 独立账号；后续可拆实例 |
| 前端路径依赖 | 事实：`/api/v1` 固定 | 路由错误会破坏页面 | 网关按路径前缀路由，保持响应结构 |
| 版本兼容 | Boot 3.5.16 / Cloud 2025.0.x / SCA 2025.0.0.0 / Nacos 3.0.3 | 启动失败/配置不兼容 | 阶段 0 锁定版本并做最小烟测 |
| Docker Hub 拉取不稳定 | 环境事实（项目 README 已提示） | Nacos 镜像拉取失败 | 预拉取/镜像站/离线 tar，阶段 0 验证 |
| 工作区存在未跟踪文件 | 事实：`k8s/`、`docs/kubernetes.md`、`scripts/create-k8s-secret.ps1`、`scripts/deploy-k8s.ps1`、`bootstrap/migration/` 当前未跟踪 | 回滚基线不完整、部署脚本丢失 | 阶段 0 先确认归属并提交/忽略，再打 tag |
| 仓库规范与本次目标冲突 | 事实：`CLAUDE.md` 第 2 节明确“不引入微服务、注册中心、API 网关、Nacos” | 实施时违反仓库规范 | 技术负责人确认后，先更新 `CLAUDE.md` 约束，再开始 Phase 1 |

---

## 15. 迁移可行性结论

| 维度 | 评分 | 说明 |
| --- | --- | --- |
| 代码边界 | 高 | 已有 `api` 包，无跨模块 Mapper/Entity 引用（除 1 处枚举泄漏） |
| 数据库边界 | 高 | 无物理外键、无跨模块 JOIN；只需按表归属拆 schema |
| 事务边界 | 低 | 三个核心写链路强依赖本地事务，必须重写为 Saga/TCC |
| 认证边界 | 中 | JWT 已无状态，但权限加载每请求回库；需改 Token/网关注入 |
| 测试边界 | 低 | 测试基类跨模块注入；需系统性重构 |
| 运维边界 | 中 | 已有 Docker/K8s/健康检查；缺 Nacos、网关、跨进程追踪 |
| 前端兼容 | 高 | 前端只依赖 `/api/v1` 和统一响应结构，网关可透明承接 |

**总体判断**：适合“渐进式绞杀者迁移”，不适合“大爆炸重写”。建议先做多模块化和网关/注册中心，再按 `product → user → inventory → trade → payment → aftersale → content` 的顺序逐服务剥离；每步都保留可回滚路径。

下一步见：

- [`module-dependency-analysis.md`](module-dependency-analysis.md)
- [`target-architecture.md`](target-architecture.md)
- [`database-split-design.md`](database-split-design.md)
- [`distributed-consistency-design.md`](distributed-consistency-design.md)
- [`migration-plan.md`](migration-plan.md)
- [`acceptance-checklist.md`](acceptance-checklist.md)
