-- Phase 3：创建 mall_user schema。
-- 数据库账号密码由 scripts/migration/phase3/migrate-user.ps1 从 .env 注入；
-- 本 SQL 不包含真实密码。
CREATE DATABASE IF NOT EXISTS mall_user
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;
