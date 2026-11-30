-- Phase 3：将旧库 mallagent 的用户数据复制到 mall_user。
-- 使用 REPLACE + 显式列名，保留原有主键；可重复执行。
-- 执行前请确认已停止用户相关写操作并完成备份。

REPLACE INTO mall_user.sys_config
    (id, config_key, config_value, description, created_at, updated_at)
SELECT id, config_key, config_value, description, created_at, updated_at
FROM mallagent.sys_config;

REPLACE INTO mall_user.sys_user
    (id, username, password, nickname, phone, email, avatar, status, token_version,
     last_login_at, created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, username, password, nickname, phone, email, avatar, status, token_version,
       last_login_at, created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.sys_user;

REPLACE INTO mall_user.sys_role
    (id, role_code, role_name, description, status, sort,
     created_at, updated_at, created_by, updated_by, deleted, version)
SELECT id, role_code, role_name, description, status, sort,
       created_at, updated_at, created_by, updated_by, deleted, version
FROM mallagent.sys_role;

REPLACE INTO mall_user.sys_permission
    (id, parent_id, permission_code, permission_name, type, path, method, sort, status,
     created_at, updated_at, created_by, updated_by, deleted)
SELECT id, parent_id, permission_code, permission_name, type, path, method, sort, status,
       created_at, updated_at, created_by, updated_by, deleted
FROM mallagent.sys_permission;

REPLACE INTO mall_user.sys_user_role
    (id, user_id, role_id, created_at)
SELECT id, user_id, role_id, created_at
FROM mallagent.sys_user_role;

REPLACE INTO mall_user.sys_role_permission
    (id, role_id, permission_id, created_at)
SELECT id, role_id, permission_id, created_at
FROM mallagent.sys_role_permission;

REPLACE INTO mall_user.user_address
    (id, user_id, receiver_name, receiver_phone, province, city, district,
     detail_address, postal_code, is_default, created_at, updated_at,
     created_by, updated_by, deleted, version)
SELECT id, user_id, receiver_name, receiver_phone, province, city, district,
       detail_address, postal_code, is_default, created_at, updated_at,
       created_by, updated_by, deleted, version
FROM mallagent.user_address;
