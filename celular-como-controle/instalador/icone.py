"""Gera o ícone do programa (icone.ico e icone.png) no estilo do Robin Bug, igual ao ícone do BugOS:
fundo escuro, contorno vermelho fino e o rosto de LED (olhos azuis inclinados, sorriso vermelho).

A geometria é a mesma do ícone adaptativo do Android (quadro de 108, área visível de 72 no centro).
Nos tamanhos pequenos o contorno e os traços engrossam, para o rosto não sumir na barra de tarefas.
"""

import sys
from pathlib import Path

from PIL import Image, ImageDraw

FUNDO, VERMELHO, AZUL = (7, 9, 15, 255), (255, 46, 69, 255), (58, 168, 255, 255)
SS = 4   # desenha 4x maior e reduz: bordas suaves


def _bezier2(p0, p1, p2, n=64):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
             (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]) for t in (i / n for i in range(n + 1))]


def _traco(d, pts, largura, cor):
    """Traço com pontas redondas: círculos carimbados ao longo do caminho (sem serrilhado)."""
    r = largura / 2
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        passos = max(1, int(((x1 - x0) ** 2 + (y1 - y0) ** 2) ** 0.5 / max(1.0, r / 3)))
        for i in range(passos + 1):
            x, y = x0 + (x1 - x0) * i / passos, y0 + (y1 - y0) * i / passos
            d.ellipse((x - r, y - r, x + r, y + r), fill=cor)


def desenhar(tam: int) -> Image.Image:
    T = tam * SS
    k = T / 72                       # área visível do ícone do BugOS: de 18 a 90 no quadro de 108
    P = lambda x, y: ((x - 18) * k, (y - 18) * k)
    # nos tamanhos pequenos, traços mais grossos (em pixels finais)
    contorno = max(2.5 * k, (1.0 if tam <= 16 else 1.6 if tam <= 32 else 1.2) * SS)
    traco = max(6 * k, (1.5 if tam <= 16 else 2.2 if tam <= 32 else 1.6) * SS)

    img = Image.new("RGBA", (T, T), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((0, 0, T - 1, T - 1), radius=round(T * 0.22), fill=FUNDO)
    x0, y0 = P(24, 26)
    x1, y1 = P(84, 82)
    d.rounded_rectangle((x0, y0, x1, y1), radius=round(8 * k), outline=VERMELHO, width=round(contorno))
    _traco(d, [P(38, 47), P(46, 43)], traco, AZUL)      # olho esquerdo
    _traco(d, [P(62, 43), P(70, 47)], traco, AZUL)      # olho direito
    _traco(d, _bezier2(P(38, 60), P(54, 76), P(70, 60)), traco, VERMELHO)   # sorriso
    return img.resize((tam, tam), Image.LANCZOS)


def main():
    destino = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).with_name("icone.ico")
    tamanhos = [256, 128, 64, 48, 32, 24, 16]
    imgs = [desenhar(t) for t in tamanhos]
    imgs[0].save(destino, format="ICO", sizes=[(t, t) for t in tamanhos], append_images=imgs[1:])
    imgs[0].save(destino.with_suffix(".png"))
    print(f"ícone: {destino}")


if __name__ == "__main__":
    main()
