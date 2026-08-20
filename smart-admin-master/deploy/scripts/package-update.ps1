param(
    [ValidateSet('all', 'backend', 'backend-pc', 'pc', 'mobile', 'akshare')]
    [string]$Component = 'all'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$deploy = Join-Path $root 'deploy'
$artifactRoot = Join-Path $deploy 'artifacts'
$releaseRoot = Join-Path $deploy 'release'
$stage = Join-Path $releaseRoot 'hengce-update'
$archive = Join-Path $releaseRoot "hengce-update-$Component.tar.gz"

if (Test-Path $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
New-Item -ItemType Directory -Path $stage -Force | Out-Null

if ($Component -in @('all', 'backend', 'backend-pc')) {
    $jar = Join-Path $artifactRoot 'backend.jar'
    if (-not (Test-Path $jar)) { throw 'deploy/artifacts/backend.jar is missing. Run prepare-local.ps1 first.' }
    New-Item -ItemType Directory -Path (Join-Path $stage 'backend') -Force | Out-Null
    Copy-Item $jar (Join-Path $stage 'backend\backend.jar')
}

if ($Component -in @('all', 'pc', 'backend-pc')) {
    $pc = Join-Path $artifactRoot 'pc'
    if (-not (Test-Path (Join-Path $pc 'index.html'))) { throw 'PC artifact is missing. Run prepare-local.ps1 first.' }
    Copy-Item $pc (Join-Path $stage 'pc') -Recurse
}

if ($Component -in @('all', 'mobile')) {
    $mobile = Join-Path $artifactRoot 'mobile'
    if (-not (Test-Path (Join-Path $mobile 'index.html'))) { throw 'Mobile artifact is missing. Run prepare-local.ps1 first.' }
    Copy-Item $mobile (Join-Path $stage 'mobile') -Recurse
}

if ($Component -in @('all', 'akshare')) {
    $akshareTarget = Join-Path $stage 'akshare'
    New-Item -ItemType Directory -Path $akshareTarget -Force | Out-Null
    Copy-Item (Join-Path $root 'akshare-service\app') (Join-Path $akshareTarget 'app') -Recurse
    Get-ChildItem -Path (Join-Path $akshareTarget 'app') -Directory -Recurse -Filter '__pycache__' |
        Remove-Item -Recurse -Force
    foreach ($name in @('requirements.txt', 'application.yaml', 'Dockerfile')) {
        Copy-Item (Join-Path $root "akshare-service\$name") $akshareTarget
    }
}

[System.IO.File]::WriteAllText(
    (Join-Path $stage 'manifest.txt'),
    "component=$Component`ncreatedAt=$([DateTime]::Now.ToString('yyyy-MM-dd HH:mm:ss'))`n",
    (New-Object System.Text.UTF8Encoding($false))
)

New-Item -ItemType Directory -Path $releaseRoot -Force | Out-Null
if (Test-Path $archive) { Remove-Item -LiteralPath $archive -Force }
tar.exe -czf $archive -C $releaseRoot 'hengce-update'
if ($LASTEXITCODE -ne 0) { throw "Archive creation failed with exit code $LASTEXITCODE" }
Write-Host "Update package created: $archive" -ForegroundColor Green