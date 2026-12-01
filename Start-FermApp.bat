@echo off
chcp 65001 >nul
cd /d "%~dp0"

where java >nul 2>nul
if errorlevel 1 (
  echo Java 21 is required for the server. Install it from https://adoptium.net and start again.
  pause
  exit /b 1
)

rem Starts the local PostgreSQL database and the API with the demo farm (apps/api, DevLocal.kt).
rem The window shows the address phones on this network use. Close it to stop the server.
echo Starting the FermApp server. The first start downloads the Java dependencies...
start "FermApp - Server (do not close)" cmd /k "cd apps\api && mvnw.cmd -q spring-boot:test-run -Dspring-boot.run.main-class=com.fermapp.api.DevLocalKt"
