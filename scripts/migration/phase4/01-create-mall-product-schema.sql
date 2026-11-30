-- Phase 4：创建 mall_product schema。
-- 账号密码由 migrate-product.ps1 从 .env 注入；本 SQL 不包含真实密码。
CREATE DATABASE IF NOT EXISTS mall_product
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;
