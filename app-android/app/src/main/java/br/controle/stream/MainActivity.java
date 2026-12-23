package br.controle.stream;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.wifi.WifiManager;

import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Tela inicial estilo launcher: PC, modo de jogo, ajustes e botão JOGAR. */
public class MainActivity extends Activity {
    private Config cfg;
    private EditText campoHost, campoCodigo;
    private Ui.Chips chAltura, chFps, chCodec, chFec, chGop, chRitmo, chPrioridade, chRc;
    private SeekBar sbKbps;
    private Switch swCongelar;
    private final List<LinearLayout> blocos = new ArrayList<>();
    private TextView resumo, dicaSom;
    private LinearLayout avancado;
    private TextView setaAvancado;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.iniciar(this);
        getWindow().setStatusBarColor(Ui.FUNDO);
        getWindow().setNavigationBarColor(Ui.FUNDO);
        cfg = Config.carregar(this);
        montar();
        tratarLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        tratarLink(intent);
    }

    // ------------------------------------------------------------- QR code
    private void lerQr() {
        GmsBarcodeScannerOptions op = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build();
        GmsBarcodeScanning.getClient(this, op).startScan()
                .addOnSuccessListener(b -> {
                    if (!aplicarQr(b.getRawValue()))
                        Toast.makeText(this, "Esse QR não é do Controle Stream. Use o \"QR do app\" do painel do PC.", Toast.LENGTH_LONG).show();
                })
                .addOnFailureListener(e -> new AlertDialog.Builder(this)
                        .setTitle("Leitor de QR indisponível")
                        .setMessage("Este celular não conseguiu abrir o leitor do Google. Abra a câmera do celular e aponte para o \"QR do app\" no painel do PC: o Controle Stream abre já configurado.")
                        .setPositiveButton("OK", null).show());
    }

    private void tratarLink(Intent i) {
        if (i != null && i.getData() != null && aplicarQr(i.getData().toString()))
            i.setData(null);
    }

    /** Aceita o QR do app (controlestream://conectar?h=IP&c=CÓDIGO) ou o link do navegador (…/?c=CÓDIGO). */
    private boolean aplicarQr(String texto) {
        if (texto == null) return false;
        Uri u = Uri.parse(texto.trim());
        String host, codigo;
        if ("controlestream".equals(u.getScheme())) {
            host = u.getQueryParameter("h");
            codigo = u.getQueryParameter("c");
        } else if (("https".equals(u.getScheme()) || "http".equals(u.getScheme())) && u.getQueryParameter("c") != null) {
            host = u.getHost();
            codigo = u.getQueryParameter("c");
        } else {
            return false;
        }
        if (host == null || host.isEmpty() || codigo == null || codigo.isEmpty()) return false;
        campoHost.setText(host);
        campoCodigo.setText(codigo);
        salvar();
        Toast.makeText(this, "✔ PC configurado: " + host + ". Toque em JOGAR!", Toast.LENGTH_LONG).show();
        return true;
    }

    private void montar() {
        FrameLayout tela = new FrameLayout(this);
        Ui.preencherTela(tela);

        ScrollView rolagem = new ScrollView(this);
        rolagem.setFillViewport(true);
        LinearLayout raiz = Ui.coluna(this);
        int p = Ui.dp(this, 18);
        raiz.setPadding(p, p, p, Ui.dp(this, 150));
        rolagem.addView(raiz);
        tela.addView(rolagem, new FrameLayout.LayoutParams(-1, -1));

        cabecalho(raiz);

        // --- PC
        LinearLayout pc = Ui.cartao(this, raiz, "PC");
        campoHost = Ui.campo(this, pc, "IP do PC", cfg.host, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        campoHost.setHint("IP do PC (ex.: 192.168.1.10)");
        TextView qr = Ui.botaoPrincipal(this, null, "▦  Ler QR code do PC", v -> lerQr());
        qr.setTextSize(16);
        qr.setMinHeight(Ui.dp(this, 52));
        LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(-1, -2);
        lq.topMargin = Ui.dp(this, 12);
        pc.addView(qr, lq);
        Ui.botao(this, pc, "⌕  Procurar PC na rede", v -> procurar());
        campoCodigo = Ui.campo(this, pc, "Código de acesso (aparece no PC)", cfg.codigo, 0);
        campoCodigo.setHint("XXXXXXXX");

        // --- O que fazer
        Ui.secao(this, raiz, "Usar o celular como");
        Ui.botaoAcao(this, raiz, "▶", "Tela + controle para jogar", "A tela e o som do PC no celular, com o controle de Xbox",
                Ui.ACENTO, true, v -> conectar());
        Ui.botaoAcao(this, raiz, "📱", "Segunda tela do PC", "O Windows ganha mais um monitor: o celular, com toque",
                Ui.ACENTO2, false, v -> segundaTela());
        Ui.botaoAcao(this, raiz, "🎮", "Configurar e calibrar o controle", "Teste ao vivo, zona morta, botões",
                Ui.APAGADO, false, v -> startActivity(new Intent(this, ControleActivity.class)));

        // --- Segunda tela
        LinearLayout st = Ui.cartao(this, raiz, "Segunda tela");
        Ui.texto(this, st, "O PC passa a ver o celular como um monitor de verdade (aparece em Configurações → Tela). "
                + "Arraste janelas para ele e use com o dedo, como num tablet. Some sozinho quando você sai.",
                12.5f, Ui.APAGADO).setPadding(0, Ui.dp(this, 6), 0, 0);
        Ui.opcoes(this, st, "Posição ao lado do monitor", Config.TELA_POS_TXT, cfg.telaPos, i -> { cfg.telaPos = i; salvar(); });
        Ui.opcoes(this, st, "Celular", Config.TELA_ORIENT_TXT, cfg.telaOrient, i -> { cfg.telaOrient = i; salvar(); });
        TextView dicaNit = Ui.texto(this, null, Config.TELA_NITIDEZ_DICA[cfg.telaNitidez], 12, Ui.APAGADO);
        Ui.opcoes(this, st, "Tamanho das letras", Config.TELA_NITIDEZ_TXT, cfg.telaNitidez,
                i -> { cfg.telaNitidez = i; salvar(); dicaNit.setText(Config.TELA_NITIDEZ_DICA[i]); });
        st.addView(dicaNit);
        int[] toquesTela = {Config.TOQUE_TELA, Config.TOQUE_DIRETO, Config.TOQUE_TOUCHPAD};
        int selToque = 0;
        for (int i = 0; i < toquesTela.length; i++) if (toquesTela[i] == cfg.telaToque) selToque = i;
        Ui.opcoes(this, st, "Tocar na tela", new String[]{"Tela de toque", "Mouse onde toca", "Touchpad"}, selToque,
                i -> { cfg.telaToque = toquesTela[i]; salvar(); });
        Ui.opcoes(this, st, "Som", Config.SOM_TXT, cfg.telaSom, i -> { cfg.telaSom = i; salvar(); });
        Ui.chave(this, st, "Também criar o controle de Xbox no PC", cfg.telaControle, v -> { cfg.telaControle = v; salvar(); });

        // --- Modo de jogo
        Ui.secao(this, raiz, "Modo de jogo");
        LinearLayout g1 = Ui.linha(this), g2 = Ui.linha(this);
        raiz.addView(g1);
        raiz.addView(g2);
        for (int i = 0; i < Config.PRESETS.length; i++) {
            LinearLayout bloco = blocoPreset(i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            int m = Ui.dp(this, 5);
            lp.setMargins(i % 2 == 0 ? 0 : m, m, i % 2 == 0 ? m : 0, m);
            (i < 2 ? g1 : g2).addView(bloco, lp);
            blocos.add(bloco);
        }
        resumo = Ui.texto(this, raiz, "", 12, Ui.APAGADO);
        resumo.setGravity(Gravity.CENTER);
        resumo.setPadding(0, Ui.dp(this, 4), 0, 0);

        // --- Som
        LinearLayout som = Ui.cartao(this, raiz, "Som do jogo");
        Ui.opcoes(this, som, "Onde o som sai", Config.SOM_TXT, cfg.som, i -> { cfg.som = i; salvar(); atualizarDicaSom(); });
        dicaSom = Ui.texto(this, som, "", 12, Ui.APAGADO);
        dicaSom.setPadding(0, Ui.dp(this, 8), 0, 0);
        atualizarDicaSom();

        // --- Tela, mouse e teclado
        LinearLayout tm = Ui.cartao(this, raiz, "Tela, mouse e teclado");
        TextView dicaEscala = Ui.texto(this, null, Config.ESCALA_DICA[cfg.escala], 12, Ui.APAGADO);
        Ui.opcoes(this, tm, "Tamanho da imagem", Config.ESCALA_TXT, cfg.escala,
                i -> { cfg.escala = i; salvar(); dicaEscala.setText(Config.ESCALA_DICA[i]); });
        tm.addView(dicaEscala);
        TextView dicaToque = Ui.texto(this, null, Config.TOQUE_DICA[cfg.toque], 12, Ui.APAGADO);
        Ui.opcoes(this, tm, "Tocar na tela vira", Config.TOQUE_TXT, cfg.toque,
                i -> { cfg.toque = i; salvar(); dicaToque.setText(Config.TOQUE_DICA[i]); });
        tm.addView(dicaToque);
        Ui.deslizante(this, tm, "Velocidade do mouse (touchpad)", 0.5f, 4f, 0.1f, cfg.sensMouse,
                v -> String.format(java.util.Locale.US, "%.1fx", v), v -> { cfg.sensMouse = v; salvar(); });
        Ui.deslizante(this, tm, "Velocidade do mouse (analógico)", 0.5f, 2.5f, 0.1f, cfg.sensAnalogico,
                v -> String.format(java.util.Locale.US, "%.1fx", v), v -> { cfg.sensAnalogico = v; salvar(); });
        Ui.texto(this, tm, "No jogo, o botão do canto (🖱 / 🕹 / ⊘) troca na hora: mouse → mouse pelo analógico → desligado.",
                12, Ui.APAGADO).setPadding(0, Ui.dp(this, 8), 0, 0);
        Ui.texto(this, tm, "Teclado: no jogo, toque em ⌨ para abrir o teclado do celular. Mouse e teclado físicos (USB ou Bluetooth) ligados ao celular também funcionam.",
                12, Ui.APAGADO).setPadding(0, Ui.dp(this, 10), 0, 0);

        // --- Controle virtual na tela
        LinearLayout ct = Ui.cartao(this, raiz, "Controle na tela");
        TextView dicaPad = Ui.texto(this, null, Config.PAD_DICA[cfg.padTela], 12, Ui.APAGADO);
        Ui.opcoes(this, ct, "Mostrar o controle virtual", Config.PAD_TXT, cfg.padTela,
                i -> { cfg.padTela = i; salvar(); dicaPad.setText(Config.PAD_DICA[i]); });
        ct.addView(dicaPad);
        Ui.deslizante(this, ct, "Tamanho dos botões", 0.7f, 1.4f, 0.05f, cfg.padTamanho,
                v -> Math.round(v * 100) + "%", v -> { cfg.padTamanho = v; salvar(); });
        Ui.deslizante(this, ct, "Opacidade", 0.25f, 1f, 0.05f, cfg.padOpacidade,
                v -> Math.round(v * 100) + "%", v -> { cfg.padOpacidade = v; salvar(); });
        Ui.texto(this, ct, "No jogo, o botão 🎮 do canto mostra ou esconde o controle na hora.",
                12, Ui.APAGADO).setPadding(0, Ui.dp(this, 8), 0, 0);

        // --- Avançado (recolhível)
        setaAvancado = Ui.secao(this, raiz, "Ajustes avançados  ▸");
        setaAvancado.setOnClickListener(v -> alternarAvancado());
        avancado = Ui.coluna(this);
        avancado.setVisibility(View.GONE);
        raiz.addView(avancado);

        LinearLayout dicas = Ui.cartao(this, avancado, null);
        Ui.texto(this, dicas, "⚡ CHECKLIST DE ALTA PERFORMANCE", 13, Ui.ACENTO).setTypeface(Ui.fonteTitulo());
        Ui.texto(this, dicas, "• Wi-Fi 5 GHz (ou 6 GHz) e o PC no cabo de rede\n"
                + "• Resolução Nativa do PC: a imagem vai direto da GPU para o codificador, sem escala\n"
                + "• FPS igual (ou abaixo) do que o jogo roda no PC\n"
                + "• Taxa de bits: 20–50 Mbps em casa; mais que isso quase não melhora e aumenta o atraso\n"
                + "• HEVC dá imagem melhor com menos Mbps, se o celular e a placa aceitarem",
                12.5f, Ui.TEXTO).setPadding(0, Ui.dp(this, 6), 0, 0);

        LinearLayout q = Ui.cartao(this, avancado, "Imagem");
        chAltura = Ui.opcoes(this, q, "Resolução", Config.ALTURAS_TXT, Config.indice(Config.ALTURAS, cfg.altura),
                i -> { cfg.altura = Config.ALTURAS[i]; salvar(); });
        String[] fpsTxt = new String[Config.FPS.length];
        for (int i = 0; i < fpsTxt.length; i++) fpsTxt[i] = Config.FPS[i] + " FPS";
        chFps = Ui.opcoes(this, q, "Quadros por segundo", fpsTxt, Config.indice(Config.FPS, cfg.fps),
                i -> { cfg.fps = Config.FPS[i]; salvar(); });
        sbKbps = Ui.deslizante(this, q, "Taxa de bits", 2, 150, 1, cfg.kbps / 1000f,
                v -> Math.round(v) + " Mbps", v -> { cfg.kbps = Math.round(v) * 1000; salvar(); });
        chCodec = Ui.opcoes(this, q, "Codec", new String[]{"H.264", "H.265 / HEVC"}, Config.indice(Config.CODECS, cfg.codec),
                i -> { cfg.codec = Config.CODECS[i]; salvar(); });

        LinearLayout fl = Ui.cartao(this, avancado, "Fluidez no celular");
        TextView dicaRitmo = Ui.texto(this, null, Config.RITMO_DICA[cfg.ritmo], 12, Ui.APAGADO);
        chRitmo = Ui.opcoes(this, fl, "Ritmo dos quadros", Config.RITMO_TXT, cfg.ritmo,
                i -> { cfg.ritmo = i; salvar(); dicaRitmo.setText(Config.RITMO_DICA[i]); });
        fl.addView(dicaRitmo);
        TextView dicaDecod = Ui.texto(this, null, Config.DECOD_DICA[cfg.decod], 12, Ui.APAGADO);
        Ui.opcoes(this, fl, "Decodificador", Config.DECOD_TXT, cfg.decod,
                i -> { cfg.decod = i; salvar(); dicaDecod.setText(Config.DECOD_DICA[i]); });
        fl.addView(dicaDecod);
        Ui.opcoes(this, fl, "Taxa de atualização da tela", Config.HZ_TXT, cfg.hz, i -> { cfg.hz = i; salvar(); });
        Ui.chave(this, fl, "Desempenho contínuo (o celular não baixa o clock ao esquentar)", cfg.sustentado,
                v -> { cfg.sustentado = v; salvar(); });

        LinearLayout pcq = Ui.cartao(this, avancado, "Codificação no PC");
        chPrioridade = Ui.opcoes(this, pcq, "Prioridade do codificador (NVENC)", Config.PRIORIDADE_TXT, cfg.prioridade,
                i -> { cfg.prioridade = i; salvar(); });
        chRc = Ui.opcoes(this, pcq, "Controle da taxa de bits", Config.RC_TXT, cfg.rc, i -> { cfg.rc = i; salvar(); });
        Ui.texto(this, pcq, "Menor atraso + Constante é o mais rápido. Qualidade + Variável deixa a imagem mais bonita, com um pouco mais de atraso.",
                12, Ui.APAGADO).setPadding(0, Ui.dp(this, 6), 0, 0);
        Ui.chave(this, pcq, "Desenhar o cursor do mouse na imagem", cfg.cursor, v -> { cfg.cursor = v; salvar(); });

        LinearLayout r = Ui.cartao(this, avancado, "Rede e perda de pacotes");
        chFec = Ui.opcoes(this, r, "Proteção contra perda (FEC)", Config.FEC_TXT, Config.indice(Config.FEC, cfg.fec),
                i -> { cfg.fec = Config.FEC[i]; salvar(); });
        chGop = Ui.opcoes(this, r, "Quadro-chave a cada", new String[]{"0,5 s", "1 s", "2 s"}, Config.indice(Config.GOP, cfg.gop),
                i -> { cfg.gop = Config.GOP[i]; salvar(); });
        swCongelar = Ui.chave(this, r, "Congelar ao perder pacotes (imagem sempre limpa)", cfg.congelar,
                v -> { cfg.congelar = v; salvar(); });
        Ui.chave(this, r, "Wi-Fi em modo de baixa latência (Android 10+)", cfg.wifiBaixa, v -> { cfg.wifiBaixa = v; salvar(); });

        LinearLayout sb = Ui.cartao(this, avancado, "Som");
        Ui.opcoes(this, sb, "Buffer do som", Config.SOM_BUFFER_TXT, cfg.somBuffer, i -> { cfg.somBuffer = i; salvar(); });
        Ui.texto(this, sb, "Mínimo = som colado na imagem. Seguro = menos estalos se o Wi-Fi oscilar.", 12, Ui.APAGADO)
                .setPadding(0, Ui.dp(this, 6), 0, 0);

        LinearLayout o = Ui.cartao(this, avancado, "Outros");
        Ui.chave(this, o, "Transmitir a imagem (desligado = só controle)", cfg.video, v -> { cfg.video = v; salvar(); });
        Ui.chave(this, o, "Mostrar HUD de desempenho", cfg.stats, v -> { cfg.stats = v; salvar(); });
        Ui.chave(this, o, "HUD compacto (uma linha só)", cfg.hudCompacto, v -> { cfg.hudCompacto = v; salvar(); });
        Ui.chave(this, o, "Vibração", cfg.vibrar, v -> { cfg.vibrar = v; salvar(); });

        // --- Robin Bug — Canais
        Ui.canais(this, raiz, "Controle Stream");

        // --- Barra fixa de baixo
        LinearLayout barra = Ui.linha(this);
        barra.setPadding(p, Ui.dp(this, 28), p, p);
        barra.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Ui.FUNDO, Ui.FUNDO, 0x0007090F}));
        TextView tela2 = Ui.botao(this, null, "📱  Tela 2", v -> segundaTela());
        tela2.setMinHeight(Ui.dp(this, 56));
        tela2.setTextColor(Ui.ACENTO2);
        tela2.setBackground(Ui.fundo(Ui.CARTAO, Ui.dp(this, 16), Ui.dp(this, 1.5f), Ui.ACENTO2));
        LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(0, -2, 1);
        lc.rightMargin = Ui.dp(this, 10);
        barra.addView(tela2, lc);
        TextView jogar = Ui.botaoPrincipal(this, null, "▶  Jogar", v -> conectar());
        barra.addView(jogar, new LinearLayout.LayoutParams(0, -2, 1.6f));
        tela.addView(barra, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        setContentView(tela);
        atualizarPresets();
    }

    private void cabecalho(LinearLayout raiz) {
        LinearLayout topo = Ui.linha(this);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(new Ui.Logo());
        int t = Ui.dp(this, 46);
        topo.addView(logo, new LinearLayout.LayoutParams(t, t));
        LinearLayout txt = Ui.coluna(this);
        txt.setPadding(Ui.dp(this, 12), 0, 0, 0);
        TextView titulo = Ui.texto(this, txt, "", 25, Ui.TEXTO);
        titulo.setText(Ui.nomeApp());
        titulo.setTypeface(Ui.fonteTitulo());
        Ui.texto(this, txt, "Jogue no celular · controle · segunda tela", 13, Ui.APAGADO);
        topo.addView(txt);
        topo.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        raiz.addView(topo);

        LinearLayout selos = Ui.linha(this);
        selos.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
        Ui.selo(this, selos, cfg.host.isEmpty() ? "● Sem PC" : "● PC " + cfg.host, cfg.host.isEmpty() ? Ui.AMARELO : Ui.VERDE)
                .setTypeface(Ui.fonteNumero());
        Ui.selo(this, selos, "Xbox", Ui.ACENTO);
        Ui.selo(this, selos, "Tela 2", Ui.ACENTO2);
        raiz.addView(selos);
    }

    private void segundaTela() {
        salvar();
        if (cfg.host.isEmpty()) { Toast.makeText(this, "Informe o IP do PC ou toque em Ler QR code", Toast.LENGTH_LONG).show(); return; }
        if (cfg.codigo.isEmpty()) { Toast.makeText(this, "Informe o código de acesso que aparece no PC", Toast.LENGTH_LONG).show(); return; }
        startActivity(new Intent(this, StreamActivity.class).putExtra(StreamActivity.EXTRA_SEGUNDA_TELA, true));
    }

    private LinearLayout blocoPreset(int i) {
        LinearLayout b = Ui.coluna(this);
        int p = Ui.dp(this, 14);
        b.setPadding(p, p, p, p);
        b.setClickable(true);
        TextView ic = Ui.texto(this, b, Config.PRESETS_ICONE[i], 26, Ui.TEXTO);
        TextView nome = Ui.texto(this, b, Config.PRESETS[i].toUpperCase(), 15, Ui.TEXTO);
        nome.setTypeface(Ui.fonteTitulo());
        nome.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        TextView det = Ui.texto(this, b, Config.resumoPreset(i), 11, Ui.APAGADO);
        b.setTag(new TextView[]{ic, nome, det});
        b.setOnClickListener(v -> {
            cfg.aplicarPreset(i);
            atualizarCampos();
            salvar();
        });
        return b;
    }

    private void atualizarPresets() {
        int atual = cfg.presetAtual();
        for (int i = 0; i < blocos.size(); i++) {
            LinearLayout b = blocos.get(i);
            TextView[] t = (TextView[]) b.getTag();
            if (i == atual) {
                b.setBackground(Ui.fundo(Ui.ACENTO_SOFT, Ui.dp(this, 14), Ui.dp(this, 1.5f), Ui.ACENTO));
                t[1].setTextColor(Ui.ACENTO);
                b.setElevation(Ui.dp(this, 8));
                if (android.os.Build.VERSION.SDK_INT >= 28) b.setOutlineSpotShadowColor(Ui.ACENTO);
            } else {
                b.setBackground(Ui.fundo(Ui.CARTAO, Ui.dp(this, 14), Ui.dp(this, 1), Ui.BORDA));
                t[1].setTextColor(Ui.TEXTO);
                b.setElevation(0);
            }
        }
        resumo.setText(atual >= 0 ? "Ativo: " + Config.resumo(cfg) : "Personalizado: " + Config.resumo(cfg));
    }

    private void atualizarDicaSom() {
        String[] dicas = {
                "O PC fica em silêncio enquanto você joga e volta ao normal quando você sai.",
                "O som toca nos dois. O volume no celular segue o volume do Windows.",
                "O som continua só no PC; o celular não recebe áudio (um pouco menos de rede)."
        };
        dicaSom.setText(dicas[cfg.som]);
    }

    private void alternarAvancado() {
        boolean abrir = avancado.getVisibility() != View.VISIBLE;
        avancado.setVisibility(abrir ? View.VISIBLE : View.GONE);
        setaAvancado.setText(abrir ? "AJUSTES AVANÇADOS  ▾" : "AJUSTES AVANÇADOS  ▸");
    }

    private void atualizarCampos() {
        chAltura.selecionar(Config.indice(Config.ALTURAS, cfg.altura));
        chFps.selecionar(Config.indice(Config.FPS, cfg.fps));
        sbKbps.setProgress(Math.round(cfg.kbps / 1000f) - 2);
        chCodec.selecionar(Config.indice(Config.CODECS, cfg.codec));
        chFec.selecionar(Config.indice(Config.FEC, cfg.fec));
        chGop.selecionar(Config.indice(Config.GOP, cfg.gop));
        swCongelar.setChecked(cfg.congelar);
        chRitmo.selecionar(cfg.ritmo);
        chPrioridade.selecionar(cfg.prioridade);
        chRc.selecionar(cfg.rc);
    }

    private void salvar() {
        cfg.host = campoHost.getText().toString().trim();
        cfg.codigo = campoCodigo.getText().toString().trim();
        cfg.salvar(this);
        if (resumo != null) atualizarPresets();
    }

    @Override
    protected void onPause() {
        super.onPause();
        salvar();
    }

    private void conectar() {
        salvar();
        if (cfg.host.isEmpty()) { Toast.makeText(this, "Informe o IP do PC ou toque em Procurar", Toast.LENGTH_LONG).show(); return; }
        if (cfg.codigo.isEmpty()) { Toast.makeText(this, "Informe o código de acesso que aparece no PC", Toast.LENGTH_LONG).show(); return; }
        startActivity(new Intent(this, StreamActivity.class));
    }

    // ------------------------------------------------------------- descoberta
    private void procurar() {
        Toast.makeText(this, "Procurando PCs na rede…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<String[]> achados = new ArrayList<>();
            try (DatagramSocket s = new DatagramSocket()) {
                s.setBroadcast(true);
                s.setSoTimeout(400);
                byte[] msg = "CONTROLE?".getBytes(StandardCharsets.UTF_8);
                List<InetAddress> destinos = new ArrayList<>();
                destinos.add(InetAddress.getByName("255.255.255.255"));
                InetAddress sub = broadcastWifi();
                if (sub != null) destinos.add(sub);
                long fim = System.currentTimeMillis() + 1600;
                int rodada = 0;
                byte[] buf = new byte[512];
                while (System.currentTimeMillis() < fim) {
                    if (rodada++ % 2 == 0)
                        for (InetAddress d : destinos) s.send(new DatagramPacket(msg, msg.length, d, Conexao.PORTA + 2));
                    try {
                        DatagramPacket pk = new DatagramPacket(buf, buf.length);
                        s.receive(pk);
                        String t = new String(pk.getData(), 0, pk.getLength(), StandardCharsets.UTF_8);
                        if (!t.startsWith("CONTROLE!")) continue;
                        JSONObject j = new JSONObject(t.substring(9));
                        String ip = pk.getAddress().getHostAddress();
                        boolean repetido = false;
                        for (String[] a : achados) if (a[1].equals(ip)) repetido = true;
                        if (!repetido) achados.add(new String[]{j.optString("nome", "PC"), ip});
                    } catch (java.net.SocketTimeoutException ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> mostrarAchados(achados));
        }).start();
    }

    private InetAddress broadcastWifi() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.DhcpInfo d = wm.getDhcpInfo();
            if (d == null || d.ipAddress == 0) return null;
            int bc = (d.ipAddress & d.netmask) | ~d.netmask;
            byte[] q = new byte[4];
            for (int k = 0; k < 4; k++) q[k] = (byte) ((bc >> (k * 8)) & 0xFF);
            return InetAddress.getByAddress(q);
        } catch (Exception e) {
            return null;
        }
    }

    private void mostrarAchados(List<String[]> achados) {
        if (achados.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Nenhum PC encontrado")
                    .setMessage("Confira se o programa está aberto no PC, se os dois estão no mesmo Wi-Fi e se o firewall do Windows liberou o Python. Você também pode digitar o IP mostrado no painel do PC.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] itens = new String[achados.size()];
        for (int i = 0; i < itens.length; i++) itens[i] = achados.get(i)[0] + "  (" + achados.get(i)[1] + ")";
        new AlertDialog.Builder(this)
                .setTitle("Escolha o PC")
                .setItems(itens, (d, i) -> { campoHost.setText(achados.get(i)[1]); salvar(); })
                .show();
    }
}
