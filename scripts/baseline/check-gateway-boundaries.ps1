# Phase 2 gateway boundary check.
# Forbid Servlet MVC, JDBC, MyBatis, MySQL driver, Flyway and Druid.
$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Push-Location $Root
try {
    $output = (& mvn -pl mall-gateway -am dependency:tree 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0) { throw 'dependency:tree failed.' }

    $forbidden = @(
        'spring-boot-starter-web:',
        'spring-webmvc',
        'tomcat-embed-core',
        'mybatis',
        'spring-jdbc',
        'mysql-connector',
        'HikariCP',
        'druid',
        'flyway'
    )
    foreach ($item in $forbidden) {
        if ($output -match [regex]::Escape($item)) {
            throw "Gateway dependency tree contains forbidden item: $item"
        }
    }

    $required = @(
        'spring-cloud-gateway-server-webflux',
        'nacos-client:jar:3.0.3',
        'spring-cloud-starter-loadbalancer',
        'spring-boot-starter-webflux'
    )
    foreach ($item in $required) {
        if ($output -notmatch [regex]::Escape($item)) {
            throw "Gateway dependency tree is missing required item: $item"
        }
    }

    Write-Host 'GATEWAY BOUNDARY CHECK PASS' -ForegroundColor Green
} finally {
    Pop-Location
}
