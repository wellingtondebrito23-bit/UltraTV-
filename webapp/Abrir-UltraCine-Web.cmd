@echo off
setlocal
cd /d "%~dp0"
title UltraCine Web
if exist "%~dp0runtime\python.exe" (
  "%~dp0runtime\python.exe" "%~dp0server.py"
  goto :finish
)
where py >nul 2>&1
if %errorlevel%==0 (
  py -3 "%~dp0server.py"
  goto :finish
)
where python >nul 2>&1
if %errorlevel%==0 (
  python "%~dp0server.py"
  goto :finish
)
echo Runtime Python indisponivel. Use o pacote portatil completo.
:finish
echo.
pause
endlocal
