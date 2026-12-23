package br.controle.stream;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Estilo Bug (tema do Robin Bug) e atalhos para montar telas sem XML.
 * Escuro, cartões com borda fina, vermelho neon = marca / item ativo, azul elétrico = ação e seleção,
 * títulos em Chakra Petch, texto em Inter, números em JetBrains Mono.
 */
public final class Ui {
    // Tokens do Estilo Bug (escuro)
    public static final int FUNDO = 0xFF07090F;      // --bg
    public static final int CARTAO = 0xFF0E131E;     // --surface
    public static final int CARTAO2 = 0xFF151B29;    // --surface2 (itens dentro de cartão)
    public static final int BORDA = 0xFF222B3E;      // --line
    public static final int TEXTO = 0xFFEAF0FA;      // --fg
    public static final int APAGADO = 0xFF8D97AD;    // --muted
    public static final int ACENTO = 0xFF3AA8FF;     // --blue: ação, foco, seleção
    public static final int ACENTO_SOFT = 0x243AA8FF;
    public static final int ACENTO2 = 0xFFFF2E45;    // --red: marca, item ativo
    public static final int VERMELHO_SOFT = 0x24FF2E45;
    public static final int VERDE = 0xFF2FD27A;      // --ok
    public static final int AMARELO = 0xFFFFB020;    // --warn
    public static final int VERMELHO = 0xFFFF5A6A;   // --bad
    public static final int SOBRE_ACENTO = 0xFF05070C; // --on-accent

    public interface AoMudarInt { void mudou(int i); }
    public interface AoMudarFloat { void mudou(float v); }
    public interface AoMudarBool { void mudou(boolean v); }
    public interface Formato { String txt(float v); }

    private Ui() { }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------- fontes
    private static Typeface tDisplay, tCorpo, tCorpoForte, tMono;

    private static Typeface fonte(Context c, String arquivo, Typeface reserva) {
        try {
            return Typeface.createFromAsset(c.getAssets(), "fonts/" + arquivo);
        } catch (Exception e) {
            return reserva;
        }
    }

    /** Carrega as fontes do Estilo Bug (chamar uma vez, no onCreate da primeira tela). */
    public static void iniciar(Context c) {
        if (tDisplay != null) return;
        Context a = c.getApplicationContext();
        tDisplay = fonte(a, "ChakraPetch-SemiBold.ttf", Typeface.create("sans-serif-condensed", Typeface.BOLD));
        tCorpo = fonte(a, "Inter-Regular.ttf", Typeface.create("sans-serif", Typeface.NORMAL));
        tCorpoForte = fonte(a, "Inter-SemiBold.ttf", Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tMono = fonte(a, "JetBrainsMono-Medium.ttf", Typeface.MONOSPACE);
    }

    /** Títulos, marca, botões grandes (Chakra Petch). */
    public static Typeface fonteTitulo() {
        return tDisplay != null ? tDisplay : Typeface.create("sans-serif-condensed", Typeface.BOLD);
    }

    /** Números, IPs, códigos, valores (JetBrains Mono). */
    public static Typeface fonteNumero() {
        return tMono != null ? tMono : Typeface.MONOSPACE;
    }

    public static Typeface fonteCorpo() {
        return tCorpo != null ? tCorpo : Typeface.DEFAULT;
    }

    public static Typeface fonteCorpoForte() {
        return tCorpoForte != null ? tCorpoForte : Typeface.DEFAULT_BOLD;
    }

    // ------------------------------------------------------------- fundos
    public static GradientDrawable fundo(int cor, float raio, int borda, int corBorda) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(raio);
        if (borda > 0) g.setStroke(borda, corBorda);
        return g;
    }

    public static GradientDrawable gradiente(int a, int b, float raio) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        g.setCornerRadius(raio);
        return g;
    }

    /**
     * Cartão / botão do Estilo Bug: retângulo arredondado (raio = "corte"), preenchimento (gradiente se as
     * duas cores forem diferentes) e borda fina. "marcas" liga o brilho azul vazando no canto (cartão principal).
     * O nome Chanfro ficou da versão antiga, para não mudar quem já usa.
     */
    public static class Chanfro extends Drawable {
        private final float raio;
        private final int corA, corB, borda;
        private final boolean brilho;
        public float fase = -1;
        private final Paint pFundo = new Paint(Paint.ANTI_ALIAS_FLAG), pBorda = new Paint(Paint.ANTI_ALIAS_FLAG),
                pBrilho = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path caminho = new Path();

        public Chanfro(float raio, int corA, int corB, int borda, int corBorda, boolean brilho) {
            this.raio = raio;
            this.corA = corA;
            this.corB = corB;
            this.borda = borda;
            this.brilho = brilho;
            pBorda.setStyle(Paint.Style.STROKE);
            pBorda.setStrokeWidth(borda);
            pBorda.setColor(corBorda);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            float m = borda / 2f;
            r.set(b.left + m, b.top + m, b.right - m, b.bottom - m);
            caminho.reset();
            caminho.addRoundRect(r, raio, raio, Path.Direction.CW);
            if (corA != corB) pFundo.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, corA, corB, Shader.TileMode.CLAMP));
            else { pFundo.setShader(null); pFundo.setColor(corA); }
            if (brilho) {
                float rr = Math.max(b.width(), b.height()) * 0.55f;
                pBrilho.setShader(new RadialGradient(b.right, b.top, rr, ACENTO_SOFT, 0x003AA8FF, Shader.TileMode.CLAMP));
            }
        }

        @Override
        public void draw(Canvas c) {
            c.drawPath(caminho, pFundo);
            if (brilho) {
                c.save();
                c.clipPath(caminho);
                c.drawRect(getBounds(), pBrilho);
                c.restore();
            }
            if (borda > 0) c.drawPath(caminho, pBorda);
        }

        @Override
        public void getOutline(android.graphics.Outline o) {
            o.setRoundRect(getBounds(), raio);
        }

        @Override public void setAlpha(int a) { pFundo.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { pFundo.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    public static Chanfro chanfro(Context c, float raioDp, int corA, int corB, int corBorda, boolean brilho) {
        return new Chanfro(dp(c, raioDp), corA, corB, corBorda == 0 ? 0 : dp(c, 1), corBorda, brilho);
    }

    /** Estilo Bug não usa brilho passando: mantido vazio para compatibilidade. */
    public static void animarBrilho(View v, Chanfro d) { }

    /** Fundo da tela: quase preto azulado, com um brilho azul bem leve no topo. */
    public static class FundoGamer extends Drawable {
        private final Paint brilho = new Paint(Paint.ANTI_ALIAS_FLAG);

        public FundoGamer(Context c) { }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            c.drawColor(FUNDO);
            float r = Math.max(b.width(), b.height()) * 0.55f;
            brilho.setShader(new RadialGradient(b.right, b.top, r, 0x163AA8FF, 0x003AA8FF, Shader.TileMode.CLAMP));
            c.drawRect(b, brilho);
            brilho.setShader(new RadialGradient(b.left, b.bottom, r, 0x10FF2E45, 0x00FF2E45, Shader.TileMode.CLAMP));
            c.drawRect(b, brilho);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    private static Drawable comToque(Drawable base, int corToque) {
        return new RippleDrawable(ColorStateList.valueOf(corToque), base, null);
    }

    /** Toque: o botão encolhe um pouco (:active { transform: scale(.97) }). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    public static void encolherAoTocar(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                x.animate().scaleX(1f).scaleY(1f).setDuration(90).start();
            return false;
        });
    }

    // ------------------------------------------------------------- marca
    /** Logo do Robin Bug: quadrado arredondado contornado em vermelho, olhos azuis "– –" e sorriso vermelho. */
    public static class Logo extends Drawable {
        private final Paint borda = new Paint(Paint.ANTI_ALIAS_FLAG), olho = new Paint(Paint.ANTI_ALIAS_FLAG),
                boca = new Paint(Paint.ANTI_ALIAS_FLAG), fundo = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Logo() {
            for (Paint p : new Paint[]{borda, olho, boca}) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
            }
            borda.setColor(ACENTO2);
            olho.setColor(ACENTO);
            boca.setColor(ACENTO2);
            fundo.setColor(0xFF0B0F18);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()), x = b.left + (b.width() - s) / 2f, y = b.top + (b.height() - s) / 2f;
            float e = s * 0.075f;
            borda.setStrokeWidth(e);
            olho.setStrokeWidth(e * 1.1f);
            boca.setStrokeWidth(e);
            RectF q = new RectF(x + e, y + e, x + s - e, y + s - e);
            c.drawRoundRect(q, s * 0.24f, s * 0.24f, fundo);
            c.drawRoundRect(q, s * 0.24f, s * 0.24f, borda);
            float oy = y + s * 0.42f;
            c.drawLine(x + s * 0.28f, oy, x + s * 0.40f, oy, olho);
            c.drawLine(x + s * 0.60f, oy, x + s * 0.72f, oy, olho);
            Path p = new Path();
            p.moveTo(x + s * 0.33f, y + s * 0.60f);
            p.quadTo(x + s * 0.50f, y + s * 0.76f, x + s * 0.67f, y + s * 0.60f);
            c.drawPath(p, boca);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** "Controle" + "Stream" em vermelho (a 2ª parte do nome sempre em vermelho). */
    public static CharSequence nomeApp() {
        SpannableString s = new SpannableString("ControleStream");
        s.setSpan(new ForegroundColorSpan(ACENTO2), 8, 14, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    // ------------------------------------------------------------- layout
    public static LinearLayout coluna(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout linha(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Rótulo de seção: 11sp, MAIÚSCULAS, espaçado, cor apagada. */
    public static TextView secao(Context c, ViewGroup pai, String s) {
        TextView t = new TextView(c);
        t.setText(s.toUpperCase(Locale.ROOT));
        t.setTextColor(APAGADO);
        t.setTextSize(11);
        t.setTypeface(fonteCorpoForte());
        t.setLetterSpacing(0.09f);
        t.setPadding(dp(c, 2), dp(c, 20), 0, dp(c, 8));
        if (pai != null) pai.addView(t);
        return t;
    }

    public static LinearLayout cartao(Context c, ViewGroup pai, String titulo) {
        if (titulo != null) secao(c, pai, titulo);
        LinearLayout l = coluna(c);
        int p = dp(c, 14);
        l.setPadding(p, p - dp(c, 4), p, p);
        l.setBackground(chanfro(c, 14, CARTAO, CARTAO, BORDA, false));
        pai.addView(l, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }

    public static TextView texto(Context c, ViewGroup pai, String s, float sp, int cor) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        t.setTypeface(fonteCorpo());
        t.setLineSpacing(0, 1.12f);
        if (pai != null) pai.addView(t);
        return t;
    }

    public static TextView rotulo(Context c, ViewGroup pai, String s) {
        TextView t = texto(c, pai, s.toUpperCase(Locale.ROOT), 11, APAGADO);
        t.setTypeface(fonteCorpoForte());
        t.setLetterSpacing(0.09f);
        t.setPadding(0, dp(c, 12), 0, dp(c, 6));
        return t;
    }

    /** Badge em pílula: borda e texto na cor, fundo 14% da cor. */
    public static TextView selo(Context c, ViewGroup pai, String s, int cor) {
        TextView t = texto(c, null, s, 12, cor);
        t.setTypeface(fonteCorpoForte());
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        t.setBackground(fundo((cor & 0x00FFFFFF) | 0x24000000, dp(c, 999), dp(c, 1), cor));
        if (pai != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(c, 6);
            pai.addView(t, lp);
        }
        return t;
    }

    // ------------------------------------------------------------- botões
    /** Botão comum: superfície com borda fina. */
    public static TextView botao(Context c, ViewGroup pai, String s, View.OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(s);
        b.setTextColor(TEXTO);
        b.setTextSize(15);
        b.setTypeface(fonteCorpoForte());
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 46));
        b.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        b.setBackground(comToque(chanfro(c, 12, CARTAO2, CARTAO2, BORDA, false), ACENTO_SOFT));
        b.setClickable(true);
        b.setFocusable(true);
        encolherAoTocar(b);
        if (l != null) b.setOnClickListener(l);
        if (pai != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(c, 8);
            pai.addView(b, lp);
        }
        return b;
    }

    /** Botão primário: azul sólido, texto escuro, título em Chakra Petch. */
    public static TextView botaoPrincipal(Context c, ViewGroup pai, String s, View.OnClickListener l) {
        TextView b = botao(c, null, s, l);
        b.setTextSize(18);
        b.setTextColor(SOBRE_ACENTO);
        b.setTypeface(fonteTitulo());
        b.setLetterSpacing(0.02f);
        b.setMinHeight(dp(c, 56));
        b.setBackground(comToque(chanfro(c, 16, ACENTO, ACENTO, 0, false), 0x55FFFFFF));
        if (pai != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(c, 8);
            pai.addView(b, lp);
        }
        return b;
    }

    /** Botão grande de ação (card clicável): borda colorida, ícone na cor do acento, título em Chakra Petch. */
    public static LinearLayout botaoAcao(Context c, ViewGroup pai, String icone, String titulo, String sub, int cor,
                                         boolean destaque, View.OnClickListener l) {
        LinearLayout b = linha(c);
        int p = dp(c, 14);
        b.setPadding(p, p, p, p);
        GradientDrawable g = fundo(CARTAO, dp(c, 16), dp(c, 1.5f), cor);
        b.setBackground(comToque(g, (cor & 0x00FFFFFF) | 0x33000000));
        if (destaque) {   // o próximo passo ganha glow
            b.setElevation(dp(c, 10));
            if (Build.VERSION.SDK_INT >= 28) { b.setOutlineSpotShadowColor(cor); b.setOutlineAmbientShadowColor(cor); }
        }
        TextView ic = texto(c, b, icone, 24, cor);
        ic.setGravity(Gravity.CENTER);
        ic.setMinWidth(dp(c, 40));
        LinearLayout txt = coluna(c);
        txt.setPadding(dp(c, 10), 0, 0, 0);
        TextView t = texto(c, txt, titulo, 17, TEXTO);
        t.setTypeface(fonteTitulo());
        if (sub != null) texto(c, txt, sub, 12.5f, APAGADO);
        b.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        b.setClickable(true);
        encolherAoTocar(b);
        b.setOnClickListener(l);
        if (pai != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(c, 10);
            pai.addView(b, lp);
        }
        return b;
    }

    public static EditText campo(Context c, ViewGroup pai, String rot, String valor, int tipo) {
        rotulo(c, pai, rot);
        EditText e = new EditText(c);
        e.setText(valor);
        e.setSingleLine(true);
        e.setInputType(tipo == 0 ? InputType.TYPE_CLASS_TEXT : tipo);
        e.setTextColor(TEXTO);
        e.setHintTextColor(APAGADO);
        e.setTextSize(17);
        e.setTypeface(fonteNumero());
        int p = dp(c, 14);
        e.setPadding(p, dp(c, 12), p, dp(c, 12));
        GradientDrawable normal = fundo(CARTAO2, dp(c, 12), dp(c, 1), BORDA);
        GradientDrawable foco = fundo(CARTAO2, dp(c, 12), dp(c, 2), ACENTO);
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[]{android.R.attr.state_focused}, foco);
        st.addState(new int[]{}, normal);
        e.setBackground(st);
        pai.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    // ------------------------------------------------------------- seletores
    /** Segmented control: trilho de superfície com 4dp de respiro, opção ativa em azul sólido. */
    public static class Chips extends HorizontalScrollView {
        private final List<TextView> itens = new ArrayList<>();
        private int sel = -1;

        Chips(Context c, String[] nomes, AoMudarInt cb) {
            super(c);
            setHorizontalScrollBarEnabled(false);
            LinearLayout l = linha(c);
            int p = dp(c, 4);
            l.setPadding(p, p, p, p);
            l.setBackground(fundo(CARTAO2, dp(c, 12), dp(c, 1), BORDA));
            addView(l);
            for (int i = 0; i < nomes.length; i++) {
                final int k = i;
                TextView t = new TextView(c);
                t.setText(nomes[i]);
                t.setTextSize(13.5f);
                t.setTypeface(fonteCorpoForte());
                t.setGravity(Gravity.CENTER);
                t.setMinHeight(dp(c, 38));
                t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
                t.setOnClickListener(v -> { selecionar(k); cb.mudou(k); });
                l.addView(t, new LinearLayout.LayoutParams(-2, -2));
                itens.add(t);
            }
        }

        public void selecionar(int i) {
            sel = i;
            Context c = getContext();
            for (int k = 0; k < itens.size(); k++) {
                TextView t = itens.get(k);
                if (k == i) {
                    t.setBackground(fundo(ACENTO, dp(c, 9), 0, 0));
                    t.setTextColor(SOBRE_ACENTO);
                } else {
                    t.setBackground(comToque(fundo(0x00000000, dp(c, 9), 0, 0), ACENTO_SOFT));
                    t.setTextColor(APAGADO);
                }
            }
        }

        public int selecionado() {
            return sel;
        }
    }

    public static Chips opcoes(Context c, ViewGroup pai, String rot, String[] itens, int sel, AoMudarInt cb) {
        rotulo(c, pai, rot);
        Chips ch = new Chips(c, itens, cb);
        ch.selecionar(sel);
        pai.addView(ch, new LinearLayout.LayoutParams(-1, -2));
        return ch;
    }

    /** Switch: trilho cinza, ligado = azul. */
    public static Switch chave(Context c, ViewGroup pai, String rot, boolean v, AoMudarBool cb) {
        Switch s = new Switch(c);
        s.setText(rot);
        s.setTextColor(TEXTO);
        s.setTextSize(14.5f);
        s.setTypeface(fonteCorpo());
        s.setChecked(v);
        s.setMinHeight(dp(c, 48));
        s.setPadding(0, dp(c, 8), 0, dp(c, 8));
        int[][] est = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(est, new int[]{0xFFFFFFFF, 0xFFC5CCDA}));
        s.setTrackTintList(new ColorStateList(est, new int[]{ACENTO, BORDA}));
        s.setOnCheckedChangeListener((b, x) -> cb.mudou(x));
        pai.addView(s, new LinearLayout.LayoutParams(-1, -2));
        return s;
    }

    /** Barra deslizante com rótulo e valor em fonte mono. */
    public static SeekBar deslizante(Context c, ViewGroup pai, String rot, float min, float max, float passo,
                                     float valor, Formato fmt, AoMudarFloat cb) {
        LinearLayout topo = linha(c);
        TextView r = rotulo(c, topo, rot);
        r.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = texto(c, topo, fmt.txt(valor), 15, ACENTO);
        v.setTypeface(fonteNumero());
        v.setFontFeatureSettings("tnum");
        pai.addView(topo);
        SeekBar s = new SeekBar(c);
        int passos = Math.round((max - min) / passo);
        s.setMax(passos);
        s.setProgress(Math.round((valor - min) / passo));
        s.setProgressTintList(ColorStateList.valueOf(ACENTO));
        s.setThumbTintList(ColorStateList.valueOf(ACENTO));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(BORDA));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean user) {
                float x = min + p * passo;
                v.setText(fmt.txt(x));
                if (user) cb.mudou(x);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        pai.addView(s, new LinearLayout.LayoutParams(-1, -2));
        return s;
    }

    public static void preencherTela(View v) {
        iniciar(v.getContext());
        v.setBackground(new FundoGamer(v.getContext()));
    }

    // ------------------------------------------------------------- Robin Bug — Canais (obrigatório)
    private static final String U = "eusourobinbug";
    private static final String[][] SOC_MAIN = {
            {"YouTube", "YT", "#ff0033", "https://www.youtube.com/@" + U},
            {"Instagram", "IG", "#d62976", "https://www.instagram.com/" + U},
            {"TikTok", "TT", "#111111", "https://www.tiktok.com/@" + U},
            {"Facebook", "FB", "#1877f2", "https://www.facebook.com/" + U},
            {"Kwai", "KW", "#ff7a00", "https://www.kwai.com/@" + U},
            {"X", "X", "#000000", "https://x.com/" + U}};
    private static final String[][] SOC_FORUM = {
            {"Reddit", "RD", "#ff4500", "https://www.reddit.com/user/" + U},
            {"GitHub", "GH", "#24292f", "https://github.com/" + U},
            {"TabNews", "TN", "#0e7a4a", "https://www.tabnews.com.br/" + U}};

    /** Bloco "Robin Bug — Canais": banner, redes, fóruns e assinatura. Vai no fim da tela inicial. */
    public static void canais(Context c, ViewGroup pai, String nomeApp) {
        LinearLayout bloco = coluna(c);
        bloco.setPadding(0, dp(c, 20), 0, dp(c, 8));
        View linhaTopo = new View(c);
        linhaTopo.setBackgroundColor(BORDA);
        bloco.addView(linhaTopo, new LinearLayout.LayoutParams(-1, 1));

        // Banner 16:9 com legenda sobre um degradê escuro
        FrameLayout banner = new FrameLayout(c) {
            @Override protected void onMeasure(int w, int h) {
                int larg = MeasureSpec.getSize(w);
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(larg * 9 / 16, MeasureSpec.EXACTLY));
            }
        };
        banner.setBackground(fundo(SOBRE_ACENTO, dp(c, 16), dp(c, 1), BORDA));
        banner.setClipToOutline(true);
        ImageView img = new ImageView(c);
        img.setImageResource(R.drawable.robin_bug);
        img.setScaleType(ImageView.ScaleType.MATRIX);
        img.setContentDescription("Robin Bug, personagem de capuz com rosto de LED sorrindo, segurando uma lupa diante do computador");
        img.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> enquadrar(img, 0.72f, 0.5f));
        banner.addView(img, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout cap = coluna(c);
        cap.setPadding(dp(c, 14), dp(c, 40), dp(c, 14), dp(c, 12));
        cap.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x0003050A, 0xEB03050A}));
        TextView tb = texto(c, cap, "", 20, 0xFFF2F5FB);
        SpannableString nome = new SpannableString("Robin Bug — @eusourobinbug! 🎭🏹");
        nome.setSpan(new ForegroundColorSpan(0xFFFF4558), 6, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tb.setText(nome);
        tb.setTypeface(fonteTitulo());
        texto(c, cap, "Criado por Robin Bug", 13, 0xFF9FB6D6);
        banner.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, -2);
        lb.topMargin = dp(c, 20);
        bloco.addView(banner, lb);

        rotulo(c, bloco, "Redes").setPadding(0, dp(c, 14), 0, 0);
        grade(c, bloco, SOC_MAIN);
        rotulo(c, bloco, "Fóruns e comunidades").setPadding(0, dp(c, 14), 0, 0);
        grade(c, bloco, SOC_FORUM);
        TextView sig = texto(c, bloco, nomeApp + " · por Robin Bug — @eusourobinbug", 12, APAGADO);
        sig.setGravity(Gravity.CENTER);
        sig.setPadding(0, dp(c, 14), 0, 0);
        pai.addView(bloco, new LinearLayout.LayoutParams(-1, -2));
    }

    /** object-fit: cover com object-position (px, py). */
    private static void enquadrar(ImageView img, float px, float py) {
        Drawable d = img.getDrawable();
        int vw = img.getWidth(), vh = img.getHeight();
        if (d == null || vw == 0 || vh == 0) return;
        int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        float esc = Math.max(vw / (float) dw, vh / (float) dh);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(esc, esc);
        m.postTranslate((vw - dw * esc) * px, (vh - dh * esc) * py);
        img.setImageMatrix(m);
    }

    private static void grade(Context c, LinearLayout pai, String[][] lista) {
        LinearLayout fileira = null;
        for (int i = 0; i < lista.length; i++) {
            if (i % 3 == 0) {
                fileira = linha(c);
                LinearLayout.LayoutParams lf = new LinearLayout.LayoutParams(-1, -2);
                lf.topMargin = dp(c, 6);
                pai.addView(fileira, lf);
            }
            String[] s = lista[i];
            LinearLayout b = linha(c);
            b.setMinimumHeight(dp(c, 44));
            b.setPadding(dp(c, 8), 0, dp(c, 8), 0);
            b.setBackground(comToque(fundo(CARTAO, dp(c, 12), dp(c, 1), BORDA), ACENTO_SOFT));
            TextView ic = texto(c, null, s[1], 9, 0xFFFFFFFF);
            ic.setTypeface(fonteNumero(), Typeface.BOLD);
            ic.setGravity(Gravity.CENTER);
            ic.setBackground(fundo(android.graphics.Color.parseColor(s[2]), dp(c, 7), 0, 0));
            b.addView(ic, new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20)));
            TextView nome = texto(c, null, s[0], 12, TEXTO);
            nome.setTypeface(fonteCorpoForte());
            nome.setSingleLine(true);
            nome.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nome.setPadding(dp(c, 6), 0, 0, 0);
            b.addView(nome, new LinearLayout.LayoutParams(0, -2, 1));
            b.setContentDescription(s[0] + " @" + U);
            b.setClickable(true);
            final String url = s[3];
            b.setOnClickListener(v -> {
                try {
                    c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 3 != 2) lp.rightMargin = dp(c, 6);
            fileira.addView(b, lp);
        }
    }
}
