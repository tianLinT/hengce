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
    $requiredFiles = @(
        'docs\发布记录-20261015-V63概念板块与智能研判前向路径.md',
        'deploy\SERVER_COMMANDS-20261015-V63.md',
        'sql\quant_sql_upgrade_record_upgrade.sql',
        'sql\20260903_quant_candidate_drift_monitor_upgrade.sql',
        'sql\20260903_quant_intraday_replay_metrics_upgrade.sql',
        'sql\20260908_quant_close_confirmation_job_upgrade.sql',
        'sql\20260920_quant_research_forward_run.sql',
        'sql\20260920_quant_research_portfolio_snapshot.sql',
        'sql\20260921_quant_research_promotion_review.sql',
        'sql\20260922_quant_candidate_manual_review.sql',
        'sql\20260922_quant_pattern_manual_review.sql',
        'sql\20260922_quant_pattern_manual_review_forward.sql',
        'sql\20261010_quant_pattern_sample_task.sql',
        'sql\20261010_quant_pattern_sample_menu.sql',
        'sql\quant_concept_constituent_sync_upgrade.sql',
        'sql\20261028_quant_concept_sync_recovery_upgrade.sql'
    )
    $missing = @($requiredFiles | Where-Object { -not (Test-Path (Join-Path $root $_)) })
    if ($missing.Count -gt 0) {
        throw "Required release inputs are missing:`n$($missing -join "`n")"
    }

    $packageContent = Get-Content -LiteralPath $packageScript -Raw -Encoding UTF8
    $missingFromPackage = @()
    foreach ($relativePath in $requiredFiles) {
        if ($relativePath -notlike 'sql\*') { continue }
        $fileName = Split-Path $relativePath -Leaf
        if (-not $packageContent.Contains("'$fileName'")) {
            $missingFromPackage += $fileName
        }
    }
    if ($missingFromPackage.Count -gt 0) {
        throw "SQL files are not listed in package-update.ps1:`n$($missingFromPackage -join "`n")"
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

