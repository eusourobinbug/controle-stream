@echo off
rem Compila o APK. Resultado: ..\ControleStream.apk
cd /d "%~dp0"
set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
set "TEMP=%~dp0..\ferramentas\tmp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"
call "..\ferramentas\gradle-9.9.2\bin\gradle.bat" --no-daemon -q assembleDebug
if errorlevel 1 exit /b 1
copy /y "app\build\outputs\apk\debug\app-debug.apk" "..\ControleStream.apk" >nul
echo APK pronto: %~dp0..\ControleStream.apk
