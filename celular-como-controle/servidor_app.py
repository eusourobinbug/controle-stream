"""Servidor para o app Android (APK): transmissão de tela + som e controle de baixa latência.

Portas (todas na rede local):
  9000/TCP  canal de controle (JSON por linha): login, qualidade, vibração, estatísticas, ping
  9001/UDP  estado do controle vindo do celular (pacote binário, estado completo)
  9002/UDP  descoberta: o app manda "CONTROLE?" em broadcast e o PC responde

Vídeo: ffmpeg captura a tela (ddagrab) e codifica no NVENC; sai em FLV, que tem um
quadro por "tag". Cada quadro vira pacotes UDP de até 1180 bytes, com paridade XOR
opcional (FEC) para recuperar pacotes perdidos. Som: WASAPI loopback, PCM 48 kHz.
"""

import asyncio
import ctypes
import json
import os
import secrets
import shutil
import socket
import struct
import subprocess
import threading
import time
from pathlib import Path

import entrada_pc
import janelas_pc

import controles_pc
import desempenho_pc
from caminhos import DADOS, achar_ffmpeg, comando_auxiliar
PORTA_CONTROLE = int(os.environ.get("PORTA_APP", "9000"))
PORTA_ENTRADA = PORTA_CONTROLE + 1
PORTA_DESCOBERTA = PORTA_CONTROLE + 2

MAX_PAYLOAD = 1180
CAB_VIDEO = struct.Struct("<BBIIHHBH")  # tipo, flags, seq, quadro, idx, total, grupo, tamanho
CAB_AUDIO = struct.Struct("<BI")  # tipo, seq
ENTRADA = struct.Struct("<BIIHBBhhhh")  # tipo, token, seq, botões, lt, rt, lx, ly, rx, ry
MOUSE = struct.Struct("<BIhh")  # tipo 2 = movimento relativo (dx, dy); tipo 4 = absoluto (x, y 0..65535)
F_CHAVE, F_PARIDADE = 1, 4


def _windows_alta_precisao():
    # Pixels de verdade em todos os monitores (DPI por monitor v2). Com o SetProcessDPIAware antigo,
    # um monitor com escala diferente da do principal (ex.: a segunda tela a 100% e o PC a 125%)
    # aparece com o tamanho errado e a captura não bate com o ddagrab.
    try:
        if not ctypes.windll.user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4)):
            raise OSError
    except Exception:
        try:
            ctypes.windll.user32.SetProcessDPIAware()
        except Exception:
            pass
    desempenho_pc.otimizar_este_processo()   # timer 1 ms, prioridade, sem modo eficiência
    desempenho_pc.thread_multimidia("Games")  # thread do controle (asyncio)


def tamanho_tela():
    try:
        u = ctypes.windll.user32
        return u.GetSystemMetrics(0), u.GetSystemMetrics(1)
    except Exception:
        return 1920, 1080



# --------------------------------------------------------------------------
# Leitura de FLV -> quadros Annex B
# --------------------------------------------------------------------------
def _ler(fluxo, n):
    dados = bytearray()
    while len(dados) < n:
        parte = fluxo.read(n - len(dados))
        if not parte:
            raise EOFError
        dados += parte
    return bytes(dados)


INICIO = b"\x00\x00\x00\x01"


def _avcc_para_annexb(dados, tam_len):
    saida = bytearray()
    i = 0
    while i + tam_len <= len(dados):
        n = int.from_bytes(dados[i : i + tam_len], "big")
        i += tam_len
        saida += INICIO + dados[i : i + n]
        i += n
    return bytes(saida)


def _cabecalhos_h264(rec):
    tam_len = (rec[4] & 3) + 1
    nals, i = [], 6
    for _ in range(rec[5] & 0x1F):
        n = int.from_bytes(rec[i : i + 2], "big")
        nals.append(rec[i + 2 : i + 2 + n])
        i += 2 + n
    num_pps = rec[i]
    i += 1
    for _ in range(num_pps):
        n = int.from_bytes(rec[i : i + 2], "big")
        nals.append(rec[i + 2 : i + 2 + n])
        i += 2 + n
    return tam_len, b"".join(INICIO + n for n in nals)


def _cabecalhos_hevc(rec):
    tam_len = (rec[21] & 3) + 1
    nals, i = [], 23
    for _ in range(rec[22]):
        qtd = int.from_bytes(rec[i + 1 : i + 3], "big")
        i += 3
        for _ in range(qtd):
            n = int.from_bytes(rec[i : i + 2], "big")
            nals.append(rec[i + 2 : i + 2 + n])
            i += 2 + n
    return tam_len, b"".join(INICIO + n for n in nals)


def quadros_flv(fluxo):
    """Gera (eh_chave, annexb) para cada quadro de vídeo do FLV."""
    _ler(fluxo, 9 + 4)  # cabeçalho + PreviousTagSize0
    tam_len, cabecalhos = 4, b""
    while True:
        tag = _ler(fluxo, 11)
        tipo = tag[0] & 0x1F
        tamanho = int.from_bytes(tag[1:4], "big")
        dados = _ler(fluxo, tamanho)
        _ler(fluxo, 4)
        if tipo != 9 or tamanho < 5:
            continue
        b0 = dados[0]
        if b0 & 0x80:  # FLV "enhanced" (HEVC)
            chave = ((b0 >> 4) & 7) == 1
            ptipo = b0 & 0x0F
            corpo = dados[5:]
            if ptipo == 0:
                tam_len, cabecalhos = _cabecalhos_hevc(corpo)
                continue
            if ptipo == 1:
                corpo = corpo[3:]
            elif ptipo != 3:
                continue
        else:  # H.264 clássico
            chave = (b0 >> 4) == 1
            if dados[1] == 0:
                tam_len, cabecalhos = _cabecalhos_h264(dados[5:])
                continue
            if dados[1] != 1:
                continue
            corpo = dados[5:]
        quadro = _avcc_para_annexb(corpo, tam_len)
        if chave:
            quadro = cabecalhos + quadro
        yield chave, quadro


# --------------------------------------------------------------------------
# Transmissão de vídeo
# --------------------------------------------------------------------------
class Video:
    METODO_OK = None  # lembra qual forma de captura funcionou neste PC

    def __init__(self, sock, destino, cfg, ao_falhar):
        self.sock = sock
        self.destino = destino
        self.cfg = cfg
        self.ao_falhar = ao_falhar
        self.proc = None
        self.parar = threading.Event()
        self.seq = 0
        self.quadros_seg = 0
        self.bytes_seg = 0
        self.metodo = None
        self._escolher_fonte(cfg)
        tela_w, tela_h = self.fonte_w, self.fonte_h
        alt = int(cfg.get("altura") or 0)
        if alt <= 0 or alt >= tela_h:
            self.w, self.h = tela_w, tela_h
        else:
            self.h = alt - alt % 2
            self.w = int(round(tela_w * self.h / tela_h / 2)) * 2
        self.nativo = (self.w, self.h) == (tela_w, tela_h)

    def _escolher_fonte(self, cfg):
        """O que capturar: tela principal, outro monitor ou só a área de uma janela."""
        tela_w, tela_h = tamanho_tela()
        self.idx, self.ox, self.oy, self.recorte = 0, 0, 0, False
        self.adaptador = 0          # device_idx do ddagrab (placa de vídeo, na ordem do DXGI)
        self.fonte_w, self.fonte_h = tela_w, tela_h
        self.regiao = None          # (x, y, w, h) no desktop virtual, para o mouse absoluto
        self.hwnd = None
        self.alvo_nome = "Tela inteira"
        self.aviso = None
        self.segunda_tela = False
        alvo = str(cfg.get("alvo") or "tela")
        try:
            mons = janelas_pc.monitores()
        except Exception:
            mons = []
        if mons:
            self.regiao = (mons[0]["x"], mons[0]["y"], tela_w, tela_h)
        try:
            if alvo == "virtual":
                m = cfg.get("_monitor_virtual")
                if not m:
                    raise RuntimeError("a segunda tela não ligou")
                self.fonte_w, self.fonte_h = m["w"] & ~1, m["h"] & ~1
                self.regiao = (m["x"], m["y"], m["w"], m["h"])
                self.alvo_nome = "Segunda tela"
                self.segunda_tela = True
                self._usar_dxgi(m)
            elif alvo.startswith("monitor:") and mons:
                i = int(alvo.split(":", 1)[1])
                if 0 <= i < len(mons):
                    m = mons[i]
                    self.idx = i
                    self.fonte_w, self.fonte_h = m["w"] & ~1, m["h"] & ~1
                    self.regiao = (m["x"], m["y"], m["w"], m["h"])
                    self.alvo_nome = "Segunda tela" if m.get("virtual") else f"Monitor {i + 1}"
                    self._usar_dxgi(m)
            elif alvo.startswith("janela:"):
                hwnd = int(alvo.split(":", 1)[1])
                if janelas_pc.existe(hwnd):
                    janelas_pc.trazer_para_frente(hwnd)
                    time.sleep(0.25)
                    reg = janelas_pc.regiao_captura(hwnd)
                    if reg:
                        mon, self.ox, self.oy, self.fonte_w, self.fonte_h, vx, vy = reg
                        self.idx = mon["idx"]
                        self._usar_dxgi(mon)
                        self.recorte = True
                        self.hwnd = hwnd
                        self.regiao = (vx, vy, self.fonte_w, self.fonte_h)
                        self.alvo_nome = janelas_pc._titulo(hwnd)[:60] or "Aplicativo"
                if not self.hwnd:
                    self.aviso = "Esse aplicativo não está mais aberto (ou está pequeno demais): transmitindo a tela inteira"
        except Exception as e:
            self.aviso = f"Não deu para capturar o que foi escolhido ({e}): transmitindo a tela inteira"
            self.idx, self.adaptador, self.recorte, self.segunda_tela = 0, 0, False, False
            self.fonte_w, self.fonte_h = tela_w, tela_h
        self.chave_fonte = (self.idx, self.ox, self.oy, self.fonte_w, self.fonte_h)

    def _usar_dxgi(self, mon):
        """Placa e saída certas para o ddagrab (o índice do Windows nem sempre bate com o do DXGI)."""
        import tela_virtual

        par = tela_virtual.achar_saida_dxgi(mon.get("dispositivo", "")) if mon.get("dispositivo") else None
        if par:
            self.adaptador, self.idx = par

    # Formas de capturar, da mais rápida para a mais compatível.
    def _metodos(self):
        fps = int(self.cfg.get("fps", 60))
        w, h = self.w, self.h
        cursor = 1 if self.cfg.get("cursor", True) is not False else 0
        # framerate=1000 + filtro fps: o ddagrab espera entre quadros com o relógio padrão do Windows
        # (15,6 ms no ffmpeg, que não pede um mais fino), o que trava a captura em ~64 quadros/s.
        # Pedindo 1000 ele nunca dorme; o filtro fps entrega o ritmo exato (120 numa tela de 120 Hz).
        dda = f"ddagrab=output_idx={self.idx}:framerate=1000:draw_mouse={cursor}"
        if self.recorte:
            dda += f":video_size={self.fonte_w}x{self.fonte_h}:offset_x={self.ox}:offset_y={self.oy}"
        dda += f",fps={fps}"
        gx, gy = (self.regiao[0], self.regiao[1]) if self.regiao else (0, 0)
        m = []
        if self.nativo:
            m.append(("gpu", ["-f", "lavfi", "-i", dda]))
        else:
            m.append(("gpu-d3d11", ["-f", "lavfi", "-i", f"{dda},scale_d3d11=width={w}:height={h}"]))
            m.append(("gpu-cuda", ["-f", "lavfi", "-i", f"{dda},hwmap=derive_device=cuda,scale_cuda={w}:{h}"]))
        m.append(("cpu-escala", ["-f", "lavfi", "-i",
                                 f"{dda},hwdownload,format=bgra,scale={w}:{h}:flags=fast_bilinear,format=nv12"]))
        m.append(("gdi", ["-f", "gdigrab", "-framerate", str(fps), "-draw_mouse", str(cursor),
                          "-offset_x", str(gx), "-offset_y", str(gy),
                          "-video_size", f"{self.fonte_w}x{self.fonte_h}", "-i", "desktop",
                          "-vf", f"scale={w}:{h},format=yuv420p"]))
        if self.adaptador:
            # Monitor em outra placa (ex.: a segunda tela): o ddagrab usa o aparelho D3D11 dado aqui
            hw = ["-init_hw_device", f"d3d11va=dda:{self.adaptador}", "-filter_hw_device", "dda"]
            m = [(n, hw + ["-filter_complex", e[3]] if e[:3] == ["-f", "lavfi", "-i"] else e) for n, e in m]
        return m

    def _comando(self, metodo, entrada):
        fps = int(self.cfg.get("fps", 60))
        kbps = int(self.cfg.get("kbps", 15000))
        gop = max(1, int(fps * float(self.cfg.get("gop", 1.0))))
        hevc = self.cfg.get("codec") == "hevc"
        # Prioridade do codificador (app: Ajustes avançados → PC): menor atraso / equilibrado / qualidade
        preset, tune = {"equilibrado": ("p3", "ll"), "qualidade": ("p5", "hq")}.get(
            str(self.cfg.get("prioridade") or "latencia"), ("p1", "ull"))
        vbr = self.cfg.get("rc") == "vbr"
        buf = max(kbps // fps * (4 if vbr else 2), 200)
        cmd = [achar_ffmpeg(), "-hide_banner", "-loglevel", "error", "-fflags", "nobuffer"] + entrada
        cmd += ["-c:v", "hevc_nvenc" if hevc else "h264_nvenc"]
        cmd += [
            "-preset", preset, "-tune", tune, "-zerolatency", "1", "-delay", "0",
            "-rc", "vbr" if vbr else "cbr", "-b:v", f"{kbps}k",
            "-maxrate", f"{kbps * 3 // 2 if vbr else kbps}k", "-bufsize", f"{buf}k",
            "-g", str(gop), "-bf", "0", "-forced-idr", "1",
            # sem olhar quadros à frente e sem quadro-chave extra em troca de cena:
            # menos atraso e sem picos de tamanho que engasgam o Wi-Fi
            "-rc-lookahead", "0", "-no-scenecut", "1",
        ]
        if not hevc:
            cmd += ["-profile:v", "high"]
        cmd += ["-an", "-flush_packets", "1", "-f", "flv", "-flvflags", "no_duration_filesize", "-"]
        return cmd

    def _comando_cpu(self, entrada):
        """Sem placa NVIDIA: libx264 (só H.264)."""
        fps = int(self.cfg.get("fps", 60))
        kbps = int(self.cfg.get("kbps", 15000))
        gop = max(1, int(fps * float(self.cfg.get("gop", 1.0))))
        preset = {"equilibrado": "superfast", "qualidade": "veryfast"}.get(
            str(self.cfg.get("prioridade") or "latencia"), "ultrafast")
        return [achar_ffmpeg(), "-hide_banner", "-loglevel", "error"] + entrada + [
            "-c:v", "libx264", "-preset", preset, "-tune", "zerolatency",
            "-b:v", f"{kbps}k", "-maxrate", f"{kbps}k", "-bufsize", f"{max(kbps // fps * 2, 200)}k",
            "-g", str(gop), "-bf", "0", "-an", "-flush_packets", "1",
            "-f", "flv", "-flvflags", "no_duration_filesize", "-",
        ]

    def iniciar(self):
        threading.Thread(target=self._rodar, daemon=True).start()

    def _tentar(self, nome, cmd):
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0, creationflags=flags)
        self.proc = proc
        desempenho_pc.otimizar_captura(proc)  # prioridade alta na CPU e na GPU
        gerador = quadros_flv(proc.stdout)
        try:
            primeiro = next(gerador)
        except (EOFError, StopIteration):
            erro = proc.stderr.read().decode(errors="ignore").strip().splitlines()
            proc.kill()
            return None, (erro[-1] if erro else "ffmpeg encerrou")
        self.metodo = nome
        Video.METODO_OK = nome
        return (primeiro, gerador), None

    def _rodar(self):
        desempenho_pc.thread_multimidia("Games")
        if not achar_ffmpeg():
            self.ao_falhar("ffmpeg não encontrado no PC")
            return
        metodos = self._metodos()
        if Video.METODO_OK:
            metodos.sort(key=lambda m: m[0] != Video.METODO_OK)
        resultado, ultimo_erro = None, ""
        for nome, entrada in metodos:
            if self.parar.is_set():
                return
            resultado, ultimo_erro = self._tentar(nome, self._comando(nome, entrada))
            if resultado:
                break
            if self.parar.is_set():
                return
            print(f"    captura '{nome}' indisponível neste PC ({ultimo_erro}); tentando outra")
        if not resultado and self.cfg.get("codec") != "hevc":
            resultado, ultimo_erro = self._tentar("cpu-x264", self._comando_cpu(metodos[-1][1]))
        if not resultado:
            self.ao_falhar(f"não foi possível capturar a tela: {ultimo_erro}")
            return
        print(f"    transmitindo [{self.alvo_nome}] {self.w}x{self.h} @ {self.cfg.get('fps')} fps, "
              f"{self.cfg.get('kbps')} kbps, {self.cfg.get('codec', 'h264')} ({self.metodo})")

        primeiro, gerador = resultado
        n_quadro = 0
        try:
            self._enviar(n_quadro, *primeiro)
            for chave, quadro in gerador:
                if self.parar.is_set():
                    break
                n_quadro += 1
                self._enviar(n_quadro, chave, quadro)
        except (EOFError, OSError):
            pass
        finally:
            self.encerrar()
        if not self.parar.is_set():
            self.ao_falhar("a captura da tela parou")

    def _enviar(self, n_quadro, chave, quadro):
        partes = [quadro[i : i + MAX_PAYLOAD] for i in range(0, len(quadro), MAX_PAYLOAD)] or [b""]
        total = len(partes)
        fec = int(self.cfg.get("fec", 0))
        grupo = 0 if fec <= 0 else max(2, min(50, round(100 / fec)))
        flags = F_CHAVE if chave else 0
        pacotes = []
        for i, p in enumerate(partes):
            pacotes.append(CAB_VIDEO.pack(2, flags, self.seq, n_quadro, i, total, grupo, len(p)) + p)
            self.seq = (self.seq + 1) & 0xFFFFFFFF
        if grupo:
            for g in range(0, total, grupo):
                bloco = partes[g : g + grupo]
                tam = max(len(p) for p in bloco)
                acumulado, xor_tam = 0, 0
                for p in bloco:  # XOR rápido usando inteiros grandes
                    xor_tam ^= len(p)
                    acumulado ^= int.from_bytes(p.ljust(tam, b"\0"), "little")
                pacotes.append(
                    CAB_VIDEO.pack(2, flags | F_PARIDADE, self.seq, n_quadro, g // grupo, total, grupo, xor_tam)
                    + acumulado.to_bytes(tam, "little")
                )
                self.seq = (self.seq + 1) & 0xFFFFFFFF
        # Ritmo: espalha os pacotes do quadro por até ~55% do intervalo entre quadros, em vez de mandar
        # tudo de uma vez. Rajadas enchem a fila do roteador e do Wi-Fi do celular e viram perda de
        # pacote (as travadinhas). Horários absolutos: um sleep que passa do ponto é compensado nos
        # lotes seguintes, então o quadro inteiro nunca atrasa mais que ~0,5 ms.
        n = len(pacotes)
        fps = max(24, int(self.cfg.get("fps") or 60))
        dur = min(0.55 / fps, n * 0.00011)   # ~11 Mbyte/s no pico (≈ 90 Mbit/s), nunca mais que 55% do quadro
        t0 = time.perf_counter()
        for i, pk in enumerate(pacotes):
            try:
                self.sock.sendto(pk, self.destino)
            except OSError:
                pass
            if i % 4 == 3 and i + 1 < n:
                adiantado = t0 + dur * (i + 1) / n - time.perf_counter()
                if adiantado > 0.0006:
                    time.sleep(adiantado - 0.0005)   # o sleep do Windows arredonda ~0,5 ms para cima
        self.quadros_seg += 1
        self.bytes_seg += len(quadro)

    def encerrar(self):
        self.parar.set()
        p = self.proc
        if p and p.poll() is None:
            try:
                p.kill()
            except Exception:
                pass


# --------------------------------------------------------------------------
# Som do PC (WASAPI loopback)
# --------------------------------------------------------------------------
class Audio:
    def __init__(self, sock, destino):
        self.sock = sock
        self.destino = destino
        self.parar = threading.Event()
        self.erro = None

    def iniciar(self):
        threading.Thread(target=self._rodar, daemon=True).start()

    def _rodar(self):
        desempenho_pc.thread_multimidia("Pro Audio")
        try:
            import warnings

            import numpy as np
            import soundcard as sc

            warnings.filterwarnings("ignore")
        except Exception as e:
            print(f"    som desligado: {e}")
            return
        try:
            import comtypes  # noqa: F401  (soundcard precisa de COM inicializado por thread)
        except Exception:
            pass
        try:
            ctypes.windll.ole32.CoInitializeEx(None, 0)
        except Exception:
            pass
        seq = 0
        bloco = 240  # 5 ms
        while not self.parar.is_set():
            try:
                alto = sc.default_speaker()
                mic = sc.get_microphone(id=str(alto.name), include_loopback=True)
                with mic.recorder(samplerate=48000, channels=2, blocksize=bloco) as rec:
                    while not self.parar.is_set():
                        dados = rec.record(numframes=bloco)
                        pcm = (np.clip(dados, -1, 1) * 32767).astype("<i2").tobytes()
                        self.sock.sendto(CAB_AUDIO.pack(3, seq) + pcm, self.destino)
                        seq = (seq + 1) & 0xFFFFFFFF
            except Exception as e:
                if not self.parar.is_set():
                    print(f"    som: {e}; tentando de novo")
                    time.sleep(1)

    def encerrar(self):
        self.parar.set()


# --------------------------------------------------------------------------
# Som só no celular: muta o PC (sem perder a captura) e restaura depois
# --------------------------------------------------------------------------
class SomPC:
    _trava = threading.Lock()
    estado = "normal"  # "normal" ou "so-celular"

    @classmethod
    def _rodar(cls, acao):
        import sys

        with cls._trava:
            try:
                subprocess.run(comando_auxiliar("som_pc", acao), capture_output=True, timeout=15,
                               creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            except Exception as e:
                print(f"    som do PC: não consegui mudar ({e})")

    @classmethod
    def definir(cls, so_celular: bool, esperar=False):
        alvo = "so-celular" if so_celular else "normal"
        if alvo == cls.estado:
            return
        cls.estado = alvo
        acao = "so-celular" if so_celular else "restaurar"
        print("    som: " + ("só no celular (PC no mudo)" if so_celular else "volta a sair no PC"))
        if esperar:
            cls._rodar(acao)
        else:
            threading.Thread(target=cls._rodar, args=(acao,), daemon=True).start()

    @classmethod
    def recuperar(cls):
        """Se o programa fechou de repente com o PC mutado, devolve o som."""
        if (DADOS / "som_salvo.json").exists():
            cls.estado = "so-celular"
            cls.definir(False, esperar=True)


# --------------------------------------------------------------------------
# Sessão de um celular
# --------------------------------------------------------------------------
class Sessao:
    def __init__(self, servidor, ip, writer):
        self.servidor = servidor
        self.ip = ip
        self.writer = writer
        self.token = secrets.randbits(32)
        self.pad = None
        self.video = None
        self.audio = None
        self.ultima_seq = -1
        self.loop = asyncio.get_running_loop()
        self.desde = time.time()
        self.jogador = None
        self.cfg = {}
        self.cfg_completo = None
        self.ultimas = {}
        self.teclas = set()   # teclas e botões do mouse apertados (soltos ao desconectar)
        self.botoes_mouse = set()
        self.toque = None     # toque de verdade do Windows (segunda tela)

    # ---- segunda tela (o celular vira um monitor a mais do Windows)
    def preparar_tela(self, cfg):
        """Liga (ou desliga) o monitor virtual antes de começar o vídeo. Roda fora do loop (demora)."""
        import tela_virtual

        if cfg.get("video", True) and cfg.get("alvo") == "virtual":
            try:
                mon = tela_virtual.ligar(self.token, cfg.get("tela_w") or 1920, cfg.get("tela_h") or 1080,
                                         cfg.get("tela_hz") or 60, str(cfg.get("tela_pos") or "direita"),
                                         hz_lista=cfg.get("tela_hz_lista") or [],
                                         nome=str(cfg.get("tela_nome") or "Celular"),
                                         mm=(int(cfg.get("tela_mm_w") or 0), int(cfg.get("tela_mm_h") or 0)),
                                         escala=int(cfg.get("tela_escala") or 0))
                cfg["_monitor_virtual"] = mon
                # a transmissão anda na taxa do monitor (120 Hz no celular de 120 Hz)
                cfg["fps"] = int(mon.get("hz") or cfg.get("fps") or 60)
                if mon.get("aviso"):
                    self.mandar_de_thread({"t": "aviso", "msg": mon["aviso"]})
            except Exception as e:
                print(f"    segunda tela: {e}")
                cfg["_monitor_virtual"] = None
                self.mandar_de_thread({"t": "aviso", "msg": f"Não deu para ligar a segunda tela: {e}"})
        else:
            tela_virtual.desligar(self.token)
        return cfg

    def tocar(self, msg):
        """Dedos na tela do celular: [[id, x, y], ...] com x, y de 0 a 65535 dentro do vídeo."""
        reg = self.video.regiao if self.video else None
        if not reg:
            return
        if self.toque is None:
            import toque_pc

            self.toque = toque_pc.Toque()
        rx, ry, rw, rh = reg
        dedos = {}
        for d in msg.get("p") or []:
            try:
                k, x, y = int(d[0]), max(0, min(65535, int(d[1]))), max(0, min(65535, int(d[2])))
            except (TypeError, ValueError, IndexError):
                continue
            dedos[k] = (rx + x * (rw - 1) // 65535, ry + y * (rh - 1) // 65535)
        self.toque.atualizar(dedos)

    # ---- mouse e teclado do PC
    def mouse_mover(self, dx, dy):
        entrada_pc.mover(dx, dy)

    def mouse_absoluto(self, x, y):
        """x, y de 0 a 65535 dentro do vídeo: vira um ponto da área transmitida (tela ou janela)."""
        reg = self.video.regiao if self.video else None
        if reg:
            rx, ry, rw, rh = reg
            entrada_pc.mover_pixel(rx + x * (rw - 1) // 65535, ry + y * (rh - 1) // 65535)
        else:
            entrada_pc.mover_absoluto(x, y)

    def lista_alvos(self):
        try:
            mons = janelas_pc.monitores()
            jans = janelas_pc.janelas()
        except Exception as e:
            mons, jans = [], []
            print(f"    lista de janelas: {e}")
        import tela_virtual

        try:
            segunda = tela_virtual.estado()["disponivel"]
        except Exception:
            segunda = False
        mons = [m for m in mons if not m.get("virtual")]   # a segunda tela aparece como opção própria
        return {"t": "janelas", "atual": self.cfg.get("alvo") or "tela", "segunda_tela": segunda,
                "monitores": [{"id": f"monitor:{m['idx']}", "nome": f"Monitor {m['idx'] + 1}"
                               + (" (principal)" if m["principal"] else ""), "w": m["w"], "h": m["h"]} for m in mons],
                "janelas": [{"id": f"janela:{j['id']}", "titulo": j["titulo"], "app": j["app"],
                             "w": j["w"], "h": j["h"], "minimizada": j["minimizada"]} for j in jans]}

    def vigiar_segunda_tela(self):
        """Chamado a cada segundo: se o Windows ou um jogo trocou a resolução/taxa da segunda tela
        (ex.: o jogo em 1920x1080 a 120 Hz), recomeça a captura no modo novo."""
        v = self.video
        if not v or not v.segunda_tela or not self.cfg_completo:
            return
        import tela_virtual

        mon = tela_virtual.monitor_virtual()
        if not mon:
            return
        if (mon["w"] & ~1, mon["h"] & ~1, int(mon["hz"])) == (v.fonte_w, v.fonte_h, int(self.cfg.get("fps") or 60))                 and v.regiao and (mon["x"], mon["y"]) == v.regiao[:2]:
            return
        print(f"    segunda tela mudou para {mon['w']}x{mon['h']} @ {mon['hz']} Hz: ajustando a captura")
        novo = dict(self.cfg_completo, _monitor_virtual=mon, fps=int(mon["hz"]))
        self.configurar(novo)

    def vigiar_janela(self):
        """Chamado a cada segundo: se a janela transmitida mexeu, recomeça o vídeo no lugar novo."""
        self.vigiar_segunda_tela()
        v = self.video
        if not v or not v.hwnd or not self.cfg_completo:
            return
        if not janelas_pc.existe(v.hwnd):
            self.mandar({"t": "aviso", "msg": "O aplicativo foi fechado: voltando para a tela inteira"})
            novo = dict(self.cfg_completo, alvo="tela")
            self.configurar(novo)
            return
        if janelas_pc.minimizada(v.hwnd):
            return
        reg = janelas_pc.regiao_captura(v.hwnd)
        if reg and (reg[0]["idx"], reg[1], reg[2], reg[3], reg[4]) != v.chave_fonte:
            print("    a janela mudou de lugar/tamanho: ajustando a captura")
            self.configurar(self.cfg_completo)

    def comando_entrada(self, msg):
        t = msg.get("t")
        try:
            if t == "mb":
                b, v = int(msg.get("b", 0)), bool(msg.get("v"))
                entrada_pc.botao(b, v)
                (self.botoes_mouse.add if v else self.botoes_mouse.discard)(b)
            elif t == "roda":
                entrada_pc.roda(max(-20, min(20, int(msg.get("v", 0)))), bool(msg.get("h")))
            elif t == "tecla":
                vk, v = int(msg.get("vk", 0)), bool(msg.get("v"))
                if 0 < vk < 256:
                    entrada_pc.tecla(vk, v)
                    (self.teclas.add if v else self.teclas.discard)(vk)
            elif t == "texto":
                entrada_pc.texto(str(msg.get("s", ""))[:200])
        except Exception as e:
            print(f"    entrada: {e}")

    def soltar_entrada(self):
        if self.teclas or self.botoes_mouse:
            print(f"    soltando teclas/botões presos: {sorted(self.teclas)} {sorted(self.botoes_mouse)}")
        for vk in list(self.teclas):
            entrada_pc.tecla(vk, False)
        for b in list(self.botoes_mouse):
            entrada_pc.botao(b, False)
        self.teclas.clear()
        self.botoes_mouse.clear()

    def mandar(self, obj):
        try:
            self.writer.write((json.dumps(obj) + "\n").encode())
        except Exception:
            pass

    def mandar_de_thread(self, obj):
        self.loop.call_soon_threadsafe(self.mandar, obj)

    def criar_controle(self):
        """Cria o controle virtual (pode demorar: roda fora do loop). Devolve um aviso ou None."""
        def vibrar(grande, pequeno, jogador):
            if jogador:
                self.jogador = jogador
            msg = {"t": "vib", "g": grande, "p": pequeno}
            if self.jogador:
                msg["j"] = self.jogador
            self.mandar_de_thread(msg)

        self.pad, aviso = controles_pc.criar_pad(vibrar)
        if self.pad:
            print(f"    controle no PC: {self.pad.nome} ({self.pad.driver})")
        return aviso

    def aplicar_entrada(self, seq, botoes, lt, rt, lx, ly, rx, ry):
        if not self.pad:
            return
        # Aceita só pacotes mais novos (tolera reinício do contador).
        if self.ultima_seq >= 0 and 0 < (self.ultima_seq - seq) & 0xFFFFFFFF < 0x80000000:
            return
        self.ultima_seq = seq
        self.pad.atualizar(botoes, lt, rt, lx, ly, rx, ry)

    def configurar(self, cfg):
        self.parar_midia()
        self.cfg_completo = dict(cfg)
        self.cfg = {k: cfg.get(k) for k in ("video", "audio", "som", "altura", "fps", "kbps", "codec", "fec", "gop",
                                            "alvo", "prioridade", "rc", "cursor", "tela_pos")}
        if self.toque:
            self.toque.soltar()
        self.ultimas = {}
        if not cfg.get("video", True):
            SomPC.definir(False)
            desempenho_pc.PlanoEnergia.usar(self.token, False)
            self.mandar({"t": "formato", "video": False})
            return
        porta = int(cfg.get("porta", 0))
        if not porta:
            return
        destino = (self.ip, porta)
        sock = self.servidor.sock_midia
        self.video = Video(sock, destino, cfg, lambda msg: self.mandar_de_thread({"t": "erro", "msg": msg}))
        if self.video.aviso:
            self.mandar({"t": "aviso", "msg": self.video.aviso})
            if self.cfg.get("alvo") == "virtual":
                import tela_virtual

                threading.Thread(target=tela_virtual.desligar, args=(self.token,), daemon=True).start()
            self.cfg["alvo"] = "tela"
            self.cfg_completo["alvo"] = "tela"
        self.mandar({"t": "formato", "video": True, "w": self.video.w, "h": self.video.h,
                     "codec": cfg.get("codec", "h264"), "fps": cfg.get("fps", 60), "alvo": self.video.alvo_nome,
                     "segunda_tela": self.video.segunda_tela})
        self.video.iniciar()
        desempenho_pc.PlanoEnergia.usar(self.token, True)
        audio = cfg.get("audio", True)
        SomPC.definir(bool(audio and cfg.get("som") == "celular"))
        if audio:
            self.audio = Audio(sock, destino)
            self.audio.iniciar()

    def parar_midia(self):
        if self.video:
            self.video.encerrar()
            self.video = None
        if self.audio:
            self.audio.encerrar()
            self.audio = None

    def fechar(self):
        import tela_virtual

        self.parar_midia()
        self.soltar_entrada()
        if self.toque:
            self.toque.fechar()
            self.toque = None
        threading.Thread(target=tela_virtual.desligar, args=(self.token,), daemon=True).start()
        desempenho_pc.PlanoEnergia.usar(self.token, False)
        if self.cfg.get("som") == "celular":
            SomPC.definir(False)
        if self.pad:
            try:
                self.pad.fechar()
            except Exception as e:
                print(f"    ao remover o controle: {e}")
            self.pad = None


class ProtocoloEntrada(asyncio.DatagramProtocol):
    def __init__(self, servidor):
        self.servidor = servidor

    def datagram_received(self, dados, addr):
        if not dados:
            return
        tipo = dados[0]
        if tipo == 1 and len(dados) >= ENTRADA.size:  # o app antigo mandava 2 bytes a mais no fim
            _, token, seq, botoes, lt, rt, lx, ly, rx, ry = ENTRADA.unpack_from(dados)
            s = self.servidor.sessoes.get(token)
            if s and s.ip == addr[0]:
                s.aplicar_entrada(seq, botoes, lt, rt, lx, ly, rx, ry)
        elif tipo in (2, 4) and len(dados) == MOUSE.size:
            _, token, a, b = MOUSE.unpack(dados)
            s = self.servidor.sessoes.get(token)
            if s and s.ip == addr[0]:
                if tipo == 2:
                    s.mouse_mover(a, b)
                else:
                    s.mouse_absoluto(a & 0xFFFF, b & 0xFFFF)


class ProtocoloDescoberta(asyncio.DatagramProtocol):
    def connection_made(self, transporte):
        self.t = transporte

    def datagram_received(self, dados, addr):
        if dados.strip() == b"CONTROLE?":
            resp = {"nome": socket.gethostname(), "porta": PORTA_CONTROLE}
            self.t.sendto(b"CONTROLE!" + json.dumps(resp).encode(), addr)


class ServidorApp:
    def __init__(self, codigo):
        self.codigo = codigo
        self.sessoes = {}
        self.sock_midia = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.sock_midia.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 4 * 1024 * 1024)

    async def cliente(self, reader, writer):
        ip = writer.get_extra_info("peername")[0]
        sock = writer.get_extra_info("socket")
        if sock:
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        sessao = None
        try:
            linha = await asyncio.wait_for(reader.readline(), 10)
            ola = json.loads(linha or b"{}")
            if ola.get("t") != "ola" or not secrets.compare_digest(str(ola.get("c", "")), self.codigo):
                writer.write(b'{"t":"erro","msg":"C\\u00f3digo de acesso errado"}\n')
                await writer.drain()
                return
            sessao = Sessao(self, ip, writer)
            # Só uma transmissão por vez: quem entra por último assume o vídeo.
            if ola.get("video", True):
                for s in self.sessoes.values():
                    s.parar_midia()
            # Segunda tela sem controle: não cria o controle de Xbox no PC (os jogos não veem um controle a mais)
            if ola.get("controle", True):
                aviso = await asyncio.to_thread(sessao.criar_controle)
                if aviso:
                    sessao.mandar({"t": "aviso", "msg": aviso})
            self.sessoes[sessao.token] = sessao
            tela_w, tela_h = tamanho_tela()
            sessao.mandar({"t": "ok", "token": sessao.token, "porta_entrada": PORTA_ENTRADA,
                           "tela_w": tela_w, "tela_h": tela_h, "nome": socket.gethostname()})
            print(f"[+] App conectado: {ip}" + (" (segunda tela)" if ola.get("alvo") == "virtual" else ""))
            sessao.configurar(await asyncio.to_thread(sessao.preparar_tela, ola))
            stats = asyncio.create_task(self._estatisticas(sessao))
            try:
                while True:
                    linha = await reader.readline()
                    if not linha:
                        break
                    try:
                        msg = json.loads(linha)
                    except ValueError:
                        continue
                    t = msg.get("t")
                    if t == "ping":
                        sessao.mandar({"t": "pong", "ts": msg.get("ts")})
                    elif t == "config":
                        print(f"    nova qualidade pedida por {ip}")
                        sessao.parar_midia()
                        sessao.configurar(await asyncio.to_thread(sessao.preparar_tela, msg))
                    elif t == "toque":
                        sessao.tocar(msg)
                    elif t in ("mb", "roda", "tecla", "texto"):
                        sessao.comando_entrada(msg)
                    elif t == "janelas":
                        sessao.mandar(await asyncio.to_thread(sessao.lista_alvos))
                    await writer.drain()
            finally:
                stats.cancel()
        except (asyncio.TimeoutError, ConnectionError, ValueError):
            pass
        finally:
            if sessao:
                sessao.fechar()
                self.sessoes.pop(sessao.token, None)
                print(f"[-] App desconectado: {ip}")
            try:
                writer.close()
            except Exception:
                pass

    async def _estatisticas(self, s):
        while True:
            await asyncio.sleep(1)
            v = s.video
            if v:
                s.ultimas = {"fps": v.quadros_seg, "kbps": v.bytes_seg * 8 // 1000, "metodo": v.metodo,
                             "w": v.w, "h": v.h}
                s.mandar(dict(s.ultimas, t="stats"))
                v.quadros_seg = 0
                v.bytes_seg = 0
                try:
                    s.vigiar_janela()
                except Exception as e:
                    print(f"    vigiar janela: {e}")

    def estado(self):
        """Resumo das sessões para o painel do PC."""
        lista = []
        for s in self.sessoes.values():
            lista.append({"tipo": "app", "ip": s.ip, "desde": s.desde, "jogador": s.jogador,
                          "cfg": s.cfg, "ao_vivo": s.ultimas, "transmitindo": s.video is not None,
                          "segunda_tela": bool(s.video and s.video.segunda_tela),
                          "controle": s.pad.nome if s.pad else None})
        return lista

    async def iniciar(self):
        _windows_alta_precisao()
        await asyncio.to_thread(SomPC.recuperar)
        await asyncio.to_thread(desempenho_pc.PlanoEnergia.recuperar)
        loop = asyncio.get_running_loop()
        servidor = await asyncio.start_server(self.cliente, "0.0.0.0", PORTA_CONTROLE)
        await loop.create_datagram_endpoint(lambda: ProtocoloEntrada(self), local_addr=("0.0.0.0", PORTA_ENTRADA))
        await loop.create_datagram_endpoint(ProtocoloDescoberta, local_addr=("0.0.0.0", PORTA_DESCOBERTA),
                                            allow_broadcast=True)
        return servidor
