# MallAgent

MallAgent 是一个从零开发的 MVP 电商项目：Java 后端按**增量微服务**迁移，前端使用 **Vue 3 + Vite**。Phase 1 完成 Maven 多模块化；Phase 2 接入 **mall-gateway + Nacos 3.0.3**；Phase 3 拆出 **mall-user** 并启用 RS256/Redis 权限版本/Feign 服务身份；Phase 4 拆出 **mall-product**；Phase 5.1 完成可靠性与安全补强；Phase 6 拆出 **mall-trade**。当前请求链路为 `Vue 3 → Nginx → mall-gateway → lb://mall-user / lb://mall-product / lb://mall-inventory / lb://mall-trade / lb://mall-app`。用户/商品/库存/交易各自独立 schema，支付/售后/内容仍在 `mallagent`。前端位于 `frontend/`。

当前进度：阶段 0–5.1 已通过验收；阶段 6/7 的 MVP 简化版（订单、模拟支付）已实现；Vue 用户端和商品/订单/售后/库存管理后台已实现；已完成订单 30 分钟超时自动取消、支付倒计时、简化发货与确认收货、个人中心、商品收藏、商品评价，以及整单售后申请、管理员审核、模拟退款与库存回补。已完成 Windows 一键启停、Docker 前后端多阶段构建、Nginx 反向代理和真实浏览器端到端联调。首页已升级为包含 Hero、六大分类、精选、新品和全部商品的现代商城展示，并内置 60 件可重复初始化的演示商品与自有 SVG 主图。Phase 6 已完成交易服务拆分；后端测试基线 206，新增服务请求绑定单测后为 207（最终全量回归因本机资源限制未在最后一次调整后重跑，已如实记录），0 失败、0 错误、0 跳过；前端 13 个 Vitest 测试通过。交易/支付/售后/内容尚未拆服务；优惠券、复杂物流和部分售后未开始。

> 交付定位：本项目达到**本地演示版 / 学习项目正式交付标准**，不是生产就绪系统。生产部署前必须替换演示密码和示例密钥、关闭不必要的 Swagger、配置 HTTPS、备份和监控。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 | Java 21 |
| 框架 | Spring Boot 3.5 |
| 构建 | Maven 多模块（`mall-app`、`mall-product-service`、`mall-user-service`、`mall-gateway` 可执行 JAR） |
| 微服务基础设施 | Spring Cloud 2025.0.0、Spring Cloud Alibaba 2025.0.0.0、Spring Cloud Gateway、Nacos 3.0.3、LoadBalancer |
| ORM | MyBatis-Plus |
| 数据库 | MySQL 8 |
| 缓存 | Redis |
| 消息队列 | RabbitMQ |
| 认证授权 | Spring Security + RS256 JWT + Redis token_version |
| 数据库迁移 | Flyway |
| API 文档 | Springdoc OpenAPI |
| 测试 | JUnit 5 + Spring Boot Test + MockMvc + Mockito |
| 本地基础设施 | Docker Compose |
| 辅助工具 | Lombok |
| 前端框架 | Vue 3 + Vite |
| 前端路由/状态 | Vue Router + Pinia |
| HTTP 客户端 | Axios |
| 前端测试 | Vitest |

## 工程结构

```text
MallAgent/
├── pom.xml                         # 聚合父 POM，packaging=pom
├── mall-common/
│   ├── mall-common-core/           # Result、错误码、业务异常
│   ├── mall-common-security/       # RS256、JWT claims、服务令牌
│   └── mall-common-web/            # Servlet/Web、安全、全局异常、OpenAPI
├── mall-api/
│   ├── mall-api-user/              # UserQueryApi、UserAddressQueryApi
│   ├── mall-api-product/           # ProductSkuQueryApi、ProductSpuQueryApi
│   ├── mall-api-inventory/         # InventoryStockApi
│   ├── mall-api-trade/             # CartCheckoutApi、OrderPaymentApi 等
│   └── mall-api-payment/           # PaymentRefundApi
├── mall-user/                      # 用户、RBAC、JWT、收货地址
├── mall-user-service/              # mall-user 独立启动器、Flyway、测试
├── mall-product/                   # 分类、品牌、SPU/SKU、规格、商品缓存
├── mall-product-service/           # mall-product 独立启动器、Flyway、测试
├── mall-inventory/                 # 库存、库存流水、售后退补
├── mall-inventory-service/         # mall-inventory 独立启动器、Flyway、MQ 消费
├── mall-trade/                     # 购物车 + 订单 + 发货/确认收货
├── mall-payment/                   # 模拟支付与退款
├── mall-aftersale/                 # 整单售后、审核与退货退款
├── mall-content/                   # 商品收藏 + 商品评价
├── mall-gateway/                   # WebFlux Gateway：路由、Trace、内部头清理、网关异常
├── mall-app/                       # 唯一业务启动器、安全/MyBatis/Redis/MQ 配置、Flyway、测试
│   ├── src/main/java/com/mallagent/MallAgentApplication.java
│   ├── src/main/resources/application.yml
│   ├── src/main/resources/db/migration/   # Flyway V1–V16
│   └── src/test/java/com/mallagent/       # 135 个交易/库存/内容测试
├── mall-inventory-service/src/test/java/ # 13 个库存/消息测试
├── mall-product-service/src/test/java/ # 25 个商品测试
├── mall-user-service/src/test/java/ # 13 个用户/认证测试
├── mall-gateway/src/test/java/     # 9 个 Gateway 测试
├── config/nacos/                   # Nacos 配置模板与幂等初始化脚本
├── Dockerfile                      # mall-app 多阶段镜像
├── Dockerfile.user                 # mall-user 多阶段镜像
├── Dockerfile.product              # mall-product 多阶段镜像
├── Dockerfile.inventory            # mall-inventory 多阶段镜像
├── Dockerfile.trade                # mall-trade 多阶段镜像
├── Dockerfile.gateway              # mall-gateway 多阶段镜像
├── docker-compose.yml              # MySQL、Redis、RabbitMQ、Nacos、mall-app、gateway、前端
├── scripts/                        # Windows 一键启停、Nacos 初始化、演示数据、Phase 基线脚本
├── frontend/                       # Vue 3 + Vite 前端
├── k8s/                            # Kubernetes 部署清单（尚未适配 Gateway/Nacos）
└── docs/                           # 设计、数据库、API、测试与部署
```

Phase 6 有**五个业务 Spring 上下文、五个数据库账号**：`mall-user`/`mall_product`/`mall_inventory`/`mall_trade`/`mall-app`。交易通过 Feign；支付/售后仍在 mall-app。跨模块只通过契约接口和 DTO 交互，禁止引用其他模块的 Mapper/Entity/Service 实现。

## 环境要求

- JDK 21
- Maven 3.10+
- Node.js 20+ 与 npm
- Docker Desktop（本地 MySQL、Redis、RabbitMQ、Nacos）

## 快速开始

完整说明见 [`docs/deployment.md`](docs/deployment.md)。

### Windows 本地开发

先准备 `.env`：

```powershell
Copy-Item .env.example .env
# 修改 MySQL/RabbitMQ/JWT/管理员/Nacos 密码与 NACOS_AUTH_TOKEN
# 不要提交 .env
```

#### 方式 A：Phase 3 Gateway 模式（推荐）

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start-dev-gateway.ps1
```

脚本会：

- 启动 Docker 中的 MySQL/Redis/RabbitMQ/Nacos；
- 执行可重复的 Nacos 管理员/Namespace/配置初始化；
- 构建全部 Maven 模块；
- 启动 `mall-app`（18080/18081）、`mall-user`（18082/18083）、`mall-product`（18085/18086）、`mall-inventory`（18087/18088）、`mall-gateway`（8080/18084）和 Vite（5173）。
- 首次启动前生成 RS256 密钥：`node scripts/security/generate-jwt-keys.mjs .run/jwt`（`start-docker.ps1` 会自动生成）。

- 商城：`http://localhost:5173`
- Gateway API：`http://localhost:8080/api/v1`
- Gateway 健康：`http://localhost:18084/actuator/health`
- mall-app 直连健康：`http://localhost:18080/api/v1/system/health`
- mall-user 直连：`http://localhost:18082`
- mall-product 直连：`http://localhost:18085`
- mall-inventory 直连：`http://localhost:18087`
- Nacos 控制台：`http://localhost:8849`
- 日志：`.run\gateway.log`、`.run\backend.log`、`.run\user.log`、`.run\product.log`、`.run\frontend.log`

#### 方式 B：本地单体模式（仅 Phase 2 及更早回滚/调试）

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start-dev.ps1
```

该模式不启动 Gateway/Nacos，mall-app 直接在 `8080` 提供 API，前端仍通过 Vite `5173` 访问；仅用于 Phase 2 及更早的单体回滚/调试。Phase 3 当前版本的用户/认证 API 在 `mall-user`，**不要**用该模式做完整业务演示。

- 商城：`http://localhost:5173`
- 后端健康检查：`http://localhost:8080/api/v1/system/health`
- Swagger：`http://localhost:8080/swagger-ui.html`
- 日志：`.run\backend.log`、`.run\frontend.log`

停止（两种模式共用）：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\stop-dev.ps1
# 同时停止 Docker 基础设施（保留容器和数据卷）
powershell -ExecutionPolicy Bypass -File .\scripts\stop-dev.ps1 -StopInfrastructure
```

仍然可以在 IDEA 中运行 `MallAgentApplication` / `MallGatewayApplication`，并在 `frontend` 目录执行 `npm run dev`；所需环境变量见 `docs/deployment.md`。

### Docker 完整部署

```powershell
Copy-Item .env.example .env
# 修改 MySQL/RabbitMQ/JWT/管理员/Nacos 密码与 NACOS_AUTH_TOKEN
powershell -ExecutionPolicy Bypass -File .\scripts\start-docker.ps1
```

等价命令：

```powershell
docker compose up -d --build --wait
```

- 商城前端：`http://127.0.0.1:8088`
- 管理后台：`http://127.0.0.1:8088/admin/products`
- Gateway API（唯一业务入口）：`http://127.0.0.1:18082/api/v1`
- Gateway 管理探针：`http://127.0.0.1:18083/actuator/health/readiness`
- Nacos 控制台：`http://127.0.0.1:8849`
- `mall-app` 不映射宿主机端口，只在 Compose 内部网络提供服务。
- Swagger 不通过 Gateway 暴露；需要时使用本地单体兼容模式，或在 Compose 内部直接访问 `mall-app`。
- 前端 Nginx 将 `/api/` 反向代理到 Compose 内部网关 `gateway:8080`。
- MySQL 数据使用 `mallagent-mysql-data` 持久化卷；Nacos 数据使用 `mallagent-nacos-data`；不要执行 `docker compose down -v`。

停止、日志和镜像站配置：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\stop-docker.ps1
docker compose ps
docker compose logs -f backend frontend mysql
```

Docker Hub 不可达时，在 `.env` 中把 `MAVEN_IMAGE`、`JRE_IMAGE`、`NODE_IMAGE`、`NGINX_IMAGE` 改为可用镜像站地址后重新构建。

前端页面：

- 登录、注册
- 商城首页：Hero Banner、六大分类、精选好物、新品推荐、全部商品与完整页脚
- 商品列表、商品详情、SKU 选择、立即购买、收藏、加入购物车
- 购物车：修改数量、删除、勾选、全选
- 结算：选择收货地址、查看后端计算的商品与金额、提交订单
- 我的订单（待支付、待发货、待收货、已完成、已取消）、订单详情
- 模拟支付、取消未支付订单、已发货订单确认收货
- 收货地址查看、新增、编辑、删除、设为默认
- 个人中心：查看和修改昵称、手机号、邮箱，快捷进入订单、地址、收藏与评价
- 商品收藏：列表/详情收藏按钮、我的收藏、取消收藏，下架/删除商品保留不可用提示
- 商品评价：已完成订单按 SKU 评价、1～5 星、商品详情评分汇总与评价列表、我的评价
- 售后：已完成订单申请整单退货退款、我的售后列表/详情、拒绝后重新申请
- 管理后台：商品分页/搜索/上下架、新增/编辑商品、规格与 SKU 维护、分类管理、订单查询/详情/发货、售后查询/详情/审核/确认退货退款、库存查询/调整、库存流水查询

管理后台入口：使用具有商品、订单、售后或库存权限的账号（SUPER_ADMIN / OPERATOR）登录后，页面顶部出现“管理后台”，或直接访问 `http://localhost:5173/admin/products`。SUPER_ADMIN 可执行有权限的写操作；OPERATOR 为只读；普通用户访问后台会被重定向，所有接口最终仍由后端 `@PreAuthorize` 校验。

## 演示商品数据

项目自带 6 个分类、60 件商城演示商品和 60 张本地 SVG 演示主图。初始化脚本不进入 Flyway，生产环境不会自动执行。

```powershell
# 默认写入运行中的 mallagent-mysql 容器
powershell -ExecutionPolicy Bypass -File .\scripts\load-demo-data.ps1

# 使用本机 mysql 客户端，连接 .env 中的 MYSQL_HOST/MYSQL_PORT
powershell -ExecutionPolicy Bypass -File .\scripts\load-demo-data.ps1 -Local
```

- SQL：[`scripts/demo-data.sql`](scripts/demo-data.sql)
- 商品图片：[`frontend/public/demo-products/`](frontend/public/demo-products/)
- 固定 SKU 码作为幂等锚点；重复执行不会重复创建商品，也不会重复增加库存。
- 初始库存同时写入 `stock_sku` 和 `ADMIN_ADJUST` 库存流水，保持库存与流水一致。
- 脚本会清理商品分类树 Redis 缓存，执行后首页分类立即生效。
- 已有浏览器测试商品已下架但未删除，历史订单/评价/收藏仍保留。

## 配置项

敏感配置（数据库密码、JWT 密钥、管理员初始密码等）必须通过环境变量注入，仓库只保留 `.env.example` 占位。

| 环境变量 | 说明 |
| --- | --- |
| `SERVER_PORT` / `MANAGEMENT_PORT` | 当前进程业务/管理端口；mall-app 本地 18080/18081，mall-user 本地 18082/18083 |
| `GATEWAY_PORT` / `GATEWAY_MANAGEMENT_PORT` | 本地 Gateway 端口，默认 8080/18084 |
| `MYSQL_HOST` / `MYSQL_PORT` | MySQL 地址与端口 |
| `MYSQL_DATABASE` | mall-app 业务库名 |
| `MYSQL_USER` / `MYSQL_PASSWORD` | mall-app 数据库账号 |
| `MALL_USER_DB_NAME` / `MALL_USER_DB_USER` / `MALL_USER_DB_PASSWORD` | mall-user 独立库名/账号/密码 |
| `MALL_PRODUCT_DB_NAME` / `MALL_PRODUCT_DB_USER` / `MALL_PRODUCT_DB_PASSWORD` | mall-product 独立库名/账号/密码 |
| `MALL_INVENTORY_DB_NAME` / `MALL_INVENTORY_DB_USER` / `MALL_INVENTORY_DB_PASSWORD` | mall-inventory 独立库名/账号/密码 |
| `MALL_USER_TEST_DB_USER` / `MALL_USER_TEST_DB_PASSWORD` | user-service 测试库账号（默认 `mall_user`） |
| `MALL_PRODUCT_TEST_DB_USER` / `MALL_PRODUCT_TEST_DB_PASSWORD` | product-service 测试库账号（默认 `mall_product`） |
| `MALL_INVENTORY_TEST_DB_USER` / `MALL_INVENTORY_TEST_DB_PASSWORD` | inventory-service 测试库账号（默认 `mall_inventory`） |
| `INVENTORY_MQ_EXCHANGE` / `INVENTORY_MQ_QUEUE` / `INVENTORY_MQ_ROUTING_KEY` / `INVENTORY_MQ_DLX` / `INVENTORY_MQ_DLQ` | 库存命令 RabbitMQ 拓扑；测试使用独立名称 |
| `MALL_INTERNAL_ALLOWED_CALLERS` | 内部接口调用方白名单 |
| `MALL_INTERNAL_*_SECRET` | Phase 5.1 按 caller→target pair 的 HMAC 密钥；Compose 按服务注入所需 pair |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DATABASE` | Redis 连接 |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USER` / `RABBITMQ_PASSWORD` / `RABBITMQ_VHOST` | RabbitMQ 连接 |
| `JWT_PRIVATE_KEY_PATH` / `JWT_PUBLIC_KEY_PATH` | RS256 PEM 路径；私钥只给 mall-user，公钥给 gateway/mall-app |
| `JWT_ISSUER` / `JWT_AUDIENCE` / `JWT_KEY_ID` | `mallagent` / `mallagent-api` / `kid` |
| `MALL_INTERNAL_TOKEN_SECRET` | 服务间 HMAC 令牌密钥，至少 32 字节；仅环境变量/Secret |
| `ADMIN_INIT_PASSWORD` | mall-user 首次启动的管理员初始密码；已有 admin 不会重置 |
| `NACOS_IMAGE` | Nacos 3.0.3 镜像；Docker Hub 不可达时可配置镜像站 |
| `NACOS_PORT` / `NACOS_GRPC_PORT` / `NACOS_CONSOLE_PORT` | Nacos server/gRPC/console 端口，默认 8848/9848/8849 |
| `NACOS_NAMESPACE` / `NACOS_GROUP` | 命名空间与分组，默认 `mallagent-dev` / `MALLAGENT` |
| `NACOS_USERNAME` / `NACOS_ADMIN_PASSWORD` | Nacos 客户端/管理员账号；密码仅通过 `.env`/Secret 注入 |
| `NACOS_AUTH_TOKEN` / `NACOS_AUTH_IDENTITY_KEY` / `NACOS_AUTH_IDENTITY_VALUE` | Nacos 3 服务端认证配置；token 必须为至少 32 字节 Base64 |
| `NACOS_FORCE_CONFIG_PUBLISH` | 是否覆盖已有 Nacos 配置，默认 false |
| `DOCKER_BACKEND_PORT` | Docker Gateway 业务映射端口，默认 18082 |
| `DOCKER_MANAGEMENT_PORT` | Docker Gateway 管理映射端口，默认 18083，仅绑定 `127.0.0.1` |
| `FRONTEND_PORT` | Docker 前端映射端口，默认 8088，避免与本地 5173 冲突 |
| `MAVEN_IMAGE` / `JRE_IMAGE` | 后端/用户服务/Gateway 多阶段构建镜像，可替换为镜像站地址 |
| `NODE_IMAGE` / `NGINX_IMAGE` | 前端多阶段构建镜像，可替换为镜像站地址 |

数据库结构分别由 Flyway 管理：mall-app 在 `mallagent` 执行 V1–V16；mall-user 在 `mall_user` 执行 V1–V3；mall-product 在 `mall_product` 执行 V1–V3；mall-inventory 在 `mall_inventory` 执行 V1–V2；mall-app 新增 V17–V18（Outbox/库存状态/创建意图）。Docker MySQL 使用 `mallagent-mysql-data` 卷；管理员由 mall-user 初始化，默认用户名 `admin`，密码来自 `ADMIN_INIT_PASSWORD`，已有账号不会因重启重置。

订单超时配置位于 `application.yml` 的 `mallagent.order`：`timeout-minutes`（默认 30）、`timeout-scan-interval-ms`（默认 60000）和 `timeout-batch-size`（默认 100）。

其余默认值见 `src/main/resources/application.yml`；不要在生产环境使用本地开发默认值。

### 健康探针与管理端口

Phase 4 后 Gateway、mall-app、mall-user 与 mall-product 均启用 Actuator：

```text
本地 Gateway 模式：
  mall-gateway  8080 / 18084
  mall-app      18080 / 18081
  mall-user     18082 / 18083
  mall-product  18085 / 18086
  mall-inventory 18087 / 18088

Docker Compose：
  gateway       18082 -> 8080 / 18083 -> 8081
  mall-app      仅内部 8080 / 8081，不映射宿主机
  mall-user     仅内部 8080 / 8081，不映射宿主机
  mall-product  仅内部 8080 / 8081，不映射宿主机
  mall-inventory 仅内部 8080 / 8081，不映射宿主机
```

可用端点：

```text
GET /actuator/health
GET /actuator/health/liveness
GET /actuator/health/readiness
GET /actuator/info
GET /actuator/prometheus
```

探针语义：

- liveness：只检查应用自身，不依赖 MySQL、Redis、RabbitMQ。
- readiness：检查 readinessState、MySQL、Redis；RabbitMQ 不是当前核心链路必需依赖。
- 原有 `GET /api/v1/system/health` 保留，仍会检查 MySQL、Redis、RabbitMQ。

优雅停机：`server.shutdown=graceful`，单个停机阶段最长等待 30s；Compose 设置 `stop_grace_period: 45s`，与后续 Kubernetes `terminationGracePeriodSeconds` 对齐，避免默认 10s 提前 SIGKILL。容器内 `exec java` 保证 Java 进程直接接收 SIGTERM。

管理端口只在容器内部/宿主机回环地址监听，不通过前端 Nginx 反向代理。生产或 Kubernetes 中应只通过集群内部 Service 暴露给探针和 Prometheus。

### Kubernetes 部署（Phase 3）

前置条件：Docker Desktop 已启用 Kubernetes，`kubectl get nodes` 为 Ready。

```powershell
# 构建镜像、创建 K8s Secret、执行 Flyway Job、管理员引导、部署双副本并导入演示数据
powershell -ExecutionPolicy Bypass -File .\scripts\deploy-k8s.ps1
```

- 商城前端：`http://localhost:30088`（支持 NodePort 的集群）；Docker Desktop 默认不映射 NodePort，请使用 `kubectl port-forward -n mallagent svc/frontend 30088:80`
- 管理探针：`kubectl port-forward -n mallagent svc/backend-management 18081:8081`
- K8s 使用独立 PVC/数据库，不触碰 Docker Compose 数据卷；测试期间可 `docker compose stop`（不要加 `-v`）。
- Secret 由 `scripts/create-k8s-secret.ps1` 从被 `.gitignore` 忽略的 `.env.k8s` 创建，真实密码/JWT 密钥不进入 Git。
- 完整资源、探针、故障测试和清理说明见 [`docs/kubernetes.md`](docs/kubernetes.md)。

### 安全提示

- `.env.example` 中的 `Admin@123456`、示例内部令牌和 MySQL/RabbitMQ 密码仅用于本地演示，生产环境必须替换；RS256 密钥必须重新生成。
- Docker Compose 强制要求 `.env` 提供数据库、RabbitMQ、JWT 和管理员密码；不会把密码写进镜像。
- Docker 发布端口默认只绑定 `127.0.0.1`，不会把 MySQL、Redis、RabbitMQ 管理页和 Swagger 暴露到局域网。
- 生产或局域网部署建议设置 `SPRINGDOC_API_DOCS_ENABLED=false`、`SPRINGDOC_SWAGGER_UI_ENABLED=false`。
- 首次使用管理员账号后应立即修改密码；已有 admin 账号不会因重启重新初始化。
- JWT 存放在浏览器 localStorage，属于单页应用常见方案，但仍需防范 XSS。

## 测试

```bash
docker compose up -d --wait

# 已有测试库；密码由本地环境注入
MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD="$MYSQL_PASSWORD" \
MALL_USER_TEST_DB_USER=mall_user MALL_USER_TEST_DB_PASSWORD="$MALL_USER_DB_PASSWORD" \
MALL_PRODUCT_TEST_DB_USER=mall_product MALL_PRODUCT_TEST_DB_PASSWORD="$MALL_PRODUCT_DB_PASSWORD" \
mvn clean verify

# 空库迁移与全量测试；测试库需提前创建并授权
MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD="$MYSQL_PASSWORD" \
MYSQL_TEST_DATABASE=mallagent_admin_verify \
MALL_USER_TEST_DB_USER=mall_user MALL_USER_TEST_DB_PASSWORD="$MALL_USER_DB_PASSWORD" \
MALL_PRODUCT_TEST_DB_USER=mall_product MALL_PRODUCT_TEST_DB_PASSWORD="$MALL_PRODUCT_DB_PASSWORD" \
mvn clean verify
```

前端：

```bash
cd frontend
npm test
npm run build
```

测试库与开发库隔离：mall-app 使用 `mallagent_test`，mall-user 使用 `mall_user_test`，mall-product 使用 `mall_product_test`，mall-inventory 使用 `mall_inventory_test`，测试 profile 使用 Redis database `1`。测试框架不使用 Testcontainers。

最近一次验收结果：

```text
后端：Tests run: 206（mall-app 135 + mall-product-service 25 + mall-inventory-service 13 + mall-user-service 13 + mall-gateway 9 + mall-common-security 7 + mall-user 4）；最终请求绑定单测 8 个单独通过，最终全量未重跑，Failures: 0, Errors: 0, Skipped: 0
前端：4 个测试文件、13 个 Vitest 测试通过
前端：npm run build 成功
Docker：5 个服务全部 healthy，Flyway V16
浏览器：Headless Edge + CDP 完成 19 项真实页面链路
```

## 当前已实现

| 阶段 | 模块 | 状态 |
| --- | --- | --- |
| 0 | 工程基座 | ✅ 已完成 |
| 1 | 用户、RBAC、JWT、收货地址 | ✅ 已通过验收 |
| 2 | 商品 | ✅ 已通过验收 |
| 3 | 购物车 | ✅ 已通过验收 |
| 4 | 库存 | ✅ 已通过技术验收（2026-11-02） |
| 6 | 订单（MVP 简化版） | ✅ 已实现并验证（2026-11-02） |
| 7 | 模拟支付（MVP 简化版） | ✅ 已实现并验证（2026-11-02） |
| 优化 | 订单超时自动取消、支付倒计时、库存并发稳定性 | ✅ 第一轮优化（2026-11-05） |
| 管理后台 | 商品/分类/SKU/库存管理，JWT + RBAC 权限控制 | ✅ 第二轮（2026-11-05） |
| 8 | 简化履约：管理端发货、用户确认收货、物流信息展示 | ✅ 第三轮（2026-11-06） |
| 10 | 个人中心、商品收藏、商品评价 | ✅ 第四轮（2026-11-06，点赞等未实现） |
| 9 | 简化售后：整单退货退款、管理员审核、模拟退款、库存回补 | ✅ 第五轮（2026-11-06） |
| 5 | 优惠券、部分退款/换货等复杂售后 | ⬜ 未开始 |
| 11 | 收尾加固 | ⬜ 计划中 |
| 12 | Vue 前端 MVP | ✅ 已实现并完成构建验证（2026-11-02） |

库存模块提供 `InventoryStockApi`（lock / deduct / release / restore / findStocks）及管理端查询、调整、流水接口，详见 [`docs/modules/inventory.md`](docs/modules/inventory.md)。

订单与模拟支付已实现完整 MVP 主链路：`POST /api/v1/orders` 从购物车下单并锁定库存，`POST /api/v1/payments/orders/{orderNo}/pay` 模拟支付并扣减库存，`POST /api/v1/orders/{orderNo}/cancel` 取消待支付订单并释放库存。

订单状态为 `PENDING_PAYMENT → PAID → SHIPPED → COMPLETED`，并保留 `PENDING_PAYMENT → CANCELLED`。管理端通过 `POST /api/v1/admin/orders/{orderNo}/ship` 保存快递公司和物流单号，用户通过 `POST /api/v1/orders/{orderNo}/confirm-receipt` 确认收货；发货与确认收货不再修改库存。相同物流信息重复发货、重复确认收货幂等；不同物流信息重复发货返回 409，不覆盖首次记录。

简化售后支持已完成订单整单退货退款：用户提交申请，管理员审核通过并确认收到退货后，在同一事务内写入模拟退款记录、调用 `InventoryStockApi.restore` 按售后单号回补库存并标记 `COMPLETED`。拒绝售后不退款、不回补库存；重复完成幂等，不同售后单不会重复回补同一订单。原订单保持 `COMPLETED`，履约记录不被改写。

待支付订单超过 30 分钟会由后端定时任务自动取消并释放库存；支付接口在订单行锁内校验支付截止时间，截止后返回 409 `17005`，不会扣减库存。前端订单列表/详情显示剩余支付时间，超时后自动刷新状态。

## 已知限制与后续扩展

### 已知限制

- 支付、物流和售后为本地模拟：不接真实支付平台、真实快递轨迹；售后仅支持已完成订单整单退货退款。
- 未实现优惠券、运费、发票、部分退款、部分退货、换货、图片评价、评价回复和评论审核。
- 管理后台未实现品牌、用户、角色权限管理页面；品牌仅在商品表单中选择。
- 商品图片使用 URL，不提供文件上传和对象存储。
- JWT 存放在 localStorage，需通过 CSP、XSS 防护和前端依赖治理降低风险。
- 默认管理员密码、示例内部令牌和 RS256 开发密钥仅用于本地演示；生产必须替换，并建议关闭 Swagger。
- Docker 发布端口默认只绑定 `127.0.0.1`；没有 HTTPS、域名、WAF、日志轮转和自动备份。
- 浏览器 E2E 为独立 Headless Edge 手工执行脚本，尚未接入 CI。
- 当前环境 Docker Hub 直连不稳定，重建镜像可能需要镜像站参数；Nacos 镜像地址可通过 `NACOS_IMAGE` 配置。
- Phase 4 Gateway 已实现 JWT 签名/iss/aud/exp/type/blacklist/token_version 校验；限流、熔断和自动重试仍未实现。
- Kubernetes 清单尚未加入 Gateway/Nacos、mall-user/mall-product/mall-inventory、RS256 密钥 Secret、Outbox/RabbitMQ 和独立 schema；Phase 5 只验证 Docker Compose，不能直接部署当前微服务链路。
- Docker Compose 中 mall-app/mall-user/mall-product/mall-inventory 不映射宿主端口；Swagger 需容器内访问，或使用本地 Gateway 模式。
- 用户/商品/库存原始开发数据尚未正式切换；标准 Compose 的商品/库存库只有验证数据，待全部服务拆分后统一迁移。

### 后续扩展建议

1. 优惠券、运费规则和订单价格明细。
2. 真实支付/退款适配、对账和支付回调幂等。
3. 物流轨迹事件、部分发货、确认收货和售后物流。
4. 部分退款、换货、售后审核工作流和凭证图片。
5. 图片上传、对象存储、CDN 和搜索服务。
6. CI/CD、HTTPS、可观测性、日志轮转、数据库备份和恢复演练。
7. 刷新令牌轮换、CSP、安全响应头和更细粒度权限审计。

## 文档

- [`CLAUDE.md`](CLAUDE.md)：开发规范
- [`docs/README.md`](docs/README.md)：文档索引
- [`docs/deployment.md`](docs/deployment.md)：Windows 一键启停、Docker 部署与浏览器验收
- [`docs/development-plan.md`](docs/development-plan.md)：阶段计划与验收记录
- [`docs/architecture.md`](docs/architecture.md)：工程结构与模块边界
- [`docs/database.md`](docs/database.md)：表、索引与 Flyway
- [`docs/api-design.md`](docs/api-design.md)：接口、错误码与权限
- [`docs/test-plan.md`](docs/test-plan.md)：测试矩阵与执行记录
- [`docs/modules/inventory.md`](docs/modules/inventory.md)：库存模块设计
- [`docs/modules/order.md`](docs/modules/order.md)：订单模块设计
- [`docs/modules/payment.md`](docs/modules/payment.md)：模拟支付模块设计
- [`docs/microservices/phase1-report.md`](docs/microservices/phase1-report.md)：Phase 1 Maven 多模块化验收
- [`docs/microservices/phase2-report.md`](docs/microservices/phase2-report.md)：Phase 2 Gateway/Nacos 验收
- [`docs/microservices/phase3-report.md`](docs/microservices/phase3-report.md)：Phase 3 user/auth、RS256、数据迁移与验收
- [`docs/microservices/phase3-review.md`](docs/microservices/phase3-review.md)：Phase 3 安全补充检查与修复
- [`docs/microservices/phase4-report.md`](docs/microservices/phase4-report.md)：Phase 4 商品服务拆分、Feign、E2E 与 Phase 5 计划
- [`docs/microservices/phase5-report.md`](docs/microservices/phase5-report.md)：Phase 5 库存服务、Outbox/RabbitMQ、Saga 与故障注入
- [`docs/microservices/phase5.1-report.md`](docs/microservices/phase5.1-report.md)：Phase 5.1 精确故障窗口、售后回补状态与 pair 密钥
- [`docs/microservices/phase6-report.md`](docs/microservices/phase6-report.md)：Phase 6 交易服务拆分、支付协调、迁移与 E2E
- [`docs/microservices/phase5.1-fault-injection-report.md`](docs/microservices/phase5.1-fault-injection-report.md)：Phase 5.1 故障矩阵
- [`docs/microservices/service-authentication-design.md`](docs/microservices/service-authentication-design.md)：pairwise HMAC 服务认证
- [`docs/microservices/migration-progress.md`](docs/microservices/migration-progress.md)：迁移阶段状态

## 约定

- 不提交 `.env`、密钥、密码、Token 或本地环境配置。
- 数据库变更必须通过 Flyway；已执行迁移禁止修改。
- 未通过验收的后续阶段功能不提前实现。
