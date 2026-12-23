"""Desinstalador (roda como: ControleStream.exe --desinstalar).

Remove: atalhos, regra do firewall, entrada em "Aplicativos instalados" e a pasta do
programa. Pergunta antes se quer apagar também as configurações (código de acesso).
O driver ViGEmBus fica (outros programas de controle podem usar); dá para tirar em
"Aplicativos instalados" do Windows.
"""

import ctypes
import os
import shutil
import subprocess
import sys
import winreg
from pathlib import Path

NOME = "Controle Stream"
CHAVE_REG = r"Software\Microsoft\Windows\CurrentVersion\Uninstall\ControleStream"
REGRA_FIREWALL = "Controle Stream"
TAREFA_HID = "ControleStream HID"
SEM_JANELA = getattr(subprocess, "CREATE_NO_WINDOW", 0)

MB_YESNO, MB_OK, MB_ICONQUESTION, MB_ICONINFO = 0x4, 0x0, 0x20, 0x40
IDYES = 6


def _msg(texto, flags=MB_OK | MB_ICONINFO):
    return ctypes.windll.user32.MessageBoxW(None, texto, f"Desinstalar {NOME}", flags)


def _admin():
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def _pastas_atalhos():
    def pasta_especial(csidl):
        buf = ctypes.create_unicode_buffer(260)
        ctypes.windll.shell32.SHGetFolderPathW(None, csidl, None, 0, buf)
        return Path(buf.value)

    # 0x19 = área de trabalho pública, 0x17 = menu Iniciar (todos), 0x10 = área de trabalho do usuário
    return [pasta_especial(0x19), pasta_especial(0x17), pasta_especial(0x10)]


def remover_atalhos():
    for pasta in _pastas_atalhos():
        for nome in (f"{NOME}.lnk",):
            try:
                (pasta / nome).unlink()
            except OSError:
                pass


def main():
    pasta = Path(sys.executable).resolve().parent
    if not _admin():
        # Pede permissão de administrador e roda de novo
        ctypes.windll.shell32.ShellExecuteW(None, "runas", sys.executable, "--desinstalar", str(pasta), 1)
        return
    if _msg(f"Remover o {NOME} deste computador?", MB_YESNO | MB_ICONQUESTION) != IDYES:
        return

    # Fecha o programa se estiver aberto (outros ControleStream.exe)
    subprocess.run(["taskkill", "/f", "/im", "ControleStream.exe", "/fi", f"PID ne {os.getpid()}"],
                   capture_output=True, creationflags=SEM_JANELA)
    subprocess.run(["netsh", "advfirewall", "firewall", "delete", "rule", f"name={REGRA_FIREWALL}"],
                   capture_output=True, creationflags=SEM_JANELA)
    # Controle de Xbox One (HIDMaestro): fecha a ponte, tira os controles e a tarefa agendada
    subprocess.run(["taskkill", "/f", "/im", "ControleHID.exe"], capture_output=True, creationflags=SEM_JANELA)
    subprocess.run(["schtasks", "/delete", "/tn", TAREFA_HID, "/f"], capture_output=True, creationflags=SEM_JANELA)
    ponte = pasta / "ControleHID" / "ControleHID.exe"
    if ponte.exists():
        subprocess.run([str(ponte), "--remover"], capture_output=True, creationflags=SEM_JANELA, timeout=60)
    remover_atalhos()
    try:
        winreg.DeleteKey(winreg.HKEY_LOCAL_MACHINE, CHAVE_REG)
    except OSError:
        pass

    dados = Path(os.environ.get("LOCALAPPDATA", "")) / "ControleStream"
    if dados.exists() and _msg("Apagar também as configurações (código de acesso, certificado)?\n\n"
                               "Se for reinstalar depois, escolha Não para o celular continuar conectando sem mudar nada.",
                               MB_YESNO | MB_ICONQUESTION) == IDYES:
        shutil.rmtree(dados, ignore_errors=True)

    # Segunda tela: tira o adaptador do monitor virtual (o celular só é monitor com o programa)
    if ponte.exists():
        subprocess.run([str(ponte), "--remover-tela"], capture_output=True, creationflags=SEM_JANELA, timeout=120)
        shutil.rmtree(r"C:\VirtualDisplayDriver", ignore_errors=True)

    tira_hid = pasta / "ControleHID" / "HIDMaestroUninstall.exe"
    if tira_hid.exists() and _msg("Remover também o driver HIDMaestro (controle de Xbox One) e o certificado dele?\n\n"
                                  "Escolha Não se outro programa usa o HIDMaestro.",
                                  MB_YESNO | MB_ICONQUESTION) == IDYES:
        subprocess.run([str(tira_hid), "--yes"], capture_output=True, creationflags=SEM_JANELA, timeout=300)

    _msg(f"{NOME} foi removido.\n\nO driver ViGEmBus continua instalado (outros programas de controle usam). "
         "Se quiser tirar, procure \"ViGEm Bus Driver\" em Aplicativos instalados.")
    # Só apaga a pasta se ela foi criada pelo instalador (tem a marca instalado.json)
    if not (pasta / "instalado.json").exists():
        return
    # A pasta é apagada depois que este processo fechar (o .exe está dentro dela)
    subprocess.Popen(f'cmd /c ping 127.0.0.1 -n 3 > nul & rmdir /s /q "{pasta}"',
                     creationflags=SEM_JANELA | 0x00000008, cwd=os.environ.get("TEMP", "C:\\"))  # DETACHED
