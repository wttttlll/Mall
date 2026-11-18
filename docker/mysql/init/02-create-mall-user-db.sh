#!/bin/bash
# Create the mall_user schema and account from environment variables.
# This runs only on a fresh MySQL data volume. Existing volumes need the
# Phase 3 migration wrapper or manual SQL.
set -e

if [ -z "$MALL_USER_DB_USER" ] || [ -z "$MALL_USER_DB_PASSWORD" ]; then
    echo "MALL_USER_DB_USER/MALL_USER_DB_PASSWORD not set; skipping mall_user schema"
    exit 0
fi

mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS mall_user
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '${MALL_USER_DB_USER}'@'%'
    IDENTIFIED BY '${MALL_USER_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON mall_user.* TO '${MALL_USER_DB_USER}'@'%';
FLUSH PRIVILEGES;
SQL
