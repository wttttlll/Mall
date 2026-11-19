# 服务间认证设计（Phase 5.1）

## 1. 方案

采用 **按 caller→target 调用关系独立的 HMAC-SHA256 密钥**（方案 A），而不是所有服务共享一个主密钥。

Token：

```text
caller|target|timestamp|nonce|base64url(HMAC-SHA256(pairSecret(caller,target), caller|target|timestamp|nonce))
```

配置：

```properties
mallagent.internal.pair-secrets=mall-app:mall-user=<secret>,mall-app:mall-product=<secret>,...
```

- 每个服务只配置自己需要的 pair secrets。
- 不配置 pair secrets 时回退 `token-secret`，仅用于单测/兼容；生产 Compose 配置 pair secrets。
- 调用方无法用 `product:user` 密钥签出 `app:user` 身份；目标服务按 `caller:target` 选密钥。
- target 绑定和 caller allowlist 保留。
- 5 分钟时钟窗口，常量时间比较。
- nonce 在 Redis `mallagent:internal:nonce:{caller}:{nonce}` 原子 `SET NX PX 5m`；重放 401；Redis 不可用 503。
- 普通 JWT 只走 `Authorization`，不能通过 `/internal/**` 的服务过滤器。

## 2. 密钥矩阵

| pair | 持有方 |
| --- | --- |
| `mall-app:mall-user` | mall-app、mall-user |
| `mall-app:mall-product` | mall-app、mall-product |
| `mall-app:mall-inventory` | mall-app、mall-inventory |
| `mall-gateway:mall-user` | mall-gateway、mall-user |
| `mall-product:mall-user` | mall-product、mall-user |
| `mall-inventory:mall-user` | mall-inventory、mall-user |
| `mall-inventory:mall-product` | mall-inventory、mall-product |

生产 Secret 由 `.env`/Compose 注入；仓库只保留占位。

## 3. 已验证

- 合法 pair 调用成功（E2E 下单/用户/商品/库存）。
- 错误 target/caller 401。
- 同 nonce 重放 401。
- 同 pair 不同参数业务 operationId 幂等/冲突（库存状态机）。
- 使用 `mall-product:mall-user` 密钥签 `mall-app:mall-user` 被拒绝（单测）。
- 普通 JWT 不能调用内部库存写接口。
- Redis nonce 缓存不可用时 fail closed（过滤器 503 路径）。

## 4. 未完成

- HTTP method/path/body 的签名绑定尚未实现；当前 token 绑定 caller/target/时间/nonce，业务参数由库存 request hash + 业务 operationId 保护。
- 网络重试使用新 nonce、相同业务 operationId；Feign 每次请求重新签名。
- nonce 仅覆盖 5 分钟窗口；Redis 不可用 fail closed。
- 多服务独立密钥已避免“一个主密钥可冒充所有 caller”，但持有某 pair 密钥的调用方仍可在该 pair 上冒充 caller；这是 HMAC pair 模型的边界，后续可升级为非对称服务签名。
