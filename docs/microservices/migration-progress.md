# 微服务迁移进度

> 最后更新：2026-11-18
> 分支：`feature/microservices`
> 迁移前基线 tag：`pre-microservices-2026-11-18`
> Phase 0 完成 tag：`phase0-complete-2026-11-18`
> Phase 1 完成 tag：`phase1-complete-2026-11-18`
> Phase 2 完成 tag：`phase2-complete-2026-11-18`
> Phase 3 完成 tag：`phase3-complete-2026-11-18`
> Phase 4 完成 tag：`phase4-complete-2026-11-18`
> 规则：每个阶段通过验收后才能进入下一阶段；测试与压测结果必须真实，禁止编造。

---

## 1. 阶段状态总览

| 阶段 | 内容 | 状态 | 验收日期 | 提交/证据 |
| --- | --- | --- | --- | --- |
| Phase 0 | 基线、版本烟测、文档 | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 2 节 |
| Phase 1 | 多 Maven 模块化，仍单 JAR | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 3 节 |
| Phase 2 | Gateway + Nacos，单体在后 | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 4 节 |
| Phase 3 | 拆分 user/auth（RS256 + Redis 版本） | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 5 节 |
| Phase 4 | 拆分 product | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 6 节 |
| Phase 5 | 拆分 inventory + Saga/Outbox | ✅ 完成（待技术负责人签字） | 2026-11-19 | 见第 7 节 |
| Phase 6 | 拆分 trade（cart + order） | ⬜ 未开始 | - | - |
| Phase 7 | 拆分 payment | ⬜ 未开始 | - | - |
| Phase 8 | 拆分 aftersale | ⬜ 未开始 | - | - |
| Phase 9 | 拆分 content | ⬜ 未开始 | - | - |
| Phase 10 | 退役单体 + Outbox/MQ + 加固 | ⬜ 未开始 | - | - |

状态图例：✅ 完成；🟡 进行中；⬜ 未开始；❌ 阻塞。

---

## 2. Phase 0 记录

### 2.1 目标

- 保护现有 Git 工作区，建立可回滚基线。
- 解决 `CLAUDE.md` 中与微服务迁移冲突的历史约束。
- 实际执行后端/前端测试，建立运行基线。
- 验证 Spring Boot 3.5.16 + Spring Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3。
- 更新设计文档，新增 `architecture-decisions.md`、`baseline-report.md`、本文件。

### 2.2 完成项

| 项 | 结果 |
| --- | --- |
| Git 工作区检查 | 完成；未执行破坏性命令 |
| 未跟踪文件分类 | K8s/部署/Flyway 入口纳入基线；`.env`/`.env.k8s` 保持忽略 |
| 迁移分支 | `feature/microservices` |
| 迁移前 tag | `pre-microservices-2026-11-18` |
| `CLAUDE.md` | 已解除禁止微服务/Gateway/Nacos 的旧约束；新增迁移长期约束 |
| 后端测试 | `mvn clean verify`：168/168，0 失败/错误/跳过，4:42，BUILD SUCCESS |
| 前端测试 | `npm test`：4 文件、13 测试通过 |
| 前端构建 | `npm run build`：成功，1.61s |
| 原应用启动 | 18080 端口启动，健康检查 database/redis/rabbitmq 均 UP |
| 核心业务冒烟 | 商品列表 60 条；注册/登录；`/users/me`；购物车 |
| Nacos 3.0.3 | 认证初始化/登录/配置发布/读取/服务注册/发现成功 |
| Gateway | 路由 provider/consumer 成功；WebFlux 无 Servlet Web 依赖 |
| OpenFeign + LoadBalancer | consumer 调用 provider 成功 |
| 版本矩阵 | 见 `architecture-decisions.md` 第 7 节 |
| 设计文档 | 已更新/新增 |

### 2.3 提交

| 提交 | 说明 |
| --- | --- |
| `679eb63` | 纳入既有 K8s 部署、K8s 文档、部署脚本、Flyway 迁移入口 |
| `c3be978` | 纳入微服务架构分析与设计文档，更新 `docs/README.md` |
| `d8d1ef4` | 更新 `CLAUDE.md`、架构决策、基线报告、进度与设计文档 |

### 2.4 证据位置

| 内容 | 位置 | 是否提交 |
| --- | --- | --- |
| 后端测试原始日志 | `scripts/baseline/backend-test.log` | 否（`*.log` 忽略） |
| 前端测试/构建日志 | `scripts/baseline/frontend-*.log` | 否 |
| 应用启动日志 | `scripts/baseline/app-startup.log` | 否 |
| 依赖树 | `scripts/baseline/dependency-tree-*.log` | 否 |
| 烟测工程 | `.run/cloud-smoke/` | 否（`.run/` 忽略） |
| 汇总报告 | `docs/microservices/baseline-report.md` | 是 |

### 2.5 遗留问题

| 问题 | 影响 | 处理 |
| --- | --- | --- |
| Docker Hub 直连不可用 | 本地拉取 Nacos 镜像失败 | 使用 `docker.m.daocloud.io`；Phase 2 固化镜像站/离线镜像说明 |
| 无 Maven Wrapper | 依赖本机 Maven 3.10.0 | Phase 1 可补 Wrapper；不阻塞 |
| 测试数文档旧记录 167 | 与实测 168 不一致 | 已在基线报告澄清；后续文档以 168 为准 |
| Nacos 3.0.3 无默认密码 | 首次需初始化 | 本地烟测已初始化；Phase 2 在 Compose 中提供初始化步骤 |
| RS256 切换会失效旧 Token | 用户体验短暂中断 | Phase 4 维护窗口内切换；前端 401 跳登录 |
| Redis 版本缓存 ≤10 分钟陈旧窗口 | 高敏感操作可能延迟失效 | 高敏感接口强制内省；版本同步 Outbox/重试 |

---

## 3. Phase 1 记录（2026-11-18）

### 3.1 目标与范围

- 将单 Maven 模块迁移为多 Maven 模块，仍只打一个 `mall-app` 可执行 JAR。
- 不引入 Gateway、Nacos、Feign、数据库拆分、Saga/TCC、Outbox 或新业务。
- 保持同一数据库、Redis、RabbitMQ、本地事务、JWT/RBAC、定时任务和 API 行为。

### 3.2 完成项

| 项 | 结果 |
| --- | --- |
| 父 POM + 18 个 Reactor 项目 | ✅ |
| `mall-common-core` / `mall-common-web` | ✅ |
| 5 个 `mall-api-*` 本地契约模块 | ✅ |
| 8 个业务模块 | ✅ |
| `mall-app` 唯一启动器/可执行 JAR | ✅ |
| 业务源码 | 253 个 Java 文件全部保留，包名/类名/方法签名不变 |
| API 契约泄漏 | `favorite` 不再依赖 `ProductStatus`；改用 `SpuSnapshot.onShelf()` |
| 后端测试 | 168/168，0 失败/错误/跳过 |
| 前端测试/构建 | 13/13；`npm run build` 成功 |
| OpenAPI | 66 路径，路径/方法/schema 完全一致 |
| 真实业务 E2E | 健康检查、商品、注册/登录、RBAC、地址、购物车、下单、支付、发货、收货、收藏、评价、售后、取消、超时取消 |
| Docker Compose | 5 个服务全部 healthy；Nginx `/api` 正常 |
| Kubernetes | `kubectl apply --dry-run=client` 通过；未实际部署 |

### 3.3 提交

| 提交 | 内容 |
| --- | --- |
| `1a40e97` | 父 POM + 源码移入 `mall-app` |
| `7ee09e5` | 提取 `mall-common-core/web` |
| `2bb33cd` | 提取 `mall-api-*`，修复 `ProductStatus` 泄漏 |
| `d97aeda` | 提取 `mall-user`、`mall-product` |
| `414c66f` | 提取 `mall-inventory`、`mall-trade` |
| `6baf937` | 提取 `mall-payment`、`mall-aftersale`、`mall-content` |
| `c581c00` | Phase 1 报告、Docker/脚本/文档更新 |

### 3.4 证据

| 内容 | 位置 | 是否提交 |
| --- | --- | --- |
| 最终 `mvn clean verify` | `scripts/baseline/phase1-final-verify.log` | 否（`*.log`） |
| 模块依赖检查 | `scripts/baseline/check-module-dependencies.mjs` | 是 |
| 模块依赖树 | `scripts/baseline/phase1-dependency-tree.log` | 否 |
| OpenAPI 前后快照 | `scripts/baseline/openapi-before-phase1.json`、`openapi-after-phase1*.json` | 是（JSON） |
| OpenAPI 对比脚本 | `scripts/baseline/compare-openapi.mjs` | 是 |
| 业务 E2E 脚本/结果 | `scripts/baseline/phase1-e2e.mjs`、`phase1-timeout-e2e.mjs` | 脚本提交，日志不提交 |
| Docker Compose 日志 | `scripts/baseline/phase1-compose-up.log` | 否 |
| 详细报告 | `docs/microservices/phase1-report.md` | 是 |

### 3.5 已知问题

| 问题 | 影响 | 处理 |
| --- | --- | --- |
| K8s 仅做静态 dry-run | 未验证真实 Pod 启动 | Phase 2/10 或后续部署阶段实际验证 |
| `mall-common-web` 含 Redis Token 黑名单 | 公共 Web 模块带有安全基础设施 | 未引入 MyBatis/JDBC/AMQP；Phase 2+ 可拆 security 模块 |
| Surefire 偶发 kill self fork 警告 | 构建仍成功 | 持续观察；不影响 168 个测试结果 |
| 测试全部保留在 `mall-app` | 业务模块暂无独立测试 | 符合 Phase 1 策略；Phase 3+ 按服务迁移 |
| E2E 数据库 `mallagent_phase1_e2e` 保留 | 本机多一个数据库 | 专用测试库，不影响原 `mallagent` |
| Docker Compose 仍在运行 | 占用端口 | 已记录；可按需 `stop-docker.ps1` |

### 3.6 回滚

- 回滚到 `phase0-complete-2026-11-18` 或 `pre-microservices-2026-11-18`。
- 本阶段无数据库变更、无 API 变更、无部署架构变更；回滚只需切回旧提交并重建 JAR/镜像。

---

## 4. Phase 2 记录（2026-11-18）

### 4.1 目标与范围

- 新增独立 `mall-gateway`（WebFlux），接入 Nacos 3.0.3 注册/配置中心。
- `mall-app` 注册 Nacos；前端 Nginx 改为 Gateway 上游。
- 未拆分业务服务、未引入 Feign、未拆库、未引入 Saga/TCC/Outbox、未改认证/RBAC 语义。

### 4.2 完成项

| 项 | 结果 |
| --- | --- |
| `mall-gateway` 独立可执行 JAR | ✅ |
| Gateway 依赖边界 | ✅ 无 Servlet MVC/JDBC/MyBatis/MySQL/Flyway/Druid |
| Nacos 3.0.3 部署/认证/持久化 | ✅ |
| Nacos 管理员/Namespace/配置初始化幂等 | ✅ |
| mall-app 注册/注销 | ✅ |
| mall-gateway 注册/注销 | ✅ |
| `lb://mall-app` 路由 | ✅ |
| Nacos 配置读取/刷新 | ✅ `from-nacos` → `refreshed-value` → 恢复 |
| Trace 关联 | ✅ Gateway 与 mall-app 同一 traceId |
| 伪造内部头 | ✅ 无 Token 401；普通用户 + 伪造权限 403 |
| 无实例/超时/无路由 | ✅ 503/504/404 JSON |
| mall-app 重启恢复 | ✅ |
| Gateway 重启恢复 | ✅ |
| Nacos 停止时已有实例 | ✅ 缓存继续服务 |
| Nacos 不可达 + 单体兼容模式 | ✅ mall-app 约 23s 启动，使用本地默认配置 |
| 后端测试 | 177（mall-app 168 + gateway 9），0 失败/错误/跳过 |
| 前端测试/构建 | 13/13；构建成功 |
| OpenAPI | 66 路径零差异 |
| 经 Gateway 完整 E2E | ✅ 商品→下单→支付→发货→收货→评价→售后→取消→超时 |
| Docker Compose | 8 个运行组件全部 healthy |
| K8s | 仅静态 dry-run；未适配 Gateway/Nacos，未部署 |

### 4.3 提交

| 提交 | 内容 |
| --- | --- |
| `b1d271e` | 新增 mall-gateway 模块、路由、Trace、异常处理、9 个测试 |
| `2d47073` | Nacos 接入、配置中心、Compose、Dockerfile.gateway、Nginx、脚本 |
| `4e8f61c` | Phase 2 报告与文档 |

### 4.4 已知问题

| 问题 | 处理 |
| --- | --- |
| Gateway 暂不认证 | Phase 2 范围内由 mall-app 继续认证；后续认证阶段迁移 |
| K8s 未加入 Gateway/Nacos | 后续部署阶段补齐，当前只做静态检查 |
| Gateway 无限流/熔断 | 后续治理阶段 |
| Nacos 镜像依赖镜像站 | `NACOS_IMAGE` 可配置 |
| Compose backend 无宿主端口 | 使用 Gateway 或本地单体兼容模式 |

### 4.5 回滚

- 回到 `phase1-complete-2026-11-18` 或 `f575edd`。
- 无数据库/API 变更；仅回滚部署时可将 Nginx 上游改回 `backend:8080`，并使用 `start-dev.ps1` 单体兼容模式。

---

## 5. Phase 3 记录（2026-11-18，user/auth）

### 5.1 目标与调整

- 按技术负责人确认：Phase 3 拆分 user/auth，Phase 4 顺延拆 product。
- 同时落地 RS256、Gateway/业务服务双重 JWT 校验、Redis `token_version`、Feign 服务身份。
- 不拆 product/inventory/trade/payment/content；不引入 Saga/Outbox；不改前端 API。

### 5.2 完成项

| 项 | 结果 |
| --- | --- |
| `mall-user-service` 独立可执行 JAR | ✅ |
| Nacos 服务名 `mall-user` / `lb://mall-user` | ✅ |
| `mall_user` schema + 专用账号 | ✅ 7 用户表 + `auth_version_sync` |
| 用户 API 迁移 | ✅ auth/users/address/admin user/role/permission |
| RS256 私钥只在 user | ✅ `kid=mallagent-2026-11` |
| Gateway RS256/iss/aud/exp/alg/type/blacklist/version | ✅ |
| 业务服务独立校验 JWT | ✅ `mall-app`、`mall-user` |
| 不信任 Gateway 普通身份头 | ✅ 不注入、不读取 |
| Redis 权限版本一致性 | ✅ 先删后提交、补偿表、30s 重试、fail closed |
| Feign UserQuery/Address/Version | ✅ HMAC 服务令牌 |
| 内部接口不暴露 | ✅ Gateway 无 `/internal/**` 路由 |
| Gateway 路由拆分 | ✅ user 具体路由在 app 通配之前 |
| 测试迁移 | ✅ 12 个用户测试迁到 user-service |
| 后端测试 | ✅ 188，0 失败/错误/跳过 |
| 安全专项 | ✅ RS256 6 个 + 权限版本 4 个 + 真实 E2E |
| OpenAPI | ✅ 公开 66 路径零差异 |
| 专用库 E2E | ✅ `mallagent_phase3_e2e` / `mall_user_phase3_e2e` |
| 超时 E2E | ✅ 订单取消、库存释放 |
| 故障恢复 | ✅ user/Redis/Gateway/backend/Nacos |
| Docker Compose | ✅ 8 组件 healthy，user 无宿主端口 |
| 数据迁移/校验/回滚演练 | ✅ 隔离 schema，行数/孤儿/回滚通过 |
| 实际开发数据切换 | ⛔ 未执行，等待技术负责人确认 |

### 5.3 测试与环境

- 后端：`mvn clean verify`，188 tests。
- 服务测试分布：`mall-app` 156、`mall-user-service` 13、`mall-gateway` 9、`mall-common-security` 6、`mall-user` 4。
- 用户测试库：`mall_user_test`；业务测试库：`mallagent_test`；E2E 专用库：`mallagent_phase3_e2e`、`mall_user_phase3_e2e`。
- Redis 测试 DB 1；生产/开发 Redis DB 0。
- 真实 E2E 经 Gateway 18082 完成注册/登录/地址/下单/支付/发货/收货/评价/售后/退款/取消/超时。

### 5.4 证据位置

| 内容 | 位置 |
| --- | --- |
| 全量测试日志 | `scripts/baseline/phase3-final-verify.log` |
| 专用库 E2E | `scripts/baseline/phase3-e2e-dedicated.log` |
| 超时 E2E | `scripts/baseline/phase3-e2e-timeout-dedicated.log` |
| OpenAPI 导出/合并 | `scripts/baseline/openapi-*-phase3.json`、`openapi-after-phase3-public.json` |
| 数据迁移演练 SQL | `scripts/migration/phase3/` |
| 故障恢复输出 | `scripts/baseline/phase3-*.log`、`.run/fail-*.json` |
| 完整报告 | `docs/microservices/phase3-report.md` |

### 5.5 已知问题

| 问题 | 处理 |
| --- | --- |
| 实际开发数据未切换 | 等待确认后执行迁移脚本 |
| `OrderService.create` 事务内 Feign 地址查询 | Phase 5/6 拆 trade 前重构 |
| K8s 未适配 user/RS256 | 部署阶段补齐 |
| 旧 HMAC token 失效 | 前端重新登录；无生产数据切换前影响可控 |

### 5.6 回滚

- 代码：`phase2-complete-2026-11-18`。
- 数据：旧库 `mallagent` 用户表未覆盖；必要时执行回滚脚本。
- 部署：停止 `user`，恢复 Phase 2 路由/单体兼容模式。

---

## 6. Phase 4 记录（2026-11-18，product）

### 6.1 目标与范围

- 拆分 `mall-product` 独立服务、`mall_product` schema、Flyway 和账号。
- 商品查询契约 Feign 化；Gateway 商品路由。
- 商品与库存数据归属分离；商品写不做跨服务事务。
- 不拆库存/交易/支付/售后/内容；不引入 ES/新业务。

### 6.2 完成项

| 项 | 结果 |
| --- | --- |
| `mall-product-service` 独立 JAR | ✅ |
| Nacos `mall-product` | ✅ |
| `mall_product` schema + 账号 | ✅ 8 张商品表 |
| Flyway V1–V3 | ✅ 空库执行 |
| 商品 API 迁移 | ✅ 分类/品牌/SPU/SKU/规格/上下架 |
| Feign SKU/SPU 查询 | ✅ 单条/批量，上限 200 |
| 商品内部接口认证 | ✅ target + caller 白名单 |
| 商品服务 JWT/token_version | ✅ 公钥、独立校验、管理端权威 |
| Gateway 路由 | ✅ product 公开/管理；reviews 仍 app |
| 商品缓存 | ✅ 商品服务独占；写后失效；下单不依赖缓存 |
| 库存归属 | ✅ stock 仍在 app；无重复库存字段 |
| 订单价格/快照 | ✅ 实时校验 + 快照 |
| 测试 | ✅ 192 全绿 |
| 专用库 E2E | ✅ 商品/用户/交易全链路 |
| 超时 E2E | ✅ |
| 故障恢复 | ✅ product/DB/Redis/Nacos/Gateway/app |
| OpenAPI | ✅ 66 零差异 |
| Compose | ✅ 9 组件 healthy；product 无宿主端口 |
| 私钥隔离 | ✅ product/gateway/backend 仅 public.pem |
| 数据迁移/回滚演练 | ✅ 商品 8 表复制/校验/反向 |
| 实际开发数据切换 | ⛔ 未执行，待全部服务拆分 |

### 6.3 测试与环境

- `mvn clean verify`：192 tests。
- `mall-app` 135、`mall-product-service` 25、`mall-user-service` 13、`mall-gateway` 9、`mall-common-security` 6、`mall-user` 4。
- 专用库：`mallagent_phase4_e2e`、`mall_user_phase4_e2e`、`mall_product_phase4_e2e`。
- 前端 13 tests、build 成功。

### 6.4 证据位置

- `docs/microservices/phase4-report.md`
- `docs/microservices/phase3-review.md`
- `scripts/baseline/phase4-*.log`
- `scripts/baseline/openapi-*-phase4.json`
- `scripts/migration/phase4/`

### 6.5 已知问题

| 问题 | 处理 |
| --- | --- |
| 实际开发商品数据未迁移 | 全部服务拆分后统一迁移 |
| 订单事务内商品/地址 Feign | Phase 5 前置重构 |
| 商品 DB 不可用返回 500 | 统一异常映射改 503 |
| HMAC 共享密钥 | 部署阶段独立密钥 + nonce 重放缓存 |
| K8s 未适配 | 统一部署阶段 |

### 6.6 回滚

- 代码：`phase3-complete-2026-11-18`。
- 部署：Gateway 商品路由回 `lb://mall-app`；停止 product。
- 数据：旧库商品表保留；必要时执行 `migrate-product.ps1 -Action Rollback`。

---

## 7. Phase 5 记录（2026-11-19，inventory + 分布式一致性）

### 7.1 完成项

| 项 | 结果 |
| --- | --- |
| mall-inventory-service / Nacos | ✅ |
| mall_inventory schema/账号/Flyway | ✅ stock + operation + inbox |
| 预留状态机/幂等 hash | ✅ |
| 订单创建意图 + Reserve | ✅ |
| 支付/取消/售后 Outbox | ✅ |
| RabbitMQ + Outbox + DLQ | ✅ |
| 消费幂等/乱序/重试 | ✅ |
| 对账 | ✅ 意图恢复、订单库存状态 |
| 服务令牌 nonce | ✅ |
| 测试 | ✅ 205 |
| 专用库 E2E/超时/故障 | ✅ |
| OpenAPI | ✅ 66 |
| Compose | ✅ 10 组件 |
| 数据迁移/回滚演练 | ✅ 64/110 行 |
| 实际数据切换 | ⛔ 未执行 |

### 7.2 已知问题

- 共享 HMAC 密钥、每调用方独立密钥未完成。
- 售后回补公开状态仍 COMPLETED，补偿靠 Outbox/对账。
- 实际用户/商品/库存迁移待全部服务拆分后统一执行。
- K8s 未适配。

### 7.3 回滚

- 代码：phase4-complete-2026-11-18。
- 部署：Gateway 库存路由回 mall-app，停止 inventory。
- 数据：旧库 stock 表保留；执行 migrate-inventory.ps1 -Action Rollback。

---

## 8. 变更记录

| 日期 | 阶段 | 变更 |
| --- | --- | --- |
| 2026-11-18 | Phase 0 | 建立迁移分支/tag；完成基线与版本烟测；更新 CLAUDE.md；新增架构决策/基线报告/进度文档 |
| 2026-11-18 | Phase 1 | 完成 Maven 多模块化；提取 common/api/8 业务模块；168 测试、OpenAPI、E2E、Docker Compose 验收通过 |
| 2026-11-18 | Phase 2 | 完成 Gateway + Nacos 3.0.3；177 测试、OpenAPI、经 Gateway E2E、故障恢复、Docker Compose 验收通过 |
| 2026-11-18 | Phase 3 | 完成 user/auth 拆分、RS256、Redis 权限版本、Feign 服务身份；188 测试、66 路径 OpenAPI、专用库 E2E、故障恢复、Compose 通过；实际数据切换待确认 |
| 2026-11-18 | Phase 3 补充 | 修复权限版本回写竞态、管理端权威校验、服务令牌 target/allowlist；前端 13/13、build 成功；后端 192 |
| 2026-11-18 | Phase 4 | 完成 product 拆分、8 表 schema、Feign、Gateway 路由；192 测试、66 路径 OpenAPI、专用库 E2E/故障/Compose 通过；实际数据迁移待统一执行 |
| 2026-11-19 | Phase 5 | 完成 inventory 拆分、预留状态机、Outbox/RabbitMQ、Saga/对账；205 测试、66 路径 OpenAPI、专用库 E2E/故障/迁移演练通过；实际数据切换待统一执行 |

## 8. Phase 5.1 补强记录（2026-11-19）

- Reserve 响应丢失：503 后 operation RESERVED、intent RESERVING；同 key 重试 201 且仅一订单/一预留；孤儿预留回收。
- Outbox Publisher ACK 后宕机：lease 回收、同 Event ID 重发、库存只变更一次。
- Consumer ACK 前宕机：同 Event ID 重投，Inbox 幂等。
- 库存网络隔离：用户/商品可用，订单 503，恢复后重试成功。
- 售后 PENDING_RESTORE -> RESTORED 观测；退款事实不回滚。
- pairwise HMAC + nonce；共享主密钥不再用于生产 Compose。
- 测试 206；未完成 method/path/body 绑定和实际数据迁移。

## Phase 6 记录（2026-11-19，trade）

- 新增 `mall-trade-service`，独立 `mall_trade` schema/Flyway；cart/order/timeout/outbox/intent 迁移。
- mall-app 生产移除交易实现，仅 test-scope 保留原交易回归；支付/售后通过 Feign 协调。
- Gateway 路由 cart/orders/admin orders 到 trade；库存/用户/商品路由保持。
- 真实 E2E、超时、支付取消竞态通过；OpenAPI 66；Compose 增加 trade。
- 请求 method/path/query/body 签名绑定已实现，新增单测；最终全量回归因本机资源限制未在最后一次调整后重跑。
- 实际数据迁移未执行；迁移/回滚隔离演练通过。
