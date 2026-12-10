@echo off
title VS ROOT SPACE — Live Relay & Operator Server
cd /d "%~dp0relay-server"
echo ======================================================
echo   VS ROOT SPACE — Live Relay ^& Operator Server
echo ======================================================
echo.
for /f "tokens=2 delims=:" %%a in ('ipconfig ^| findstr /R /C:"IPv4 Address"') do (
  for /f "tokens=* delims= " %%b in ("%%a") do echo Local Wi-Fi URL for 2nd Phone App: http://%%b:8787
)
echo.
start "" "http://localhost:8787/operator"
node server.js
pause
