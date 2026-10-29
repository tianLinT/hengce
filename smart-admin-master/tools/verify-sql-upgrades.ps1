param(
    [string]$ManifestPath = (Join-Path (Split-Path $PSScriptRoot -Parent) 'deploy\sql-upgrade-manifest.txt'),
    [string]$SqlDirectory = (Join-Path (Split-Path $PSScriptRoot -Parent) 'sql'),
    [string]$RecordsJsonPath,
    [string]$DatabaseHost,
    [int]$DatabasePort = 3306,
    [string]$DatabaseName,
    [string]$DatabaseUser,
    [string]$DatabasePasswordEnvironmentVariable = 'SMART_ADMIN_DB_PASSWORD',
    [string]$MySqlCommand = 'mysql',
    [switch]$RequireDatabase
)

$ErrorActionPreference = 'Stop'

function Read-SqlUpgradeManifest {
    if (-not (Test-Path -LiteralPath $ManifestPath)) {
        throw "SQL upgrade manifest is missing: $ManifestPath"
    }
    $names = @(Get-Content -LiteralPath $ManifestPath -Encoding UTF8 |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ -and -not $_.StartsWith('#') })
    if ($names.Count -eq 0) {
        throw 'SQL upgrade manifest is empty.'
    }
    $duplicates = @($names | Group-Object | Where-Object Count -gt 1 | ForEach-Object Name)
    if ($duplicates.Count -gt 0) {
        throw "SQL upgrade manifest contains duplicate entries: $($duplicates -join ', ')"
    }
    foreach ($name in $names) {
        if ([System.IO.Path]::GetFileName($name) -ne $name -or
            [System.IO.Path]::GetExtension($name) -ne '.sql') {
            throw "Invalid SQL manifest entry (file name only, .sql required): $name"
        }
    }
    return $names
}

function Get-LocalSqlEntries {
    param([string[]]$Names)
    $entries = New-Object System.Collections.Generic.List[object]
    foreach ($name in $Names) {
        $path = Join-Path $SqlDirectory $name
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
            throw "SQL file listed in manifest is missing: $path"
        }
        $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
        $entries.Add([pscustomobject]@{
            ScriptName = $name
            Checksum = $hash
            Path = $path
        })
    }
    return $entries.ToArray()
}

function Convert-ToAuditRecord {
    param([object]$Record)
    $recordId = if ($null -ne $Record.recordId) { $Record.recordId } else { $Record.record_id }
    $scriptName = if ($null -ne $Record.scriptName) { $Record.scriptName } else { $Record.script_name }
    $scriptChecksum = if ($null -ne $Record.scriptChecksum) { $Record.scriptChecksum } else { $Record.script_checksum }
    $executeStatus = if ($null -ne $Record.executeStatus) { $Record.executeStatus } else { $Record.execute_status }
    if ($null -eq $recordId -or [string]::IsNullOrWhiteSpace([string]$scriptName) -or
        [string]::IsNullOrWhiteSpace([string]$scriptChecksum) -or
        [string]::IsNullOrWhiteSpace([string]$executeStatus)) {
        throw 'SQL upgrade record is missing recordId, scriptName, scriptChecksum or executeStatus.'
    }
    return [pscustomobject]@{
        RecordId = [long]$recordId
        ScriptName = ([string]$scriptName).Trim()
        ScriptChecksum = ([string]$scriptChecksum).Trim().ToLowerInvariant()
        ExecuteStatus = ([string]$executeStatus).Trim().ToUpperInvariant()
        StartTime = [string]$(if ($null -ne $Record.startTime) { $Record.startTime } else { $Record.start_time })
        FinishTime = [string]$(if ($null -ne $Record.finishTime) { $Record.finishTime } else { $Record.finish_time })
        Message = [string]$Record.message
    }
}

function Read-RecordsFromJson {
    if (-not (Test-Path -LiteralPath $RecordsJsonPath -PathType Leaf)) {
        throw "Offline SQL upgrade record JSON is missing: $RecordsJsonPath"
    }
    $content = Get-Content -LiteralPath $RecordsJsonPath -Raw -Encoding UTF8
    if ([string]::IsNullOrWhiteSpace($content)) {
        return @()
    }
    $parsed = $content | ConvertFrom-Json
    return @($parsed | ForEach-Object { Convert-ToAuditRecord $_ })
}

function Read-RecordsFromDatabase {
    $mysql = Get-Command $MySqlCommand -ErrorAction SilentlyContinue
    if ($null -eq $mysql) {
        throw "MySQL client is unavailable: $MySqlCommand"
    }
    $query = @'
SELECT record_id,
       script_name,
       script_checksum,
       execute_status,
       COALESCE(DATE_FORMAT(start_time, '%Y-%m-%d %H:%i:%s'), ''),
       COALESCE(DATE_FORMAT(finish_time, '%Y-%m-%d %H:%i:%s'), ''),
       COALESCE(REPLACE(REPLACE(message, CHAR(9), ' '), CHAR(10), ' '), '')
FROM t_quant_sql_upgrade_record
ORDER BY record_id;
'@
    $arguments = @(
        '--batch',
        '--raw',
        '--skip-column-names',
        '--default-character-set=utf8mb4',
        "--host=$DatabaseHost",
        "--port=$DatabasePort",
        "--user=$DatabaseUser",
        $DatabaseName,
        "--execute=$query"
    )
    $previousPassword = [Environment]::GetEnvironmentVariable('MYSQL_PWD', 'Process')
    $password = if ([string]::IsNullOrWhiteSpace($DatabasePasswordEnvironmentVariable)) {
        $null
    } else {
        [Environment]::GetEnvironmentVariable($DatabasePasswordEnvironmentVariable, 'Process')
    }
    try {
        if ($null -ne $password) {
            [Environment]::SetEnvironmentVariable('MYSQL_PWD', $password, 'Process')
        }
        $output = @(& $mysql.Source @arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        [Environment]::SetEnvironmentVariable('MYSQL_PWD', $previousPassword, 'Process')
    }
    if ($exitCode -ne 0) {
        $message = (($output | ForEach-Object { [string]$_ }) -join ' ').Trim()
        throw "Read-only SQL upgrade query failed with exit code $exitCode. $message"
    }

    $records = New-Object System.Collections.Generic.List[object]
    foreach ($lineValue in $output) {
        $line = [string]$lineValue
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $columns = $line.Split([char]9)
        if ($columns.Count -ne 7) {
            throw "Unexpected column count from SQL upgrade record query: $line"
        }
        $records.Add([pscustomobject]@{
            RecordId = [long]$columns[0]
            ScriptName = $columns[1].Trim()
            ScriptChecksum = $columns[2].Trim().ToLowerInvariant()
            ExecuteStatus = $columns[3].Trim().ToUpperInvariant()
            StartTime = $columns[4]
            FinishTime = $columns[5]
            Message = $columns[6]
        })
    }
    return $records.ToArray()
}

function Test-DatabaseParameters {
    $values = @($DatabaseHost, $DatabaseName, $DatabaseUser)
    $provided = @($values | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }).Count
    if ($provided -ne 0 -and $provided -ne $values.Count) {
        throw 'DatabaseHost, DatabaseName and DatabaseUser must be supplied together.'
    }
    return $provided -eq $values.Count
}

$manifestNames = @(Read-SqlUpgradeManifest)
$localEntries = @(Get-LocalSqlEntries $manifestNames)
$databaseRequested = Test-DatabaseParameters

if (-not [string]::IsNullOrWhiteSpace($RecordsJsonPath) -and $databaseRequested) {
    throw 'RecordsJsonPath cannot be combined with live database parameters.'
}

if ([string]::IsNullOrWhiteSpace($RecordsJsonPath) -and -not $databaseRequested) {
    if ($RequireDatabase) {
        throw 'Database verification is required, but no database connection parameters were supplied.'
    }
    foreach ($entry in $localEntries) {
        Write-Host "[LOCAL] $($entry.ScriptName) sha256=$($entry.Checksum)"
    }
    Write-Host "[LOCAL_ONLY] $($localEntries.Count) SQL files match the shared release manifest; database execution records were not checked." -ForegroundColor Yellow
    return
}

$records = if (-not [string]::IsNullOrWhiteSpace($RecordsJsonPath)) {
    @(Read-RecordsFromJson)
} else {
    @(Read-RecordsFromDatabase)
}

$issues = New-Object System.Collections.Generic.List[string]
foreach ($entry in $localEntries) {
    $scriptRecords = @($records | Where-Object ScriptName -eq $entry.ScriptName | Sort-Object RecordId)
    if ($scriptRecords.Count -eq 0) {
        $status = 'NOT_APPLIED'
        $detail = 'no execution record'
    } else {
        $latest = $scriptRecords[-1]
        $latestSuccess = @($scriptRecords | Where-Object ExecuteStatus -eq 'SUCCESS') | Select-Object -Last 1
        if ($latest.ExecuteStatus -eq 'FAILED') {
            $status = 'LATEST_FAILED'
            $detail = "recordId=$($latest.RecordId); message=$($latest.Message)"
        } elseif ($latest.ExecuteStatus -notin @('SUCCESS', 'SKIPPED')) {
            $status = 'LATEST_INCOMPLETE'
            $detail = "recordId=$($latest.RecordId); latestStatus=$($latest.ExecuteStatus); startTime=$($latest.StartTime)"
        } elseif ($null -eq $latestSuccess) {
            $status = 'NOT_APPLIED'
            $detail = "latestStatus=$($latest.ExecuteStatus); no SUCCESS record"
        } elseif ($latestSuccess.ScriptChecksum -ne $entry.Checksum) {
            $status = 'CHECKSUM_DRIFT'
            $detail = "local=$($entry.Checksum); database=$($latestSuccess.ScriptChecksum); recordId=$($latestSuccess.RecordId)"
        } else {
            $status = 'MATCH'
            $detail = "recordId=$($latestSuccess.RecordId); finishTime=$($latestSuccess.FinishTime)"
        }
    }
    $color = if ($status -eq 'MATCH') { 'Green' } else { 'Red' }
    Write-Host "[$status] $($entry.ScriptName) - $detail" -ForegroundColor $color
    if ($status -ne 'MATCH') {
        $issues.Add("$($entry.ScriptName):$status")
    }
}

$manifestLookup = @{}
foreach ($name in $manifestNames) { $manifestLookup[$name] = $true }
$extraRecordNames = @($records | Where-Object { -not $manifestLookup.ContainsKey($_.ScriptName) } |
    Select-Object -ExpandProperty ScriptName -Unique)
if ($extraRecordNames.Count -gt 0) {
    Write-Host "[INFO] Ignored $($extraRecordNames.Count) historical record script(s) outside the current release manifest." -ForegroundColor DarkGray
}

if ($issues.Count -gt 0) {
    throw "SQL upgrade read-only audit failed: $($issues -join ', ')"
}
Write-Host "SQL upgrade read-only audit passed: $($localEntries.Count) scripts match database SUCCESS records." -ForegroundColor Green
