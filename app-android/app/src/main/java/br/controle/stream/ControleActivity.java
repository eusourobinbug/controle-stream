package br.controle.stream;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Configuração do controle: teste ao vivo, calibragem, zona morta, curva e remapeamento. */
public class ControleActivity extends Activity {
    private Gamepad gp;
    private Visao visao;
    private TextView nome, apertados;
    private final List<TextView> botoesMapa = new ArrayList<>();
    private LinearLayout raiz;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        gp = Gamepad.carregar(this);
        montar();
    }

    private void montar() {
        ScrollView sv = new ScrollView(this);
        Ui.preencherTela(sv);
        raiz = Ui.coluna(this);
        int p = Ui.dp(this, 16);
        raiz.setPadding(p, p, p, p * 2);
        sv.addView(raiz);

        getWindow().setStatusBarColor(0xFF07090F);
        getWindow().setNavigationBarColor(Ui.FUNDO);
        TextView t = Ui.texto(this, raiz, "🎮  CONTROLE", 24, Ui.TEXTO);
        t.setTypeface(Ui.fonteTitulo());
        t.setLetterSpacing(0.08f);
        nome = Ui.texto(this, raiz, "Nenhum controle detectado: aperte um botão do GameSir.", 13, Ui.ACENTO);
        nome.setPadding(0, Ui.dp(this, 4), 0, 0);

        // --- Teste ao vivo
        LinearLayout teste = Ui.cartao(this, raiz, "Teste ao vivo");
        Ui.texto(this, teste, "Cinza = valor bruto do controle. Azul neon = o que vai para o PC (depois da calibragem).", 12, Ui.APAGADO);
        visao = new Visao(this);
        teste.addView(visao, new LinearLayout.LayoutParams(-1, Ui.dp(this, 170)));
        apertados = Ui.texto(this, teste, " ", 15, Ui.TEXTO);

        // --- Calibragem
        LinearLayout cal = Ui.cartao(this, raiz, "Calibragem");
        Ui.texto(this, cal, "1. Solte os analógicos e toque em Calibrar centro (corrige o drift).\n"
                + "2. Toque em Calibrar alcance e gire os dois analógicos até o fim, em círculos, por 5 segundos.", 13, Ui.APAGADO);
        Ui.botao(this, cal, "Calibrar centro", v -> {
            gp.calibrarCentro();
            gp.salvar(this);
            Toast.makeText(this, String.format(Locale.US, "Centro salvo (E %.2f, %.2f / D %.2f, %.2f)",
                    gp.esq.cx, gp.esq.cy, gp.dir.cx, gp.dir.cy), Toast.LENGTH_SHORT).show();
        });
        TextView alc = Ui.botao(this, cal, "Calibrar alcance (5 s)", null);
        alc.setOnClickListener(v -> calibrarAlcance(alc));
        Ui.botao(this, cal, "Restaurar padrão", v -> new AlertDialog.Builder(this)
                .setMessage("Voltar toda a configuração do controle ao padrão?")
                .setPositiveButton("Restaurar", (d, i) -> { gp.restaurarPadrao(); gp.salvar(this); recreate(); })
                .setNegativeButton("Cancelar", null).show());

        ajustesStick("Analógico esquerdo", gp.esq);
        ajustesStick("Analógico direito", gp.dir);

        LinearLayout gat = Ui.cartao(this, raiz, "Gatilhos (LT / RT)");
        Ui.deslizante(this, gat, "Zona morta", 0, 0.4f, 0.01f, gp.zonaGatilho, this::pct,
                v -> { gp.zonaGatilho = v; gp.salvar(this); });

        // --- Remapeamento
        LinearLayout map = Ui.cartao(this, raiz, "Botões");
        Ui.texto(this, map, "Toque num botão para escolher o que ele faz no PC.", 12, Ui.APAGADO);
        Ui.botao(this, map, "Trocar A↔B e X↔Y (estilo Nintendo)", v -> {
            trocar("A", "B");
            trocar("X", "Y");
            gp.salvar(this);
            atualizarMapa();
        });
        for (String n : Gamepad.NOMES) {
            TextView bt = Ui.botao(this, map, "", v -> escolherAlvo(n));
            bt.setTag(n);
            botoesMapa.add(bt);
        }
        atualizarMapa();

        setContentView(sv);
    }

    private String pct(float v) {
        return Math.round(v * 100) + "%";
    }

    private void ajustesStick(String titulo, Gamepad.Stick s) {
        LinearLayout c = Ui.cartao(this, raiz, titulo);
        Ui.deslizante(this, c, "Zona morta (ignora movimentos pequenos)", 0, 0.4f, 0.01f, s.zonaMorta, this::pct,
                v -> { s.zonaMorta = v; gp.salvar(this); });
        Ui.deslizante(this, c, "Alcance máximo (chega a 100% antes do fim)", 0.5f, 1f, 0.01f, s.alcance, this::pct,
                v -> { s.alcance = v; gp.salvar(this); });
        Ui.deslizante(this, c, "Curva de resposta (1,0 = linear; maior = mais precisão no centro)", 0.5f, 3f, 0.05f, s.curva,
                v -> String.format(Locale.US, "%.2f", v), v -> { s.curva = v; gp.salvar(this); });
        Ui.deslizante(this, c, "Anti-zona morta (compensa a zona morta do jogo)", 0, 0.4f, 0.01f, s.antiZona, this::pct,
                v -> { s.antiZona = v; gp.salvar(this); });
        Ui.chave(this, c, "Inverter eixo vertical", s.inverterY, v -> { s.inverterY = v; gp.salvar(this); });
    }

    private void calibrarAlcance(TextView b) {
        if (gp.medindoAlcance()) return;
        gp.iniciarAlcance();
        new CountDownTimer(5000, 250) {
            @Override public void onTick(long ms) { b.setText("Gire os analógicos… " + (ms / 1000 + 1)); }
            @Override public void onFinish() {
                b.setText("Calibrar alcance (5 s)");
                if (gp.terminarAlcance()) {
                    gp.salvar(ControleActivity.this);
                    Toast.makeText(ControleActivity.this, "Alcance salvo", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(ControleActivity.this, "Não deu: gire os dois analógicos até o fim em todas as direções.",
                            Toast.LENGTH_LONG).show();
                }
            }
        }.start();
    }

    private void trocar(String a, String b) {
        String x = gp.mapa.get(a);
        gp.mapa.put(a, gp.mapa.get(b));
        gp.mapa.put(b, x);
    }

    private void atualizarMapa() {
        for (TextView bt : botoesMapa) {
            String n = (String) bt.getTag();
            String alvo = gp.mapa.get(n);
            boolean igual = n.equals(alvo);
            bt.setText(n + "   →   " + (alvo == null || alvo.isEmpty() ? "(NADA)" : alvo));
            bt.setTextColor(igual ? Ui.TEXTO : Ui.AMARELO);
        }
    }

    private void escolherAlvo(String fisico) {
        String[] opcoes = new String[Gamepad.NOMES.length + 1];
        System.arraycopy(Gamepad.NOMES, 0, opcoes, 0, Gamepad.NOMES.length);
        opcoes[opcoes.length - 1] = "(nada)";
        new AlertDialog.Builder(this)
                .setTitle("Botão " + fisico + " do controle vira…")
                .setItems(opcoes, (d, i) -> {
                    gp.mapa.put(fisico, i < Gamepad.NOMES.length ? Gamepad.NOMES[i] : "");
                    gp.salvar(this);
                    atualizarMapa();
                }).show();
    }

    // ------------------------------------------------------------- eventos do controle
    private void atualizar() {
        if (gp.nomeDispositivo != null) nome.setText("Controle: " + gp.nomeDispositivo);
        Gamepad.Saida s = gp.calcular();
        StringBuilder sb = new StringBuilder();
        for (String n : gp.fisicos) sb.append(n).append("  ");
        if (s.lt > 10) sb.append("LT ").append(s.lt * 100 / 255).append("%  ");
        if (s.rt > 10) sb.append("RT ").append(s.rt * 100 / 255).append("%  ");
        apertados.setText(sb.length() == 0 ? " " : sb.toString());
        visao.saida = s;
        visao.invalidate();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // O botão "voltar" do celular continua funcionando; os do controle são capturados.
        if (gp.tecla(e) && !(e.getKeyCode() == KeyEvent.KEYCODE_BACK && !Gamepad.ehControle(e))) {
            atualizar();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (gp.movimento(e)) {
            atualizar();
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    /** Desenha os analógicos e gatilhos. */
    private class Visao extends View {
        Gamepad.Saida saida = new Gamepad.Saida();
        final Paint borda = new Paint(Paint.ANTI_ALIAS_FLAG), bruto = new Paint(Paint.ANTI_ALIAS_FLAG),
                proc = new Paint(Paint.ANTI_ALIAS_FLAG), zona = new Paint(Paint.ANTI_ALIAS_FLAG), barra = new Paint();

        Visao(Context c) {
            super(c);
            borda.setStyle(Paint.Style.STROKE);
            borda.setStrokeWidth(Ui.dp(c, 2));
            borda.setColor(0xFF222B3E);
            bruto.setColor(0xFF8D97AD);
            proc.setColor(Ui.ACENTO);
            proc.setShadowLayer(Ui.dp(c, 8), 0, 0, Ui.ACENTO);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            zona.setColor(0x22FF2E45);
            barra.setColor(Ui.ACENTO);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w / 5, h / 2 - Ui.dp(getContext(), 18));
            desenharStick(c, w * 0.25f, h / 2 - 8, r, gp.rawLx, gp.rawLy, saida.plx, saida.ply, gp.esq);
            desenharStick(c, w * 0.75f, h / 2 - 8, r, gp.rawRx, gp.rawRy, saida.prx, saida.pry, gp.dir);
            float bh = Ui.dp(getContext(), 6), y = h - bh;
            c.drawRect(w * 0.25f - r, y, w * 0.25f - r + 2 * r * saida.lt / 255f, h, barra);
            c.drawRect(w * 0.75f - r, y, w * 0.75f - r + 2 * r * saida.rt / 255f, h, barra);
        }

        private void desenharStick(Canvas c, float cx, float cy, float r, float bx, float by, float px, float py, Gamepad.Stick s) {
            c.drawCircle(cx, cy, r * s.zonaMorta, zona);
            c.drawCircle(cx, cy, r, borda);
            float d = Ui.dp(getContext(), 7);
            c.drawCircle(cx + bx * r, cy + by * r, d, bruto);
            c.drawCircle(cx + px * r, cy + py * r, d, proc);
        }
    }
}
