param(
    [ValidateSet('all', 'backend', 'backend-pc', 'backend-pc-akshare', 'pc', 'mobile', 'akshare')]
    [string]$Component = 'all',
    [switch]$IncludeSql
)

$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$deploy = Join-Path $root 'deploy'
$artifactRoot = Join-Path $deploy 'artifacts'
$releaseRoot = Join-Path $deploy 'release'
$stage = Join-Path $releaseRoot 'hengce-update'
$archive = Join-Path $releaseRoot "hengce-update-$Component.tar.gz"
$manifestLines = New-Object System.Collections.Generic.List[string]
$manifestLines.Add("component=$Component")
$manifestLines.Add("createdAt=$([DateTime]::Now.ToString('yyyy-MM-dd HH:mm:ss'))")
$manifestLines.Add("root=$root")

function Add-ManifestPath {
    param(
        [string]$Name,
        [string]$Path
    )
    if (Test-Path $Path) {
        $item = Get-Item $Path
        if ($item.PSIsContainer) {
            $files = Get-ChildItem -LiteralPath $Path -Recurse -File
            $fileCount = ($files | Measure-Object).Count
            $totalBytes = ($files | Measure-Object -Property Length -Sum).Sum
            if ($null -eq $totalBytes) { $totalBytes = 0 }
            $manifestLines.Add("$Name=present; files=$fileCount; bytes=$totalBytes; modifiedAt=$($item.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))")
        } else {
            $manifestLines.Add("$Name=present; bytes=$($item.Length); modifiedAt=$($item.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))")
        }
    } else {
        $manifestLines.Add("$Name=missing")
    }
}

if (Test-Path $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
New-Item -ItemType Directory -Path $stage -Force | Out-Null

if ($Component -in @('all', 'backend', 'backend-pc', 'backend-pc-akshare')) {
    $jar = Join-Path $artifactRoot 'backend.jar'
    if (-not (Test-Path $jar)) { throw 'deploy/artifacts/backend.jar is missing. Run prepare-local.ps1 first.' }
    New-Item -ItemType Directory -Path (Join-Path $stage 'backend') -Force | Out-Null
    Copy-Item $jar (Join-Path $stage 'backend\backend.jar')
    Add-ManifestPath 'backend.jar' $jar
}

if ($Component -in @('all', 'pc', 'backend-pc', 'backend-pc-akshare')) {
    $pc = Join-Path $artifactRoot 'pc'
    if (-not (Test-Path (Join-Path $pc 'index.html'))) { throw 'PC artifact is missing. Run prepare-local.ps1 first.' }
    Copy-Item $pc (Join-Path $stage 'pc') -Recurse
    Add-ManifestPath 'pc' $pc
}

if ($Component -in @('all', 'mobile')) {
    $mobile = Join-Path $artifactRoot 'mobile'
    if (-not (Test-Path (Join-Path $mobile 'index.html'))) { throw 'Mobile artifact is missing. Run prepare-local.ps1 first.' }
    Copy-Item $mobile (Join-Path $stage 'mobile') -Recurse
    Add-ManifestPath 'mobile' $mobile
}

if ($Component -in @('all', 'akshare', 'backend-pc-akshare')) {
    $akshareTarget = Join-Path $stage 'akshare'
    New-Item -ItemType Directory -Path $akshareTarget -Force | Out-Null
    Copy-Item (Join-Path $root 'akshare-service\app') (Join-Path $akshareTarget 'app') -Recurse
    Get-ChildItem -Path (Join-Path $akshareTarget 'app') -Directory -Recurse -Filter '__pycache__' |
        Remove-Item -Recurse -Force
    foreach ($name in @('requirements.txt', 'application.yaml', 'Dockerfile')) {
        Copy-Item (Join-Path $root "akshare-service\$name") $akshareTarget
    }
    Add-ManifestPath 'akshare' $akshareTarget
}

if ($IncludeSql) {
    $sqlTarget = Join-Path $stage 'sql'
    New-Item -ItemType Directory -Path $sqlTarget -Force | Out-Null
    $sqlNames = @(
        '20260903_quant_candidate_drift_monitor_upgrade.sql',
        '20260903_quant_intraday_replay_metrics_upgrade.sql'
    )
    foreach ($sqlName in $sqlNames) {
        $sqlSource = Join-Path $root "sql\$sqlName"
        if (-not (Test-Path $sqlSource)) { throw "Required SQL file is missing: $sqlName" }
        Copy-Item $sqlSource (Join-Path $sqlTarget $sqlName)
    }
    Add-ManifestPath 'sql' $sqlTarget
    $manifestLines.Add('sql=included; execute each file once with scripts/apply-sql-upgrade.sh after a database backup')
} else {
    $manifestLines.Add('sql=not-included; use -IncludeSql only when a database upgrade is explicitly approved')
}
$manifestLines.Add('deployHint=bash scripts/apply-update.sh /opt/hengce-quant/deploy/<package>.tar.gz')
$manifestLines.Add('verifyHint=bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud')

[System.IO.File]::WriteAllText(
    (Join-Path $stage 'manifest.txt'),
    (($manifestLines -join "`n") + "`n"),
    (New-Object System.Text.UTF8Encoding($false))
)

New-Item -ItemType Directory -Path $releaseRoot -Force | Out-Null
if (Test-Path $archive) { Remove-Item -LiteralPath $archive -Force }
tar.exe -czf $archive -C $releaseRoot 'hengce-update'
if ($LASTEXITCODE -ne 0) { throw "Archive creation failed with exit code $LASTEXITCODE" }
Write-Host "Update package created: $archive" -ForegroundColor Green
