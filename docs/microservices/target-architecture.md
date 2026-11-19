# 目标微服务架构

> 适用范围：微服务化改造的目标形态与关键技术决策。
> 前置文档：[`current-architecture-analysis.md`](current-architecture-analysis.md)、[`module-dependency-analysis.md`](module-dependency-analysis.md)。
> 本文只做设计，不包含实施代码；实施顺序见 [`migration-plan.md`](migration-plan.md)。

---

## 0. 设计目标与非目标

### 0.1 目标

1. 在**不推倒重写**的前提下，把模块化单体演进为可独立部署、独立扩缩容的微服务。
2. 保留 Java 21、Spring Boot 3.5、MyBatis-Plus、MySQL、Redis、RabbitMQ、Flyway、Vue 3、Docker Compose。
3. 对外 API 路径、请求参数、响应结构、错误码、权限码保持兼容。
4. 服务边界清晰，依赖方向为 DAG，不为微服务而过度拆分。
5. 交易链路（下单、支付、取消、售后）具备可解释的分布式一致性方案，而不是“拆完再说”。
6. 作为 Java 后端工程实践与面试展示项目，每个技术决策都能说明“为什么”。

### 0.2 非目标（本阶段不做）

- 不接入真实支付/物流渠道。
- 不引入 Elasticsearch、Sentinel、Seata、RocketMQ、Kafka。
- 不实现优惠券、部分退款、换货等新业务功能。
- 不追求生产级多机房、异地容灾、全链路压测。
- 不把单体拆成十几个“纳米服务”；服务数量控制在个位数。

---

## 1. 技术版本矩阵（锁定）

### 1.1 版本选择

| 组件 | 版本 | 选择理由 |
| --- | --- | --- |
| JDK | 21 | 保持现有技术栈；Spring Boot 3.5 / Spring Cloud 2025.0 支持 JDK 17–24 |
| Spring Boot | **3.5.16（不变）** | 用户要求优先保持 Boot 版本不变 |
| Spring Cloud | **2025.0.0（官方矩阵基线）** | 2025.0.x（Northfields）是 Boot 3.5.x 对应的 release train；官方 SCA 矩阵行对应 2025.0.0。可使用 2025.0.x 的补丁版本（如 2025.0.3），但属于补丁级选择，必须在阶段 0 烟测并记录；2025.1.x 面向 Boot 4.x，禁止使用 |
| Spring Cloud Alibaba | **2025.0.0.0** | 官方对齐 Spring Cloud 2025.0.x / Boot 3.5.x；其 BOM 管理的 `nacos-client` 为 3.0.3 |
| Nacos Server | **3.0.3** | 与 SCA 2025.0.0.0 的 `nacos-client 3.0.3` 保持同一大版本；Nacos 2.x 与 3.x 客户端跨大版本存在配置读取兼容问题 |
| Spring Cloud Gateway | 由 2025.0.0 BOM 管理（4.3.x） | 统一入口、路由、JWT、Trace、CORS |
| OpenFeign | 由 BOM 管理（4.3.x） | 服务间声明式调用 |
| Spring Cloud LoadBalancer | 由 BOM 管理 | 与 Nacos Discovery 配合 |
| MyBatis-Plus | 3.5.18.1（不变） | 现有 ORM |
| MySQL | 8.0 | 现有数据库 |
| Redis | 7.x | 现有缓存/令牌存储 |
| RabbitMQ | 3.13 | 现有 MQ；本阶段先保留，事件驱动在后期启用 |
| Flyway | Boot 3.5 管理版本 | 每服务独立 schema + 独立迁移历史 |
| Springdoc | 2.10.0（不变） | 每服务 OpenAPI；网关可选聚合 |
| JJWT | 0.12.7（不变） | JWT 签发/解析 |
| Maven | 3.10+ | 多模块构建 |

### 1.2 兼容性依据

- Spring Cloud 官方 release train 与 Boot 的对应关系：`2025.0.x → Boot 3.5.x`，`2025.1.x → Boot 4.x`。
- Spring Cloud Alibaba 2025.0.0.0 的 BOM 对齐 Spring Cloud 2025.0.x、Boot 3.5.x，并管理 `nacos-client 3.0.3`；官方矩阵行是 Spring Cloud 2025.0.0。
- 因此当前组合为：

```text
JDK 21
  └─ Spring Boot 3.5.16
       └─ Spring Cloud 2025.0.0
            └─ Spring Cloud Alibaba 2025.0.0.0
                 └─ Nacos Client 3.0.3  ⇄  Nacos Server 3.0.3
```

**禁止事项**：

- 不使用 Spring Cloud 2025.1.x（Boot 4.x 方向）。
- 不使用 SCA 2025.1.0.0（其 `nacos-client 3.1.1` 面向更高版本组合）。
- 不把 Nacos Server 2.x 与 SCA 2025.0.0.0 的 client 3.0.3 混用；如必须使用 2.x server，需要显式排除并降级 client 到 2.5.x，且需重新验证配置加载。
- 不在未验证的情况下升级 MyBatis-Plus、Springdoc、JJWT。

参考：

- Spring Cloud 项目页：<https://spring.io/projects/spring-cloud>
- Spring Cloud Alibaba 版本说明：<https://sca.aliyun.com/docs/2025.x/overview/version-explain/>
- Spring Cloud 版本对应关系：<https://spring.io/projects/spring-cloud#overview>

> 阶段 0 必须做一次最小烟测：Boot 3.5.16 + Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3，验证服务注册、配置拉取、Feign 调用、Gateway 路由四项，再进入实施。若改用 2025.0.x 的补丁版本（如 2025.0.3），需在同一烟测中验证并记录选择理由。

### 1.3 核心依赖清单

| 模块 | 依赖 |
| --- | --- |
| `mall-common-core` | `slf4j-api`、`jjwt-api/impl/jackson`、Jackson（可选） |
| `mall-common-web` | `spring-boot-starter-web`、`validation`、`security`、`mybatis-plus-spring-boot3-starter`、`springdoc`；Redis/RabbitMQ 配置使用 `@ConditionalOnClass`，避免未引入 starter 的服务启动失败 |
| `mall-api-*` | `spring-cloud-openfeign-core`、`jakarta.validation-api`、Jackson annotations |
| `mall-gateway` | `spring-cloud-starter-gateway`（2025.0 线也可用 `spring-cloud-starter-gateway-server-webflux`，以 BOM 实际 artifact 为准）、`spring-cloud-starter-alibaba-nacos-discovery`、`spring-cloud-starter-alibaba-nacos-config`、`spring-cloud-starter-loadbalancer`、`spring-boot-starter-actuator`、`micrometer-registry-prometheus`、`spring-boot-starter-data-redis-reactive`（黑名单） |
| 业务服务 | `spring-cloud-starter-openfeign`、`spring-cloud-starter-alibaba-nacos-discovery`、`spring-cloud-starter-alibaba-nacos-config`、`spring-cloud-starter-loadbalancer`、`spring-boot-starter-actuator`、`micrometer-registry-prometheus`、`flyway-core`、`flyway-mysql`、`mysql-connector-j`，以及 `mall-common-web` |
| 需要 Redis 的服务 | `spring-boot-starter-data-redis`（user/product/trade 等按需） |
| 需要 MQ 的服务（trade/payment/aftersale） | `spring-boot-starter-amqp` + Outbox 表；其他服务不引入 |

> 版本全部由根 `pom.xml` 的 `dependencyManagement` 管理；禁止在子模块硬编码版本。

---

## 2. 服务划分

### 2.1 最终服务集合

| 服务 | 职责 | 数据 schema | 对外路径 | 依赖 |
| --- | --- | --- | --- | --- |
| `mall-gateway` | 统一入口、路由、JWT 校验、Trace、CORS、限流（可选） | 无 | 所有 `/api/v1/**` | 所有服务（仅 HTTP） |
| `mall-user` | 用户、认证、RBAC、收货地址、管理员用户/角色/权限 | `mall_user` | `/api/v1/auth/**`、`/api/v1/users/me/**`、`/api/v1/admin/users|roles|permissions/**` | 无 |
| `mall-product` | 分类、品牌、SPU、SKU、规格、商品缓存、商品管理 | `mall_product` | `/api/v1/products/**`、`/api/v1/admin/product/**` | 无 |
| `mall-inventory` | 库存余额/流水、锁定/扣减/释放/回补、管理端库存 | `mall_inventory` | `/api/v1/admin/inventory/**` | product（只读展示） |
| `mall-trade` | 购物车 + 订单 + 订单超时 + 发货/确认收货 | `mall_trade` | `/api/v1/cart/**`、`/api/v1/orders/**`、`/api/v1/admin/orders/**` | user、product、inventory |
| `mall-payment` | 模拟支付、退款、支付对账 | `mall_payment` | `/api/v1/payments/**` | trade、inventory |
| `mall-aftersale` | 售后申请/审核/拒绝/确认退货退款 | `mall_aftersale` | `/api/v1/after-sales/**`、`/api/v1/admin/after-sales/**` | trade、payment、inventory、user |
| `mall-content` | 商品收藏、商品评价 | `mall_content` | `/api/v1/favorites/**`、`/api/v1/reviews/**`、`/api/v1/products/{spuId}/reviews` | product、trade、user |

公共模块：

| 模块 | 内容 |
| --- | --- |
| `mall-common/mall-common-core` | `Result`、`PageResult`、`ErrorCode`、`BusinessException`、常量、JWT 编解码（JJWT，无 Servlet 依赖） |
| `mall-common/mall-common-web` | Servlet 过滤器、全局异常、MyBatis-Plus/Redis/RabbitMQ/OpenAPI 配置、Header 认证过滤器、Feign 拦截器 |
| `mall-api/mall-api-user` | `UserQueryApi`、`UserAddressQueryApi` + DTO + Feign 接口 |
| `mall-api/mall-api-product` | `ProductSkuQueryApi`、`ProductSpuQueryApi` + DTO + Feign 接口 |
| `mall-api/mall-api-inventory` | `InventoryStockApi` + DTO + Feign 接口 |
| `mall-api/mall-api-trade` | `OrderPaymentApi`、`OrderAfterSaleQueryApi`、`OrderReviewQueryApi` + DTO + Feign 接口 |
| `mall-api/mall-api-payment` | `PaymentRefundApi` + DTO + Feign 接口 |

> `mall-aftersale` 与 `mall-content` 目前没有其他服务调用，不建 API 子模块；避免“每个服务一个 API 模块”的形式主义。

### 2.2 与用户初始提案的差异

| 初始提案 | 目标方案 | 原因 |
| --- | --- | --- |
| `mall-cart` + `mall-order` | 合并为 `mall-trade` | 购物车只被订单依赖；`CartCheckoutApi` 是 `MANDATORY`，拆分破坏下单原子性和购物车行锁；合并减少一个服务、一条分布式链路 |
| `favorite` 在 user、`review` 在 product | 新增 `mall-content` | review 放 product 会造成 `product→order/user` 与 `order→product` 的服务级循环；favorite 放 user 会让用户域依赖商品域；内容服务是叶子，边界更干净 |
| 一个 `mall-common` | `common-core` + `common-web` | 网关是 WebFlux，不能依赖 Servlet 过滤器/全局异常；拆分避免类路径冲突 |
| 一个 `mall-api` | 按消费方拆子模块 | 防止所有服务共享一个巨大 DTO 模块，形成“分布式单体” |

### 2.3 备选方案

#### 备选 A：保留独立 `mall-cart`

适用于“必须展示购物车独立服务”的场景。需要：

- `mall-cart` 提供 `POST /internal/cart/checkout/lock`：返回结算令牌 + 条目快照，并在 Redis 写入 `mallagent:cart:checkout:{userId}`（`SET NX PX`）。
- 订单服务创建订单时携带结算令牌；购物车服务在订单确认后 `commit` 删除条目，失败时 `cancel` 释放令牌。
- 购物车条目增加 `checkout_token` / `checkout_at`，其他结算请求排除被占用的条目。
- 订单服务不能依赖购物车行锁，需要处理“订单已建、购物车未清”的补偿。

**代价**：多一个服务、多两个内部接口、多一套 Redis 锁和补偿逻辑；下单链路从 1 个本地事务 + 1 个远程调用变成 2 个远程调用 + 补偿。除非面试/教学明确要求独立购物车服务，否则不推荐。

#### 备选 B：content 并入 trade

把 `user_favorite`、`product_review` 放进 `mall_trade`。依赖上可行（trade 已依赖 user/product），但交易服务会承担内容展示与评价逻辑，职责变宽。仅在“服务数量必须更少”时采用。

#### 备选 C：先不拆库存

把库存留在交易服务内，避免第一个写链路 Saga。但会失去“库存独立扩缩容/独立故障域”的微服务价值，也与用户目标（完整 Spring Cloud 电商）不符。不推荐。

---

## 3. 逻辑架构

```mermaid
flowchart TB
    FE[Vue 3 前端] -->|/api/v1| GW[mall-gateway :8080]

    GW -->|/auth /users /admin/users| U[mall-user :8081]
    GW -->|/products /admin/product| P[mall-product :8082]
    GW -->|/admin/inventory| I[mall-inventory :8083]
    GW -->|/cart /orders /admin/orders| T[mall-trade :8084]
    GW -->|/payments| PAY[mall-payment :8085]
    GW -->|/after-sales /admin/after-sales| AS[mall-aftersale :8086]
    GW -->|/favorites /reviews /products/*/reviews| CT[mall-content :8087]

    U --> UDB[(mall_user)]
    P --> PDB[(mall_product)]
    I --> IDB[(mall_inventory)]
    T --> TDB[(mall_trade)]
    PAY --> PAYDB[(mall_payment)]
    AS --> ASDB[(mall_aftersale)]
    CT --> CTDB[(mall_content)]

    T -.Feign.-> U
    T -.Feign.-> P
    T -.Feign.-> I
    PAY -.Feign.-> T
    PAY -.Feign.-> I
    AS -.Feign.-> T
    AS -.Feign.-> PAY
    AS -.Feign.-> I
    AS -.Feign.-> U
    CT -.Feign.-> P
    CT -.Feign.-> T
    CT -.Feign.-> U

    GW -.服务发现/配置.-> N[Nacos 3.0.3]
    U -.注册/配置.-> N
    P -.注册/配置.-> N
    I -.注册/配置.-> N
    T -.注册/配置.-> N
    PAY -.注册/配置.-> N
    AS -.注册/配置.-> N
    CT -.注册/配置.-> N

    T -.Outbox/事件.-> MQ[(RabbitMQ)]
    PAY -.Outbox/事件.-> MQ
    AS -.Outbox/事件.-> MQ
```

---

## 4. 端口与进程规划

### 4.1 本地/Compose

| 服务 | 业务端口 | 管理端口 | 宿主暴露 |
| --- | --- | --- | --- |
| gateway | 8080 | 9080 | `127.0.0.1:8081`（保持现有 Docker 后端端口） |
| user | 8081 | 9081 | 不暴露 |
| product | 8082 | 9082 | 不暴露 |
| inventory | 8083 | 9083 | 不暴露 |
| trade | 8084 | 9084 | 不暴露 |
| payment | 8085 | 9085 | 不暴露 |
| aftersale | 8086 | 9086 | 不暴露 |
| content | 8087 | 9087 | 不暴露 |
| frontend | 80 | - | `127.0.0.1:8088` |
| nacos | 8848 / 9848 / 8080（console） | 9848 | `127.0.0.1:8848`、`127.0.0.1:8849→8080`、`127.0.0.1:9848` |
| mysql | 3306 | - | `127.0.0.1:3307` |
| redis | 6379 | - | `127.0.0.1:6379` |
| rabbitmq | 5672 / 15672 | - | `127.0.0.1:5672`、`127.0.0.1:15672` |

> Nacos 3.x 的控制台默认端口是 8080，与网关业务端口冲突；Compose 将 console 映射到宿主 8849，避免冲突。

### 4.2 生产/K8s

- 每个服务一个 `Deployment` + `Service`（ClusterIP）。
- 只有 `mall-gateway` 通过 Ingress/NodePort 暴露；其他服务仅集群内访问。
- 每个服务独立 `readiness/liveness`，管理端口单独 Service 供 Prometheus 抓取。
- Nacos 使用独立 StatefulSet/Deployment；生产建议 3 节点集群 + 外部 MySQL 存储。
- 数据库先共用 MySQL 实例、独立 schema/账号；后续可按服务拆实例。

---

## 5. 工程结构

```text
MallAgent/
├── pom.xml                              # parent：版本管理、模块聚合
├── mall-common/
│   ├── pom.xml
│   ├── mall-common-core/
│   └── mall-common-web/
├── mall-api/
│   ├── pom.xml
│   ├── mall-api-user/
│   ├── mall-api-product/
│   ├── mall-api-inventory/
│   ├── mall-api-trade/
│   └── mall-api-payment/
├── mall-gateway/
├── mall-user/
├── mall-product/
├── mall-inventory/
├── mall-trade/
├── mall-payment/
├── mall-aftersale/
├── mall-content/
├── mall-app/                            # 过渡期聚合启动器，最终删除
├── frontend/                            # 不变
├── docs/                                # 增加 microservices/
├── docker/                              # MySQL 初始化脚本按 schema 拆分
├── k8s/                                 # 每服务 Deployment/Service
└── scripts/                             # 启停、数据迁移、验收脚本
```

### 5.1 每个业务服务的包结构

```text
com.mallagent.<service>
├── <Service>Application.java
├── controller/          # 公开 HTTP；只做校验、转换、调用 service
├── internal/            # /internal/** 内部 API；供 Feign 调用
├── service/             # 业务编排 + Saga 协调
├── entity/              # 仅本服务表
├── mapper/              # 仅本服务表
├── dto/                 # 本服务公开 DTO
├── enums/
├── error/
├── config/
└── client/              # Feign 客户端（来自 mall-api-*）
```

### 5.2 `mall-api-*` 结构

```text
com.mallagent.api.product
├── ProductSkuQueryApi.java       # 纯契约接口（提供方实现）
├── ProductSkuQueryClient.java    # @FeignClient(name="mall-product", path="/internal")，消费方注入
├── ProductSpuQueryApi.java
├── ProductSpuQueryClient.java
└── dto/
    ├── SkuSnapshot.java
    ├── SpuSnapshot.java
    └── SkuAvailability.java
```

> 契约与 Feign 客户端分离：`*Api` 是纯 Java 接口，提供方实现并暴露 `/internal/**`；`*Client` 标注 `@FeignClient`，只由消费方引入。避免提供方扫描到自己的 Feign 客户端，也便于契约测试。

规则：

- 只放 Feign 接口、DTO、错误码常量。
- 不依赖任何服务的 `entity/mapper/service`。
- 不把 `MultipartFile`、`HttpServletRequest` 等 Web 对象放进 API。
- 每个 DTO 字段变更视为契约变更，必须更新契约测试。

### 5.3 过渡期 `mall-app`

- 阶段 1–2 保留：依赖所有业务模块，作为唯一可启动应用，保证测试和前端不变。
- 每拆出一个服务，`mall-app` 对应模块的 Controller 下线，`api` 实现替换为 Feign 适配器。
- 所有服务拆完后删除 `mall-app` 与旧包，避免“两套代码”。

---

## 6. 网关设计

### 6.1 路由表

| 顺序 | Path 断言 | 目标 | 说明 |
| --- | --- | --- | --- |
| 1 | `/api/v1/auth/**` | `lb://mall-user` | 注册/登录/刷新/登出 |
| 2 | `/api/v1/users/me/**` | `lb://mall-user` | 当前用户信息/地址 |
| 3 | `/api/v1/admin/users/**`、`/api/v1/admin/roles/**`、`/api/v1/admin/permissions/**` | `lb://mall-user` | RBAC 管理 |
| 4 | `/api/v1/products/*/reviews` | `lb://mall-content`（Phase 4 实际为 `lb://mall-app`） | **必须在商品通配之前** |
| 5 | `/api/v1/products/**` | `lb://mall-product` | 分类/列表/详情 |
| 6 | `/api/v1/admin/product/**` | `lb://mall-product` | 商品管理 |
| 7 | `/api/v1/admin/inventory/**` | `lb://mall-inventory` | 库存管理 |
| 8 | `/api/v1/cart/**` | `lb://mall-trade` | 购物车 |
| 9 | `/api/v1/orders/**`、`/api/v1/admin/orders/**` | `lb://mall-trade` | 订单 |
| 10 | `/api/v1/payments/**` | `lb://mall-payment` | 支付 |
| 11 | `/api/v1/after-sales/**`、`/api/v1/admin/after-sales/**` | `lb://mall-aftersale` | 售后 |
| 12 | `/api/v1/favorites/**`、`/api/v1/reviews/**` | `lb://mall-content` | 收藏/评价 |
| 13 | `/api/v1/system/health` | `mall-gateway` 本地 | 保留原健康检查路径 |
| 14 | `/internal/**` | **拒绝** | 内部 API 不允许外部访问 |
| 15 | `/actuator/**` | **拒绝**（除本机管理端口） | 管理端点不通过网关 |

> 路径冲突说明：`/api/v1/products/{spuId}/reviews` 同时匹配商品通配。Spring Cloud Gateway 按路由顺序匹配，必须把评价路由放在商品路由之前；阶段 0 用 `curl` 验证。

Spring Cloud Gateway 4.3.0 使用新配置键（Phase 0 烟测发现旧键会给出兼容警告）：

```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          routes:
            - id: mall-product
              uri: lb://mall-product
              predicates:
                - Path=/api/v1/products/**
```

> 新配置禁止使用 `spring.cloud.gateway.routes`；旧键仅作过渡兼容。

### 6.2 网关职责

- **认证**：解析 `Authorization: Bearer`，校验签名、`iss`、`exp`、`type=access`、Redis 黑名单。
- **身份注入**：向下游注入 `X-User-Id`、`X-Username`、`X-Token-Version`、`X-Roles`、`X-Permissions`；**先删除客户端伪造的同名头**。
- **公开白名单**：`/auth/register|login|refresh`、`GET /api/v1/products/**`、`GET /api/v1/products/*/reviews`、`/api/v1/system/health`、OpenAPI（如开启）。
- **Trace**：读取或生成 `X-Trace-Id`，写入 MDC，向下游传递。
- **CORS**：集中在网关配置，允许来源从配置读取，禁止 `*` + credentials。
- **响应**：不修改业务响应体；401/403 使用与现有 `Result` 相同的结构。
- **限流（可选）**：基于 Redis 的令牌桶，仅对登录/下单等敏感接口；非本阶段必做。

### 6.3 下游服务的身份处理

每个业务服务引入 `mall-common-web` 的 `HeaderAuthenticationFilter`：

```text
请求到达服务
  -> 如果是 /internal/**：校验 X-Internal-Token，构造系统身份或透传用户身份
  -> 如果是 /api/v1/**：
       - 公开接口：允许匿名
       - 其他接口：校验 Bearer JWT，构造 JwtUserPrincipal
  -> SecurityContext authorities 来自 JWT claims
```

- Phase 3 实际：Gateway 校验 JWT 后只透传 `Authorization`，**不注入**普通 `X-User-*`/`X-Roles`/`X-Permissions`；业务服务必须独立校验 JWT 和资源归属。
- 每个服务的 `SecurityConfig` 仍需复刻自己的公开路径白名单（如商品服务的 `GET /api/v1/products/**`），网关白名单只是第一道边界；不能因为“网关放行”就在服务内全部 `permitAll`。
- 内部 Feign 调用通过 `ServiceTokenFeignInterceptor` 添加 `X-Service-Token` 和 `X-Caller-Service`，不伪造用户身份；`/internal/**` 由服务端 HMAC 过滤器校验。
- 定时任务/系统调用使用服务令牌，不伪造用户。

### 6.4 系统健康检查

保留 `GET /api/v1/system/health`，由网关聚合，避免调用方需要知道服务数量：

```json
{
  "code": 0,
  "data": {
    "status": "UP",
    "application": "mallagent",
    "components": {
      "gateway": "UP",
      "user": "UP",
      "product": "UP",
      "inventory": "UP",
      "trade": "UP",
      "payment": "UP",
      "aftersale": "UP",
      "content": "UP",
      "redis": "UP",
      "rabbitmq": "UP"
    }
  }
}
```

- 网关通过 Actuator readiness 或内部 health 端点检查各服务；单个服务 DOWN 时整体返回 503，响应结构不变。
- MySQL 由各服务 readiness 检查；网关不直接连 MySQL。Redis/RabbitMQ 由使用它们的服务上报，或由网关直接探测（二选一，阶段 2 确定）。
- 该接口仍允许匿名访问，但只返回状态，不返回连接串/版本等敏感信息。

---

## 7. 认证与授权设计

> 最终决策、生命周期与异常策略见 [`architecture-decisions.md`](architecture-decisions.md) ADR-002。Phase 3 已切换为 RS256 + Redis 权限版本 + Gateway 校验，同时业务服务保留独立校验。

### 7.1 Token 设计（RS256）

| Token | 有效期 | 存储 | 失效 |
| --- | --- | --- | --- |
| Access Token | 30m | 浏览器 localStorage | `jti` 黑名单、`token_version`、改密/禁用/权限变更 |
| Refresh Token | 7d | localStorage + Redis `mallagent:auth:refresh:{jti}` | `GETDEL` 一次性消费；版本不匹配拒绝 |

Access Token Claims：

| Claim | 说明 |
| --- | --- |
| `iss` | `mallagent` |
| `aud` | `mallagent-api` |
| `sub` | userId |
| `jti` | 令牌唯一 ID |
| `username` | 用户名 |
| `ver` | 权限版本 `token_version` |
| `type` | `access` |
| `roles` | 角色编码数组，如 `["CUSTOMER"]` |
| `perms` | 权限码数组，如 `["order:info:read"]` |
| `iat` / `exp` | 签发/过期时间 |

- 私钥（PKCS#8）只由 `mall-user` 持有，通过 `JWT_PRIVATE_KEY` 注入；Gateway 只持有公钥 `JWT_PUBLIC_KEY`。
- JWT Header 带 `kid`，支持双公钥滚动；私钥不进入 Nacos 明文、Git、镜像或前端。
- Phase 3 已切换 RS256；旧 HMAC Token 失效，用户重新登录。当前无生产用户数据切换，影响可控。

### 7.2 Gateway 校验与权限版本

```text
1. 解析 Bearer，按 kid 选公钥，校验 RS256 签名
2. 校验 iss/aud/exp/type=access
3. 校验 jti 不在 Redis 黑名单
4. 读取 Redis mallagent:auth:user:ver:{userId}
   - 命中且 token.ver == 当前版本 -> 通过
   - 未命中 -> 调用 mall-user /internal/auth/version/{userId}，回填 Redis
   - 用户服务/Redis 不可用 -> 受保护请求 503（fail closed）
5. 删除客户端伪造的 X-User-* / X-Roles / X-Permissions / X-Token-* / X-Internal-Token
6. 不注入任何普通身份头，只透传 Authorization、X-Request-Id、X-Trace-Id
7. 业务服务再次独立校验 JWT、黑名单和 token_version，并做资源归属/权限校验
```

- Redis 版本 Key：`mallagent:auth:user:ver:{userId}`，TTL 10 分钟。
- DB `sys_user.token_version` 是唯一权威；Redis 只是低延迟缓存。
- 改密、禁用、角色/权限变更：用户服务本地事务内递增 `token_version`；提交后同步 Redis；失败进入重试/Outbox。最大陈旧窗口 = TTL（10 分钟）。
- 高敏感操作（管理端写、支付、退款、售后审核）可配置强制内省，不接受缓存陈旧。
- 登出只黑名单当前 `jti` 并删除 Refresh Token；“退出所有设备”递增 `token_version`。
- Redis/认证基础设施不可用时，受保护请求默认拒绝；公开商品接口不依赖认证。

### 7.3 Token 大小

- 超级管理员约 56 个权限码，JWT 约 2 KB；Nginx `large_client_header_buffers 4 8k` 可承受。
- 监控 Header 大小；超过 4 KB 时改为只放 `roles` + 权限摘要，或 Gateway 内省获取完整权限。
- 不允许把完整地址、手机号、支付凭据放进 Token。

### 7.4 权限码

- 保持现有权限码：`product:*`、`inventory:*`、`order:*`、`aftersale:*`、`system:*`。
- 收藏/评价目前没有管理端权限码；内容服务只要求登录。
- 权限目录统一由用户服务迁移维护；其他服务不在启动时写权限表。
- 前端 `/users/me` 返回的权限码结构不变。

### 7.5 服务间身份与内部 API

- `/internal/**` 仅集群内可达；Compose 不映射业务服务端口；K8s 用 NetworkPolicy 限制；Gateway 显式拒绝 `/internal/**`。
- Gateway 向所有转发请求注入 `X-Internal-Token`；业务服务要求 `/api/v1/**` 也带有效内部令牌，防止绕过 Gateway 直连伪造身份。
- 内部 Feign 使用 HMAC-SHA256(secret, callerService + timestamp + nonce) 或共享随机 Secret + 常量时间比较；5 分钟时间窗防重放；`X-Caller-Service` 用于审计。
- 透传 `X-Trace-Id`、`X-Request-Id`、`X-User-Id`、`X-Roles`、`X-Permissions`；系统任务用 `X-System-Call: true`，不伪造用户。
- 资源归属校验仍由业务服务执行（订单属于当前 userId、地址属于当前用户等）。
- 内部接口不返回敏感字段；`created_by/updated_by` 从 `X-User-Id` 获取，系统任务为 null 或固定系统账号。

---

## 8. Nacos 设计

### 8.1 注册中心

- 每个服务 `spring.cloud.nacos.discovery.server-addr=${NACOS_ADDR}`。
- 服务名：`mall-user`、`mall-product`、`mall-inventory`、`mall-trade`、`mall-payment`、`mall-aftersale`、`mall-content`、`mall-gateway`。
- 网关路由使用 `lb://mall-product` 这类服务名，由 LoadBalancer 从 Nacos 获取实例。
- 命名空间：`mallagent-dev` / `mallagent-test` / `mallagent-prod`；组：`MALLAGENT`。
- 健康检查：Nacos 心跳 + Spring Boot Actuator readiness；不把 RabbitMQ 作为就绪必需依赖（与现状一致）。

### 8.2 配置中心

- Spring Cloud 2025 使用 `spring.config.import`，不再需要 bootstrap starter：

```yaml
spring:
  application:
    name: mall-trade
  config:
    import:
      - optional:nacos:mall-common.yaml?group=MALLAGENT
      - optional:nacos:mall-trade.yaml?group=MALLAGENT
  cloud:
    nacos:
      server-addr: ${NACOS_ADDR:localhost:8848}
      discovery:
        namespace: ${NACOS_NAMESPACE:mallagent-dev}
        group: MALLAGENT
      config:
        namespace: ${NACOS_NAMESPACE:mallagent-dev}
        group: MALLAGENT
        file-extension: yaml
```

- 共享配置：Redis、RabbitMQ、JWT、内部令牌、Feign 超时、日志格式。
- 服务配置：数据源 URL/账号、服务特有参数（`mallagent.order.*`、`mallagent.product.cache.*`、`mallagent.cart.*`）。
- **密钥不进入 Nacos 明文**：数据库密码、JWT Secret、内部令牌通过环境变量/Secret 注入，Nacos 只放非敏感配置或占位符。
- 配置变更需要审计；关键配置（数据源、JWT）变更后重启，不做热更新。

### 8.3 Nacos 3.x 注意事项

- 控制台与 server 端口分离：server 8848，console 8080，gRPC 9848/9849。
- 默认开启控制台鉴权，需要 `NACOS_AUTH_TOKEN`、`NACOS_AUTH_IDENTITY_KEY`、`NACOS_AUTH_IDENTITY_VALUE`；`NACOS_AUTH_TOKEN` 必须是至少 32 字节的 Base64 字符串，不能使用示例值上生产。
- 本地单机模式可使用嵌入式存储；K8s 生产建议外置 MySQL。
- 客户端 3.0.3 与服务端 3.0.3 保持同一大版本。
- Compose 中 console 端口映射到宿主 8849（容器 8080），避免与网关 8080 冲突；server 8848、gRPC 9848 正常映射。
- Phase 2 实际使用：镜像 `${NACOS_IMAGE:-nacos/nacos-server:v3.0.3}`（可配置镜像站）、`mallagent-dev` namespace、`MALLAGENT` group、`mallagent-common.yaml` Data ID；数据/日志使用命名卷持久化。
- 管理员/Namespace/配置初始化由 `config/nacos/init-nacos.sh` 完成，可重复执行；已有管理员密码不被重置，已有配置默认不覆盖。
- 本地 Docker Hub 不可达时只替换 `NACOS_IMAGE`，不改变版本。
- Gateway 的 Nacos Config starter 会默认带入 Druid，已显式排除；Gateway 不得出现 JDBC/连接池依赖。
- Phase 2 Gateway 只做路由/Trace/边界清理；Phase 3 Gateway 接管 JWT 校验，并继续做 Trace/边界清理。
- Phase 4 实际：`mall-product` 已注册并承接商品公开/管理路由；评价仍由 `mall-app` 的 content 模块处理，路由必须先于商品通配。
- Phase 5 实际：`mall-inventory` 已注册，库存管理端路由 `/api/v1/admin/inventory/**` 到 `lb://mall-inventory`；库存内部命令不通过 Gateway。
- 内部服务令牌必须绑定 `target`，接收服务按 `allowedCallers` 白名单校验；`mall-user` 允许 `mall-app,mall-gateway,mall-product`，`mall-product` 只允许 `mall-app`。

---

## 9. 服务间通信

### 9.1 内部 API 清单

| 提供方 | 方法 | 路径 | 幂等/语义 |
| --- | --- | --- | --- |
| user | GET | `/internal/users/{id}` | 只读 |
| user | POST | `/internal/users/batch` | 只读批量 |
| user | GET | `/internal/users/{userId}/addresses/{addressId}` | 只读，校验归属 |
| product | GET | `/internal/products/skus/{id}` | 只读 |
| product | POST | `/internal/products/skus/batch` | 只读批量，上限 200 |
| product | GET | `/internal/products/spus/{id}` | 只读 |
| product | POST | `/internal/products/spus/batch` | 只读批量，上限 200 |
| user | GET | `/internal/auth/version/{userId}` | 只读，token_version 权威值 |
| inventory | POST | `/internal/stocks/lock` | 幂等，`bizNo=orderNo` |
| inventory | POST | `/internal/stocks/deduct` | 幂等，`bizNo=orderNo` |
| inventory | POST | `/internal/stocks/release` | 幂等，`bizNo=orderNo` |
| inventory | POST | `/internal/stocks/restore` | 幂等，`bizNo=afterSaleNo` |
| inventory | GET | `/internal/stocks/orders/{orderNo}` | 只读，供 Saga 对账 |
| trade | POST | `/internal/orders/{orderNo}/begin-pay` | 条件更新 `PENDING → PAYING` |
| trade | POST | `/internal/orders/{orderNo}/mark-paid` | 条件更新 `PAYING → PAID`，幂等 |
| trade | POST | `/internal/orders/{orderNo}/fail-pay` | 条件更新 `PAYING → NONE/FAILED` |
| trade | GET | `/internal/orders/{orderNo}/payment-view` | 只读支付视图 |
| trade | GET | `/internal/orders/{orderNo}/after-sale-view` | 只读售后视图 |
| trade | POST | `/internal/orders/reviewable` | 只读评价资格 |
| payment | GET | `/internal/payments/orders/{orderNo}` | 只读支付快照 |
| payment | POST | `/internal/refunds` | 幂等，`afterSaleNo` |

> 内部路径不经过网关；服务端口不对外暴露；请求必须带 `X-Internal-Token`。

### 9.2 同步调用（OpenFeign）

- 只用于：用户等待的读操作、强一致写操作（库存 TCC）、订单/支付/售后的编排步骤。
- 超时：连接 1s、读取 3s（可按接口覆盖）；禁止无限等待。
- 重试：只对幂等接口重试；最多 2 次，指数退避；非幂等接口不重试。
- 错误解码：把下游 `Result.code/message/httpStatus` 还原为 `BusinessException`；网络错误转为 `SERVICE_UNAVAILABLE`（10503）。
- 熔断/降级：本阶段不引入 Sentinel；用 Feign 超时 + 业务降级（如商品展示不可用时返回缓存/占位）。后续可加 Resilience4j，但需先确认依赖。

### 9.3 异步事件（RabbitMQ + Outbox）

- 本阶段先保留 RabbitMQ；在阶段 10 或后续功能中启用。
- 生产端使用**事务性 Outbox**：业务表与 `outbox_event` 在同一本地事务写入；独立发布器轮询并发送，发送成功后标记。
- 消费端使用 `event_id` 去重表/唯一索引；手动 ACK；失败重试 + DLQ。
- 事件体：`eventId`、`eventType`、`occurredAt`、`version`、`aggregateId`、`payload`。
- 命名：Exchange `mallagent.{service}.exchange`，Queue `mallagent.{service}.{event}.queue`，Routing Key `{service}.{event}`。
- 不依赖消息顺序；需要顺序时用版本号/状态机约束。

### 9.4 同步 vs 异步的选择

| 场景 | 方式 | 原因 |
| --- | --- | --- |
| 下单锁库存 | 同步 TCC | 用户等待结果；库存不足要立即反馈 |
| 支付扣库存 | 同步 Saga | 用户等待支付结果 |
| 取消/超时释放库存 | 同步 + 重试/补偿 | 需要最终释放；可异步重试 |
| 售后退款/回补 | 同步 Saga + 后台重试 | 管理员等待结果；失败可重试 |
| 商品上下架通知 | 异步事件 | 不影响主流程 |
| 订单完成通知/积分 | 异步事件（未来） | 最终一致 |
| 缓存失效 | 本地事务提交后删除 | 不跨服务 |

---

## 10. 数据与缓存

### 10.1 数据库

- 一个 MySQL 实例，7 个 schema：`mall_user`、`mall_product`、`mall_inventory`、`mall_trade`、`mall_payment`、`mall_aftersale`、`mall_content`。
- 每个服务独立数据库账号，只授权本 schema；禁止跨 schema 查询。
- 每个 schema 独立 `flyway_schema_history`。
- 详细拆分见 [`database-split-design.md`](database-split-design.md)。

### 10.2 Redis

| 用途 | Key | 归属 |
| --- | --- | --- |
| Access Token 黑名单 | `mallagent:auth:blacklist:{jti}` | user 写，gateway 读 |
| Refresh Token | `mallagent:auth:refresh:{jti}` | user |
| 登录失败计数 | `mallagent:auth:login:fail:{username}` | user |
| 商品分类树缓存 | `mallagent:product:category:tree:v1` | product |
| 商品详情缓存 | `mallagent:product:spu:detail:v1:{spuId}` | product |
| 购物车结算锁（仅备选独立 cart） | `mallagent:cart:checkout:{userId}` | trade/cart |
| 幂等辅助（可选） | `mallagent:{service}:idem:{key}` | 各服务 |

规则：

- Redis 不是订单、支付、库存、售后的权威数据源。
- 缓存必须 TTL；写库提交后删除；删除失败记日志并依赖 TTL。
- 分布式锁只在数据库约束无法解决时使用；优先数据库条件更新/唯一索引。

### 10.3 数据一致性

- 每个服务内部：本地事务 + 条件更新 + 唯一约束。
- 跨服务：Saga/TCC + Outbox + 对账，详见 [`distributed-consistency-design.md`](distributed-consistency-design.md)。
- 不引入 XA/Seata。

---

## 11. 可观测性

| 能力 | 方案 |
| --- | --- |
| Trace | 网关生成/透传 `X-Trace-Id`；`TraceIdFilter` 写入 MDC；Feign 拦截器透传；MQ 消息头透传 |
| Metrics | 每服务 Actuator + Micrometer Prometheus；管理端口独立 |
| Logs | 统一 pattern，包含服务名、traceId、userId（脱敏）；生产可切 JSON |
| Health | 每服务 liveness/readiness；readiness 检查 DB/Redis；不把 MQ 作为核心依赖 |
| OpenAPI | 每服务 `/v3/api-docs`；网关可选聚合 Swagger UI |
| 告警（建议） | 服务下线、错误率、Saga 卡单数、库存对账差异、DLQ 堆积 |

---

## 12. 部署架构

### 12.1 Docker Compose

新增服务：

```text
mysql, redis, rabbitmq, nacos,
gateway, user, product, inventory, trade, payment, aftersale, content,
frontend
```

- 只有 gateway 暴露 8081（宿主）→ 8080（容器）；其他服务不映射宿主端口。
- frontend Nginx 的 `/api/` 仍指向 `gateway:8080`；前端代码不改。
- 每个服务有独立健康检查；`depends_on` 只依赖基础设施，不互相强依赖（通过 Nacos/重试）。
- 开发期可用 Compose profiles 只启动部分服务（如 `--profile core`）。

### 12.2 Kubernetes

- 每服务一个 Deployment/Service；gateway 通过 Ingress/NodePort 暴露。
- Nacos 独立 Deployment/StatefulSet；生产 3 节点。
- 每服务 ConfigMap/Secret；数据库账号按服务拆分。
- NetworkPolicy：只允许 gateway → 业务服务、业务服务 → 被依赖服务、所有服务 → 基础设施。
- Flyway：每服务启动时执行自己的迁移，或独立 Job（推荐 Job，避免多副本并发迁移）。
- 滚动更新：`maxUnavailable: 0`、`maxSurge: 1`；优雅停机 45s。

### 12.3 构建

- 根 `pom.xml` 聚合；`mvn -pl mall-<service> -am package` 构建单服务。
- Dockerfile 参数化模块名，或每服务一个轻量 Dockerfile。
- Spring Boot layered jar，提高镜像缓存命中。
- 镜像标签使用 Git commit + 版本号；禁止 `latest` 上生产。

---

## 13. 关键设计决策汇总

| 编号 | 决策 | 理由 | 备选 |
| --- | --- | --- | --- |
| D1 | Boot 3.5.16 + Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3 | 官方兼容矩阵；不跨 Boot 大版本 | 升级 Boot 4.x（不在本次范围） |
| D2 | 8 个运行时服务 | 职责清晰、不过度拆分 | 保留 cart 独立（成本高） |
| D3 | cart 并入 trade | `MANDATORY` 事务 + 唯一消费者 + 行锁 | 独立 cart + Redis 锁 |
| D4 | favorite/review 独立 content | 避免 product→order/user 循环 | 放 user/product（不推荐） |
| D5 | 一 MySQL 实例、多 schema、独立账号 | 本地可运行、故障域初步隔离 | 多实例（后续） |
| D6 | JWT 携带 roles/perms，网关注入头 | 避免每服务查用户库；实现简单 | 网关内省 + 缓存 |
| D7 | 权限变更递增 token_version | 立即失效旧令牌 | 等待 Token 过期 |
| D8 | 无 XA/Seata；Saga/TCC + Outbox + 对账 | 可解释、可测试、依赖少 | Seata AT |
| D9 | 公开路径不变；内部 API `/internal/**` | 前端零改动、边界清晰 | 重命名公开 API（破坏兼容） |
| D10 | 每服务独立 Flyway 基线 | 空库可执行、历史隔离 | 共享迁移（跨库耦合） |
| D11 | 过渡期 `mall-app` + API 适配器 | 渐进式绞杀，可回滚 | 大爆炸重写（禁止） |

---

## 14. 架构约束（实施时必须遵守）

1. 服务只能访问自己的 schema；数据库账号按 schema 授权。
2. 服务间只能通过 `mall-api-*` 的 Feign 契约或公开 HTTP 通信；禁止共享 Mapper/Entity/Service。
3. 禁止在本地事务内调用 HTTP/MQ；跨服务写操作使用 Saga/TCC。
4. 所有跨服务写接口必须幂等，幂等键落数据库唯一约束。
5. 公开 API 路径、请求/响应结构、错误码、权限码保持兼容。
6. 不删除测试、不降低断言；跨服务事务测试改为不变量/补偿测试。
7. 新增依赖必须先说明用途、版本兼容性和影响，获得技术负责人确认。
8. 不在本阶段实现新业务功能；迁移完成后再按优先级增加优惠券等。

## Phase 6 实际

`mall-trade` 已注册；Gateway `/api/v1/cart/**`、`/api/v1/orders/**`、`/api/v1/admin/orders/**` -> `lb://mall-trade`。支付/售后仍在 `mall-app`，通过 Feign 访问 trade 内部订单接口。
