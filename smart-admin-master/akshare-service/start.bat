@echo off
setlocal EnableExtensions
chcp 65001 >nul
cd /d "%~dp0"

rem Use the full restart flow so dependency, port, health and log errors remain visible.
call "%~dp0restart-akshare.bat" --no-pause
set "AKSHARE_EXIT_CODE=%ERRORLEVEL%"

if "%AKSHARE_EXIT_CODE%"=="0" (
  echo.
  echo AKShare service is running on http://127.0.0.1:18081
) else (
  echo.
  echo AKShare service did not start. Review the error above and:
  echo   1. Create akshare-service\.venv with Python 3.10 or newer.
  echo   2. Install dependencies from requirements.txt.
  echo   3. Check logs\akshare-service.error.log for the full traceback.
)

pause
exit /b %AKSHARE_EXIT_CODE%
