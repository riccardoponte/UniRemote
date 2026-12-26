@echo off
setlocal
set "APP=%~dp0desktopApp\build\compose\binaries\main\app\UniRemote\UniRemote.exe"
if not exist "%APP%" (
  echo Pacchetto desktop non trovato.
  echo Esegui prima: gradlew.bat :desktopApp:createDistributable
  pause
  exit /b 1
)
start "" "%APP%"
