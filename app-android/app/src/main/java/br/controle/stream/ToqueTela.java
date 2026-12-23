package br.controle.stream;

import android.view.MotionEvent;
import android.view.View;

/**
 * Modo "Tela de toque": cada dedo na tela do celular vira um toque de verdade no Windows
 * (vários dedos, rolar arrastando, pinça para zoom, segurar = clique direito).
 * Manda sempre a lista completa dos dedos: se um pacote atrasar, o próximo corrige tudo.
 */
public class ToqueTela implements View.OnTouchListener {
    public interface Saida { void dedos(int[][] lista); }

    private final View area;      // onde o vídeo está desenhado
    private final Saida saida;
    private long ultimoEnvio;
    private boolean pendente;

    public ToqueTela(View area, Saida saida) {
        this.area = area;
        this.saida = saida;
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        int acao = e.getActionMasked();
        int solto = acao == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        boolean fim = acao == MotionEvent.ACTION_UP || acao == MotionEvent.ACTION_CANCEL;
        // Movimento: no máximo um envio a cada 8 ms (o Android já junta os eventos no ritmo da tela)
        if (acao == MotionEvent.ACTION_MOVE) {
            long agora = System.nanoTime();
            if (agora - ultimoEnvio < 8_000_000L) { pendente = true; return true; }
            ultimoEnvio = agora;
        }
        pendente = false;
        if (fim) {
            saida.dedos(new int[0][]);
            return true;
        }
        int n = e.getPointerCount();
        int[][] lista = new int[solto >= 0 ? n - 1 : n][];
        int k = 0;
        float w = Math.max(1, area.getWidth()), h = Math.max(1, area.getHeight());
        for (int i = 0; i < n; i++) {
            if (i == solto) continue;
            float x = (e.getX(i) + v.getLeft() - area.getLeft()) / w;
            float y = (e.getY(i) + v.getTop() - area.getTop()) / h;
            lista[k++] = new int[]{e.getPointerId(i),
                    Math.round(Math.max(0, Math.min(1, x)) * 65535), Math.round(Math.max(0, Math.min(1, y)) * 65535)};
        }
        saida.dedos(lista);
        return true;
    }

    public void soltar() {
        if (pendente) pendente = false;
        saida.dedos(new int[0][]);
    }
}
