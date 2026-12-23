"""Controla o som do PC para o modo "som só no celular".

Roda em processo separado porque o pycaw (comtypes) e o soundcard brigam pela
inicialização do COM no mesmo processo.

A captura do som (WASAPI loopback) acontece DEPOIS do volume do Windows e ANTES
do mudo. Então, para o som sair só no celular e com volume cheio: guardamos o
volume e o mudo atuais, ligamos o mudo e subimos o volume para 100%. Ao terminar,
restauramos o que estava (mesmo se o programa tiver fechado de repente).

Uso:  python som_pc.py so-celular | restaurar | estado
"""

import json
import sys
from pathlib import Path

from caminhos import DADOS

SALVO = DADOS / "som_salvo.json"


def main(acao=None):
    from pycaw.pycaw import AudioUtilities

    vol = AudioUtilities.GetSpeakers().EndpointVolume
    acao = acao or (sys.argv[1] if len(sys.argv) > 1 else "estado")
    if acao == "so-celular":
        if not SALVO.exists():  # não sobrescreve o original se já estiver ativo
            SALVO.write_text(json.dumps({"volume": vol.GetMasterVolumeLevelScalar(), "mudo": vol.GetMute()}))
        vol.SetMute(1, None)  # primeiro o mudo, depois o volume (nada de susto no alto-falante)
        vol.SetMasterVolumeLevelScalar(1.0, None)
    elif acao == "restaurar":
        if SALVO.exists():
            s = json.loads(SALVO.read_text())
            vol.SetMasterVolumeLevelScalar(float(s["volume"]), None)
            vol.SetMute(int(s["mudo"]), None)
            SALVO.unlink()
    print(json.dumps({"volume": round(vol.GetMasterVolumeLevelScalar() * 100), "mudo": bool(vol.GetMute()),
                      "so_celular": SALVO.exists()}))


if __name__ == "__main__":
    main()
