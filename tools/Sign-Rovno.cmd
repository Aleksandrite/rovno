@echo off
setlocal
pushd "%~dp0" || exit /b 1
if "%~1"=="" (
  "runtime\bin\java.exe" -cp "lib;lib\*" SignRovno
) else (
  "runtime\bin\java.exe" -cp "lib;lib\*" SignRovno "%~f1"
)
set "result=%errorlevel%"
popd
if not defined ROVNO_CI pause
exit /b %result%
