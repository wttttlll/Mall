-- 阶段 1：内置角色与权限种子数据。
-- 管理员账号不在这里创建，由 AdminAccountInitializer 使用环境变量密码初始化。

INSERT INTO sys_role (id, role_code, role_name, description, status, sort)
VALUES (1, 'SUPER_ADMIN', '超级管理员', '拥有系统全部权限', 1, 1),
       (2, 'OPERATOR', '运营', '拥有基础查询权限', 1, 2),
       (3, 'CUSTOMER', '普通用户', '前台注册用户默认角色', 1, 3);

INSERT INTO sys_permission (id, parent_id, permission_code, permission_name, type, path, method, sort, status)
VALUES (1, 0, 'system:user', '用户管理', 1, '/admin/users', NULL, 1, 1),
       (2, 1, 'system:user:read', '查询用户', 3, '/api/v1/admin/users', 'GET', 1, 1),
       (3, 1, 'system:user:update', '修改用户状态', 3, '/api/v1/admin/users/*/status', 'PUT', 2, 1),
       (4, 1, 'system:user:assign-role', '分配用户角色', 3, '/api/v1/admin/users/*/roles', 'PUT', 3, 1),
       (5, 1, 'system:user:reset-password', '重置用户密码', 3, '/api/v1/admin/users/*/password', 'PUT', 4, 1),

       (6, 0, 'system:role', '角色管理', 1, '/admin/roles', NULL, 2, 1),
       (7, 6, 'system:role:read', '查询角色', 3, '/api/v1/admin/roles', 'GET', 1, 1),
       (8, 6, 'system:role:create', '创建角色', 3, '/api/v1/admin/roles', 'POST', 2, 1),
       (9, 6, 'system:role:update', '修改角色', 3, '/api/v1/admin/roles/*', 'PUT', 3, 1),
       (10, 6, 'system:role:delete', '删除角色', 3, '/api/v1/admin/roles/*', 'DELETE', 4, 1),
       (11, 6, 'system:role:assign-permission', '分配角色权限', 3, '/api/v1/admin/roles/*/permissions', 'PUT', 5, 1),

       (12, 0, 'system:permission', '权限管理', 1, '/admin/permissions', NULL, 3, 1),
       (13, 12, 'system:permission:read', '查询权限', 3, '/api/v1/admin/permissions/tree', 'GET', 1, 1);

-- 超级管理员拥有全部权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 1, id FROM sys_permission;

-- 运营默认只读
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 2, id
FROM sys_permission
WHERE permission_code IN (
    'system:user',
    'system:user:read',
    'system:role',
    'system:role:read',
    'system:permission',
    'system:permission:read'
);
INSERT INTO sys_permission (id, parent_id, permission_code, permission_name, type, path, method, sort, status)
VALUES
    (20, 0, 'product', '商品管理', 1, '/admin/product', NULL, 10, 1),

    (21, 20, 'product:category', '分类管理', 1, '/admin/product/categories', NULL, 1, 1),
    (22, 21, 'product:category:read', '查询分类', 3, '/api/v1/admin/product/categories', 'GET', 1, 1),
    (23, 21, 'product:category:create', '创建分类', 3, '/api/v1/admin/product/categories', 'POST', 2, 1),
    (24, 21, 'product:category:update', '修改分类', 3, '/api/v1/admin/product/categories/*', 'PUT', 3, 1),
    (25, 21, 'product:category:delete', '删除分类', 3, '/api/v1/admin/product/categories/*', 'DELETE', 4, 1),

    (30, 20, 'product:brand', '品牌管理', 1, '/admin/product/brands', NULL, 2, 1),
    (31, 30, 'product:brand:read', '查询品牌', 3, '/api/v1/admin/product/brands', 'GET', 1, 1),
    (32, 30, 'product:brand:create', '创建品牌', 3, '/api/v1/admin/product/brands', 'POST', 2, 1),
    (33, 30, 'product:brand:update', '修改品牌', 3, '/api/v1/admin/product/brands/*', 'PUT', 3, 1),
    (34, 30, 'product:brand:delete', '删除品牌', 3, '/api/v1/admin/product/brands/*', 'DELETE', 4, 1),

    (40, 20, 'product:spu', '商品管理', 1, '/admin/product/spus', NULL, 3, 1),
    (41, 40, 'product:spu:read', '查询商品', 3, '/api/v1/admin/product/spus', 'GET', 1, 1),
    (42, 40, 'product:spu:create', '创建商品', 3, '/api/v1/admin/product/spus', 'POST', 2, 1),
    (43, 40, 'product:spu:update', '修改商品', 3, '/api/v1/admin/product/spus/*', 'PUT', 3, 1),
    (44, 40, 'product:spu:delete', '删除商品', 3, '/api/v1/admin/product/spus/*', 'DELETE', 4, 1),
    (45, 40, 'product:spu:on-shelf', '商品上架', 3, '/api/v1/admin/product/spus/*/on-shelf', 'PUT', 5, 1),
    (46, 40, 'product:spu:off-shelf', '商品下架', 3, '/api/v1/admin/product/spus/*/off-shelf', 'PUT', 6, 1),

    (50, 40, 'product:sku', 'SKU 管理', 1, '/admin/product/skus', NULL, 1, 1),
    (51, 50, 'product:sku:read', '查询 SKU', 3, '/api/v1/admin/product/spus/*/skus', 'GET', 1, 1),
    (52, 50, 'product:sku:create', '创建 SKU', 3, '/api/v1/admin/product/spus/*/skus', 'POST', 2, 1),
    (53, 50, 'product:sku:update', '修改 SKU', 3, '/api/v1/admin/product/spus/*/skus/*', 'PUT', 3, 1),
    (54, 50, 'product:sku:delete', '删除 SKU', 3, '/api/v1/admin/product/spus/*/skus/*', 'DELETE', 4, 1),

    (60, 40, 'product:spec', '规格管理', 1, '/admin/product/specs', NULL, 2, 1),
    (61, 60, 'product:spec:read', '查询规格', 3, '/api/v1/admin/product/spus/*/specs', 'GET', 1, 1),
    (62, 60, 'product:spec:create', '创建规格', 3, '/api/v1/admin/product/spus/*/specs', 'POST', 2, 1),
    (63, 60, 'product:spec:update', '修改规格', 3, '/api/v1/admin/product/spus/*/specs/*', 'PUT', 3, 1),
    (64, 60, 'product:spec:delete', '删除规格', 3, '/api/v1/admin/product/spus/*/specs/*', 'DELETE', 4, 1);

-- 超级管理员获得全部商品权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 1, id FROM sys_permission WHERE permission_code LIKE 'product:%';

-- 运营默认只读
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 2, id
FROM sys_permission
WHERE permission_code IN (
    'product',
    'product:category',
    'product:category:read',
    'product:brand',
    'product:brand:read',
    'product:spu',
    'product:spu:read',
    'product:sku',
    'product:sku:read',
    'product:spec',
    'product:spec:read'
);
-- 阶段 2 修正：SUPER_ADMIN 补授 product 根权限。
-- 使用角色编码和权限编码定位，不依赖固定 ID。

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'product'
WHERE r.role_code = 'SUPER_ADMIN'
ON DUPLICATE KEY UPDATE role_id = role_id;
INSERT INTO sys_permission (id, parent_id, permission_code, permission_name, type, path, method, sort, status)
VALUES
    (70, 0, 'inventory', '库存管理', 1, '/admin/inventory', NULL, 20, 1),

    (71, 70, 'inventory:stock', '库存查询与调整', 1, '/admin/inventory/stocks', NULL, 1, 1),
    (72, 71, 'inventory:stock:read', '查询库存', 3, '/api/v1/admin/inventory/stocks', 'GET', 1, 1),
    (73, 71, 'inventory:stock:adjust', '调整库存', 3, '/api/v1/admin/inventory/stocks/adjust', 'POST', 2, 1),

    (74, 70, 'inventory:flow', '库存流水', 1, '/admin/inventory/flows', NULL, 2, 1),
    (75, 74, 'inventory:flow:read', '查询库存流水', 3, '/api/v1/admin/inventory/flows', 'GET', 1, 1);

-- 超级管理员获得全部库存权限，包括 inventory 根权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code LIKE 'inventory%'
WHERE r.role_code = 'SUPER_ADMIN'
ON DUPLICATE KEY UPDATE role_id = role_id;

-- 运营默认只读，不授予 inventory:stock:adjust
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'inventory',
    'inventory:stock',
    'inventory:stock:read',
    'inventory:flow',
    'inventory:flow:read'
)
WHERE r.role_code = 'OPERATOR'
ON DUPLICATE KEY UPDATE role_id = role_id;
INSERT INTO sys_permission (id, parent_id, permission_code, permission_name, type, path, method, sort, status)
VALUES
    (80, 0, 'order', '订单管理', 1, '/admin/orders', NULL, 30, 1),
    (81, 80, 'order:info', '订单管理', 1, '/admin/orders', NULL, 1, 1),
    (82, 81, 'order:info:read', '查询订单', 3, '/api/v1/admin/orders', 'GET', 1, 1),
    (83, 81, 'order:info:ship', '订单发货', 3, '/api/v1/admin/orders/*/ship', 'POST', 2, 1);

-- 超级管理员拥有订单管理全部权限
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code LIKE 'order%'
WHERE r.role_code = 'SUPER_ADMIN'
ON DUPLICATE KEY UPDATE role_id = role_id;

-- 运营默认只读，不能发货
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'order',
    'order:info',
    'order:info:read'
)
WHERE r.role_code = 'OPERATOR'
ON DUPLICATE KEY UPDATE role_id = role_id;
INSERT INTO sys_permission (id, parent_id, permission_code, permission_name, type, path, method, sort, status)
VALUES
    (90, 0, 'aftersale', '售后管理', 1, '/admin/after-sales', NULL, 40, 1),
    (91, 90, 'aftersale:order', '售后处理', 1, '/admin/after-sales', NULL, 1, 1),
    (92, 91, 'aftersale:order:read', '查询售后', 3, '/api/v1/admin/after-sales', 'GET', 1, 1),
    (93, 91, 'aftersale:order:review', '审核售后', 3, '/api/v1/admin/after-sales/*', 'POST', 2, 1),
    (94, 91, 'aftersale:order:complete', '确认退货退款', 3, '/api/v1/admin/after-sales/*/complete', 'POST', 3, 1);

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code LIKE 'aftersale%'
WHERE r.role_code = 'SUPER_ADMIN'
ON DUPLICATE KEY UPDATE role_id = role_id;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'aftersale',
    'aftersale:order',
    'aftersale:order:read'
)
WHERE r.role_code = 'OPERATOR'
ON DUPLICATE KEY UPDATE role_id = role_id;
