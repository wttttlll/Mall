# Phase 5 inventory data migration wrapper (Windows).
# Prerequisite: mall-inventory-service has run Flyway on mall_inventory (tables exist).
# Usage:
#   powershell -File migrate-inventory.ps1 -Action Copy
#   powershell -File migrate-inventory.ps1 -Action Verify
#   powershell -File migrate-inventory.ps1 -Action Rollback   # maintenance window only
param(
    [ValidateSet('Copy', 'Verify', 'Rollback')]
    [string]$Action = 'Copy'
)

$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$SqlDir = $PSScriptRoot

function Read-DotEnv {
    param([string]$Path)
    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match '^\s*#' -or $line -match '^\s*$') { continue }
        if ($line -match '^\s*([^=]+)=(.*)$') {
            $values[$matches[1].Trim()] = $matches[2].Trim().Trim('"').Trim("'")
        }
    }
    return $values
}

$envValues = Read-DotEnv (Join-Path $Root '.env')
$rootPassword = $envValues['MYSQL_ROOT_PASSWORD']
$userPassword = $envValues['MALL_INVENTORY_DB_PASSWORD']
if (-not $rootPassword) { throw 'MYSQL_ROOT_PASSWORD is required in .env' }
if (-not $userPassword) { throw 'MALL_INVENTORY_DB_PASSWORD is required in .env' }

Push-Location $Root
try {
    if ($Action -eq 'Copy') {
        $bootstrap = @"
CREATE DATABASE IF NOT EXISTS mall_inventory DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'mall_inventory'@'%' IDENTIFIED BY '$userPassword';
GRANT ALL PRIVILEGES ON mall_inventory.* TO 'mall_inventory'@'%';
FLUSH PRIVILEGES;
"@
        $bootstrap | & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'mall_inventory schema/account creation failed.' }
        Get-Content -Raw (Join-Path $SqlDir '02-copy-inventory-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'inventory data copy failed.' }
        Write-Host 'Inventory data copy completed.' -ForegroundColor Green
    } elseif ($Action -eq 'Verify') {
        Get-Content -Raw (Join-Path $SqlDir '03-verify-inventory-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'inventory data verification query failed.' }
    } else {
        Get-Content -Raw (Join-Path $SqlDir '04-rollback-inventory-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'inventory data rollback failed.' }
        Write-Host 'Inventory data rollback completed.' -ForegroundColor Yellow
    }
} finally {
    Pop-Location
}
