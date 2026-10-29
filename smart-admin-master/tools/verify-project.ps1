param(
    [ValidateSet('Quick', 'Full')]
    [string]$Mode = 'Quick',
    [switch]$SkipPc,
    [switch]$SkipAkshare,
    [switch]$SkipReleaseCheck
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$backendDir = Join-Path $root 'smart-admin-api-java8-springboot2'
$pcDir = Join-Path $root 'smart-admin-web-javascript'
$akshareDir = Join-Path $root 'akshare-service'
$packageScript = Join-Path $root 'deploy\scripts\package-update.ps1'
$sqlUpgradeManifest = Join-Path $root 'deploy\sql-upgrade-manifest.txt'
$sqlUpgradeAuditScript = Join-Path $root 'tools\verify-sql-upgrades.ps1'
$sqlUpgradeAuditTestScript = Join-Path $root 'tools\tests\verify-sql-upgrades.test.ps1'
$javaDependencyAuditScript = Join-Path $root 'tools\audit-java-dependencies.ps1'

function Resolve-RequiredCommand {
    param([string[]]$Names)
    foreach ($name in $Names) {
        $command = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $command) {
            return $command.Source
        }
    }
    throw "Required command is unavailable: $($Names -join ', ')"
}

function Invoke-NativeStep {
    param(
        [string]$Name,
        [string]$WorkingDirectory,
        [scriptblock]$Action
    )
    Write-Host "`n=== $Name ===" -ForegroundColor Cyan
    Push-Location $WorkingDirectory
    try {
        & $Action
        if ($LASTEXITCODE -ne 0) {
            throw "$Name failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
    Write-Host "[OK] $Name" -ForegroundColor Green
}

function Test-ReleaseInputs {
    Write-Host "`n=== Release input completeness ===" -ForegroundColor Cyan
    & $sqlUpgradeAuditTestScript
    & $sqlUpgradeAuditScript -ManifestPath $sqlUpgradeManifest -SqlDirectory (Join-Path $root 'sql')
    $sqlNames = @(Get-Content -LiteralPath $sqlUpgradeManifest -Encoding UTF8 |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ -and -not $_.StartsWith('#') })
    $requiredFiles = @(
        'docs\发布记录-20261015-V63概念板块与智能研判前向路径.md',
        'deploy\SERVER_COMMANDS-20261015-V63.md',
        'deploy\sql-upgrade-manifest.txt'
    )
    $requiredFiles += @($sqlNames | ForEach-Object { "sql\$_" })
    $missing = @($requiredFiles | Where-Object { -not (Test-Path (Join-Path $root $_)) })
    if ($missing.Count -gt 0) {
        throw "Required release inputs are missing:`n$($missing -join "`n")"
    }

    $packageContent = Get-Content -LiteralPath $packageScript -Raw -Encoding UTF8
    if (-not $packageContent.Contains('sql-upgrade-manifest.txt') -or
        -not $packageContent.Contains('Get-SqlUpgradeNames')) {
        throw 'package-update.ps1 does not consume the shared SQL upgrade manifest.'
    }
    Write-Host '[OK] Release notes, server commands, SQL files and package list are complete.' -ForegroundColor Green
}

Write-Host "`n=== Java dependency security baseline ===" -ForegroundColor Cyan
& $javaDependencyAuditScript
Write-Host '[OK] Java dependency security baseline' -ForegroundColor Green

$maven = Resolve-RequiredCommand @('mvn.cmd', 'mvn')
if ($Mode -eq 'Full') {
    Invoke-NativeStep 'Backend full regression' $backendDir {
        & $maven '-pl' 'sa-admin' '-am' 'test'
    }
} else {
    Invoke-NativeStep 'Backend base security and lock regression' $backendDir {
        & $maven '-pl' 'sa-base' '-Dtest=SmartJobExecutorTest,ApiEncryptServiceCompatibilityTest' 'test'
    }
    $quickTests = @(
        'QuantCandidateServiceTest',
        'QuantCandidateRankSnapshotServiceTest',
        'QuantCandidateEvidenceServiceTest',
        'QuantDecisionEngineTest',
        'QuantFactorScoreSnapshotServiceTest',
        'QuantFactorLayerValidationServiceTest',
        'QuantStrategyVersionServiceTest',
        'QuantPatternAnalysisEngineTest',
        'QuantOpsHealthServiceTest',
        'QuantSecurityConceptSyncServiceTest'
    ) -join ','
    Invoke-NativeStep 'Backend recommendation quick regression' $backendDir {
        & $maven '-pl' 'sa-admin' "-Dtest=$quickTests" 'test'
    }
}

if (-not $SkipPc) {
    $node = Resolve-RequiredCommand @('node.exe', 'node')
    $viteCli = Join-Path $pcDir 'node_modules\vite\bin\vite.js'
    if (-not (Test-Path $viteCli)) {
        throw 'PC dependencies are missing. Install the lockfile dependencies in smart-admin-web-javascript before verification.'
    }
    Invoke-NativeStep 'PC test build' $pcDir {
        & $node $viteCli 'build' '--base=/admin/' '--mode' 'test'
    }
}

if (-not $SkipAkshare) {
    $pythonCandidates = @(
        (Join-Path $akshareDir '.venv\Scripts\python.exe'),
        (Join-Path $akshareDir '.venv/bin/python')
    )
    $python = $pythonCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
    if ([string]::IsNullOrWhiteSpace($python)) {
        throw 'AKShare virtual environment is missing. Create akshare-service/.venv and install requirements.txt, or use -SkipAkshare for a temporary partial check.'
    }
    Invoke-NativeStep 'AKShare unit tests' $akshareDir {
        & $python '-m' 'unittest' 'discover' '-s' 'tests' '-p' 'test_*.py' '-v'
    }
}

if (-not $SkipReleaseCheck) {
    Test-ReleaseInputs
}

Write-Host "`nAll selected checks passed. Mode=$Mode" -ForegroundColor Green

