@echo off
setlocal
cd /d "%~dp0"
if not exist ".venv\Scripts\python.exe" (
  echo Python virtual environment was not found. Create .venv and install requirements first.
  exit /b 1
)
".venv\Scripts\python.exe" -m app.main
