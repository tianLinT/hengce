param(
    [switch]$SkipBackend,
    [switch]$SkipFrontend,
    [switch]$SkipPc,
    [switch]$SkipMobile
)

$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$artifactRoot = Join-Path $root 'deploy\artifacts'
$skipPcBuild = $SkipFrontend -or $SkipPc
$skipMobileBuild = $SkipFrontend -or $SkipMobile

function Assert-LastExitCode([string]$Step) {
    if ($LASTEXITCODE -ne 0) {
        throw "$Step failed with exit code $LASTEXITCODE"
    }
}

if (-not $SkipBackend) {
    Push-Location (Join-Path $root 'smart-admin-api-java8-springboot2')
    try {
        mvn -Pprod clean package -DskipTests
        Assert-LastExitCode 'Backend build'
    } finally {
        Pop-Location
    }
}

if (-not $skipPcBuild) {
    Push-Location (Join-Path $root 'smart-admin-web-javascript')
    try {
        npm run build:prod
        Assert-LastExitCode 'PC frontend build'
    } finally {
        Pop-Location
    }
}

if (-not $skipMobileBuild) {
    Push-Location (Join-Path $root 'smart-admin-mobile')
    try {
        npm run build
        Assert-LastExitCode 'Mobile frontend build'
    } finally {
        Pop-Location
    }
}

New-Item -ItemType Directory -Path $artifactRoot -Force | Out-Null

if (-not $SkipBackend) {
    $backendJar = Get-ChildItem (Join-Path $root 'smart-admin-api-java8-springboot2\sa-admin\target\sa-admin-prod-*.jar') |
        Where-Object Name -NotLike '*.original' |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if (-not $backendJar) { throw 'Production backend JAR was not found.' }
    Copy-Item $backendJar.FullName (Join-Path $artifactRoot 'backend.jar') -Force
}

if (-not $skipPcBuild) {
    $pcDist = Join-Path $root 'smart-admin-web-javascript\dist'
    if (-not (Test-Path (Join-Path $pcDist 'index.html'))) { throw 'PC dist/index.html was not found.' }
    $pcTarget = Join-Path $artifactRoot 'pc'
    if (Test-Path $pcTarget) { Remove-Item -LiteralPath $pcTarget -Recurse -Force }
    Copy-Item $pcDist $pcTarget -Recurse
}

if (-not $skipMobileBuild) {
    $mobileDist = Join-Path $root 'smart-admin-mobile\dist'
    if (-not (Test-Path (Join-Path $mobileDist 'index.html'))) { throw 'Mobile dist/index.html was not found.' }
    $mobileTarget = Join-Path $artifactRoot 'mobile'
    if (Test-Path $mobileTarget) { Remove-Item -LiteralPath $mobileTarget -Recurse -Force }
    Copy-Item $mobileDist $mobileTarget -Recurse
}

Write-Host "Deployment artifacts are ready: $artifactRoot" -ForegroundColor Green