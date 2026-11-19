param(
    [switch]$SkipDependencies
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$RunDir = Join-Path $Root '.run'
New-Item -ItemType Directory -Force -Path $RunDir | Out-Null

function Get-PortOwner {
    param([int]$Port)
    $conn = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $conn) { return $null }
    $process = Get-CimInstance Win32_Process -Filter "ProcessId = $($conn.OwningProcess)" -ErrorAction SilentlyContinue
    return [pscustomobject]@{
        Port        = $Port
        ProcessId   = $conn.OwningProcess
        Name        = if ($process) { $process.Name } else { 'unknown' }
        CommandLine = if ($process) { [string]$process.CommandLine } else { '' }
    }
}

function Test-MallAgentOwner {
    param($Owner)
    if (-not $Owner) { return $false }
    $escapedRoot = [regex]::Escape($Root)
    return ($Owner.CommandLine -match $escapedRoot) -or
        ($Owner.CommandLine -match 'mall-app-0\.0\.1-SNAPSHOT\.jar') -or
        ($Owner.CommandLine -match 'mall-user-service-0\.0\.1-SNAPSHOT\.jar') -or
        ($Owner.CommandLine -match 'mall-product-service-0\.0\.1-SNAPSHOT\.jar') -or
        ($Owner.CommandLine -match 'mall-gateway-0\.0\.1-SNAPSHOT\.jar')
}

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

function Get-EnvValue {
    param($Values, [string]$Name, [string]$Default)
    if ($Values.ContainsKey($Name) -and $Values[$Name]) { return $Values[$Name] }
    return $Default
}

function Get-InternalPairs {
    param($Values, [string[]]$Pairs)
    $parts = foreach ($pair in $Pairs) {
        $key = $pair.Split('|')[0]
        $envName = $pair.Split('|')[1]
        $value = Get-EnvValue $Values $envName ''
        if (-not $value) { throw "Missing $envName in .env" }
        "$key=$value"
    }
    return ($parts -join ',')
}

function Wait-HttpOk {
    param([string]$Url, [int]$Seconds, [string]$Label)
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 3
            if ($response.StatusCode -ge 200 -and $response.StatusCode -lt 500) { return }
        } catch {
            # still starting
        }
        Start-Sleep -Seconds 2
    }
    throw "$Label did not become ready within $Seconds seconds; see .run logs."
}

$envFile = Join-Path $Root '.env'
if (-not (Test-Path -LiteralPath $envFile)) {
    throw "Missing .env; copy .env.example to .env and fill Nacos/Mysql/Redis/RabbitMQ secrets."
}
$envValues = Read-DotEnv -Path $envFile

$backendPort = [int](Get-EnvValue $envValues 'BACKEND_PORT' '18080')
$backendManagementPort = [int](Get-EnvValue $envValues 'MANAGEMENT_PORT' '18081')
$userPort = [int](Get-EnvValue $envValues 'USER_PORT' '18082')
$userManagementPort = [int](Get-EnvValue $envValues 'USER_MANAGEMENT_PORT' '18083')
$productPort = [int](Get-EnvValue $envValues 'PRODUCT_PORT' '18085')
$productManagementPort = [int](Get-EnvValue $envValues 'PRODUCT_MANAGEMENT_PORT' '18086')
$inventoryPort = [int](Get-EnvValue $envValues 'INVENTORY_PORT' '18087')
$inventoryManagementPort = [int](Get-EnvValue $envValues 'INVENTORY_MANAGEMENT_PORT' '18088')
$tradePort = [int](Get-EnvValue $envValues 'TRADE_PORT' '18089')
$tradeManagementPort = [int](Get-EnvValue $envValues 'TRADE_MANAGEMENT_PORT' '18090')
$gatewayPort = [int](Get-EnvValue $envValues 'GATEWAY_PORT' '8080')
$gatewayManagementPort = [int](Get-EnvValue $envValues 'GATEWAY_MANAGEMENT_PORT' '18084')

$gatewayOwner = Get-PortOwner $gatewayPort
if ($gatewayOwner -and -not (Test-MallAgentOwner $gatewayOwner)) {
    throw "Port $gatewayPort is occupied by $($gatewayOwner.Name) (PID $($gatewayOwner.ProcessId))."
}
$backendOwner = Get-PortOwner $backendPort
if ($backendOwner -and -not (Test-MallAgentOwner $backendOwner)) {
    throw "Port $backendPort is occupied by $($backendOwner.Name) (PID $($backendOwner.ProcessId))."
}
$userOwner = Get-PortOwner $userPort
if ($userOwner -and -not (Test-MallAgentOwner $userOwner)) {
    throw "Port $userPort is occupied by $($userOwner.Name) (PID $($userOwner.ProcessId))."
}
$productOwner = Get-PortOwner $productPort
if ($productOwner -and -not (Test-MallAgentOwner $productOwner)) {
    throw "Port $productPort is occupied by $($productOwner.Name) (PID $($productOwner.ProcessId))."
}
$inventoryOwner = Get-PortOwner $inventoryPort
if ($inventoryOwner -and -not (Test-MallAgentOwner $inventoryOwner)) {
    throw "Port $inventoryPort is occupied by $($inventoryOwner.Name) (PID $($inventoryOwner.ProcessId))."
}
$tradeOwner = Get-PortOwner $tradePort
if ($tradeOwner -and -not (Test-MallAgentOwner $tradeOwner)) {
    throw "Port $tradePort is occupied by $($tradeOwner.Name) (PID $($tradeOwner.ProcessId))."
}
if ($gatewayOwner) {
    Write-Host "MallAgent gateway is already running on port $gatewayPort." -ForegroundColor Green
    exit 0
}

if (-not $SkipDependencies) {
    & docker info *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Docker Desktop is not running.' }
    Write-Host 'Starting MySQL, Redis, RabbitMQ, Nacos ...' -ForegroundColor Cyan
    Push-Location $Root
    try {
        & docker compose up -d --wait mysql redis rabbitmq nacos
        if ($LASTEXITCODE -ne 0) { throw 'Infrastructure startup failed.' }
        & docker compose run --rm --no-deps nacos-init
        if ($LASTEXITCODE -ne 0) { throw 'Nacos initialization failed.' }
    } finally {
        Pop-Location
    }
}

$env:MYSQL_HOST = 'localhost'
$env:MYSQL_PORT = Get-EnvValue $envValues 'MYSQL_PORT' '3307'
$env:MYSQL_DATABASE = Get-EnvValue $envValues 'MYSQL_DATABASE' 'mallagent'
$env:MYSQL_USER = Get-EnvValue $envValues 'MYSQL_USER' 'mallagent'
$env:MYSQL_PASSWORD = Get-EnvValue $envValues 'MYSQL_PASSWORD' 'mallagent'
$env:REDIS_HOST = 'localhost'
$env:REDIS_PORT = Get-EnvValue $envValues 'REDIS_PORT' '6379'
$env:REDIS_DATABASE = '0'
$env:RABBITMQ_HOST = 'localhost'
$env:RABBITMQ_PORT = Get-EnvValue $envValues 'RABBITMQ_PORT' '5672'
$env:RABBITMQ_USER = Get-EnvValue $envValues 'RABBITMQ_USER' 'mallagent'
$env:RABBITMQ_PASSWORD = Get-EnvValue $envValues 'RABBITMQ_PASSWORD' 'mallagent'
$env:JWT_SECRET = Get-EnvValue $envValues 'JWT_SECRET' 'mallagent-local-dev-secret-change-me-0123456789abcdef'
$env:ADMIN_INIT_PASSWORD = Get-EnvValue $envValues 'ADMIN_INIT_PASSWORD' 'Admin@123456'
$env:NACOS_ADDR = '127.0.0.1:8848'
$env:NACOS_USERNAME = Get-EnvValue $envValues 'NACOS_USERNAME' 'nacos'
$env:NACOS_PASSWORD = Get-EnvValue $envValues 'NACOS_ADMIN_PASSWORD' ''
$env:NACOS_NAMESPACE = Get-EnvValue $envValues 'NACOS_NAMESPACE' 'mallagent-dev'
$env:NACOS_GROUP = Get-EnvValue $envValues 'NACOS_GROUP' 'MALLAGENT'
$env:MALL_USER_DB_NAME = Get-EnvValue $envValues 'MALL_USER_DB_NAME' 'mall_user'
$env:MALL_USER_DB_USER = Get-EnvValue $envValues 'MALL_USER_DB_USER' 'mall_user'
$env:MALL_USER_DB_PASSWORD = Get-EnvValue $envValues 'MALL_USER_DB_PASSWORD' ''
$env:MALL_PRODUCT_DB_NAME = Get-EnvValue $envValues 'MALL_PRODUCT_DB_NAME' 'mall_product'
$env:MALL_PRODUCT_DB_USER = Get-EnvValue $envValues 'MALL_PRODUCT_DB_USER' 'mall_product'
$env:MALL_PRODUCT_DB_PASSWORD = Get-EnvValue $envValues 'MALL_PRODUCT_DB_PASSWORD' ''
$env:MALL_INVENTORY_DB_NAME = Get-EnvValue $envValues 'MALL_INVENTORY_DB_NAME' 'mall_inventory'
$env:MALL_INVENTORY_DB_USER = Get-EnvValue $envValues 'MALL_INVENTORY_DB_USER' 'mall_inventory'
$env:MALL_INVENTORY_DB_PASSWORD = Get-EnvValue $envValues 'MALL_INVENTORY_DB_PASSWORD' ''
$env:JWT_PRIVATE_KEY_PATH = (Join-Path $Root '.run\jwt\private.pem')
$env:JWT_PUBLIC_KEY_PATH = (Join-Path $Root '.run\jwt\public.pem')
$env:MALL_INTERNAL_TOKEN_SECRET = Get-EnvValue $envValues 'MALL_INTERNAL_TOKEN_SECRET' ''
if (-not $env:NACOS_PASSWORD) { throw 'NACOS_ADMIN_PASSWORD is required in .env.' }
if (-not $env:MALL_USER_DB_PASSWORD) { throw 'MALL_USER_DB_PASSWORD is required in .env.' }
if (-not $env:MALL_PRODUCT_DB_PASSWORD) { throw 'MALL_PRODUCT_DB_PASSWORD is required in .env.' }
if (-not $env:MALL_INVENTORY_DB_PASSWORD) { throw 'MALL_INVENTORY_DB_PASSWORD is required in .env.' }
if (-not $env:MALL_INTERNAL_TOKEN_SECRET) { throw 'MALL_INTERNAL_TOKEN_SECRET is required in .env.' }
if (-not (Test-Path $env:JWT_PRIVATE_KEY_PATH) -or -not (Test-Path $env:JWT_PUBLIC_KEY_PATH)) {
    throw 'JWT keys are missing; run: node scripts/security/generate-jwt-keys.mjs .run/jwt'
}

Write-Host 'Building all Maven modules ...' -ForegroundColor Cyan
Push-Location $Root
try {
    & mvn -q -DskipTests package *> (Join-Path $RunDir 'gateway-build.log')
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed; see .run\gateway-build.log.' }
} finally {
    Pop-Location
}

$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-app:mall-user|MALL_INTERNAL_APP_USER_SECRET","mall-app:mall-product|MALL_INTERNAL_APP_PRODUCT_SECRET","mall-app:mall-inventory|MALL_INTERNAL_APP_INVENTORY_SECRET")
$env:SERVER_PORT = "$backendPort"
$env:MANAGEMENT_PORT = "$backendManagementPort"
$backendJar = Join-Path $Root 'mall-app\target\mall-app-0.0.1-SNAPSHOT.jar'
$backend = Start-Process -FilePath 'java' -ArgumentList @('-jar', $backendJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'backend.log') `
    -RedirectStandardError (Join-Path $RunDir 'backend.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'backend.pid') -Value $backend.Id
Write-Host "mall-app started, PID $($backend.Id), port $backendPort" -ForegroundColor Green

# mall-user needs its own DB credentials and private key. Only this process gets them.
$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-app:mall-user|MALL_INTERNAL_APP_USER_SECRET","mall-gateway:mall-user|MALL_INTERNAL_GATEWAY_USER_SECRET","mall-product:mall-user|MALL_INTERNAL_PRODUCT_USER_SECRET","mall-inventory:mall-user|MALL_INTERNAL_INVENTORY_USER_SECRET")
$env:SERVER_PORT = "$userPort"
$env:MANAGEMENT_PORT = "$userManagementPort"
$env:MYSQL_DATABASE = $env:MALL_USER_DB_NAME
$env:MYSQL_USER = $env:MALL_USER_DB_USER
$env:MYSQL_PASSWORD = $env:MALL_USER_DB_PASSWORD
$userJar = Join-Path $Root 'mall-user-service\target\mall-user-service-0.0.1-SNAPSHOT.jar'
$user = Start-Process -FilePath 'java' -ArgumentList @('-jar', $userJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'user.log') `
    -RedirectStandardError (Join-Path $RunDir 'user.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'user.pid') -Value $user.Id
Write-Host "mall-user started, PID $($user.Id), port $userPort" -ForegroundColor Green
Wait-HttpOk -Url "http://localhost:$userManagementPort/actuator/health/readiness" -Seconds 150 -Label 'mall-user readiness'

# mall-product uses its own DB account and public key only.
$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-app:mall-product|MALL_INTERNAL_APP_PRODUCT_SECRET","mall-inventory:mall-product|MALL_INTERNAL_INVENTORY_PRODUCT_SECRET","mall-product:mall-user|MALL_INTERNAL_PRODUCT_USER_SECRET")
$env:SERVER_PORT = "$productPort"
$env:MANAGEMENT_PORT = "$productManagementPort"
$env:MYSQL_DATABASE = $env:MALL_PRODUCT_DB_NAME
$env:MYSQL_USER = $env:MALL_PRODUCT_DB_USER
$env:MYSQL_PASSWORD = $env:MALL_PRODUCT_DB_PASSWORD
$env:MALL_INTERNAL_ALLOWED_CALLERS = 'mall-app'
$savedPrivateKeyPath = $env:JWT_PRIVATE_KEY_PATH
$env:JWT_PRIVATE_KEY_PATH = ''
$productJar = Join-Path $Root 'mall-product-service\target\mall-product-service-0.0.1-SNAPSHOT.jar'
$product = Start-Process -FilePath 'java' -ArgumentList @('-jar', $productJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'product.log') `
    -RedirectStandardError (Join-Path $RunDir 'product.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'product.pid') -Value $product.Id
Write-Host "mall-product started, PID $($product.Id), port $productPort" -ForegroundColor Green
Wait-HttpOk -Url "http://localhost:$productManagementPort/actuator/health/readiness" -Seconds 150 -Label 'mall-product readiness'

# mall-inventory uses its own DB, public key only, and RabbitMQ command consumer.
$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-app:mall-inventory|MALL_INTERNAL_APP_INVENTORY_SECRET","mall-inventory:mall-user|MALL_INTERNAL_INVENTORY_USER_SECRET","mall-inventory:mall-product|MALL_INTERNAL_INVENTORY_PRODUCT_SECRET")
$env:SERVER_PORT = "$inventoryPort"
$env:MANAGEMENT_PORT = "$inventoryManagementPort"
$env:MYSQL_DATABASE = $env:MALL_INVENTORY_DB_NAME
$env:MYSQL_USER = $env:MALL_INVENTORY_DB_USER
$env:MYSQL_PASSWORD = $env:MALL_INVENTORY_DB_PASSWORD
$env:MALL_INTERNAL_ALLOWED_CALLERS = 'mall-app'
$env:JWT_PRIVATE_KEY_PATH = ''
$inventoryJar = Join-Path $Root 'mall-inventory-service	argetmall-inventory-service-0.0.1-SNAPSHOT.jar'
$inventory = Start-Process -FilePath 'java' -ArgumentList @('-jar', $inventoryJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'inventory.log') `
    -RedirectStandardError (Join-Path $RunDir 'inventory.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'inventory.pid') -Value $inventory.Id
Write-Host "mall-inventory started, PID $($inventory.Id), port $inventoryPort" -ForegroundColor Green
Wait-HttpOk -Url "http://localhost:$inventoryManagementPort/actuator/health/readiness" -Seconds 150 -Label 'mall-inventory readiness'

# mall-trade owns cart/order; payment/aftersale stay in mall-app.
$env:SERVER_PORT = "$tradePort"
$env:MANAGEMENT_PORT = "$tradeManagementPort"
$env:MYSQL_DATABASE = Get-EnvValue $envValues 'MALL_TRADE_DB_NAME' 'mall_trade'
$env:MYSQL_USER = Get-EnvValue $envValues 'MALL_TRADE_DB_USER' 'mall_trade'
$env:MYSQL_PASSWORD = Get-EnvValue $envValues 'MALL_TRADE_DB_PASSWORD' ''
$env:MALL_INTERNAL_ALLOWED_CALLERS = 'mall-app'
$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-app:mall-trade|MALL_INTERNAL_APP_TRADE_SECRET","mall-trade:mall-user|MALL_INTERNAL_TRADE_USER_SECRET","mall-trade:mall-product|MALL_INTERNAL_TRADE_PRODUCT_SECRET","mall-trade:mall-inventory|MALL_INTERNAL_TRADE_INVENTORY_SECRET")
$env:JWT_PRIVATE_KEY_PATH = ''
$tradeJar = Join-Path $Root 'mall-trade-service	argetmall-trade-service-0.0.1-SNAPSHOT.jar'
$trade = Start-Process -FilePath 'java' -ArgumentList @('-jar', $tradeJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'trade.log') `
    -RedirectStandardError (Join-Path $RunDir 'trade.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'trade.pid') -Value $trade.Id
Write-Host "mall-trade started, PID $($trade.Id), port $tradePort" -ForegroundColor Green
Wait-HttpOk -Url "http://localhost:$tradeManagementPort/actuator/health/readiness" -Seconds 150 -Label 'mall-trade readiness'

# Restore mall-app DB values before any later process reuses the shell env.
$env:MYSQL_DATABASE = Get-EnvValue $envValues 'MYSQL_DATABASE' 'mallagent'
$env:MYSQL_USER = Get-EnvValue $envValues 'MYSQL_USER' 'mallagent'
$env:MYSQL_PASSWORD = Get-EnvValue $envValues 'MYSQL_PASSWORD' 'mallagent'
$env:MALL_INTERNAL_ALLOWED_CALLERS = ''
$env:JWT_PRIVATE_KEY_PATH = $savedPrivateKeyPath

# SERVER_PORT has higher precedence than the GATEWAY_PORT placeholder in application.yml.
$env:MALL_INTERNAL_PAIR_SECRETS = Get-InternalPairs $envValues @("mall-gateway:mall-user|MALL_INTERNAL_GATEWAY_USER_SECRET")
$env:SERVER_PORT = "$gatewayPort"
$env:GATEWAY_PORT = "$gatewayPort"
$env:GATEWAY_MANAGEMENT_PORT = "$gatewayManagementPort"
$gatewayJar = Join-Path $Root 'mall-gateway\target\mall-gateway-0.0.1-SNAPSHOT.jar'
$gateway = Start-Process -FilePath 'java' -ArgumentList @('-jar', $gatewayJar) `
    -WorkingDirectory $Root `
    -RedirectStandardOutput (Join-Path $RunDir 'gateway.log') `
    -RedirectStandardError (Join-Path $RunDir 'gateway.err.log') `
    -WindowStyle Hidden -PassThru
Set-Content -LiteralPath (Join-Path $RunDir 'gateway.pid') -Value $gateway.Id
Write-Host "mall-gateway started, PID $($gateway.Id), port $gatewayPort" -ForegroundColor Green

$frontendOwner = Get-PortOwner 5173
if (-not $frontendOwner) {
    $frontendDir = Join-Path $Root 'frontend'
    if (-not (Test-Path -LiteralPath (Join-Path $frontendDir 'node_modules'))) {
        Push-Location $frontendDir
        try {
            & npm.cmd ci
            if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
        } finally {
            Pop-Location
        }
    }
    $vite = Join-Path $frontendDir 'node_modules\vite\bin\vite.js'
    $frontend = Start-Process -FilePath 'node' -ArgumentList @($vite, '--host', '127.0.0.1', '--port', '5173') `
        -WorkingDirectory $frontendDir `
        -RedirectStandardOutput (Join-Path $RunDir 'frontend.log') `
        -RedirectStandardError (Join-Path $RunDir 'frontend.err.log') `
        -WindowStyle Hidden -PassThru
    Set-Content -LiteralPath (Join-Path $RunDir 'frontend.pid') -Value $frontend.Id
    Write-Host "frontend started, PID $($frontend.Id), port 5173" -ForegroundColor Green
}

Wait-HttpOk -Url "http://localhost:$gatewayPort/api/v1/system/health" -Seconds 150 -Label 'Gateway route'
Wait-HttpOk -Url 'http://localhost:5173' -Seconds 60 -Label 'Frontend'

Write-Host ''
Write-Host 'MallAgent Phase 3 local gateway environment is ready.' -ForegroundColor Green
Write-Host "Frontend:        http://localhost:5173"
Write-Host "Gateway API:     http://localhost:$gatewayPort/api/v1"
Write-Host "Gateway health:  http://localhost:$gatewayManagementPort/actuator/health"
Write-Host "mall-app direct: http://localhost:$backendPort/api/v1/system/health"
Write-Host "mall-user:       http://localhost:$userPort"
Write-Host "mall-product:    http://localhost:$productPort"
Write-Host "mall-inventory:  http://localhost:$inventoryPort"
Write-Host "mall-trade:      http://localhost:$tradePort"
Write-Host "Nacos console:   http://localhost:8849"
Write-Host 'Logs: .run\gateway.log, .run\backend.log, .run\user.log, .run\product.log, .run\frontend.log'
Write-Host 'Stop: powershell -ExecutionPolicy Bypass -File .\scripts\stop-dev.ps1'
