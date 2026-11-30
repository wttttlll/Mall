# Phase 3 user data migration wrapper (Windows).
# Prerequisite: mall-user-service has run Flyway on mall_user (tables exist).
# Usage:
#   powershell -File migrate-user.ps1 -Action Copy
#   powershell -File migrate-user.ps1 -Action Verify
#   powershell -File migrate-user.ps1 -Action Rollback   # maintenance window only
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
$userPassword = $envValues['MALL_USER_DB_PASSWORD']
if (-not $rootPassword) { throw 'MYSQL_ROOT_PASSWORD is required in .env' }
if (-not $userPassword) { throw 'MALL_USER_DB_PASSWORD is required in .env' }

Push-Location $Root
try {
    if ($Action -eq 'Copy') {
        $bootstrap = @"
CREATE DATABASE IF NOT EXISTS mall_user DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'mall_user'@'%' IDENTIFIED BY '$userPassword';
GRANT ALL PRIVILEGES ON mall_user.* TO 'mall_user'@'%';
FLUSH PRIVILEGES;
"@
        $bootstrap | & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'mall_user schema/account creation failed.' }
        Get-Content -Raw (Join-Path $SqlDir '02-copy-user-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'user data copy failed.' }
        Write-Host 'User data copy completed.' -ForegroundColor Green
    } elseif ($Action -eq 'Verify') {
        Get-Content -Raw (Join-Path $SqlDir '03-verify-user-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'user data verification query failed.' }
    } else {
        Get-Content -Raw (Join-Path $SqlDir '04-rollback-user-data.sql') |
            & docker compose exec -T -e MYSQL_PWD="$rootPassword" mysql mysql -uroot
        if ($LASTEXITCODE -ne 0) { throw 'user data rollback failed.' }
        Write-Host 'User data rollback completed.' -ForegroundColor Yellow
    }
} finally {
    Pop-Location
}
