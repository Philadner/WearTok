@echo off
setlocal
cd /d "%~dp0"
if not exist .venv\Scripts\python.exe python -m venv .venv
if errorlevel 1 goto error
.venv\Scripts\python.exe -m pip install -r requirements-remote.txt
if errorlevel 1 goto error
call WearTok.cmd
exit /b 0
:error
echo Could not set up the optional phone remote. Check your Python installation and network.
pause
exit /b 1
