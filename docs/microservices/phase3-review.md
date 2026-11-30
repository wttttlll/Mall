# Phase 3 补充安全检查

> 日期：2026-11-18
> 范围：Phase 3 已完成的 Redis 权限版本、HMAC 服务间认证、测试基线。
> 结论：发现并修复两项高风险边界问题（旧版本缓存回写竞态、服务令牌无目标绑定/无调用方白名单）；补充前端测试与构建记录。修复后全量 192 个后端测试通过，未进入 Phase 4 前的阻塞项已关闭。

---

## 1. 审查依据

已阅读：

- `CLAUDE.md`
- `docs/microservices/architecture-decisions.md`
- `migration-plan.md`
- `migration-progress.md`
- `target-architecture.md`
- `database-split-design.md`
- `acceptance-checklist.md`
- `phase3-report.md`

审查代码：

- `TokenVersionService`、`ReactiveTokenVersionService`
- `AuthVersionService`、`AuthVersionSyncMapper`
- `JwtAuthenticationFilter`、`GatewayAuthFilter`
- `ServiceTokenSigner`、`ServiceTokenVerifier`、`InternalServiceAuthFilter`
- `ServiceTokenFeignInterceptor`、`InternalUserController`

---

## 2. Redis 权限版本一致性

### 2.1 原有实现

- 业务事务内先删除 Redis 版本 Key；删除失败抛异常回滚。
- DB 递增 `sys_user.token_version`。
- 事务提交后写新版本；失败写 `auth_version_sync`。
- 30 秒调度重试；成功后删除补偿记录。
- 缓存未命中通过 `TokenVersionResolver` 回源；Redis/用户服务不可用 fail closed。

### 2.2 发现的问题：旧版本晚到覆盖新版本

场景：

1. 请求 A 缓存未命中，回源 DB 读到旧版本 `v1`；
2. 并发权限变更删除缓存、DB 更新到 `v2`、提交后写入 `v2`；
3. 请求 A 晚到，把 `v1` 写回 Redis，TTL 10 分钟。

原实现使用无条件 `SET`，存在旧版本覆盖新版本窗口。

### 2.3 修复

`TokenVersionService` 与 `ReactiveTokenVersionService` 的缓存写入改为 Lua 单调脚本：

```lua
local current = redis.call('GET', KEYS[1])
if current then
  local n = tonumber(current)
  if n == nil then redis.call('DEL', KEYS[1])
  elseif n >= tonumber(ARGV[1]) then return 0 end
end
redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
return 1
```

- 只有缓存不存在、缓存损坏或新版本更大时才写入。
- 旧版本晚到不会覆盖已写入的新版本。
- 版本只递增，用户 ID 不复用，单调条件成立。
- 实测：Redis 当前 `5`，写 `3` 返回 0 且值保持 5；写 `7` 返回 1 且值变 7。

### 2.4 高敏感管理接口权威校验

- `JwtAuthenticationFilter` 对 `/api/v1/admin/**` 调用 `isCurrentAuthoritative`，直接回源权威版本，不信任 Redis 缓存。
- `GatewayAuthFilter` 对 `/api/v1/admin/**` 同样调用 Gateway 的 `isCurrentAuthoritative`，直接调用 `mall-user /internal/auth/version/{userId}`。
- 业务服务与 Gateway 双重权威校验；高敏感接口不依赖可能陈旧的缓存。
- 实测：将 admin DB `token_version` 从 0 改为 1、不更新 Redis 后：
  - Gateway 管理端请求 401「Token 已失效」；
  - 直连 `mall-product` 管理端 401；
  - 恢复 DB/Redis 后 admin 请求 200。

### 2.5 场景验证

| 场景 | 结果 |
| --- | --- |
| 缓存删除后并发读旧 DB 并回写 | Lua 单调写入阻止旧版本覆盖；实测脚本 |
| DB 提交后 Redis 同步失败 | `auth_version_sync` PENDING + 30s 重试；`AuthVersionServiceTest` |
| 旧版本晚到 | 单调脚本拒绝低版本 |
| 同一用户并发权限变更 | 版本递增；`invalidateBeforeCommit` 先删缓存；事务回滚保护 |
| 角色权限修改影响多个用户 | `RoleService.assignPermissions` 查角色下用户批量 `bumpUsers` |
| Redis 可用但保存陈旧版本 | 管理端强制权威校验；低风险请求受 TTL 上限影响 |
| Redis Key 过期/丢失 | 回源权威版本，不把未命中当通过 |
| 账号禁用/改密/登出旧 Token | Phase 3 密码重置 E2E 401；登出黑名单/刷新撤销；禁用递增版本 |

### 2.6 权限撤销生效边界

- **正常路径**：删除缓存成功 + DB 提交后，旧 Token 在下一次请求即被拒绝；不是“30 秒后才失效”。
- **删除缓存失败**：事务回滚，权限变更不生效，旧 Token 继续有效；系统不会出现“DB 已变更但缓存未删除”的半成功状态。
- **提交后写缓存失败**：缓存已在提交前删除，下一次请求回源 DB 新版本并拒绝旧 Token；`auth_version_sync` 只负责后续缓存预热/补偿，**30 秒不是最大权限失效时间**。
- **Redis 不可用**：受保护请求 fail closed。
- **低风险请求**：若缓存中存在陈旧值（例如绕过服务直接改 DB），可能接受旧 Token 到 TTL；管理端高敏感接口强制权威校验，不受该缓存影响。
- 结论：不能把 30 秒重试描述为严格最大失效时间；实际边界按上述分路径记录。

---

## 3. HMAC 服务间认证

### 3.1 原有实现

- `X-Service-Token = caller|timestamp|nonce|HMAC-SHA256`。
- 5 分钟时间窗口、常量时间比较、caller 标识。
- 所有服务共享同一个 `MALL_INTERNAL_TOKEN_SECRET`。
- `/internal/**` 只校验签名，不校验目标服务和调用方白名单。

### 3.2 发现的问题

1. **无目标绑定**：`mall-app` 的内部令牌可被重放到 `mall-product` 或 `mall-user` 的任意内部接口。
2. **无调用方白名单**：共享密钥下，任一持有密钥的服务可自称 `mall-app`/`mall-gateway`。
3. 共享密钥仍意味着密钥泄露可横向冒充；当前规模下先做目标绑定 + 白名单收缩，不引入独立密钥中心。

### 3.3 修复

- Token 格式改为：

```text
caller|target|timestamp|nonce|base64url(HMAC-SHA256(secret, caller|target|timestamp|nonce))
```

- 接收服务用 `spring.application.name` 校验 `target`。
- `InternalAuthProperties.allowedCallers` 白名单：
  - `mall-user`：`mall-app,mall-gateway,mall-product`
  - `mall-product`：`mall-app`
  - `mall-app`：空（不提供 `/internal`）
- Feign 拦截器从 `template.feignTarget().name()` 取目标服务，签发 `caller=当前服务`、`target=目标服务`。
- 服务令牌仍只接受 HMAC-SHA256，没有 alg 协商；5 分钟窗口；nonce 当前只用于唯一性，不落 Redis 重放缓存。
- 当前内部接口全部为只读查询（用户摘要/地址/版本、商品 SKU/SPU），5 分钟重放风险有限；未来新增内部写接口必须先加入 nonce 重放缓存或一次性令牌。
- 服务令牌与用户 JWT 完全分离：JWT 走 `Authorization`，服务令牌走 `X-Service-Token`；普通 JWT 不能通过内部过滤器，服务令牌也不能通过 JWT 过滤器。
- 日志不打印 Token；密钥只通过环境变量/Secret。

### 3.4 验证

- 服务令牌单测：正确 target 通过；错误 target 拒绝；篡改拒绝。
- 商品内部接口实测：无令牌 401；正确 `mall-app -> mall-product` 可批量查询；错误 target/错误 caller 401；超过 200 条批量 400。
- 用户服务内部接口继续拒绝无令牌请求；Phase 3 E2E 通过。

### 3.5 剩余风险

- 共享 `MALL_INTERNAL_TOKEN_SECRET` 仍是单密钥；任一服务进程被攻破可冒充白名单内调用方。
- 目标绑定和白名单把横向范围限制到“当前服务允许的调用方 + 当前服务”，但不等价于每服务独立密钥。
- 后续可在部署阶段改为每服务独立密钥/密钥 ID，并增加 nonce 重放缓存；本阶段不做认证架构重写。

---

## 4. 测试基线补充

### 4.1 前端

实际执行：

```powershell
cd frontend
npm test
npm run build
```

结果：

```text
Test Files  4 passed (4)
Tests       13 passed (13)
Build       ✓ built in 1.18s
```

退出码均为 0。

### 4.2 后端

修复后根目录：

```powershell
mvn clean verify
```

结果：**192 个测试，0 失败、0 错误、0 跳过，BUILD SUCCESS**。

| 模块 | 数量 | 说明 |
| --- | --- | --- |
| mall-common-security | 6 | RS256/服务令牌 |
| mall-user | 4 | 权限版本失败路径 |
| mall-user-service | 13 | 用户/认证/RBAC/地址/资料 |
| mall-product-service | 25 | 商品独立服务、内部 API |
| mall-gateway | 9 | Trace/异常/头清理 |
| mall-app | 135 | 购物车/库存/订单/支付/售后/收藏/评价 |
| 合计 | 192 | |

### 4.3 Phase 2 → Phase 3 测试迁移对应关系

| Phase 2 测试 | Phase 3 归属 | 处理 |
| --- | --- | --- |
| `AuthFlowIntegrationTest`（5） | mall-user-service | 原样迁移，真实 user DB/RS256 |
| `AddressIntegrationTest`（3） | mall-user-service | 原样迁移 |
| `RbacAdminIntegrationTest`（4） | mall-user-service | 原样迁移 |
| 原 `mall-app` 用户相关 12 个 | mall-user-service | 不删除、不弱化 |
| `FavoriteReviewIntegrationTest` 中 2 处 `/users/me` 昵称操作 | 新增 `ProfileIntegrationTest` | 评价测试保留幂等/隔离断言，昵称覆盖迁到用户服务 |
| 原 `mall-app` 168 | 156 | 156 = 168 - 12 |
| Gateway 9 | 9 | 保留 |
| 新增 RS256 6 + 权限版本 4 | common-security/mall-user | 安全与补偿路径 |

Phase 4 又新增商品服务 25 个测试，原购物车/订单/库存测试改为合成商品契约，商品真实实现测试迁到 `mall-product-service`；总数从 188 增至 192。

---

## 5. 结论

- 修复了权限版本缓存回写竞态和高敏感管理接口权威校验。
- 修复了服务令牌目标绑定与调用方白名单，明确共享密钥剩余风险。
- 前端 13 个测试、生产构建通过；后端 192 个测试全绿。
- 未发现阻塞 Phase 4 的认证/数据安全/业务回归问题。
- 共享 HMAC 密钥、非 nonce 重放缓存、低风险缓存 TTL 边界记录为后续部署/治理阶段事项，不阻塞 Phase 4。
