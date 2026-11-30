#!/bin/bash
# Create the mall_inventory schema and account from environment variables.
set -e
if [ -z "$MALL_INVENTORY_DB_USER" ] || [ -z "$MALL_INVENTORY_DB_PASSWORD" ]; then
    echo "MALL_INVENTORY_DB_USER/MALL_INVENTORY_DB_PASSWORD not set; skipping"
    exit 0
fi
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS mall_inventory DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '${MALL_INVENTORY_DB_USER}'@'%' IDENTIFIED BY '${MALL_INVENTORY_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON mall_inventory.* TO '${MALL_INVENTORY_DB_USER}'@'%';
FLUSH PRIVILEGES;
SQL
