"""Monitores e janelas do Windows: o que o celular pode escolher para transmitir.

As coordenadas são do "desktop virtual" em pixels físicos (o servidor chama
DPI por monitor), as mesmas que o ddagrab e o gdigrab usam.
"""

import ctypes
import os
from ctypes import wintypes

user32 = ctypes.WinDLL("user32", use_last_error=True)
dwmapi = ctypes.WinDLL("dwmapi")
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)

GWL_EXSTYLE = -20
WS_EX_TOOLWINDOW = 0x00000080
WS_EX_NOACTIVATE = 0x08000000
DWMWA_EXTENDED_FRAME_BOUNDS = 9
DWMWA_CLOAKED = 14
MONITORINFOF_PRIMARY = 1
SW_RESTORE = 9

user32.GetWindowLongW.restype = ctypes.c_long
user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
user32.IsWindow.argtypes = [wintypes.HWND]
user32.IsWindowVisible.argtypes = [wintypes.HWND]
user32.IsIconic.argtypes = [wintypes.HWND]
user32.GetWindow.argtypes = [wintypes.HWND, ctypes.c_uint]
user32.GetWindow.restype = wintypes.HWND
user32.GetWindowLongW.argtypes = [wintypes.HWND, ctypes.c_int]
user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
user32.ShowWindow.argtypes = [wintypes.HWND, ctypes.c_int]
user32.SetForegroundWindow.argtypes = [wintypes.HWND]
user32.BringWindowToTop.argtypes = [wintypes.HWND]
user32.GetWindowRect.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.RECT)]
dwmapi.DwmGetWindowAttribute.argtypes = [wintypes.HWND, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD]
kernel32.OpenProcess.restype = wintypes.HANDLE
kernel32.QueryFullProcessImageNameW.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.LPWSTR,
                                                ctypes.POINTER(wintypes.DWORD)]


class MONITORINFO(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.DWORD), ("rcMonitor", wintypes.RECT),
                ("rcWork", wintypes.RECT), ("dwFlags", wintypes.DWORD), ("szDevice", wintypes.WCHAR * 32)]


def monitores():
    """Lista [{idx, x, y, w, h, principal, dispositivo, virtual}]; o principal primeiro.

    dispositivo = "\\\\.\\DISPLAYn"; virtual = é a segunda tela do celular (monitor virtual).
    """
    import tela_virtual

    lista = []
    PROC = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HMONITOR, wintypes.HDC,
                              ctypes.POINTER(wintypes.RECT), wintypes.LPARAM)
    virtuais = tela_virtual.dispositivos_virtuais()

    def cb(hmon, hdc, rc, lp):
        mi = MONITORINFO()
        mi.cbSize = ctypes.sizeof(MONITORINFO)
        user32.GetMonitorInfoW(hmon, ctypes.byref(mi))
        r = mi.rcMonitor
        lista.append({"x": r.left, "y": r.top, "w": r.right - r.left, "h": r.bottom - r.top,
                      "principal": bool(mi.dwFlags & MONITORINFOF_PRIMARY),
                      "dispositivo": mi.szDevice, "virtual": mi.szDevice in virtuais})
        return True

    user32.EnumDisplayMonitors(None, None, PROC(cb), 0)
    lista.sort(key=lambda m: not m["principal"])
    for i, m in enumerate(lista):
        m["idx"] = i
    return lista


def _titulo(hwnd):
    n = user32.GetWindowTextLengthW(hwnd)
    if n <= 0:
        return ""
    buf = ctypes.create_unicode_buffer(n + 1)
    user32.GetWindowTextW(hwnd, buf, n + 1)
    return buf.value


def _programa(hwnd):
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    h = kernel32.OpenProcess(0x1000, False, pid.value)  # PROCESS_QUERY_LIMITED_INFORMATION
    if not h:
        return "", pid.value
    try:
        buf = ctypes.create_unicode_buffer(520)
        n = wintypes.DWORD(520)
        if kernel32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(n)):
            return os.path.basename(buf.value), pid.value
        return "", pid.value
    finally:
        kernel32.CloseHandle(h)


def _escondida(hwnd):
    cloaked = ctypes.c_int(0)
    dwmapi.DwmGetWindowAttribute(hwnd, DWMWA_CLOAKED, ctypes.byref(cloaked), ctypes.sizeof(cloaked))
    return cloaked.value != 0


def retangulo(hwnd):
    """(x, y, w, h) da janela sem a sombra invisível do Windows 10/11."""
    r = wintypes.RECT()
    if dwmapi.DwmGetWindowAttribute(hwnd, DWMWA_EXTENDED_FRAME_BOUNDS, ctypes.byref(r), ctypes.sizeof(r)) != 0:
        if not user32.GetWindowRect(hwnd, ctypes.byref(r)):
            return None
    return r.left, r.top, r.right - r.left, r.bottom - r.top


IGNORAR = {"textinputhost.exe", "shellexperiencehost.exe", "searchhost.exe", "startmenuexperiencehost.exe",
           "applicationframehost.exe", "systemsettings.exe", "lockapp.exe"}


def janelas():
    """Janelas de aplicativos abertas: [{id, titulo, app, w, h, minimizada}]."""
    lista = []
    meu_pid = os.getpid()
    PROC = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def cb(hwnd, lp):
        try:
            if not user32.IsWindowVisible(hwnd) or user32.GetWindow(hwnd, 4):  # GW_OWNER: janela filha/diálogo
                return True
            ex = user32.GetWindowLongW(hwnd, GWL_EXSTYLE)
            if ex & (WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE) or _escondida(hwnd):
                return True
            titulo = _titulo(hwnd).strip()
            if not titulo or titulo in ("Program Manager",) or "Controle pelo celular" in titulo \
                    or titulo.startswith("Controle Stream"):
                return True
            app, pid = _programa(hwnd)
            if pid == meu_pid or app.lower() in IGNORAR:
                return True
            minimizada = bool(user32.IsIconic(hwnd))
            r = retangulo(hwnd)
            if not r or (not minimizada and (r[2] < 120 or r[3] < 80)):
                return True
            lista.append({"id": int(hwnd), "titulo": titulo[:80], "app": app.rsplit(".", 1)[0],
                          "w": r[2], "h": r[3], "minimizada": minimizada})
        except Exception:
            pass
        return True

    user32.EnumWindows(PROC(cb), 0)
    return lista


def existe(hwnd):
    return bool(user32.IsWindow(hwnd))


def minimizada(hwnd):
    return bool(user32.IsIconic(hwnd))


def trazer_para_frente(hwnd):
    """Restaura (se minimizada) e põe a janela na frente, para a captura pegar ela."""
    if user32.IsIconic(hwnd):
        user32.ShowWindow(hwnd, SW_RESTORE)
    # O Windows só deixa trocar o foco logo depois de uma tecla: um ALT solto destrava.
    user32.keybd_event(0x12, 0, 0, 0)
    user32.keybd_event(0x12, 0, 2, 0)
    user32.SetForegroundWindow(hwnd)
    user32.BringWindowToTop(hwnd)


def regiao_captura(hwnd):
    """Para capturar uma janela: (monitor, ox, oy, w, h, x_virtual, y_virtual) ou None.

    Usa o monitor onde está o centro da janela e corta o que sair dele.
    Largura e altura ficam pares (exigência do codificador).
    """
    r = retangulo(hwnd)
    if not r:
        return None
    x, y, w, h = r
    cx, cy = x + w // 2, y + h // 2
    mons = monitores()
    mon = next((m for m in mons if m["x"] <= cx < m["x"] + m["w"] and m["y"] <= cy < m["y"] + m["h"]),
               mons[0] if mons else None)
    if not mon:
        return None
    x0, y0 = max(x, mon["x"]), max(y, mon["y"])
    x1, y1 = min(x + w, mon["x"] + mon["w"]), min(y + h, mon["y"] + mon["h"])
    w, h = (x1 - x0) & ~1, (y1 - y0) & ~1
    if w < 160 or h < 96:
        return None
    return mon, x0 - mon["x"], y0 - mon["y"], w, h, x0, y0
