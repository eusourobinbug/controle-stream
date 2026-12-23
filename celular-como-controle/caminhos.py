"""Onde ficam os arquivos, rodando do código-fonte ou instalado (.exe do PyInstaller).

- RECURSOS: arquivos que vêm com o programa (páginas do painel etc.), só leitura.
- DADOS: o que o programa grava (código de acesso, certificado, configurações, log).
  Instalado em "Arquivos de Programas" não dá para gravar ao lado do .exe, então vai
  para %LOCALAPPDATA%\\ControleStream. Rodando pelo iniciar.bat, fica na própria pasta.
"""

import os
import shutil
import sys
from pathlib import Path

CONGELADO = bool(getattr(sys, "frozen", False))

if CONGELADO:
    RECURSOS = Path(getattr(sys, "_MEIPASS", Path(sys.executable).parent))
    PASTA_EXE = Path(sys.executable).resolve().parent
    DADOS = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "ControleStream"
else:
    RECURSOS = Path(__file__).resolve().parent
    PASTA_EXE = RECURSOS
    DADOS = RECURSOS

DADOS.mkdir(parents=True, exist_ok=True)


def achar_ffmpeg():
    for c in (PASTA_EXE / "ffmpeg" / "ffmpeg.exe",
              RECURSOS.parent / "ferramentas" / "ffmpeg" / "bin" / "ffmpeg.exe"):
        if c.exists():
            return str(c)
    return shutil.which("ffmpeg")


def achar_apk():
    """ControleStream.apk: o app do celular (baixado pelo QR do painel)."""
    for c in (PASTA_EXE / "ControleStream.apk", RECURSOS.parent / "ControleStream.apk"):
        if c.exists():
            return c
    return None


def achar_ponte_hid():
    """ControleHID.exe: a ponte para o driver HIDMaestro (controle de Xbox One/Series)."""
    for c in (PASTA_EXE / "ControleHID" / "ControleHID.exe",
              RECURSOS / "ponte" / "ControleHID" / "publicado" / "ControleHID.exe"):
        if c.exists():
            return str(c)
    return None


def achar_driver_tela():
    """Pasta do driver da segunda tela (Virtual Display Driver: MttVDD.inf)."""
    for c in (PASTA_EXE / "TelaVirtual", RECURSOS.parent / "ferramentas" / "vdd" / "x64"):
        if (c / "MttVDD.inf").exists():
            return c
    return None


def comando_auxiliar(nome, *args):
    """Comando para rodar um script auxiliar em outro processo (som_pc etc.)."""
    if CONGELADO:
        return [sys.executable, f"--{nome}", *args]
    return [sys.executable, str(RECURSOS / f"{nome}.py"), *args]
