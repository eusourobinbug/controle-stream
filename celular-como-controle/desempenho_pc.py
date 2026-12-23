"""Otimizações do Windows para o jogo e a transmissão ficarem fluidos.

Tudo é desfeito ao parar de transmitir ou ao fechar o programa (inclusive se ele
fechar de repente: na próxima abertura o plano de energia original volta).

- Plano de energia "Alto desempenho"/"Desempenho máximo" enquanto transmite, se o PC
  estiver no Equilibrado/Economia: a CPU não fica baixando o clock entre um quadro e
  outro. Plano próprio (ex.: o do fabricante, "GameTurbo") é mantido.
- Prioridade alta na CPU e na GPU para a captura/codificação (ffmpeg): quando o
  jogo usa a placa de vídeo a 100%, a transmissão não engasga.
- Sem "modo de eficiência" do Windows 11 no programa (ele roda sem janela e o
  Windows poderia tratá-lo como processo de fundo), e timer de 1 ms garantido.
- Threads de vídeo, som e controle no agendador multimídia do Windows (MMCSS).
"""

import ctypes
import json
import re
import subprocess
import threading
from ctypes import wintypes

from caminhos import DADOS

from concurrent.futures import ThreadPoolExecutor

_FILA = ThreadPoolExecutor(max_workers=1, thread_name_prefix="desempenho")
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
# Sem isso o "handle" do próprio processo (-1) chega cortado em 32 bits e a chamada falha
kernel32.GetCurrentProcess.restype = wintypes.HANDLE
kernel32.SetPriorityClass.argtypes = [wintypes.HANDLE, wintypes.DWORD]
kernel32.SetProcessInformation.argtypes = [wintypes.HANDLE, ctypes.c_int, ctypes.c_void_p, wintypes.DWORD]
SEM_JANELA = getattr(subprocess, "CREATE_NO_WINDOW", 0)

ABOVE_NORMAL = 0x00008000
HIGH = 0x00000080
OPCOES = DADOS / "opcoes.json"
PLANO_SALVO = DADOS / "plano_salvo.json"

PLANO_MAXIMO = "e9a42b02-d5df-448d-aa00-03f14749eb61"   # Desempenho máximo (Ultimate)
PLANO_ALTO = "8c5e7fda-e8bf-4a96-9a85-a6e23a8c635c"     # Alto desempenho
PLANOS_ECONOMICOS = {"381b4222-f694-41f0-9685-ff5bb260df2e",   # Equilibrado
                     "a1841308-3bcb-4da6-9d09-67b5fbf8ea2d"}   # Economia de energia


# ---------------------------------------------------------------- opções salvas
def opcoes():
    padrao = {"modo_desempenho": True}
    try:
        padrao.update(json.loads(OPCOES.read_text(encoding="utf-8")))
    except Exception:
        pass
    return padrao


def salvar_opcoes(**mudancas):
    o = opcoes()
    o.update(mudancas)
    OPCOES.write_text(json.dumps(o), encoding="utf-8")
    return o


# ---------------------------------------------------------------- processos
class _THROTTLING(ctypes.Structure):
    _fields_ = [("Version", wintypes.ULONG), ("ControlMask", wintypes.ULONG), ("StateMask", wintypes.ULONG)]


def _sem_eficiencia(handle):
    """Desliga o EcoQoS (modo eficiência) e faz o Windows respeitar o timer de 1 ms."""
    try:
        t = _THROTTLING(1, 0x1 | 0x4, 0)  # EXECUTION_SPEED | IGNORE_TIMER_RESOLUTION, estado = desligado
        kernel32.SetProcessInformation(handle, 4, ctypes.byref(t), ctypes.sizeof(t))
    except Exception:
        pass


def _prioridade_gpu(handle, classe):
    """D3DKMT: 3 = acima do normal, 4 = alta (sem precisar de administrador)."""
    try:
        ctypes.WinDLL("gdi32").D3DKMTSetProcessSchedulingPriorityClass(wintypes.HANDLE(handle), classe)
    except Exception:
        pass


def otimizar_este_processo():
    h = kernel32.GetCurrentProcess()
    kernel32.SetPriorityClass(h, ABOVE_NORMAL)
    _sem_eficiencia(h)
    try:
        ctypes.windll.winmm.timeBeginPeriod(1)
    except Exception:
        pass


def otimizar_captura(proc):
    """Chamado logo depois de abrir o ffmpeg."""
    if not opcoes()["modo_desempenho"]:
        return
    try:
        h = int(proc._handle)
    except Exception:
        return
    kernel32.SetPriorityClass(h, HIGH)
    _sem_eficiencia(h)
    _prioridade_gpu(h, 4)


def thread_multimidia(tarefa="Games"):
    """Coloca a thread atual no MMCSS (o Windows dá prioridade e evita atrasos)."""
    try:
        idx = wintypes.DWORD(0)
        ctypes.WinDLL("avrt").AvSetMmThreadCharacteristicsW(tarefa, ctypes.byref(idx))
    except Exception:
        pass


# ---------------------------------------------------------------- plano de energia
def _powercfg(*args):
    try:
        return subprocess.run(["powercfg", *args], capture_output=True, text=True, encoding="oem", errors="replace", timeout=10,
                              creationflags=SEM_JANELA).stdout
    except Exception:
        return ""


def _guid(texto):
    m = re.search(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", texto or "")
    return m.group(0).lower() if m else None


class PlanoEnergia:
    _trava = threading.Lock()
    usando = set()          # sessões transmitindo
    ativo_nome = None       # nome do plano colocado por nós (para o painel)

    @classmethod
    def _ativar(cls):
        saida = _powercfg("/getactivescheme")
        atual = _guid(saida)
        nome = re.search(r"\((.*)\)", saida or "")
        nome = nome.group(1) if nome else "atual"
        lista = _powercfg("/list").lower()
        alvo = PLANO_MAXIMO if PLANO_MAXIMO in lista else PLANO_ALTO if PLANO_ALTO in lista else None
        if not alvo or not atual:
            return
        if atual not in PLANOS_ECONOMICOS:
            # Já está num plano de desempenho ou num plano próprio (ex.: o do fabricante): não mexe.
            cls.ativo_nome = f"{nome} (mantido)"
            return
        if not PLANO_SALVO.exists():
            PLANO_SALVO.write_text(json.dumps({"plano": atual}), encoding="utf-8")
        _powercfg("/setactive", alvo)
        cls.ativo_nome = "Desempenho máximo" if alvo == PLANO_MAXIMO else "Alto desempenho"
        print(f"    desempenho: plano de energia '{cls.ativo_nome}' durante a transmissão")

    @classmethod
    def restaurar(cls):
        with cls._trava:
            cls.ativo_nome = None
            try:
                plano = json.loads(PLANO_SALVO.read_text(encoding="utf-8"))["plano"]
            except Exception:
                return
            _powercfg("/setactive", plano)
            try:
                PLANO_SALVO.unlink()
            except OSError:
                pass
            print("    desempenho: plano de energia original de volta")

    @classmethod
    def usar(cls, chave, transmitindo):
        """Liga com a primeira transmissão e desliga quando a última para (em segundo plano)."""
        def rodar():
            with cls._trava:
                antes = bool(cls.usando)
                (cls.usando.add if transmitindo else cls.usando.discard)(chave)
                depois = bool(cls.usando)
                ligar = depois and not antes and opcoes()["modo_desempenho"]
            if ligar:
                with cls._trava:
                    cls._ativar()
            elif antes and not depois:
                cls.restaurar()

        _FILA.submit(rodar)  # uma por vez, na ordem em que aconteceram

    @classmethod
    def recuperar(cls):
        """Se o programa fechou de repente com o plano trocado, devolve o original."""
        if PLANO_SALVO.exists():
            cls.restaurar()


def resumo():
    """Para o painel do PC."""
    o = opcoes()
    return {"modo_desempenho": o["modo_desempenho"], "plano": PlanoEnergia.ativo_nome,
            "transmitindo": len(PlanoEnergia.usando)}
