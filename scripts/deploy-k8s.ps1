param(
    [string]$ImageTag = ("phase3-" + (Get-Date -Format 'yyyyMMddHHmmss')),
    [switch]$SkipBuild,
    [switch]$SkipDemoData,
    [switch]$SkipBootstrap,
    [switch]$KeepBootstrap
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$BackendImage = "mallagent-backend:$ImageTag"
$FrontendImage = "mallagent-frontend:$ImageTag"
$TempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("mallagent-k8s-" + [Guid]::NewGuid().ToString('N'))

function Invoke-Kubectl {
    param([Parameter(Mandatory = $true)][string[]]$Arguments)
    & kubectl @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "kubectl $($Arguments -join ' ') 失败，退出码 $LASTEXITCODE。"
    }
}

function Read-EnvFile([string]$Path) {
    $result = @{}
    if (-not (Test-Path -LiteralPath $Path)) {
        return $result
    }
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match '^\s*#' -or $line -match '^\s*$') { continue }
        if ($line -match '^\s*([^=]+)=(.*)$') {
            $result[$matches[1].Trim()] = $matches[2].Trim().Trim('"').Trim("'")
        }
    }
    return $result
}

function Apply-Manifest([string]$RelativePath) {
    $path = Join-Path $Root $RelativePath
    if (-not (Test-Path -LiteralPath $path)) {
        throw "K8s 清单不存在：$path"
    }
    $content = Get-Content -LiteralPath $path -Raw
    $content = $content.Replace('mallagent-backend:phase3', $BackendImage)
    $content = $content.Replace('mallagent-frontend:phase3', $FrontendImage)
    $tempFile = Join-Path $TempDir ([System.IO.Path]::GetFileName($path))
    [System.IO.File]::WriteAllText($tempFile, $content, (New-Object System.Text.UTF8Encoding($false)))
    Invoke-Kubectl -Arguments @('apply', '-f', $tempFile)
}

function Wait-PodReady([string]$Name, [int]$TimeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $podJson = & kubectl get pod $Name -n mallagent -o json --ignore-not-found 2>$null
        if (-not [string]::IsNullOrWhiteSpace($podJson)) {
            $pod = $podJson | ConvertFrom-Json
            $readyCondition = $pod.status.conditions | Where-Object { $_.type -eq 'Ready' } | Select-Object -First 1
            if ($readyCondition -and $readyCondition.status -eq 'True') {
                Write-Host "$Name 已 Ready。" -ForegroundColor Green
                return
            }
        }
        Start-Sleep -Seconds 3
    }
    throw "等待 pod/$Name Ready 超时。"
}

New-Item -ItemType Directory -Path $TempDir -Force | Out-Null

try {
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'SilentlyContinue'
    $context = & kubectl config current-context 2>$null
    $contextExitCode = $LASTEXITCODE
    $ErrorActionPreference = $previousErrorAction
    if ($contextExitCode -ne 0 -or -not $context) {
        throw "kubectl 未配置 current-context。请先启用 Docker Desktop Kubernetes 或选择其他集群。"
    }
    Write-Host "Kubernetes context: $context" -ForegroundColor Cyan

    if (-not $SkipBuild) {
        Write-Host "构建后端镜像 $BackendImage ..." -ForegroundColor Cyan
        & docker build -t $BackendImage $Root
        if ($LASTEXITCODE -ne 0) { throw "后端镜像构建失败。" }

        Write-Host "构建前端镜像 $FrontendImage ..." -ForegroundColor Cyan
        & docker build -t $FrontendImage (Join-Path $Root 'frontend')
        if ($LASTEXITCODE -ne 0) { throw "前端镜像构建失败。" }
    } else {
        & docker image inspect $BackendImage *> $null
        if ($LASTEXITCODE -ne 0) { throw "镜像不存在：$BackendImage" }
        & docker image inspect $FrontendImage *> $null
        if ($LASTEXITCODE -ne 0) { throw "镜像不存在：$FrontendImage" }
    }

    Write-Host "创建/更新 K8s Secret ..." -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot 'create-k8s-secret.ps1')
    if (-not $?) { throw "创建 K8s Secret 失败。" }

    Apply-Manifest 'k8s\00-namespace.yaml'
    Apply-Manifest 'k8s\01-configmap.yaml'

    $migrationDir = Join-Path $Root 'src\main\resources\db\migration'
    $versions = Get-ChildItem -LiteralPath $migrationDir -Filter 'V*__*.sql' | ForEach-Object {
        if ($_.Name -match '^V(\d+)__') { [int]$matches[1] }
    }
    $expected = ($versions | Measure-Object -Maximum).Maximum
    if ($null -eq $expected -or $expected -lt 1) {
        throw "无法从 $migrationDir 推导期望 schema 版本。"
    }
    $patch = @{ data = @{ EXPECTED_SCHEMA_VERSION = [string]$expected } } | ConvertTo-Json -Compress
    $patchFile = Join-Path $TempDir 'configmap-patch.json'
    [System.IO.File]::WriteAllText($patchFile, $patch, (New-Object System.Text.UTF8Encoding($false)))
    Invoke-Kubectl -Arguments @('patch', 'configmap', 'mallagent-config', '-n', 'mallagent', '--type', 'merge', '--patch-file', $patchFile)
    Write-Host "期望 schema 版本：$expected" -ForegroundColor Cyan

    Write-Host "部署 MySQL/Redis/RabbitMQ ..." -ForegroundColor Cyan
    Apply-Manifest 'k8s\10-mysql.yaml'
    Apply-Manifest 'k8s\11-redis.yaml'
    Apply-Manifest 'k8s\12-rabbitmq.yaml'
    Wait-PodReady 'mysql-0' 600
    Wait-PodReady 'redis-0' 300
    Wait-PodReady 'rabbitmq-0' 300

    Write-Host "执行 Flyway 迁移 Job ..." -ForegroundColor Cyan
    Invoke-Kubectl -Arguments @('delete', 'job', 'mallagent-flyway-migrate', '-n', 'mallagent', '--ignore-not-found')
    Apply-Manifest 'k8s\20-flyway-job.yaml'
    try {
        Invoke-Kubectl -Arguments @('wait', '--for=condition=complete', 'job/mallagent-flyway-migrate', '-n', 'mallagent', '--timeout=600s')
    } catch {
        Write-Host "Flyway Job 未成功，输出最近日志：" -ForegroundColor Red
        & kubectl logs job/mallagent-flyway-migrate -n mallagent --container flyway-migrate --tail=200 2>&1 | Write-Host
        throw
    }
    & kubectl logs job/mallagent-flyway-migrate -n mallagent --container flyway-migrate --tail=60 2>&1 | Write-Host

    if (-not $SkipBootstrap) {
        Write-Host "创建初始管理员（单副本引导）..." -ForegroundColor Cyan
        Apply-Manifest 'k8s\23-backend-bootstrap.yaml'
        Invoke-Kubectl -Arguments @('rollout', 'status', 'deployment/mallagent-backend-bootstrap', '-n', 'mallagent', '--timeout=300s')

        $k8sValues = Read-EnvFile (Join-Path $Root '.env.k8s')
        $mysqlPassword = $k8sValues['K8S_MYSQL_PASSWORD']
        if (-not $mysqlPassword) { throw "缺少 K8S_MYSQL_PASSWORD。" }
        $sql = "SELECT COUNT(*) FROM sys_user WHERE username='admin' AND deleted=0;"
        $output = & kubectl exec -n mallagent mysql-0 -- env MYSQL_PWD=$mysqlPassword mysql -N -s -umallagent mallagent -e $sql
        if ($LASTEXITCODE -ne 0) { throw "查询 admin 账号失败。" }
        $count = [int](($output | Select-Object -Last 1).Trim())
        if ($count -lt 1) { throw "admin 账号未创建。" }
        Write-Host "管理员账号已就绪。" -ForegroundColor Green

        if (-not $KeepBootstrap) {
            Invoke-Kubectl -Arguments @('delete', 'deployment', 'mallagent-backend-bootstrap', '-n', 'mallagent', '--ignore-not-found')
        }
    }

    Write-Host "部署后端双副本 ..." -ForegroundColor Cyan
    Apply-Manifest 'k8s\21-backend.yaml'
    Invoke-Kubectl -Arguments @('rollout', 'status', 'deployment/mallagent-backend', '-n', 'mallagent', '--timeout=300s')

    Write-Host "部署前端双副本 ..." -ForegroundColor Cyan
    Apply-Manifest 'k8s\22-frontend.yaml'
    Invoke-Kubectl -Arguments @('rollout', 'status', 'deployment/mallagent-frontend', '-n', 'mallagent', '--timeout=300s')

    Apply-Manifest 'k8s\30-pdb.yaml'

    if (-not $SkipDemoData) {
        Write-Host "导入演示数据 ..." -ForegroundColor Cyan
        & (Join-Path $PSScriptRoot 'load-demo-data.ps1') -K8s
        if (-not $?) { throw "演示数据导入失败。" }
    }

    Write-Host ""
    Write-Host "MallAgent Kubernetes 环境已就绪" -ForegroundColor Green
    Invoke-Kubectl -Arguments @('get', 'pods', '-n', 'mallagent', '-o', 'wide')
    Invoke-Kubectl -Arguments @('get', 'svc', '-n', 'mallagent')
    Invoke-Kubectl -Arguments @('get', 'pvc', '-n', 'mallagent')
    Write-Host "前端：http://localhost:30088（Docker Desktop 未映射 NodePort 时使用：kubectl port-forward -n mallagent svc/frontend 30088:80）" -ForegroundColor Green
    Write-Host "管理端口调试：kubectl port-forward -n mallagent svc/backend-management 18081:8081"
} finally {
    Remove-Item -LiteralPath $TempDir -Recurse -Force -ErrorAction SilentlyContinue
}
