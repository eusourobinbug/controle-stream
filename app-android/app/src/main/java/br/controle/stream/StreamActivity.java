package br.controle.stream;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;

/** Tela de jogo: vídeo do PC em tela cheia, HUD de desempenho e menu de pausa. */
public class StreamActivity extends Activity implements Conexao.Ouvinte, SurfaceHolder.Callback {
    private Config cfg;
    private Gamepad gp;
    private Conexao conexao;
    private Receptor receptor;
    private Decodificador decod;
    private Som som;
    private SurfaceView tela;
    private TextView status, tituloCarregando, stats;
    private ProgressBar roda;
    private LinearLayout carregando;
    private FrameLayout raiz, sobreposicao;
    private boolean superficiePronta, tecladoAberto, dicaMostrada, esperandoFontes;
    private String alvoNome = "Tela inteira";
    private ToqueMouse toqueMouse;
    private CampoTeclado campo;
    private LinearLayout barraTeclas;
    private JSONObject formato;
    private WifiManager.WifiLock wifiLock;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // Estatísticas
    private long rttUs = -1;
    private int fpsPc, kbpsPc;
    private String metodoPc = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        Ui.iniciar(this);
        cfg = Config.carregar(this);
        gp = Gamepad.carregar(this);
        segunda = getIntent().getBooleanExtra(EXTRA_SEGUNDA_TELA, false);
        if (segunda) {
            cfg.entrarSegundaTela();
            setRequestedOrientation(cfg.telaOrient == 1 ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }

        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);
        tela = new SurfaceView(this);
        tela.getHolder().addCallback(this);
        raiz.addView(tela, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        // Tela de carregamento
        carregando = Ui.coluna(this);
        carregando.setGravity(Gravity.CENTER);
        Ui.preencherTela(carregando);
        roda = new ProgressBar(this);
        roda.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACENTO));
        carregando.addView(roda, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        tituloCarregando = Ui.texto(this, carregando, segunda ? "LIGANDO A SEGUNDA TELA" : "CONECTANDO", 22, Ui.TEXTO);
        tituloCarregando.setTypeface(Ui.fonteTitulo());
        tituloCarregando.setLetterSpacing(0.2f);
        tituloCarregando.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        status = Ui.texto(this, carregando, cfg.host, 14, Ui.ACENTO);
        status.setGravity(Gravity.CENTER);
        raiz.addView(carregando, new FrameLayout.LayoutParams(-1, -1));

        // Analógico que move o mouse (modo de toque "Analógico")
        analogico = new ToqueAnalogico(this, new ToqueAnalogico.Saida() {
            @Override public void mover(float dx, float dy) { if (conexao != null) conexao.mouseMover(dx, dy); }
            @Override public void botao(int b, boolean v) { if (conexao != null) conexao.mouseBotao(b, v); }
            @Override public void toque() { raiz.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); }
        });
        analogico.setVisibility(View.GONE);
        raiz.addView(analogico, new FrameLayout.LayoutParams(-1, -1));

        // Controle virtual na tela (some quando um controle físico conecta)
        pad = new ControleTela(this, gp, () -> { if (conexao != null) conexao.atualizarControle(gp.calcular()); });
        pad.setAlpha(cfg.padOpacidade);
        pad.definirTamanho(cfg.padTamanho);
        pad.setVisibility(View.GONE);
        raiz.addView(pad, new FrameLayout.LayoutParams(-1, -1));

        // HUD de desempenho
        stats = new TextView(this);
        stats.setTextColor(Color.WHITE);
        stats.setTextSize(10.5f);
        stats.setTypeface(Ui.fonteNumero());
        stats.setBackground(Ui.fundo(0xB307090F, Ui.dp(this, 10), Ui.dp(this, 1), 0x553AA8FF));
        int p = Ui.dp(this, 8);
        stats.setPadding(p + 2, p / 2 + 2, p + 2, p / 2 + 2);
        stats.setVisibility(View.GONE);
        FrameLayout.LayoutParams lps = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lps.setMargins(p, p, p, p);
        raiz.addView(stats, lps);

        // Botões discretos: modo do toque, o que transmitir, teclado e pausa
        LinearLayout cantos = Ui.linha(this);
        btPad = botaoCanto("🎮", v -> { padManual = !padVisivel; atualizarPad(true); });
        btToque = botaoCanto(Config.TOQUE_ICONE[cfg.toque], v -> trocarToque());
        TextView btFonte = botaoCanto("🖥", v -> escolherFonte());
        TextView btTeclado = botaoCanto("⌨", v -> alternarTeclado());
        TextView btPausa = botaoCanto("❚❚", v -> menu());
        cantos.addView(btPad, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        for (TextView bt : new TextView[]{btToque, btFonte, btTeclado, btPausa}) {
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
            lb.leftMargin = p;
            cantos.addView(bt, lb);
        }
        FrameLayout.LayoutParams lpp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lpp.setMargins(p, p, p * 2, p);
        raiz.addView(cantos, lpp);

        // Barra de teclas especiais (aparece com o teclado do celular)
        barraTeclas = montarBarraTeclas();
        barraTeclas.setVisibility(View.GONE);
        FrameLayout.LayoutParams lbt = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lbt.topMargin = p;
        raiz.addView(barraTeclas, lbt);

        campo = new CampoTeclado(this, new CampoTeclado.Saida() {
            @Override public void texto(String s) { if (conexao != null) conexao.texto(s); }
            @Override public void apagar() {
                if (conexao == null) return;
                conexao.tecla(Teclas.VK_BACKSPACE, true);
                conexao.tecla(Teclas.VK_BACKSPACE, false);
            }
        });
        raiz.addView(campo, new FrameLayout.LayoutParams(1, 1));

        // Mouse pelo toque e mouse físico
        toqueMouse = new ToqueMouse(tela, new ToqueMouse.Saida() {
            @Override public void mover(float dx, float dy) { if (conexao != null) conexao.mouseMover(dx, dy); }
            @Override public void absoluto(float x, float y) { if (conexao != null) conexao.mouseAbsoluto(x, y); }
            @Override public void botao(int b, boolean v) { if (conexao != null) conexao.mouseBotao(b, v); }
            @Override public void roda(int passos) { if (conexao != null) conexao.mouseRoda(passos); }
            @Override public void toque() { raiz.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); }
        });
        // Toque de verdade do Windows (segunda tela)
        toqueTela = new ToqueTela(tela, dedos -> { if (conexao != null) conexao.toque(dedos); });
        raiz.setFocusable(true);
        raiz.setFocusableInTouchMode(true);
        raiz.setOnCapturedPointerListener((v, e) -> mouseFisico(e));
        campo.setOnCapturedPointerListener((v, e) -> mouseFisico(e));
        if (Build.VERSION.SDK_INT >= 30) {
            raiz.setOnApplyWindowInsetsListener((v, ins) -> {
                boolean aberto = ins.isVisible(WindowInsets.Type.ime());
                if (aberto && tecladoAberto) imeVisto = true;
                if (!aberto && tecladoAberto && imeVisto) fecharTeclado();
                return ins;
            });
        }
        aplicarModoToque();
        setContentView(raiz);
        telaCheia();
        modoDesempenho();
        medirSegundaTela();

        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        int modo = Build.VERSION.SDK_INT >= 29 && cfg.wifiBaixa ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
        wifiLock = wm.createWifiLock(modo, "controle-stream");

        conectar();
        ui.postDelayed(this::atualizarStats, 1000);
    }

    public static final String EXTRA_SEGUNDA_TELA = "segunda_tela";
    private boolean segunda;
    private ToqueTela toqueTela;

    /**
     * O monitor virtual igual à tela do celular: a resolução em que o celular está (pixels reais),
     * todas as taxas de atualização (60/90/120 Hz...), o tamanho físico em mm e o nome do aparelho.
     * O PC monta o monitor com isso (EDID) e a segunda tela anda na taxa máxima. O tamanho das letras
     * é a escala do Windows, não uma resolução menor. Sempre calculado, para dar para trocar para a
     * segunda tela no meio do jogo pelo botão 🖥.
     */
    private void medirSegundaTela() {
        int a, b, hzMax = 60;
        java.util.TreeSet<Integer> taxas = new java.util.TreeSet<>();
        try {
            android.view.Display d = getWindowManager().getDefaultDisplay();
            android.view.Display.Mode[] modos = d.getSupportedModes();
            // a resolução em uso pelo celular (FHD+/QHD+ conforme Configurações → Tela): é o que ele mostra de verdade
            android.view.Display.Mode maior = d.getMode();
            a = maior.getPhysicalWidth();
            b = maior.getPhysicalHeight();
            for (android.view.Display.Mode m : modos) {
                if (m.getPhysicalWidth() != a || m.getPhysicalHeight() != b) continue;
                int r = Math.round(m.getRefreshRate());
                if (r >= 30) taxas.add(r);
            }
            if (taxas.isEmpty()) taxas.add(Math.round(maior.getRefreshRate()));
            hzMax = taxas.last();
        } catch (Exception e) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            a = dm.widthPixels;
            b = dm.heightPixels;
            taxas.add(60);
        }
        int longo = Math.max(a, b), curto = Math.min(a, b);
        boolean emPe = cfg.telaOrient == 1;
        cfg.telaW = Math.max(640, emPe ? curto : longo) & ~7;
        cfg.telaH = Math.max(360, emPe ? longo : curto) & ~7;
        // economia de bateria (Ajustes → tela a 60 Hz) também deixa a segunda tela em 60 Hz
        cfg.telaHz = cfg.hz == 1 ? Math.min(60, hzMax) : hzMax;
        StringBuilder lista = new StringBuilder();
        for (int t : taxas) if (t <= cfg.telaHz) lista.append(lista.length() > 0 ? "," : "").append(t);
        cfg.telaHzLista = lista.length() > 0 ? lista.toString() : String.valueOf(cfg.telaHz);
        // tamanho físico (mm), pela densidade real do painel
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            float mmLongo = Math.max(dm.widthPixels / dm.xdpi, dm.heightPixels / dm.ydpi) * 25.4f;
            float mmCurto = Math.min(dm.widthPixels / dm.xdpi, dm.heightPixels / dm.ydpi) * 25.4f;
            cfg.telaMmW = Math.round(emPe ? mmCurto : mmLongo);
            cfg.telaMmH = Math.round(emPe ? mmLongo : mmCurto);
        } catch (Exception ignored) {
        }
        // nome que aparece no Windows: o nome do aparelho (Configurações → Sobre) ou o modelo
        String nome = null;
        try { nome = android.provider.Settings.Global.getString(getContentResolver(), android.provider.Settings.Global.DEVICE_NAME); }
        catch (Exception ignored) { }
        if (nome == null || nome.trim().isEmpty()) {
            String fab = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
            String mod = Build.MODEL == null ? "" : Build.MODEL;
            nome = mod.toLowerCase(Locale.ROOT).startsWith(fab.toLowerCase(Locale.ROOT)) ? mod : fab + " " + mod;
        }
        cfg.telaNome = nome.trim();
    }

    private void conectar() {
        try {
            conexao = new Conexao(cfg, this);
            receptor = new Receptor(conexao.midia, cfg.congelar);
        } catch (Exception e) {
            aoFechar("Erro de rede: " + e.getMessage());
        }
    }

    /**
     * Fluidez no celular: tela na maior taxa de atualização (90/120/144 Hz diminui a espera
     * pelo próximo quadro) e desempenho estável, sem o celular baixar o clock por esquentar.
     */
    private void modoDesempenho() {
        try {
            android.view.Display d = getWindowManager().getDefaultDisplay();
            android.view.Display.Mode atual = d.getMode(), melhor = atual;
            for (android.view.Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() != atual.getPhysicalWidth() || m.getPhysicalHeight() != atual.getPhysicalHeight()) continue;
                if (cfg.hz == 1) {   // economia: o mais perto de 60 Hz
                    if (Math.abs(m.getRefreshRate() - 60) < Math.abs(melhor.getRefreshRate() - 60) - 0.5f) melhor = m;
                } else if (m.getRefreshRate() > melhor.getRefreshRate() + 0.5f) {
                    melhor = m;
                }
            }
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredDisplayModeId = melhor.getModeId();
            lp.preferredRefreshRate = melhor.getRefreshRate();
            getWindow().setAttributes(lp);
            hzTela = Math.round(melhor.getRefreshRate());
        } catch (Exception ignored) {
        }
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (cfg.sustentado && pm != null && pm.isSustainedPerformanceModeSupported())
                getWindow().setSustainedPerformanceMode(true);
        } catch (Exception ignored) {
        }
    }

    private int hzTela = 60;

    // ------------------------------------------------------------- mouse e teclado
    private TextView botaoCanto(String s, View.OnClickListener l) {
        TextView b = Ui.texto(this, null, s, 14, Ui.TEXTO);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.fundo(0x8007090F, Ui.dp(this, 20), Ui.dp(this, 1), 0x553AA8FF));
        b.setOnClickListener(l);
        return b;
    }

    private void aplicarModoToque() {
        toqueMouse.soltar();
        analogico.soltar();
        if (toqueTela != null) toqueTela.soltar();
        toqueMouse.modo = cfg.toque;
        toqueMouse.sens = cfg.sensMouse;
        analogico.sens = cfg.sensAnalogico;
        raiz.setOnClickListener(null);
        boolean mouse = cfg.toque == Config.TOQUE_TOUCHPAD || cfg.toque == Config.TOQUE_DIRETO;
        if (mouse) ultimoMouse = cfg.toque;
        raiz.setOnTouchListener(mouse ? toqueMouse : cfg.toque == Config.TOQUE_TELA ? toqueTela : null);
        analogico.setVisibility(cfg.toque == Config.TOQUE_ANALOGICO ? View.VISIBLE : View.GONE);
        if (btToque != null) {
            btToque.setText(Config.TOQUE_ICONE[cfg.toque]);
            btToque.setBackground(cfg.toque == Config.TOQUE_DESLIGADO
                    ? Ui.fundo(0x8007090F, Ui.dp(this, 20), Ui.dp(this, 1), 0x55FF5A6A)
                    : Ui.fundo(0x8007090F, Ui.dp(this, 20), Ui.dp(this, 1), 0x553AA8FF));
        }
    }

    private ToqueAnalogico analogico;
    private TextView btToque;
    private Toast avisoToque;

    /**
     * Botão do canto: mouse → analógico → desligado → mouse (lembra se o mouse era touchpad ou direto).
     * Na segunda tela: tela de toque → mouse → desligado → tela de toque.
     */
    private void trocarToque() {
        if (segunda || "virtual".equals(cfg.alvo)) {
            if (cfg.toque == Config.TOQUE_TELA) cfg.toque = ultimoMouse;
            else if (cfg.toque == Config.TOQUE_DESLIGADO) cfg.toque = Config.TOQUE_TELA;
            else cfg.toque = Config.TOQUE_DESLIGADO;
        } else if (cfg.toque == Config.TOQUE_TOUCHPAD || cfg.toque == Config.TOQUE_DIRETO) {
            ultimoMouse = cfg.toque;
            cfg.toque = Config.TOQUE_ANALOGICO;
        } else if (cfg.toque == Config.TOQUE_ANALOGICO) {
            cfg.toque = Config.TOQUE_DESLIGADO;
        } else {
            cfg.toque = ultimoMouse;
        }
        cfg.salvar(this);
        aplicarModoToque();
        if (cfg.toque == Config.TOQUE_ANALOGICO) analogico.mostrarDica();
        if (avisoToque != null) avisoToque.cancel();
        String[] curto = {"toque desligado", "mouse (touchpad)", "mouse (toque direto)", "mouse pelo analógico",
                "tela de toque do Windows"};
        avisoToque = Toast.makeText(this, Config.TOQUE_ICONE[cfg.toque] + "  Toque: " + curto[cfg.toque], Toast.LENGTH_SHORT);
        avisoToque.show();
    }

    private int ultimoMouse = Config.TOQUE_TOUCHPAD;

    // ------------------------------------------------------------- controle virtual na tela
    private ControleTela pad;
    private TextView btPad;
    private boolean padVisivel, fisicoVisto;
    private Boolean padManual;   // escolha do botão 🎮 nesta partida (null = segue o ajuste)

    private final android.hardware.input.InputManager.InputDeviceListener ouvinteControles =
            new android.hardware.input.InputManager.InputDeviceListener() {
                @Override public void onInputDeviceAdded(int id) { padManual = null; atualizarPad(true); }
                @Override public void onInputDeviceRemoved(int id) { fisicoVisto = false; padManual = null; atualizarPad(true); }
                @Override public void onInputDeviceChanged(int id) { atualizarPad(false); }
            };

    /** Tem controle físico (USB ou Bluetooth) ligado ao celular? */
    private boolean temControleFisico() {
        if (fisicoVisto) return true;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual()) continue;
            int s = d.getSources();
            boolean controle = (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
            if (!controle) continue;
            String n = d.getName() == null ? "" : d.getName().toLowerCase(Locale.ROOT);
            if (n.contains("uinput") || n.contains("fingerprint") || n.contains("gpio")) continue;
            return true;
        }
        return false;
    }

    private void atualizarPad(boolean avisar) {
        if (pad == null) return;
        boolean fisico = temControleFisico();
        boolean mostrar = padManual != null ? padManual
                : cfg.padTela == 1 || (cfg.padTela == 0 && !fisico);
        // Segunda tela: o controle da tela só aparece se o usuário pedir (botão 🎮) e se houver controle no PC
        if (segunda && padManual == null) mostrar = false;
        if (segunda && !cfg.telaControle) mostrar = false;
        if (mostrar == padVisivel) return;
        padVisivel = mostrar;
        pad.soltarTudo(true);
        pad.setVisibility(mostrar ? View.VISIBLE : View.GONE);
        btPad.setBackground(mostrar ? Ui.fundo(0x803AA8FF, Ui.dp(this, 20), Ui.dp(this, 1), Ui.ACENTO)
                : Ui.fundo(0x8007090F, Ui.dp(this, 20), Ui.dp(this, 1), 0x553AA8FF));
        if (avisar && !isFinishing()) {
            String msg = padManual != null ? (mostrar ? "🎮 Controle na tela ligado" : "🎮 Controle na tela escondido")
                    : mostrar ? "🎮 Nenhum controle conectado: controle na tela ativado"
                    : "🎮 Controle conectado: escondendo o controle da tela";
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        }
    }

    private int botoesMouseFisico;

    /** Mouse USB/Bluetooth ligado ao celular (capturado: movimento relativo, como no PC). */
    private boolean mouseFisico(MotionEvent e) {
        if (conexao == null) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
            float r = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (r != 0) conexao.mouseRoda(r > 0 ? 1 : -1);
            return true;
        }
        float dx = e.getX(), dy = e.getY();
        for (int i = 0; i < e.getHistorySize(); i++) { dx += e.getHistoricalX(i); dy += e.getHistoricalY(i); }
        if (dx != 0 || dy != 0) conexao.mouseMover(dx, dy);
        int bs = e.getButtonState();
        int[][] mapa = {{MotionEvent.BUTTON_PRIMARY, 0}, {MotionEvent.BUTTON_SECONDARY, 1}, {MotionEvent.BUTTON_TERTIARY, 2}};
        for (int[] m : mapa) {
            boolean agora = (bs & m[0]) != 0, antes = (botoesMouseFisico & m[0]) != 0;
            if (agora != antes) conexao.mouseBotao(m[1], agora);
        }
        botoesMouseFisico = bs;
        return true;
    }

    private void soltarMouseETeclado() {
        toqueMouse.soltar();
        if (analogico != null) analogico.soltar();
        if (pad != null) pad.soltarTudo(true);
        if (raiz.hasPointerCapture()) raiz.releasePointerCapture();
        if (campo.hasPointerCapture()) campo.releasePointerCapture();
        if (conexao != null) {
            for (int b = 0; b < 3; b++) if ((botoesMouseFisico & (1 << b)) != 0) conexao.mouseBotao(b, false);
            if (ctrl) conexao.tecla(Teclas.VK_CTRL, false);
            if (alt) conexao.tecla(Teclas.VK_ALT, false);
        }
        botoesMouseFisico = 0;
        ctrl = alt = false;
        atualizarModificadores();
    }

    private void alternarTeclado() {
        if (tecladoAberto) fecharTeclado();
        else abrirTeclado();
    }

    private boolean imeVisto;

    private void abrirTeclado() {
        tecladoAberto = true;
        imeVisto = false;
        barraTeclas.setVisibility(View.VISIBLE);
        campo.requestFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.showSoftInput(campo, 0);
    }

    private void fecharTeclado() {
        tecladoAberto = false;
        barraTeclas.setVisibility(View.GONE);
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(campo.getWindowToken(), 0);
        if (ctrl || alt) soltarMouseETeclado();
        raiz.requestFocus();
        telaCheia();
    }

    private boolean ctrl, alt;
    private TextView btCtrl, btAlt;

    private LinearLayout montarBarraTeclas() {
        LinearLayout b = Ui.linha(this);
        int p = Ui.dp(this, 6);
        b.setPadding(p, p, p, p);
        b.setBackground(Ui.fundo(0xCC07090F, Ui.dp(this, 14), Ui.dp(this, 1), 0x663AA8FF));
        teclaBarra(b, "ESC", Teclas.VK_ESC);
        teclaBarra(b, "TAB", Teclas.VK_TAB);
        btCtrl = Ui.texto(this, null, "CTRL", 12, Ui.TEXTO);
        estiloTecla(btCtrl, b);
        btCtrl.setOnClickListener(v -> { ctrl = !ctrl; if (conexao != null) conexao.tecla(Teclas.VK_CTRL, ctrl); atualizarModificadores(); });
        btAlt = Ui.texto(this, null, "ALT", 12, Ui.TEXTO);
        estiloTecla(btAlt, b);
        btAlt.setOnClickListener(v -> { alt = !alt; if (conexao != null) conexao.tecla(Teclas.VK_ALT, alt); atualizarModificadores(); });
        teclaBarra(b, "WIN", Teclas.VK_WIN);
        teclaBarra(b, "←", Teclas.VK_ESQ);
        teclaBarra(b, "↑", Teclas.VK_CIMA);
        teclaBarra(b, "↓", Teclas.VK_BAIXO);
        teclaBarra(b, "→", Teclas.VK_DIR);
        teclaBarra(b, "⏎", Teclas.VK_ENTER);
        TextView fechar = Ui.texto(this, null, "✕", 13, Ui.VERMELHO);
        estiloTecla(fechar, b);
        fechar.setOnClickListener(v -> fecharTeclado());
        return b;
    }

    private void estiloTecla(TextView t, LinearLayout pai) {
        t.setTypeface(Ui.fonteTitulo());
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(Ui.dp(this, 40));
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        t.setBackground(Ui.fundo(0xFF0E131E, Ui.dp(this, 10), Ui.dp(this, 1), Ui.BORDA));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.dp(this, 5);
        pai.addView(t, lp);
    }

    /** Tecla que fica apertada enquanto o dedo estiver em cima (bom para as setas). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void teclaBarra(LinearLayout pai, String rotulo, int vk) {
        TextView t = Ui.texto(this, null, rotulo, 12, Ui.TEXTO);
        estiloTecla(t, pai);
        t.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                if (conexao != null) conexao.tecla(vk, true);
                v.setAlpha(0.6f);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                if (conexao != null) conexao.tecla(vk, false);
                v.setAlpha(1f);
            }
            return true;
        });
    }

    private void atualizarModificadores() {
        if (btCtrl == null) return;
        btCtrl.setBackground(ctrl ? Ui.fundo(Ui.ACENTO, Ui.dp(this, 10), 0, 0)
                : Ui.fundo(0xFF0E131E, Ui.dp(this, 10), Ui.dp(this, 1), Ui.BORDA));
        btCtrl.setTextColor(ctrl ? 0xFF05070C : Ui.TEXTO);
        btAlt.setBackground(alt ? Ui.fundo(Ui.ACENTO, Ui.dp(this, 10), 0, 0)
                : Ui.fundo(0xFF0E131E, Ui.dp(this, 10), Ui.dp(this, 1), Ui.BORDA));
        btAlt.setTextColor(alt ? 0xFF05070C : Ui.TEXTO);
    }

    private void mostrarCarregando(String titulo, String texto, boolean girando) {
        tituloCarregando.setText(titulo);
        status.setText(texto);
        roda.setVisibility(girando ? View.VISIBLE : View.GONE);
        carregando.setVisibility(View.VISIBLE);
    }

    private void telaCheia() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) telaCheia();
    }

    @Override
    protected void onResume() {
        super.onResume();
        wifiLock.acquire();
        android.hardware.input.InputManager im = (android.hardware.input.InputManager) getSystemService(INPUT_SERVICE);
        im.registerInputDeviceListener(ouvinteControles, ui);
        atualizarPad(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (wifiLock.isHeld()) wifiLock.release();
        ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(ouvinteControles);
        if (pad != null) pad.soltarTudo(false);
        gp.soltarTudo();
        if (conexao != null) conexao.atualizarControle(gp.calcular());
        soltarMouseETeclado();
        pararVibracao();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        if (conexao != null) conexao.fechar();
        if (receptor != null) receptor.parar();
        liberarMidia();
    }

    private void liberarMidia() {
        if (decod != null) { decod.liberar(); decod = null; }
        if (som != null) { som.liberar(); som = null; }
        if (receptor != null) { receptor.definirDecodificador(null); receptor.definirSom(null); }
    }

    // ------------------------------------------------------------- vídeo
    @Override public void surfaceCreated(SurfaceHolder h) { superficiePronta = true; iniciarMidia(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) {
        superficiePronta = false;
        if (decod != null) { receptor.definirDecodificador(null); decod.liberar(); decod = null; }
    }

    private void iniciarMidia() {
        if (formato == null || receptor == null) return;
        if (!formato.optBoolean("video", true)) return;
        int w = formato.optInt("w"), h = formato.optInt("h");
        ajustarProporcao(w, h);
        if (superficiePronta && decod == null) {
            decod = new Decodificador(tela.getHolder().getSurface(), formato.optString("codec", "h264"), w, h,
                    cfg.ritmo, cfg.decod);
            receptor.definirDecodificador(decod);
            // avisa o Android do ritmo do vídeo (120 quadros/s na segunda tela de 120 Hz): sem isso,
            // celulares com taxa adaptativa podem baixar a tela para 60 Hz ao ver um vídeo
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    tela.getHolder().getSurface().setFrameRate(Math.max(30, formato.optInt("fps", 60)),
                            android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
                } catch (Exception ignored) {
                }
            }
        }
        if (cfg.som != Config.SOM_PC && som == null) {
            try {
                som = new Som(cfg.somBuffer == 1);
                receptor.definirSom(som);
            } catch (Exception ignored) {
            }
        }
    }

    private void ajustarProporcao(int w, int h) {
        raiz.post(() -> {
            int rw = raiz.getWidth(), rh = raiz.getHeight();
            if (rw == 0 || rh == 0 || w == 0 || h == 0) return;
            int lw, lh;
            // Segunda tela: sempre a imagem inteira (cortar a borda esconderia parte do monitor)
            int escala = "virtual".equals(cfg.alvo) ? 0 : cfg.escala;
            if (escala == 2) {                // Esticar: ocupa a tela toda, deforma um pouco
                lw = rw;
                lh = rh;
            } else {                          // Ajustar (barras pretas) ou Preencher (corta as bordas)
                float esc = escala == 1 ? Math.max(rw / (float) w, rh / (float) h)
                        : Math.min(rw / (float) w, rh / (float) h);
                lw = Math.round(w * esc);
                lh = Math.round(h * esc);
            }
            tela.setLayoutParams(new FrameLayout.LayoutParams(lw, lh, Gravity.CENTER));
        });
    }

    // ------------------------------------------------------------- mensagens do PC
    @Override
    public void aoMensagem(JSONObject m) {
        switch (m.optString("t")) {
            case "ok":
                mostrarCarregando("CONECTADO", m.optString("nome", "PC") + ("virtual".equals(cfg.alvo)
                        ? " · o Windows está montando a segunda tela…" : " · iniciando a transmissão…"), true);
                break;
            case "janelas":
                mostrarFontes(m);
                break;
            case "formato":
                formato = m;
                alvoNome = m.optString("alvo", "Tela inteira");
                if ("virtual".equals(cfg.alvo) && !m.optBoolean("segunda_tela")) {
                    cfg.alvo = "tela";   // o PC não conseguiu ligar a segunda tela (o aviso já explica)
                    if (cfg.toque == Config.TOQUE_TELA) { cfg.toque = Config.TOQUE_DIRETO; aplicarModoToque(); }
                }
                liberarMidia();
                receptor.reiniciar();
                if (m.optBoolean("video", true)) {
                    carregando.setVisibility(View.GONE);
                    stats.setVisibility(cfg.stats ? View.VISIBLE : View.GONE);
                    iniciarMidia();
                    if (!dicaMostrada && cfg.toque != Config.TOQUE_DESLIGADO) {
                        dicaMostrada = true;
                        String[] dicas = {"", "🖱 Touchpad: arraste para mover o mouse · toque = clique · 2 dedos = clique direito/rolar",
                                "👆 Toque direto: o mouse vai onde você tocar",
                                "🕹 Analógico: encoste e arraste para mover o mouse · toque = clique · 2 dedos = clique direito",
                                "✋ Segunda tela: toque como num tablet · arraste para rolar · pinça para zoom · segure = clique direito"};
                        Toast.makeText(this, dicas[cfg.toque] + "\nTroque no botão " + Config.TOQUE_ICONE[cfg.toque] + " do canto.",
                                Toast.LENGTH_LONG).show();
                    }
                } else {
                    mostrarCarregando("🎮  MODO SÓ CONTROLE", "Jogue olhando para o monitor do PC.\nMenu: botão ❚❚ ou Voltar.", false);
                }
                break;
            case "vib":
                vibrar(Math.max(m.optInt("g"), m.optInt("p")));
                break;
            case "stats":
                fpsPc = m.optInt("fps");
                kbpsPc = m.optInt("kbps");
                metodoPc = m.optString("metodo", "");
                break;
            case "pong":
                rttUs = System.nanoTime() / 1000 - m.optLong("ts");
                break;
            case "erro":
            case "aviso":
                if (carregando.getVisibility() == View.VISIBLE) status.setText(m.optString("msg"));
                else Toast.makeText(this, m.optString("msg"), Toast.LENGTH_LONG).show();
                break;
        }
    }

    @Override
    public void aoFechar(String motivo) {
        if (isFinishing()) return;
        LinearLayout c = cartao("DESCONECTADO", motivo);
        Ui.botaoPrincipal(this, c, "↻  Tentar de novo", v -> recreate());
        Ui.botao(this, c, "Voltar ao menu", v -> finish());
        sobrepor(c, false);
    }

    // ------------------------------------------------------------- controle
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (gp.tecla(e)) {
            controleFisicoUsado();
            if (conexao != null) conexao.atualizarControle(gp.calcular());
            return true;
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (sobreposicao != null) fecharSobreposicao();
                else if (tecladoAberto) fecharTeclado();
                else menu();
            }
            return true;
        }
        if (sobreposicao == null && conexao != null && teclaParaPc(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    /** Apertou algo num controle físico: se o controle da tela estava aparecendo sozinho, some. */
    private void controleFisicoUsado() {
        if (!fisicoVisto) {
            fisicoVisto = true;
            if (padManual == null) atualizarPad(true);
        }
    }

    /** Teclado físico (USB/Bluetooth) ou teclas especiais do teclado do celular vão para o PC. */
    private boolean teclaParaPc(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE
                || k == KeyEvent.KEYCODE_POWER || k == KeyEvent.KEYCODE_HOME) return false;
        InputDevice d = e.getDevice();
        boolean fisico = d != null && !d.isVirtual() && e.isFromSource(InputDevice.SOURCE_KEYBOARD)
                && d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
        if (!fisico && !tecladoAberto) return false;
        int vk = Teclas.vk(k);
        if (vk == 0) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) conexao.tecla(vk, true);
        else if (e.getAction() == KeyEvent.ACTION_UP) conexao.tecla(vk, false);
        return true;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (gp.movimento(e)) {
            controleFisicoUsado();
            if (conexao != null) conexao.atualizarControle(gp.calcular());
            return true;
        }
        if (capturarMouse(e)) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (capturarMouse(e)) return true;
        return super.dispatchTouchEvent(e);
    }

    /** Ao mexer um mouse físico, prende o ponteiro no app: o movimento vai inteiro para o PC. */
    private boolean capturarMouse(MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE) || sobreposicao != null || conexao == null) return false;
        if (formato == null || raiz.hasPointerCapture()) return false;
        View alvo = tecladoAberto ? campo : raiz;
        alvo.requestFocus();
        alvo.requestPointerCapture();
        return true;
    }

    private Vibrator vibradorControle() {
        InputDevice d = InputDevice.getDevice(gp.ultimoDispositivo);
        if (d == null) return null;
        Vibrator v;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = d.getVibratorManager();
            int[] ids = vm.getVibratorIds();
            v = ids.length > 0 ? vm.getVibrator(ids[0]) : null;
        } else {
            v = d.getVibrator();
        }
        return v != null && v.hasVibrator() ? v : null;
    }

    private Vibrator vibradorAtual() {
        Vibrator v = vibradorControle();
        if (v == null) v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        return v;
    }

    private void vibrar(int forca) {
        if (!cfg.vibrar) return;
        Vibrator v = vibradorAtual();
        if (v == null || !v.hasVibrator()) return;
        if (forca <= 0) { v.cancel(); return; }
        int amp = Math.max(1, Math.min(255, forca));
        v.vibrate(VibrationEffect.createOneShot(3000, v.hasAmplitudeControl() ? amp : VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private void pararVibracao() {
        Vibrator v = vibradorAtual();
        if (v != null) v.cancel();
    }

    // ------------------------------------------------------------- HUD
    private void atualizarStats() {
        ui.postDelayed(this::atualizarStats, 1000);
        if (receptor == null) return;
        int pk = receptor.pacotes, perd = receptor.perdidos, rec = receptor.recuperados;
        int qd = receptor.quadros, qp = receptor.quadrosPerdidos, by = receptor.bytes;
        receptor.pacotes = 0; receptor.perdidos = 0; receptor.recuperados = 0;
        receptor.quadros = 0; receptor.quadrosPerdidos = 0; receptor.bytes = 0;
        int exib = 0;
        String lat = "-";
        if (decod != null) {
            exib = decod.exibidos;
            decod.exibidos = 0;
            if (decod.nLatencia > 0) lat = String.format(Locale.US, "%.1f", decod.somaLatenciaUs / 1000.0 / decod.nLatencia);
            decod.somaLatenciaUs = 0;
            decod.nLatencia = 0;
        }
        if (!cfg.stats || formato == null || !formato.optBoolean("video", true)) return;
        float perda = pk + perd > 0 ? 100f * perd / (pk + perd) : 0;
        String res = formato.optInt("w") + "x" + formato.optInt("h") + " " + formato.optString("codec").toUpperCase(Locale.US);
        String ping = rttUs >= 0 ? String.format(Locale.US, "%.0f", rttUs / 1000.0) : "-";
        if (cfg.hudCompacto) {
            stats.setText(String.format(Locale.US, "FPS %d · PING %s ms · %.0f Mbps%s", exib, ping, by * 8 / 1_000_000f,
                    perda > 2 ? String.format(Locale.US, " · PERDA %.0f%%", perda) : ""));
            stats.setTextColor(perda > 2 ? Ui.AMARELO : Color.WHITE);
            return;
        }
        stats.setText(String.format(Locale.US,
                "%s   FPS %d/%d   %.1f Mbps\nPERDA %.1f%%  FEC +%d  QUADROS -%d\nPING %s ms   DECOD %s ms   PC %d fps   TELA %d Hz",
                res, exib, qd, by * 8 / 1_000_000f,
                perda, rec, qp, rttUs >= 0 ? String.format(Locale.US, "%.1f", rttUs / 1000.0) : "-", lat, fpsPc, hzTela));
        stats.setTextColor(perda > 2 ? Ui.AMARELO : Color.WHITE);
    }

    // ------------------------------------------------------------- menus sobrepostos
    private LinearLayout cartao(String titulo, String sub) {
        LinearLayout c = Ui.coluna(this);
        int p = Ui.dp(this, 22);
        c.setPadding(p, p, p, p);
        c.setBackground(new Ui.Chanfro(Ui.dp(this, 20), 0xF50E131E, 0xF50E131E, Ui.dp(this, 1), Ui.BORDA, true));
        c.setElevation(Ui.dp(this, 16));
        TextView t = Ui.texto(this, c, titulo, 26, Ui.TEXTO);
        t.setTypeface(Ui.fonteTitulo());
        t.setLetterSpacing(0.02f);
        if (sub != null) {
            TextView s = Ui.texto(this, c, sub, 13, Ui.APAGADO);
            s.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        }
        return c;
    }

    private void sobrepor(View conteudo, boolean fecharAoTocarFora) {
        fecharSobreposicao();
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xB3000000);
        f.setClickable(true);
        if (fecharAoTocarFora) f.setOnClickListener(v -> fecharSobreposicao());
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        sv.addView(conteudo);
        conteudo.setClickable(true);
        int larg = Math.min(Ui.dp(this, 460), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(larg, -2, Gravity.CENTER);
        int m = Ui.dp(this, 16);
        lp.setMargins(m, m, m, m);
        f.addView(sv, lp);
        raiz.addView(f, new FrameLayout.LayoutParams(-1, -1));
        sobreposicao = f;
    }

    private void fecharSobreposicao() {
        esperandoFontes = false;
        if (sobreposicao != null) {
            raiz.removeView(sobreposicao);
            sobreposicao = null;
            telaCheia();
        }
    }

    private void menu() {
        if (sobreposicao != null) return;
        soltarMouseETeclado();
        if (tecladoAberto) fecharTeclado();
        LinearLayout c = cartao("PAUSA", Config.resumo(cfg));
        Ui.botaoPrincipal(this, c, "▶  Continuar", v -> fecharSobreposicao());
        Ui.botao(this, c, "⛶  Tela: " + Config.ESCALA_TXT[cfg.escala] + "  (tocar p/ trocar)", v -> {
            cfg.escala = (cfg.escala + 1) % Config.ESCALA_TXT.length;
            cfg.salvar(this);
            ((TextView) v).setText("⛶  Tela: " + Config.ESCALA_TXT[cfg.escala] + "  (tocar p/ trocar)");
            if (formato != null) ajustarProporcao(formato.optInt("w"), formato.optInt("h"));
        });
        Ui.botao(this, c, "🖱  Toque: " + Config.TOQUE_TXT[cfg.toque] + "  (tocar p/ trocar)", v -> {
            cfg.toque = (cfg.toque + 1) % Config.TOQUE_TXT.length;
            cfg.salvar(this);
            ((TextView) v).setText("🖱  Toque: " + Config.TOQUE_TXT[cfg.toque] + "  (tocar p/ trocar)");
            aplicarModoToque();
        });
        Ui.botao(this, c, "🎮  Controle na tela: " + Config.PAD_TXT[cfg.padTela] + "  (tocar p/ trocar)", v -> {
            cfg.padTela = (cfg.padTela + 1) % Config.PAD_TXT.length;
            cfg.salvar(this);
            padManual = null;
            ((TextView) v).setText("🎮  Controle na tela: " + Config.PAD_TXT[cfg.padTela] + "  (tocar p/ trocar)");
            atualizarPad(false);
        });
        Ui.botao(this, c, "🖥  O que transmitir: " + alvoNome, v -> escolherFonte());
        if ("virtual".equals(cfg.alvo)) {
            Ui.botao(this, c, "📱  Segunda tela fica: " + Config.TELA_POS_TXT[cfg.telaPos] + " do monitor  (tocar p/ trocar)", v -> {
                cfg.telaPos = (cfg.telaPos + 1) % Config.TELA_POS_TXT.length;
                cfg.salvar(this);
                fecharSobreposicao();
                if (conexao != null) conexao.novaQualidade(cfg);
                mostrarCarregando("MUDANDO A POSIÇÃO", Config.TELA_POS_TXT[cfg.telaPos] + " do monitor principal", true);
            });
        }
        Ui.botao(this, c, "⌨  Teclado do celular", v -> { fecharSobreposicao(); abrirTeclado(); });
        Ui.botao(this, c, "⚙  Qualidade da imagem", v -> qualidade());
        Ui.botao(this, c, cfg.stats ? "📊  Esconder HUD" : "📊  Mostrar HUD", v -> {
            cfg.stats = !cfg.stats;
            cfg.salvar(this);
            stats.setVisibility(cfg.stats && carregando.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
            fecharSobreposicao();
        });
        TextView sair = Ui.botao(this, c, "✕  Sair do jogo", v -> finish());
        sair.setTextColor(Ui.VERMELHO);
        sair.setBackground(Ui.fundo(0x14FF5A6A, Ui.dp(this, 14), Ui.dp(this, 1), 0x66FF5A6A));
        sobrepor(c, true);
    }

    // ------------------------------------------------------------- o que transmitir
    private void escolherFonte() {
        if (conexao == null) return;
        soltarMouseETeclado();
        if (tecladoAberto) fecharTeclado();
        LinearLayout c = cartao("O QUE TRANSMITIR", "Buscando monitores e aplicativos abertos no PC…");
        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACENTO));
        c.addView(pb, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        sobrepor(c, true);
        esperandoFontes = true;
        conexao.pedirJanelas();
    }

    private void mostrarFontes(JSONObject m) {
        if (!esperandoFontes) return;
        esperandoFontes = false;
        String atual = m.optString("atual", cfg.alvo);
        LinearLayout c = cartao("O QUE TRANSMITIR", "Tela inteira (livre) ou só um aplicativo do PC.");

        if (m.optBoolean("segunda_tela")) {
            Ui.rotulo(this, c, "SEGUNDA TELA");
            itemFonte(c, "📱", "Este celular vira um monitor", "O Windows ganha mais uma tela, com toque · "
                    + cfg.telaW + "×" + cfg.telaH, "virtual", atual.equals("virtual"));
        }

        Ui.rotulo(this, c, "TELA INTEIRA");
        org.json.JSONArray mons = m.optJSONArray("monitores");
        int nMons = mons == null ? 0 : mons.length();
        if (nMons <= 1) {
            itemFonte(c, "🖥", "Tela inteira", "Tudo o que aparece no monitor", "tela",
                    atual.equals("tela") || atual.equals("monitor:0"));
        } else {
            for (int i = 0; i < nMons; i++) {
                JSONObject mo = mons.optJSONObject(i);
                String id = mo.optString("id");
                boolean sel = id.equals(atual) || (i == 0 && atual.equals("tela"));
                itemFonte(c, "🖥", mo.optString("nome"), mo.optInt("w") + "×" + mo.optInt("h"),
                        i == 0 ? "tela" : id, sel);
            }
        }

        Ui.rotulo(this, c, "APLICATIVO ESPECÍFICO");
        org.json.JSONArray jans = m.optJSONArray("janelas");
        if (jans == null || jans.length() == 0) {
            Ui.texto(this, c, "Nenhum aplicativo aberto encontrado.", 13, Ui.APAGADO);
        } else {
            for (int i = 0; i < jans.length(); i++) {
                JSONObject j = jans.optJSONObject(i);
                String app = j.optString("app");
                String sub = j.optString("titulo") + (j.optBoolean("minimizada") ? "  ·  minimizado (vai abrir)"
                        : "  ·  " + j.optInt("w") + "×" + j.optInt("h"));
                itemFonte(c, "▣", app.isEmpty() ? j.optString("titulo") : app, sub, j.optString("id"),
                        j.optString("id").equals(atual));
            }
        }
        TextView dica = Ui.texto(this, c, "Com um aplicativo escolhido, o PC traz a janela para a frente e transmite só ela. "
                + "Se a janela mudar de lugar ou tamanho, a imagem se ajusta sozinha.", 12, Ui.APAGADO);
        dica.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        Ui.botao(this, c, "↻  Atualizar lista", v -> escolherFonte());
        sobrepor(c, true);
    }

    private void itemFonte(LinearLayout pai, String icone, String titulo, String sub, String id, boolean sel) {
        LinearLayout item = Ui.linha(this);
        item.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 12);
        item.setPadding(p, p, p, p);
        item.setBackground(Ui.fundo(sel ? 0x223AA8FF : 0xFF0E131E, Ui.dp(this, 14), Ui.dp(this, sel ? 2 : 1),
                sel ? Ui.ACENTO : Ui.BORDA));
        TextView ic = Ui.texto(this, null, icone, 20, sel ? Ui.ACENTO : Ui.TEXTO);
        ic.setPadding(0, 0, p, 0);
        item.addView(ic);
        LinearLayout txt = Ui.coluna(this);
        TextView t = Ui.texto(this, txt, titulo, 15, Ui.TEXTO);
        t.setTypeface(Ui.fonteTitulo());
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView s = Ui.texto(this, txt, sub, 11.5f, Ui.APAGADO);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        item.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        if (sel) item.addView(Ui.texto(this, null, "✓", 18, Ui.ACENTO));
        item.setOnClickListener(v -> {
            boolean eraVirtual = "virtual".equals(cfg.alvo);
            cfg.alvo = id;
            // Entrou na segunda tela: toque de verdade do Windows; saiu: volta o mouse
            if (id.equals("virtual") && !eraVirtual) { cfg.toque = Config.TOQUE_TELA; aplicarModoToque(); }
            else if (!id.equals("virtual") && eraVirtual && cfg.toque == Config.TOQUE_TELA) { cfg.toque = ultimoMouse; aplicarModoToque(); }
            fecharSobreposicao();
            if (conexao != null) conexao.novaQualidade(cfg);
            mostrarCarregando("TROCANDO", titulo, true);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 6);
        pai.addView(item, lp);
    }

    /** Muda a qualidade sem sair do jogo (o PC reinicia o vídeo em ~1 s). */
    private void qualidade() {
        final Config n = Config.carregar(this);
        n.copiarSessao(cfg);
        LinearLayout c = cartao("QUALIDADE", "Aplica na hora, sem sair do jogo.");
        Ui.opcoes(this, c, "Resolução", Config.ALTURAS_TXT, Config.indice(Config.ALTURAS, n.altura), i -> n.altura = Config.ALTURAS[i]);
        String[] fpsTxt = new String[Config.FPS.length];
        for (int i = 0; i < fpsTxt.length; i++) fpsTxt[i] = Config.FPS[i] + " FPS";
        Ui.opcoes(this, c, "Quadros por segundo", fpsTxt, Config.indice(Config.FPS, n.fps), i -> n.fps = Config.FPS[i]);
        Ui.deslizante(this, c, "Taxa de bits", 2, 150, 1, n.kbps / 1000f, v -> Math.round(v) + " Mbps", v -> n.kbps = Math.round(v) * 1000);
        Ui.opcoes(this, c, "Codec", new String[]{"H.264", "H.265 / HEVC"}, Config.indice(Config.CODECS, n.codec), i -> n.codec = Config.CODECS[i]);
        Ui.opcoes(this, c, "Onde o som sai", Config.SOM_TXT, n.som, i -> n.som = i);
        Ui.opcoes(this, c, "Proteção contra perda (FEC)", Config.FEC_TXT, Config.indice(Config.FEC, n.fec), i -> n.fec = Config.FEC[i]);
        Ui.opcoes(this, c, "Quadro-chave a cada", new String[]{"0,5 s", "1 s", "2 s"}, Config.indice(Config.GOP, n.gop), i -> n.gop = Config.GOP[i]);
        Ui.opcoes(this, c, "Ritmo dos quadros", Config.RITMO_TXT, n.ritmo, i -> n.ritmo = i);
        Ui.opcoes(this, c, "Codificador do PC", Config.PRIORIDADE_TXT, n.prioridade, i -> n.prioridade = i);
        LinearLayout acoes = Ui.linha(this);
        acoes.setPadding(0, Ui.dp(this, 14), 0, 0);
        TextView cancelar = Ui.botao(this, null, "Cancelar", v -> fecharSobreposicao());
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1);
        l1.rightMargin = Ui.dp(this, 10);
        acoes.addView(cancelar, l1);
        TextView aplicar = Ui.botaoPrincipal(this, null, "Aplicar", v -> {
            n.salvar(this);
            cfg = n;
            if (conexao != null) conexao.novaQualidade(n);
            fecharSobreposicao();
            if (n.video) mostrarCarregando("APLICANDO", Config.resumo(n), true);
        });
        aplicar.setTextSize(16);
        acoes.addView(aplicar, new LinearLayout.LayoutParams(0, -2, 1.4f));
        c.addView(acoes);
        sobrepor(c, true);
    }
}
