param(
    [ValidateSet('all', 'backend', 'backend-pc', 'backend-pc-akshare', 'pc', 'mobile', 'akshare', 'ops')]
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
$sqlManifest = Join-Path $deploy 'sql-upgrade-manifest.txt'
$manifestLines = New-Object System.Collections.Generic.List[string]
$manifestLines.Add("component=$Component")
$manifestLines.Add("createdAt=$([DateTime]::Now.ToString('yyyy-MM-dd HH:mm:ss'))")
$manifestLines.Add("root=$root")
$sourceCommit = 'unavailable'
$sourceBranch = 'unavailable'
$sourceDirty = 'unknown'
try {
    $commitOutput = @(& git -C $root rev-parse HEAD 2>$null)
    if ($LASTEXITCODE -eq 0 -and $commitOutput.Count -gt 0) { $sourceCommit = $commitOutput[0].Trim() }
    $branchOutput = @(& git -C $root branch --show-current 2>$null)
    if ($LASTEXITCODE -eq 0 -and $branchOutput.Count -gt 0) { $sourceBranch = $branchOutput[0].Trim() }
    $statusOutput = @(& git -C $root status --porcelain=v1 2>$null)
    if ($LASTEXITCODE -eq 0) { $sourceDirty = if ($statusOutput.Count -gt 0) { 'true' } else { 'false' } }
} catch {
    Write-Warning "Git metadata is unavailable: $($_.Exception.Message)"
}
$manifestLines.Add("sourceCommit=$sourceCommit")
$manifestLines.Add("sourceBranch=$sourceBranch")
$manifestLines.Add("sourceDirty=$sourceDirty")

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

function Get-SqlUpgradeNames {
    if (-not (Test-Path -LiteralPath $sqlManifest)) {
        throw "SQL upgrade manifest is missing: $sqlManifest"
    }
    $names = @(Get-Content -LiteralPath $sqlManifest -Encoding UTF8 |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ -and -not $_.StartsWith('#') })
    if ($names.Count -eq 0) {
        throw 'SQL upgrade manifest is empty.'
    }
    $duplicates = @($names | Group-Object | Where-Object Count -gt 1 | ForEach-Object Name)
    if ($duplicates.Count -gt 0) {
        throw "SQL upgrade manifest contains duplicates: $($duplicates -join ', ')"
    }
    return $names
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
    $nginxConfig = Join-Path $deploy 'nginx\default.conf'
    if (-not (Test-Path $nginxConfig)) { throw 'Nginx config is missing.' }
    New-Item -ItemType Directory -Path (Join-Path $stage 'nginx') -Force | Out-Null
    Copy-Item $nginxConfig (Join-Path $stage 'nginx\default.conf')
    Add-ManifestPath 'nginx/default.conf' $nginxConfig
}

if ($Component -in @('all', 'mobile')) {
    $mobile = Join-Path $artifactRoot 'mobile'
    if (-not (Test-Path (Join-Path $mobile 'index.html'))) { throw 'Mobile artifact is missing. Run prepare-local.ps1 first.' }
    Copy-Item $mobile (Join-Path $stage 'mobile') -Recurse
    Add-ManifestPath 'mobile' $mobile
}

if ($Component -eq 'all') {
    $miniprogramTarget = Join-Path $stage 'miniprogram'
    New-Item -ItemType Directory -Path $miniprogramTarget -Force | Out-Null
    Copy-Item (Join-Path $root 'smart-admin-miniprogram\src') (Join-Path $miniprogramTarget 'src') -Recurse
    foreach ($name in @('package.json', 'package-lock.json', 'project.config.json', 'project.private.config.json', 'vite.config.js', 'index.html', 'README.md')) {
        $source = Join-Path $root "smart-admin-miniprogram\$name"
        if (Test-Path $source) { Copy-Item $source $miniprogramTarget }
    }
    Add-ManifestPath 'miniprogram-source' $miniprogramTarget
    $manifestLines.Add('miniprogram=source-only; local node_modules/uni build was unavailable, build and upload to WeChat separately')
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

if ($Component -in @('all', 'ops')) {
    $opsTarget = Join-Path $stage 'ops'
    New-Item -ItemType Directory -Path $opsTarget -Force | Out-Null
    foreach ($opsName in @('apply-update.sh', 'apply-sql-upgrade.sh', 'ops-alert-check.sh')) {
        $opsSource = Join-Path $deploy "scripts\$opsName"
        if (-not (Test-Path $opsSource)) { throw "Ops script is missing: $opsName" }
        Copy-Item $opsSource (Join-Path $opsTarget $opsName)
        Add-ManifestPath "ops/$opsName" $opsSource
    }
}

if ($IncludeSql) {
    $sqlTarget = Join-Path $stage 'sql'
    New-Item -ItemType Directory -Path $sqlTarget -Force | Out-Null
    $sqlNames = @(Get-SqlUpgradeNames)
    foreach ($sqlName in $sqlNames) {
        $sqlSource = Join-Path $root "sql\$sqlName"
        if (-not (Test-Path $sqlSource)) { throw "Required SQL file is missing: $sqlName" }
        Copy-Item $sqlSource (Join-Path $sqlTarget $sqlName)
    }
    Copy-Item $sqlManifest (Join-Path $sqlTarget 'manifest.txt')
    Add-ManifestPath 'sql' $sqlTarget
    $manifestLines.Add('sql=included; execute each file once with scripts/apply-sql-upgrade.sh after a database backup')
} else {
    $manifestLines.Add('sql=not-included; use -IncludeSql only when a database upgrade is explicitly approved')
}
$manifestLines.Add('deployHint=bash scripts/apply-update.sh /opt/hengce-quant/deploy/<package>.tar.gz')
$manifestLines.Add('verifyHint=bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud')

$releaseNotes = Join-Path $root 'docs\发布记录-20261015-V63概念板块与智能研判前向路径.md'
if (Test-Path $releaseNotes) {
    Copy-Item $releaseNotes (Join-Path $stage 'RELEASE_NOTES.md')
    Add-ManifestPath 'release-notes' $releaseNotes
}

$serverCommands = Join-Path $deploy 'SERVER_COMMANDS-20261015-V63.md'
if (Test-Path $serverCommands) {
    Copy-Item $serverCommands (Join-Path $stage 'SERVER_COMMANDS.md')
    Add-ManifestPath 'server-commands' $serverCommands
}

[System.IO.File]::WriteAllText(
    (Join-Path $stage 'manifest.txt'),
    (($manifestLines -join "`n") + "`n"),
    (New-Object System.Text.UTF8Encoding($false))
)

New-Item -ItemType Directory -Path $releaseRoot -Force | Out-Null
if (Test-Path $archive) { Remove-Item -LiteralPath $archive -Force }
tar.exe -czf $archive -C $releaseRoot 'hengce-update'
if ($LASTEXITCODE -ne 0) { throw "Archive creation failed with exit code $LASTEXITCODE" }
$archiveHash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
$checksumPath = "$archive.sha256"
[System.IO.File]::WriteAllText(
    $checksumPath,
    "$archiveHash  $(Split-Path $archive -Leaf)`n",
    (New-Object System.Text.UTF8Encoding($false))
)
Write-Host "Update package created: $archive" -ForegroundColor Green
Write-Host "SHA-256: $archiveHash" -ForegroundColor Green
Write-Host "Checksum file: $checksumPath" -ForegroundColor Green
