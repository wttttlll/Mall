# Phase 3 执行报告：用户/认证服务拆分

> 阶段：Phase 3（按技术负责人 2026-11-18 调整，先拆 user/auth，product 顺延到 Phase 4）
> 完成日期：2026-11-18
> 分支：`feature/microservices`
> 结论：功能、数据隔离、认证安全、测试、E2E、故障恢复、OpenAPI、Docker Compose 均已实际验证；**实际开发数据切换未执行，等待技术负责人明确确认**。

---

## 1. 阶段目标与范围

本阶段把用户、RBAC、认证、收货地址从 `mall-app` 提取为独立服务 `mall-user`，同时落地原先计划在 Phase 4 的 RS256、Redis `token_version` 和服务间认证。

完成范围：

- 新增 `mall-user-service` 可执行服务，Nacos 服务名 `mall-user`。
- 新增独立 schema `mall_user` 和只授权该 schema 的 `mall_user` 数据库账号。
- 用户相关 HTTP API 迁移到 `mall-user`；`mall-app` 不再读写用户表。
- RS256 JWT：私钥只挂载到 `mall-user`；Gateway、`mall-app` 只持有公钥。
- Gateway 执行签名、有效期、issuer、audience、token 类型、黑名单和 `token_version` 校验。
- `mall-app` 与 `mall-user` 各自独立校验 JWT；不信任 Gateway 注入的普通身份头。
- Feign `UserQueryApi` / `UserAddressQueryApi`；`/internal/**` 使用 HMAC 服务令牌，Gateway 不暴露。
- Redis 权限版本与数据库 `token_version` 一致性、失败补偿表 `auth_version_sync`。
- Gateway 路由拆分：认证/用户/地址/管理端用户权限到 `lb://mall-user`，其余到 `lb://mall-app`。
- 测试迁移、数据迁移/回滚演练、Docker Compose、脚本、文档。

未进入 Phase 4；未拆分 product/inventory/trade/payment/content；未引入 Saga/Outbox；未改前端 API 契约。

---

## 2. 交付物

| 交付物 | 位置 |
| --- | --- |
| 用户服务启动器 | `mall-user-service/` |
| 用户业务库/服务 | `mall-user/`（Auth/RBAC/Address/AuthVersion） |
| 公共 JWT/服务令牌 | `mall-common/mall-common-security/` |
| Feign 契约 | `mall-api/mall-api-user/` |
| Gateway 认证过滤器 | `mall-gateway/.../GatewayAuthFilter.java` |
| 用户服务 Flyway | `mall-user-service/src/main/resources/db/migration/V1–V3` |
| 数据迁移脚本 | `scripts/migration/phase3/` |
| 用户镜像 | `Dockerfile.user` |
| Compose 用户服务 | `docker-compose.yml` 的 `user` |
| 测试 | 见第 13 节 |
| 本报告 | `docs/microservices/phase3-report.md` |

---

## 3. 最终运行形态

```text
Vue 3 / Nginx :8088
        |
        v
mall-gateway :8080/8081（宿主 18082/18083）
   |                         |
   | /auth /users/me          | 其他 /api/v1/**
   | /admin/users|roles|perms |
   v                         v
mall-user :8080/8081      mall-app :8080/8081
   |                         |
   | mall_user schema        | mallagent schema（业务表）
   |                         | Feign /internal/user*
   +-------- Redis ----------+
        token_version / blacklist / refresh
```

- Nacos：`mallagent-dev` namespace，`MALLAGENT` group。
- 服务名：`mall-gateway`、`mall-user`、`mall-app`。
- 内部 Feign 只由 `mall-app` 调用 `mall-user`；Gateway 不转发 `/internal/**`。
- 业务服务不映射宿主端口；Compose 内网访问。

---

## 4. 用户服务边界

`mall-user` 负责：

- 注册、登录、刷新、登出；
- 当前用户资料、收货地址；
- 管理员用户列表/详情/状态/角色分配/密码重置；
- 角色、权限树、角色权限分配；
- JWT 签发（唯一持有私钥）；
- 权限版本变更与 Redis 同步。

`mall-app` 保留：

- 商品、库存、购物车、订单、支付、售后、收藏、评价；
- 通过 Feign 查询用户摘要和下单地址快照。

`mall-app` 已移除：

- `mall-user` Maven 依赖；
- 用户 Mapper/Entity/Service；
- `UserDetailsService`、`AuthenticationManager`、`PasswordEncoder`；
- HMAC JWT 签名密钥；
- 管理员初始化。

---

## 5. 数据库拆分与账号隔离

`mall_user` schema 包含 7 张用户表：

`sys_config`、`sys_user`、`sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission`、`user_address`。

另有 `auth_version_sync`（权限版本补偿表）。

- 用户主键、密码哈希、角色/权限 ID、地址 ID 全部保留。
- `sys_user.token_version` 为权威版本。
- Flyway V1/V2/V3 在空库执行成功。
- `mall_user` 账号只授权 `mall_user.*`；`mallagent` 账号只授权 `mallagent.*`。

实际隔离验证：

```text
mall_user  -> mallagent.sys_user  : ERROR 1142 SELECT command denied
mallagent  -> mall_user.sys_user  : ERROR 1142 SELECT command denied
mall_user  -> mall_user.sys_user  : 正常读取
```

用户表仍保留在旧库 `mallagent` 中，作为回滚/迁移输入；`mall-app` 代码不再读写它们。

---

## 6. 数据迁移、校验与回滚演练

脚本目录：`scripts/migration/phase3/`

| 文件 | 用途 |
| --- | --- |
| `01-create-mall-user-schema.sql` | 创建 schema |
| `02-copy-user-data.sql` | 显式列名、保留主键、可重复复制 |
| `03-verify-user-data.sql` | 行数、主键、角色/权限/地址孤儿检查 |
| `04-rollback-user-data.sql` | 维护窗口反向复制 |
| `migrate-user.ps1` | 从 `.env` 读取密码并执行 Copy/Verify/Rollback |

回滚演练在隔离 schema `mall_user_rehearsal` / `mallagent_rehearsal` 执行：

```text
sys_config             0 -> 0
sys_user               9 -> 9
sys_role               3 -> 3
sys_permission        56 -> 56
sys_user_role          9 -> 9
sys_role_permission   84 -> 84
user_address           4 -> 4
孤儿检查              全部 0
```

演练在目标库修改一条用户昵称为 `REHEARSAL_UPDATED`，执行回滚脚本后在 `mallagent_rehearsal` 读回该值，行数与地址数保持 9/4。

**未执行实际开发库覆盖。** 按技术负责人要求，原始开发/生产式数据切换必须单独确认；当前 `mall_user` 仅包含初始化管理员和本轮验证用户。

---

## 7. RS256 与密钥管理

- 算法：RS256，2048 位 RSA。
- 私钥：`.run/jwt/private.pem`，只挂载到 `mall-user`。
- 公钥：`.run/jwt/public.pem`，挂载到 `mall-gateway` 和 `mall-app`。
- 生成脚本：`scripts/security/generate-jwt-keys.mjs`；已存在时跳过，避免误覆盖。
- JWT header 实测：`{"kid":"mallagent-2026-11","alg":"RS256"}`。
- claims：`iss=mallagent`、`aud=mallagent-api`、`sub/username/roles/perms/ver/type/jti/iat/exp`。
- 校验：签名、`alg=RS256`、issuer、audience、exp、clock skew、subject、token 类型、版本号。
- 私钥、密钥内容、内部令牌均未提交；`.env` 已忽略。

安全单测（`JwtSecurityTest`，6 个）：

- 合法 token 通过；
- 错误公钥拒绝；
- 过期拒绝；
- issuer/audience 错误拒绝；
- `alg=none` 无签名 token 拒绝；
- 服务令牌签名/校验、篡改拒绝。

---

## 8. Gateway 认证与内部头

`GatewayAuthFilter` 顺序在 Trace 之后、路由之前：

1. 公开路径直接放行：注册、登录、刷新、公开商品、健康检查；
2. 无 Bearer token -> 401；
3. 校验 RS256 签名、iss/aud/exp/alg；
4. 只接受 `type=access`；
5. 校验 Redis 黑名单；
6. 校验 `token_version`：Redis 未命中时通过服务令牌回源 `mall-user /internal/auth/version/{userId}`；
7. 认证基础设施失败 -> 503/504，fail closed；
8. 不注入任何普通 `X-User-*` 身份头。

实测：

- 无 token：401 `10001`；
- 篡改 token：401；
- 伪造 `X-User-Id` / `X-Roles`：仍 401；
- 普通用户访问管理端：403；
- 修改密码后旧 token：401；
- Redis 停止：503 `10503`「认证缓存不可用」；恢复后 200。

---

## 9. 业务服务独立校验 JWT

`mall-app` 和 `mall-user` 都保留 `JwtAuthenticationFilter`：

- 解析/验证 RS256 公钥；
- 检查 access 类型、黑名单、`token_version`；
- 构造 `JwtUserPrincipal`；
- 继续使用 `@PreAuthorize` 做资源/权限校验；
- 不读取 Gateway 普通身份头；
- 版本缓存不可用时回源用户服务，失败则拒绝。

这样即使绕过 Gateway 直达服务（未来端口暴露/内网调用），也不会仅凭请求头信任身份。

---

## 10. Redis 权限版本一致性

Key：

- `mallagent:auth:user:ver:{userId}`：当前版本，TTL 10 分钟；
- `mallagent:auth:blacklist:{jti}`：访问令牌黑名单；
- `mallagent:auth:refresh:{jti}`：刷新令牌；
- `mallagent:auth:login:fail:{username}`：登录失败计数。

变更流程：

1. 业务事务内先删除 Redis 版本 Key；删除失败则抛异常，事务回滚；
2. 更新 DB `sys_user.token_version`；
3. 事务提交后写新版本；
4. 写失败记录 `auth_version_sync`，30 秒调度重试；
5. Gateway/业务服务缓存未命中时回源 DB 权威版本，不把“缓存未命中”当作通过；
6. Redis/用户服务不可用时 fail closed。

覆盖的触发点：角色变更、角色权限变更、账号禁用/启用、密码重置、登出、刷新令牌撤销。

`AuthVersionServiceTest`（4 个）验证：提交前 Redis 失败不递增 DB、提交后失败写补偿、成功后清理补偿、调度重试成功/失败分支。

---

## 11. Feign、服务身份与事务边界

- `mall-api-user` 新增：
  - `GET /internal/users/{id}`；
  - `POST /internal/users/batch`；
  - `GET /internal/users/{userId}/addresses/{addressId}`；
  - `GET /internal/auth/version/{userId}`。
- `UserQueryClient`、`UserAddressQueryClient`、`TokenVersionClient` 使用不同 `contextId`，修复重复 `FeignClientSpecification`。
- `ServiceTokenFeignInterceptor` 添加：
  - `X-Service-Token: caller|timestamp|nonce|base64url(HMAC-SHA256(...))`；
  - `X-Caller-Service: mall-app`；
  - trace 头。
- `InternalServiceAuthFilter` 校验 5 分钟时钟偏移、常量时间签名比较；非法返回 401。
- 服务令牌与用户 JWT 分离；内部接口不依赖用户身份。
- 下单地址通过 Feign 获取；地址不可用返回 503，不伪造地址。
- 未在本地数据库事务内新增远程调用；`OrderService.create` 仍在事务内调用地址查询，这是本阶段遗留点（见第 19 节）。

Feign 失败实测（暂停用户服务）：

```text
POST /api/v1/orders       -> 503，10503「用户服务暂不可用」，约 8.3s
GET  /api/v1/users/me     -> 504，10503「下游服务响应超时」，约 10.1s
恢复用户服务后           -> 200
```

---

## 12. Gateway 路由与 Nacos

路由顺序（具体在前）：

1. `POST /api/v1/auth/register|login|refresh` -> `lb://mall-user`；
2. `/api/v1/users/me/**` -> `lb://mall-user`；
3. `/api/v1/admin/users/**`、`/roles/**`、`/permissions/**` -> `lb://mall-user`；
4. `/api/v1/**` -> `lb://mall-app`。

- Discovery Locator 关闭。
- `/internal/**` 不配置路由。
- Nacos 实例实测：`mall-user`、`mall-app`、`mall-gateway` 各 1 个健康实例。
- Nacos 停止时已有实例缓存继续服务；恢复后三个服务重新注册。

---

## 13. 测试迁移与结果

最终全量命令：

```powershell
mvn clean verify
```

真实结果：

```text
mall-common-security   Tests run: 6,   Failures: 0, Errors: 0, Skipped: 0
mall-user              Tests run: 4,   Failures: 0, Errors: 0, Skipped: 0
mall-user-service      Tests run: 13,  Failures: 0, Errors: 0, Skipped: 0
mall-gateway           Tests run: 9,   Failures: 0, Errors: 0, Skipped: 0
mall-app               Tests run: 156, Failures: 0, Errors: 0, Skipped: 0
合计                   188
BUILD SUCCESS
```

测试迁移说明：

- 原 `mall-app` 168 个测试中，12 个用户/认证/RBAC/地址测试迁移到 `mall-user-service`：
  - `AuthFlowIntegrationTest` 5；
  - `AddressIntegrationTest` 3；
  - `RbacAdminIntegrationTest` 4。
- `mall-app` 保留 156 个业务测试，用 Mock `UserQueryApi`/`UserAddressQueryApi` 隔离用户服务，不依赖用户数据库。
- 新增 `ProfileIntegrationTest` 1 个，承接原 `FavoriteReviewIntegrationTest` 中通过 `/users/me` 更新昵称的覆盖；评价测试保留订单/评价幂等与隔离断言，未删除或跳测。
- 新增公共安全测试 6 个、权限版本失败路径 4 个。
- Gateway 9 个原测试保留；认证链路由真实 E2E 与安全单测覆盖。
- 没有 `@Disabled`、没有跳过、没有删除业务断言。

分支覆盖说明：原用户测试使用真实 `mall_user_test` 数据库、Redis DB 1 和真实 RS256 测试密钥；`mall-app` 测试使用 `mallagent_test` 和合成用户目录，两个测试库与开发库隔离。

---

## 14. 安全专项测试

| 场景 | 结果 |
| --- | --- |
| 合法 RS256 token | 通过 |
| 错误公钥 | 拒绝 |
| 过期 token | 拒绝 |
| issuer 错误 | 拒绝 |
| audience 错误 | 拒绝 |
| `alg=none` | 拒绝 |
| 服务令牌篡改 | 拒绝 |
| Gateway 无 token | 401 |
| Gateway 伪造身份头 | 401 |
| 普通用户访问管理端 | 403 |
| 密码重置后旧 token | 401 |
| Redis 停止 | 503 fail closed |
| 用户服务停止 | 504/503 fail closed |
| 用户服务暂停（Feign 超时） | 503/504，恢复 200 |

---

## 15. 端到端验收（专用数据库）

专用库：`mallagent_phase3_e2e`、`mall_user_phase3_e2e`。

真实链路：

```text
Vit/Node E2E -> Gateway :18082 -> mall-user / mall-app -> mall_user / mallagent_phase3_e2e
```

通过项：

- 商品列表 60 条、详情；
- 注册、登录、`/users/me`；
- 普通用户访问管理员接口 403；
- 地址创建（用户服务）；
- 购物车；
- 下单（`mall-app` 经 Feign 查询地址并保存快照）；
- 模拟支付；
- 管理员发货、确认收货；
- 收藏、评价；
- 售后申请、审核、完成、退款、库存回补；
- 取消订单。

超时 E2E（`MALLAGENT_ORDER_TIMEOUT_MINUTES=0`）：

```text
stock before: 80 locked: 0
order created: ... PENDING_PAYMENT
stock locked: 78 locked: 2
order after timeout: CANCELLED
stock after: 80 locked: 0
TIMEOUT E2E PASS
```

---

## 16. 故障恢复测试

| 故障 | 实测结果 |
| --- | --- |
| 用户服务暂停 | 下单 503 `10503`（约 8.3s）；`/users/me` 504 `10503`（约 10.1s）；恢复后 200 |
| 用户服务停止 | `/users/me` 504 `10503`（约 2.1s）；启动后 200 |
| Redis 停止 | `/users/me` 503 `10503`「认证缓存不可用」（约 3.2s）；恢复后 200 |
| Gateway 重启 | 健康；商品 200、登录 200、`/users/me` 200 |
| mall-app 重启 | 健康；商品 200、`/users/me` 200 |
| Nacos 停止 | 已有实例缓存继续服务；商品/登录 200 |
| Nacos 恢复 | 健康；三个服务重新注册，商品/登录 200 |

所有认证基础设施失败路径均为拒绝，没有无条件放行。

---

## 17. OpenAPI 兼容性

- `mall-user` 公开路径：21（含 4 个内部接口，合并时排除）。
- `mall-app` 公开路径：49。
- 合并后公开业务路径：66。
- 对比 Phase 0 基线：`added=0`、`removed=0`、`changed operations=0`、`components.schemas equal=true`。
- 内部 Feign 接口 `/internal/**` 不计入公开 API。
- 比较时仅忽略 Springdoc 自动 `operationId` 序号和内部 DTO；业务路径、方法、参数、响应结构、错误响应、Schema 无差异。

命令：

```powershell
node scripts/baseline/merge-openapi.mjs openapi-user-phase3.json openapi-app-phase3.json openapi-after-phase3-public.json
node scripts/baseline/compare-openapi.mjs openapi-before-phase1.json openapi-after-phase3-public.json
```

---

## 18. Docker Compose 与脚本

Compose 新增 `user` 服务：

- 镜像 `Dockerfile.user`；
- 无宿主端口；
- 私钥/公钥挂载 `.run/jwt`；
- 独立 `mall_user` 数据库账号；
- 健康检查 `/actuator/health/readiness`；
- 依赖 MySQL/Redis/Nacos/Nacos init。

Compose 其他变更：

- `backend` 只挂载公钥，移除 HMAC 密钥和管理员初始化；
- `gateway` 挂载公钥、Redis、内部令牌；
- `mysql` 初始化脚本支持创建 `mall_user` 库/账号（空数据卷）；
- `start-docker.ps1` 自动生成密钥并检查必需环境变量；
- `start-dev-gateway.ps1` 启动 mall-app + mall-user + gateway + Vite；
- `stop-dev.ps1` 停止并校验 mall-user 进程；
- `start-dev.ps1` 仅保留作 Phase 2 及更早的单体回滚/调试，不是 Phase 3 的推荐本地模式。

Compose 实测：`mysql`、`redis`、`rabbitmq`、`nacos`、`backend`、`user`、`gateway`、`frontend` 全部 healthy。

---

## 19. 风险、遗留与回滚

| 风险/遗留 | 影响 | 处理 |
| --- | --- | --- |
| 实际开发库用户数据未切换 | 旧用户仍在 `mallagent`；新用户服务使用 `mall_user` | 需技术负责人确认维护窗口后执行 `migrate-user.ps1 -Action Copy` |
| `OrderService.create` 在本地事务内调用地址 Feign | 远程调用拉长事务，用户服务故障时事务回滚 | Phase 5/6 拆 trade 前重构为事务外预取，或明确超时/降级 |
| K8s 清单未适配 mall-user/RS256/密钥 Secret | 当前 K8s 不能部署 Phase 3 | 部署阶段补齐；Compose 已验证 |
| Nacos 停止时依赖实例缓存 | 新实例无法发现 | 已有连接可继续；恢复后重新注册，已实测 |
| 认证基础设施完全不可用 | 受保护请求拒绝 | 符合 fail closed；监控/告警需后续补齐 |
| 旧 HMAC token | 已全部失效 | 前端重新登录；无生产用户数据切换前影响可控 |
| 测试库 `mallagent_phase3_e2e` 等保留 | 本机多几个库 | 专用测试库，不影响原 `mallagent`/`mall_user` |

回滚：

- 代码：切回 `phase2-complete-2026-11-18`。
- 部署：恢复 Phase 2 的 `mall-app` 单体 + Gateway 路由；停止 `user` 服务。
- 数据：维护窗口执行 `migrate-user.ps1 -Action Rollback`，或直接保留旧库 `mallagent` 用户表（本阶段未覆盖）。
- 密钥：恢复旧 JWT 配置需要重新引入 HMAC；当前旧 token 已失效，回滚后用户需重新登录。

---

## 20. 验收结论与下一步

Phase 3 已完成并通过真实验证：

- 用户/认证服务独立；
- 数据库/账号隔离；
- RS256 + `kid` + iss/aud/exp/alg 校验；
- Gateway 与业务服务双重认证；
- Redis 权限版本 fail closed；
- Feign 服务身份与内部接口保护；
- 66 个公开 API 零差异；
- 188 个测试全绿；
- 专用库 E2E、超时、故障恢复、Compose 部署通过；
- 数据迁移/校验/回滚演练通过。

**未执行实际开发数据切换**，等待技术负责人明确确认。未进入 Phase 4（product）。下一步建议：技术负责人确认本报告和实际数据切换窗口后，再批准 Phase 4。
