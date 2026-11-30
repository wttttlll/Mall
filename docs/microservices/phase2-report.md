# Phase 2 执行报告：Gateway + Nacos 基础设施

> 执行日期：2026-11-18
> 分支：`feature/microservices`
> 起始 HEAD：`f575edd`（Phase 1 完成）
> 阶段状态：**Phase 2 完成（待技术负责人签字）**
> 范围：只接入 Gateway/Nacos 基础设施；未拆分业务服务、未引入 Feign、未拆分数据库、未引入分布式事务、未改业务状态机。

---

## 0. 结论摘要

1. 当前运行架构：`Vue 3 → Nginx → mall-gateway → lb://mall-app`。
2. `mall-gateway` 是独立 WebFlux 服务，只负责路由、Trace、内部头清理和网关异常响应；**不实现 JWT 权限系统**，认证仍由 `mall-app` 完成。
3. `mall-app` 与 `mall-gateway` 均已注册到 Nacos 3.0.3；Nacos 使用 `mallagent-dev` namespace、`MALLAGENT` group。
4. Nacos 配置中心只迁移了一个无副作用的演示配置项 `mallagent.config.demo`，已验证启动读取和动态刷新。
5. 后端测试：原 **168** 个测试全部保留通过，新增 **9** 个 Gateway 单元测试，总计 **177** 个，0 失败/错误/跳过。
6. 前端 13 个测试通过，构建成功。
7. OpenAPI：66 个业务路径，路径/方法/请求/响应/schema **零差异**。
8. 通过 Gateway 完成完整业务 E2E（商品、注册登录、刷新/退出、RBAC、地址、购物车、下单、支付、取消、超时取消、发货、收货、售后、收藏、评价）。
9. Docker Compose 8 个运行组件全部 healthy；Nginx 上游已切换为 Gateway。
10. K8s 清单仅做静态 dry-run；**未实际部署**，且现有清单尚未加入 Gateway/Nacos，不能标记为 K8s 部署通过。

---

## 1. 当前运行架构

```text
Browser (Vue 3)
  -> Nginx (Compose 8088 / Vite 5173)
  -> mall-gateway (WebFlux, 8080; host 18082)
  -> lb://mall-app (Nacos discovery)
  -> mall-app (Spring MVC, 8080 internal; host not exposed in Compose)
  -> MySQL / Redis / RabbitMQ

Nacos 3.0.3 (8848 / 9848 / console 8849)
  <- mall-gateway 注册 + 配置
  <- mall-app 注册 + 配置
```

本地 Gateway 模式：Gateway 8080、mall-app 18080/18081、Vite 5173。
本地单体兼容模式：mall-app 8080、Vite 5173、Nacos 关闭。

---

## 2. 实际修改与新增

### 2.1 新增模块与文件

| 文件/目录 | 内容 |
| --- | --- |
| `mall-gateway/pom.xml` | WebFlux Gateway、Nacos Discovery/Config、LoadBalancer、Actuator |
| `mall-gateway/src/main/java/com/mallagent/gateway/` | 启动类、Trace 过滤器、内部头清理、错误映射/处理器 |
| `mall-gateway/src/main/resources/application.yml` | 路由、Nacos、超时、管理端点 |
| `mall-gateway/src/test/java/...` | 9 个 Gateway 单元测试 |
| `Dockerfile.gateway` | Gateway 多阶段镜像 |
| `config/nacos/mallagent-common.yaml` | Nacos 非敏感公共配置模板 |
| `config/nacos/init-nacos.sh` | 可重复执行的 Nacos 管理员/Namespace/配置初始化 |
| `scripts/nacos/init-nacos.ps1` | Windows 初始化包装脚本 |
| `scripts/start-dev-gateway.ps1` | 本地 Gateway 模式启动 |
| `scripts/baseline/check-gateway-boundaries.ps1` | Gateway 依赖边界检查 |

### 2.2 修改

| 文件/目录 | 内容 |
| --- | --- |
| 根 `pom.xml` | 引入 Spring Cloud 2025.0.0 / SCA 2025.0.0.0 BOM；加入 `mall-gateway` |
| `mall-app/pom.xml` | Nacos Discovery/Config；排除 Nacos Config 默认带入的 Druid |
| `mall-app/src/main/resources/application.yml` | `spring.application.name=mall-app`、`spring.config.import`、Nacos 注册/配置 |
| `mall-app/src/test/resources/application-test.yml` | 测试禁用 Nacos，保持 168 个测试 |
| `mall-app/.../bootstrap/config/NacosConfigProbe.java` | 配置读取/刷新探针 |
| `docker-compose.yml` | Nacos + nacos-init + gateway；backend 不再映射宿主端口；Nginx 上游改为 gateway |
| `Dockerfile` | 复制 `mall-gateway` 目录，保证 Reactor 完整 |
| `frontend/nginx.conf` | `/api/` 上游改为 `gateway:8080`；透传 `X-Trace-Id` |
| `.env.example` | Nacos/Gateway 配置项 |
| `scripts/start-dev.ps1` | 明确本地单体兼容模式，关闭 Nacos |
| `scripts/start-docker.ps1` | Nacos/Gateway 端口与提示 |
| `scripts/stop-dev.ps1` | 支持 gateway PID、Nacos 停止 |
| `scripts/baseline/check-module-dependencies.mjs` | 加入 gateway 内部依赖规则 |

---

## 3. Gateway 依赖树与边界

### 3.1 依赖树关键项

| 依赖 | 版本 |
| --- | --- |
| `spring-cloud-starter-gateway-server-webflux` | 4.3.0 |
| `spring-cloud-gateway-server-webflux` | 4.3.0 |
| `spring-cloud-starter-loadbalancer` | 4.3.0 |
| `spring-cloud-starter-alibaba-nacos-discovery` | 2025.0.0.0 |
| `spring-cloud-starter-alibaba-nacos-config` | 2025.0.0.0 |
| `nacos-client` | 3.0.3 |
| `spring-boot-starter-webflux` | 3.5.16 |
| `mall-common-core` | 0.0.1-SNAPSHOT |

### 3.2 禁止依赖检查

`scripts/baseline/check-gateway-boundaries.ps1` 实测通过，确认不存在：

- `spring-boot-starter-web`
- `spring-webmvc`
- `tomcat-embed-core`
- MyBatis
- `spring-jdbc`
- MySQL 驱动
- HikariCP
- Druid
- Flyway

> SCA 的 Nacos Config starter 默认会带入 `druid-spring-boot-starter`，Gateway 与 mall-app 均已显式排除。

---

## 4. 路由设计

- 使用 Spring Cloud Gateway 4.3.0 新配置前缀：
  `spring.cloud.gateway.server.webflux.routes`。
- 路由只有一条：
  - `id=mall-app-api`
  - `uri=lb://mall-app`
  - `predicates=Path=/api/v1/**`
- 保留原有 `/api/v1/**` 路径、HTTP 方法、参数、请求体、Authorization 头。
- 不配置 `StripPrefix`/`RewritePath`。
- `discovery.locator.enabled=false`，不自动暴露 Nacos 中所有服务。
- Gateway 不暴露 `/internal/**`、`/actuator/**`、`/v3/api-docs`、`/swagger-ui/**`。
- Connect timeout 2s，Response timeout 10s；未配置重试过滤器。
- 不做无条件的 POST/PUT/DELETE 自动重试。

### 4.1 验证结果

```text
GET http://127.0.0.1:8080/api/v1/products -> 200
GET http://127.0.0.1:8080/api/v2/nope      -> 404 {"code":10003,"message":"请求路径不存在"}
GET http://127.0.0.1:8080/actuator/health  -> 404
GET http://127.0.0.1:8080/v3/api-docs      -> 404
GET http://127.0.0.1:8080/internal/foo     -> 404
```

---

## 5. Nacos 部署、认证与注册

### 5.1 部署

- 镜像：`${NACOS_IMAGE:-nacos/nacos-server:v3.0.3}`，版本固定 3.0.3。
- 当前环境 Docker Hub 直连不可用，本地 `.env` 使用
  `docker.m.daocloud.io/nacos/nacos-server:v3.0.3`；镜像 URL 可配置，未永久硬编码。
- `MODE=standalone`；JVM 256m/512m。
- 数据持久化：
  - `mallagent-nacos-data:/home/nacos/data`
  - `mallagent-nacos-logs:/home/nacos/logs`
- 端口：
  - 8848（server）
  - 9848（gRPC）
  - 8849（console，容器 8080）
  - 全部只绑定 `127.0.0.1`。

### 5.2 认证

- `NACOS_AUTH_ENABLE=true`
- `NACOS_AUTH_TOKEN` 必须为至少 32 字节 Base64，由 `.env` 注入。
- `NACOS_AUTH_IDENTITY_KEY/VALUE` 由 `.env` 注入。
- 管理员密码 `NACOS_ADMIN_PASSWORD` 由 `.env` 注入，不提交 Git。

### 5.3 初始化顺序与幂等

顺序：

```text
Nacos healthy
  -> nacos-init（管理员 -> Namespace -> 配置）
  -> mall-app healthy
  -> gateway healthy
  -> frontend
```

初始化脚本行为：

1. 等待 `/nacos/v3/admin/core/state` 可用。
2. 尝试用 `NACOS_ADMIN_PASSWORD` 登录。
3. 登录失败时调用一次 `/nacos/v3/auth/user/admin` 初始化；
   如果管理员已存在但密码不同，脚本失败并**不重置密码**。
4. Namespace 非 `public` 时，通过 `/nacos/v3/admin/core/namespace` 创建；已存在则跳过。
5. 配置已存在时默认跳过；只有显式 `NACOS_FORCE_CONFIG_PUBLISH=true` 才覆盖。

实测：

```text
第一次：admin initialized; config published
第二次：admin login ok; config already exists; skip
```

Namespace：

- `mallagent-dev`（本地/开发）
- 生产建议 `mallagent-test` / `mallagent-prod`
- Group：`MALLAGENT`
- 服务名：`mall-app`、`mall-gateway`
- Data ID：`mallagent-common.yaml`

### 5.4 注册发现

```text
mall-app      -> 172.18.0.5:8080 healthy
mall-gateway  -> 172.18.0.6:8080 healthy
```

- mall-app 停止后 Nacos 实例被移除，Gateway 返回 503。
- mall-app 重启后自动重新注册，Gateway 路由恢复。
- Nacos 停止时，已有 Gateway/实例使用本地缓存继续服务；Nacos 恢复后重新注册。
- 客户端 `fail-fast=false`，Nacos 不可用时应用可启动并重试注册；配置 import 为 `optional:`，缺失时使用本地默认值。

---

## 6. Nacos 配置中心

### 6.1 配置项

| 项 | 值 |
| --- | --- |
| Namespace | `${NACOS_NAMESPACE}`，本地 `mallagent-dev` |
| Group | `${NACOS_GROUP}`，默认 `MALLAGENT` |
| Data ID | `mallagent-common.yaml` |
| 导入方式 | `spring.config.import=optional:nacos:mallagent-common.yaml?group=...&refreshEnabled=true` |
| 缺失策略 | optional，使用本地 `application.yml` 默认值启动 |
| 敏感信息 | 数据库密码、JWT、Nacos 密码只走环境变量/Secret |

模板内容只有：

```yaml
mallagent:
  config:
    demo: from-nacos
```

### 6.2 优先级与刷新

- 本地 `application.yml` 保留启动必需的最小配置。
- Nacos 只承载少量非敏感公共配置，不搬迁数据源、事务管理器、JWT Secret。
- `refreshEnabled=true`；`NacosConfigProbe` 在启动和 `EnvironmentChangeEvent` 时记录值。
- 实测：

```text
startup: mallagent.config.demo=from-nacos
update:  mallagent.config.demo=refreshed-value
refresh observed after 4s
restore:  mallagent.config.demo=from-nacos
```

- 数据源、事务管理器、认证密钥等关键配置不支持动态刷新，必须重启。

---

## 7. 请求链路标识

- Gateway `TraceIdGlobalFilter`：
  - 读取 `X-Trace-Id`；
  - 只接受 `[A-Za-z0-9_-]{8,64}`；
  - 缺失/非法时生成 32 位十六进制；
  - 写入 exchange attribute、下游请求头、响应头；
  - 使用 `beforeCommit` 写入响应头，避免与 mall-app 重复。
- mall-app 原有 `TraceIdFilter` 读取同一请求头，写入 MDC 和响应头。
- 实测：

```text
请求头：X-Trace-Id: phase2local123456
响应头：X-Trace-Id: phase2local123456
mall-app 日志：[phase2local123456] ...
```

- Gateway 不使用 MDC/ThreadLocal 传播；日志显式带 traceId。
- 非法 trace id 被替换为 32 位 hex；不向客户端回显原始非法值。

---

## 8. 安全边界

- Phase 2 **不**在 Gateway 实现 JWT/RBAC；mall-app 继续完成 JWT 签名校验、黑名单、用户/角色/权限加载和 `@PreAuthorize`。
- Gateway 透传 `Authorization`，不解析、不记录 Token。
- Gateway 清理客户端伪造：
  - `X-User-Id`
  - `X-Username`
  - `X-Roles`
  - `X-Permissions`
  - `X-Token-Version`
  - `X-Token-Jti`
  - `X-Token-Exp`
  - `X-Internal-Token`
  - `X-Gateway-Token`
  - `X-System-Call`
  - `X-Caller-Service`
- 实测：
  - 无 Token 访问管理接口 -> 401 `10001`。
  - 无 Token + 伪造 `X-User-Id`/`X-Permissions` -> 401。
  - 普通用户 Token + 伪造权限头 -> 403 `10002`。
  - 登录、刷新、退出、401/403 行为与 Phase 1 一致。
- 公开路径仍由 mall-app 的 SecurityConfig 决定；Gateway 路由不改变业务白名单。
- Gateway 不暴露内部/管理端点；Swagger 不通过 Gateway 公开。
- CORS：保持前端同源（Nginx/Vite 代理），Gateway 未新增 CORS 头，Nginx 未新增 CORS 头，避免重复。

---

## 9. 异常处理

Gateway 自身异常统一返回与 mall-app 一致的 JSON 结构（code/message/data/traceId/timestamp）：

| 场景 | HTTP | code | 实测 |
| --- | --- | --- | --- |
| 未匹配路由 | 404 | 10003 | ✅ |
| 无可用 mall-app 实例 | 503 | 10503 | ✅ |
| 下游连接失败 | 503 | 10503 | ✅ |
| 下游超时 | 504 | 10503 | ✅（约 10s） |
| 请求体过大 | 413 | 10000 | 单元测试覆盖 |
| 非法请求参数 | 400 | 10000 | 由 mall-app 原样返回 |
| 未知网关异常 | 500 | 10500 | 单元测试覆盖 |

- mall-app 的业务错误响应原样透传，不被 Gateway 覆盖。
- 实测无实例：

```json
{"code":10503,"message":"没有可用的 mall-app 实例","data":null,"traceId":"...","timestamp":"..."}
```

- 实测超时：

```json
{"code":10503,"message":"下游服务响应超时","data":null,"traceId":"...","timestamp":"..."}
```

- 未配置自动重试；下单、支付、退款、库存请求不会因 Gateway 被自动重放。

---

## 10. 测试结果

### 10.1 后端

```text
mvn clean verify
mall-app:   Tests run: 168, Failures: 0, Errors: 0, Skipped: 0
mall-gateway: Tests run: 9, Failures: 0, Errors: 0, Skipped: 0
总计: 177 个测试，0 失败/错误/跳过
BUILD SUCCESS
```

- Phase 0/1 的 31 个测试类逐类对比完全一致；没有删除、跳过或弱化断言。
- 新增 2 个 Gateway 测试类：
  - `GatewayFilterTest`（3）
  - `GatewayErrorMapperTest`（6）
- 测试 profile 禁用 Nacos，原有 168 个测试不依赖注册中心/配置中心。

### 10.2 前端

```text
npm test：4 文件、13 测试通过
npm run build：成功（1.28s）
```

### 10.3 OpenAPI

```text
从 mall-app（Compose 内部）导出：66 paths
before paths: 66
after  paths: 66
added/removed/changed: 0
components.schemas equal: true
```

- Gateway 不新增业务 API。
- `/v3/api-docs` 不通过 Gateway 暴露。

---

## 11. 完整 E2E（经 Gateway）

使用专用数据库 `mallagent_phase2_e2e`、Redis database 3；未污染原 `mallagent`。

| 链路 | 结果 |
| --- | --- |
| 健康检查 | database/redis/rabbitmq UP |
| 商品列表/详情 | 60 条 |
| 注册/登录、`/users/me` | 成功 |
| Token 刷新/退出 | 成功；退出后旧 Access Token 401 |
| RBAC 越权 | 普通用户访问管理端 403 / 10002 |
| 地址 | 成功 |
| 购物车 | 成功 |
| 下单/库存锁定 | `PENDING_PAYMENT` |
| 模拟支付/库存扣减 | `SUCCESS` |
| 取消/库存释放 | `CANCELLED` |
| 超时取消 | 订单自动 `CANCELLED`，库存 80→78/锁定 2→80/锁定 0 |
| 发货/确认收货 | `SHIPPED` → `COMPLETED` |
| 售后申请/审核/退款/回补 | `COMPLETED`，退款/回补 SUCCESS |
| 收藏/评价 | 成功 |

E2E 脚本：`scripts/baseline/phase1-e2e.mjs`、`phase1-timeout-e2e.mjs`，通过 `E2E_BASE=http://127.0.0.1:8080` 经 Gateway 执行。

---

## 12. 故障与恢复验证

| 场景 | 操作 | 结果 |
| --- | --- | --- |
| mall-app 停止 | 停止实例 | Gateway 503 `10503` |
| mall-app 重启 | 重新启动 | 自动注册，Gateway 200 |
| Gateway 重启 | Compose restart | 自动注册，路由恢复 200 |
| 下游超时 | `docker pause backend` | 504 `10503`，约 10s；unpause 后 200 |
| Nacos 停止 | `docker compose stop nacos` | 已有实例缓存继续服务，Gateway 200 |
| Nacos 恢复 | `docker compose up -d nacos` | 重新注册，Gateway 200 |
| Nacos 完全不可达 + 单体模式 | `NACOS_ADDR=127.0.0.1:19999`、discovery/config 关闭 | mall-app 约 23s 启动，配置探针为 `local-default`，健康检查 200 |
| 非法 trace | `bad value!` | 替换为 32 位 hex |
| 伪造内部头 | 无 Token / 普通用户 Token | 401 / 403 |
| 无路由 | `/api/v2/nope` | 404 `10003` |
| 内部/管理端点 | `/internal/**`、`/actuator/**`、`/v3/api-docs` | 404 |

---

## 13. Docker Compose

运行组件：

```text
mysql, redis, rabbitmq, nacos, nacos-init, backend(mall-app), gateway, frontend
```

端口：

| 组件 | 宿主端口 | 说明 |
| --- | --- | --- |
| gateway | 127.0.0.1:18082 → 8080 | 前端/API 唯一入口 |
| gateway management | 127.0.0.1:18083 → 8081 | Actuator |
| frontend | 127.0.0.1:8088 → 80 | Nginx |
| nacos | 127.0.0.1:8848 / 9848 / 8849 | server/gRPC/console |
| mysql/redis/rabbitmq | 127.0.0.1 端口 | 与 Phase 1 一致 |
| backend (mall-app) | 不映射宿主端口 | 仅 Compose 内部网络 |

- Nginx `/api/` 上游：`gateway:8080`。
- Nacos 数据卷：`mallagent-nacos-data`、`mallagent-nacos-logs`。
- 未执行 `docker compose down -v`；原有 MySQL 数据卷保留。
- `docker compose up -d --build --wait` 全部 healthy；`docker compose config --quiet` 通过。

---

## 14. Kubernetes

- 现有 `k8s/` 清单 `kubectl apply --dry-run=client -f k8s/` 通过。
- **未实际部署**。
- 当前 K8s 清单尚未加入 Gateway/Nacos；直接部署无法形成 Gateway→mall-app 链路。
- Phase 2 不能标记 K8s 部署通过；建议在后续部署阶段补充：
  - Nacos StatefulSet/Service/PVC、认证 Secret；
  - Nacos 初始化 Job；
  - mall-gateway Deployment/Service；
  - mall-app 增加 Nacos 环境变量；
  - 前端 Nginx 上游改为 gateway；
  - NetworkPolicy/PDB/探针。

---

## 15. 已知问题与风险

| 问题 | 影响 | 处理 |
| --- | --- | --- |
| Gateway 暂不认证 | 认证仍由 mall-app 完成 | Phase 3/4 认证阶段再迁移；符合本阶段范围 |
| Nacos 初始化脚本依赖 localhost/容器网络 | 本地/Compose 已验证 | 生产 K8s 需适配 Job/Service |
| Gateway 无 Redis/限流/熔断 | 仅有基础超时 | 后续治理阶段 |
| Nacos 镜像需镜像站 | Docker Hub 直连不可用 | `NACOS_IMAGE` 可配置；本地 `.env` 使用镜像站 |
| K8s 未适配 Gateway/Nacos | 不能直接部署 | 后续阶段补齐，静态检查 only |
| Compose backend 无宿主端口 | 不能直接访问 Swagger | 使用 Gateway 或本地单体兼容模式 |
| `mallagent.config.demo` 是探针 | 非业务配置 | 保留用于配置验证，可在治理阶段移除 |
| E2E 数据库/Redis DB 保留 | 本机多一个测试库/DB | 专用隔离环境，不影响原数据 |
| Gateway 依赖 Nacos Config 默认带 Druid | 数据库连接池 | 已显式排除并自动检查 |

---

## 16. Git 提交与回滚

| 提交 | 内容 |
| --- | --- |
| `b1d271e` | 新增 mall-gateway 模块、路由、Trace、异常处理、9 个测试 |
| `2d47073` | Nacos 接入、配置中心、Compose、Dockerfile.gateway、Nginx、脚本 |
| `4e8f61c` | Phase 2 报告与文档更新 |

标签：`phase2-complete-2026-11-18`。

回滚：

- 回到 `phase1-complete-2026-11-18` 或 `f575edd`。
- 本阶段无数据库变更、无业务 API 变更；回滚不需要数据复制。
- 若仅回滚部署：Nginx 上游改回 `backend:8080`，移除 gateway/Nacos 服务即可；旧单体兼容模式 `start-dev.ps1` 可直接运行。

---

## 17. Phase 3 计划（未开始）

原计划 Phase 3 拆分 product。Phase 2 发现一个需要技术负责人确认的依赖顺序问题：

- Phase 2 的 Gateway 不认证，认证仍在 mall-app。
- 如果 Phase 3 先拆 product，product 服务需要独立处理 JWT/RBAC；要么依赖用户库（禁止），要么提前把认证/权限迁移到 Gateway/用户服务。
- 因此建议将 **user/auth 提前到 Phase 3**，product 顺延到 Phase 4；或者 Phase 3 只拆 product 只读接口，管理端暂留 mall-app（不推荐，会产生双写/边界混乱）。

推荐 Phase 3（待确认）：
1. 拆分 `mall-user` 为独立服务，使用 `mall_user` schema。
2. Gateway 接管 JWT 校验/身份注入；mall-app 改为信任 Gateway 身份（或先做 HMAC 迁移，RS256 在后续认证阶段）。
3. 其他服务通过本地契约/后续 Feign 读取用户信息。
4. 验证原有 177 个测试、API 兼容、E2E、Nacos 注册。
5. 再进入 product 拆分。

如果技术负责人坚持原顺序，Phase 3 需先明确 product 服务的认证方案，否则不应开始。
