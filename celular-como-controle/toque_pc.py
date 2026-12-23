"""Toque de verdade no Windows: a tela do celular vira tela sensível ao toque.

O celular manda sempre a lista completa dos dedos encostados ({id: (x, y)} em pixels do desktop).
Daqui sai cada quadro com DOWN (dedo novo), UPDATE (dedo que continua) e UP (dedo que saiu), sempre
com todos os dedos no mesmo quadro. O Windows cancela um toque que fica parado sem notícias, então
enquanto houver dedo encostado o último quadro é repetido a cada 50 ms.

Usa o "ponteiro sintético" (CreateSyntheticPointerDevice, Windows 10 1809+), que funciona em qualquer
monitor, inclusive na segunda tela virtual. O InjectTouchInput antigo recusa (erro 87) o dedo primário
fora do monitor principal, e sem dedo primário o toque não vira clique nos programas comuns.
Não precisa de administrador.
"""

import ctypes
import threading
import time
from ctypes import wintypes

user32 = ctypes.WinDLL("user32", use_last_error=True)

PT_TOUCH = 2
F_INRANGE, F_INCONTACT = 0x2, 0x4
F_PRIMARY, F_CONFIDENCE = 0x2000, 0x4000
F_DOWN, F_UPDATE, F_UP = 0x10000, 0x20000, 0x40000
TOUCH_MASK_CONTACTAREA = 0x1
MAX_DEDOS = 10


class POINTER_INFO(ctypes.Structure):
    _fields_ = [("pointerType", ctypes.c_uint32), ("pointerId", ctypes.c_uint32), ("frameId", ctypes.c_uint32),
                ("pointerFlags", ctypes.c_uint32), ("sourceDevice", wintypes.HANDLE), ("hwndTarget", wintypes.HWND),
                ("ptPixelLocation", wintypes.POINT), ("ptHimetricLocation", wintypes.POINT),
                ("ptPixelLocationRaw", wintypes.POINT), ("ptHimetricLocationRaw", wintypes.POINT),
                ("dwTime", wintypes.DWORD), ("historyCount", ctypes.c_uint32), ("InputData", ctypes.c_int32),
                ("dwKeyStates", wintypes.DWORD), ("PerformanceCount", ctypes.c_uint64),
                ("ButtonChangeType", ctypes.c_int)]


class POINTER_TOUCH_INFO(ctypes.Structure):
    _fields_ = [("pointerInfo", POINTER_INFO), ("touchFlags", ctypes.c_uint32), ("touchMask", ctypes.c_uint32),
                ("rcContact", wintypes.RECT), ("rcContactRaw", wintypes.RECT), ("orientation", ctypes.c_uint32),
                ("pressure", ctypes.c_uint32)]


class POINTER_TYPE_INFO(ctypes.Structure):
    _fields_ = [("type", ctypes.c_uint32), ("touchInfo", POINTER_TOUCH_INFO)]


try:
    user32.CreateSyntheticPointerDevice.restype = ctypes.c_void_p
    user32.CreateSyntheticPointerDevice.argtypes = [ctypes.c_uint32, ctypes.c_uint32, ctypes.c_uint32]
    user32.InjectSyntheticPointerInput.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint32]
    user32.DestroySyntheticPointerDevice.argtypes = [ctypes.c_void_p]
    _TEM_SINTETICO = True
except AttributeError:   # Windows 10 antigo
    _TEM_SINTETICO = False


class Toque:
    _dispositivo = None      # um por processo: o Windows guarda o estado dos dedos nele
    _antigo_iniciado = False

    def __init__(self):
        self.dedos = {}            # id do celular -> (x, y)
        self.ids_win = {}          # id do celular -> id do Windows (0..9)
        self.primario = None       # id do celular do dedo primário (fica até todos saírem)
        self.trava = threading.Lock()
        self.ultimo_envio = 0.0
        self.ativo = True
        self.avisou = False
        if _TEM_SINTETICO and Toque._dispositivo is None:
            d = user32.CreateSyntheticPointerDevice(PT_TOUCH, MAX_DEDOS, 1)   # 1 = feedback padrão
            if d:
                Toque._dispositivo = d
            else:
                print(f"    toque: CreateSyntheticPointerDevice falhou (erro {ctypes.get_last_error()})")
        if Toque._dispositivo is None and not Toque._antigo_iniciado:
            Toque._antigo_iniciado = bool(user32.InitializeTouchInjection(MAX_DEDOS, 1))
        threading.Thread(target=self._repetir, daemon=True, name="toque").start()

    def _id_livre(self):
        usados = set(self.ids_win.values())
        return next((i for i in range(MAX_DEDOS) if i not in usados), None)

    @staticmethod
    def _preencher(t, idw, x, y, flags):
        t.pointerInfo.pointerType = PT_TOUCH
        t.pointerInfo.pointerId = idw
        t.pointerInfo.pointerFlags = flags
        t.pointerInfo.ptPixelLocation = wintypes.POINT(int(x), int(y))
        t.touchMask = TOUCH_MASK_CONTACTAREA
        r = 2
        t.rcContact = wintypes.RECT(int(x) - r, int(y) - r, int(x) + r, int(y) + r)

    def _injetar(self, lista):
        """lista = [(id do Windows, x, y, flags)], todos os dedos do quadro."""
        if not lista:
            return
        if Toque._dispositivo:
            arr = (POINTER_TYPE_INFO * len(lista))()
            for i, (idw, x, y, f) in enumerate(lista):
                arr[i].type = PT_TOUCH
                self._preencher(arr[i].touchInfo, idw, x, y, f)
            ok = user32.InjectSyntheticPointerInput(Toque._dispositivo, arr, len(lista))
        elif Toque._antigo_iniciado:
            arr = (POINTER_TOUCH_INFO * len(lista))()
            for i, (idw, x, y, f) in enumerate(lista):
                self._preencher(arr[i], idw, x, y, f)
            ok = user32.InjectTouchInput(len(lista), arr)
        else:
            return
        if not ok and not self.avisou:
            self.avisou = True   # avisa uma vez só (o toque repete a cada 50 ms)
            print(f"    toque: o Windows recusou o toque (erro {ctypes.get_last_error()})")
        self.ultimo_envio = time.monotonic()

    def _flags_base(self, k):
        return F_PRIMARY if k == self.primario else 0

    def atualizar(self, novos: dict):
        """novos = {id: (x, y)} com todos os dedos encostados agora (vazio = soltou tudo)."""
        with self.trava:
            quadro = []
            # dedos que saíram (UP), no mesmo quadro dos que continuam
            for k in [k for k in self.ids_win if k not in novos]:
                x, y = self.dedos.get(k, (0, 0))
                quadro.append((self.ids_win.pop(k), x, y, F_UP | self._flags_base(k)))
                self.dedos.pop(k, None)
            if not self.ids_win and not novos:
                self.primario = None
            for k, (x, y) in novos.items():
                if k in self.ids_win:
                    flags = F_UPDATE | F_INRANGE | F_INCONTACT
                else:
                    idw = self._id_livre()
                    if idw is None:
                        continue
                    if not self.ids_win and not any(f & F_UP and f & F_PRIMARY for *_, f in quadro):
                        self.primario = k   # 1º dedo de um toque novo vira o primário
                    self.ids_win[k] = idw
                    flags = F_DOWN | F_INRANGE | F_INCONTACT
                self.dedos[k] = (x, y)
                quadro.append((self.ids_win[k], x, y, flags | F_CONFIDENCE | self._flags_base(k)))
            if not self.ids_win:
                self.primario = None
            self._injetar(quadro)

    def _repetir(self):
        while self.ativo:
            time.sleep(0.05)
            with self.trava:
                if not self.ids_win or time.monotonic() - self.ultimo_envio < 0.05:
                    continue
                self._injetar([(idw, *self.dedos[k], F_UPDATE | F_INRANGE | F_INCONTACT | F_CONFIDENCE
                                | self._flags_base(k)) for k, idw in self.ids_win.items()])

    def soltar(self):
        self.atualizar({})

    def fechar(self):
        self.soltar()
        self.ativo = False
