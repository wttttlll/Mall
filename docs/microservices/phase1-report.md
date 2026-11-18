# Phase 1 执行报告：Maven 多模块化

> 执行日期：2026-11-18
> 分支：`feature/microservices`
> 起始 HEAD：`cd59fb8`（Phase 0 完成）
> 阶段状态：**Phase 1 完成（待技术负责人签字）**
> 范围：只做 Maven 多模块化；未引入 Gateway/Nacos/Feign、未拆分数据库、未引入 Saga/TCC/Outbox、未新增业务、未修改前端业务逻辑。

---

## 0. 结论摘要

1. 项目已从**单 Maven 模块**迁移为 **18 个 Reactor 项目**：1 个父 POM、`mall-common`（2 个子模块）、`mall-api`（5 个子模块）、8 个业务模块、1 个 `mall-app` 过渡启动器。
2. 仍然只生成一个可执行 JAR：`mall-app/target/mall-app-0.0.1-SNAPSHOT.jar`；业务/公共模块都是普通 JAR。
3. 原有 **168 个后端测试全部通过**，测试类与每类测试数与 Phase 0 完全一致；前端 13 个测试通过，构建成功。
4. OpenAPI：迁移前后均为 **66 个路径**，路径、方法、参数、请求体、响应、状态码、schema **零差异**。
5. 真实业务 E2E 全部通过：健康检查、商品、注册/登录、RBAC、地址、购物车、下单、支付、发货、收货、收藏、评价、售后、取消、超时取消与库存释放。
6. Docker Compose 原有部署方式验证通过：MySQL/Redis/RabbitMQ/后端/前端全部 healthy，Nginx `/api` 正常。
7. 模块依赖图无环；`mall-api-*` 不依赖业务实现；业务模块没有跨模块 Mapper/Entity/Service 引用；`favorite → ProductStatus` 契约泄漏已修复。
8. 业务代码内容只改了一处契约泄漏（`SpuSnapshot.onShelf()` + `FavoriteService` 调用），其余为文件移动和 POM/配置调整。

---

## 1. 实际修改范围

### 1.1 根工程

- 根 `pom.xml`：改为聚合父 POM（`packaging=pom`），统一依赖版本。
- 新增 `mall-app` 模块，作为唯一 Spring Boot 启动器。
- 原 `src/` 整体移动到 `mall-app/src/`；包名、类名、方法签名保持不变。
- 当前 Maven Reactor：18 个项目。

### 1.2 模块清单

| 模块 | 类型 | 职责 |
| --- | --- | --- |
| `mall-common` | pom | 聚合 |
| `mall-common-core` | jar | `Result`、`PageResult`、错误码、业务异常 |
| `mall-common-web` | jar | Servlet/Web 过滤器、全局异常、安全过滤器/JWT、Trace、OpenAPI |
| `mall-api` | pom | API 契约聚合 |
| `mall-api-user` | jar | 用户/地址只读契约 + DTO |
| `mall-api-product` | jar | SKU/SPU 只读契约 + DTO |
| `mall-api-inventory` | jar | 库存写/读契约 + DTO |
| `mall-api-trade` | jar | 购物车/订单支付/售后查询/评价资格契约 + DTO |
| `mall-api-payment` | jar | 退款/支付快照契约 + DTO |
| `mall-user` | jar | 用户、RBAC、JWT 签发、地址、管理员用户/角色/权限 |
| `mall-product` | jar | 分类、品牌、SPU/SKU、规格、商品缓存 |
| `mall-inventory` | jar | 库存余额/流水、锁定/扣减/释放/回补、管理端 |
| `mall-trade` | jar | 购物车 + 订单 + 超时取消 + 发货/确认收货 |
| `mall-payment` | jar | 模拟支付、退款 |
| `mall-aftersale` | jar | 售后申请/审核/完成 |
| `mall-content` | jar | 商品收藏 + 商品评价 |
| `mall-app` | jar（可执行） | 唯一启动器、全局配置、Flyway、测试、健康检查、Flyway 迁移入口 |

### 1.3 最终目录树（摘要）

```text
MallAgent/
├── pom.xml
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
├── mall-user/
├── mall-product/
├── mall-inventory/
├── mall-trade/
├── mall-payment/
├── mall-aftersale/
├── mall-content/
├── mall-app/
│   ├── src/main/java/com/mallagent/MallAgentApplication.java
│   ├── src/main/java/com/mallagent/bootstrap/{system,migration}
│   ├── src/main/java/com/mallagent/framework/config/{SecurityConfig,MybatisPlusConfig,RedisConfig,RabbitMQConfig,SchedulingConfig,AuditMetaObjectHandler}
│   ├── src/main/resources/application.yml
│   ├── src/main/resources/db/migration/       # V1–V16
│   ├── src/test/java/com/mallagent/           # 168 个测试
│   └── src/test/resources/application-test.yml
├── Dockerfile
├── docker-compose.yml
├── frontend/
├── k8s/
├── scripts/
└── docs/
```

源码文件数：迁移前 253 个主代码 Java 文件，迁移后仍为 253 个（common 17 + api 28 + business 197 + app 11）。

---

## 2. Maven 模块依赖图

```text
mall-common-core  (无内部依赖)
mall-common-web   -> mall-common-core

mall-api-user | mall-api-product | mall-api-inventory | mall-api-trade | mall-api-payment
                  (均无内部依赖)

mall-user         -> common-core, common-web, api-user
mall-product      -> common-core, common-web, api-product
mall-inventory    -> common-core, common-web, api-inventory, api-product
mall-trade        -> common-core, common-web, api-trade, api-product, api-inventory, api-user
mall-payment      -> common-core, common-web, api-payment, api-trade, api-inventory
mall-aftersale    -> common-core, common-web, api-trade, api-payment, api-inventory, api-user
mall-content      -> common-core, common-web, api-product, api-trade, api-user

mall-app          -> 8 个业务模块 + common-core/common-web + 5 个 api 模块
```

- 无 Maven 依赖环；`mvn validate` 通过。
- 可执行检查脚本：[`scripts/baseline/check-module-dependencies.mjs`](../../scripts/baseline/check-module-dependencies.mjs)，结果 `MODULE DEPENDENCY CHECK PASS`。
- 依赖树：`scripts/baseline/phase1-dependency-tree.log`。

### 2.1 三类循环依赖的区分与结果

| 类型 | 检查方式 | 结果 |
| --- | --- | --- |
| Maven 编译期依赖环 | 父 POM Reactor 构建 + 检查脚本 DFS | 无环 |
| Spring Bean 依赖环 | 全量 `@SpringBootTest` 上下文启动 + 168 测试 | 无环；未开启 `allow-circular-references` |
| 业务运行时调用环 | import 扫描 + 调用链分析 | 无跨模块实现引用；只通过 API 契约 |

---

## 3. API 契约迁移

### 3.1 已提取的契约

| API 模块 | 契约/DTO | 实现位置 |
| --- | --- | --- |
| `mall-api-user` | `UserQueryApi`、`UserAddressQueryApi`、`UserBrief`、`AddressSnapshot` | `mall-user` |
| `mall-api-product` | `ProductSkuQueryApi`、`ProductSpuQueryApi`、`SkuSnapshot`、`SkuAvailability`、`SpuSnapshot` | `mall-product` |
| `mall-api-inventory` | `InventoryStockApi`、`StockCommand`、`StockItem`、`StockRestoreCommand`、`StockSnapshot` | `mall-inventory` |
| `mall-api-trade` | `CartCheckoutApi`、`OrderPaymentApi`、`OrderAfterSaleQueryApi`、`OrderReviewQueryApi` + DTO | `mall-trade` |
| `mall-api-payment` | `PaymentRefundApi`、`PaymentSnapshot`、`RefundCommand`、`RefundResult` | `mall-payment` |

- 契约仍是**本地 Java 接口**，没有 `@FeignClient`，没有 HTTP 调用。
- 事务传播保持不变：
  - `CartCheckoutApi` 实现仍是 `MANDATORY`；
  - `OrderPaymentApi` 实现仍是 `MANDATORY`；
  - `PaymentRefundApi.refund` 仍是 `MANDATORY`；
  - `InventoryStockApi` 写方法仍是 `REQUIRED`。
- 同一 Spring 上下文内注入，跨模块共享本地事务。

### 3.2 契约泄漏修复

**问题**：`favorite` 直接 import `com.mallagent.module.product.enums.ProductStatus`。

**修复**：

```java
// mall-api-product SpuSnapshot
public boolean onShelf() {
    return "ON_SHELF".equals(status);
}

// mall-content FavoriteService
if (!product.onShelf()) { ... }
boolean available = product.onShelf();
```

- 去掉了对商品模块内部枚举的编译依赖。
- 状态值仍是 `"ON_SHELF"`，业务语义完全一致。
- 这是本阶段唯一一处业务代码内容变更；其余均为移动/POM/装配调整。

---

## 4. 公共模块边界

### 4.1 `mall-common-core`

包含：

- `Result`、`PageResult`
- `ErrorCode`、`CommonErrorCode`
- `BusinessException`

不依赖 Spring Web、MyBatis、数据库、Redis、AMQP。

### 4.2 `mall-common-web`

包含：

- `TraceIdFilter`
- `GlobalExceptionHandler`
- `JwtAuthenticationFilter`、`JwtTokenProvider`、`JwtProperties`、`JwtTokenDetails`
- `SecurityUtils`、`TokenBlacklistService`
- `RestAuthenticationEntryPoint`、`RestAccessDeniedHandler`
- `OpenApiConfig`

依赖：`spring-boot-starter-web`、`security`、`validation`、`data-redis`、`spring-tx`、`springdoc`、JJWT、`mall-common-core`。

**不包含**：MyBatis-Plus、JDBC、数据库连接池、MySQL 驱动、Flyway、AMQP、任何业务实体/Mapper/Service。

验证：`mvn -pl mall-common/mall-common-web -am dependency:tree` 的过滤结果没有 MyBatis/JDBC/AMQP/MySQL/HikariCP。

> 说明：`TokenBlacklistService` 使用 Redis，因此 `common-web` 带 Redis 依赖；这是安全基础设施，不是业务依赖。未来 Gateway 不依赖 `common-web`，会使用独立的 WebFlux 安全实现。

### 4.3 `mall-app` 中的装配配置

以下**没有**放进公共模块，保留在 `mall-app`：

- `SecurityConfig`（应用特定 URL 白名单、AuthenticationManager、PasswordEncoder）
- `MybatisPlusConfig`（`@MapperScan("com.mallagent.**.mapper")`）
- `RedisConfig`、`RabbitMQConfig`、`SchedulingConfig`
- `AuditMetaObjectHandler`
- `MallAgentApplication`
- `bootstrap/system`、`bootstrap/migration`
- `application.yml`、Flyway 迁移、测试资源

---

## 5. 运行时装配

- `MallAgentApplication` 仍在 `com.mallagent`，`@SpringBootApplication` 扫描 `com.mallagent`，因此能扫描所有模块的 `@Component/@Service/@RestController/@Configuration`。
- `@ConfigurationPropertiesScan("com.mallagent")` 仍能发现：
  - `JwtProperties`（common-web）
  - `CartProperties`、`OrderProperties`（trade）
  - `ProductCacheProperties`（product）
  - `AdminProperties`、`AuthProperties`（user）
- `MybatisPlusConfig` 的 `@MapperScan("com.mallagent.**.mapper")` 扫描所有模块 Mapper。
- `SchedulingConfig` 仍启用 `@Scheduled`，`OrderTimeoutScheduler` 正常。
- `SecurityConfig` 仍使用 `UserDetailsServiceImpl`（mall-user）和 JWT 过滤器（common-web）。
- Flyway 仍在 `mall-app` 启动时执行 V1–V16。
- 所有 Controller、Service、Mapper、Entity、DTO、枚举、事务注解、SQL 行为保持原包名/类名/签名。
- 没有引入 `spring.main.allow-circular-references=true`。

---

## 6. 测试结果

### 6.1 后端

```text
命令：mvn clean verify（根目录）
环境：Docker Compose MySQL 3307 / Redis 6379 / RabbitMQ 5672
测试库：mallagent_test
Tests run: 168, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

- 31 个测试类全部执行；逐类测试数与 Phase 0 基线**完全一致**。
- 没有删除测试、没有 `skipTests`、没有修改断言或测试预期。
- 测试仍全部保留在 `mall-app`（符合 Phase 1 策略）。
- 日志：`scripts/baseline/phase1-final-verify.log`（不提交）。

### 6.2 前端

```text
npm test：4 文件、13 测试通过
npm run build：成功（1.41s）
```

### 6.3 测试基线对比

| 项目 | Phase 0 | Phase 1 |
| --- | --- | --- |
| 后端测试 | 168 | 168 |
| 失败/错误/跳过 | 0/0/0 | 0/0/0 |
| 测试类 | 31 | 31 |
| 前端测试 | 13 | 13 |
| 前端构建 | 成功 | 成功 |

---

## 7. OpenAPI 对比

- 迁移前：从 Phase 0 单体导出 `openapi-before-phase1.json`，66 个路径。
- 迁移后：从 `mall-app` 本地 JAR 和 Docker 镜像分别导出，66 个路径。
- 对比脚本：[`scripts/baseline/compare-openapi.mjs`](../../scripts/baseline/compare-openapi.mjs)。

```text
before paths: 66
after  paths: 66
added paths: 0
removed paths: 0
changed operations: 0
components.schemas equal: true
```

- 已排除 `servers`、`info` 等非业务差异。
- 未发现真实 API 差异。

---

## 8. 真实业务 E2E

使用专用数据库 `mallagent_phase1_e2e` 和 Redis database 2，未污染原 `mallagent` 业务数据。脚本：

- [`scripts/baseline/phase1-e2e.mjs`](../../scripts/baseline/phase1-e2e.mjs)
- [`scripts/baseline/phase1-timeout-e2e.mjs`](../../scripts/baseline/phase1-timeout-e2e.mjs)

### 8.1 主链路结果

| 步骤 | 结果 |
| --- | --- |
| 系统健康检查 | database/redis/rabbitmq 均 UP |
| 商品列表/详情 | 60 条商品；SPU=1、SKU=1 |
| 注册/登录 | 成功 |
| `/users/me` | `roles=["CUSTOMER"]` |
| RBAC 越权 | 普通用户访问 `/admin/users` → HTTP 403，code=10002 |
| 创建地址 | 成功 |
| 购物车添加/列表 | 1 条 |
| 创建订单 | `PENDING_PAYMENT` |
| 模拟支付 | `SUCCESS` |
| 管理员登录 | 成功 |
| 发货 | `SHIPPED` |
| 确认收货 | `COMPLETED` |
| 收藏添加/列表 | 成功 |
| 评价创建/商品评价列表 | 成功，评分 5 |
| 售后申请 | `APPLIED` |
| 售后审核 | `APPROVED` |
| 售后完成 | `COMPLETED`，退款 `SUCCESS`，库存回补 `SUCCESS` |
| 取消订单 | `CANCELLED` |

### 8.2 超时取消与库存释放

使用独立启动参数 `timeout-minutes=0`、扫描间隔 2s：

```text
stock before: 79 locked 0
order created: PENDING_PAYMENT
stock locked: 77 locked 2
order after timeout: CANCELLED
stock after: 79 locked 0
TIMEOUT E2E PASS
```

- 超时任务真实执行并取消订单。
- 库存锁定释放，可售库存恢复到下单前。
- 未影响原业务库。

---

## 9. Docker、脚本与 Kubernetes

### 9.1 Dockerfile

已改为多模块构建：

```dockerfile
COPY pom.xml .
COPY mall-common ./mall-common
COPY mall-api ./mall-api
COPY mall-user ./mall-user
COPY mall-product ./mall-product
COPY mall-inventory ./mall-inventory
COPY mall-trade ./mall-trade
COPY mall-payment ./mall-payment
COPY mall-aftersale ./mall-aftersale
COPY mall-content ./mall-content
COPY mall-app ./mall-app
RUN mvn -B -DskipTests -pl mall-app -am package
COPY --from=build /workspace/mall-app/target/mall-app-*.jar /app/app.jar
```

### 9.2 脚本

- `scripts/start-dev.ps1`：
  - 进程识别从 `mallagent-0.0.1-SNAPSHOT.jar` 改为 `mall-app-0.0.1-SNAPSHOT.jar`；
  - JAR 路径改为 `mall-app\target\mall-app-0.0.1-SNAPSHOT.jar`；
  - Maven 构建仍在根目录执行，Reactor 正常。
- `scripts/deploy-k8s.ps1` 仍从根目录执行 `docker build`，Dockerfile 已适配。
- `k8s/20-flyway-job.yaml` 的 `com.mallagent.bootstrap.migration.FlywayMigrationApplication` 包名未变，`/app/app.jar` 路径未变。

### 9.3 Docker Compose 实际验证

```text
docker compose up -d --build --wait
→ mysql/redis/rabbitmq/backend/frontend 全部 healthy
→ 后端 18082 / 管理 18083 / 前端 8088
→ GET /api/v1/system/health -> UP（database/redis/rabbitmq）
→ GET http://127.0.0.1:8088/api/v1/products?pageNum=1&pageSize=1 -> 200，total=60
→ GET http://127.0.0.1:8088/ -> 200
```

### 9.4 Kubernetes

- `kubectl apply --dry-run=client -f k8s/` 通过（Namespace/ConfigMap/StatefulSet/Job/Deployment/Service/PDB 均通过静态校验）。
- **未实际部署到 Kubernetes**；本阶段以 Docker Compose 实际验证为准。K8s 真实部署留待后续阶段。

---

## 10. 业务代码内容差异

| 文件 | 修改 | 原因 | 行为等价性 |
| --- | --- | --- | --- |
| `mall-api-product/.../SpuSnapshot.java` | 新增 `onShelf()` | 移除 favorite 对 product 内部枚举的依赖 | 仍判断 `status == "ON_SHELF"` |
| `mall-content/.../FavoriteService.java` | 改用 `product.onShelf()`；删除 `ProductStatus` import | 修复契约泄漏 | 与 `ProductStatus.ON_SHELF.name().equals(...)` 完全等价 |

其余源文件均为 100% 相似度的 `git mv` 移动；业务逻辑、SQL、事务注解、Controller 路径、DTO 字段未变。

---

## 11. 已知问题与风险

| 问题 | 影响 | 处理 |
| --- | --- | --- |
| K8s 仅静态 dry-run | 未验证真实 Pod 启动 | 后续部署阶段实际验证 |
| `mall-common-web` 含 Redis Token 黑名单 | 公共 Web 模块带安全基础设施 | 未引入 MyBatis/JDBC/AMQP；未来 Gateway 不依赖它 |
| 测试仍全部在 `mall-app` | 业务模块暂无独立测试 | 符合 Phase 1 策略；Phase 3+ 按服务迁移 |
| Surefire 偶发 “kill self fork JVM” 警告 | 构建仍成功 | 持续观察；不影响 168 个测试 |
| `mall-app` 直接依赖 common/api | 测试与全局装配需要 | 不影响模块边界；业务实现仍只通过 API 契约 |
| E2E 数据库 `mallagent_phase1_e2e` 保留 | 本机多一个数据库 | 专用测试库，不影响 `mallagent` |
| Docker Compose 仍在运行 | 占用 18082/18083/8088 | 可按需停止；不影响 Git |

---

## 12. Git 提交与回滚

### 12.1 提交

| 提交 | 内容 |
| --- | --- |
| `1a40e97` | 父 POM + 源码移入 `mall-app` |
| `7ee09e5` | 提取 `mall-common-core/web` |
| `2bb33cd` | 提取 `mall-api-*`，修复 `ProductStatus` 泄漏 |
| `d97aeda` | 提取 `mall-user`、`mall-product` |
| `414c66f` | 提取 `mall-inventory`、`mall-trade` |
| `6baf937` | 提取 `mall-payment`、`mall-aftersale`、`mall-content` |
| `<phase1-docs-commit>` | Docker/脚本/文档/Phase 1 报告 |

### 12.2 标签

- 迁移前基线：`pre-microservices-2026-11-18`
- Phase 0 完成：`phase0-complete-2026-11-18`
- Phase 1 完成：`phase1-complete-2026-11-18`

### 12.3 回滚

- 本阶段无数据库变更、无 API 变更、无部署架构变更。
- 回滚到 `phase0-complete-2026-11-18` 或 `pre-microservices-2026-11-18`，重新 `mvn clean verify` / 重建镜像即可。
- 不需要数据反向复制。

---

## 13. 验收清单

- [x] 根目录 `mvn clean verify` 成功，168/168 测试通过。
- [x] 18 个 Reactor 项目构建成功。
- [x] Maven 模块依赖图无环。
- [x] `mall-api-*` 不依赖业务实现。
- [x] 业务模块无跨模块 Mapper/Entity/Service 引用。
- [x] `favorite → ProductStatus` 泄漏修复。
- [x] 原有 168 个测试逐类执行，数量与 Phase 0 一致。
- [x] 前端 13 个测试通过，构建成功。
- [x] `mall-app` 可执行 JAR 启动，健康检查 UP。
- [x] OpenAPI 66 路径零差异。
- [x] 核心业务 E2E 全部通过。
- [x] 超时取消与库存释放通过。
- [x] Docker Compose 全部 healthy，Nginx `/api` 正常。
- [x] K8s 清单静态 dry-run 通过（未实际部署）。
- [x] 无业务功能删除、无测试删除/弱化、无依赖版本升级。

---

## 14. Phase 2 未开始

本阶段到此停止。未引入 Gateway/Nacos/Feign，未拆分数据库，未引入 Saga/TCC/Outbox。Phase 2 需技术负责人确认后开始。
