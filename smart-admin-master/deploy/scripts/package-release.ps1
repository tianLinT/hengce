$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$deploy = Join-Path $root 'deploy'
$releaseRoot = Join-Path $deploy 'release'
$stage = Join-Path $releaseRoot 'hengce-quant'
$archive = Join-Path $releaseRoot 'hengce-quant-server.tar.gz'

if (-not (Test-Path (Join-Path $deploy 'artifacts\backend.jar'))) {
    throw 'Run prepare-local.ps1 before packaging.'
}
if (-not (Test-Path (Join-Path $deploy 'backups\smart_admin_v3.sql'))) {
    throw 'Run export-database.ps1 before the first deployment package.'
}

if (Test-Path $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
New-Item -ItemType Directory -Path (Join-Path $stage 'deploy') -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $stage 'akshare-service') -Force | Out-Null

Copy-Item (Join-Path $deploy 'docker-compose.yml') (Join-Path $stage 'deploy')
Copy-Item (Join-Path $deploy '.env.example') (Join-Path $stage 'deploy')
Copy-Item (Join-Path $deploy 'nginx') (Join-Path $stage 'deploy\nginx') -Recurse
Copy-Item (Join-Path $deploy 'scripts') (Join-Path $stage 'deploy\scripts') -Recurse
Copy-Item (Join-Path $deploy 'artifacts') (Join-Path $stage 'deploy\artifacts') -Recurse
Copy-Item (Join-Path $deploy 'backups') (Join-Path $stage 'deploy\backups') -Recurse
Copy-Item (Join-Path $deploy 'README.md') (Join-Path $stage 'deploy')

Copy-Item (Join-Path $root 'akshare-service\app') (Join-Path $stage 'akshare-service\app') -Recurse
Copy-Item (Join-Path $root 'akshare-service\requirements.txt') (Join-Path $stage 'akshare-service')
Copy-Item (Join-Path $root 'akshare-service\application.yaml') (Join-Path $stage 'akshare-service')
Copy-Item (Join-Path $root 'akshare-service\Dockerfile') (Join-Path $stage 'akshare-service')

if (Test-Path $archive) { Remove-Item -LiteralPath $archive -Force }
tar.exe -czf $archive -C $releaseRoot 'hengce-quant'
if ($LASTEXITCODE -ne 0) { throw "Archive creation failed with exit code $LASTEXITCODE" }
Write-Host "Release package created: $archive" -ForegroundColor Green