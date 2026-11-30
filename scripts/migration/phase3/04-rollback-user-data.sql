-- Phase 3：从 mall_user 反向复制用户数据到 mallagent。
-- 仅在维护窗口、确认回滚时执行；会覆盖旧库中对应用户数据。
-- 执行前停止 mall-user 写操作并备份旧库。

REPLACE INTO mallagent.sys_config
    (id, config_key, config_value, description, created_at, updated_at)
SELECT id, config_key, config_value, description, created_at, updated_at
FROM mall_user.sys_config;

REPLACE INTO mallagent.sys_user
    (id, username, password, nickname, phone, email, avatar, status, token_version,
     last_login_at, created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, username, password, nickname, phone, email, avatar, status, token_version,
       last_login_at, created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_user.sys_user;

REPLACE INTO mallagent.sys_role
    (id, role_code, role_name, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, role_code, role_name, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mall_user.sys_role;

REPLACE INTO mallagent.sys_permission
    (id, parent_id, permission_code, permission_name, type, path, method, sort, status,
     created_at, updated_at, created_by, updated_by, deleted)
SELECT id, parent_id, permission_code, permission_name, type, path, method, sort, status,
       created_at, updated_at, created_by, updated_by, deleted
FROM mall_user.sys_permission;

REPLACE INTO mallagent.sys_user_role
    (id, user_id, role_id, created_at)
SELECT id, user_id, role_id, created_at
FROM mall_user.sys_user_role;

REPLACE INTO mallagent.sys_role_permission
    (id, role_id, permission_id, created_at)
SELECT id, role_id, permission_id, created_at
FROM mall_user.sys_role_permission;

REPLACE INTO mallagent.user_address
    (id, user_id, receiver_name, receiver_phone, province, city, district,
     detail_address, postal_code, is_default, created_at, updated_at,
     created_by, updated_by, deleted, version)
SELECT id, user_id, receiver_name, receiver_phone, province, city, district,
       detail_address, postal_code, is_default, created_at, updated_at,
       created_by, updated_by, deleted, version
FROM mall_user.user_address;
