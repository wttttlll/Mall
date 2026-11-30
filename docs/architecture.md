# MallAgent 系统架构设计

> 适用范围：阶段 0–11 与微服务迁移 Phase 0–10。本文记录工程结构、模块边界、依赖规则、数据所有权和横切能力；具体业务设计见 `docs/modules/`，微服务迁移见 `docs/microservices/`。
> 最后更新：2026-11-18（Phase 2 Gateway + Nacos 完成）。

## 1. 架构形态

- 当前是**带网关的模块化单体**：`Vue 3 → Nginx → mall-gateway → lb://mall-app`。
- `mall-gateway` 是独立的 WebFlux 服务，负责路由、Trace、内部头清理和网关异常响应；不实现 JWT/RBAC。
- `mall-app` 仍承载全部业务模块，使用一个 Spring Boot 进程、一个 MySQL 库；认证仍由 mall-app 完成。
- `mall-gateway` 与 `mall-app` 注册到 Nacos 3.0.3；Nacos 同时承载少量非敏感远程配置。
- 模块之间仍是进程内方法调用，不引入 Feign；同一数据库内的多表写操作使用本地事务。
- 跨模块异步协作预留 RabbitMQ，接受最终一致，必须幂等与补偿；当前尚无生产/消费实现。
- 数据库是业务事实来源；Redis 只做缓存/令牌存储。购物车状态直接查询 MySQL，不使用 Redis 缓存。

## 2. 多 Maven 模块与包边界

Phase 1 后，根 `pom.xml` 为聚合父 POM（`packaging=pom`），工程分为：

```text
mall-common/
  mall-common-core       # Result、错误码、业务异常
  mall-common-web        # Servlet/Web、安全、全局异常、OpenAPI
mall-api/
  mall-api-user | product | inventory | trade | payment   # 本地 Java 契约 + DTO
mall-user | product | inventory | trade | payment | aftersale | content
mall-app                 # 唯一启动器、全局配置、Flyway、测试
```

依赖方向：

```text
mall-app
  -> 8 个业务模块
      -> mall-api-*（只依赖契约，不依赖其他业务实现）
      -> mall-common-core / mall-common-web
          -> mall-common-core
```

当前模块：

| Maven 模块 | 职责 |
| --- | --- |
| `mall-common-core` | 统一响应、分页、错误码、业务异常 |
| `mall-common-web` | Web 过滤器、安全过滤器/JWT、全局异常、Trace、OpenAPI |
| `mall-api-*` | 跨模块本地 Java 契约与 DTO；不是 Feign |
| `mall-user` | 用户、RBAC、JWT 签发、收货地址 |
| `mall-product` | 分类、品牌、SPU/SKU、规格、状态机、商品缓存 |
| `mall-inventory` | 库存锁定/扣减/释放/回补、流水、管理端 |
| `mall-trade` | 购物车 + 订单 + 超时取消 + 发货/确认收货 |
| `mall-payment` | 模拟支付、退款 |
| `mall-aftersale` | 售后申请/审核/完成 |
| `mall-content` | 商品收藏 + 商品评价 |
| `mall-app` | 启动类、安全/MyBatis/Redis/MQ 配置、Flyway、健康检查、测试 |

依赖规则：

- `mall-common-core` 不依赖业务模块，尽量不依赖 Spring。
- `mall-common-web` 只依赖 `mall-common-core`；不依赖业务模块、MyBatis、JDBC、AMQP、数据库驱动。
- `mall-api-*` 只依赖 Java/自身 DTO；不依赖任何业务实现模块。
- 业务模块只能依赖 `mall-common-*` 和必要的 `mall-api-*`；禁止依赖其他业务实现模块。
- 跨模块只能通过 `mall-api-*` 的接口与 DTO；禁止直接引用其他模块的 Mapper、Entity、Service 实现。
- 禁止 Maven 依赖环、Spring Bean 依赖环、业务运行时调用环。
- 禁止跨业务模块直接读写对方数据库表。

> 历史说明：阶段 0–3 曾使用 Maven 多模块布局；阶段 4 步骤 7 前合并为单 Maven 模块；Phase 1（2026-11-18）重新拆为多 Maven 模块，但仍是一个可执行 JAR 的模块化单体。

## 3. 业务包内结构

```text
com.mallagent.<module>
├── api/          # 跨包契约：接口 + DTO（按需）
├── controller/   # HTTP 入口，只做校验、转换、调用 service
├── service/      # 业务编排（接口 + impl，按实际需要）
├── entity/       # MyBatis-Plus 实体
├── enums/        # 枚举、状态
├── error/        # 包错误码
├── mapper/       # MyBatis-Plus Mapper
├── dto/          # 请求/响应对象
├── repository/   # Redis 等非数据库存储（按需）
├── converter/    # DTO 与实体转换（按需）
└── config/       # 包配置
```

原则：按需创建包，不建空包；不为分层而分层；业务规则不能散落在 Controller。

## 4. 跨包契约示例

购物车需要读取商品信息，但不修改商品规则：

```text
com.mallagent.module.product.api.ProductSkuQueryApi
com.mallagent.module.product.api.dto.SkuSnapshot
com.mallagent.module.product.api.dto.SkuAvailability
com.mallagent.module.product.service.ProductSkuQueryApiImpl   # 只读实现
```

- `SkuSnapshot` 包含 skuId、spuId、skuCode、spuName、imageUrl、price、specText、availability。
- 购物车只依赖接口，不感知商品 Mapper 与实体。
- 商品包现有 Service、状态机、可见性规则保持不变。

库存向订单、支付、售后提供进程内 API：

```text
com.mallagent.module.inventory.api.InventoryStockApi
com.mallagent.module.inventory.api.dto.StockCommand
com.mallagent.module.inventory.api.dto.StockRestoreCommand
com.mallagent.module.inventory.api.dto.StockSnapshot
```

- 订单/支付/售后只依赖 `InventoryStockApi`，禁止直接引用库存 Mapper、实体或 Service 实现。
- 库存 API 使用 `REQUIRED` 传播，加入调用方事务；调用方负责订单状态机、商品可购买校验和有限重试。
- 管理端库存接口位于 `com.mallagent.module.inventory.controller`，通过 HTTP 暴露。

订单与支付契约（MVP 简化版已实现）：

```text
com.mallagent.module.cart.api.CartCheckoutApi          # 订单锁定/清理购物车
com.mallagent.module.user.api.UserAddressQueryApi      # 订单读取收货地址快照
com.mallagent.module.order.api.OrderPaymentApi        # 支付锁定订单、回写已支付
```

- 订单通过 `ProductSkuQueryApi` 重新读取当前价格，通过 `InventoryStockApi.lock/release` 锁定/释放库存。
- 支付通过 `InventoryStockApi.deduct` 扣减库存，通过 `OrderPaymentApi` 读取订单和更新状态。
- 购物车、用户地址、订单、支付之间不直接访问对方 Mapper/Entity/Service。

后续物流、售后模块需要通过订单状态机协作时，再增加对应 `api` 契约，不提前创建。

## 5. 数据所有权

| 数据 | 事实来源 | 缓存/副本 | 说明 |
| --- | --- | --- | --- |
| 用户、角色、权限、地址 | MySQL | 无 | 普通业务数据 |
| 商品、SKU、规格 | MySQL | Redis 缓存分类树、商品详情 | 缓存失效后回源 |
| 购物车条目 | MySQL | 无 | 查询直接读 MySQL，商品信息实时读取 |
| 库存余额与库存流水 | MySQL | 无 | `stock_sku` 为当前状态，`stock_flow` 为不可变流水；不使用 Redis |
| 订单、订单明细、模拟支付单 | MySQL | 无 | 订单与支付状态以 MySQL 为准；库存扣减/释放由订单事务驱动 |
| 优惠券（未实现） | MySQL | 仅辅助缓存 | MVP 阶段不使用 Redis 作为权威数据 |
| 幂等记录 | MySQL | 无 | 唯一索引是最终防线 |

Redis Key 统一格式：`mallagent:{module}:{biz}:{id}`。缓存必须设置 TTL。

## 6. 横切能力

- 安全：JWT 无状态认证，Spring Security 过滤链，方法级权限；商品列表/详情/公开评价允许未登录浏览，其余用户端接口默认要求登录。管理后台前端按 `/users/me` 返回的权限码显示入口和按钮，但真正权限始终由后端 `@PreAuthorize` 校验；普通用户访问 `/admin` 会被前端重定向，后端仍返回 403。
- 统一响应：`Result<T>`，业务码 0 表示成功；HTTP 状态码保留语义。
- 异常：`BusinessException` + `ErrorCode`，全局异常处理不暴露堆栈。
- 链路：`traceId` 贯穿响应与日志。
- 数据库迁移：Flyway，禁止修改已执行脚本。
- 缓存：Cache-Aside，写库提交后删除缓存，TTL 兜底。
- 消息：生产端确认、消费端手动 ACK、失败重试进入死信、消费幂等。
- 定时任务：Spring Scheduling；订单超时扫描基于数据库 `created_at`，逐单使用订单行锁和状态复核，多实例扫描不会重复释放库存。

## 7. 部署形态

- 本地：Docker Compose 提供 MySQL 8、Redis 7、RabbitMQ 3.13、Nacos 3.0.3；Windows 脚本提供 Gateway 模式（`start-dev-gateway.ps1`）和单体兼容模式（`start-dev.ps1`）。
- Docker 完整部署：Compose 包含 MySQL、Redis、RabbitMQ、Nacos、mall-app、mall-gateway、frontend；宿主机前端 `8088`、Gateway `18082/18083`；Nginx 将 `/api/` 反向代理到 `gateway:8080`，SPA 路由回落到 `index.html`。mall-app 不映射宿主端口。
- 后端：多 Maven 模块构建，`mall-app` 和 `mall-gateway` 生成两个可执行 JAR（`mall-app/target/mall-app-0.0.1-SNAPSHOT.jar`、`mall-gateway/target/mall-gateway-0.0.1-SNAPSHOT.jar`）；开发库与测试库隔离。
- Nacos：`mallagent-dev` namespace、`MALLAGENT` group；`mall-app`/`mall-gateway` 注册；`mallagent-common.yaml` 只承载非敏感配置。
- 前端：`frontend/` 下的 Vue 3 + Vite 应用，包含用户端与管理后台（`/admin/**`）。开发时 Vite `5173` 通过 `/api` 代理到 Gateway `8080`；生产构建输出 `frontend/dist`，由 Nginx 把 `/api` 转发到 Gateway。
- 生产演进：Phase 3 起按 `docs/microservices/migration-plan.md` 逐服务剥离；当前仍是单体业务，不提前引入 Feign/数据库拆分。

## 8. 演进原则

- 先完成交易闭环，再考虑性能与拆分。
- 新增模块必须先定义数据所有权与依赖方向。
- 跨模块需求优先通过 `api` 契约解决；不得为了省事直接跨模块查表。
- 核心设计（状态机、事务边界、幂等、并发）先出方案，确认后编码。
