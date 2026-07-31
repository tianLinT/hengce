param(
    [Parameter(Mandatory = $true)]
    [string[]]$Tables,

    [ValidateSet('Strict', 'Ignore', 'Replace')]
    [string]$ConflictMode = 'Strict',

    [string]$Where,
    [string]$Database = 'smart_admin_v3',
    [string]$User = 'root',
    [string]$HostName = '127.0.0.1',
    [int]$Port = 3306,
    [switch]$KeepSql
)

$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$releaseDir = Join-Path $root 'deploy\release'
$timestamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$baseName = "table-data-$timestamp"
$sqlPath = Join-Path $releaseDir "$baseName.sql"
$archivePath = Join-Path $releaseDir "$baseName.tar.gz"

if (-not $Tables -or $Tables.Count -eq 0) { throw 'At least one table is required.' }
foreach ($table in $Tables) {
    if ($table -notmatch '^[A-Za-z0-9_]+$') {
        throw "Invalid table name: $table"
    }
}
if ($Where -and $Tables.Count -ne 1) {
    throw 'The Where option can only be used with one table.'
}

$dump = Get-Command mysqldump -ErrorAction SilentlyContinue
if (-not $dump) { throw 'mysqldump was not found in PATH.' }
New-Item -ItemType Directory -Path $releaseDir -Force | Out-Null

$arguments = @(
    "--host=$HostName",
    "--port=$Port",
    "--user=$User",
    '--password',
    '--default-character-set=utf8mb4',
    '--single-transaction',
    '--quick',
    '--no-create-info',
    '--skip-triggers',
    '--skip-add-locks',
    '--skip-disable-keys',
    '--complete-insert',
    '--extended-insert',
    '--hex-blob',
    '--set-gtid-purged=OFF',
    "--result-file=$sqlPath"
)

switch ($ConflictMode) {
    'Ignore' { $arguments += '--insert-ignore' }
    'Replace' { $arguments += '--replace' }
}
if ($Where) { $arguments += "--where=$Where" }

Write-Host 'mysqldump will ask for the local MySQL password.' -ForegroundColor Yellow
& $dump.Source @arguments $Database @Tables
if ($LASTEXITCODE -ne 0) { throw "Table data export failed with exit code $LASTEXITCODE" }
if (-not (Test-Path $sqlPath) -or (Get-Item $sqlPath).Length -eq 0) {
    throw 'Table data export produced an empty file.'
}

if (Test-Path $archivePath) { Remove-Item -LiteralPath $archivePath -Force }
tar.exe -czf $archivePath -C $releaseDir "$baseName.sql"
if ($LASTEXITCODE -ne 0) { throw "Archive creation failed with exit code $LASTEXITCODE" }
if (-not $KeepSql) { Remove-Item -LiteralPath $sqlPath -Force }

Write-Host "Tables: $($Tables -join ', ')" -ForegroundColor Green
Write-Host "Conflict mode: $ConflictMode" -ForegroundColor Green
Write-Host "Migration package: $archivePath" -ForegroundColor Green