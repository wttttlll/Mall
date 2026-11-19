# 数据库拆分方案

> 适用范围：微服务数据库边界、schema 规划、Flyway 重组、数据迁移与回滚。
> 前置文档：[`target-architecture.md`](target-architecture.md)。
> 原则：先 schema 隔离，后实例隔离；不跨库 JOIN；不建物理外键；每个服务独立账号与迁移历史。

---

## 0. 结论摘要

1. 当前 26 张表按业务归属拆到 **7 个 schema**：`mall_user`、`mall_product`、`mall_inventory`、`mall_trade`、`mall_payment`、`mall_aftersale`、`mall_content`。
2. 拆分为**同一 MySQL 实例、不同 schema**；后续可按服务迁移到独立实例，不需要改 SQL。
3. 每个服务使用独立数据库账号，只授予本 schema 权限；从数据库层面阻止跨服务查询。
4. 现有 Flyway V1–V16 是单库迁移，**原样冻结**；每个服务建立新的 V1 基线，权限种子集中到用户服务。
5. 数据迁移采用“建 schema → 复制表 → 校验 → 短暂停写 → 增量复制 → 切换 → 观察”的可回滚流程；学习项目接受分钟级停机，不引入 CDC。
6. 不复制 `flyway_schema_history`；每个 schema 有自己的迁移历史。
7. **Phase 4 已实现**：`mall_product` schema 和专用账号已启用，商品服务 Flyway V1–V3 在空库执行通过；实际开发商品数据切换未执行，仅在隔离 schema 完成复制/校验/回滚演练。

---

## 1. 拆分原则

| 原则 | 说明 |
| --- | --- |
| 一个表只有一个写入方 | 其他服务只能通过 API 读取，不直接查表 |
| 一个 schema 一个服务 | 服务账号只授权本 schema |
| 逻辑外键，无物理外键 | 保持现状；跨服务一致性由应用层/对账保证 |
| 业务唯一约束随表迁移 | 唯一索引、CHECK、生成列必须原样保留 |
| 快照优先 | 跨服务展示使用快照（订单明细、评价商品信息），不实时联查 |
| 迁移可回滚 | 旧库在验收前保持只读可用；切换失败可回退 |
| 不在迁移中改业务语义 | 数据复制只搬数据；字段新增/状态扩展用新迁移 |

---

## 2. Schema 与表归属

### 2.1 总览

| schema | 服务 | 表 | 表数 |
| --- | --- | --- | --- |
| `mall_user` | mall-user | `sys_config`、`sys_user`、`sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission`、`user_address` | 7 |
| `mall_product` | mall-product | `product_category`、`product_brand`、`product_spu`、`product_spu_image`、`product_spec`、`product_spec_value`、`product_sku`、`product_sku_spec` | 8 |
| `mall_inventory` | mall-inventory | `stock_sku`、`stock_flow`、`inventory_operation`、`inventory_inbox` | 4 |
| `mall_trade` | mall-trade | `cart_item`、`cart_idempotency`、`order_info`、`order_item` | 4 |
| `mall_payment` | mall-payment | `payment_order`、`payment_refund` | 2 |
| `mall_aftersale` | mall-aftersale | `after_sale_order` | 1 |
| `mall_content` | mall-content | `user_favorite`、`product_review` | 2 |
| **合计** | | | **26** |

### 2.2 表清单与关键约束

#### `mall_user`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `sys_config` | 主键 | V1 |
| `sys_user` | `UNIQUE(username)`、`UNIQUE(phone)`、`UNIQUE(email)`、`KEY(status)` | V2 |
| `sys_role` | `UNIQUE(role_code)`、`KEY(status)` | V2 |
| `sys_permission` | `UNIQUE(permission_code)`、`KEY(parent_id)`、`KEY(status)` | V2 |
| `sys_user_role` | `UNIQUE(user_id, role_id)`、`KEY(role_id)` | V2 |
| `sys_role_permission` | `UNIQUE(role_id, permission_id)`、`KEY(permission_id)` | V2 |
| `user_address` | `KEY(user_id)`、`KEY(user_id, is_default)` | V2 |

#### `mall_inventory`（Phase 5 已启用）

实际表：`stock_sku`、`stock_flow`、`inventory_operation`、`inventory_inbox`。独立账号只授权 `mall_inventory`；锁定库存关系通过 ORDER_LOCK 流水重建 operation，迁移演练通过。

#### `mall_product`（Phase 4 已启用）

Phase 4 实际表数 **8 张**；Flyway V1（表/索引）、V2（SKU 唯一索引）、V3（逻辑删除生成列）。商品服务运行账号只能访问 `mall_product`；`mallagent` 运行账号访问商品表实测 1142。迁移脚本在 `scripts/migration/phase4/`，隔离演练 64 SPU/SKU 行数、价格精度、孤儿检查均通过。


| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `product_category` | `UNIQUE(parent_id, active_name)`（生成列）、`KEY(parent_id)`、`KEY(status)` | V4 + V9 |
| `product_brand` | `UNIQUE(active_name)`（生成列）、`KEY(status)` | V4 + V9 |
| `product_spu` | `KEY(category_id)`、`KEY(brand_id)`、`KEY(status, deleted, sort)` | V4 |
| `product_spu_image` | `KEY(spu_id)` | V4 |
| `product_spec` | `UNIQUE(spu_id, active_name)`（生成列）、`KEY(spu_id)` | V4 + V9 |
| `product_spec_value` | `UNIQUE(spec_id, active_value)`（生成列）、`KEY(spec_id)` | V4 + V9 |
| `product_sku` | `UNIQUE(active_sku_code)`、`UNIQUE(spu_id, active_spec_signature)`、`KEY(spu_id)`、`KEY(status)` | V4 + V6 + V9 |
| `product_sku_spec` | `UNIQUE(sku_id, spec_id)`、`KEY(spec_value_id)` | V4 |

> 商品表的 `active_*` 生成列是逻辑删除 + 唯一索引的关键，复制时必须保留列定义与生成表达式，不能先建普通列再补。

#### `mall_inventory`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `stock_sku` | `UNIQUE(sku_id)`、`CHECK(available_stock >= 0)`、`CHECK(locked_stock >= 0)` | V10 |
| `stock_flow` | `UNIQUE(biz_type, biz_no, sku_id)`、`UNIQUE(admin_biz_no)`（生成列）、`KEY(ref_biz_no, sku_id, biz_type)`、`KEY(sku_id, created_at)`、`KEY(biz_no)`、`CHECK(quantity > 0)` | V10 |

#### `mall_trade`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `cart_item` | `UNIQUE(user_id, sku_id)`、`KEY(user_id, created_at)` | V7 |
| `cart_idempotency` | `UNIQUE(user_id, idempotency_key)`、`KEY(created_at)` | V7 |
| `order_info` | `UNIQUE(order_no)`、`UNIQUE(user_id, idempotency_key)`、`KEY(user_id, id)`、`KEY(user_id, status)`、`KEY(status, created_at)`、`KEY(status, id)`、状态 CHECK | V12 + V13 + V14 |
| `order_item` | `UNIQUE(order_id, sku_id)`、`KEY(order_id)`、`KEY(sku_id)`、数量/金额 CHECK | V12 |

> 拆分后新增 `stock_state`、`pay_state`、`pay_deadline` 等列时，必须新增迁移（V17+），不要修改 V12–V14。

#### `mall_payment`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `payment_order` | `UNIQUE(payment_no)`、`UNIQUE(order_no)`、`KEY(user_id)`、金额/状态 CHECK | V12 |
| `payment_refund` | `UNIQUE(refund_no)`、`UNIQUE(after_sale_no)`、`UNIQUE(order_no)`、`KEY(user_id)`、金额/状态 CHECK | V16 |

#### `mall_aftersale`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `after_sale_order` | `UNIQUE(after_sale_no)`、`UNIQUE(active_order_no)`（生成列）、`KEY(user_id, id)`、`KEY(status, id)`、`KEY(order_no)`、状态 CHECK | V16 |

#### `mall_content`

| 表 | 关键约束 | 迁移来源 |
| --- | --- | --- |
| `user_favorite` | `UNIQUE(user_id, spu_id)`、`KEY(user_id, id)`、`KEY(spu_id)` | V15 |
| `product_review` | `UNIQUE(order_item_id)`、`KEY(spu_id, id)`、`KEY(user_id, id)`、`KEY(user_id, order_no)`、评分 CHECK 1–5 | V15 |

---

## 3. 逻辑引用与跨库一致性

拆分后不允许跨 schema JOIN。以下引用只作为**逻辑外键**，由应用层保证：

| 引用 | 写入方 | 读取方 | 一致性手段 |
| --- | --- | --- | --- |
| `cart_item.user_id → sys_user.id` | trade | trade | 用户 ID 来自 Token，创建时存在性由用户服务保证 |
| `cart_item.sku_id → product_sku.id` | trade | trade | 加购时通过商品 Feign 校验 |
| `order_info.user_id → sys_user.id` | trade | trade | Token 身份 |
| `order_item.sku_id/spu_id → product_*` | trade | trade/内容 | 下单时商品 Feign 快照 |
| `stock_sku.sku_id → product_sku.id` | inventory | inventory | 管理端调整/下单前商品校验 |
| `stock_flow.biz_no → order_no` | inventory | inventory/trade | 订单号由交易服务生成并传入；对账任务校验 |
| `payment_order.order_no → order_no` | payment | payment/trade | 支付前订单 Feign 校验 |
| `payment_refund.after_sale_no/order_no` | payment | payment/aftersale | 售后单号幂等键 |
| `after_sale_order.order_no → order_no` | aftersale | aftersale | 售后申请时订单 Feign 校验 |
| `user_favorite.spu_id → product_spu.id` | content | content | 收藏时商品 Feign 校验 |
| `product_review.order_item_id → order_item.id` | content | content | 评价时订单 Feign 校验 |
| `product_review.spu_id/sku_id → product_*` | content | content | 订单明细快照 |

**对账建议**：

- `stock_flow` 的 `biz_no` 必须能在 `mall_trade.order_info.order_no` 找到（`ORDER_*` 类型）；售后回补的 `ref_biz_no` 必须是已扣减订单。
- `payment_order.order_no` 必须能在交易服务找到；`payment_refund.order_no` 必须有对应成功支付。
- `product_review.order_item_id` 必须能在交易服务找到已完成订单明细。
- 对账任务只读查询各服务内部 API/只读库账号，不跨 schema JOIN。

---

## 4. 每服务数据库账号

同实例多 schema 时，必须用账号隔离防止“图省事跨库查”：

```sql
CREATE DATABASE mall_user      DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_product   DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_inventory DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_trade     DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_payment   DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_aftersale DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE mall_content   DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER 'mall_user'@'%'      IDENTIFIED BY '<secret>';
GRANT ALL PRIVILEGES ON mall_user.*      TO 'mall_user'@'%';
-- 其余服务同理，只授权本 schema
```

约束：

- 服务账号不允许 `SELECT` 其他 schema。
- 迁移账号与运行账号分离（可选）：Flyway 账号有 DDL 权限，运行账号只有 DML。
- 生产环境密码通过 Secret/环境变量注入，不写入仓库。
- 测试环境使用独立 schema 后缀（如 `mall_user_test`）或独立 MySQL 实例。

Phase 3 实测隔离：

```text
mall_user  -> mallagent.sys_user  : ERROR 1142
mallagent  -> mall_user.sys_user  : ERROR 1142
mall_user  -> mall_user.sys_user  : OK
```

- `mall_user` schema 实际包含 7 张用户表 + `auth_version_sync`。
- 用户主键、密码哈希、角色/权限/地址 ID 在迁移脚本中显式保留。
- 旧库 `mallagent` 用户表暂不删除，作为回滚输入；`mall-app` 运行代码不再访问。

---

## 5. Flyway 重组

### 5.1 现状问题

现有 V1–V16 是**单库迁移**：

- V3/V5/V8/V11/V14/V16 向 `sys_permission/sys_role_permission` 写权限种子；
- 这些表在拆分后属于 `mall_user`；
- 如果直接在各服务 schema 执行 V1–V16，会因为缺少其他模块表而失败。

### 5.2 处理策略

1. **冻结 legacy 迁移**：`src/main/resources/db/migration` 下的 V1–V16 不再修改，作为单体回滚基线保留。
2. **每服务新建迁移目录**：

```text
mall-user/src/main/resources/db/migration/
  V1__baseline_user.sql
  V2__seed_roles_permissions.sql
mall-product/src/main/resources/db/migration/
  V1__baseline_product.sql
mall-inventory/src/main/resources/db/migration/
  V1__baseline_inventory.sql
mall-trade/src/main/resources/db/migration/
  V1__baseline_cart.sql
  V2__baseline_order.sql        # 包含 Phase 5 在单体库新增的 Saga 字段
  # 若 trade 先于库存拆分，则用 V3__add_order_saga_columns.sql
mall-payment/src/main/resources/db/migration/
  V1__baseline_payment.sql
mall-aftersale/src/main/resources/db/migration/
  V1__baseline_aftersale.sql
  V2__add_aftersale_saga_columns.sql
mall-content/src/main/resources/db/migration/
  V1__baseline_content.sql
```

3. **基线内容**：只包含本 schema 的表、索引、CHECK、生成列；字段定义与 legacy 保持一致（复制前核对）。
4. **权限种子集中**：把 V3/V5/V8/V11/V14/V16 中所有 `sys_permission/sys_role_permission` 插入合并到 `mall-user` 的 `V2__seed_roles_permissions.sql`；商品/库存/订单/售后服务不再写权限表。
5. **新增字段**：订单 Saga 字段、售后 Saga 字段、支付状态扩展等，用新版本迁移，不改基线（基线创建后也视为已执行）。
6. **演示数据拆分**：`scripts/demo-data.sql` 拆成 product/inventory 两段（或按服务分别执行），不再直接写单库。
7. **测试库**：每个服务测试 schema 独立执行本服务迁移；跨服务 E2E 使用完整 schema 集。

### 5.3 权限种子迁移细节

| 来源 | 权限码 | 目标 |
| --- | --- | --- |
| V3 | `system:*`、`product` 根（部分） | `mall_user.V2` |
| V5 | `product:*` | `mall_user.V2` |
| V8 | SUPER_ADMIN 的 `product` 根授权 | `mall_user.V2` |
| V11 | `inventory:*` | `mall_user.V2` |
| V14 | `order:*` | `mall_user.V2` |
| V16 | `aftersale:*` | `mall_user.V2` |

注意：

- 权限 ID 必须保持稳定，避免与已有角色授权错位。
- `ON DUPLICATE KEY UPDATE` 的幂等写法保留。
- 权限码字符串在各服务中作为常量/注解值使用，不依赖用户库。
- 后续新增权限时，由对应服务在 `mall_user` 提交迁移；这是有意为之的集中治理，避免多服务同时写权限表。

### 5.4 Flyway 执行方式

- 开发/Compose：服务启动时执行（`spring.flyway.enabled=true`），每个服务只指向自己的 schema。
- K8s：每服务一个 Flyway Job，后端 initContainer 等待 `flyway_schema_history` 最新版本；避免多副本并发迁移。
- 迁移失败：服务不启动；保留失败记录，人工修复后重跑。

---

## 6. 数据迁移流程

### 6.1 总原则

- 同一 MySQL 实例内跨 schema 复制可用 `INSERT ... SELECT`，速度快、无需导出文件。
- 学习项目接受**分钟级维护窗口**；不引入 Debezium/CDC。
- 每次只迁一个服务，迁完验证再进入下一个。
- 旧库在全部验收前保持只读可用。

### 6.2 单服务迁移步骤

以 `mall-product` 为例：

```text
1. 备份
   mysqldump --single-transaction mallagent product_* > backup_product_YYYYMMDD.sql

2. 创建 schema/账号
   CREATE DATABASE mall_product ...;
   CREATE USER 'mall_product'@'%' ...;
   GRANT ALL ON mall_product.* TO 'mall_product'@'%';

3. 执行目标服务 Flyway 基线
   启动 mall-product（flyway enabled）或运行 Flyway CLI

4. 复制数据（同一实例；显式列名，禁止 SELECT *）
   INSERT INTO mall_product.product_category (<columns>)
   SELECT <columns> FROM mallagent.product_category;
   -- 其余 7 张表同理，按表复制；不复制生成列，由目标库计算

5. 重置自增
   ALTER TABLE mall_product.product_category AUTO_INCREMENT = <max_id+1>;
   -- 其余表同理

6. 校验
   - 行数一致
   - MAX(id) 一致
   - 关键金额/库存汇总一致
   - 唯一索引/CHECK/生成列存在
   - 抽样查询业务字段一致

7. 短暂停写
   - 将单体对应写接口置为只读（配置开关/网关拦截）
   - 重新执行一次增量复制（按 updated_at/id 补齐）

8. 切换
   - 启动新服务
   - 网关路由切到新服务
   - 单体对应模块改用 Feign 适配器（如果单体仍在运行）

9. 验证
   - 公开 API 契约
   - 前端页面
   - 关键业务链路

10. 解除只读
```

### 6.3 增量复制策略

- 表有 `updated_at`：`WHERE updated_at > :last_sync_at`。
- 表只有 `created_at`（如 `stock_flow`、`payment_refund`）：按 `id > :last_max_id`。
- 无时间字段的表（关联表）：全量重刷或按主键范围。
- 复制必须在停写窗口内完成最后一次，避免边写边迁。

### 6.4 校验 SQL 模板

```sql
-- 行数
SELECT 'product_spu' AS t, COUNT(*) AS c FROM mallagent.product_spu
UNION ALL
SELECT 'product_spu', COUNT(*) FROM mall_product.product_spu;

-- 主键最大值
SELECT MAX(id) FROM mallagent.product_spu;
SELECT MAX(id) FROM mall_product.product_spu;

-- 金额/库存汇总
SELECT SUM(available_stock), SUM(locked_stock) FROM mallagent.stock_sku;
SELECT SUM(available_stock), SUM(locked_stock) FROM mall_inventory.stock_sku;

-- 唯一约束是否保留
SHOW INDEX FROM mall_product.product_sku;
SHOW CREATE TABLE mall_product.product_sku;
```

建议把校验写成 `scripts/verify-split-<service>.sql`，输出固定格式，便于验收留档。

### 6.5 数据迁移顺序

| 顺序 | 服务 | 表 | 前置条件 |
| --- | --- | --- | --- |
| 1 | product | 8 张 `product_*` | 无 |
| 2 | user | 7 张 `sys_*` + `user_address` | 权限种子已集中 |
| 3 | inventory | `stock_sku`、`stock_flow` | product 已切换 |
| 4 | trade | `cart_item`、`cart_idempotency`、`order_info`、`order_item` | user/product/inventory 已切换 |
| 5 | payment | `payment_order`、`payment_refund` | trade/inventory 已切换 |
| 6 | aftersale | `after_sale_order` | trade/payment/inventory 已切换 |
| 7 | content | `user_favorite`、`product_review` | trade/product/user 已切换 |

> 依赖顺序与服务拆分顺序一致；不是数据库层面的强制顺序（无外键），而是业务可用性的顺序。

---

## 7. 新增表设计（Saga/Outbox）

拆分后需要新增少量基础设施表。它们属于各自服务，不共享。

### 7.1 订单 Saga 字段（`mall_trade.order_info`）

```sql
ALTER TABLE order_info
    ADD COLUMN stock_state VARCHAR(32) NOT NULL DEFAULT 'NONE'
        COMMENT 'NONE/RESERVING/RESERVED/DEDUCTED/RELEASING/RELEASED/FAILED',
    ADD COLUMN pay_state VARCHAR(32) NOT NULL DEFAULT 'NONE'
        COMMENT 'NONE/PAYING/PAID/FAILED/CLOSED',
    ADD COLUMN pay_deadline DATETIME(3) NULL
        COMMENT '支付截止时间，创建订单时固化',
    ADD COLUMN last_error VARCHAR(512) NULL,
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0,
    ADD KEY idx_order_info_pay_deadline (status, pay_state, pay_deadline),
    ADD KEY idx_order_info_stock_state (stock_state, updated_at);
```

说明：

- `status` 仍是用户可见生命周期；`stock_state`/`pay_state` 是内部 Saga 状态，不直接返回前端（或只在管理端返回）。
- `pay_deadline` 固化后，支付服务/超时任务不再依赖各自的配置计算，避免配置不一致。
- `retry_count`/`last_error` 用于重试与排障。

### 7.2 支付 Saga 字段（`mall_payment.payment_order`）

```sql
ALTER TABLE payment_order
    MODIFY COLUMN status VARCHAR(32) NOT NULL COMMENT 'PENDING/SUCCESS/FAILED/CLOSED',
    ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3),
    ADD COLUMN fail_reason VARCHAR(512) NULL,
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0,
    DROP CHECK chk_payment_status,
    ADD CONSTRAINT chk_payment_status
        CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED', 'CLOSED'));
```

注意：现有 `paid_at` 为 `NOT NULL`；引入 `PENDING` 后需改为可空，或新增 `succeeded_at`。建议新增迁移显式处理，避免破坏历史数据。

### 7.3 售后 Saga 字段（`mall_aftersale.after_sale_order`）

```sql
ALTER TABLE after_sale_order
    MODIFY COLUMN status VARCHAR(32) NOT NULL
        COMMENT 'APPLIED/APPROVED/REJECTED/COMPLETING/COMPLETED/FAILED',
    ADD COLUMN refund_state VARCHAR(32) NOT NULL DEFAULT 'NONE'
        COMMENT 'NONE/PENDING/SUCCESS/FAILED',
    ADD COLUMN restore_state VARCHAR(32) NOT NULL DEFAULT 'NONE'
        COMMENT 'NONE/PENDING/SUCCESS/FAILED',
    ADD COLUMN last_error VARCHAR(512) NULL,
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0,
    DROP CHECK chk_after_sale_status,
    ADD CONSTRAINT chk_after_sale_status
        CHECK (status IN ('APPLIED', 'APPROVED', 'REJECTED', 'COMPLETING', 'COMPLETED', 'FAILED'));
```

`active_order_no` 生成列需要扩展 `COMPLETING`，并把 `FAILED` 也视为占用订单（避免退款已成功但回补失败时用户再次申请，造成重复退款/重复回补）：

```sql
ALTER TABLE after_sale_order
    DROP COLUMN active_order_no,
    ADD COLUMN active_order_no VARCHAR(64)
        GENERATED ALWAYS AS (
            IF(status IN ('APPLIED', 'APPROVED', 'COMPLETING', 'COMPLETED', 'FAILED'), order_no, NULL)
        ) STORED,
    ADD UNIQUE KEY uk_after_sale_active_order (active_order_no);
```

只有 `REJECTED` 释放 `active_order_no`，允许用户重新申请。

> 生成列修改需要重建索引；在空表/低峰期执行。若 MySQL 版本限制，改为新增列 + 回填 + 切换索引。

### 7.4 Outbox（每个需要发事件的服务）

```sql
CREATE TABLE outbox_event
(
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       VARCHAR(64)  NOT NULL,
    aggregate_type VARCHAR(64)  NOT NULL,
    aggregate_id   VARCHAR(64)  NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    payload        JSON         NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'NEW' COMMENT 'NEW/SENT/FAILED',
    retry_count    INT          NOT NULL DEFAULT 0,
    next_retry_at  DATETIME(3)  NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    sent_at        DATETIME(3)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_event_id (event_id),
    KEY idx_outbox_status_retry (status, next_retry_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
```

### 7.5 消费幂等表（每个消费方）

```sql
CREATE TABLE consumed_event
(
    event_id     VARCHAR(64) NOT NULL,
    consumer     VARCHAR(64) NOT NULL,
    consumed_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (event_id, consumer)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
```

### 7.6 认证版本同步表（Phase 3 已实现，`mall_user`）

用于 DB `token_version` 已递增但 Redis 写失败时的重试。Phase 3 选择独立表 `auth_version_sync`，未复用 `outbox_event`。

```sql
CREATE TABLE auth_version_sync
(
    user_id        BIGINT      NOT NULL,
    target_version INT         NOT NULL,
    status         VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SYNCED/FAILED',
    retry_count    INT         NOT NULL DEFAULT 0,
    next_retry_at  DATETIME(3) NULL,
    last_error     VARCHAR(512) NULL,
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
```

规则：

- DB `sys_user.token_version` 是权威；Redis `mallagent:auth:user:ver:{userId}` 是缓存，TTL 10 分钟。
- 业务事务内**先删除** Redis 版本 Key；删除失败立即抛异常回滚，避免旧缓存覆盖新版本。
- 版本递增后注册 `afterCommit` 回调写新版本；失败写 `auth_version_sync`（PENDING）。
- 调度器每 30 秒重试；成功删除记录，失败 `markFailed` 退避。
- Gateway/业务服务缓存未命中时调用用户服务内省，避免 Redis 丢数据导致误放行。
- 高敏感接口可强制内省，不接受缓存陈旧。
- Phase 3 实际表结构：`V3__create_auth_version_sync.sql`；`status` 主要使用 `PENDING`，成功后删除。

### 7.7 对账任务表（可选）

```sql
CREATE TABLE reconcile_task
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    task_type   VARCHAR(64)  NOT NULL,
    biz_key     VARCHAR(64)  NOT NULL,
    status      VARCHAR(16)  NOT NULL,
    detail      JSON         NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_reconcile (task_type, biz_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
```

---

## 8. 索引与约束保留清单

拆库时最容易出错的是“表建出来了，但约束/生成列/索引丢了”。验收必须逐项核对：

- [ ] 所有 `UNIQUE KEY` 名称与列顺序一致。
- [ ] 所有生成列（`active_name`、`active_value`、`active_sku_code`、`active_spec_signature`、`admin_biz_no`、`active_order_no`）表达式一致。
- [ ] 所有 `CHECK` 约束存在，且状态枚举包含新增状态。
- [ ] 所有金额列 `DECIMAL(18,2)`，时间列 `DATETIME(3)`。
- [ ] 字符集 `utf8mb4`、排序规则 `utf8mb4_0900_ai_ci`。
- [ ] `AUTO_INCREMENT` 已重置到旧库最大值之后。
- [ ] 逻辑删除字段与唯一索引的配合关系未被破坏。

---

## 9. 测试数据库

### 9.1 现状

- `mallagent_test` 单库，Flyway 全量迁移。
- Redis database 1。
- 测试基类直接连接 MySQL。

### 9.2 目标

| 用途 | schema |
| --- | --- |
| 服务单元/集成测试 | `mall_<service>_test` |
| 跨服务 E2E | `mall_<service>_e2e`（全套 7 个） |
| 本地开发 | `mall_<service>` |
| 迁移演练 | `mall_<service>_rehearsal`（可选） |

规则：

- 每个服务测试只迁移自己的 schema。
- 跨服务测试通过 HTTP/内部 API 准备数据，不直接跨 schema 写。
- Redis 仍用 database 1；测试间清理 Key 前缀。
- 测试数据用唯一后缀隔离（现有 `uniqueUsername`/`uniqueSuffix` 模式保留）。

---

## 10. 演示数据

现有 `scripts/demo-data.sql` 同时写商品、库存、分类、SKU、库存流水，并清理 Redis 分类缓存。拆分后：

| 数据 | 目标服务 | 脚本 |
| --- | --- | --- |
| 分类/品牌/SPU/SKU/规格/图片 | product | `scripts/demo/product-demo.sql` |
| `stock_sku` + `ADMIN_ADJUST` 流水 | inventory | `scripts/demo/inventory-demo.sql` |
| 管理员账号 | user | 用户服务启动时 `AdminAccountInitializer`（不变） |
| 演示用户/地址/订单/评价 | 可选 | 各服务 E2E 脚本或 API 调用 |

要求：

- 固定 SKU 编码作为幂等锚点，重复执行不重复创建。
- 商品与库存脚本分开执行；库存脚本依赖商品 ID/SKU ID，必须按顺序。
- `scripts/load-demo-data.ps1` 改为按服务执行两段 SQL（或调用商品/库存管理 API），不再假设单库 `mallagent`。
- 缓存清理由商品服务提供管理端点或脚本直接操作 Redis（仅本地）。
- 不把演示数据写入 Flyway。

---

## 11. 回滚方案

### 11.1 单服务回滚

| 阶段 | 回滚动作 | 数据风险 |
| --- | --- | --- |
| 建 schema/复制数据，未切换 | 删除目标 schema | 无 |
| 已切换读、未切换写 | 网关路由切回单体 | 无（旧库仍最新） |
| 已切换写、观察期内 | 停新服务写 → 反向复制增量 → 网关切回单体 | 需反向复制新服务产生的数据 |
| 观察期后 | 以备份恢复旧库或接受新库为准 | 需明确决策 |

### 11.2 反向复制

如果新服务已经写入了数据，回滚到单体前必须把新库数据同步回旧库：

```sql
-- 以 product_spu 为例；显式列名，不复制生成列
REPLACE INTO mallagent.product_spu (<columns>)
SELECT <columns> FROM mall_product.product_spu
WHERE updated_at > :cutover_time;
```

注意：

- 自增 ID 冲突：新服务可能生成新 ID；`REPLACE` 会覆盖同 ID 行，需先校验。
- 逻辑删除/生成列：复制时只复制基列，生成列由数据库计算。
- 订单/支付/库存等有状态数据，回滚窗口越短越安全；建议每个服务观察期不超过 1 天。

### 11.3 全量回滚

- 保留改造前的 Git tag + 旧 JAR/镜像 + 旧库备份。
- 所有服务回滚到单体镜像，网关路由全部指向 `mall-monolith`。
- 旧库恢复为可写。
- 这是最后手段；优先单服务回滚。

---

## 12. 风险与缓解

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 生成列/唯一索引复制遗漏 | 业务唯一性失效、重复数据 | 用 `SHOW CREATE TABLE` 逐表 diff；验收脚本 |
| 权限种子遗漏 | 管理端 403 | 权限目录清单 + 角色授权回归测试 |
| 自增 ID 未重置 | 主键冲突 | 复制后 `ALTER TABLE AUTO_INCREMENT` |
| 跨库查询偷偷出现 | 服务边界失效 | 独立数据库账号 + Code Review + SQL 审计 |
| 停写窗口过长 | 演示/验收中断 | 先演练；同实例复制很快；分服务小步切换 |
| 回滚反向复制冲突 | 数据覆盖/丢失 | 观察期短；切换前备份；回滚脚本演练 |
| 测试库未隔离 | 测试互相污染 | 每服务独立 test schema；E2E 独立库 |
| 新状态字段破坏旧前端 | 页面显示异常 | 公开响应不暴露内部状态；前端映射保持 |
| Nacos/中间件资源不足 | 本地启动失败 | Compose profiles；按需启动 |

---

## 13. 验收清单（数据库部分）

- [ ] 7 个 schema 均可在空库执行本服务 Flyway 基线。
- [ ] 26 张表全部迁移，表数量/行数/主键最大值一致。
- [ ] 所有唯一索引、CHECK、生成列、索引与旧库一致。
- [ ] 每个服务账号只能访问本 schema（用错误账号验证被拒绝）。
- [ ] 权限种子完整，SUPER_ADMIN/OPERATOR 授权与旧库一致。
- [ ] 商品/库存演示数据可重复执行。
- [ ] 订单/支付/售后 Saga 新字段迁移可回滚（备份 + 反向 SQL）。
- [ ] 测试库按服务隔离，E2E 使用独立 schema 集。
- [ ] 旧库在全部验收前保持只读可用。
- [ ] 数据迁移脚本、校验脚本、回滚脚本已入库并演练过一次。

## Phase 6：mall_trade

`mall_trade` schema/账号已启用：`cart_item`、`cart_idempotency`、`order_info`、`order_item`、`order_creation_intent`、`outbox_event`。支付单仍在 `mallagent`。迁移脚本 `scripts/migration/phase6/`，隔离演练/回滚通过；实际数据未切换。
