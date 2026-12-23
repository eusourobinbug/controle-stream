@echo off
chcp 65001 >nul
title Controle pelo celular
cd /d "%~dp0"

if not exist ".venv\Scripts\python.exe" (
    echo Preparando o programa pela primeira vez...
    python -m venv .venv
    if errorlevel 1 (
        echo.
        echo Python nao encontrado. Instale em https://www.python.org/downloads/
        pause
        exit /b 1
    )
)

".venv\Scripts\python.exe" -m pip install -q --disable-pip-version-check -r requirements.txt
if errorlevel 1 (
    echo.
    echo Nao foi possivel instalar as dependencias. Confira a internet e tente de novo.
    pause
    exit /b 1
)

".venv\Scripts\python.exe" server.py
pause
