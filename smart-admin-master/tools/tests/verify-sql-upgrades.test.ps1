$ErrorActionPreference = 'Stop'

$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$auditScript = Join-Path $root 'tools\verify-sql-upgrades.ps1'
$hostExecutable = (Get-Process -Id $PID).Path
$systemTemp = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
$fixtureRoot = Join-Path $systemTemp ("hengce-sql-audit-test-" + [Guid]::NewGuid().ToString('N'))
$sqlDirectory = Join-Path $fixtureRoot 'sql'
$manifestPath = Join-Path $fixtureRoot 'manifest.txt'
$recordsPath = Join-Path $fixtureRoot 'records.json'

function Assert-Equal {
    param([object]$Expected, [object]$Actual, [string]$Message)
    if ($Expected -ne $Actual) {
        throw "$Message Expected=[$Expected] Actual=[$Actual]"
    }
}

function Assert-Contains {
    param([string]$Text, [string]$Expected, [string]$Message)
    if (-not $Text.Contains($Expected)) {
        throw "$Message Missing=[$Expected] Output=[$Text]"
    }
}

function Invoke-AuditProcess {
    param([switch]$LocalOnly)
    $arguments = @(
        '-NoProfile',
        '-File', $auditScript,
        '-ManifestPath', $manifestPath,
        '-SqlDirectory', $sqlDirectory
    )
    if (-not $LocalOnly) {
        $arguments += @('-RecordsJsonPath', $recordsPath)
    }
    $output = (& $hostExecutable @arguments 2>&1 | Out-String)
    return [pscustomobject]@{
        ExitCode = $LASTEXITCODE
        Output = $output
    }
}

function Write-Records {
    param([object[]]$Records)
    $json = ConvertTo-Json -InputObject @($Records) -Depth 5
    [System.IO.File]::WriteAllText($recordsPath, $json, (New-Object System.Text.UTF8Encoding($false)))
}

$passed = 0
try {
    New-Item -ItemType Directory -Path $sqlDirectory -Force | Out-Null
    [System.IO.File]::WriteAllText($manifestPath, "sample.sql`n", (New-Object System.Text.UTF8Encoding($false)))
    $sqlPath = Join-Path $sqlDirectory 'sample.sql'
    [System.IO.File]::WriteAllText($sqlPath, "SELECT 1;`n", (New-Object System.Text.UTF8Encoding($false)))
    $checksum = (Get-FileHash -LiteralPath $sqlPath -Algorithm SHA256).Hash.ToLowerInvariant()

    Write-Records @([pscustomobject]@{
        recordId = 1; scriptName = 'sample.sql'; scriptChecksum = $checksum;
        executeStatus = 'SUCCESS'; finishTime = '2026-10-29 18:00:00'
    })
    $result = Invoke-AuditProcess
    Assert-Equal 0 $result.ExitCode 'Matching checksum must pass.'
    Assert-Contains $result.Output '[MATCH] sample.sql' 'Matching result must be explicit.'
    $passed++

    Write-Records @()
    $result = Invoke-AuditProcess
    Assert-Equal 1 $result.ExitCode 'Missing execution record must fail.'
    Assert-Contains $result.Output '[NOT_APPLIED] sample.sql' 'Missing execution record must be classified.'
    $passed++

    Write-Records @([pscustomobject]@{
        recordId = 2; scriptName = 'sample.sql'; scriptChecksum = ('0' * 64);
        executeStatus = 'SUCCESS'; finishTime = '2026-10-29 18:01:00'
    })
    $result = Invoke-AuditProcess
    Assert-Equal 1 $result.ExitCode 'Checksum drift must fail.'
    Assert-Contains $result.Output '[CHECKSUM_DRIFT] sample.sql' 'Checksum drift must be classified.'
    $passed++

    Write-Records @(
        [pscustomobject]@{
            recordId = 3; scriptName = 'sample.sql'; scriptChecksum = $checksum;
            executeStatus = 'SUCCESS'; finishTime = '2026-10-29 18:02:00'
        },
        [pscustomobject]@{
            recordId = 4; scriptName = 'sample.sql'; scriptChecksum = $checksum;
            executeStatus = 'FAILED'; message = 'simulated failure'
        }
    )
    $result = Invoke-AuditProcess
    Assert-Equal 1 $result.ExitCode 'Latest failed execution must fail even after an older success.'
    Assert-Contains $result.Output '[LATEST_FAILED] sample.sql' 'Latest failure must be classified.'
    $passed++

    Write-Records @([pscustomobject]@{
        recordId = 5; scriptName = 'sample.sql'; scriptChecksum = $checksum;
        executeStatus = 'RUNNING'; startTime = '2026-10-29 18:03:00'
    })
    $result = Invoke-AuditProcess
    Assert-Equal 1 $result.ExitCode 'Incomplete execution must fail.'
    Assert-Contains $result.Output '[LATEST_INCOMPLETE] sample.sql' 'Incomplete execution must be classified.'
    $passed++

    $result = Invoke-AuditProcess -LocalOnly
    Assert-Equal 0 $result.ExitCode 'Local-only manifest validation must pass when files exist.'
    Assert-Contains $result.Output '[LOCAL_ONLY]' 'Local-only mode must not claim database verification.'
    $passed++

    Remove-Item -LiteralPath $sqlPath -Force
    $result = Invoke-AuditProcess -LocalOnly
    Assert-Equal 1 $result.ExitCode 'Missing local SQL file must fail.'
    Assert-Contains $result.Output 'SQL file listed in manifest is missing' 'Missing file reason must be explicit.'
    $passed++

    Write-Host "SQL upgrade audit tests passed: $passed" -ForegroundColor Green
} finally {
    $resolvedFixture = [System.IO.Path]::GetFullPath($fixtureRoot)
    if ($resolvedFixture.StartsWith($systemTemp, [System.StringComparison]::OrdinalIgnoreCase) -and
        $resolvedFixture -ne $systemTemp -and (Test-Path -LiteralPath $resolvedFixture)) {
        Remove-Item -LiteralPath $resolvedFixture -Recurse -Force
    }
}
