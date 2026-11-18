# Phase 2 Nacos initialization wrapper (Windows).
# Requires docker compose and NACOS_ADMIN_PASSWORD/NACOS_NAMESPACE/NACOS_GROUP in .env.
$ErrorActionPreference = 'Stop'

$Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Push-Location $Root
try {
    Write-Host 'Starting Nacos ...' -ForegroundColor Cyan
    & docker compose up -d --wait nacos
    if ($LASTEXITCODE -ne 0) { throw 'Nacos startup failed.' }

    Write-Host 'Initializing Nacos admin/config (idempotent; existing password/config is not reset) ...' -ForegroundColor Cyan
    & docker compose run --rm --no-deps nacos-init
    if ($LASTEXITCODE -ne 0) { throw 'Nacos initialization failed.' }

    Write-Host 'Nacos initialization completed.' -ForegroundColor Green
} finally {
    Pop-Location
}
