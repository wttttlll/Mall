# 微服务迁移计划

> 适用范围：从当前模块化单体到目标微服务的分阶段实施计划。
> 前置文档：[`target-architecture.md`](target-architecture.md)、[`database-split-design.md`](database-split-design.md)、[`distributed-consistency-design.md`](distributed-consistency-design.md)。
> 本文只做计划；未获技术负责人确认前不修改业务源码。
> **Phase 0 已于 2026-11-18 完成并通过验收**，证据见 [`baseline-report.md`](baseline-report.md)、[`migration-progress.md`](migration-progress.md)。下一步从 Phase 1 开始，需技术负责人确认。

---

## 0. 总体策略

### 0.1 绞杀者（Strangler Fig）+ API 适配器

不重写业务，按以下模式逐服务剥离：

1. 把单体改成多 Maven 模块，但仍打成一个 JAR（行为不变）。
2. 加网关和 Nacos，单体注册为 `mall-monolith`，所有流量先经网关。
3. 每拆一个服务：
   - 新建服务工程 + 独立 schema；
   - 复制该域代码与表；
   - 单体中该域的 `api` 实现替换为 Feign 适配器；
   - `mall-app` 移除对该业务实现模块的编译依赖，只保留 `mall-api-*`；
   - 网关把该域公开路径切到新服务；
   - 旧代码保留到阶段验收后删除。
4. 全部拆完后删除单体。

### 0.2 为什么适配器可行

当前跨模块调用已经收敛到 `module.*.api`：

```text
OrderService -> ProductSkuQueryApi (接口)
                    ^
                    ├─ ProductSkuQueryApiImpl（本地实现）
                    └─ ProductSkuQueryApiFeignAdapter（拆产品后新增）
```

只需要切换 Spring Bean，不需要改 `OrderService` 的业务代码。写接口（库存/支付/退款）因为事务语义变化，不能只换适配器，必须在拆库存/支付/售后时改 Saga。

### 0.3 阶段依赖

```text
Phase 0 基线
  -> Phase 1 多模块（单 JAR）
  -> Phase 2 网关 + Nacos（单体在后）
  -> Phase 3 user/auth（2026-11-18 已完成）
  -> Phase 4 product（2026-11-18 已完成）
  -> Phase 5 inventory + Saga/Outbox（2026-11-19 已完成）
  -> Phase 6 trade (cart + order)
  -> Phase 7 payment
  -> Phase 8 aftersale
  -> Phase 9 content
  -> Phase 10 退役单体 + 加固
```

顺序理由：

- `product/user` 是根依赖，先拆；
- `inventory` 是第一个写依赖，必须在此阶段引入 Saga；
- `trade` 依赖前三者，之后拆；
- `payment/aftersale` 依赖 trade/inventory；
- `content` 依赖 trade/product/user，最后拆；
- 单体在所有服务拆完后退役。

### 0.4 时间与工作量估算

| 阶段 | 内容 | 估算（1 人） |
| --- | --- | --- |
| 0 | 基线、版本烟测、契约快照 | 2–3 天 |
| 1 | 多模块化，单 JAR | 3–5 天 |
| 2 | 网关 + Nacos | 3–5 天 |
| 3 | product | 5–7 天 |
| 4 | user/auth | 5–7 天 |
| 5 | inventory + Saga | 7–10 天 |
| 6 | trade | 7–10 天 |
| 7 | payment | 5–7 天 |
| 8 | aftersale | 5–7 天 |
| 9 | content | 3–5 天 |
| 10 | 退役 + 加固 + 验收 | 5–7 天 |
| **合计** | | **50–73 人天** |

> 学习项目可按业余时间拉长；不要为了赶进度跳过阶段验收，尤其是 Phase 5/6。

---

## 1. Phase 0：基线与版本烟测

### 1.1 目标

- 固定当前行为基线，确保后续每一步可对比、可回滚。
- 验证目标版本组合可启动、可注册、可调用、可路由。
- 不改业务代码。

### 1.2 修改范围

| 类型 | 文件/动作 |
| --- | --- |
| 新增 | `docs/microservices/*`（本套文档） |
| 新增 | `scripts/baseline/`：API 快照、测试日志、版本清单 |
| 确认后修改 | `CLAUDE.md`：解除“不引入微服务/注册中心/网关/Nacos”的旧约束，补充本套微服务规范（仅在技术负责人确认后） |
| 不修改 | `src/`、`pom.xml`、`docker-compose.yml` 等 |

### 1.3 步骤

1. 确认 git 工作区：当前有未跟踪的 `k8s/`、`docs/kubernetes.md`、`scripts/create-k8s-secret.ps1`、`scripts/deploy-k8s.ps1`、`bootstrap/migration/`，先确认归属并提交或加入 `.gitignore`，再创建分支。
2. 创建分支 `feature/microservices`，打 tag `pre-microservices-<date>`。
3. 记录基线：
   - `mvn clean verify` 真实输出（测试数、失败数、耗时）；
   - `npm test`、`npm run build`；
   - `docker compose up -d --build --wait` 健康状态；
   - 导出 OpenAPI：`curl http://localhost:8080/v3/api-docs > scripts/baseline/openapi-before.json`；
   - 导出前端 API 调用清单（路径 + 方法 + 请求/响应字段）。
4. 版本烟测（独立最小工程或临时分支，不进主分支）：
   - Boot 3.5.16 + Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3；如改用 2025.0.x 补丁版本，必须同批烟测并记录；
   - 验证：服务注册、配置拉取、Feign 调用、Gateway 路由；
   - 记录启动日志、Nacos 控制台截图、依赖树。
5. 确认 Docker 镜像可用性（Nacos 3.0.3、MySQL、Redis、RabbitMQ）；如 Docker Hub 不可达，准备镜像站/离线 tar。
6. 输出基线报告：`docs/microservices/baseline-report.md`（或 `scripts/baseline/README.md`）。

### 1.4 验证（2026-11-18 实测）

- 后端 `mvn clean verify`：**168 个测试，0 失败、0 错误、0 跳过，BUILD SUCCESS（4:42）**；README 旧记录 167 已由实测 168 取代。
- 前端 `npm test`：4 文件 13 测试通过；`npm run build` 成功（1.61s）。
- 原应用启动：健康检查 database/redis/rabbitmq 均 UP；商品 60 条；注册/登录、`/users/me`、购物车正常。
- 版本烟测：Gateway 路由、Nacos 认证/配置/注册发现、OpenFeign、LoadBalancer、Actuator、Spring Security、WebFlux/Servlet 边界全部通过。
- Nacos 3.0.3 镜像通过 `docker.m.daocloud.io` 拉取成功。
- 详细结果见 [`baseline-report.md`](baseline-report.md)。

### 1.5 风险

| 风险 | 缓解 |
| --- | --- |
| 测试数量与文档不一致 | 以实测为准，更新基线报告 |
| Nacos 镜像拉取失败 | 镜像站/离线 tar；阶段 0 解决，不拖到 Phase 2 |
| SCA 与 Boot 补丁版本不兼容 | 烟测覆盖；必要时锁定 Boot 3.5.x 的具体补丁并记录 |

### 1.6 回滚

- Phase 0 不改代码；删除分支/tag 即可。

---

## 2. Phase 1：多 Maven 模块化（仍单 JAR）

> **已完成 2026-11-18**，实际结果见 [`phase1-report.md`](phase1-report.md)、[`migration-progress.md`](migration-progress.md)。以下保留原计划作为验收基线。

### 2.1 目标

- 把现有包按目标服务边界拆成 Maven 模块。
- 仍然只有一个启动应用 `mall-app`，所有模块在 classpath 上。
- 行为、API、数据库、前端完全不变。

### 2.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 根 `pom.xml` | 改为 `packaging=pom`，聚合模块，统一 `dependencyManagement` |
| 新增 | `mall-common/mall-common-core`、`mall-common/mall-common-web` |
| 新增 | `mall-api/*`（先建空/最小接口模块，Phase 3+ 填充） |
| 新增 | `mall-user`、`mall-product`、`mall-inventory`、`mall-trade`、`mall-payment`、`mall-aftersale`、`mall-content` |
| 新增 | `mall-app`（过渡启动器，依赖所有业务模块） |
| 移动 | `com.mallagent.common` → `mall-common-core` |
| 移动 | `com.mallagent.framework`（Servlet 相关）→ `mall-common-web` |
| 移动 | `com.mallagent.module.user` → `mall-user` |
| 移动 | `com.mallagent.module.product` → `mall-product` |
| 移动 | `com.mallagent.module.cart` + `order` → `mall-trade`（包名暂保留 `com.mallagent.module.*` 或统一改） |
| 移动 | `com.mallagent.module.inventory` → `mall-inventory` |
| 移动 | `com.mallagent.module.payment` → `mall-payment` |
| 移动 | `com.mallagent.module.aftersale` → `mall-aftersale` |
| 移动 | `com.mallagent.module.favorite` + `review` → `mall-content` |
| 移动 | `com.mallagent.bootstrap` → `mall-app` |
| 移动 | `src/test/java` 按模块拆分，先保证能编译 |
| 保留 | `src/main/resources/db/migration` 暂不动（Phase 3 起按服务拆） |

> 包名策略：Phase 1 可以保留 `com.mallagent.module.*`，只改 Maven 坐标与目录；Phase 3+ 再按服务改包名，减少一次性改动量。若希望彻底，可在 Phase 1 直接改为 `com.mallagent.<service>`，但测试/导入改动更大。

### 2.3 步骤

1. 新建 parent pom，锁定版本属性（Boot、Cloud、SCA、MyBatis-Plus、Springdoc、JJWT）。
2. 创建模块目录与最小 pom，先不改代码。
3. 按包移动源码；使用 IDE 重构/`git mv` 保留历史。
4. `mall-app` 引入所有业务模块；`@SpringBootApplication(scanBasePackages="com.mallagent")` 保证扫描。
5. 把 `application.yml`、`db/migration` 放在 `mall-app`（过渡期），保证单 JAR 可启动。
6. 测试按模块移动；抽象基类先留在 `mall-app` 或独立 `mall-test-support`。
7. 逐个模块编译，修复依赖（`common-web` 不能依赖业务模块；`mall-api` 不能依赖业务实现）。
8. 运行全量测试；对比 Phase 0 基线。

### 2.4 验证

- `mvn clean verify` 通过，测试数与基线一致（不减少、不跳过）。
- 单 JAR 启动，前端所有页面/接口与基线一致。
- `openapi-after-phase1.json` 与基线 diff 为空（路径/方法/schema）。
- `docker compose up -d --build --wait` 健康。
- 模块依赖检查：`mall-common-core` 无业务依赖；`mall-common-web` 不依赖业务模块；业务模块不反向依赖 `mall-app`。

### 2.5 风险

| 风险 | 缓解 |
| --- | --- |
| 包移动导致 Spring 扫描遗漏 | 统一 `scanBasePackages`；启动烟测 |
| MyBatis Mapper 扫描遗漏 | `@MapperScan` 放在 common-web/各服务配置；测试覆盖 |
| Flyway 位置变化 | 过渡期保留在 `mall-app`；Phase 3 再拆 |
| 测试跨模块引用编译失败 | 先建 `mall-test-support`；逐步解耦 |
| 循环依赖 | 用 `mvn dependency:analyze`/ArchUnit（如引入）检查；禁止 common 依赖业务 |

### 2.6 回滚

- 删除分支，回到 tag `pre-microservices-<date>`。
- Phase 1 不改数据库、不改 API，回滚无数据风险。

---

## 3. Phase 2：网关 + Nacos（单体在后）

> **已完成 2026-11-18**，实际结果见 [`phase2-report.md`](phase2-report.md)、[`migration-progress.md`](migration-progress.md)。以下保留原计划作为验收基线。

### 3.1 目标

- 引入 `mall-gateway` 和 Nacos。
- 单体注册为 `mall-monolith`，所有流量经网关。
- 前端、Nginx、API 路径不变。
- 暂不做 JWT 下沉（单体仍自行认证），只做路由/Trace/注册发现。

### 3.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-gateway` 模块：`GatewayApplication`、路由配置、Trace 过滤器、CORS |
| 修改 | `docker-compose.yml`：新增 `nacos`、`gateway`；单体端口不直接暴露 |
| 修改 | `mall-app`：引入 Nacos Discovery（可选），注册为 `mall-monolith` |
| 修改 | `frontend/nginx.conf`：`proxy_pass http://gateway:8080` |
| 修改 | `frontend/vite.config.js`：代理目标可保持 8080（网关） |
| 修改 | `k8s/`：新增 Nacos、Gateway 资源（可与 Phase 10 一起） |
| 新增 | `scripts/smoke-gateway.ps1`：路由烟测 |

### 3.3 步骤

1. 添加 Nacos 3.0.3 到 Compose，配置鉴权环境变量；验证控制台。
2. 新建 gateway 模块，配置路由：Phase 2 只有一条 `/api/v1/** -> lb://mall-monolith`（或 `http://mall-app:8080`）。
3. 单体注册 Nacos；gateway 通过 `lb://` 转发。
4. 网关添加 Trace 过滤器：生成/透传 `X-Trace-Id`；单体 `TraceIdFilter` 已支持读取。
5. CORS 集中到网关；单体保留兼容配置（过渡期）。
6. 前端 Nginx 指向 gateway；Vite 代理不变（gateway 仍 8080）。
7. 运行基线烟测：登录、商品、购物车、下单、支付、售后、管理端。
8. 记录 Nacos 服务列表、网关路由、Trace 日志。

### 3.4 验证

- 前端所有页面可用；API 响应与基线一致。
- 网关路由命中正确；`/api/v1/system/health` 可用。
- TraceId 在网关与单体日志中一致。
- 直接访问单体端口（如果仍暴露）不应成为前端依赖；生产只暴露网关。
- Nacos 控制台能看到 `mall-gateway`、`mall-monolith`。

### 3.5 风险

| 风险 | 缓解 |
| --- | --- |
| Nacos 启动失败/鉴权配置错误 | 阶段 0 已烟测；Compose 健康检查 |
| Gateway 版本与 Boot 冲突 | 使用 BOM 管理；最小路由先跑通 |
| 路由把静态资源/Actuator 暴露 | 只路由 `/api/v1/**`；拒绝 `/internal/**`、`/actuator/**` |
| TraceId 丢失 | 网关 + 单体过滤器联调；日志断言 |
| 前端代理端口变化 | 保持 8080；Nginx 只改 upstream 名 |

### 3.6 回滚

- 前端 Nginx/Vite 指回单体 8080；移除 gateway 路由。
- 单体仍可独立启动；无数据变更。

---

## 4. Phase 4：拆分 product（已完成）

> **顺序已确认并执行**：user/auth 为 Phase 3（已完成），product 为 Phase 4（2026-11-18 已完成）。本章保留原 product 方案；实际结果见 [`phase4-report.md`](phase4-report.md)。

### 4.1 目标

- `mall-product` 独立部署，使用 `mall_product` schema。
- 单体中的商品 Controller 下线，其他模块通过 Feign 调用商品。
- 商品缓存仍由商品服务负责。

### 4.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-product` 完整工程：controller/service/mapper/entity/dto/cache/config |
| 新增 | `mall-api-product`：`ProductSkuQueryApi`、`ProductSpuQueryApi` Feign + DTO |
| 新增 | `mall-product/src/main/resources/db/migration/V1__baseline_product.sql` |
| 新增 | 商品服务内部端点 `/internal/skus/**`、`/internal/spus/**` |
| 修改 | `mall-app`：商品模块 Controller 下线；`ProductSkuQueryApiImpl`/`ProductSpuQueryApiImpl` 替换为 Feign 适配器（或 `@Profile` 切换）；移除对 `mall-product` 实现的编译依赖 |
| 修改 | `mall-app` 的 `cart/inventory/order/favorite` 依赖改为 `mall-api-product` |
| 修改 | gateway 路由：`/api/v1/products/**`、`/api/v1/admin/product/**` → `mall-product` |
| 修改 | 数据：创建 `mall_product` schema，复制 8 张表 |
| 修改 | `scripts/demo-data.sql`：商品部分拆出 |
| 修改 | 测试：商品测试迁移；跨模块测试改 HTTP |

### 4.3 步骤

1. 创建 schema + 账号；执行商品基线迁移。
2. 复制 8 张 `product_*` 表；校验行数/索引/生成列。
3. 部署 `mall-product`，先在网关外直连测试公开/管理接口。
4. 单体切换到 Feign 适配器；确认购物车/库存/订单仍工作。
5. 网关切商品路由；前端回归。
6. 商品缓存 Key 不变；确认分类树/详情缓存命中。
7. 运行商品 + 跨模块测试。

### 4.4 验证

- 商品公开接口/管理接口与基线一致（OpenAPI diff）。
- 商品列表/详情/分类树/管理端 CRUD/上下架/规格/SKU 正常。
- 购物车、库存管理、下单价格读取正常。
- 商品缓存写入/删除/TTL 正常。
- 旧库商品表不再写入（监控/日志）。

### 4.5 风险

| 风险 | 缓解 |
| --- | --- |
| `ProductSkuQueryApi` 行为差异 | 契约测试：同一组 SKU 输入，比较本地实现与 Feign 响应 |
| 商品缓存 Key 冲突 | 仍由商品服务独占；其他服务不读缓存 |
| 价格读取时序 | 订单在下单前读取；记录快照；测试价格变更场景 |
| 管理端权限 | 权限仍由用户服务 Token/Header 提供；商品服务只做 `@PreAuthorize` |
| 数据复制遗漏生成列 | `SHOW CREATE TABLE` diff + 校验脚本 |

### 4.6 回滚

- 网关切回 `mall-monolith` 商品路由；单体切回本地 `ProductSkuQueryApiImpl`。
- 旧库商品表仍完整；新库写入的数据按 `updated_at` 反向复制（若已写）。
- 观察期建议 1 天。

---

## 5. Phase 3：拆分 user / 认证（已完成，原计划 Phase 4）

### 5.1 目标

- `mall-user` 独立部署，使用 `mall_user` schema。
- 认证、RBAC、地址、管理员用户/角色/权限迁移。
- 网关接管 JWT 校验和身份注入；其他服务不再查用户库。
- 权限种子集中到用户服务。

### 5.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-user` 完整工程：auth/RBAC/address/admin/config |
| 新增 | `mall-api-user`：`UserQueryApi`、`UserAddressQueryApi` Feign + DTO |
| 新增 | `mall-user/db/migration/V1__baseline_user.sql`、`V2__seed_roles_permissions.sql` |
| 新增 | 用户服务内部端点 `/internal/users/**`、`/internal/auth/version/{userId}`、`/internal/auth/introspect`（高敏感可选） |
| 修改 | `AuthService`：RS256 签发；Token 增加 `aud`、`roles`、`perms`、`ver`；权限变更递增 `token_version` |
| 新增 | RSA 密钥生成/轮换脚本；`JWT_PRIVATE_KEY` 只注入用户服务，`JWT_PUBLIC_KEY` 注入 Gateway |
| 新增 | Redis 权限版本 `mallagent:auth:user:ver:{userId}` + `auth_version_sync` 重试/Outbox |
| 修改 | gateway：RS256 验签、iss/aud/exp/type、黑名单、版本校验、Header 注入、公开白名单、fail closed |
| 修改 | `mall-common-web`：`HeaderAuthenticationFilter` 替换 `JwtAuthenticationFilter`（业务服务） |
| 修改 | `mall-app`：用户 Controller 下线；`UserQueryApi`/`UserAddressQueryApi` 改 Feign；认证改为信任网关 Header |
| 修改 | gateway 路由：`/auth/**`、`/users/me/**`、`/admin/users|roles|permissions/**` → `mall-user` |
| 修改 | 数据：创建 `mall_user` schema，复制 7 张表；权限种子合并 |
| 修改 | 测试：Auth/RBAC/Address 迁移；权限测试改跨服务 |

### 5.3 步骤

1. 合并权限种子到用户服务迁移；核对权限 ID/角色授权。
2. 创建 schema、复制 7 张表；校验。
3. 部署 `mall-user`；直连测试登录/刷新/登出/RBAC/地址。
4. 生成 RSA 密钥对；私钥只放用户服务 Secret，公钥放 Gateway；JWT Header 带 `kid`，准备双公钥轮换。
5. 改造 Token：RS256 + `aud/roles/perms/ver`；登录/刷新写 Redis 版本；旧 HMAC Token 在维护窗口失效。
6. 改造网关：RS256 验签 + iss/aud/exp/type + 黑名单 + Redis 版本校验；版本缓存未命中调用用户服务内省；失败关闭；删除客户端伪造头。
7. 改造单体/业务服务：Header 认证；Feign 适配器；移除用户 Controller；服务间带内部令牌。
8. 版本一致性：权限/角色/账号/密码变更在同一事务递增 `token_version`，提交后同步 Redis；失败写 `auth_version_sync` 重试；高敏感接口强制内省。
9. 网关切用户路由；前端登录/个人中心/地址/管理端回归。
10. 权限变更测试：修改角色权限后旧 Token 失效，重新登录生效；Redis 清空/宕机时受保护请求 503，不误放行。

### 5.4 验证

- 注册/登录/刷新/登出/锁定/禁用/重置密码/分配角色/分配权限全部正常。
- `/users/me` 返回权限码与基线一致。
- 管理端用户/角色/权限页面正常。
- 普通用户访问管理端仍 403。
- 其他服务不直接访问 `mall_user` schema（账号验证）。
- 旧 Token 在版本变更后失效；Redis 版本清空后 Gateway 能内省恢复；Redis/用户服务不可用时受保护请求 503。
- RS256 私钥未出现在 Gateway/业务服务配置、镜像、Nacos 明文或日志中。
- Token Header 大小 < 4 KB（管理员全权限场景实测并记录）。

### 5.5 风险

| 风险 | 缓解 |
| --- | --- |
| Token 体积过大 | 监控 Header 大小；超过 4 KB 改为内省/权限摘要；Nginx `large_client_header_buffers` |
| 权限变更强制重登 | 在验收/文档中说明；前端 401 跳登录已是现有行为 |
| 网关 Header 伪造 | 网关先删除同名头再注入；服务要求内部令牌；内部网络限制 |
| Redis 黑名单/版本缓存故障 | 默认 fail closed；版本缓存未命中内省；健康检查/告警 |
| DB 版本已递增但 Redis 写失败 | `auth_version_sync` 重试/Outbox；最大陈旧窗口 10 分钟；高敏感接口强制内省 |
| RS256 密钥轮换 | `kid` + 双公钥；旧 Token 到期后移除旧公钥 |
| 权限种子遗漏 | 权限清单 diff + 管理端回归 |
| 登录失败计数/刷新轮换跨服务 | Redis Key 不变；用户服务独占写入 |

### 5.6 回滚

- 网关切回 `mall-monolith` 用户/认证路由；单体恢复 JWT 过滤器 + 本地用户库。
- 旧 Token 仍有效（如果未改 Token 结构）；建议在维护窗口内回滚。
- 权限/用户数据反向复制（若新服务已写）。

---

## 6. Phase 5：拆分 inventory + 引入 Saga

### 6.1 目标

- `mall-inventory` 独立部署，使用 `mall_inventory` schema。
- 订单/支付/售后通过 Feign 调用库存；原来的本地事务改为 Saga/TCC。
- 新增订单 Saga 字段、支付/售后状态扩展。
- **这是风险最高的阶段**，必须先完成设计评审和测试方案。
- 这不是业务重写：订单/库存/支付/售后的业务规则、错误码、公开响应结构保持不变；改变的是事务编排和内部状态。

### 6.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-inventory` 工程：库存 API/管理端/内部端点/流水查询 |
| 新增 | `mall-api-inventory`：`InventoryStockApi` Feign + DTO + `findOrderState` |
| 新增 | 库存服务内部端点 `/internal/stocks/**` |
| 新增 | 迁移：`mall_inventory/V1__baseline_inventory.sql` |
| 新增 | 过渡期迁移：单体库 `V17__add_order_saga_columns.sql`（订单 Saga 字段）；Phase 6 的 `mall_trade` 基线包含这些字段 |
| 新增 | 订单 `stock_state`、`pay_state`、`pay_deadline` 字段与状态机 |
| 新增 | `OrderSagaReconciler`、`InventoryLedgerReconciler` |
| 修改 | `OrderService.create/cancel/cancelExpired`：本地事务 + 远程库存 + 补偿 |
| 修改 | `PaymentService.pay`：`beginPay`/`deduct`/`markPaid` |
| 修改 | `AfterSaleService.complete`：`COMPLETING` + `refund` + `restore` |
| 修改 | `InventoryStockApi` Javadoc/实现：移除 `REQUIRED` 假设，改为远程幂等 |
| 修改 | gateway 路由：`/admin/inventory/**` → `mall-inventory` |
| 修改 | 测试：库存测试迁移；事务边界测试改为 Saga/补偿 |

### 6.3 步骤

1. 设计评审：订单/支付/售后状态机、补偿、对账、测试用例（必须确认后再编码）。
2. 创建 schema、复制 `stock_sku/stock_flow`；校验。
3. 部署 `mall-inventory`；直连测试 lock/deduct/release/restore/findStocks/管理端。
4. 增加库存 `findOrderState` 内部查询，支持对账。
5. 在单体订单表增加 Saga 字段（迁移）；实现订单创建/取消/超时 Saga。
6. 支付改为 Saga（`beginPay`/`deduct`/`markPaid`）。
7. 售后改为 `COMPLETING` Saga（退款→回补→完成）。
8. 实现对账任务与指标；故障注入测试。
9. 网关切库存管理路由；前端库存页面回归。
10. 全量回归订单/支付/售后/库存。

### 6.4 验证

- 库存服务并发不超卖、幂等、流水一致（原测试迁移后仍通过）。
- 下单成功/库存不足/库存服务宕机/超时恢复。
- 支付成功/重复支付/支付与取消并发/支付超时。
- 售后完成/退款失败/回补失败/重复完成。
- 对账任务能修复 `RESERVING`/`PAYING`/`COMPLETING` 悬挂。
- 所有不变量成立（见一致性文档第 11.2 节）。

### 6.5 风险

| 风险 | 缓解 |
| --- | --- |
| Saga 状态机复杂，遗漏分支 | 状态转移表 + 单元测试覆盖每条边 |
| 远程调用超时导致重复扣减 | 库存幂等键 + 完整 SKU 校验 |
| 支付/取消竞态 | `pay_state` 条件更新；并发测试 |
| 对账任务误修复正常流程 | 只处理超过阈值状态；幂等；灰度 |
| 回滚困难 | 切换前备份；保留旧库；必要时停写回滚；观察期延长 |
| 测试基类直接调用库存服务 | 改为内部 API 客户端；不降低断言 |

### 6.6 回滚

- 这是第一个写链路拆分，回滚成本最高。准备：
  - 切换前全量备份 `mallagent`；
  - 新服务写入的数据按 `updated_at/id` 反向复制；
  - 网关切回单体；单体切回本地库存实现；
  - 若 Saga 已产生中间状态，先运行对账收敛，再回滚；
  - 维护窗口内完成，避免边写边回滚。

---

## 7. Phase 6：拆分 trade（购物车 + 订单）

### 7.1 目标

- `mall-trade` 独立部署，使用 `mall_trade` schema。
- 购物车、订单、订单明细、超时任务、发货/确认收货迁移。
- 支付/售后/内容通过 Feign 调用订单；单体不再服务购物车/订单。

### 7.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-trade` 工程：cart/order/admin/scheduler/config |
| 新增 | `mall-api-trade`：`OrderPaymentApi`、`OrderAfterSaleQueryApi`、`OrderReviewQueryApi` Feign + DTO |
| 新增 | 交易服务内部端点 `/internal/orders/**`（begin-pay、mark-paid、after-sale-view、reviewable） |
| 新增 | `mall_trade/db/migration/V1__baseline_cart.sql`、`V2__baseline_order.sql`（含 Phase 5 的 Saga 字段） |
| 修改 | 网关路由：`/cart/**`、`/orders/**`、`/admin/orders/**` → `mall-trade` |
| 修改 | 单体支付/售后/内容的订单 API 改 Feign 适配器 |
| 修改 | 订单超时任务迁移到 trade |
| 修改 | 测试：cart/order 测试迁移；跨服务并发测试 |

### 7.3 步骤

1. 创建 schema；复制 4 张表（cart/order）；校验。
2. 部署 trade；直连测试购物车/订单/管理端/超时。
3. 单体 payment/aftersale/content 切换到 `mall-api-trade` 适配器。
4. 网关切路由；前端购物车/结算/订单/管理端回归。
5. 运行下单幂等、购物车并发、支付/取消并发、超时测试。
6. 确认购物车行锁 + Redis 结算锁 + 库存 Saga 协同。

### 7.4 验证

- 购物车增删改查/勾选/金额/并发/上限。
- 下单成功/库存不足/幂等/并发不同 Key。
- 取消/超时/支付竞态。
- 发货/确认收货/管理端筛选。
- 支付/售后仍能读取订单。

### 7.5 风险

| 风险 | 缓解 |
| --- | --- |
| 购物车与订单拆在两个服务 | 已合并为 trade，避免；不要回退到独立 cart |
| 结算锁与行锁冲突 | Redis 锁 TTL + token 校验；失败返回 409 |
| 订单状态字段扩展破坏前端 | 公开响应不暴露内部状态；前端映射 |
| 超时任务多实例 | 条件更新 + 单笔独立事务 |
| 数据复制订单/明细不一致 | 同一停写窗口复制；校验订单金额汇总 |

### 7.6 回滚

- 网关切回单体；单体恢复 cart/order 模块；反向复制 4 张表。
- 支付/售后切回本地订单 API。

---

## 8. Phase 7：拆分 payment

### 8.1 目标

- `mall-payment` 独立部署，使用 `mall_payment` schema。
- 支付、退款、支付对账迁移。
- 支付 Saga 以支付服务为协调者；售后通过 Feign 退款。

### 8.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-payment` 工程：pay/refund/internal/config |
| 新增 | `mall-api-payment`：`PaymentRefundApi` Feign + DTO |
| 新增 | 支付内部端点 `/internal/payments/**`、`/internal/refunds` |
| 新增 | `mall_payment/V1__baseline_payment.sql`、`V2__add_payment_saga_columns.sql` |
| 新增 | 迟到支付处理：`payment_refund` 原因 `LATE_PAYMENT` + 对账任务；订单保持 `CANCELLED` |
| 修改 | 网关路由：`/payments/**` → `mall-payment` |
| 修改 | 售后切换到 `mall-api-payment` 适配器 |
| 修改 | 测试：payment/refund 迁移；迟到支付/取消竞态测试 |

### 8.3 步骤

1. 创建 schema；复制 2 张表；校验。
2. 部署 payment；直连测试支付/重复支付/退款。
3. 售后切换到 Feign 退款。
4. 网关切支付路由；前端支付回归。
5. 支付对账任务上线。

### 8.4 验证

- 支付成功/重复支付/已取消不能支付/过期支付。
- 退款成功/重复退款/金额校验/一个订单一条退款。
- 支付与取消并发只有一个成功。
- 迟到支付：订单已取消时支付成功，订单保持 `CANCELLED`，自动创建 `LATE_PAYMENT` 退款，不恢复订单/库存。
- 售后完成能拿到退款结果。

### 8.5 风险

| 风险 | 缓解 |
| --- | --- |
| `payment_order.status` 扩展破坏旧数据 | 迁移兼容；历史 `SUCCESS` 保持 |
| `paid_at NOT NULL` 与 `PENDING` 冲突 | 新增 `succeeded_at` 或改为可空；迁移脚本评审 |
| 支付/订单状态不一致 | 对账任务；`pay_state` 条件更新 |
| 迟到支付恢复已取消订单 | 禁止覆盖状态；创建 `LATE_PAYMENT` 退款；对账跟踪 |
| 退款与售后状态不一致 | 售后 `COMPLETING` + 退款幂等 |

### 8.6 回滚

- 网关切回单体；售后切回本地退款；反向复制支付/退款表。

---

## 9. Phase 8：拆分 aftersale

### 9.1 目标

- `mall-aftersale` 独立部署，使用 `mall_aftersale` schema。
- 售后申请/审核/拒绝/完成 Saga 迁移。
- 交易/支付/库存/用户通过 Feign 协作。

### 9.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-aftersale` 工程：apply/review/complete/internal/config |
| 新增 | `mall_aftersale/V1__baseline_aftersale.sql`、`V2__add_aftersale_saga_columns.sql` |
| 修改 | 网关路由：`/after-sales/**`、`/admin/after-sales/**` → `mall-aftersale` |
| 修改 | 单体售后 Controller 下线 |
| 修改 | 测试：AfterSale 迁移 + Saga 故障测试 |

### 9.3 步骤

1. 创建 schema；复制 `after_sale_order`；校验。
2. 部署 aftersale；直连测试申请/审核/拒绝/完成。
3. 网关切路由；前端售后页面回归。
4. 售后对账任务上线。

### 9.4 验证

- 已完成订单可申请；未完成/非本人不可申请。
- 一个订单最多一个有效售后；拒绝后可重新申请。
- 审核通过/拒绝；重复操作幂等。
- 完成：退款+回补+状态；重复完成幂等。
- 退款失败/回补失败时 `COMPLETING` + 重试/告警。

### 9.5 风险

| 风险 | 缓解 |
| --- | --- |
| 售后完成 Saga 部分成功 | `refund_state`/`restore_state` + 对账 |
| `active_order_no` 生成列扩展 | 迁移评审；低峰期执行 |
| 退款/回补顺序 | 退款先于回补；失败重试 |
| 前端状态显示 | `COMPLETING` 映射为“退款处理中”，不破坏页面 |

### 9.6 回滚

- 网关切回单体；反向复制售后表；支付/库存调用切回本地适配器。

---

## 10. Phase 9：拆分 content

### 10.1 目标

- `mall-content` 独立部署，使用 `mall_content` schema。
- 收藏、评价迁移。
- 依赖 product/trade/user 的 Feign 只读接口。

### 10.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 新增 | `mall-content` 工程：favorite/review/internal/config |
| 新增 | `mall_content/V1__baseline_content.sql` |
| 修改 | 网关路由：`/favorites/**`、`/reviews/**`、`/products/*/reviews` → `mall-content` |
| 修改 | 单体收藏/评价 Controller 下线 |
| 修改 | 测试：FavoriteReview 迁移 |

### 10.3 步骤

1. 创建 schema；复制 `user_favorite`、`product_review`；校验。
2. 部署 content；直连测试收藏/评价。
3. 网关切路由（注意 `/products/*/reviews` 顺序）；前端商品详情/收藏/评价回归。
4. 运行幂等/权限/商品下架场景测试。

### 10.4 验证

- 收藏/取消收藏/状态/列表；商品下架显示不可用。
- 评价资格（已完成订单/本人/该 SKU）；重复评价幂等；商品评价列表/评分汇总。
- 商品服务/订单服务不可用时的降级/503 行为。

### 10.5 风险

| 风险 | 缓解 |
| --- | --- |
| 路由顺序错误导致评价被商品服务接管 | 网关路由顺序测试 |
| 评价资格 Feign 失败 | 失败关闭（503），不降级放行 |
| 收藏列表 N+1/批调用 | 批量 Feign + 本地分页 |
| 商品删除/下架 | 快照 + 不可用原因；不级联删除 |

### 10.6 回滚

- 网关切回单体；反向复制 2 张表。

---

## 11. Phase 10：退役单体 + 加固

### 11.1 目标

- 删除 `mall-app` 与旧单体包，只保留微服务。
- 启用 Outbox/MQ 示例、对账、可观测性、K8s 全量部署。
- 完成全量验收。

### 11.2 修改范围

| 类型 | 内容 |
| --- | --- |
| 删除 | `mall-app`、旧 `com.mallagent.module.*`（确认无引用） |
| 修改 | 根 pom 移除 `mall-app` |
| 新增 | Outbox 基础设施 + 至少一个事件（`order.paid`）；publisher confirm、mandatory return、DLX/DLQ、退避重试、清理任务 |
| 新增 | 对账任务（订单/支付/售后/库存/Outbox/DLQ） |
| 修改 | K8s：每服务 Deployment/Service/NetworkPolicy/PDB |
| 修改 | Compose：完整服务编排、profiles、健康检查 |
| 修改 | 文档：架构/数据库/API/部署/运维 |
| 新增 | E2E、故障注入、性能基线 |

### 11.3 步骤

1. 确认所有公开路径已由微服务承接；单体无流量。
2. 删除单体代码与依赖；清理旧配置/脚本。
3. 旧库置只读；保留备份。
4. 完成 Outbox/MQ 示例：生产者确认、路由失败、重复投递、消费幂等、退避重试、DLQ、清理任务。
5. 对账任务全量运行；修复历史悬挂。
6. 全量 E2E、并发、故障注入、性能基线。
7. 更新文档与验收清单。

### 11.4 验证

- 所有服务可独立启动/停止；网关了全部路由。
- 全量测试通过；E2E 通过。
- 对账无不变量违反。
- Outbox：无长期 `NEW/FAILED` 堆积；DLQ 为空或有处理记录；重复消息只消费一次。
- 单体不再运行；旧库只读。
- K8s/Compose 一键部署成功。

### 11.5 风险

| 风险 | 缓解 |
| --- | --- |
| 仍有隐藏的单体依赖 | 路由/日志/依赖扫描；灰度下线 |
| 旧库仍有写入 | 只读账号/监控；确认后再下线 |
| Outbox 引入新故障 | 先单事件灰度；DLQ/告警 |
| 运维复杂度上升 | 文档/脚本/仪表盘；保留回滚镜像 |

### 11.6 回滚

- 保留最终单体镜像 + 旧库备份；紧急情况恢复单体与网关路由。
- 退役后回滚成本高，必须在前一阶段确认无流量至少 1 周。

---

## 12. 测试迁移映射

| 当前测试 | 目标归属 | 迁移方式 |
| --- | --- | --- |
| `MallAgentApplicationTests` | 各服务 | 每服务一个 context smoke test |
| `SystemHealthControllerTest` | gateway | 网关健康接口测试 |
| `AuthFlowIntegrationTest` | user | 用户服务 HTTP 集成测试 |
| `RbacAdminIntegrationTest` | user | 同上 |
| `AddressIntegrationTest` | user | 同上 |
| `ProductCategoryBrandIntegrationTest` | product | 商品服务集成测试 |
| `ProductSpuSkuIntegrationTest` | product | 同上 |
| `ProductLogicalDeleteCycleTest` | product | 同上 |
| `ProductPermissionIntegrationTest` | product + user/gateway | 拆分：商品服务权限注解测试 + 跨服务 403 测试 |
| `ProductSkuQueryApiIntegrationTest` | product | Feign 契约测试（WireMock/消费者契约） |
| `CartIntegrationTest` | trade | 交易服务集成测试 |
| `CartConcurrencyIntegrationTest` | trade | 同上 |
| `CartItemLimitIntegrationTest` | trade | 同上 |
| `CartServiceTest` | trade | 单元测试 |
| `InventoryLock/DeductRelease/Restore/FindStocks/FlowConsistency/Admin*` | inventory | 库存服务集成/并发测试 |
| `InventoryTransactionBoundaryIntegrationTest` | inventory + trade | 改为“远程幂等 + 补偿后不变量”测试 |
| `OrderIntegrationTest` | trade | 交易服务集成测试 |
| `OrderFulfillmentIntegrationTest` | trade | 同上 |
| `OrderTimeoutIntegrationTest` | trade | 同上 |
| `OrderPaymentConcurrencyIntegrationTest` | trade + payment | 跨服务 HTTP 并发测试 |
| `AfterSaleIntegrationTest` | aftersale | 售后 Saga 测试 + 故障注入 |
| `FavoriteReviewIntegrationTest` | content | 内容服务集成测试 |

**规则**：

- 不删除测试；每个测试必须有目标归属或拆分后的等价测试。
- “同一本地事务”断言改为“最终一致 + 不变量”断言。
- 新增：契约测试、故障注入、对账测试、幂等重复请求测试。
- 阶段验收报告必须列出测试映射表与执行结果。

---

## 13. 数据切流 Runbook（每服务通用）

### 13.1 切换前

- [ ] 目标 schema 已创建，账号权限正确。
- [ ] Flyway 基线在空库执行成功。
- [ ] 表复制完成，校验脚本通过。
- [ ] 新服务直连烟测通过。
- [ ] 网关路由/Feign 适配器已准备但未切。
- [ ] 回滚脚本/备份已准备。
- [ ] 维护窗口已通知。

### 13.2 切换

1. 冻结该域写接口（网关拦截/配置开关）。
2. 最后一次增量复制。
3. 执行校验脚本（行数、MAX(id)、汇总、约束）。
4. 启动/确认新服务健康。
5. 切换网关路由 + 单体 Feign 适配器。
6. 冒烟：公开 API、管理端、关键链路。
7. 解除写冻结。
8. 观察 30 分钟：错误率、Saga 状态、对账、日志。

### 13.3 回滚触发条件

- 关键链路错误率 > 1% 且 5 分钟未恢复。
- 数据校验不一致。
- Saga 大量卡单。
- 前端核心页面不可用。

### 13.4 回滚

1. 冻结新服务写入。
2. 网关切回旧路由；单体切回本地实现。
3. 反向复制新服务增量到旧库（如需要）。
4. 恢复旧服务；验证。
5. 保留现场日志/数据，事后复盘。

---

## 14. 风险登记册

| ID | 风险 | 概率 | 影响 | 阶段 | 缓解 |
| --- | --- | --- | --- | --- | --- |
| R1 | 版本组合不兼容 | 中 | 高 | 0 | 烟测锁定；不跨 Boot 大版本 |
| R2 | Nacos 镜像不可拉取 | 中 | 中 | 0/2 | 镜像站/离线 tar |
| R3 | 多模块化破坏组件扫描 | 中 | 高 | 1 | 启动烟测/全量测试 |
| R4 | 测试跨模块注入无法迁移 | 高 | 中 | 1–9 | 测试支撑模块 + HTTP 内部 API |
| R5 | 商品 Feign 契约行为差异 | 中 | 中 | 3 | 契约测试 + 灰度 |
| R6 | Token 权限变更导致重登 | 中 | 低 | 4 | 文档说明；前端 401 处理 |
| R7 | 库存 Saga 分支遗漏 | 高 | 高 | 5 | 状态转移表 + 故障注入 + 对账 |
| R8 | 支付/取消竞态 | 中 | 高 | 5/7 | 条件更新 + 并发测试 |
| R9 | 售后部分成功 | 中 | 高 | 5/8 | `COMPLETING` + 重试 + 告警 |
| R10 | 数据复制遗漏约束 | 中 | 高 | 3–9 | `SHOW CREATE TABLE` diff |
| R11 | 回滚反向复制冲突 | 中 | 高 | 3–9 | 短观察期 + 备份 + 演练 |
| R12 | 服务数量多导致本地资源不足 | 中 | 中 | 2–10 | Compose profiles；按需启动 |
| R13 | 缺少跨服务追踪 | 高 | 中 | 2+ | 网关/Feign/MQ TraceId |
| R14 | 分布式单体（api 泛滥） | 中 | 中 | 1+ | API 按消费方拆；禁止共享实体 |
| R15 | 范围蔓延到新功能 | 中 | 中 | 全程 | 本阶段只迁移；新功能另立计划 |

---

## 15. 阶段门禁

每个阶段必须同时满足：

- [ ] 代码可编译，相关测试真实通过（不减少、不跳过）。
- [ ] 公开 API 契约与基线兼容（路径/方法/请求/响应/错误码）。
- [ ] 前端核心链路可用（登录、商品、购物车、下单、支付、售后、管理端）。
- [ ] 数据迁移校验通过（行数、约束、汇总）。
- [ ] 服务只能访问自己的 schema。
- [ ] 可回滚路径已验证（至少演练一次）。
- [ ] 文档已更新（架构、数据库、API、部署、测试）。
- [ ] 向技术负责人汇报真实结果，等待确认后再进入下一阶段。

---

## 16. 本阶段不做

- 不实现优惠券、真实物流、部分退款、换货、点赞/评论等新业务。
- 不引入 Seata/Sentinel/Elasticsearch。
- 不重写前端。
- 不删除测试或降低断言。
- 不在未确认的情况下修改技术栈版本。

## Phase 5.1 补强（2026-11-19 已完成）

Phase 5 后新增小范围可靠性与安全补强：Reserve 响应丢失、Publisher/Consumer 精确窗口、库存网络隔离、售后回补状态、pairwise HMAC。不扩大服务拆分；Phase 6 仍为 trade。

## Phase 6 交易服务拆分（2026-11-19 已完成）

`mall-trade-service` 独立；支付/售后仍在 mall-app，通过 Feign 协调；下一阶段 Phase 7 支付服务。
