param(
    [string]$StartDate = "2022-01-01",
    [string]$EndDate = "",
    [string]$PythonCommand = "python",
    [ValidateSet("Ridge", "LightGBMCompare")]
    [string]$Mode = "Ridge"
)

$ErrorActionPreference = "Stop"
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$configPath = Join-Path $projectRoot "smart-admin-api-java8-springboot2/sa-base/src/main/resources/dev/sa-base.yaml"
$trainerName = if ($Mode -eq "LightGBMCompare") {
    "compare_lightgbm_challenger.py"
} else {
    "train_ridge_challenger.py"
}
$trainerPath = Join-Path $PSScriptRoot $trainerName

function Resolve-ConfigValue([string]$value) {
    $resolved = $value.Trim().Trim('"').Trim("'")
    if ($resolved -match '^\$\{([^:}]+):([^}]*)\}$') {
        $environmentValue = [Environment]::GetEnvironmentVariable($matches[1])
        if ($environmentValue) {
            return $environmentValue
        }
        return $matches[2]
    }
    return $resolved
}

$config = Get-Content -Path $configPath -Raw
$urlMatch = [regex]::Match($config, 'url:\s*(jdbc:(?:p6spy:)?mysql://[^\r\n]+)')
if (-not $urlMatch.Success) {
    throw "无法从开发配置解析MySQL URL"
}
$dataSourceConfig = $config.Substring($urlMatch.Index)
$userMatch = [regex]::Match($dataSourceConfig, 'username:\s*([^\r\n]+)')
$passwordMatch = [regex]::Match($dataSourceConfig, 'password:\s*([^\r\n]+)')
if (-not $userMatch.Success -or -not $passwordMatch.Success) {
    throw "无法从开发配置解析MySQL账号"
}

$jdbcUrl = Resolve-ConfigValue $urlMatch.Groups[1].Value
$address = $jdbcUrl -replace '^jdbc:(?:p6spy:)?mysql://', ''
$hostAndDatabase = $address.Split('?')[0]
$slash = $hostAndDatabase.IndexOf('/')
if ($slash -le 0) {
    throw "MySQL URL缺少数据库名"
}
$hostPort = $hostAndDatabase.Substring(0, $slash)
$database = $hostAndDatabase.Substring($slash + 1)
$colon = $hostPort.LastIndexOf(':')

$env:QUANT_DB_HOST = if ($colon -gt 0) { $hostPort.Substring(0, $colon) } else { $hostPort }
$env:QUANT_DB_PORT = if ($colon -gt 0) { $hostPort.Substring($colon + 1) } else { "3306" }
$env:QUANT_DB_NAME = $database
$env:QUANT_DB_USER = Resolve-ConfigValue $userMatch.Groups[1].Value
$env:QUANT_DB_PASSWORD = Resolve-ConfigValue $passwordMatch.Groups[1].Value
$previousPythonEncoding = $env:PYTHONIOENCODING
$env:PYTHONIOENCODING = "utf-8"

$arguments = @($trainerPath, "--start-date", $StartDate)
if ($EndDate) {
    $arguments += @("--end-date", $EndDate)
}

Write-Host "使用本地开发数据库执行 $Mode 只读训练：$($env:QUANT_DB_HOST):$($env:QUANT_DB_PORT)/$($env:QUANT_DB_NAME)"
try {
    & $PythonCommand @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "训练脚本执行失败，退出码：$LASTEXITCODE"
    }
} finally {
    Remove-Item Env:QUANT_DB_PASSWORD -ErrorAction SilentlyContinue
    if ($null -eq $previousPythonEncoding) {
        Remove-Item Env:PYTHONIOENCODING -ErrorAction SilentlyContinue
    } else {
        $env:PYTHONIOENCODING = $previousPythonEncoding
    }
}
