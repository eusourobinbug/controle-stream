package br.controle.stream;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Controle de Xbox desenhado na tela (para quando o celular não tem controle físico):
 * 2 analógicos, direcional, A B X Y, LB RB, LT RT, Back, Guide e Start. Multitoque.
 * Tocar rápido num analógico = L3/R3. Dá para deslizar o dedo de um botão para outro.
 * Toques fora dos botões passam para a camada de baixo (mouse/touchpad).
 */
public class ControleTela extends View {
    public interface Saida {
        void mudou();   // gp.toque* foi atualizado: mandar para o PC
    }

    private static final int A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000, LB = 0x0100, RB = 0x0200,
            BACK = 0x0020, START = 0x0010, GUIDE = 0x0400, L3 = 0x0040, R3 = 0x0080,
            UP = 0x0001, DOWN = 0x0002, LEFT = 0x0004, RIGHT = 0x0008, LT = -1, RT = -2;

    private static final int BOTAO = 0, ANALOGICO = 1, DIRECIONAL = 2;

    private static class Peca {
        int tipo, bit, cor;
        String rot;
        float cx, cy, r;          // círculo (botões redondos, analógicos, direcional)
        RectF ret;                // retângulo (ombros e gatilhos)
        boolean direito;          // analógico direito
        // estado
        int ponteiro = -1;
        float ox, oy, x, y;       // origem e posição do dedo (analógico)
        long t0;
        float maior;
        int bitsDir;              // direcional apertado

        boolean dentro(float px, float py, float folga) {
            if (ret != null) {
                return px >= ret.left - folga && px <= ret.right + folga && py >= ret.top - folga && py <= ret.bottom + folga;
            }
            return Math.hypot(px - cx, py - cy) <= r + folga;
        }
    }

    private final Gamepad gp;
    private final Saida saida;
    private final List<Peca> pecas = new ArrayList<>();
    private final SparseArray<Peca> donos = new SparseArray<>();
    public float tamanho = 1f;
    private final float dp;
    private int pulso;   // L3/R3 por toque rápido (solta sozinho)

    private final Paint fundo = new Paint(Paint.ANTI_ALIAS_FLAG), linha = new Paint(Paint.ANTI_ALIAS_FLAG),
            texto = new Paint(Paint.ANTI_ALIAS_FLAG), cheio = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path caminho = new Path();

    public ControleTela(Context c, Gamepad gp, Saida saida) {
        super(c);
        this.gp = gp;
        this.saida = saida;
        dp = c.getResources().getDisplayMetrics().density;
        linha.setStyle(Paint.Style.STROKE);
        linha.setStrokeWidth(2 * dp);
        texto.setTextAlign(Paint.Align.CENTER);
        texto.setTypeface(Ui.fonteTitulo());
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // brilho neon (sombra)
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        montar(w, h);
    }

    public void definirTamanho(float t) {
        tamanho = t;
        if (getWidth() > 0) montar(getWidth(), getHeight());
        invalidate();
    }

    private void montar(int w, int h) {
        soltarTudo(false);
        pecas.clear();
        float u = Math.min(w, h) / 100f * tamanho;
        // Analógico esquerdo e direcional (lado esquerdo)
        analogico(26 * u, h - 30 * u, 16 * u, false);
        direcional(62 * u, h - 13 * u, 11 * u);
        // A B X Y e analógico direito (lado direito)
        float fx = w - 24 * u, fy = h - 34 * u, d = 11.5f * u, rb = 7.5f * u;
        botao(fx, fy + d, rb, A, "A", 0xFF2FD27A);
        botao(fx + d, fy, rb, B, "B", 0xFFFF5A6A);
        botao(fx - d, fy, rb, X, "X", 0xFF3AA8FF);
        botao(fx, fy - d, rb, Y, "Y", 0xFFFFB020);
        analogico(w - 62 * u, h - 14 * u, 12 * u, true);
        // Gatilhos e ombros (abaixo dos botões do canto da tela)
        float lw = 26 * u, lh = 10 * u, topo = Math.max(18 * u, 64 * dp);
        ombro(6 * u, topo, lw, lh, LT, "LT");
        ombro(6 * u, topo + lh + 3 * u, lw, lh, LB, "LB");
        ombro(w - 6 * u - lw, topo, lw, lh, RT, "RT");
        ombro(w - 6 * u - lw, topo + lh + 3 * u, lw, lh, RB, "RB");
        // Centro
        float cy = h - 7 * u, rp = 4.5f * u;
        botao(w / 2f - 13 * u, cy, rp, BACK, "⧉", Ui.ACENTO);
        botao(w / 2f, cy, rp, GUIDE, "Ⓧ", Ui.ACENTO2);
        botao(w / 2f + 13 * u, cy, rp, START, "≡", Ui.ACENTO);
    }

    private void botao(float cx, float cy, float r, int bit, String rot, int cor) {
        Peca p = new Peca();
        p.tipo = BOTAO; p.cx = cx; p.cy = cy; p.r = r; p.bit = bit; p.rot = rot; p.cor = cor;
        pecas.add(p);
    }

    private void ombro(float x, float y, float w, float h, int bit, String rot) {
        Peca p = new Peca();
        p.tipo = BOTAO; p.ret = new RectF(x, y, x + w, y + h); p.bit = bit; p.rot = rot; p.cor = Ui.ACENTO;
        pecas.add(p);
    }

    private void analogico(float cx, float cy, float r, boolean direito) {
        Peca p = new Peca();
        p.tipo = ANALOGICO; p.cx = cx; p.cy = cy; p.r = r; p.direito = direito; p.cor = Ui.ACENTO;
        pecas.add(p);
    }

    private void direcional(float cx, float cy, float r) {
        Peca p = new Peca();
        p.tipo = DIRECIONAL; p.cx = cx; p.cy = cy; p.r = r; p.cor = Ui.ACENTO;
        pecas.add(p);
    }

    private Peca achar(float x, float y, boolean soBotoes) {
        Peca melhor = null;
        double dist = Double.MAX_VALUE;
        for (Peca p : pecas) {
            if (soBotoes && p.tipo != BOTAO) continue;
            float folga = p.tipo == ANALOGICO ? p.r * 0.7f : p.tipo == DIRECIONAL ? p.r * 0.35f : (p.ret != null ? 3 * dp : p.r * 0.3f);
            if (!p.dentro(x, y, folga)) continue;
            double d = p.ret != null ? 0 : Math.hypot(x - p.cx, y - p.cy) / p.r;
            if (d < dist) { dist = d; melhor = p; }
        }
        return melhor;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), i = e.getActionIndex();
        boolean mudou = false;
        switch (a) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = e.getX(i), y = e.getY(i);
                Peca p = achar(x, y, false);
                if (p == null || p.ponteiro != -1) return a != MotionEvent.ACTION_DOWN;   // fora: passa para baixo
                p.ponteiro = e.getPointerId(i);
                donos.put(p.ponteiro, p);
                p.ox = p.x = x; p.oy = p.y = y; p.t0 = SystemClock.uptimeMillis(); p.maior = 0;
                if (p.tipo == DIRECIONAL) p.bitsDir = direcoes(p, x, y);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                mudou = true;
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int k = 0; k < e.getPointerCount(); k++) {
                    int id = e.getPointerId(k);
                    Peca p = donos.get(id);
                    if (p == null) continue;
                    float x = e.getX(k), y = e.getY(k);
                    if (p.tipo == ANALOGICO) {
                        p.x = x; p.y = y;
                        p.maior = Math.max(p.maior, (float) Math.hypot(x - p.ox, y - p.oy));
                        mudou = true;
                    } else if (p.tipo == DIRECIONAL) {
                        int b = direcoes(p, x, y);
                        if (b != p.bitsDir) { p.bitsDir = b; mudou = true; }
                    } else if (!p.dentro(x, y, p.ret != null ? 3 * dp : p.r * 0.3f)) {
                        // Deslizou para outro botão: passa o dedo para ele
                        Peca outro = achar(x, y, true);
                        if (outro != null && outro.ponteiro == -1) {
                            p.ponteiro = -1;
                            outro.ponteiro = id;
                            donos.put(id, outro);
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            mudou = true;
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                if (a == MotionEvent.ACTION_CANCEL) { soltarTudo(true); return true; }
                Peca p = donos.get(e.getPointerId(i));
                if (p != null) {
                    if (p.tipo == ANALOGICO && SystemClock.uptimeMillis() - p.t0 < 180 && p.maior < 8 * dp) {
                        pulso |= p.direito ? R3 : L3;   // toque rápido no analógico = L3/R3
                        postDelayed(() -> { pulso = 0; atualizar(); }, 90);
                    }
                    p.ponteiro = -1;
                    p.bitsDir = 0;
                    donos.remove(e.getPointerId(i));
                    mudou = true;
                }
                break;
        }
        if (mudou) atualizar();
        return true;
    }

    private int direcoes(Peca p, float x, float y) {
        float dx = (x - p.cx) / p.r, dy = (y - p.cy) / p.r;
        int b = 0;
        if (dx < -0.35f) b |= LEFT;
        if (dx > 0.35f) b |= RIGHT;
        if (dy < -0.35f) b |= UP;
        if (dy > 0.35f) b |= DOWN;
        return b;
    }

    private void atualizar() {
        int bits = pulso, lt = 0, rt = 0;
        float lx = 0, ly = 0, rx = 0, ry = 0;
        for (Peca p : pecas) {
            if (p.ponteiro == -1) continue;
            if (p.tipo == BOTAO) {
                if (p.bit == LT) lt = 255;
                else if (p.bit == RT) rt = 255;
                else bits |= p.bit;
            } else if (p.tipo == DIRECIONAL) {
                bits |= p.bitsDir;
            } else {
                float dx = (p.x - p.ox) / p.r, dy = -(p.y - p.oy) / p.r, m = (float) Math.hypot(dx, dy);
                if (m > 1) { dx /= m; dy /= m; }
                if (p.direito) { rx = dx; ry = dy; } else { lx = dx; ly = dy; }
            }
        }
        gp.toqueBotoes = bits;
        gp.toqueLt = lt;
        gp.toqueRt = rt;
        gp.toqueLx = lx; gp.toqueLy = ly; gp.toqueRx = rx; gp.toqueRy = ry;
        saida.mudou();
        invalidate();
    }

    /** Solta tudo (menu aberto, controle escondido). */
    public void soltarTudo(boolean avisar) {
        for (Peca p : pecas) { p.ponteiro = -1; p.bitsDir = 0; }
        donos.clear();
        pulso = 0;
        if (avisar) atualizar();
    }

    // ------------------------------------------------------------- desenho
    @Override
    protected void onDraw(Canvas c) {
        for (Peca p : pecas) {
            boolean ap = p.ponteiro != -1 || (p.tipo == ANALOGICO && (pulso & (p.direito ? R3 : L3)) != 0);
            if (p.tipo == ANALOGICO) desenharAnalogico(c, p, ap);
            else if (p.tipo == DIRECIONAL) desenharDirecional(c, p);
            else if (p.ret != null) desenharOmbro(c, p, ap);
            else desenharBotao(c, p, ap);
        }
    }

    private void neon(Paint pt, int cor, float raio) {
        pt.setShadowLayer(raio, 0, 0, cor);
    }

    private void desenharBotao(Canvas c, Peca p, boolean ap) {
        cheio.setShader(null);
        cheio.setColor(ap ? p.cor : 0x9907090F);
        neon(cheio, ap ? p.cor : 0, ap ? 14 * dp : 0);
        c.drawCircle(p.cx, p.cy, p.r, cheio);
        cheio.clearShadowLayer();
        linha.setColor(p.cor);
        neon(linha, p.cor, 6 * dp);
        c.drawCircle(p.cx, p.cy, p.r, linha);
        linha.clearShadowLayer();
        texto.setColor(ap ? 0xFF05070C : p.cor);
        texto.setTextSize(p.r * (p.rot.length() > 1 ? 0.8f : 1.05f));
        c.drawText(p.rot, p.cx, p.cy + texto.getTextSize() * 0.36f, texto);
    }

    private void desenharOmbro(Canvas c, Peca p, boolean ap) {
        RectF r = p.ret;
        float k = r.height() * 0.35f;
        boolean esquerda = r.centerX() < getWidth() / 2f;
        caminho.reset();
        if (esquerda) {   // canto cortado do lado de fora
            caminho.moveTo(r.left + k, r.top); caminho.lineTo(r.right, r.top); caminho.lineTo(r.right, r.bottom);
            caminho.lineTo(r.left, r.bottom); caminho.lineTo(r.left, r.top + k);
        } else {
            caminho.moveTo(r.left, r.top); caminho.lineTo(r.right - k, r.top); caminho.lineTo(r.right, r.top + k);
            caminho.lineTo(r.right, r.bottom); caminho.lineTo(r.left, r.bottom);
        }
        caminho.close();
        cheio.setShader(null);
        cheio.setColor(ap ? Ui.ACENTO : 0x9907090F);
        neon(cheio, ap ? Ui.ACENTO : 0, ap ? 14 * dp : 0);
        c.drawPath(caminho, cheio);
        cheio.clearShadowLayer();
        linha.setColor(Ui.ACENTO);
        neon(linha, Ui.ACENTO, 6 * dp);
        c.drawPath(caminho, linha);
        linha.clearShadowLayer();
        texto.setColor(ap ? 0xFF05070C : Ui.ACENTO);
        texto.setTextSize(r.height() * 0.5f);
        c.drawText(p.rot, r.centerX(), r.centerY() + texto.getTextSize() * 0.36f, texto);
    }

    private void desenharAnalogico(Canvas c, Peca p, boolean ap) {
        float bx = p.ponteiro != -1 ? p.ox : p.cx, by = p.ponteiro != -1 ? p.oy : p.cy;
        cheio.setShader(new RadialGradient(bx, by, p.r, 0x443AA8FF, 0x22FF2E45, Shader.TileMode.CLAMP));
        c.drawCircle(bx, by, p.r, cheio);
        cheio.setShader(null);
        linha.setColor(Ui.ACENTO);
        neon(linha, Ui.ACENTO, (ap ? 12 : 6) * dp);
        c.drawCircle(bx, by, p.r, linha);
        linha.clearShadowLayer();
        float kx = bx, ky = by;
        if (p.ponteiro != -1) {
            float dx = p.x - p.ox, dy = p.y - p.oy, d = (float) Math.hypot(dx, dy);
            if (d > p.r) { dx = dx / d * p.r; dy = dy / d * p.r; }
            kx += dx; ky += dy;
        }
        float rk = p.r * 0.48f;
        cheio.setShader(new RadialGradient(kx - rk / 3, ky - rk / 3, rk * 1.5f, Ui.ACENTO, Ui.ACENTO2, Shader.TileMode.CLAMP));
        neon(cheio, Ui.ACENTO, ap ? 16 * dp : 6 * dp);
        c.drawCircle(kx, ky, rk, cheio);
        cheio.clearShadowLayer();
        cheio.setShader(null);
        texto.setColor(0xFF05070C);
        texto.setTextSize(rk * 0.55f);
        c.drawText(p.direito ? "R" : "L", kx, ky + texto.getTextSize() * 0.36f, texto);
    }

    private void desenharDirecional(Canvas c, Peca p) {
        float s = p.r / 3f;   // largura do braço
        int[][] bracos = {{UP, 0, -1}, {DOWN, 0, 1}, {LEFT, -1, 0}, {RIGHT, 1, 0}};
        String[] setas = {"▲", "▼", "◀", "▶"};
        for (int k = 0; k < 4; k++) {
            int bit = bracos[k][0];
            float dx = bracos[k][1], dy = bracos[k][2];
            float cx = p.cx + dx * s * 2, cy = p.cy + dy * s * 2;
            RectF r = new RectF(cx - s * 1.05f, cy - s * 1.05f, cx + s * 1.05f, cy + s * 1.05f);
            boolean ap = (p.bitsDir & bit) != 0;
            cheio.setShader(null);
            cheio.setColor(ap ? Ui.ACENTO : 0x9907090F);
            neon(cheio, ap ? Ui.ACENTO : 0, ap ? 12 * dp : 0);
            c.drawRoundRect(r, s * 0.3f, s * 0.3f, cheio);
            cheio.clearShadowLayer();
            linha.setColor(Ui.ACENTO);
            neon(linha, Ui.ACENTO, 5 * dp);
            c.drawRoundRect(r, s * 0.3f, s * 0.3f, linha);
            linha.clearShadowLayer();
            texto.setColor(ap ? 0xFF05070C : Ui.ACENTO);
            texto.setTextSize(s * 0.9f);
            c.drawText(setas[k], cx, cy + texto.getTextSize() * 0.36f, texto);
        }
    }
}
