#!/bin/bash
# Create the mall_product schema and account from environment variables.
# Runs only on a fresh MySQL data volume; existing volumes use migration SQL.
set -e

if [ -z "$MALL_PRODUCT_DB_USER" ] || [ -z "$MALL_PRODUCT_DB_PASSWORD" ]; then
    echo "MALL_PRODUCT_DB_USER/MALL_PRODUCT_DB_PASSWORD not set; skipping mall_product schema"
    exit 0
fi

mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS mall_product
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '${MALL_PRODUCT_DB_USER}'@'%'
    IDENTIFIED BY '${MALL_PRODUCT_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON mall_product.* TO '${MALL_PRODUCT_DB_USER}'@'%';
FLUSH PRIVILEGES;
SQL
