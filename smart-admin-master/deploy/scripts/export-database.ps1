param(
    [string]$Database = 'smart_admin_v3',
    [string]$User = 'root',
    [string]$HostName = '127.0.0.1',
    [int]$Port = 3306
)

$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$backupDir = Join-Path $root 'deploy\backups'
$output = Join-Path $backupDir "$Database.sql"
New-Item -ItemType Directory -Path $backupDir -Force | Out-Null

$dump = Get-Command mysqldump -ErrorAction SilentlyContinue
if (-not $dump) { throw 'mysqldump was not found in PATH.' }

Write-Host 'mysqldump will ask for the local MySQL password.' -ForegroundColor Yellow
& $dump.Source `
    --host=$HostName `
    --port=$Port `
    --user=$User `
    --password `
    --default-character-set=utf8mb4 `
    --single-transaction `
    --quick `
    --routines `
    --events `
    --triggers `
    --hex-blob `
    --set-gtid-purged=OFF `
    --result-file=$output `
    $Database

if ($LASTEXITCODE -ne 0) { throw "Database export failed with exit code $LASTEXITCODE" }
if ((Get-Item $output).Length -eq 0) { throw 'Database export produced an empty file.' }
Write-Host "Database exported: $output" -ForegroundColor Green