"""Controle virtual que o Windows enxerga: escolha do driver.

Dois drivers:
- HIDMaestro (padrão): o Windows vê um controle de Xbox One S, Xbox Series X|S ou Xbox 360 de
  verdade (mesmo VID/PID da Microsoft). Funciona pela ponte ControleHID.exe, que precisa de
  administrador; ela é aberta pela tarefa agendada "ControleStream HID" (criada pelo instalador),
  sem aparecer o pedido do UAC.
- ViGEmBus (antigo): Xbox 360. Usado se o HIDMaestro não estiver disponível ou falhar.

Uso:  pad = criar_pad(ao_vibrar)        # ao_vibrar(grande, pequeno, jogador ou None), em outra thread
      pad.atualizar(botoes, lt, rt, lx, ly, rx, ry)   # padrão XInput
      pad.fechar()
"""

import ctypes
import itertools
import socket
import subprocess
import threading
import time

import desempenho_pc
from caminhos import achar_ponte_hid

PORTA_PONTE = 9005
TAREFA = "ControleStream HID"

# id salvo nas opções -> (nome no painel, perfil do HIDMaestro ou None para o ViGEm)
DRIVERS = {
    "xbox-one-s": ("Xbox One S (HIDMaestro)", "xbox-one-s"),
    "xbox-series-xs": ("Xbox Series X|S (HIDMaestro)", "xbox-series-xs"),
    "xbox-360-hid": ("Xbox 360 (HIDMaestro)", "xbox-360-wired"),
    "vigem": ("Xbox 360 (ViGEmBus, antigo)", None),
}
PADRAO = "xbox-one-s"

_vg = None
_erro_vg = None
ultimo_erro = None


def escolhido():
    d = desempenho_pc.opcoes().get("controle", PADRAO)
    return d if d in DRIVERS else PADRAO


def escolher(driver):
    if driver not in DRIVERS:
        raise ValueError(driver)
    desempenho_pc.salvar_opcoes(controle=driver)


def vigem():
    """Módulo vgamepad (carregado só quando precisa: sem ViGEmBus ele dá erro ao importar)."""
    global _vg, _erro_vg
    if _vg is None and _erro_vg is None:
        try:
            import vgamepad
            _vg = vgamepad
        except Exception as e:
            _erro_vg = str(e) or e.__class__.__name__
    return _vg


def estado():
    """Para o painel do PC."""
    return {"escolhido": escolhido(),
            "opcoes": [{"id": k, "nome": v[0], "disponivel": (vigem() is not None) if v[1] is None
                        else achar_ponte_hid() is not None} for k, v in DRIVERS.items()],
            "ativos": [{"nome": p.nome, "driver": p.driver} for p in list(_Pad.ativos)],
            "erro": ultimo_erro}


# ------------------------------------------------------------------ ponte HIDMaestro
def _admin():
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


class Ponte:
    """Uma conexão só com o ControleHID.exe, compartilhada por todos os controles."""
    trava = threading.Lock()
    sock = None
    arquivo = None
    respostas = {}          # id -> threading.Event + resposta
    vibracao = {}           # id -> função
    ids = itertools.count(1)

    @classmethod
    def _conectar(cls):
        try:
            s = socket.create_connection(("127.0.0.1", PORTA_PONTE), timeout=0.5)
        except OSError:
            return False
        s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        s.settimeout(None)
        cls.sock = s
        cls.arquivo = s.makefile("r", encoding="utf-8", newline="\n")
        threading.Thread(target=cls._ler, args=(s, cls.arquivo), daemon=True, name="ponte-hid").start()
        return True

    @classmethod
    def _abrir_ponte(cls):
        exe = achar_ponte_hid()
        if not exe:
            raise RuntimeError("ControleHID.exe não encontrado")
        if _admin():
            subprocess.Popen([exe, "--sair-sem-cliente"], creationflags=subprocess.CREATE_NO_WINDOW)
            return "direto"
        r = subprocess.run(["schtasks", "/run", "/tn", TAREFA], capture_output=True,
                           creationflags=subprocess.CREATE_NO_WINDOW)
        if r.returncode == 0:
            return "tarefa agendada"
        # Sem a tarefa (rodando do código-fonte): pede administrador uma vez
        if ctypes.windll.shell32.ShellExecuteW(None, "runas", exe, "--sair-sem-cliente", None, 0) > 32:
            return "UAC"
        raise RuntimeError("não foi possível abrir a ponte como administrador")

    @classmethod
    def garantir(cls):
        """Conecta na ponte (abrindo ela se precisar). Chamar com a trava."""
        if cls.sock:
            return
        if cls._conectar():
            return
        modo = cls._abrir_ponte()
        limite = time.time() + (60 if modo == "UAC" else 20)  # 1ª vez instala o driver: demora
        while time.time() < limite:
            time.sleep(0.25)
            if cls._conectar():
                print(f"    ponte HIDMaestro aberta ({modo})")
                return
        raise RuntimeError("a ponte HIDMaestro não respondeu")

    @classmethod
    def _ler(cls, s, arquivo):
        try:
            for linha in arquivo:
                p = linha.split()
                if not p:
                    continue
                if p[0] == "vib" and len(p) >= 4:
                    f = cls.vibracao.get(p[1])
                    if f:
                        f(int(p[2]), int(p[3]), None)
                elif p[0] in ("ok", "erro") and len(p) >= 2:
                    espera = cls.respostas.get(p[1])
                    if espera:
                        espera[1] = linha.strip().split(" ", 2)
                        espera[0].set()
        except Exception:
            pass
        with cls.trava:
            if cls.sock is s:
                cls.sock = None
        for espera in list(cls.respostas.values()):
            espera[0].set()
        print("    ponte HIDMaestro desconectada")

    @classmethod
    def enviar(cls, linha):
        s = cls.sock
        if s:
            try:
                s.sendall((linha + "\n").encode())
            except OSError:
                pass

    @classmethod
    def criar(cls, perfil, ao_vibrar):
        with cls.trava:
            cls.garantir()
            id_ = str(next(cls.ids))
            espera = [threading.Event(), None]
            cls.respostas[id_] = espera
            cls.vibracao[id_] = ao_vibrar
            cls.enviar(f"criar {id_} {perfil}")
        try:
            if not espera[0].wait(15) or not espera[1]:
                raise RuntimeError("a ponte HIDMaestro não respondeu")
            if espera[1][0] != "ok":
                raise RuntimeError(espera[1][2] if len(espera[1]) > 2 else "falha ao criar o controle")
            return id_, (espera[1][2] if len(espera[1]) > 2 else perfil)
        except Exception:
            cls.vibracao.pop(id_, None)
            raise
        finally:
            cls.respostas.pop(id_, None)

    @classmethod
    def pedir(cls, modelo, espera=15):
        """Manda um comando com {id} e espera "ok <id> ..." ou "erro <id> ...". Devolve [ok|erro, id, resto]."""
        with cls.trava:
            cls.garantir()
            id_ = "p" + str(next(cls.ids))
            resp = [threading.Event(), None]
            cls.respostas[id_] = resp
            cls.enviar(modelo.replace("{id}", id_))
        try:
            if not resp[0].wait(espera) or not resp[1]:
                raise RuntimeError("a ponte não respondeu")
            return resp[1]
        finally:
            cls.respostas.pop(id_, None)

    @classmethod
    def remover(cls, id_):
        cls.vibracao.pop(id_, None)
        cls.enviar(f"remover {id_}")


# ------------------------------------------------------------------ controles
class _Pad:
    ativos = set()
    nome = ""
    driver = ""

    def fechar(self):
        _Pad.ativos.discard(self)


class PadHID(_Pad):
    def __init__(self, perfil, ao_vibrar):
        self.id, self.nome = Ponte.criar(perfil, ao_vibrar)
        self.driver = "HIDMaestro"
        self.ultimo = None
        _Pad.ativos.add(self)

    def atualizar(self, botoes, lt, rt, lx, ly, rx, ry):
        linha = f"estado {self.id} {botoes} {lt} {rt} {lx} {ly} {rx} {ry}"
        if linha != self.ultimo:
            self.ultimo = linha
            Ponte.enviar(linha)

    def fechar(self):
        super().fechar()
        Ponte.remover(self.id)


class PadViGEm(_Pad):
    def __init__(self, ao_vibrar):
        vg = vigem()
        if vg is None:
            raise RuntimeError(f"ViGEmBus não encontrado ({_erro_vg})")
        self.pad = vg.VX360Gamepad()
        self.nome = "Xbox 360 Controller"
        self.driver = "ViGEmBus"

        def notif(client, target, grande, pequeno, led, user_data):
            ao_vibrar(grande, pequeno, led + 1)

        self.pad.register_notification(callback_function=notif)
        _Pad.ativos.add(self)

    def atualizar(self, botoes, lt, rt, lx, ly, rx, ry):
        r = self.pad.report
        r.wButtons = botoes
        r.bLeftTrigger = lt
        r.bRightTrigger = rt
        r.sThumbLX, r.sThumbLY, r.sThumbRX, r.sThumbRY = lx, ly, rx, ry
        self.pad.update()

    def fechar(self):
        super().fechar()
        try:
            self.pad.reset()
            self.pad.update()
            self.pad.unregister_notification()
        except Exception:
            pass
        self.pad = None


def criar_pad(ao_vibrar):
    """Cria o controle com o driver escolhido. Devolve (pad, aviso ou None). Sem driver: (None, erro)."""
    global ultimo_erro
    driver = escolhido()
    perfil = DRIVERS[driver][1]
    aviso = None
    if perfil:
        try:
            pad = PadHID(perfil, ao_vibrar)
            ultimo_erro = None
            return pad, None
        except Exception as e:
            ultimo_erro = f"HIDMaestro: {e}"
            print(f"    [!] {ultimo_erro}; usando o ViGEmBus")
            aviso = "Não deu para usar o controle de Xbox One (HIDMaestro): o PC vai ver um controle de Xbox 360"
    try:
        return PadViGEm(ao_vibrar), aviso
    except Exception as e:
        ultimo_erro = (ultimo_erro + " | " if ultimo_erro else "") + str(e)
        return None, "Nenhum driver de controle funcionou no PC: o controle não vai funcionar"
