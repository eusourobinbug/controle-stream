package br.controle.stream;

import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/**
 * Transforma toques na tela em mouse do PC.
 * Touchpad: arrastar move · toque = clique · 2 dedos = clique direito · 2 dedos arrastando = rolar
 *           · segurar parado = segurar o botão (arrastar).
 * Direto:   o mouse vai onde você toca (e clica) · 2 dedos = clique direito / rolar.
 */
public class ToqueMouse implements View.OnTouchListener {
    public interface Saida {
        void mover(float dx, float dy);
        void absoluto(float x, float y);   // 0..1 na área do vídeo
        void botao(int b, boolean v);
        void roda(int passos);
        void toque();                      // vibraçãozinha de confirmação
    }

    private final Saida saida;
    private final View area;               // onde o vídeo está desenhado
    private final float slop;
    private final Handler h = new Handler(Looper.getMainLooper());
    public int modo = Config.TOQUE_TOUCHPAD;
    public float sens = 1.5f;

    private float x0, y0, ux, uy, uMeioY, rolagem;
    private long t0;
    private int maxDedos;
    private boolean moveu, rolou, segurando, apertadoDireto;

    private final Runnable segurar = this::comecarSegurar;

    private void comecarSegurar() {
        segurando = true;
        saida.botao(0, true);
        saida.toque();
    }

    public ToqueMouse(View area, Saida saida) {
        this.area = area;
        this.saida = saida;
        this.slop = 10 * area.getResources().getDisplayMetrics().density;
    }

    private float nx(MotionEvent e, View v) {
        return (e.getX() + v.getLeft() - area.getLeft()) / Math.max(1, area.getWidth());
    }

    private float ny(MotionEvent e, View v) {
        return (e.getY() + v.getTop() - area.getTop()) / Math.max(1, area.getHeight());
    }

    private static float mediaY(MotionEvent e) {
        float s = 0;
        for (int i = 0; i < e.getPointerCount(); i++) s += e.getY(i);
        return s / e.getPointerCount();
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = ux = e.getX();
                y0 = uy = e.getY();
                t0 = e.getEventTime();
                maxDedos = 1;
                moveu = rolou = segurando = false;
                rolagem = 0;
                if (modo == Config.TOQUE_DIRETO) {
                    saida.absoluto(nx(e, v), ny(e, v));
                    saida.botao(0, true);
                    apertadoDireto = true;
                } else {
                    h.postDelayed(segurar, 450);
                }
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                maxDedos = Math.max(maxDedos, e.getPointerCount());
                h.removeCallbacks(segurar);
                uMeioY = mediaY(e);
                if (apertadoDireto) { saida.botao(0, false); apertadoDireto = false; }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) {
                    float my = mediaY(e);
                    rolagem += my - uMeioY;
                    uMeioY = my;
                    float passo = 28 * area.getResources().getDisplayMetrics().density;
                    while (Math.abs(rolagem) >= passo) {
                        int s = rolagem > 0 ? 1 : -1;   // arrastar para baixo = rolar para cima (como no celular)
                        saida.roda(s);
                        rolagem -= s * passo;
                        rolou = true;
                    }
                    return true;
                }
                if (maxDedos > 1) return true;
                if (modo == Config.TOQUE_DIRETO) {
                    saida.absoluto(nx(e, v), ny(e, v));
                } else {
                    if (!moveu && Math.hypot(e.getX() - x0, e.getY() - y0) > slop) {
                        moveu = true;
                        if (!segurando) h.removeCallbacks(segurar);
                    }
                    float dx = e.getX() - ux, dy = e.getY() - uy;
                    if (moveu) {
                        float vel = (float) Math.hypot(dx, dy);
                        float acel = 1f + Math.min(2f, vel / 25f);   // aceleração leve
                        saida.mover(dx * sens * acel, dy * sens * acel);
                    }
                }
                ux = e.getX();
                uy = e.getY();
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(segurar);
                boolean rapido = e.getEventTime() - t0 < 280;
                if (modo == Config.TOQUE_DIRETO) {
                    if (apertadoDireto) saida.botao(0, false);
                    apertadoDireto = false;
                    if (maxDedos >= 2 && !rolou && rapido) clique(1);
                } else if (segurando) {
                    saida.botao(0, false);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP && rapido && !rolou) {
                    if (maxDedos >= 2) clique(1);
                    else if (!moveu) clique(0);
                }
                segurando = false;
                return true;
        }
        return true;
    }

    private void clique(int b) {
        saida.botao(b, true);
        saida.botao(b, false);
    }

    /** Solta tudo (menu aberto, app em segundo plano). */
    public void soltar() {
        h.removeCallbacks(segurar);
        if (segurando || apertadoDireto) saida.botao(0, false);
        segurando = apertadoDireto = false;
    }
}
