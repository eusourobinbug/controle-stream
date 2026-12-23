"""Segunda tela: o celular vira um monitor a mais do Windows.

Como funciona:
- O driver "Virtual Display Driver" (MIT, assinado) cria um monitor de verdade para o Windows
  (Configurações → Tela mostra "2"). Ligar e desligar o adaptador precisa de administrador, então
  quem faz é a ponte ControleHID.exe (comando "tela ... ligar/desligar"), que já abre elevada.
- Depois que o monitor aparece, este módulo põe a resolução exata do celular e a posição escolhida
  (à direita, à esquerda, em cima ou embaixo do monitor principal), sem precisar de administrador.
- A captura usa o ddagrab com o adaptador e a saída DXGI certos (achar_saida_dxgi): o monitor
  virtual pode estar em outra placa/saída que não a do índice do Windows.
"""

import ctypes
import threading
import time
from ctypes import wintypes

user32 = ctypes.WinDLL("user32", use_last_error=True)

POSICOES = ("direita", "esquerda", "acima", "abaixo")
_trava = threading.Lock()
_dono = None          # token da sessão que ligou a segunda tela
ultimo_erro = None


# ------------------------------------------------------------------ achar o monitor virtual
class DISPLAY_DEVICEW(ctypes.Structure):
    _fields_ = [("cb", wintypes.DWORD), ("DeviceName", wintypes.WCHAR * 32), ("DeviceString", wintypes.WCHAR * 128),
                ("StateFlags", wintypes.DWORD), ("DeviceID", wintypes.WCHAR * 128), ("DeviceKey", wintypes.WCHAR * 128)]


ATTACHED = 0x1


def _eh_virtual(adaptador: DISPLAY_DEVICEW, monitor: DISPLAY_DEVICEW | None) -> bool:
    texto = (adaptador.DeviceString + " " + adaptador.DeviceID).lower()
    if "virtual display driver" in texto or "mttvdd" in texto:
        return True
    if monitor is not None:
        mid = monitor.DeviceID.upper()
        return "\\MTT" in mid or "VDD BY MTT" in monitor.DeviceString.upper()
    return False


def dispositivos_virtuais() -> set:
    """Nomes ("\\\\.\\DISPLAYn") dos monitores ligados que são a segunda tela."""
    achados = set()
    i = 0
    while True:
        a = DISPLAY_DEVICEW()
        a.cb = ctypes.sizeof(a)
        if not user32.EnumDisplayDevicesW(None, i, ctypes.byref(a), 0):
            break
        i += 1
        if not a.StateFlags & ATTACHED:
            continue
        m = DISPLAY_DEVICEW()
        m.cb = ctypes.sizeof(m)
        tem_monitor = user32.EnumDisplayDevicesW(a.DeviceName, 0, ctypes.byref(m), 0)
        if _eh_virtual(a, m if tem_monitor else None):
            achados.add(a.DeviceName)
    return achados


# ------------------------------------------------------------------ resolução e posição
class DEVMODEW(ctypes.Structure):
    _fields_ = [("dmDeviceName", wintypes.WCHAR * 32), ("dmSpecVersion", wintypes.WORD),
                ("dmDriverVersion", wintypes.WORD), ("dmSize", wintypes.WORD), ("dmDriverExtra", wintypes.WORD),
                ("dmFields", wintypes.DWORD), ("dmPositionX", wintypes.LONG), ("dmPositionY", wintypes.LONG),
                ("dmDisplayOrientation", wintypes.DWORD), ("dmDisplayFixedOutput", wintypes.DWORD),
                ("dmColor", ctypes.c_short), ("dmDuplex", ctypes.c_short), ("dmYResolution", ctypes.c_short),
                ("dmTTOption", ctypes.c_short), ("dmCollate", ctypes.c_short), ("dmFormName", wintypes.WCHAR * 32),
                ("dmLogPixels", wintypes.WORD), ("dmBitsPerPel", wintypes.DWORD), ("dmPelsWidth", wintypes.DWORD),
                ("dmPelsHeight", wintypes.DWORD), ("dmDisplayFlags", wintypes.DWORD),
                ("dmDisplayFrequency", wintypes.DWORD), ("dmICMMethod", wintypes.DWORD),
                ("dmICMIntent", wintypes.DWORD), ("dmMediaType", wintypes.DWORD), ("dmDitherType", wintypes.DWORD),
                ("dmReserved1", wintypes.DWORD), ("dmReserved2", wintypes.DWORD),
                ("dmPanningWidth", wintypes.DWORD), ("dmPanningHeight", wintypes.DWORD)]


DM_POSITION, DM_PELSWIDTH, DM_PELSHEIGHT, DM_DISPLAYFREQUENCY = 0x20, 0x80000, 0x100000, 0x400000
CDS_UPDATEREGISTRY, CDS_NORESET = 0x1, 0x10000000
ENUM_CURRENT_SETTINGS = -1
user32.ChangeDisplaySettingsExW.argtypes = [wintypes.LPCWSTR, ctypes.c_void_p, wintypes.HWND, wintypes.DWORD, ctypes.c_void_p]
user32.EnumDisplaySettingsW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, ctypes.c_void_p]


def _principal():
    import janelas_pc

    for m in janelas_pc.monitores():
        if m["principal"]:
            return m
    return None


def ajustar_modo(dispositivo: str, w: int, h: int, hz: int, posicao: str):
    """Resolução do celular + posição ao lado do monitor principal. Devolve um aviso ou None."""
    dm = DEVMODEW()
    dm.dmSize = ctypes.sizeof(DEVMODEW)
    user32.EnumDisplaySettingsW(dispositivo, ENUM_CURRENT_SETTINGS & 0xFFFFFFFF, ctypes.byref(dm))
    p = _principal()
    px, py, pw, ph = (p["x"], p["y"], p["w"], p["h"]) if p else (0, 0, 1920, 1080)
    x, y = {
        "esquerda": (px - w, py),
        "acima": (px + (pw - w) // 2, py - h),
        "abaixo": (px + (pw - w) // 2, py + ph),
    }.get(posicao, (px + pw, py))
    dm.dmPelsWidth, dm.dmPelsHeight, dm.dmDisplayFrequency = w, h, hz
    dm.dmPositionX, dm.dmPositionY = x, y
    dm.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT | DM_DISPLAYFREQUENCY | DM_POSITION
    r = user32.ChangeDisplaySettingsExW(dispositivo, ctypes.byref(dm), None, CDS_UPDATEREGISTRY | CDS_NORESET, None)
    if r != 0 and hz != 60:   # o driver pode não aceitar a taxa do celular: tenta 60 Hz
        dm.dmDisplayFrequency = 60
        r = user32.ChangeDisplaySettingsExW(dispositivo, ctypes.byref(dm), None, CDS_UPDATEREGISTRY | CDS_NORESET, None)
    user32.ChangeDisplaySettingsExW(None, None, None, 0, None)   # aplica
    if r != 0:
        return f"o Windows não aceitou {w}x{h} na segunda tela (código {r})"
    return None


# ------------------------------------------------------------------ DXGI (para o ddagrab)
class GUID(ctypes.Structure):
    _fields_ = [("a", ctypes.c_uint32), ("b", ctypes.c_uint16), ("c", ctypes.c_uint16), ("d", ctypes.c_ubyte * 8)]


class DXGI_OUTPUT_DESC(ctypes.Structure):
    _fields_ = [("DeviceName", wintypes.WCHAR * 32), ("DesktopCoordinates", wintypes.RECT),
                ("AttachedToDesktop", wintypes.BOOL), ("Rotation", ctypes.c_uint), ("Monitor", wintypes.HMONITOR)]


IID_IDXGIFactory1 = GUID(0x770AAE78, 0xF26F, 0x4DBA, (ctypes.c_ubyte * 8)(0xA8, 0x29, 0x25, 0x3C, 0x83, 0xD1, 0xB3, 0x87))


def _metodo(obj, indice, *argtypes):
    vtbl = ctypes.cast(obj, ctypes.POINTER(ctypes.POINTER(ctypes.c_void_p)))[0]
    f = ctypes.WINFUNCTYPE(ctypes.c_long, ctypes.c_void_p, *argtypes)(vtbl[indice])
    return lambda *a: f(obj, *a)


def _soltar(obj):
    if obj:
        _metodo(obj, 2)()


def saidas_dxgi():
    """[(adaptador, saída, "\\\\.\\DISPLAYn")] na ordem em que o ddagrab numera (device_idx, output_idx)."""
    lista = []
    fab = ctypes.c_void_p()
    if ctypes.windll.dxgi.CreateDXGIFactory1(ctypes.byref(IID_IDXGIFactory1), ctypes.byref(fab)) != 0:
        return lista
    try:
        for a in range(16):
            ad = ctypes.c_void_p()
            if _metodo(fab, 12, ctypes.c_uint, ctypes.c_void_p)(a, ctypes.byref(ad)) != 0:   # EnumAdapters1
                break
            try:
                for o in range(16):
                    out = ctypes.c_void_p()
                    if _metodo(ad, 7, ctypes.c_uint, ctypes.c_void_p)(o, ctypes.byref(out)) != 0:   # EnumOutputs
                        break
                    try:
                        d = DXGI_OUTPUT_DESC()
                        if _metodo(out, 7, ctypes.c_void_p)(ctypes.byref(d)) == 0:   # GetDesc
                            lista.append((a, o, d.DeviceName))
                    finally:
                        _soltar(out)
            finally:
                _soltar(ad)
    finally:
        _soltar(fab)
    return lista


def achar_saida_dxgi(dispositivo: str):
    """(device_idx, output_idx) do ddagrab para um monitor, ou None."""
    try:
        for a, o, nome in saidas_dxgi():
            if nome.lower() == dispositivo.lower():
                return a, o
    except Exception as e:
        print(f"    DXGI: {e}")
    return None


# ------------------------------------------------------------------ EDID: a "identidade" do monitor
def _nome_ascii(nome: str, limite=13) -> str:
    import unicodedata

    s = unicodedata.normalize("NFKD", nome or "").encode("ascii", "ignore").decode()
    s = "".join(c for c in s if 32 <= ord(c) < 127).strip()
    return (s or "Celular")[:limite]


def _timing(w, h, hz):
    """Tempos no estilo CVT com apagamento reduzido (o que monitores de 120 Hz+ usam)."""
    hb, hfp, hsw = 160, 48, 32
    vfp, vsw = 3, 10 if w * 9 != h * 16 else 5
    t = 460e-6 * hz   # pelo menos 460 µs de apagamento vertical
    vb = max(vfp + vsw + 6, int(-(-t * h // (1 - t))) + 1)
    return hb, hfp, hsw, vb, vfp, vsw, (w + hb) * (h + vb) * hz


def edid(nome: str, w: int, h: int, hz: int, hz_min: int = 60, mm_w: int = 0, mm_h: int = 0) -> bytes:
    """EDID 1.4 (128 bytes) de um monitor com o nome, o tamanho físico, a resolução nativa e a taxa máxima
    do celular. O Windows mostra esse nome e usa esse modo como o recomendado (nativo)."""
    hz = int(hz)
    hb, hfp, hsw, vb, vfp, vsw, clock = _timing(w, h, hz)
    while clock > 655_350_000 and hz > 60:      # o campo do EDID vai até 655,35 MHz
        hz -= 1
        hb, hfp, hsw, vb, vfp, vsw, clock = _timing(w, h, hz)
    mm_w, mm_h = max(1, int(mm_w or w * 0.06)), max(1, int(mm_h or h * 0.06))
    e = bytearray(128)
    e[0:8] = b"\x00\xff\xff\xff\xff\xff\xff\x00"
    fab = "RBG"   # "Robin Bug"
    v = ((ord(fab[0]) - 64) << 10) | ((ord(fab[1]) - 64) << 5) | (ord(fab[2]) - 64)
    e[8], e[9] = v >> 8, v & 0xFF
    e[10:12] = (0x5354).to_bytes(2, "little")   # produto "ST" (Stream)
    e[12:16] = (1).to_bytes(4, "little")
    e[16], e[17] = 1, 2026 - 1990                # semana, ano
    e[18], e[19] = 1, 4                          # EDID 1.4
    e[20] = 0xA5                                 # digital, 8 bits por cor, DisplayPort
    e[21], e[22] = max(1, min(255, round(mm_w / 10))), max(1, min(255, round(mm_h / 10)))
    e[23] = 120                                  # gama 2.2
    e[24] = 0x07                                 # sRGB, modo preferido = nativo, frequência contínua
    e[25:35] = bytes.fromhex("ee91a3544c99260f5054")   # cores sRGB
    e[35:38] = b"\x00\x00\x00"
    e[38:54] = b"\x01\x01" * 8
    # 1) modo nativo (preferido)
    d = bytearray(18)
    px = clock // 10_000
    d[0:2] = px.to_bytes(2, "little")
    d[2], d[3] = w & 0xFF, hb & 0xFF
    d[4] = ((w >> 8) << 4) | (hb >> 8)
    d[5], d[6] = h & 0xFF, vb & 0xFF
    d[7] = ((h >> 8) << 4) | (vb >> 8)
    d[8], d[9] = hfp & 0xFF, hsw & 0xFF
    d[10] = ((vfp & 0xF) << 4) | (vsw & 0xF)
    d[11] = ((hfp >> 8) << 6) | ((hsw >> 8) << 4) | ((vfp >> 4) << 2) | (vsw >> 4)
    d[12], d[13] = mm_w & 0xFF, mm_h & 0xFF
    d[14] = ((mm_w >> 8) << 4) | (mm_h >> 8)
    d[17] = 0x1E                                 # sincronismo digital separado, + +
    e[54:72] = d
    # 2) limites: de hz_min até a taxa máxima
    lin = (h + vb)
    hmin, hmax = max(1, hz_min * lin // 1000), -(-hz * lin // 1000)
    off = 0
    if hmax > 255:
        off |= 0x08
        hmax -= 255
        if hmin > 255:
            off |= 0x04
            hmin -= 255
    r = bytearray(18)
    r[3], r[4] = 0xFD, off
    r[5], r[6] = max(1, min(255, hz_min)), max(1, min(255, hz))
    r[7], r[8] = min(255, hmin), min(255, hmax)
    r[9] = min(255, -(-clock // 10_000_000))
    r[10] = 0x01                                 # só limites (sem GTF)
    r[11:18] = b"\x0a" + b"\x20" * 6
    e[72:90] = r
    # 3) nome do monitor (até 13 letras) e 4) texto
    for pos, tipo, texto in ((90, 0xFC, _nome_ascii(nome)), (108, 0xFE, "Controle Strm")):
        t = bytearray(18)
        t[3] = tipo
        b = texto.encode("ascii")[:13]
        t[5:18] = (b + (b"\x0a" if len(b) < 13 else b"") + b"\x20" * 13)[:13]
        e[pos:pos + 18] = t
    e[126] = 0
    e[127] = (-sum(e[:127])) & 0xFF
    return bytes(e)


# ------------------------------------------------------------------ escala do Windows (tamanho das letras)
class LUID(ctypes.Structure):
    _fields_ = [("LowPart", wintypes.DWORD), ("HighPart", wintypes.LONG)]


class _CABECALHO(ctypes.Structure):
    _fields_ = [("type", ctypes.c_int32), ("size", ctypes.c_uint32), ("adapterId", LUID), ("id", ctypes.c_uint32)]


class _NOME_ORIGEM(ctypes.Structure):
    _fields_ = [("header", _CABECALHO), ("viewGdiDeviceName", wintypes.WCHAR * 32)]


class _DPI_LER(ctypes.Structure):
    _fields_ = [("header", _CABECALHO), ("minScaleRel", ctypes.c_int32), ("curScaleRel", ctypes.c_int32),
                ("maxScaleRel", ctypes.c_int32)]


class _DPI_MUDAR(ctypes.Structure):
    _fields_ = [("header", _CABECALHO), ("scaleRel", ctypes.c_int32)]


ESCALAS = (100, 125, 150, 175, 200, 225, 250, 300, 350, 400, 450, 500)


def _origem_do_dispositivo(dispositivo: str):
    """(adapterId, sourceId) do monitor no DisplayConfig, pelo nome \\\\.\\DISPLAYn."""
    QDC_ONLY_ACTIVE_PATHS = 2
    n_cam, n_modo = ctypes.c_uint32(), ctypes.c_uint32()
    if user32.GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS, ctypes.byref(n_cam), ctypes.byref(n_modo)):
        return None
    caminhos = (ctypes.c_byte * (72 * n_cam.value))()     # DISPLAYCONFIG_PATH_INFO = 72 bytes
    modos = (ctypes.c_byte * (64 * n_modo.value))()       # DISPLAYCONFIG_MODE_INFO = 64 bytes
    if user32.QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS, ctypes.byref(n_cam), caminhos, ctypes.byref(n_modo), modos, None):
        return None
    for i in range(n_cam.value):
        base = ctypes.addressof(caminhos) + 72 * i
        orig = LUID.from_address(base)                    # sourceInfo.adapterId
        luid = LUID(orig.LowPart, orig.HighPart)          # cópia: o buffer some quando a função termina
        fonte = ctypes.c_uint32.from_address(base + 8).value  # sourceInfo.id
        q = _NOME_ORIGEM()
        q.header.type, q.header.size, q.header.adapterId, q.header.id = 1, ctypes.sizeof(q), luid, fonte
        if user32.DisplayConfigGetDeviceInfo(ctypes.byref(q)) == 0 and q.viewGdiDeviceName == dispositivo:
            return luid, fonte
    return None


def ajustar_escala(dispositivo: str, porcento: int):
    """Escala do Windows só nesse monitor (100%, 150%, 200%...): a resolução continua a nativa."""
    try:
        o = _origem_do_dispositivo(dispositivo)
        if not o:
            return
        ler = _DPI_LER()
        ler.header.type, ler.header.size, ler.header.adapterId, ler.header.id = -3, ctypes.sizeof(ler), o[0], o[1]
        if user32.DisplayConfigGetDeviceInfo(ctypes.byref(ler)) != 0:
            return
        recomendado = abs(ler.minScaleRel)   # o mínimo é sempre 100%: dá a posição da recomendada
        alvo = min(range(len(ESCALAS)), key=lambda i: abs(ESCALAS[i] - porcento))
        rel = max(ler.minScaleRel, min(ler.maxScaleRel, alvo - recomendado))
        if rel == ler.curScaleRel:
            return
        m = _DPI_MUDAR()
        m.header.type, m.header.size, m.header.adapterId, m.header.id = -4, ctypes.sizeof(m), o[0], o[1]
        m.scaleRel = rel
        user32.DisplayConfigSetDeviceInfo(ctypes.byref(m))
    except Exception as e:
        print(f"    segunda tela: escala ({e})")


def escala_atual(dispositivo: str):
    o = _origem_do_dispositivo(dispositivo)
    if not o:
        return None
    ler = _DPI_LER()
    ler.header.type, ler.header.size, ler.header.adapterId, ler.header.id = -3, ctypes.sizeof(ler), o[0], o[1]
    if user32.DisplayConfigGetDeviceInfo(ctypes.byref(ler)) != 0:
        return None
    i = abs(ler.minScaleRel) + ler.curScaleRel
    return ESCALAS[i] if 0 <= i < len(ESCALAS) else None


def modo_atual(dispositivo: str):
    """(largura, altura, Hz) que o Windows está usando agora nesse monitor."""
    dm = DEVMODEW()
    dm.dmSize = ctypes.sizeof(DEVMODEW)
    if not user32.EnumDisplaySettingsW(dispositivo, ENUM_CURRENT_SETTINGS & 0xFFFFFFFF, ctypes.byref(dm)):
        return None
    return dm.dmPelsWidth, dm.dmPelsHeight, dm.dmDisplayFrequency


# ------------------------------------------------------------------ ligar / desligar
def _pedir_ponte(comando, espera=40):
    import controles_pc

    return controles_pc.Ponte.pedir(f"tela {{id}} {comando}", espera)


def ligar(dono, w: int, h: int, hz: int, posicao="direita", hz_lista=None, nome="", mm=(0, 0), escala=0):
    """Liga o monitor virtual igual à tela do celular: resolução nativa, todas as taxas (60/90/120 Hz...),
    nome e tamanho físico (EDID). Devolve o monitor (dict de janelas_pc) ou lança erro."""
    global _dono, ultimo_erro
    import janelas_pc

    w, h = max(640, int(w)) & ~7, max(360, int(h)) & ~7
    hz = max(30, min(240, int(hz or 60)))
    taxas = sorted({max(30, min(240, int(x))) for x in (hz_lista or []) if str(x).strip().isdigit()} | {60, hz})
    taxas = [t for t in taxas if t <= hz]
    with _trava:
        try:
            bloco = edid(nome or "Celular", w, h, hz, min(taxas), *(mm or (0, 0)))
            resp = _pedir_ponte(f"ligar {w} {h} {hz} {','.join(map(str, taxas))} {bloco.hex()}")
            if resp[0] != "ok":
                raise RuntimeError(resp[2] if len(resp) > 2 else "a ponte não ligou a segunda tela")
            _dono = dono
            mon = None
            limite = time.time() + 12
            while time.time() < limite:   # o Windows leva uns segundos para montar o monitor novo
                mon = next((m for m in janelas_pc.monitores() if m["virtual"]), None)
                if mon:
                    break
                time.sleep(0.3)
            if not mon:
                raise RuntimeError("o monitor virtual não apareceu no Windows")
            aviso = ajustar_modo(mon["dispositivo"], w, h, hz, posicao if posicao in POSICOES else "direita")
            if escala:
                ajustar_escala(mon["dispositivo"], int(escala))
            time.sleep(0.6)
            mon = next((m for m in janelas_pc.monitores() if m["virtual"]), mon)
            modo = modo_atual(mon["dispositivo"]) or (mon["w"], mon["h"], hz)
            mon["hz"] = modo[2]
            mon["aviso"] = aviso
            ultimo_erro = None
            print(f"    segunda tela: {mon['dispositivo']} \"{_nome_ascii(nome)}\" {modo[0]}x{modo[1]} @ {modo[2]} Hz "
                  f"(taxas {taxas}) em ({mon['x']}, {mon['y']}), escala {escala_atual(mon['dispositivo'])}%")
            return mon
        except Exception as e:
            ultimo_erro = str(e)
            raise


def monitor_virtual():
    """O monitor da segunda tela agora (dict de janelas_pc com "hz"), ou None."""
    import janelas_pc

    mon = next((m for m in janelas_pc.monitores() if m["virtual"]), None)
    if mon:
        modo = modo_atual(mon["dispositivo"])
        mon["hz"] = modo[2] if modo else 60
    return mon


def desligar(dono=None):
    """Desliga (some do Windows). Com dono: só se foi essa sessão que ligou."""
    global _dono
    with _trava:
        if dono is not None and _dono != dono:
            return
        if _dono is None and dono is not None:
            return
        _dono = None
        try:
            _pedir_ponte("desligar", 20)
            print("    segunda tela desligada")
        except Exception as e:
            print(f"    segunda tela: não consegui desligar ({e})")


def em_uso():
    return _dono is not None


def driver_instalado() -> bool:
    """O adaptador Root\\MttVDD existe (ligado ou desligado)?"""
    import winreg

    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r"SYSTEM\CurrentControlSet\Enum\ROOT\DISPLAY") as k:
            i = 0
            while True:
                try:
                    sub = winreg.EnumKey(k, i)
                except OSError:
                    return False
                i += 1
                try:
                    with winreg.OpenKey(k, sub) as d:
                        ids, _ = winreg.QueryValueEx(d, "HardwareID")
                        if any(str(x).lower() == "root\\mttvdd" for x in (ids if isinstance(ids, list) else [ids])):
                            return True
                except OSError:
                    pass
    except OSError:
        return False


def estado():
    """Para o painel do PC."""
    from caminhos import achar_driver_tela, achar_ponte_hid

    instalado = driver_instalado()
    return {"instalado": instalado, "disponivel": bool(achar_ponte_hid() and (instalado or achar_driver_tela())),
            "ligada": em_uso(), "monitores": sorted(dispositivos_virtuais()), "erro": ultimo_erro,
            "modo": _modo_painel()}


def _modo_painel():
    try:
        mon = monitor_virtual() if em_uso() else None
        if mon:
            return {"w": mon["w"], "h": mon["h"], "hz": mon["hz"], "escala": escala_atual(mon["dispositivo"])}
    except Exception:
        pass
    return None
