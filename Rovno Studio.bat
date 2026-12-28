@echo off
cd /d "%~dp0"
where py >nul 2>nul
if errorlevel 1 (
  python tools\studio\studio.py
) else (
  py -3 tools\studio\studio.py
)
if errorlevel 1 pause
