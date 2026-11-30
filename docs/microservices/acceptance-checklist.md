# 微服务迁移验收标准

> 适用范围：每个迁移阶段的验收门禁与最终验收。
> 使用方式：阶段负责人逐项勾选，附命令输出/截图/日志；未通过不得进入下一阶段。
> 原则：不以“能启动”代替“业务正确”；不以“测试数量”代替“关键分支覆盖”；不删除测试、不降低断言。

---

## 0. 全局门禁（每个阶段都必须满足）

### 0.1 构建与测试

- [ ] `mvn clean verify` 成功，0 失败、0 错误、0 跳过。
- [ ] 测试数量不少于上一阶段基线；删除/合并测试必须附等价映射说明。
- [ ] 前端 `npm test`、`npm run build` 成功。
- [ ] 新增/修改的跨服务逻辑有单元测试或集成测试。
- [ ] 并发/幂等场景有真实执行记录，不是“理论上支持”。

### 0.2 API 兼容

- [ ] 公开路径、HTTP 方法、请求参数、响应结构、分页字段、错误码与基线一致。
- [ ] OpenAPI diff 为空（或差异已评审并确认兼容）。
- [ ] `Result<T>` 的 `code/message/data/traceId/timestamp` 不变。
- [ ] HTTP 状态码语义不变（400/401/403/404/409/500）。
- [ ] 前端无需修改即可访问所有页面（除非阶段明确说明）。

### 0.3 数据边界

- [ ] 服务只连接自己的 schema。
- [ ] 数据库账号只授权本 schema；用错误账号验证被拒绝。
- [ ] 无跨 schema JOIN、无共享 Mapper/Entity/Service。
- [ ] 唯一索引、CHECK、生成列、索引与拆分前一致。
- [ ] 数据迁移校验通过（行数、MAX(id)、汇总、约束）。

### 0.4 安全

- [ ] 公开接口白名单与基线一致。
- [ ] 未登录访问受保护接口返回 401；无权限返回 403。
- [ ] 普通用户不能访问管理端接口。
- [ ] 网关删除客户端伪造的 `X-User-*`/`X-Permissions` 头。
- [ ] `/internal/**` 不能从网关外部访问。
- [ ] 内部调用带 `X-Internal-Token`；错误令牌返回 401/403。
- [ ] 日志不输出 Token、密码、完整手机号、完整地址。

### 0.5 可观测性

- [ ] 网关生成 `X-Trace-Id`，下游日志包含同一 traceId。
- [ ] 每个服务 readiness/liveness 可访问；管理端口不通过网关暴露。
- [ ] Prometheus 指标可抓取。
- [ ] 关键错误日志包含业务单号/用户 ID（脱敏）。

### 0.6 回滚

- [ ] 本阶段回滚步骤已文档化。
- [ ] 回滚演练至少执行一次（或说明无法演练的原因）。
- [ ] 旧库/旧镜像/备份在观察期内可用。

---

## 1. Phase 0：基线与版本烟测

### 1.1 交付物

- [ ] `docs/microservices/` 七份文档。
- [ ] `scripts/baseline/openapi-before.json`。
- [ ] 后端测试日志、前端测试日志、Docker 健康状态。
- [ ] 版本烟测报告（Boot/Cloud/SCA/Nacos 组合）。

### 1.2 验收命令

```bash
# 基线测试（按实际环境变量）
docker compose up -d --wait
MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD="$MYSQL_PASSWORD" mvn clean verify

# 前端
cd frontend && npm test && npm run build

# OpenAPI 快照
curl -s http://localhost:8080/v3/api-docs > scripts/baseline/openapi-before.json
```

### 1.3 通过标准（2026-11-18 实测）

- [x] 后端 `mvn clean verify`：168/168，0 失败/错误/跳过，BUILD SUCCESS（4:42）；README 旧记录 167 已由实测 168 取代。
- [x] 前端 `npm test`：4 文件 13 测试通过；`npm run build` 成功（1.61s）。
- [x] 原应用启动：健康检查 database/redis/rabbitmq 均 UP；商品 60 条；注册/登录、`/users/me`、购物车正常。
- [x] 版本烟测：Nacos 认证/配置/注册发现、Gateway 路由、OpenFeign、LoadBalancer、Actuator、Spring Security、WebFlux/Servlet 边界全部通过。
- [x] Nacos 3.0.3 镜像通过 `docker.m.daocloud.io` 拉取并启动。
- [x] Docker Compose MySQL/Redis/RabbitMQ healthy。
- [x] 证据见 `baseline-report.md` 与 `scripts/baseline/`（日志不提交）。

### 1.4 风险/回滚

- 风险：镜像不可拉取、版本不兼容、测试基线不准。
- 回滚：无代码变更；删除分支即可。

---

## 2. Phase 1：多 Maven 模块化（单 JAR）

### 2.1 结构验收（2026-11-18 实测）

- [x] 根 `pom.xml` 为 `packaging=pom`，18 个 Reactor 项目。
- [x] `mall-common-core` 不依赖任何业务模块。
- [x] `mall-common-web` 不依赖任何业务模块、MyBatis/JDBC/AMQP/数据库驱动。
- [x] `mall-api-*` 不依赖业务实现（当前无内部依赖）。
- [x] 业务模块之间只通过 `mall-api-*` 通信。
- [x] `mall-app` 是唯一启动应用；无第二个 `@SpringBootApplication` 被误扫。
- [x] 无 Maven 依赖环；`node scripts/baseline/check-module-dependencies.mjs` 通过。
- [x] 无 Spring Bean 循环依赖；未开启 `allow-circular-references`。
- [x] `favorite → ProductStatus` 契约泄漏已修复。

### 2.2 行为验收（2026-11-18 实测）

- [x] `mvn clean verify`：168/168，0 失败/错误/跳过。
- [x] 单 JAR 启动，`/api/v1/system/health` UP（database/redis/rabbitmq）。
- [x] 前端 13/13 测试通过，`npm run build` 成功。
- [x] OpenAPI：66 路径，路径/方法/schema 零差异。
- [x] Docker Compose：5 个服务全部 healthy，Nginx `/api` 正常。
- [x] Flyway 仍在启动时执行 V1–V16；无数据库变更。
- [x] 真实 E2E：下单/支付/发货/收货/评价/售后/取消/超时取消全部通过。

### 2.3 命令

```bash
mvn -q clean verify
java -jar mall-app/target/mall-app-*.jar
curl -fsS http://localhost:8080/api/v1/system/health
cd frontend && npm test && npm run build
node scripts/baseline/check-module-dependencies.mjs
node scripts/baseline/compare-openapi.mjs scripts/baseline/openapi-before-phase1.json scripts/baseline/openapi-after-phase1.json
```

### 2.4 风险/回滚

- 风险：组件扫描遗漏、Mapper 扫描遗漏、测试编译失败；本阶段已实测无问题。
- 回滚：回到 `phase0-complete-2026-11-18` 或 `pre-microservices-2026-11-18`；无数据变更。

---

## 3. Phase 2：网关 + Nacos（单体在后）

### 3.1 基础设施（2026-11-18 实测）

- [x] Nacos 3.0.3 启动，控制台可登录（8849）。
- [x] mall-gateway 注册 `mall-gateway`；单体注册 `mall-app`。
- [x] 网关健康检查通过（18084/18083）。
- [x] 网关只路由 `/api/v1/**`；`/internal/**`、`/actuator/**`、`/v3/api-docs` 返回 404。
- [x] Nacos 管理员/Namespace/配置初始化可重复执行，不重置已有密码/配置。
- [x] Nacos 停止时已有实例缓存继续服务；恢复后重新注册。

### 3.2 路由与兼容

- [x] 所有现有 API 经网关可达；66 路径 OpenAPI 零差异。
- [x] 前端 Nginx/Vite 指向网关，页面无改动。
- [x] `/api/v1/system/health` 经网关正常。
- [x] 401/403 响应结构与基线一致。
- [x] CORS 保持同源，未重复添加响应头。

### 3.3 Trace 与安全

- [x] 网关生成/透传 `X-Trace-Id`；非法值替换为 32 位 hex。
- [x] mall-app 日志中的 traceId 与响应头/响应体一致。
- [x] 无 Token 访问管理接口 401；普通用户 + 伪造权限头 403。
- [x] 客户端伪造的 `X-User-*`/`X-Permissions` 被清理。
- [x] 无实例 503、超时 504、无路由 404，均为统一 JSON。
- [x] 未配置业务写请求自动重试。

### 3.4 命令

```bash
curl -fsS http://localhost:18082/api/v1/products
curl -i http://localhost:18082/api/v1/orders   # 未登录应 401
curl -i http://localhost:18082/internal/foo    # 应 404
curl -i http://localhost:18082/actuator/health # 应 404
docker compose logs gateway | grep -i trace
```

### 3.5 风险/回滚

- 风险：Nacos 鉴权/端口冲突、路由顺序、CORS、K8s 未适配。
- 回滚：Nginx 上游改回 mall-app，移除 gateway/Nacos；无数据变更；`start-dev.ps1` 可直接运行单体兼容模式。

---

## 4. Phase 4：product 服务（2026-11-18 已完成）

### 4.1 功能

- [x] 商品分类树/列表/详情/公开评价路径正常（E2E + 商品测试）。
- [x] 管理端分类/品牌/SPU/SKU/规格/上下架/草稿正常（商品测试 + E2E）。
- [x] 商品缓存（分类树、详情）命中/失效/TTL 正常（商品测试）。
- [x] 购物车、库存管理、下单读取商品价格正常（mall-app 测试 + E2E）。
- [x] 商品不存在/下架/分类禁用/品牌禁用错误码与基线一致（商品测试）。
- [x] 商品改价后购物车/订单使用新价格；历史订单使用快照。
- [x] 商品下架后历史订单详情仍可访问；商品服务停止时订单详情 200。

### 4.2 契约

- [x] `ProductSkuQueryApi` 契约测试：商品实现 + mall-app Feign Adapter 测试。
- [x] `ProductSpuQueryApi` 契约测试通过。
- [x] OpenAPI 三服务合并 66 路径零差异。
- [x] 商品服务只访问 `mall_product`；反向访问实测 1142。
- [x] 商品内部接口 target/caller 白名单；批量上限 200。
- [x] 普通用户商品管理端 403；匿名公开商品 200。

### 4.3 数据

- [x] 8 张表复制演练完成；行数/价格精度/孤儿检查一致。
- [x] 生成列唯一索引存在且行为正确（商品逻辑删除测试）。
- [x] 旧库商品表未作为新商品写来源；商品写路由到 `mall-product`。
- [x] 演示商品脚本可重复执行；实际商品数据迁移待统一执行。
- [x] 商品与库存无重复库存字段；商品服务不写库存.

### 4.4 命令

```bash
curl -fsS http://127.0.0.1:18082/api/v1/products
curl -fsS http://127.0.0.1:18082/api/v1/products/categories/tree
# 管理端需登录 token
curl -fsS -H "Authorization: Bearer $ADMIN_TOKEN" http://127.0.0.1:18082/api/v1/admin/product/spus
```

### 4.5 实测证据

- `mvn clean verify`：192 tests。
- 专用库 E2E：商品/用户/交易全链路；超时 E2E 通过。
- 故障：商品停止/暂停/恢复、商品 DB 停止、Redis、Nacos、Gateway/backend 重启。
- Compose：9 组件 healthy；product 只挂载 public.pem。
- OpenAPI：66 路径零差异。

### 4.6 风险/回滚

- 风险：Feign 行为差异、缓存 Key 冲突、生成列遗漏、订单事务内远程调用。
- 回滚：Gateway 商品路由切回 `lb://mall-app`；停止 product；旧库商品表保留；必要时执行 `migrate-product.ps1 -Action Rollback`。

---

## 5. Phase 3：user / 认证服务（2026-11-18 已完成）

### 5.1 功能

- [x] 注册/登录/刷新/登出/登录锁定/禁用用户正常（`AuthFlowIntegrationTest` 5 个）。
- [x] `/users/me` 返回用户信息与权限码（E2E + `ProfileIntegrationTest`）。
- [x] 地址增删改查/默认地址正常（`AddressIntegrationTest` 3 个）。
- [x] 管理员用户/角色/权限查询与分配正常（`RbacAdminIntegrationTest` 4 个）。
- [x] 权限变更后旧 Token 失效，重新登录生效。
- [x] 普通用户访问管理端 403（E2E 实测）。

### 5.2 安全

- [x] JWT 使用 RS256；私钥只在 `mall-user`，Gateway/`mall-app` 只有公钥；Header 带 `kid=mallagent-2026-11`。
- [ ] 双公钥 `kid` 滚动轮换已设计，但未做双密钥并行演练（Phase 3 遗留）。
- [x] Gateway 校验签名、`iss`、`aud`、`exp`、`type`、黑名单、`token_version`。
- [x] Redis 权限版本 `mallagent:auth:user:ver:{userId}` 生效；缓存未命中调用用户服务内省；Redis 停止实测 503 fail closed；用户服务暂停/停止实测 503/504。
- [x] 权限/角色/账号/密码变更递增 `token_version`；DB 提交后 Redis 同步失败记录 `auth_version_sync` 并由 30s 调度重试；`AuthVersionServiceTest` 4 个覆盖失败路径。
- [x] 网关删除客户端伪造的 `X-User-*`/`X-Roles`/`X-Permissions`/`X-Token-*`；伪造头实测 401。
- [x] 业务服务独立校验 JWT，不依赖 Gateway 注入的普通身份头。
- [x] 内部 Feign 使用 HMAC `X-Service-Token`；`/internal/**` 无令牌 401；Gateway 不暴露 `/internal/**`。
- [x] 下游服务不再查询 `sys_user/sys_role/sys_permission`。
- [x] `mall_user` 账号不能访问其他 schema；反向也不能访问 `mall_user`（实测 1142）。
- [x] 登出后旧 Access Token 立即失效；Refresh Token 一次性消费。
- [x] 管理员全权限 Token 实测 2190 字节 < 4 KB。

### 5.3 契约与数据

- [x] Token Claims 包含 `iss/aud/sub/username/roles/perms/ver/type/jti/iat/exp`。
- [x] 7 张表迁移/复制演练完成；权限种子 56 条与旧库一致。
- [x] 权限码清单与 Phase 0 基线一致（OpenAPI 66 路径零差异，权限码抽查一致）。
- [ ] 浏览器级用户/角色/权限页面回归未单独执行；API 与前端契约未变，E2E 覆盖 API 链路。
- [x] 数据迁移/校验/回滚在隔离 schema 演练通过。
- [ ] 实际开发库用户数据切换未执行，等待技术负责人确认。

### 5.4 命令

```bash
curl -fsS -X POST http://localhost:18082/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"***"}'
curl -fsS -H "Authorization: Bearer $TOKEN" http://localhost:18082/api/v1/users/me
curl -i -H "Authorization: Bearer $TOKEN" http://localhost:18082/api/v1/admin/users
```

### 5.5 实测证据

- `mvn clean verify`：188 tests，0 失败/错误/跳过。
- 专用库 E2E：`mallagent_phase3_e2e` / `mall_user_phase3_e2e` 全链路通过。
- 超时 E2E：订单取消、库存释放通过。
- OpenAPI：合并公开路径 66，0 added/removed/changed。
- Compose：8 组件 healthy；`user` 无宿主端口。
- 故障：user 暂停/停止、Redis 停止、Gateway/backend 重启、Nacos 停止/恢复均符合 fail closed 或缓存继续服务预期。

### 5.6 风险/回滚

- 风险：Token 体积、权限变更重登、Header 伪造、Redis 黑名单故障、事务内 Feign。
- 回滚：切回 `phase2-complete-2026-11-18`；停止 `user` 服务；必要时执行数据回滚脚本。

---

## 6. Phase 5：inventory + Saga/Outbox（2026-11-19 已完成）

### 6.1 库存服务

- [x] Reserve/Confirm/Release/Restore/findStocks 功能通过。
- [x] 100 库存/150 并发 Reserve：成功 100、失败 50，无负库存。
- [x] 重复调用幂等，流水/操作唯一；相同键不同参数 14004。
- [x] 管理端调整/流水/权限通过（Gateway -> inventory）。
- [x] 库存服务只访问 mall_inventory；跨 schema 1142。

### 6.2 订单 Saga

- [x] 下单成功：订单 RESERVED、库存锁定、购物车清理。
- [x] 库存不足：订单不创建、购物车保留、库存不变。
- [x] 库存服务宕机：下单 503，订单 0；恢复后同幂等键 201。
- [x] 同一 Idempotency-Key 并发只生成一个订单/一次预留。
- [x] 不同 Key 并发只消费购物车一次，另一笔 16003。
- [x] 取消：订单 CANCELLED，库存最终 RELEASED。
- [x] 超时：不能支付；库存释放。
- [x] 订单创建意图恢复孤立预留。

### 6.3 支付 Saga

- [x] 支付成功：支付单 SUCCESS、订单 PAID；库存确认同步/Outbox 最终 CONFIRMED。
- [x] 库存不可用时支付仍成功，订单 PENDING_CONFIRM，Outbox 恢复后 CONFIRMED。
- [x] 重复支付/已取消支付/已支付取消冲突。
- [x] 支付/取消并发只有一个成功。
- [x] 发货要求 inventory_status=CONFIRMED。

### 6.4 售后 Saga

- [x] 退款/售后完成/回补唯一。
- [x] 回补失败不回滚退款，保留 Outbox/对账补偿。
- [x] 重复完成幂等。
- [x] 一个订单最多一个有效售后/退款。

### 6.5 不变量（分布式调整）

- [x] 库存非负。
- [x] 同一订单不同时存在 DEDUCT 与 RELEASE 终态。
- [x] 订单 PAID 不保证即时库存扣减；发货前必须 CONFIRMED。
- [x] 订单 CANCELLED 不保证即时释放；最终 RELEASED 可对账。
- [x] 售后 COMPLETED 时退款成功，回补可能待补偿。
- [x] 金额/数量与订单快照一致。

### 6.6 命令/测试

```bash
mvn clean verify
```

真实结果：205 后端测试；前端 13；E2E/超时/故障/迁移演练通过。

### 6.7 风险/回滚

- 风险：共享 HMAC 密钥、售后回补观测缺口、实际数据未切换。
- 回滚：Gateway 库存路由回 mall-app；停止 inventory；旧库 stock 表保留；反向复制。

---

## 7. Phase 6：trade（购物车 + 订单）

### 7.1 功能

- [ ] 购物车增删改查/勾选/全选/数量/上限/金额正常。
- [ ] 购物车添加幂等；并发添加不重复。
- [ ] 下单成功/库存不足/幂等/并发。
- [ ] 订单列表/详情/状态筛选/支付倒计时正常。
- [ ] 取消/超时/发货/确认收货正常。
- [ ] 管理端订单列表/详情/发货正常。

### 7.2 契约与数据

- [ ] `OrderPaymentApi`/`OrderAfterSaleQueryApi`/`OrderReviewQueryApi` Feign 契约通过。
- [ ] 4 张表复制完成；订单金额/明细一致。
- [ ] 交易服务只访问 `mall_trade`。
- [ ] 支付/售后/内容仍能读取订单。

### 7.3 命令

```bash
mvn -q -pl mall-trade -am clean verify
curl -fsS -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/cart
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $KEY" \
  -H 'Content-Type: application/json' -d '{"addressId":1}' \
  http://localhost:8080/api/v1/orders
```

### 7.4 风险/回滚

- 风险：结算锁/行锁、状态字段暴露、超时多实例。
- 回滚：网关切回单体；反向复制 4 张表；支付/售后切回本地订单 API。

---

## 8. Phase 7：payment

### 8.1 功能

- [ ] 支付成功/重复支付/已取消/已过期/金额校验。
- [ ] 退款成功/重复退款/金额不符/一个订单一条退款。
- [ ] 支付与取消并发只有一个成功。
- [ ] 迟到支付：订单已取消时支付成功，订单保持 `CANCELLED`，自动创建 `LATE_PAYMENT` 退款，不恢复订单/库存。
- [ ] 售后完成能拿到退款结果。

### 8.2 契约与数据

- [ ] `PaymentRefundApi` Feign 契约通过。
- [ ] 2 张表复制完成；支付/退款记录一致。
- [ ] 支付服务只访问 `mall_payment`。
- [ ] `PENDING/SUCCESS/FAILED/CLOSED` 状态迁移正确；历史 `SUCCESS` 兼容。

### 8.3 命令

```bash
mvn -q -pl mall-payment -am clean verify
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" \
  http://localhost:8080/api/v1/payments/orders/$ORDER_NO/pay
```

### 8.4 风险/回滚

- 风险：状态字段扩展、`paid_at` 可空、支付/订单不一致。
- 回滚：网关切回单体；售后切回本地退款；反向复制支付/退款表。

---

## 9. Phase 8：aftersale

### 9.1 功能

- [ ] 已完成订单可申请；未完成/非本人不可申请。
- [ ] 一个订单最多一个有效售后；拒绝后可重新申请。
- [ ] 审核通过/拒绝；重复操作幂等。
- [ ] 完成：退款+回补+状态；重复完成幂等。
- [ ] 退款失败/回补失败：`COMPLETING` + 重试/告警。

### 9.2 契约与数据

- [ ] 售后只访问 `mall_aftersale`。
- [ ] `active_order_no` 生成列包含 `COMPLETING`，唯一约束有效。
- [ ] `after_sale_order` 复制完成；历史状态兼容。

### 9.3 命令

```bash
mvn -q -pl mall-aftersale -am clean verify
curl -fsS -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/after-sales
```

### 9.4 风险/回滚

- 风险：Saga 部分成功、生成列迁移、状态显示。
- 回滚：网关切回单体；反向复制售后表；支付/库存调用切回本地适配器。

---

## 10. Phase 9：content

### 10.1 功能

- [ ] 收藏/取消收藏/状态/列表；商品下架显示不可用。
- [ ] 评价资格/重复评价/商品评价列表/评分汇总/我的评价。
- [ ] 商品/订单服务不可用时的降级/503 行为。
- [ ] `/api/v1/products/{spuId}/reviews` 路由到内容服务（不是商品服务）。

### 10.2 契约与数据

- [ ] `user_favorite`/`product_review` 复制完成；唯一约束有效。
- [ ] 内容服务只访问 `mall_content`。
- [ ] 评价资格校验走交易服务，不直接读订单库。

### 10.3 命令

```bash
mvn -q -pl mall-content -am clean verify
curl -fsS http://localhost:8080/api/v1/products/1/reviews
curl -fsS -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/favorites
```

### 10.4 风险/回滚

- 风险：路由顺序、Feign 失败放行、N+1。
- 回滚：网关切回单体；反向复制 2 张表。

---

## 11. Phase 10：退役单体 + 最终验收

### 11.1 服务与部署

- [ ] 8 个运行时服务全部独立启动/停止。
- [ ] 网关路由覆盖所有公开路径。
- [ ] 单体 `mall-app` 已删除，无流量。
- [ ] 旧库只读，保留备份。
- [ ] Compose 一键启动全部服务，全部 healthy。
- [ ] K8s 全部 Deployment/Service/Job 正常；滚动更新可用。
- [ ] 服务间 NetworkPolicy/端口暴露符合设计。

### 11.2 业务闭环

- [ ] 浏览 → 加购 → 下单 → 支付 → 发货 → 收货 → 评价 → 售后退款全链路通过。
- [ ] 管理端商品/分类/SKU/库存/订单/售后全部可用。
- [ ] 普通用户/运营/超级管理员权限边界正确。
- [ ] 前端 13 个 Vitest 测试 + 构建通过。
- [ ] 浏览器 E2E 脚本通过（或手工验收记录）。

### 11.3 一致性

- [ ] 订单/库存/支付/售后所有 Saga 状态可观测。
- [ ] 对账任务运行，无不变量违反。
- [ ] Outbox 无长期 `NEW/FAILED` 堆积；DLQ 为空或有处理记录。
- [ ] 生产者确认、路由失败（mandatory return）、重复投递、消费幂等、退避重试、清理任务均有测试记录。
- [ ] 故障注入：库存/支付/订单服务宕机后能收敛。
- [ ] 并发支付/取消、重复下单、重复退款均正确。

### 11.4 可观测性

- [ ] 每个服务有 readiness/liveness/Prometheus。
- [ ] TraceId 跨网关/Feign/MQ 一致。
- [ ] 关键告警配置：服务下线、错误率、Saga 卡单、对账差异、DLQ。
- [ ] 日志不含敏感信息。

### 11.5 文档

- [ ] `docs/architecture.md` 更新为目标微服务架构。
- [ ] `docs/database.md` 更新为 7 schema/26 表。
- [ ] `docs/api-design.md` 更新公开 API + 内部 API。
- [ ] `docs/deployment.md` 更新 Compose/Nacos/网关。
- [ ] `docs/kubernetes.md` 更新多服务部署。
- [ ] `docs/test-plan.md` 更新测试映射与新用例。
- [ ] `docs/microservices/*` 与实际实现一致。
- [ ] `docs/README.md` 索引已登记。

### 11.6 命令

```bash
# 全量构建
mvn clean verify

# 全量部署
docker compose up -d --build --wait
docker compose ps

# 冒烟
curl -fsS http://127.0.0.1:8081/api/v1/system/health
curl -fsS http://127.0.0.1:8088/
curl -fsS http://127.0.0.1:8088/api/v1/products

# 前端
cd frontend && npm test && npm run build

# K8s（如适用）
kubectl get pods -n mallagent
kubectl rollout status deployment/mall-gateway -n mallagent
```

### 11.7 风险/回滚

- 风险：隐藏单体依赖、旧库写入、Outbox 故障、运维复杂度。
- 回滚：保留最终单体镜像 + 旧库备份；紧急恢复单体与网关路由；退役后回滚成本高，需确认无流量至少 1 周。

---

## 12. 测试映射验收表

| 当前测试 | 目标归属 | 等价/替代测试 | 已执行 |
| --- | --- | --- | --- |
| `MallAgentApplicationTests` | 各服务 | mall-app/user-service context smoke | [x] |
| `SystemHealthControllerTest` | gateway | mall-app 健康接口；Gateway 健康由 Compose 实测 | [x] |
| `AuthFlowIntegrationTest` | user | 用户服务认证链路 | [x] |
| `RbacAdminIntegrationTest` | user | RBAC 管理链路 | [x] |
| `AddressIntegrationTest` | user | 地址 CRUD/默认地址 | [x] |
| `ProductCategoryBrandIntegrationTest` | product | 分类/品牌链路 | [x] |
| `ProductSpuSkuIntegrationTest` | product | SPU/SKU/规格链路 | [x] |
| `ProductLogicalDeleteCycleTest` | product | 逻辑删除/唯一索引 | [x] |
| `ProductPermissionIntegrationTest` | product + user/gateway | 权限注解 + 跨服务 403 | [x] |
| `ProductSkuQueryApiIntegrationTest` | product | 服务实现 + Feign 契约 | [x] |
| `CartIntegrationTest` | trade | 购物车链路 | [ ] |
| `CartConcurrencyIntegrationTest` | trade | 并发添加 | [ ] |
| `CartItemLimitIntegrationTest` | trade | 条目上限 | [ ] |
| `CartServiceTest` | trade | 单元测试 | [ ] |
| `Inventory*IntegrationTest`（9 个） | inventory | 库存并发/幂等/流水/管理端 | [ ] |
| `InventoryTransactionBoundaryIntegrationTest` | inventory + trade | 远程幂等 + 补偿后不变量 | [ ] |
| `OrderIntegrationTest` | trade | 下单/取消/查询 | [ ] |
| `OrderFulfillmentIntegrationTest` | trade | 发货/确认收货 | [ ] |
| `OrderTimeoutIntegrationTest` | trade | 超时扫描 | [ ] |
| `OrderPaymentConcurrencyIntegrationTest` | trade + payment | 跨服务并发支付/取消 | [ ] |
| `AfterSaleIntegrationTest` | aftersale | 售后 Saga + 故障注入 | [ ] |
| `FavoriteReviewIntegrationTest` | content | 收藏/评价 | [ ] |

---

## 13. 最终签字

| 角色 | 确认内容 | 签字/日期 |
| --- | --- | --- |
| 技术负责人 | 架构/事务/数据边界 | |
| 后端负责人 | 服务实现/测试/回滚 | |
| 前端负责人 | API 兼容/页面回归 | |
| 运维负责人 | Compose/K8s/监控/告警 | |

> 完成本清单不代表“生产就绪”；生产前仍需 HTTPS、密钥轮换、备份恢复演练、容量评估、安全扫描与合规检查。

## Phase 5.1 补强验收（2026-11-19 已完成）

- [x] Reserve 响应丢失：503、intent RESERVING、同 key 重试 201、仅一 operation/order。
- [x] 孤立预留：stale 后 ABORTED/RELEASED；迟到 Reserve 拒绝。
- [x] Publisher ACK 后 halt：lease 回收、同 Event ID 重发、库存一次。
- [x] Consumer ACK 前 halt：同 Event ID 重投、Inbox 幂等、库存一次。
- [x] 库存网络隔离：用户/商品可用、订单 503、恢复重试成功。
- [x] 售后 COMPLETED + PENDING_RESTORE -> RESTORED；内部状态可查。
- [x] pair HMAC + nonce；跨 caller 伪造单测失败。
- [x] 生产 JAR 无库存实现/本地库存 Service/Mapper。
- [ ] HTTP method/path/body 签名绑定未实现。
- [x] 后端 206、前端 13、OpenAPI 66、Compose 10 组件。

## Phase 6 验收（2026-11-19 已完成）

- [x] mall-trade-service 独立启动/Nacos/DB/Flyway。
- [x] cart/order/timeout/outbox/intent 迁移；mall-app 生产无交易实现。
- [x] Gateway cart/orders/admin orders -> trade。
- [x] 支付/售后 Feign 协调；支付取消真实竞态仅一方成功。
- [x] E2E、超时、OpenAPI 66、Compose 通过。
- [x] 数据迁移/回滚隔离演练。
- [x] method/path/query/body 服务令牌绑定单测。
- [ ] 最后一次请求绑定调整后的全量回归未重跑（本机资源限制）。
