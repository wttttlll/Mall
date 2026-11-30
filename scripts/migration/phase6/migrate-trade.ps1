# Phase 6 trade data migration wrapper (Windows).
# Prerequisite: mall-trade-service Flyway has run on mall_trade.
# Usage:
#   powershell -File migrate-trade.ps1 -Action Copy
#   powershell -File migrate-trade.ps1 -Action Verify
#   powershell -File migrate-trade.ps1 -Action Rollback   # maintenance window only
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
$userPassword = $envValues['MALL_TRADE_DB_PASSWORD']
if (-not $rootPassword) { throw 'MYSQL_ROOT_PASSWORD is required in .env' }
if (-not $userPassword) { throw 'MALL_TRADE_DB_PASSWORD is required in .env' }

Push-Location $Root
try {
    if ($Action -eq 'Copy') {
        $bootstrap = @"
CREATE DATABASE IF NOT EXISTS mall_trade DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'mall_trade'@'%' IDENTIFIED BY '$userPassword';
GRANT ALL PRIVILEGES ON mall_trade.* TO 'mall_trade'@'%';
FLUSH PRIVILEGES;
"@
        $bootstrap | & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'mall_trade schema/account creation failed.' }
        Get-Content -Raw (Join-Path $SqlDir '02-copy-trade-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'trade data copy failed.' }
        Write-Host 'User data copy completed.' -ForegroundColor Green
    } elseif ($Action -eq 'Verify') {
        Get-Content -Raw (Join-Path $SqlDir '03-verify-trade-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'trade data verification query failed.' }
    } else {
        Get-Content -Raw (Join-Path $SqlDir '04-rollback-trade-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'trade data rollback failed.' }
        Write-Host 'User data rollback completed.' -ForegroundColor Yellow
    }
} finally {
    Pop-Location
}
