-- Phase 3：用户数据复制一致性校验。
-- 期望所有 diff 为 0，且 target_ids 与 source_ids 一致（按表分别执行）。
SELECT 'sys_config' AS table_name,
       (SELECT COUNT(*) FROM mallagent.sys_config) AS source_count,
       (SELECT COUNT(*) FROM mall_user.sys_config) AS target_count,
       (SELECT COUNT(*) FROM mallagent.sys_config) - (SELECT COUNT(*) FROM mall_user.sys_config) AS diff_count
UNION ALL
SELECT 'sys_user',
       (SELECT COUNT(*) FROM mallagent.sys_user),
       (SELECT COUNT(*) FROM mall_user.sys_user),
       (SELECT COUNT(*) FROM mallagent.sys_user) - (SELECT COUNT(*) FROM mall_user.sys_user)
UNION ALL
SELECT 'sys_role',
       (SELECT COUNT(*) FROM mallagent.sys_role),
       (SELECT COUNT(*) FROM mall_user.sys_role),
       (SELECT COUNT(*) FROM mallagent.sys_role) - (SELECT COUNT(*) FROM mall_user.sys_role)
UNION ALL
SELECT 'sys_permission',
       (SELECT COUNT(*) FROM mallagent.sys_permission),
       (SELECT COUNT(*) FROM mall_user.sys_permission),
       (SELECT COUNT(*) FROM mallagent.sys_permission) - (SELECT COUNT(*) FROM mall_user.sys_permission)
UNION ALL
SELECT 'sys_user_role',
       (SELECT COUNT(*) FROM mallagent.sys_user_role),
       (SELECT COUNT(*) FROM mall_user.sys_user_role),
       (SELECT COUNT(*) FROM mallagent.sys_user_role) - (SELECT COUNT(*) FROM mall_user.sys_user_role)
UNION ALL
SELECT 'sys_role_permission',
       (SELECT COUNT(*) FROM mallagent.sys_role_permission),
       (SELECT COUNT(*) FROM mall_user.sys_role_permission),
       (SELECT COUNT(*) FROM mallagent.sys_role_permission) - (SELECT COUNT(*) FROM mall_user.sys_role_permission)
UNION ALL
SELECT 'user_address',
       (SELECT COUNT(*) FROM mallagent.user_address),
       (SELECT COUNT(*) FROM mall_user.user_address),
       (SELECT COUNT(*) FROM mallagent.user_address) - (SELECT COUNT(*) FROM mall_user.user_address);

SELECT 'user_id_missing_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mallagent.sys_user s
LEFT JOIN mall_user.sys_user t ON t.id = s.id
WHERE t.id IS NULL;

SELECT 'user_role_orphan_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mall_user.sys_user_role ur
LEFT JOIN mall_user.sys_user u ON u.id = ur.user_id
LEFT JOIN mall_user.sys_role r ON r.id = ur.role_id
WHERE u.id IS NULL OR r.id IS NULL;

SELECT 'role_permission_orphan_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mall_user.sys_role_permission rp
LEFT JOIN mall_user.sys_role r ON r.id = rp.role_id
LEFT JOIN mall_user.sys_permission p ON p.id = rp.permission_id
WHERE r.id IS NULL OR p.id IS NULL;

SELECT 'address_orphan_in_target' AS check_name, COUNT(*) AS mismatch_count
FROM mall_user.user_address a
LEFT JOIN mall_user.sys_user u ON u.id = a.user_id
WHERE u.id IS NULL;
