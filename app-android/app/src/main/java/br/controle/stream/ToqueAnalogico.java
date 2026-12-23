package br.controle.stream;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Modo de toque "Analógico": um analógico aparece onde o dedo encosta e move o mouse do PC
 * sem parar, como a alavanca de um controle (mais inclinado = mais rápido).
 * Toque rápido = clique · 2 dedos juntos = clique direito ·
 * com o analógico na mão, outro dedo = clique (segurando = segurar o botão, para arrastar).
 */
public class ToqueAnalogico extends View {
    public interface Saida {
        void mover(float dx, float dy);
        void botao(int b, boolean v);
        void toque();
    }

    private final Saida saida;
    private final float raio, slop;
    public float sens = 1f;

    private int ponteiro = -1, segundo = -1;
    private float cx, cy, x, y, maior;
    private long t0, tSegundo, ultimoQuadro;
    private boolean segundoApertou, direitoPossivel;
    private float restoX, restoY;

    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), borda = new Paint(Paint.ANTI_ALIAS_FLAG),
            pino = new Paint(Paint.ANTI_ALIAS_FLAG), dica = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean mostrarDica = true;

    public ToqueAnalogico(Context c, Saida saida) {
        super(c);
        this.saida = saida;
        raio = Ui.dp(c, 60);
        slop = Ui.dp(c, 10);
        borda.setStyle(Paint.Style.STROKE);
        borda.setStrokeWidth(Ui.dp(c, 2));
        borda.setColor(0xAA3AA8FF);
        borda.setShadowLayer(Ui.dp(c, 8), 0, 0, Ui.ACENTO);
        dica.setColor(0x883AA8FF);
        dica.setTextSize(Ui.dp(c, 14));
        dica.setTextAlign(Paint.Align.CENTER);
        dica.setTypeface(Ui.fonteTitulo());
        dica.setLetterSpacing(0.15f);
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // sombra neon
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), i = e.getActionIndex();
        long agora = SystemClock.uptimeMillis();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                mostrarDica = false;
                ponteiro = e.getPointerId(0);
                cx = x = e.getX();
                cy = y = e.getY();
                maior = 0;
                t0 = agora;
                restoX = restoY = 0;
                ultimoQuadro = System.nanoTime();
                direitoPossivel = true;
                postOnAnimation(this::quadro);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (segundo == -1 && ponteiro != -1) {
                    segundo = e.getPointerId(i);
                    tSegundo = agora;
                    // Dois dedos quase juntos e parados = candidato a clique direito
                    direitoPossivel = direitoPossivel && agora - t0 < 200 && maior < slop;
                    segundoApertou = false;
                    if (!direitoPossivel) postDelayed(segurarSegundo, 220);
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                int k = e.findPointerIndex(ponteiro);
                if (k >= 0) {
                    x = e.getX(k);
                    y = e.getY(k);
                    float dx = x - cx, dy = y - cy, d = (float) Math.hypot(dx, dy);
                    maior = Math.max(maior, d);
                    if (d > raio * 1.5f) {   // dedo muito longe: a base acompanha
                        cx = x - dx / d * raio * 1.5f;
                        cy = y - dy / d * raio * 1.5f;
                    }
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int id = a == MotionEvent.ACTION_CANCEL ? -2 : e.getPointerId(i);
                if (segundo != -1 && (id == segundo || id == -2)) {
                    removeCallbacks(segurarSegundo);
                    if (segundoApertou) saida.botao(0, false);
                    else if (a != MotionEvent.ACTION_CANCEL && agora - tSegundo < 300) {
                        if (direitoPossivel && maior < slop) { clique(1); direitoPossivel = false; ponteiroSoClicou = true; }
                        else clique(0);
                    }
                    segundo = -1;
                    segundoApertou = false;
                }
                if (ponteiro != -1 && (id == ponteiro || id == -2)) {
                    boolean toqueRapido = a == MotionEvent.ACTION_UP && agora - t0 < 250 && maior < slop;
                    if (toqueRapido && !ponteiroSoClicou) clique(0);
                    ponteiro = -1;
                    ponteiroSoClicou = false;
                    if (segundo != -1) {   // o dedo do analógico saiu antes do outro
                        removeCallbacks(segurarSegundo);
                        if (segundoApertou) saida.botao(0, false);
                        segundo = -1;
                        segundoApertou = false;
                    }
                }
                break;
            }
        }
        invalidate();
        return true;
    }

    private boolean ponteiroSoClicou;

    private final Runnable segurarSegundo = this::segurar;

    private void segurar() {
        if (segundo != -1) {
            segundoApertou = true;
            saida.botao(0, true);
            saida.toque();
        }
    }

    private void clique(int b) {
        saida.botao(b, true);
        saida.botao(b, false);
    }

    /** Uma vez por quadro da tela: move o mouse conforme a inclinação do analógico. */
    private void quadro() {
        if (ponteiro == -1) return;
        long n = System.nanoTime();
        float dt = Math.min(0.05f, (n - ultimoQuadro) / 1e9f);
        ultimoQuadro = n;
        float dx = (x - cx) / raio, dy = (y - cy) / raio, m = (float) Math.hypot(dx, dy);
        if (m > 0.12f) {
            float t = Math.min(1f, (m - 0.12f) / 0.88f);
            float vel = 1500f * sens * t * t;   // pixels do PC por segundo (curva: preciso no centro)
            restoX += dx / m * vel * dt;
            restoY += dy / m * vel * dt;
            int mx = (int) restoX, my = (int) restoY;
            if (mx != 0 || my != 0) {
                saida.mover(mx, my);
                restoX -= mx;
                restoY -= my;
            }
        }
        postOnAnimation(this::quadro);
    }

    /** Solta tudo (menu aberto, troca de modo). */
    public void soltar() {
        removeCallbacks(segurarSegundo);
        if (segundoApertou) saida.botao(0, false);
        ponteiro = segundo = -1;
        segundoApertou = false;
        invalidate();
    }

    public void mostrarDica() {
        mostrarDica = true;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (mostrarDica && ponteiro == -1) {
            float y0 = getHeight() * 0.55f;
            c.drawText("🕹 ENCOSTE E ARRASTE PARA MOVER O MOUSE", getWidth() / 2f, y0, dica);
            c.drawText("TOQUE = CLIQUE  ·  2 DEDOS = CLIQUE DIREITO", getWidth() / 2f, y0 + dica.getTextSize() * 1.6f, dica);
        }
        if (ponteiro == -1) return;
        base.setShader(new RadialGradient(cx, cy, raio, 0x333AA8FF, 0x1AFF2E45, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, raio, base);
        c.drawCircle(cx, cy, raio, borda);
        float dx = x - cx, dy = y - cy, d = (float) Math.hypot(dx, dy);
        if (d > raio) { dx = dx / d * raio; dy = dy / d * raio; }
        float px = cx + dx, py = cy + dy, r = raio * 0.42f;
        pino.setShader(new RadialGradient(px - r / 3, py - r / 3, r * 1.4f, Ui.ACENTO, Ui.ACENTO2, Shader.TileMode.CLAMP));
        c.drawCircle(px, py, r, pino);
    }
}
