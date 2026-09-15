@echo off
setlocal EnableExtensions
chcp 65001 >nul
cd /d "%~dp0"

set "AKSHARE_ROOT=%CD%"
set "AKSHARE_PYTHON=%CD%\.venv\Scripts\python.exe"
set "WINDOWS_POWERSHELL=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
set "AKSHARE_LOG_DIR=%CD%\logs"
set "AKSHARE_STDOUT=%AKSHARE_LOG_DIR%\akshare-service.out.log"
set "AKSHARE_STDERR=%AKSHARE_LOG_DIR%\akshare-service.error.log"
set "AKSHARE_HEALTH=http://127.0.0.1:18081/health"

if not exist "%AKSHARE_PYTHON%" (
  echo [ERROR] Virtual environment Python was not found:
  echo         %AKSHARE_PYTHON%
  echo         Create .venv and install requirements first.
  goto :failed
)

if not exist "%WINDOWS_POWERSHELL%" (
  echo [ERROR] Windows PowerShell was not found:
  echo         %WINDOWS_POWERSHELL%
  goto :failed
)

if not exist "%AKSHARE_LOG_DIR%" mkdir "%AKSHARE_LOG_DIR%"

echo Checking Python dependencies...
"%AKSHARE_PYTHON%" -c "import akshare, baostock, fastapi, pandas, uvicorn" >nul 2>&1
if errorlevel 1 (
  echo [ERROR] AKShare Python dependencies are incomplete.
  echo         Run: .venv\Scripts\python.exe -m pip install -r requirements.txt
  goto :failed
)

echo [1/4] Stopping the existing AKShare service...
"%WINDOWS_POWERSHELL%" -NoProfile -ExecutionPolicy Bypass -Command ^
  "$owners = @();" ^
  "try { $owners = @(Get-NetTCPConnection -LocalPort 18081 -State Listen -ErrorAction Stop | Select-Object -ExpandProperty OwningProcess -Unique) }" ^
  "catch { $owners = @(netstat -ano -p TCP | Select-String '^\s*TCP\s+\S+:18081\s+\S+\s+LISTENING\s+(\d+)\s*$' | ForEach-Object { [int]$_.Matches[0].Groups[1].Value } | Sort-Object -Unique) };" ^
  "foreach ($ownerId in $owners) { Stop-Process -Id $ownerId -Force -ErrorAction Stop };" ^
  "if ($owners.Count -gt 0) { Write-Host ('      Stopped PID: ' + ($owners -join ', ')) } else { Write-Host '      No running AKShare process was found.' }"
if errorlevel 1 (
  echo [ERROR] Failed to stop the existing AKShare service.
  goto :failed
)

"%WINDOWS_POWERSHELL%" -NoProfile -Command "Start-Sleep -Seconds 1"

echo [2/4] Checking port 18081...
"%WINDOWS_POWERSHELL%" -NoProfile -ExecutionPolicy Bypass -Command ^
  "$owners = @();" ^
  "try { $owners = @(Get-NetTCPConnection -LocalPort 18081 -State Listen -ErrorAction Stop | Select-Object -ExpandProperty OwningProcess -Unique) }" ^
  "catch { $owners = @(netstat -ano -p TCP | Select-String '^\s*TCP\s+\S+:18081\s+\S+\s+LISTENING\s+(\d+)\s*$' | ForEach-Object { [int]$_.Matches[0].Groups[1].Value } | Sort-Object -Unique) };" ^
  "if ($owners.Count -gt 0) { Write-Host ('[ERROR] Port 18081 is still occupied by PID: ' + ($owners -join ', ')); exit 1 }"
if errorlevel 1 goto :failed

echo [3/4] Starting AKShare in the background...
start "" /b "%AKSHARE_PYTHON%" -u -m app.main > "%AKSHARE_STDOUT%" 2> "%AKSHARE_STDERR%"
if errorlevel 1 (
  echo [ERROR] Failed to start AKShare.
  goto :show_logs
)

echo [4/4] Waiting for the health endpoint...
"%WINDOWS_POWERSHELL%" -NoProfile -ExecutionPolicy Bypass -Command ^
  "$ok = $false;" ^
  "for ($i = 1; $i -le 20; $i++) {" ^
  "  try { Invoke-WebRequest -UseBasicParsing -Uri $env:AKSHARE_HEALTH -TimeoutSec 2 | Out-Null; $ok = $true; break } catch { Start-Sleep -Seconds 1 }" ^
  "};" ^
  "if (-not $ok) { exit 1 }"
if errorlevel 1 (
  echo [ERROR] AKShare did not become healthy within 20 seconds.
  goto :show_logs
)

echo.
echo [OK] AKShare restarted successfully.
echo      Health: http://127.0.0.1:18081/health
echo      Docs:   http://127.0.0.1:18081/docs
echo      Logs:   %AKSHARE_LOG_DIR%
goto :done

:show_logs
echo.
echo ----- stderr (last 30 lines) -----
"%WINDOWS_POWERSHELL%" -NoProfile -Command "if (Test-Path $env:AKSHARE_STDERR) { Get-Content -Path $env:AKSHARE_STDERR -Tail 30 }"

:failed
echo.
echo AKShare restart failed.
if /I not "%~1"=="--no-pause" pause
exit /b 1

:done
if /I not "%~1"=="--no-pause" pause
exit /b 0
