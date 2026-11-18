# Phase 4 执行报告：商品微服务拆分

> 阶段：Phase 4（商品服务独立拆分）
> 日期：2026-11-18
> 分支：`feature/microservices`
> 结论：商品服务、独立 Schema、Feign 查询、Gateway 路由、认证、Compose、专用库 E2E、故障恢复和 OpenAPI 均已完成真实验证；实际开发数据切换未执行，等待全部服务拆分后统一迁移。

---

## 1. Phase 3 补充安全检查结果

完整记录见 [`phase3-review.md`](phase3-review.md)。

发现并修复：

1. **权限版本旧值回写竞态**：缓存回源后的无条件 `SET` 可能把旧版本写回新版本之后。已改为 Redis Lua 单调写入；低版本不会覆盖高版本。
2. **高敏感管理接口信任缓存**：Gateway 与业务服务对 `/api/v1/admin/**` 改为强制权威 `token_version` 校验，不信任 Redis 缓存。
3. **服务令牌无目标绑定/无调用方白名单**：改为 `caller|target|timestamp|nonce|HMAC`，接收服务校验目标服务名和调用方白名单。`mall-user` 允许 `mall-app,mall-gateway,mall-product`；`mall-product` 只允许 `mall-app`。
4. **前端基线缺失**：实际执行 `npm test` 13/13、`npm run build` 成功。
5. **30 秒补偿语义**：文档明确 30 秒是缓存补偿重试，不是最大权限失效时间；正常路径在 DB 提交后下一次请求即拒绝旧 Token。

修复后全量后端测试 192 个通过。

---

## 2. 商品服务最终工程结构

```text
mall-product/                 # 原商品业务实现（Controller/Service/Mapper/Entity/DTO/Cache）
mall-product-service/         # 独立启动器、MyBatis/Security/Flyway/内部 API/测试
mall-api/mall-api-product/    # ProductSkuQueryApi、ProductSpuQueryApi + Feign Client + DTO
mall-app/                     # 通过 Feign Adapter 实现商品查询契约；无商品实现依赖
mall-gateway/                 # 商品公开/管理路由
```

新增/调整：

- `MallProductApplication`：扫描 `com.mallagent`、`@MapperScan(product.mapper)`、Nacos、Feign（user TokenVersionClient）。
- `ProductSecurityConfig`：公钥 JWT 独立校验；公开 `GET /api/v1/products/**`；管理端 `@PreAuthorize`。
- `ProductMybatisConfig`：分页、乐观锁、审计字段。
- `ProductRemoteTokenVersionResolver`：通过 `mall-user` 内部接口读取权威版本。
- `ProductServiceTokenFeignInterceptor`：为 `mall-product -> mall-user` 添加目标绑定的服务令牌。
- `InternalProductController`：`/internal/products/{skus|spus}/...`，单条 + 批量，批量上限 200。

未复制商品 Controller/Service/Mapper/Entity；`mall-product` 仍是唯一商品实现。

---

## 3. 商品与库存数据归属

### 3.1 商品域

商品服务是以下数据的权威来源：

- 分类、品牌；
- SPU、SPU 图片；
- SKU、SKU 规格关联；
- 规格、规格值；
- 价格、上下架状态、商品名称/描述/主图。

商品 Schema 实际表数：**8 张**：

`product_category`、`product_brand`、`product_spu`、`product_spu_image`、`product_spec`、`product_spec_value`、`product_sku`、`product_sku_spec`。

### 3.2 库存域

库存仍属于 `mall-app` 内的 inventory 模块：

- `stock_sku`：可用库存、锁定库存、版本；
- `stock_flow`：锁定、扣减、释放、回补、管理端调整流水。

商品服务不保存任何库存字段，不写 `stock_sku`/`stock_flow`。库存管理查询通过 `ProductSkuQueryApi` 获取 SKU 快照，不跨库 JOIN。

### 3.3 原行为核实

- 商品创建/SPU 创建/SKU 创建不会自动创建库存记录；库存通过管理端调整或演示脚本初始化。
- SKU 删除只删除商品数据，不删除 `stock_sku`；这是原有行为。库存管理遇到无商品快照时显示“未关联商品”，不会崩溃。
- 商品上下架不修改库存；库存仍由库存模块独立调整。
- 商品详情 DTO 没有库存字段；前端“现货/暂时缺货”基于 SKU 是否存在，不读取库存数量。
- 商品后台编辑库存的原有行为实际是库存管理接口，不属于商品服务。

结论：本阶段没有把库存字段复制到商品服务，也没有出现商品/库存双写。

---

## 4. 商品跨模块事务分析

### 4.1 商品写操作

`ProductService`、`SkuService`、`SpecService`、`BrandService`、`CategoryService` 的写操作只涉及 `mall_product` 本地表：

- 创建/修改/删除 SPU、SKU、规格、分类、品牌；
- 上下架状态变更；
- 提交后删除商品缓存。

没有发现商品写操作与库存、订单的共享本地事务。因此本阶段商品写入不需要 Saga/TCC；商品服务本地事务即可。

### 4.2 订单读取商品

`OrderService.create`：

1. 事务内创建订单占位、锁定购物车条目；
2. 调用 `ProductSkuQueryApi.findSkus` 校验并读取当前价格/上下架状态；
3. 生成订单明细快照；
4. 调用库存锁定；
5. 清理购物车。

商品查询是只读远程调用，不写商品数据。商品服务不可用时：

- Feign 抛 503/超时；
- 本地事务回滚，订单、明细、购物车锁定全部回滚；
- 商品查询发生在库存锁定之前，因此不会留下异常库存锁定；
- 实测：暂停商品服务后下单 503，订单总数 0，库存无对应失败流水；恢复后同一幂等键重试成功。

**遗留**：远程商品查询仍在本地事务内，事务持有时间受 Feign 超时影响（默认 3s）。这是 Phase 5 交易改造的前置项，不通过本阶段扩大为全面 Saga。

### 4.3 已支付订单/售后

订单明细保存了商品名称、图片、规格、单价、数量、行金额快照。商品改价、下架、删除后，历史订单详情仍使用快照。

实测：商品下架后订单详情 200；商品服务停止时已完成订单详情 200。

---

## 5. 商品 Schema 与账号权限

- Schema：`mall_product`。
- 账号：`mall_product`，只授权 `mall_product.*`。
- Flyway：`V1__create_product.sql`、`V2__fix_product_sku_unique_indexes.sql`、`V3__fix_product_logical_delete_unique_indexes.sql`。
- 保留自增主键、价格 `DECIMAL(18,2)`、唯一索引、逻辑删除生成列。
- 商品服务不能访问 `mall_user`/`mallagent`；通过 Feign 访问用户内部接口。
- `mall-app` 不能访问 `mall_product`。

实测：

```text
mall_product -> mallagent.product_sku : ERROR 1142
mall_product -> mall_user.sys_user      : ERROR 1142
mallagent    -> mall_product.product_sku: ERROR 1142
mall_product -> mall_product.product_sku: OK
```

- 商品表仍保留在旧库 `mallagent`，作为迁移/回滚输入；`mall-app` 运行代码不再访问商品实现。
- 旧库与商品库未同时作为权威写来源：商品服务启动后，商品写接口只路由到 `mall-product`。

---

## 6. 数据迁移和回滚演练

脚本：`scripts/migration/phase4/`

- `01-create-mall-product-schema.sql`
- `02-copy-product-data.sql`
- `03-verify-product-data.sql`
- `04-rollback-product-data.sql`
- `migrate-product.ps1`

隔离演练：`mall_product_rehearsal` / `mallagent_product_rehearsal`。

真实结果：

```text
product_category       10 -> 10
product_brand           0 -> 0
product_spu            64 -> 64
product_spu_image      60 -> 60
product_spec            0 -> 0
product_spec_value      0 -> 0
product_sku            64 -> 64
product_sku_spec        0 -> 0
SPU/SKU 缺失            0
SKU/规格孤儿            0
价格精度差异            0
```

回滚演练：在 rehearsal 目标库将商品名改为 `PRODUCT_REHEARSAL_UPDATED`，执行反向复制后旧库副本读回该值，SPU/SKU 行数保持 64。

**实际开发库商品数据切换未执行**；按技术负责人要求，等全部业务服务拆分后统一迁移。标准 Compose 的商品库仅包含本轮验证数据，不代表正式迁移完成。

---

## 7. Feign 查询契约及调用方

新增：

- `ProductSkuQueryClient`：单 SKU / 批量 SKU；
- `ProductSpuQueryClient`：单 SPU / 批量 SPU。

内部接口：

- `GET /internal/products/skus/{skuId}`
- `POST /internal/products/skus/batch`
- `GET /internal/products/spus/{spuId}`
- `POST /internal/products/spus/batch`

调用方：

| 调用方 | 使用 |
| --- | --- |
| mall-inventory | 管理端库存列表/详情/调整需要 SKU 名称、编码、价格快照 |
| mall-trade CartService | 购物车实时价格、SKU/SPU 状态 |
| mall-trade OrderService | 下单前实时价格/上下架校验、订单快照 |
| mall-content FavoriteService | 收藏列表/添加需要 SPU 名称、主图、状态 |

- 批量接口上限 200；`mall-app` Adapter 对空集合直接返回空列表，不发起远程调用。
- 单条 404 -> `Optional.empty()`；其他 Feign 异常 -> 503 `商品服务暂不可用`。
- 不伪造商品/价格/上下架状态；无自动写重试。
- 服务令牌目标绑定 `mall-product`，调用方白名单只允许 `mall-app`。

---

## 8. 商品价格与订单快照设计

- 购物车展示价格来自商品服务实时查询（非缓存）。
- 下单时服务端批量读取当前 SKU 快照并校验：
  - SKU 存在且启用；
  - SPU 上架、分类/品牌可用；
  - 价格非空且大于 0。
- 前端提交只包含地址和幂等键；价格由服务端计算，不接受前端最终价格。
- 商品服务不可用时拒绝下单，不使用未经校验价格。
- 订单明细保存：`skuId/spuId/skuCode/spuName/imageUrl/specText/unitPrice/quantity/lineAmount`。
- 商品改价/下架/删除后，历史订单和售后继续使用快照。
- 实测：购物车 30.00 -> 商品改价 45.50 -> 购物车 45.50 -> 下单总额 45.50 -> 订单明细单价 45.50；下架后订单仍可读。

缓存说明：

- 商品详情缓存 `mallagent:product:spu:detail:v1:{spuId}`，TTL 30 分钟；分类树 TTL 1 小时。
- 下单/购物车不依赖详情缓存，直接调用内部查询读 DB。
- 商品写操作提交后删除详情/分类缓存。
- Redis 不可用时商品详情缓存读取降级查 DB；实测公开商品列表仍 200，管理端受认证 Redis 影响 503。

---

## 9. Gateway 路由和认证授权

路由顺序（具体在前）：

1. 用户认证/资料/地址/RBAC -> `lb://mall-user`；
2. `GET /api/v1/products/*/reviews` -> `lb://mall-app`（评价属于 content）；
3. `/api/v1/admin/product/**` -> `lb://mall-product`；
4. `/api/v1/products/**` -> `lb://mall-product`；
5. 其他 `/api/v1/**` -> `lb://mall-app`。

- Discovery Locator 关闭。
- 商品内部接口和 Actuator 不通过公开 Gateway 暴露。
- 商品服务独立校验 RS256、iss/aud/exp/type、黑名单、token_version；管理端强制权威版本。
- 普通用户访问商品管理端实测 403；匿名访问公开商品 200。
- Gateway 不注入普通身份头；伪造头仍被清理。
- Trace ID 由 Gateway 生成/透传，商品/用户/交易调用链共享。

---

## 10. 测试迁移对应关系

| 测试 | Phase 3 | Phase 4 |
| --- | --- | --- |
| mall-app 商品测试（5 类 21 个） | mall-app | 迁到 mall-product-service，真实商品库 |
| mall-app 购物车/库存/订单/售后/内容 | mall-app | 保留 mall-app，使用合成商品契约 |
| 商品权限测试 | mall-app | 迁到商品服务；真实权限种子仍在 mall-user |
| 商品内部 API | 无 | 新增 4 个测试 |
| 商品服务上下文 | 无 | 商品测试 Spring 上下文 |
| mall-app 测试 | 156 | 135（-21 商品测试） |
| mall-product-service | 0 | 25 |
| 合计 | 188 | 192 |

未删除、未跳过、未弱化业务断言。购物车/订单/库存测试仍覆盖价格、上下架、快照、并发、幂等；商品真实目录行为由商品服务测试覆盖。

---

## 11. 后端及前端真实测试结果

后端：

```text
mall-common-security   6
mall-user              4
mall-user-service     13
mall-product-service  25
mall-gateway           9
mall-app             135
合计                 192
Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

命令：

```powershell
mvn clean verify
```

环境变量使用 `mall_user_test`、`mall_product_test`、`mallagent_test` 独立测试库和 Redis DB 1。

前端：

```text
Test Files 4 passed (4)
Tests      13 passed (13)
npm run build: success (1.18s)
```

---

## 12. OpenAPI 对比结果

- mall-user 公开路径 21（含 4 内部）；
- mall-product 公开路径 22（含 4 内部）；
- mall-app 公开路径 31；
- 合并排除 `/internal/**` 后公开业务路径 **66**；
- 对比 Phase 0/2/3 基线：`added=0`、`removed=0`、`changed operations=0`、`components.schemas equal=true`；
- 无重复路径，无 Schema 冲突。

命令：

```powershell
node scripts/baseline/merge-openapi.mjs \
  openapi-user-phase4.json openapi-product-phase4.json openapi-app-phase4.json \
  openapi-after-phase4-public.json
node scripts/baseline/compare-openapi.mjs \
  openapi-before-phase1.json openapi-after-phase4-public.json
```

---

## 13. 完整 E2E 结果

专用库：`mallagent_phase4_e2e`、`mall_user_phase4_e2e`、`mall_product_phase4_e2e`。

通过 Gateway 18082 完成：

- 用户注册/登录；
- 商品列表/详情；
- 管理员新增分类/品牌/SPU/SKU、上架/下架；
- 普通用户访问商品管理端 403；
- 购物车添加/查询；
- 商品改价后购物车价格更新；
- 下单金额使用新价格，订单快照明细正确；
- 库存锁定、模拟支付、发货、确认收货；
- 订单取消、超时自动关闭、库存释放；
- 收藏、评价；
- 售后申请、审核、完成、退款、库存回补；
- 商品下架后历史订单仍可访问。

超时 E2E：

```text
stock before: 95 locked: 0
order created: ... PENDING_PAYMENT
stock locked: 93 locked: 2
order after timeout: CANCELLED
stock after: 95 locked: 0
TIMEOUT E2E PASS
```

商品管理/改价 E2E：

```text
initialPrice=30.00
changedPrice=45.50
orderTotal=45.50
snapshotName=P4AdminProduct-...
offShelfAfterOrder=order still readable
```

---

## 14. 故障注入与恢复结果

| 场景 | 实测 |
| --- | --- |
| 商品服务暂停（Feign 超时） | 下单 503 `10503`，约 3.2s；订单总数 0；同一幂等键恢复后重试 201 |
| 商品服务停止 | 公开商品 504；启动后 200，Nacos 重新注册 |
| 商品服务恢复 | 健康，商品列表 200，下单可继续 |
| 商品数据库停止 | 公开商品 500 `10500`；恢复 MySQL 后 200 |
| Redis 停止 | 公开商品 200（缓存降级查 DB）；管理端 503（认证缓存 fail closed）；恢复后正常 |
| Nacos 停止 | 已有实例缓存继续服务，商品 200；恢复后 200 |
| Gateway 重启 | 健康；商品公开/管理 200 |
| mall-app 重启 | 健康；商品 200；管理端订单 200 |
| 商品服务停止时历史订单 | 订单详情 200（快照） |

没有发现商品故障导致订单/库存不完整或重复写入。商品数据库不可用当前返回 500（不是 503），属于可用性语义改进项，不阻塞本阶段。

---

## 15. Docker Compose 验证结果

新增 `product` 服务：

- 镜像 `Dockerfile.product`；
- Nacos 服务名 `mall-product`；
- 独立 `mall_product` 账号；
- 不映射宿主端口；
- 只挂载公钥 `public.pem`，**不挂载用户服务私钥**；
- JWT 公钥、内部令牌、Nacos、Redis、Flyway 注入；
- 健康检查 readiness；
- Gateway 依赖 product healthy。

Compose 实测 9 个组件：

```text
mysql, redis, rabbitmq, nacos,
backend, user, product, gateway, frontend
全部 healthy
```

容器内密钥挂载实测：

```text
mall-user    private.pem + public.pem
mall-product public.pem only
mall-gateway public.pem only
mall-app     public.pem only
```

未执行 `docker compose down -v`；数据卷保留。

---

## 16. 已知问题和遗留风险

| 问题 | 影响 | 后续 |
| --- | --- | --- |
| 实际开发商品数据未迁移 | 商品服务标准库只有验证数据；旧库仍是原始数据 | 全部服务拆分后统一迁移 |
| 标准开发库已有本轮冒烟测试用户/订单/商品 | 数据混杂 | 后续统一迁移/清理需技术负责人确认 |
| `OrderService.create` 事务内调用商品/地址 Feign | 远程超时拉长本地事务 | Phase 5 交易改造前置任务：事务外预取 |
| 商品数据库不可用返回 500 | 可用性语义不够精确 | 统一异常映射阶段改为 503 |
| HMAC 仍共享密钥 | 服务被攻破可冒充白名单调用方 | 部署阶段改每服务独立密钥/密钥 ID |
| 非内部写接口的 nonce 重放缓存未实现 | 只读内部接口 5 分钟重放风险有限 | 新增内部写接口前必须补 |
| K8s 未适配 product/RS256/密钥 Secret | 不能直接 K8s 部署 | 统一部署阶段 |
| 商品缓存陈旧 TTL | 详情最大 30 分钟陈旧 | 下单/购物车不使用缓存；治理阶段优化 |
| 标准 Compose 商品库验证数据 | 前端只看到验证商品 | 待统一迁移后恢复完整商品目录 |

---

## 17. Git 提交记录及回滚方案

本阶段按小步提交，最终提交/标签在全部验收后创建。回滚：

- 代码：切回 `phase3-complete-2026-11-18`。
- 部署：Gateway 商品路由切回 `lb://mall-app`；停止 `product` 服务；恢复 `mall-app` 商品依赖（仅回滚构建）。
- 数据：商品库未覆盖原始数据；直接保留旧库 `mallagent` 商品表即可。若已切换，执行 `migrate-product.ps1 -Action Rollback`。
- 密钥：商品服务只使用公钥，回滚不需要迁移私钥。

禁止未经确认执行破坏性 Git/数据库操作；不自动 push。

---

## 18. Phase 5 库存服务与分布式一致性实施计划

Phase 5 只在技术负责人确认后开始。

### 18.1 目标

- 提取 `mall-inventory-service`，独立 `mall_inventory` schema/账号/Flyway。
- 库存服务拥有 `stock_sku`、`stock_flow`；商品服务不持有库存。
- 交易服务（仍在 mall-app 或拆 trade）与库存服务之间建立 Saga/TCC + 幂等 + 补偿。
- 下单、支付、取消、超时、售后退款回补的库存一致性。

### 18.2 前置改造

1. `OrderService.create` 在本地事务外预取地址、购物车、商品快照；事务内只写订单、明细、库存命令 Outbox。
2. 商品/地址 Feign 失败不进入本地事务；失败语义保持 503，不产生订单/库存。
3. 库存命令统一 `bizNo + requestId` 幂等；库存服务用唯一约束兜底。
4. 引入 Outbox（仅交易/库存链路）或明确的同步 Saga；不引入 XA/Seata。

### 18.3 库存服务

- 表：`stock_sku`、`stock_flow`；保留现有条件更新和流水锚点。
- 内部 API：lock/deduct/release/restore/findStocks；批量上限。
- 服务身份：HMAC target `mall-inventory`，调用方白名单 `mall-app`（后续 trade）。
- 数据迁移：2 表复制/校验/回滚演练；保留 SKU/流水 ID。
- 缓存：库存不作为缓存权威；查询可短 TTL。

### 18.4 交易 Saga

- 下单：本地订单 PENDING + 库存 lock 命令；库存失败 -> 订单取消/失败状态；成功 -> 订单待支付。
- 支付：支付成功 + 库存 deduct；重复支付幂等；扣减失败进入补偿/人工对账。
- 取消/超时：release；重复取消幂等。
- 售后：restore；售后单号作为 bizNo，原订单号 refBizNo。
- 每一步记录状态/命令 ID；失败重试有上限；死信/对账任务。

### 18.5 验证

- 库存服务独立启动/Schema/账号隔离。
- 并发 lock/deduct/release/restore；重复命令；乱序命令。
- 库存服务停止、超时、DB 不可用、恢复。
- 下单商品/地址/库存任一失败不产生不变量破坏。
- 已支付订单发货/收货/退款不被库存故障阻塞（异步补偿/对账）。
- 全量测试、E2E、OpenAPI 66、Compose、故障注入、迁移/回滚演练。

### 18.6 风险

- 库存是最高风险域；必须先完成 Outbox/幂等/对账设计再切换。
- 不允许把本地事务简单替换为 HTTP；必须证明失败可恢复。
- 不在 Phase 4 提前实现 Phase 5 代码。
