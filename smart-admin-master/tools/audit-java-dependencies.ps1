param(
    [string]$PomPath = (Join-Path (Split-Path $PSScriptRoot -Parent) 'smart-admin-api-java8-springboot2\pom.xml')
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $PomPath)) {
    throw "Maven parent POM not found: $PomPath"
}

[xml]$pom = Get-Content -LiteralPath $PomPath -Raw -Encoding UTF8

function Get-PomProperty {
    param([string]$Name)
    $node = $pom.SelectSingleNode("/*[local-name()='project']/*[local-name()='properties']/*[local-name()='$Name']")
    if ($null -eq $node -or [string]::IsNullOrWhiteSpace($node.InnerText)) {
        throw "Missing Maven property: $Name"
    }
    return $node.InnerText.Trim()
}

function Assert-MinimumVersion {
    param(
        [string]$Property,
        [version]$Minimum,
        [string]$Reason
    )
    $actualText = Get-PomProperty $Property
    $actual = $null
    if (-not [version]::TryParse($actualText, [ref]$actual)) {
        throw "Invalid version in $Property`: $actualText"
    }
    if ($actual -lt $Minimum) {
        throw "$Property=$actualText is below security baseline $Minimum. $Reason"
    }
    Write-Host "[OK] $Property=$actualText (minimum $Minimum)" -ForegroundColor Green
}

Assert-MinimumVersion 'fastjson.version' ([version]'2.0.65') 'Fastjson 2.0.65 closes an AutoType authorization bypass.'
Assert-MinimumVersion 'commons-text.version' ([version]'1.10.0') 'Commons Text 1.10.0 changes unsafe interpolation defaults for CVE-2022-42889.'
Assert-MinimumVersion 'bcprov.version' ([version]'1.80.2') 'Older Bouncy Castle providers contain published cryptographic and denial-of-service fixes.'

$legacyBc = $pom.SelectNodes("//*[local-name()='dependency']/*[local-name()='artifactId' and normalize-space(text())='bcprov-jdk15on']")
if ($legacyBc.Count -gt 0) {
    throw 'End-of-life Bouncy Castle artifact bcprov-jdk15on is not allowed; use bcprov-jdk18on for Java 8+.'
}

$modernBc = $pom.SelectNodes("//*[local-name()='dependency']/*[local-name()='artifactId' and normalize-space(text())='bcprov-jdk18on']")
if ($modernBc.Count -eq 0) {
    throw 'Required Bouncy Castle Java 8+ artifact bcprov-jdk18on is missing.'
}

Write-Host '[WARN] Java 8, Spring Boot 2.7 and AWS SDK 1.x require a separate runtime migration; this baseline does not hide that residual risk.' -ForegroundColor Yellow
Write-Host 'Java dependency security baseline passed.' -ForegroundColor Green
