"""Mouse e teclado do PC controlados pelo celular (Windows SendInput).

As teclas são enviadas por scancode, que é o que os jogos (DirectInput/Raw Input)
leem; o texto digitado no teclado do celular vai como Unicode.
"""

import ctypes
from ctypes import wintypes

user32 = ctypes.WinDLL("user32", use_last_error=True)
ULONG_PTR = ctypes.c_size_t


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", wintypes.LONG), ("dy", wintypes.LONG), ("mouseData", wintypes.DWORD),
                ("dwFlags", wintypes.DWORD), ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", wintypes.WORD), ("wScan", wintypes.WORD), ("dwFlags", wintypes.DWORD),
                ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [("uMsg", wintypes.DWORD), ("wParamL", wintypes.WORD), ("wParamH", wintypes.WORD)]


class _U(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", wintypes.DWORD), ("u", _U)]


MOVE, ABSOLUTO, RODA, RODA_H = 0x0001, 0x8000, 0x0800, 0x1000
BOTOES = {0: (0x0002, 0x0004), 1: (0x0008, 0x0010), 2: (0x0020, 0x0040)}  # esquerdo, direito, meio
K_EXT, K_SOLTA, K_UNICODE, K_SCAN = 0x0001, 0x0002, 0x0004, 0x0008
# Teclas que precisam da flag "estendida" no scancode
ESTENDIDAS = {0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B, 0x5C, 0x5D, 0xA3, 0xA5, 0x6F}


def _enviar(*entradas):
    arr = (INPUT * len(entradas))(*entradas)
    n = user32.SendInput(len(entradas), arr, ctypes.sizeof(INPUT))
    if n != len(entradas):
        print(f"    SendInput falhou ({n}/{len(entradas)}), erro {ctypes.get_last_error()}")


def _mouse(flags, dx=0, dy=0, dados=0):
    return INPUT(0, _U(mi=MOUSEINPUT(dx, dy, dados & 0xFFFFFFFF, flags, 0, 0)))


def _tecla(vk=0, scan=0, flags=0):
    return INPUT(1, _U(ki=KEYBDINPUT(vk, scan, flags, 0, 0)))


def mover(dx: int, dy: int):
    if dx or dy:
        _enviar(_mouse(MOVE, dx, dy))


def mover_absoluto(x: int, y: int):
    """x, y de 0 a 65535 na tela principal (a mesma que é transmitida)."""
    _enviar(_mouse(MOVE | ABSOLUTO, x, y))


def mover_pixel(x: int, y: int):
    """Leva o mouse a um pixel do desktop virtual (funciona em qualquer monitor)."""
    m = user32.GetSystemMetrics
    vx, vy, vw, vh = m(76), m(77), max(2, m(78)), max(2, m(79))
    nx = round((x - vx) * 65535 / (vw - 1))
    ny = round((y - vy) * 65535 / (vh - 1))
    _enviar(_mouse(MOVE | ABSOLUTO | 0x4000, max(0, min(65535, nx)), max(0, min(65535, ny))))  # 0x4000 = desktop virtual


def botao(b: int, apertado: bool):
    if b in BOTOES:
        _enviar(_mouse(BOTOES[b][0 if apertado else 1]))


def roda(passos: int, horizontal=False):
    if passos:
        _enviar(_mouse(RODA_H if horizontal else RODA, dados=int(passos) * 120))


def tecla(vk: int, apertada: bool):
    vk &= 0xFF
    scan = user32.MapVirtualKeyW(vk, 0)
    flags = 0 if apertada else K_SOLTA
    if scan:
        flags |= K_SCAN
        if vk in ESTENDIDAS:
            flags |= K_EXT
        _enviar(_tecla(0, scan, flags))
    else:
        _enviar(_tecla(vk, 0, flags))


def texto(s: str):
    entradas = []
    for ch in s:
        if ch == "\n":
            tecla(0x0D, True)
            tecla(0x0D, False)
            continue
        dados = ch.encode("utf-16-le")
        for i in range(0, len(dados), 2):
            unidade = int.from_bytes(dados[i : i + 2], "little")
            entradas.append(_tecla(0, unidade, K_UNICODE))
            entradas.append(_tecla(0, unidade, K_UNICODE | K_SOLTA))
    if entradas:
        _enviar(*entradas)
