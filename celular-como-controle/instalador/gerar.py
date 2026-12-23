"""Gera o ControleStream-Setup.exe.

1. Compila o programa do PC (server.py e módulos) num .exe com o PyInstaller.
2. Junta o ffmpeg e o APK do celular.
3. Compacta tudo em payload.zip e embute no instalador com interface (setup.py).

Uso:  gerar_instalador.bat   (ou: .venv\\Scripts\\python instalador\\gerar.py)
"""

import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

AQUI = Path(__file__).resolve().parent
PROJETO = AQUI.parent                      # celular-como-controle
RAIZ = PROJETO.parent                      # Controle android
BUILD = AQUI / "build"
DIST = BUILD / "dist"
FFMPEG = RAIZ / "ferramentas" / "ffmpeg" / "bin" / "ffmpeg.exe"
APK = RAIZ / "ControleStream.apk"
VGAMEPAD = PROJETO / ".venv" / "Lib" / "site-packages" / "vgamepad" / "win" / "vigem" / "install"
SAIDA = RAIZ / "ControleStream-Setup.exe"
# Ponte para o HIDMaestro (controle de Xbox One/Series) e o próprio HIDMaestro
PONTE = PROJETO / "ponte" / "ControleHID"
HIDMAESTRO = RAIZ / "ferramentas" / "hidmaestro" / "v2.3.0"
DOTNET = RAIZ / "ferramentas" / "dotnet" / "dotnet.exe"
# Segunda tela: Virtual Display Driver (MIT, assinado pela SignPath), versão 26.12.3
TELA_VIRTUAL = RAIZ / "ferramentas" / "vdd" / "x64"


def compilar_ponte():
    exe = PONTE / "publicado" / "ControleHID.exe"
    if DOTNET.exists():
        env = dict(__import__("os").environ, DOTNET_CLI_TELEMETRY_OPTOUT="1", DOTNET_NOLOGO="1")
        subprocess.run([str(DOTNET), "publish", str(PONTE), "-c", "Release", "-o", str(PONTE / "publicado"), "-v", "q"],
                       check=True, env=env)
    if not exe.exists():
        sys.exit(f"Falta a ponte do HIDMaestro: {exe} (precisa do .NET 10 SDK em {DOTNET.parent})")
    return exe


def pyinstaller(*args):
    cmd = [sys.executable, "-m", "PyInstaller", "--noconfirm", "--log-level", "WARN",
           "--distpath", str(DIST), "--workpath", str(BUILD / "work"), "--specpath", str(BUILD), *args]
    print(">", " ".join(a if " " not in a else f'"{a}"' for a in cmd[3:]))
    subprocess.run(cmd, check=True, cwd=PROJETO)


def main():
    for f, nome in ((FFMPEG, "ffmpeg"), (APK, "APK do celular")):
        if not f.exists():
            sys.exit(f"Falta o {nome}: {f}")
    BUILD.mkdir(exist_ok=True)
    icone = AQUI / "icone.ico"
    if not icone.exists():
        subprocess.run([sys.executable, str(AQUI / "icone.py")], check=True)

    print("\n[0/3] Compilando a ponte do HIDMaestro (C#)…")
    ponte = compilar_ponte()

    print("\n[1/3] Compilando o programa do PC…")
    shutil.rmtree(DIST / "ControleStream", ignore_errors=True)
    extras_app = []
    # Python 3.15: pacotes "abi3t" (ex.: cryptography) precisam do python3t.dll, que fica numa pasta à parte
    abi3t = Path(sys.base_prefix) / "abi3t-compat" / "python3t.dll"
    if abi3t.exists():
        extras_app += ["--add-binary", f"{abi3t};."]
    pyinstaller(
        *extras_app,
        "--windowed", "--name", "ControleStream", "--icon", str(icone),
        "--add-data", f"{PROJETO / 'static'};static",
        "--collect-all", "vgamepad",
        "--collect-data", "soundcard",
        "--collect-submodules", "comtypes",
        "--hidden-import", "pycaw.pycaw",
        "--hidden-import", "servidor_app",
        "--hidden-import", "controles_pc",
        "--hidden-import", "som_pc",
        "--hidden-import", "desinstalar",
        "--hidden-import", "tela_virtual",
        "--hidden-import", "toque_pc",
        str(PROJETO / "server.py"),
    )
    app = DIST / "ControleStream"
    (app / "ffmpeg").mkdir(exist_ok=True)
    shutil.copy2(FFMPEG, app / "ffmpeg" / "ffmpeg.exe")
    shutil.copy2(APK, app / "ControleStream.apk")
    hid = app / "ControleHID"
    hid.mkdir(exist_ok=True)
    shutil.copy2(ponte, hid / "ControleHID.exe")
    shutil.copy2(HIDMAESTRO / "HIDMaestroUninstall" / "HIDMaestroUninstall.exe", hid / "HIDMaestroUninstall.exe")
    shutil.copy2(HIDMAESTRO / "LICENSE", hid / "HIDMaestro-LICENSE.txt")
    shutil.copy2(HIDMAESTRO / "THIRD-PARTY-NOTICES.txt", hid / "HIDMaestro-THIRD-PARTY-NOTICES.txt")
    if not (TELA_VIRTUAL / "MttVDD.inf").exists():
        sys.exit(f"Falta o driver da segunda tela: {TELA_VIRTUAL}")
    shutil.copytree(TELA_VIRTUAL, app / "TelaVirtual", dirs_exist_ok=True)
    (app / "TelaVirtual" / "LEIA-ME.txt").write_text(
        "Virtual Display Driver 26.12.3 (MIT) - https://github.com/VirtualDrivers/Virtual-Display-Driver\n"
        "Usado pelo Controle Stream para o celular virar uma segunda tela do Windows.\n", encoding="utf-8")

    print("\n[2/3] Compactando…")
    payload = BUILD / "payload.zip"
    with zipfile.ZipFile(payload, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for f in sorted(app.rglob("*")):
            if f.is_file():
                z.write(f, f.relative_to(app).as_posix())
    print(f"    payload.zip: {payload.stat().st_size / 1e6:.0f} MB")

    print("\n[3/3] Gerando o instalador…")
    for f in ("ViGEmBusSetup_x64.msi", "ViGEmBusSetup_x86.msi"):
        shutil.copy2(VGAMEPAD / f.split("_")[1].split(".")[0] / f, BUILD / f)
    shutil.copy2(icone, BUILD / "icone.ico")
    shutil.copy2(AQUI / "icone.png", BUILD / "icone.png")
    extras = []
    for f in ("payload.zip", "ViGEmBusSetup_x64.msi", "ViGEmBusSetup_x86.msi", "icone.ico", "icone.png"):
        extras += ["--add-data", f"{BUILD / f};."]
    pyinstaller("--onefile", "--windowed", "--uac-admin", "--name", "ControleStream-Setup",
                "--icon", str(icone), *extras, str(AQUI / "setup.py"))
    shutil.copy2(DIST / "ControleStream-Setup.exe", SAIDA)
    print(f"\nPronto: {SAIDA}  ({SAIDA.stat().st_size / 1e6:.0f} MB)")


if __name__ == "__main__":
    main()
