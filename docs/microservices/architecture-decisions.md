# 微服务架构决策记录（ADR）

> 状态：已由技术负责人确认（2026-11-18）。
> 适用范围：Phase 0–10 微服务迁移。
> 本文是决策的**唯一汇总入口**；细节分别见 `target-architecture.md`、`database-split-design.md`、`distributed-consistency-design.md`、`migration-plan.md`。
> 当前代码仍是单体；本文描述的是迁移目标，Phase 0 不修改业务代码。

---

## 1. 决策总览

| 编号 | 决策 | 状态 |
| --- | --- | --- |
| ADR-001 | 8 个运行时服务；cart+order 合并为 `mall-trade`；favorite+review 合并为 `mall-content` | 已确认 |
| ADR-002 | JWT 优先 RS256；Token 携带 `roles/perms/token_version`；Redis 权限版本；Gateway 统一校验 | 已确认 |
| ADR-003 | 同一 MySQL 实例、7 个 schema、独立账号；禁止跨 schema 访问 | 已确认 |
| ADR-004 | 不引入 XA/Seata；本地事务 + 按链路选择 Saga/TCC + 幂等 + Outbox + 对账 | 已确认 |
| ADR-005 | Phase 0–10 增量迁移；每阶段真实验收后再进入下一阶段 | 已确认 |
| ADR-006 | 版本矩阵：Boot 3.5.16 + Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3 | 已烟测 |
| ADR-007 | 服务间身份：Gateway 注入 + 内部令牌/HMAC；不信任外部 UserId 头 | 已确认 |
| ADR-008 | Gateway 使用 2025.0 的新配置键 `spring.cloud.gateway.server.webflux.routes` | 已确认（旧键烟测兼容并警告；Phase 2 用新键） |
| ADR-009 | 测试迁移：不删除、不弱化；事务断言改为不变量/补偿断言 | 已确认 |
| ADR-010 | 迁移完成前不增加优惠券、秒杀、ES、AI Agent 等新业务 | 已确认 |

---

## 2. ADR-001：服务划分

### 决策

最终运行时服务：

```text
mall-gateway
mall-user
mall-product
mall-inventory
mall-trade          # cart + order
mall-payment
mall-aftersale
mall-content        # favorite + review
```

公共模块：

```text
mall-common/mall-common-core     # Result、ErrorCode、异常、JWT 编解码、常量
mall-common/mall-common-web      # Servlet 过滤器、全局异常、MyBatis/Redis/MQ/OpenAPI、Header 认证
mall-api/mall-api-user|product|inventory|trade|payment
```

### 理由

- `CartCheckoutApi` 是 `MANDATORY`，购物车行锁与订单事务强绑定；独立 `mall-cart` 会把下单链路变成多段分布式事务。
- `review` 放 `product` 会造成 `product → order/user` 与 `order → product` 的服务级循环；`favorite` 放 `user` 会让用户域依赖商品域。
- `mall-content` 是无入边的叶子服务，依赖 product/trade/user，不反向被依赖。

### 约束

- `mall-common-*` 禁止放业务实体、Mapper、Service、业务规则。
- `mall-api-*` 只放 Feign 契约、DTO、错误码；禁止依赖服务实现。
- 服务依赖图必须是 DAG；新增依赖必须更新 `module-dependency-analysis.md`。

---

## 3. ADR-002：JWT 认证授权与权限版本

### 3.1 Token 生命周期

| Token | 有效期 | 存储 | 轮换/失效 |
| --- | --- | --- | --- |
| Access Token | 30 分钟 | 浏览器 localStorage | `jti` 黑名单；`token_version` 校验；登出/改密/禁用/权限变更失效 |
| Refresh Token | 7 天 | 浏览器 localStorage + Redis `mallagent:auth:refresh:{jti}` | 刷新时 `GETDEL` 一次性消费；`token_version` 不匹配则拒绝 |

Access Token Claims：

| Claim | 说明 |
| --- | --- |
| `iss` | `mallagent` |
| `aud` | `mallagent-api` |
| `sub` | userId |
| `jti` | 令牌唯一 ID |
| `username` | 用户名 |
| `ver` | 权限版本 `token_version` |
| `type` | `access` / `refresh` |
| `roles` | 角色编码数组 |
| `perms` | 权限码数组 |
| `iat` / `exp` | 签发/过期 |

### 3.2 RS256 密钥管理

- `mall-user` 持有 RSA 私钥（PKCS#8），负责签发；Gateway 只持有公钥（X.509）用于验签。
- JWT Header 带 `kid`，支持双公钥滚动：新私钥签发新 `kid`，Gateway 同时信任旧/新公钥，旧 Token 到期后移除旧公钥。
- 私钥只通过 `JWT_PRIVATE_KEY` Secret/环境变量注入；公钥通过 `JWT_PUBLIC_KEY` 注入 Gateway。Nacos 只放 `kid`/算法等非敏感配置。
- 禁止把私钥放进 Nacos 明文、Git、镜像或前端。
- 本地开发用脚本生成密钥对，生成物放 `.run/` 或本地 Secret，不提交。

### 3.3 Gateway 校验顺序

```text
1. Authorization: Bearer 存在
2. 解析 JWT Header，按 kid 选择公钥
3. 校验 RS256 签名
4. 校验 iss = mallagent、aud = mallagent-api、exp、type = access
5. 校验 jti 不在 Redis 黑名单
6. 读取 Redis 权限版本 mallagent:auth:user:ver:{userId}
   - 命中：token.ver == currentVersion，否则 401
   - 未命中：调用 mall-user /internal/auth/version/{userId}
     - 成功：回填 Redis，继续
     - 失败：受保护请求返回 503（fail closed）
7. 删除客户端传入的 X-User-* / X-Permissions / X-Token-* 头
8. 注入可信身份头 X-User-Id / X-Username / X-Roles / X-Permissions / X-Token-Version
9. 注入 X-Request-Id / X-Trace-Id / X-Gateway-Token（内部令牌）
```

### 3.4 权限版本与 Redis 一致性

**事实来源**：MySQL `sys_user.token_version` 是唯一权威。

**Redis 缓存**：

```text
mallagent:auth:user:ver:{userId} = <token_version>
TTL = 10 分钟（可配置）
```

**写入时机**：

- 登录、刷新成功：从 DB 读取 `token_version`，写 Redis。
- 修改密码、禁用账号、分配/回收角色、修改角色权限：在用户服务本地事务内 `token_version = token_version + 1`；事务提交后同步写 Redis。
- 登出：只把当前 Access Token `jti` 写黑名单、删除 Refresh Token；不递增版本。若用户选择“退出所有设备”，递增版本。

**一致性/异常补偿**：

1. DB 事务提交后写 Redis；写失败不改变 DB，记录 `auth_version_sync` 待重试（或 Outbox 事件）。
2. 重试任务按指数退避更新 Redis；最多 10 次，超限告警。
3. Redis 未命中时 Gateway 调用用户服务内省，避免缓存丢失导致误放行。
4. Redis 中版本可能短暂落后于 DB（DB 已递增、Redis 写失败）。最大陈旧窗口 = Redis TTL（10 分钟）。在此期间旧 Token 仍可能通过 Gateway。
5. 对高敏感操作（管理端写、支付、退款、售后审核）可配置 `force-introspect=true`，每次请求调用用户服务内省，不接受缓存陈旧。
6. Redis 或用户服务不可用时，受保护请求返回 503；公开接口（如 `GET /products/**`）不依赖认证，可继续服务。

**为什么不把 Redis 当权威**：

- Redis 丢数据/重启不能导致权限永久失效或永久放行；DB 始终可恢复版本。
- Redis 只做低延迟版本比较；缓存失效有内省兜底。

### 3.5 Token 大小评估

- 当前超级管理员约 56 个权限码；按平均 24 字符估算，`perms` 约 1.3–1.6 KB，JWT 约 2 KB。
- Nginx 默认 `large_client_header_buffers 4 8k`；2 KB 在安全范围。
- 监控 Header 大小；若超过 4 KB：
  - 只放 `roles` + `perms` 摘要/版本，Gateway 内省获取完整权限；
  - 或使用权限位图/短码映射（配置中心维护映射），不在 Token 放完整字符串。
- 本阶段保留完整 `perms`，因为实现简单、可读性好；阶段 4 实测 Header 大小并记录。

### 3.6 失败处理

| 场景 | 行为 |
| --- | --- |
| 签名错误/过期/类型错误 | 401，不进入业务服务 |
| 黑名单命中 | 401 |
| 版本不匹配 | 401，客户端跳登录 |
| Redis 黑名单不可用 | 受保护请求 503（fail closed） |
| Redis 版本缓存不可用 | 内省成功则继续；失败 503 |
| 用户服务不可用 | 内省失败，受保护请求 503 |
| 公开接口 | 不依赖认证，可继续 |

### 3.7 迁移影响

- 当前实现是 HMAC（`JwtTokenProvider`）且每请求回库加载权限；Phase 4 改为 RS256 + Redis 版本 + Gateway 校验。
- 前端登录/登出/401 跳转体验保持：`TokenResponse` 字段不变，`/users/me` 结构不变。
- Phase 4 切换时旧 HMAC Token 失效，用户需重新登录；在维护窗口内执行。

---

## 4. ADR-003：数据库隔离

### 决策

- 同一 MySQL 8 实例，7 个 schema：`mall_user`、`mall_product`、`mall_inventory`、`mall_trade`、`mall_payment`、`mall_aftersale`、`mall_content`。
- 每个服务独立数据库账号，只授权本 schema。
- 每服务独立 Flyway 迁移历史；原 V1–V16 冻结为单体基线。
- 26 张表为原始业务基线；允许新增 Outbox、幂等、Saga 状态、对账等技术表。

### 约束

- 禁止跨 schema JOIN、跨服务 Mapper/Entity/Service。
- 迁移脚本、校验脚本、回滚脚本必须可执行并演练。
- 不直接删除旧库；旧库在全部验收前保留只读/可回滚。
- 数据迁移细节见 `database-split-design.md`。

---

## 5. ADR-004：分布式一致性

### 5.1 总原则

- 服务内：本地事务 ACID。
- 服务间：不使用 XA/Seata；按链路选择 Saga 或 TCC 预留语义。
- 所有跨服务写接口必须幂等，数据库唯一约束是最终防线。
- 状态推进使用条件更新；禁止覆盖式状态更新。
- 事件使用事务性 Outbox；消费幂等；失败重试 + DLQ + 对账。
- 不是所有链路都用 Saga/TCC：只读 Feign、单服务本地写、缓存失效不套 Saga。

### 5.2 每条链路的编排方式

| 链路 | 机制 | 协调方 | 事实来源 | 补偿 |
| --- | --- | --- | --- | --- |
| 下单 | 订单本地事务 + 库存 TCC Try + 确认事务 | trade | `order_info` + `stock_flow` | 库存 release；订单取消 |
| 取消/超时 | 订单条件更新 + 库存 release + 重试 | trade | `order_info` + `stock_flow` | 对账重试 release |
| 支付 | 编排 Saga：beginPay → inventory deduct → payment success → markPaid | payment | `payment_order` + `order_info` + `stock_flow` | failPay / 对账补单；必要时 reverse-deduct |
| 售后完成 | 编排 Saga：COMPLETING → refund → restore → COMPLETED | aftersale | `after_sale_order` + `payment_refund` + `stock_flow` | 重试缺失步骤；FAILED + 人工 |
| 售后退款 | 支付服务本地事务，唯一 `after_sale_no/order_no` | payment | `payment_refund` | 幂等返回已有退款 |
| 收藏 | 商品只读 Feign + 内容服务本地写 | content | `user_favorite` | 无 |
| 评价 | 订单只读 Feign + 内容服务本地写 | content | `product_review` | 无 |
| 购物车 | trade 本地事务 | trade | `cart_item` | 无 |
| 库存调整 | inventory 本地事务 | inventory | `stock_sku/stock_flow` | 无 |
| 商品上下架 | product 本地事务 + Outbox 事件 | product | `product_spu` | 事件重试 |
| 通知/统计 | Outbox + MQ 异步 | 各服务 | Outbox | DLQ/对账 |

### 5.3 支付与取消竞态

**裁决点**：`order_info` 的条件更新。

```sql
-- 支付开始
UPDATE order_info
SET pay_state = 'PAYING'
WHERE order_no = ?
  AND status = 'PENDING_PAYMENT'
  AND pay_state = 'NONE'
  AND stock_state = 'RESERVED'
  AND pay_deadline > NOW(3);

-- 取消开始
UPDATE order_info
SET stock_state = 'RELEASING'
WHERE order_no = ?
  AND status = 'PENDING_PAYMENT'
  AND pay_state = 'NONE'
  AND stock_state = 'RESERVED';
```

- 只有一条 UPDATE 影响 1 行；另一条返回 409。
- 支付先赢：订单进入 `PAYING`；取消失败；支付成功后 `PAID`。
- 取消先赢：订单进入 `RELEASING`；支付失败；释放库存后 `CANCELLED`。
- 支付已扣库存但 `markPaid` 失败：订单停在 `PAYING`，对账任务补 `markPaid`；不执行取消。
- **迟到支付**（未来接真实渠道）：订单已 `CANCELLED` 但支付渠道成功，**不得把订单改回 `PAID`**。支付服务记录成功支付 + 创建 `payment_refund`（原因 `LATE_PAYMENT`），保持订单 `CANCELLED`，通知用户退款；售后/对账任务跟踪退款完成。
- 重复支付：`UNIQUE(payment_order.order_no)` + `pay_state=PAID` 幂等返回已有支付单，不重复扣库存。

### 5.4 业务不变量

1. `stock_sku.available_stock >= 0`、`locked_stock >= 0`。
2. 同一订单库存不重复锁定/扣减/释放/回补；`stock_flow` 唯一约束。
3. 同一订单最多一条成功支付、最多一条退款。
4. 累计退款金额 ≤ 实际支付金额。
5. 已取消订单不能被迟到支付恢复为已支付。
6. 支付/取消竞态只有一个成功。
7. 消息重复、乱序、丢失、超时、重启不破坏上述不变量。
8. 售后 `COMPLETED` 时退款与回补均成功；`FAILED` 仍占用订单，不能重复申请。

### 5.5 Outbox 可靠消息

- 业务表 + `outbox_event` 同一本地事务写入。
- 发布器 `SELECT ... FOR UPDATE SKIP LOCKED` 批量取 `NEW`，发送 RabbitMQ；publisher confirm + mandatory return。
- 成功：`SENT`；失败：`retry_count++`、`next_retry_at` 指数退避；超过 10 次 `FAILED` + 告警。
- 路由失败/不可路由消息进入 DLX/DLQ；DLQ 监控与人工处理。
- 消费端手动 ACK；同一事务内写 `consumed_event(event_id, consumer)` + 业务；重复消息跳过；失败 NACK/重试，超限 DLQ。
- 乱序事件按状态机丢弃/触发对账，不回退已完成状态。
- 清理：`SENT` 7 天后删除；`FAILED` 保留 30 天；`consumed_event` 30 天；DLQ 人工确认后清理。
- 补偿扫描：`outbox_event` 长期 `NEW/FAILED`、Saga 卡单、DLQ 堆积、对账差异。

> Phase 5 已实现库存命令生产/消费、Transactional Outbox、DLQ 与消费幂等；其他业务 Outbox 仍按阶段实现。

---

## 6. ADR-005：迁移节奏

- Phase 0：基线、版本烟测、文档（本次）。
- Phase 1：多模块化，仍单 JAR。
- Phase 2：Gateway + Nacos，单体在后。
- Phase 3：user/auth（RS256 + Redis 版本）——2026-11-18 已完成。
- Phase 4：product——2026-11-18 已完成。
- Phase 5：inventory + Saga/Outbox——2026-11-19 已完成。
- Phase 6：trade（cart + order）。
- Phase 7：payment。
- Phase 8：aftersale。
- Phase 9：content。
- Phase 10：退役单体 + Outbox/MQ + 对账 + 加固。

每阶段验收后停止，等待技术负责人确认。详见 `migration-plan.md`。

---

## 7. ADR-006：最终版本矩阵（Phase 0 烟测）

| 组件 | 版本 | 验证方式 |
| --- | --- | --- |
| JDK | 21.0.10 | `java -version` |
| Maven | 3.10.0 | `mvn -v` |
| Spring Boot | 3.5.16 | 父子 POM / 实际启动 |
| Spring Cloud | 2025.0.0 | BOM import；Gateway 4.3.0、OpenFeign 4.3.0、LoadBalancer 4.3.0 |
| Spring Cloud Alibaba | 2025.0.0.0 | BOM import；Nacos starter 2025.0.0.0 |
| Nacos Client | 3.0.3 | `dependency:tree` |
| Nacos Server | 3.0.3 | Docker 启动、认证、配置、注册发现 |
| Spring Security | 6.5.11 | Boot 3.5.16 管理；烟测启动 |
| MyBatis-Plus | 3.5.18.1 | 现有项目 |
| Springdoc | 2.10.0 | 现有项目 |
| JJWT | 0.12.7 | 现有项目 |
| MySQL | 8.0 | Compose 健康 |
| Redis | 7-alpine | Compose 健康 |
| RabbitMQ | 3.13-management | Compose 健康 |
| Node.js | 24.15.0 | `node -v` |
| npm | 11.12.1 | `npm -v` |
| Vitest | 2.1.9 | 前端测试 |
| Docker | 29.7.2 | `docker version` |
| Docker Compose | 5.3.1 | `docker compose version` |

### 7.1 Gateway 配置键

Spring Cloud Gateway 4.3.0 对旧配置键给出兼容警告，最终使用：

```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          routes:
            - id: ...
              uri: lb://...
              predicates: ...
              filters: ...
```

不要再在新配置中使用 `spring.cloud.gateway.routes`。

### 7.2 镜像获取

当前环境 Docker Hub 直连不可用；Nacos 3.0.3 通过 `docker.m.daocloud.io/nacos/nacos-server:v3.0.3` 拉取并验证。项目已有的 MySQL/Redis/RabbitMQ 镜像可继续使用既有镜像/镜像站配置。该镜像站选择只影响本地/演示环境，不改变组件版本。

---

## 8. ADR-007：服务间身份传递

### 8.1 外部请求

```text
Client -> Gateway
  - Gateway 校验 JWT / 版本 / 黑名单
  - 删除客户端伪造的 X-User-* / X-Permissions / X-Token-*
  - 注入可信身份头 + X-Internal-Token + X-Trace-Id
  - 转发到业务服务
```

- 业务服务只监听集群内/本机回环；Compose 不映射业务服务端口。
- 服务端要求所有 `/api/v1/**` 请求带有效 `X-Internal-Token`（Gateway 添加），防止绕过 Gateway 直连伪造身份。
- `/internal/**` 只接受内部令牌；Gateway 显式拒绝 `/internal/**`。

### 8.2 内部 Feign

- `X-Internal-Token`：推荐 HMAC-SHA256(secret, callerService + timestamp + nonce)，5 分钟时间窗，防重放；最低实现为共享随机 Secret + 常量时间比较。
- `X-Caller-Service`：调用方服务名，用于审计/授权白名单。
- 透传 `X-Trace-Id`、`X-Request-Id`、`X-User-Id`、`X-Roles`、`X-Permissions`。
- 定时任务/系统调用：`X-System-Call: true` + 内部令牌，不伪造用户身份。
- 服务只信任 Gateway/内部令牌链路；资源归属校验仍由业务服务执行（如订单必须属于当前 userId）。

### 8.3 失败处理

- 内部令牌缺失/错误/过期：401/403，不执行业务。
- Gateway 不可用：外部请求不可达；内部 Feign 继续按服务发现工作。
- Redis/用户服务不可用：认证失败关闭，不无条件放行。

---

## 9. ADR-008/009/010 摘要

- **ADR-008**：Gateway 使用 2025.0 新配置键；旧键只做兼容过渡，Phase 2 起新配置必须用新键。
- **ADR-009**：测试迁移不删除、不弱化；本地事务断言改为最终一致 + 不变量 + 补偿断言；新增契约/故障注入/对账测试。
- **ADR-010**：迁移完成前不增加新业务；不引入优惠券、秒杀、ES、AI Agent、Seata/Sentinel。

---

## 9.1 Phase 2 实施记录（2026-11-18）

| 决策 | 实施 |
| --- | --- |
| Gateway 配置键 | 使用 `spring.cloud.gateway.server.webflux.routes` |
| Gateway 依赖边界 | 排除 Nacos Config starter 默认带入的 Druid；无 Servlet/JDBC/MyBatis/MySQL/Flyway |
| Nacos 部署 | 3.0.3 standalone；`mallagent-dev` namespace、`MALLAGENT` group；数据/日志卷持久化 |
| Nacos 认证 | 管理员/客户端密码与 auth token 全部通过 `.env`/Secret；初始化脚本幂等 |
| Nacos 配置 | `mallagent-common.yaml` 只放 `mallagent.config.demo`；`optional:` 启动；`refreshEnabled=true` |
| 服务注册 | `mall-app`、`mall-gateway`；Gateway 路由 `lb://mall-app` |
| 运行端口 | Gateway 18082/18083；mall-app Compose 内部 8080/8081；Nacos 8848/9848/8849 |
| 认证边界 | Phase 2 Gateway 不认证；mall-app 继续 JWT/RBAC；Gateway 只清理伪造内部头 |
| Trace | Gateway 校验/生成 `X-Trace-Id`；downstream MDC 关联；响应头去重 |
| 异常 | 404/503/504/413 统一 JSON；不配置自动重试 |
| 本地模式 | `start-dev-gateway.ps1` 为 Phase 2 模式；`start-dev.ps1` 保留单体兼容模式 |
| K8s | 仅静态 dry-run；未加入 Gateway/Nacos，不能标记部署通过 |

---

## 9.2 Phase 3 实施记录（2026-11-18）

| 决策 | 实施 |
| --- | --- |
| 服务拆分 | 新增 `mall-user-service`，服务名 `mall-user`；用户/RBAC/认证/地址迁出 `mall-app` |
| 数据库 | `mall_user` schema + 专用账号；用户表 ID/密码哈希/角色权限/地址保留 |
| Flyway | `V1__baseline_user.sql`、`V2__seed_user_rbac.sql`、`V3__create_auth_version_sync.sql` |
| JWT | RS256，`kid=mallagent-2026-11`；私钥只在 user，公钥给 gateway/app |
| 认证 | Gateway + 业务服务双重校验；不注入/不信任普通 `X-User-*` |
| 权限版本 | DB `token_version` 权威；提交前删 Redis、提交后写；`auth_version_sync` 30s 补偿 |
| 服务身份 | HMAC `X-Service-Token`，5 分钟偏移，常量时间比较；`/internal/**` 不暴露 |
| Feign | `UserQueryApi`、`UserAddressQueryApi`、`TokenVersionClient`；独立 contextId |
| 路由 | auth/users/address/admin users|roles|permissions -> `lb://mall-user`；其余 -> `lb://mall-app` |
| 测试 | 188 全绿；12 个用户测试迁到 user-service；新增 profile 1、安全 6、版本补偿 4 |
| 数据迁移 | 隔离 schema 演练通过；实际开发数据切换待确认 |
| 回滚 | 代码回 `phase2-complete-2026-11-18`；旧库用户表未覆盖 |

---

## 9.3 Phase 4 实施记录（2026-11-18）

| 决策 | 实施 |
| --- | --- |
| 商品服务 | 新增 `mall-product-service`，服务名 `mall-product`；商品实现仍在 `mall-product` |
| 商品数据库 | `mall_product` schema + 专用账号；8 张商品表；Flyway V1–V3 |
| 商品查询 | `ProductSkuQueryApi`/`ProductSpuQueryApi` 替换为 Feign；批量上限 200 |
| 库存归属 | `stock_sku`/`stock_flow` 仍在 `mall-app` inventory；商品不持有库存字段 |
| 商品写事务 | 商品写只涉及本地商品表；无商品/库存共享写事务 |
| 订单价格 | 下单实时查询商品服务校验价格/上下架；订单保存商品快照 |
| Gateway | 商品公开/管理路由到 `lb://mall-product`；评价路由到 `lb://mall-app` |
| 缓存 | 商品服务独占 `mallagent:product:*`；写后删除；下单/购物车不使用展示缓存 |
| 认证 | 商品服务独立 RS256 + token_version；管理端强制权威版本 |
| 服务令牌 | target 绑定 + caller 白名单；product 只允许 mall-app |
| 测试 | 192 全绿；商品测试 25；mall-app 135 |
| 数据迁移 | 商品复制/校验/回滚隔离演练通过；实际开发数据未切换 |
| Phase 5 前置 | 订单事务内 Feign 预取、库存 Saga/Outbox 计划已记录 |

### Phase 3 安全补充修复

- 权限版本缓存改为 Lua 单调写入，阻止旧版本晚到覆盖新版本。
- Gateway/业务服务管理端强制权威 `token_version` 校验。
- HMAC 服务令牌增加目标服务绑定和调用方白名单。
- 详见 [`phase3-review.md`](phase3-review.md)。

---

## 9.4 Phase 5 实施记录（2026-11-19）

| 决策 | 实施 |
| --- | --- |
| 库存服务 | 新增 `mall-inventory-service`，服务名 `mall-inventory` |
| 库存 schema | `mall_inventory` + 专用账号；stock_sku/stock_flow + operation/inbox |
| 预留状态机 | RESERVED/CONFIRMED/RELEASED/RESTORED；request hash 幂等 |
| 下单 | 事务外商品/地址/购物车预览 + 订单意图 + Reserve + 短本地事务 |
| 支付/取消/售后 | 本地事务 + Outbox；提交后同步尝试一次，失败由 MQ/对账恢复 |
| 消息 | RabbitMQ 库存命令队列、DLX/DLQ、Publisher Confirm、消费幂等 |
| Outbox | 租约 claim、确认后 PUBLISHED、退避重试、不静默丢弃 |
| 对账 | 订单意图恢复、订单 PENDING_CONFIRM/RELEASE 回写 |
| 安全 | 服务令牌 nonce 单次使用；target/allowlist；共享密钥仍为遗留 |
| 测试 | 205 全绿；库存服务 13；E2E/故障/迁移演练通过 |
| 未完成 | 实际数据切换、每调用方独立密钥、公开售后 COMPLETING、K8s |

---

## 10. 决策后果与待办

| 后果 | 应对 |
| --- | --- |
| RS256 需要密钥生成/轮换脚本 | Phase 3 已增加 `scripts/security/generate-jwt-keys.mjs` 与 `kid`；轮换流程待部署阶段补充 |
| Redis 版本缓存有 ≤10 分钟陈旧窗口 | 高敏感操作强制内省；Outbox/重试同步版本 |
| Token 变大 | 监控 Header；超过 4 KB 切换内省/权限摘要 |
| 迟到支付需要退款 | 支付服务增加 `LATE_PAYMENT` 退款原因与对账任务 |
| Outbox 增加表与发布器 | Phase 5 已实现库存命令链路；其他服务按阶段复用 |
| 7 schema 增加本地资源占用 | 已启用 `mall_user`/`mall_product`；其余按需启动 |
| 服务令牌共享密钥 | 已加 target/allowlist；后续改每服务独立密钥与 nonce 重放缓存 |
| 订单事务内商品/地址 Feign | Phase 5 已改为事务外预取；库存 Reserve 也在订单事务前 |
| Gateway 配置键变化 | 使用 `spring.cloud.gateway.server.webflux.routes` |
| Docker Hub 不可用 | 使用已验证镜像站/离线镜像；记录在 baseline |

---

## 11. 参考

- [Spring Cloud 项目页](https://spring.io/projects/spring-cloud)
- [Spring Cloud Alibaba 版本说明](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)
- [Nacos 认证文档](https://nacos.io/docs/latest/manual/user/auth/)
- [Nacos 3.0 Admin API](https://nacos.io/en/docs/v3.0/manual/admin/admin-api/)

## 9.5 Phase 5.1 补强记录（2026-11-19）

- Reserve 响应丢失：测试 failpoint；意图保留 RESERVING；同 orderNo 重试幂等；孤儿预留按 stale+operation 回收。
- Outbox：lease_token fencing、mandatory return、ACK 后 halt 验证、同 Event ID 重发。
- Consumer：Inbox/operation 同事务，ACK 前 halt 后重投幂等。
- 售后：inventory_status/error/retry/next_retry + 内部查询 + reconciler。
- 认证：caller-target pair HMAC + target/allowlist + nonce；共享主密钥退出生产 Compose。
- 剩余：HTTP method/path/body 签名绑定、pair HMAC 对称边界、实际数据迁移。

## 9.6 Phase 6 实施记录（2026-11-19）

- `mall-trade-service` 独立，`mall_trade` schema；cart/order/timeout/outbox/intent。
- 支付/售后留在 mall-app，通过 Feign 调用 trade 内部订单接口。
- 支付本地事务 + trade markPaid；取消/支付通过 trade 订单行锁裁决。
- 订单确认/释放 Outbox 在 trade；支付确认 Outbox 仍在 app。
- Gateway 路由 cart/orders/admin orders -> trade。
- 服务令牌增加 method/path/query/body 绑定。
- 剩余：支付完全独立协调 Saga、实际数据迁移、K8s、最终全量回归未重跑。
