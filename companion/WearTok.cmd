@echo off
setlocal
cd /d "%~dp0"
if exist .venv\Scripts\python.exe (
    .venv\Scripts\python.exe -B desktop.py
) else (
    python -B desktop.py
)
if errorlevel 1 pause
