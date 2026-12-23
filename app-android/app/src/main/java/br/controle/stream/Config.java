package br.controle.stream;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** Ajustes de conexão e qualidade da transmissão. */
public class Config {
    public static final int[] ALTURAS = {0, 1440, 1080, 900, 720, 540};
    public static final String[] ALTURAS_TXT = {"Nativa do PC", "1440p", "1080p", "900p", "720p", "540p"};
    public static final int[] FPS = {30, 60, 90, 120, 144};
    public static final String[] CODECS = {"h264", "hevc"};
    public static final String[] CODECS_TXT = {"H.264 (mais compatível)", "H.265/HEVC (melhor imagem por Mbps)"};
    public static final int SOM_CELULAR = 0, SOM_AMBOS = 1, SOM_PC = 2;
    public static final String[] SOM_TXT = {"Só no celular", "Celular e PC", "Só no PC"};
    public static final int[] FEC = {0, 10, 20, 33};
    public static final String[] FEC_TXT = {"Nenhuma", "Leve (10%)", "Média (20%)", "Forte (33%)"};
    public static final float[] GOP = {0.5f, 1f, 2f};
    public static final String[] GOP_TXT = {"0,5 s (recupera rápido)", "1 s", "2 s (economiza banda)"};

    public String host = "";
    public String codigo = "";
    public int altura = 720;
    public int fps = 60;
    public int kbps = 15000;
    public String codec = "h264";
    public int fec = 10;
    public float gop = 1f;
    public boolean video = true;
    public int som = SOM_CELULAR;
    /** O que transmitir: "tela", "monitor:N" ou "janela:ID" (só vale durante a conexão; não é salvo). */
    public String alvo = "tela";
    public static final String[] ESCALA_TXT = {"Ajustar", "Preencher", "Esticar"};
    public static final String[] ESCALA_DICA = {
            "Imagem inteira, com faixas pretas se a tela do celular for mais comprida.",
            "Ocupa a tela toda sem distorcer; corta um pouco das bordas.",
            "Ocupa a tela toda deformando um pouco a imagem."};
    public static final int TOQUE_DESLIGADO = 0, TOQUE_TOUCHPAD = 1, TOQUE_DIRETO = 2, TOQUE_ANALOGICO = 3, TOQUE_TELA = 4;
    public static final String[] TOQUE_TXT = {"Desligado", "Touchpad", "Toque direto", "Analógico", "Tela de toque"};
    public static final String[] TOQUE_ICONE = {"⊘", "🖱", "👆", "🕹", "✋"};
    public static final String[] TOQUE_DICA = {
            "Tocar na tela não faz nada (bom para não clicar sem querer). O menu abre no botão ❚❚ ou no Voltar.",
            "Arraste para mover o mouse · toque = clique · 2 dedos = clique direito · 2 dedos arrastando = rolar · segure = arrastar.",
            "O mouse vai onde você toca · 2 dedos = clique direito · 2 dedos arrastando = rolar.",
            "Um analógico aparece onde você encosta e move o mouse do PC sem parar (mais inclinado = mais rápido) · toque = clique · 2 dedos = clique direito · outro dedo segurando = arrastar.",
            "Toque de verdade do Windows, como num tablet: vários dedos, arrastar para rolar, pinça para zoom, segurar = clique direito."};

    // ---- Segunda tela: o celular vira um monitor a mais do Windows (com toque)
    public static final String[] TELA_POS_TXT = {"À direita", "À esquerda", "Em cima", "Embaixo"};
    public static final String[] TELA_POS_ID = {"direita", "esquerda", "acima", "abaixo"};
    public static final String[] TELA_ORIENT_TXT = {"Deitado", "Em pé"};
    // Tamanho das letras: a resolução é sempre a nativa do celular; quem aumenta é a escala do Windows
    public static final String[] TELA_NITIDEZ_TXT = {"Pequenas (100%)", "Médias (150%)", "Grandes (máximo)"};
    public static final int[] TELA_ESCALA = {100, 150, 200};
    public static final String[] TELA_NITIDEZ_DICA = {
            "Resolução nativa sem aumento: cabe muita coisa, mas as letras do Windows ficam pequenas.",
            "Resolução nativa com escala de 150% no Windows: nítido e fácil de ler.",
            "Resolução nativa com a maior escala que o Windows deixa: letras e botões grandes, fácil de tocar."};
    public int telaPos = 0;
    public int telaOrient = 0;
    public int telaNitidez = 1;
    public int telaSom = SOM_PC;
    public int telaToque = TOQUE_TELA;
    public boolean telaControle = false;
    /** Só durante a conexão (não é salvo): modo segunda tela e o tamanho do monitor virtual. */
    public boolean segundaTela;
    public int telaW, telaH, telaHz = 60;
    public String telaHzLista = "60";   // taxas que a tela do celular aceita, ex.: "60,90,120"
    public String telaNome = "Celular";
    public int telaMmW, telaMmH;          // tamanho físico da tela, em milímetros
    private int toqueJogo = TOQUE_TOUCHPAD;

    /** Liga o modo segunda tela nesta conexão: transmite o monitor virtual e usa o toque da segunda tela. */
    public void entrarSegundaTela() {
        if (segundaTela) return;
        segundaTela = true;
        alvo = "virtual";
        toqueJogo = toque;
        toque = telaToque;
    }
    public int escala = 1;
    public int toque = TOQUE_TOUCHPAD;
    public float sensMouse = 1.5f;
    public float sensAnalogico = 1f;
    public boolean stats = true;
    public boolean congelar = true;
    public boolean vibrar = true;

    // ---- Ajustes avançados de desempenho (pesquisa: Moonlight, Parsec, Steam Link, docs do Android)
    /** Ritmo dos quadros: 0 menor atraso (pula quadro velho), 1 equilibrado (mostra todos), 2 mais suave (alinha à tela). */
    public static final String[] RITMO_TXT = {"Menor atraso", "Equilibrado", "Mais suave"};
    public static final String[] RITMO_DICA = {
            "Mostra sempre o quadro mais novo e descarta os atrasados. O mais rápido; pode dar pequenos saltos.",
            "Mostra todos os quadros assim que ficam prontos.",
            "Entrega os quadros no ritmo da tela do celular: menos tremido, um pouquinho mais de atraso."};
    public int ritmo = 0;
    /** Decodificador: 0 hardware em modo baixa latência, 1 hardware padrão, 2 software. */
    public static final String[] DECOD_TXT = {"Hardware rápido", "Hardware padrão", "Software"};
    public static final String[] DECOD_DICA = {
            "Chip de vídeo do celular com o modo de baixa latência ligado (Android 11+ e chips Qualcomm, MediaTek, Exynos).",
            "Chip de vídeo sem os modos especiais. Use se a imagem falhar ou ficar com cores estranhas.",
            "Decodifica no processador. Só para compatibilidade: mais lento e esquenta mais."};
    public int decod = 0;
    /** Taxa de atualização da tela: 0 máxima (90/120/144 Hz), 1 60 Hz (economiza bateria). */
    public static final String[] HZ_TXT = {"Máxima do celular", "60 Hz (economia)"};
    public int hz = 0;
    public boolean sustentado = true;
    public boolean wifiBaixa = true;
    /** Codificador no PC: 0 menor atraso, 1 equilibrado, 2 qualidade. */
    public static final String[] PRIORIDADE_TXT = {"Menor atraso", "Equilibrado", "Qualidade"};
    public static final String[] PRIORIDADE_ID = {"latencia", "equilibrado", "qualidade"};
    public int prioridade = 0;
    /** Controle de taxa: 0 constante (CBR, atraso estável), 1 variável (VBR, imagem melhor em cenas paradas). */
    public static final String[] RC_TXT = {"Constante (CBR)", "Variável (VBR)"};
    public int rc = 0;
    public boolean cursor = true;
    /** Buffer de som: 0 mínimo (menor atraso), 1 seguro (menos estalos em Wi-Fi ruim). */
    public static final String[] SOM_BUFFER_TXT = {"Mínimo", "Seguro"};
    public int somBuffer = 0;
    public boolean hudCompacto = false;

    /** Controle na tela: 0 automático (some quando um controle físico conecta), 1 sempre, 2 nunca. */
    public static final String[] PAD_TXT = {"Automático", "Sempre", "Nunca"};
    public static final String[] PAD_DICA = {
            "Aparece quando o celular não tem controle e some sozinho quando você conecta um (USB ou Bluetooth).",
            "Fica sempre na tela, mesmo com controle conectado.",
            "Nunca aparece."};
    public int padTela = 0;
    public float padTamanho = 1f;
    public float padOpacidade = 0.7f;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("config", Context.MODE_PRIVATE);
    }

    public static Config carregar(Context c) {
        SharedPreferences p = sp(c);
        Config k = new Config();
        k.host = p.getString("host", k.host);
        k.codigo = p.getString("codigo", k.codigo);
        k.altura = p.getInt("altura", k.altura);
        k.fps = p.getInt("fps", k.fps);
        k.kbps = p.getInt("kbps", k.kbps);
        k.codec = p.getString("codec", k.codec);
        k.fec = p.getInt("fec", k.fec);
        k.gop = p.getFloat("gop", k.gop);
        k.video = p.getBoolean("video", k.video);
        // Versões antigas guardavam só "audio" (sim/não).
        k.som = p.getInt("som", p.getBoolean("audio", true) ? SOM_CELULAR : SOM_PC);
        k.stats = p.getBoolean("stats", k.stats);
        k.escala = p.getInt("escala", k.escala);
        k.toque = p.getInt("toque", k.toque);
        k.sensMouse = p.getFloat("sensMouse", k.sensMouse);
        k.congelar = p.getBoolean("congelar", k.congelar);
        k.vibrar = p.getBoolean("vibrar", k.vibrar);
        k.sensAnalogico = p.getFloat("sensAnalogico", k.sensAnalogico);
        k.ritmo = p.getInt("ritmo", k.ritmo);
        k.decod = p.getInt("decod", k.decod);
        k.hz = p.getInt("hz", k.hz);
        k.sustentado = p.getBoolean("sustentado", k.sustentado);
        k.wifiBaixa = p.getBoolean("wifiBaixa", k.wifiBaixa);
        k.prioridade = p.getInt("prioridade", k.prioridade);
        k.rc = p.getInt("rc", k.rc);
        k.cursor = p.getBoolean("cursor", k.cursor);
        k.somBuffer = p.getInt("somBuffer", k.somBuffer);
        k.hudCompacto = p.getBoolean("hudCompacto", k.hudCompacto);
        k.padTela = p.getInt("padTela", k.padTela);
        k.padTamanho = p.getFloat("padTamanho", k.padTamanho);
        k.padOpacidade = p.getFloat("padOpacidade", k.padOpacidade);
        k.telaPos = p.getInt("telaPos", k.telaPos);
        k.telaOrient = p.getInt("telaOrient", k.telaOrient);
        k.telaNitidez = p.getInt("telaNitidez", k.telaNitidez);
        k.telaSom = p.getInt("telaSom", k.telaSom);
        k.telaToque = p.getInt("telaToque", k.telaToque);
        k.telaControle = p.getBoolean("telaControle", k.telaControle);
        if (k.toque < 0 || k.toque >= TOQUE_TXT.length) k.toque = TOQUE_TOUCHPAD;
        if (k.telaToque < 0 || k.telaToque >= TOQUE_TXT.length) k.telaToque = TOQUE_TELA;
        return k;
    }

    /** Copia o que só vale durante a conexão (para o diálogo de qualidade não perder a segunda tela). */
    public void copiarSessao(Config de) {
        alvo = de.alvo;
        segundaTela = de.segundaTela;
        telaW = de.telaW;
        telaH = de.telaH;
        telaHz = de.telaHz;
        telaHzLista = de.telaHzLista;
        telaNome = de.telaNome;
        telaMmW = de.telaMmW;
        telaMmH = de.telaMmH;
        toqueJogo = de.toqueJogo;
        if (segundaTela || "virtual".equals(alvo)) toque = de.toque;
    }

    public void salvar(Context c) {
        sp(c).edit()
                .putString("host", host).putString("codigo", codigo)
                .putInt("altura", altura).putInt("fps", fps).putInt("kbps", kbps)
                .putString("codec", codec).putInt("fec", fec).putFloat("gop", gop)
                .putBoolean("video", video).putInt("som", som).putBoolean("stats", stats)
                .putBoolean("congelar", congelar).putBoolean("vibrar", vibrar)
                .putInt("escala", escala).putInt("toque", toque).putFloat("sensMouse", sensMouse)
                .putFloat("sensAnalogico", sensAnalogico).putInt("ritmo", ritmo).putInt("decod", decod)
                .putInt("hz", hz).putBoolean("sustentado", sustentado).putBoolean("wifiBaixa", wifiBaixa)
                .putInt("prioridade", prioridade).putInt("rc", rc).putBoolean("cursor", cursor)
                .putInt("somBuffer", somBuffer).putBoolean("hudCompacto", hudCompacto)
                .putInt("padTela", padTela).putFloat("padTamanho", padTamanho).putFloat("padOpacidade", padOpacidade)
                .putInt("telaPos", telaPos).putInt("telaOrient", telaOrient).putInt("telaNitidez", telaNitidez)
                .putInt("telaSom", telaSom).putInt("telaToque", telaToque).putBoolean("telaControle", telaControle)
                .apply();
        if (segundaTela) {   // na segunda tela o modo de toque é guardado à parte (não muda o do jogo)
            sp(c).edit().putInt("toque", toqueJogo).putInt("telaToque", toque).apply();
        }
    }

    /** Predefinições de desempenho. */
    public void aplicarPreset(int i) {
        switch (i) {
            case 0: // Menor atraso
                altura = 720; fps = 60; kbps = 10000; codec = "h264"; fec = 10; gop = 0.5f; congelar = false;
                ritmo = 0; prioridade = 0; rc = 0; break;
            case 1: // Equilibrado
                altura = 1080; fps = 60; kbps = 20000; codec = "h264"; fec = 10; gop = 1f; congelar = true;
                ritmo = 1; prioridade = 1; rc = 0; break;
            case 2: // Melhor imagem
                altura = 0; fps = 60; kbps = 40000; codec = "hevc"; fec = 20; gop = 1f; congelar = true;
                ritmo = 2; prioridade = 2; rc = 1; break;
            case 3: // Wi-Fi fraco
                altura = 720; fps = 60; kbps = 6000; codec = "hevc"; fec = 33; gop = 0.5f; congelar = false;
                ritmo = 1; prioridade = 1; rc = 0; break;
        }
    }

    public static final String[] PRESETS = {"Menor atraso", "Equilibrado", "Melhor imagem", "Wi-Fi fraco"};
    public static final String[] PRESETS_ICONE = {"⚡", "⚖", "💎", "📶"};

    /** Índice da predefinição igual aos ajustes atuais, ou -1 se for personalizado. */
    public int presetAtual() {
        for (int i = 0; i < PRESETS.length; i++) {
            Config p = new Config();
            p.aplicarPreset(i);
            if (p.altura == altura && p.fps == fps && p.kbps == kbps && p.codec.equals(codec)
                    && p.fec == fec && Math.abs(p.gop - gop) < 0.01f && p.congelar == congelar
                    && p.ritmo == ritmo && p.prioridade == prioridade && p.rc == rc) return i;
        }
        return -1;
    }

    public static String resumo(Config k) {
        String res = k.altura == 0 ? "Nativa" : k.altura + "p";
        return res + " · " + k.fps + " fps · " + (k.kbps / 1000) + " Mbps · " + ("hevc".equals(k.codec) ? "HEVC" : "H.264");
    }

    public static String resumoPreset(int i) {
        Config p = new Config();
        p.aplicarPreset(i);
        return resumo(p);
    }

    public JSONObject json(String tipo, int portaMidia) {
        JSONObject o = new JSONObject();
        try {
            o.put("t", tipo);
            o.put("c", codigo);
            int s = segundaTela ? telaSom : som;
            o.put("video", segundaTela || video);
            o.put("audio", s != SOM_PC);
            o.put("som", s == SOM_CELULAR ? "celular" : s == SOM_AMBOS ? "ambos" : "pc");
            // segunda tela: o monitor virtual já tem o tamanho do celular, transmite sem escala
            o.put("altura", "virtual".equals(alvo) ? 0 : altura);
            o.put("controle", !segundaTela || telaControle);
            o.put("tela_w", telaW);
            o.put("tela_h", telaH);
            o.put("tela_hz", telaHz);
            org.json.JSONArray taxas = new org.json.JSONArray();
            for (String t : telaHzLista.split(",")) {
                try { taxas.put(Integer.parseInt(t.trim())); } catch (NumberFormatException ignored) { }
            }
            o.put("tela_hz_lista", taxas);
            o.put("tela_nome", telaNome);
            o.put("tela_mm_w", telaMmW);
            o.put("tela_mm_h", telaMmH);
            o.put("tela_escala", TELA_ESCALA[Math.max(0, Math.min(2, telaNitidez))]);
            o.put("tela_pos", TELA_POS_ID[Math.max(0, Math.min(3, telaPos))]);
            // segunda tela: anda na taxa da tela do celular (120 Hz num celular de 120 Hz)
            o.put("fps", "virtual".equals(alvo) ? telaHz : fps);
            o.put("kbps", kbps);
            o.put("codec", codec);
            o.put("fec", fec);
            o.put("gop", gop);
            o.put("porta", portaMidia);
            o.put("alvo", alvo);
            o.put("prioridade", PRIORIDADE_ID[Math.max(0, Math.min(2, prioridade))]);
            o.put("rc", rc == 1 ? "vbr" : "cbr");
            o.put("cursor", cursor);
        } catch (JSONException ignored) {
        }
        return o;
    }

    public static int indice(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    public static int indice(float[] arr, float v) {
        for (int i = 0; i < arr.length; i++) if (Math.abs(arr[i] - v) < 0.01f) return i;
        return 0;
    }

    public static int indice(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return 0;
    }
}
