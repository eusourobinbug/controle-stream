@echo off
chcp 65001 >nul
cd /d "%~dp0"
title Gerando o instalador do Controle Stream
if not exist ".venv\Scripts\python.exe" (
  echo Rode o iniciar.bat uma vez antes, para criar o ambiente Python.
  pause
  exit /b 1
)
".venv\Scripts\python.exe" -m pip install -q -r requirements.txt -r instalador\requirements-build.txt
".venv\Scripts\python.exe" instalador\gerar.py
if errorlevel 1 (
  echo.
  echo Falhou. Veja a mensagem acima.
)
pause
