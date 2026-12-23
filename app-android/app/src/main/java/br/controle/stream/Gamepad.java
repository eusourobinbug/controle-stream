package br.controle.stream;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Lê o controle físico (GameSir X5 Lite ou qualquer controle Android), aplica
 * calibragem, zona morta, curva e remapeamento, e entrega o estado no formato
 * do controle de Xbox 360 (XInput).
 */
public class Gamepad {

    /** Botões físicos e lógicos (mesmos nomes do controle de Xbox). */
    public static final String[] NOMES = {
            "A", "B", "X", "Y", "LB", "RB", "LT", "RT", "BACK", "START", "GUIDE",
            "L3", "R3", "UP", "DOWN", "LEFT", "RIGHT"
    };

    public static final Map<String, Integer> BITS = new LinkedHashMap<>();

    static {
        BITS.put("UP", 0x0001);
        BITS.put("DOWN", 0x0002);
        BITS.put("LEFT", 0x0004);
        BITS.put("RIGHT", 0x0008);
        BITS.put("START", 0x0010);
        BITS.put("BACK", 0x0020);
        BITS.put("L3", 0x0040);
        BITS.put("R3", 0x0080);
        BITS.put("LB", 0x0100);
        BITS.put("RB", 0x0200);
        BITS.put("GUIDE", 0x0400);
        BITS.put("A", 0x1000);
        BITS.put("B", 0x2000);
        BITS.put("X", 0x4000);
        BITS.put("Y", 0x8000);
    }

    /** Ajustes de um analógico. */
    public static class Stick {
        public float cx, cy;                       // centro (corrige "drift")
        public float minX = -1, maxX = 1, minY = -1, maxY = 1; // alcance medido
        public float zonaMorta = 0.10f;
        public float alcance = 1.0f;               // onde o analógico já conta como 100%
        public float curva = 1.0f;                 // 1 = linear; >1 mais preciso no centro
        public float antiZona = 0.0f;              // compensa a zona morta do jogo
        public boolean inverterY = false;
    }

    /** Resultado pronto para mandar ao PC. */
    public static class Saida {
        public int botoes;
        public int lt, rt;            // 0..255
        public short lx, ly, rx, ry;  // -32767..32767 (Y para cima = positivo)
        public float plx, ply, prx, pry; // processados -1..1 (para a tela de calibragem)

        boolean igual(Saida o) {
            return o != null && botoes == o.botoes && lt == o.lt && rt == o.rt
                    && lx == o.lx && ly == o.ly && rx == o.rx && ry == o.ry;
        }
    }

    public final Stick esq = new Stick();
    public final Stick dir = new Stick();
    public float zonaGatilho = 0.05f;
    public final Map<String, String> mapa = new LinkedHashMap<>();

    // Estado bruto
    public float rawLx, rawLy, rawRx, rawRy, rawLt, rawRt;
    public final Set<String> fisicos = new HashSet<>();
    private final Set<String> hat = new HashSet<>();
    /** Analógicos virtuais da tela, -1..1 com Y para cima positivo (0 = sem dedo). */
    public volatile float toqueLx, toqueLy, toqueRx, toqueRy;
    /** Botões e gatilhos do controle virtual da tela (bits XInput; gatilhos 0..255). */
    public volatile int toqueBotoes, toqueLt, toqueRt;
    public int ultimoDispositivo = -1;
    public String nomeDispositivo = null;

    // Calibragem de alcance em andamento
    private boolean medindo = false;
    private float[] med = new float[8];

    public Gamepad() {
        for (String n : NOMES) mapa.put(n, n);
    }

    // ------------------------------------------------------------------ eventos
    public static boolean ehControle(InputEvent e) {
        int s = e.getSource();
        if ((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true;
        if ((s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) return true;
        if ((s & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) {
            InputDevice d = e.getDevice();
            return d != null && !d.isVirtual() && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
        }
        return false;
    }

    public static String nomeTecla(int codigo) {
        switch (codigo) {
            case KeyEvent.KEYCODE_BUTTON_A: return "A";
            case KeyEvent.KEYCODE_BUTTON_B: return "B";
            case KeyEvent.KEYCODE_BUTTON_X: return "X";
            case KeyEvent.KEYCODE_BUTTON_Y: return "Y";
            case KeyEvent.KEYCODE_BUTTON_L1: return "LB";
            case KeyEvent.KEYCODE_BUTTON_R1: return "RB";
            case KeyEvent.KEYCODE_BUTTON_L2: return "LT";
            case KeyEvent.KEYCODE_BUTTON_R2: return "RT";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "L3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "R3";
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BACK: return "BACK";
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MENU: return "START";
            case KeyEvent.KEYCODE_BUTTON_MODE:
            case KeyEvent.KEYCODE_HOME: return "GUIDE";
            case KeyEvent.KEYCODE_DPAD_UP: return "UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "RIGHT";
            default: return null;
        }
    }

    /** @return true se o evento era do controle (e foi consumido). */
    public boolean tecla(KeyEvent e) {
        if (!ehControle(e)) return false;
        String n = nomeTecla(e.getKeyCode());
        if (n == null) return false;
        lembrarDispositivo(e.getDevice());
        if (e.getAction() == KeyEvent.ACTION_DOWN) fisicos.add(n);
        else if (e.getAction() == KeyEvent.ACTION_UP) fisicos.remove(n);
        return true;
    }

    public boolean movimento(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getAction() != MotionEvent.ACTION_MOVE) return false;
        InputDevice d = e.getDevice();
        lembrarDispositivo(d);
        rawLx = e.getAxisValue(MotionEvent.AXIS_X);
        rawLy = e.getAxisValue(MotionEvent.AXIS_Y);
        if (tem(d, MotionEvent.AXIS_Z) && tem(d, MotionEvent.AXIS_RZ)) {
            rawRx = e.getAxisValue(MotionEvent.AXIS_Z);
            rawRy = e.getAxisValue(MotionEvent.AXIS_RZ);
        } else {
            rawRx = e.getAxisValue(MotionEvent.AXIS_RX);
            rawRy = e.getAxisValue(MotionEvent.AXIS_RY);
        }
        rawLt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        rawRt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        hat.clear();
        if (hx < -0.5f) hat.add("LEFT");
        if (hx > 0.5f) hat.add("RIGHT");
        if (hy < -0.5f) hat.add("UP");
        if (hy > 0.5f) hat.add("DOWN");
        if (medindo) medir();
        return true;
    }

    private static boolean tem(InputDevice d, int eixo) {
        return d != null && d.getMotionRange(eixo, InputDevice.SOURCE_JOYSTICK) != null;
    }

    private void lembrarDispositivo(InputDevice d) {
        if (d == null) return;
        ultimoDispositivo = d.getId();
        nomeDispositivo = d.getName();
    }

    /** Solta tudo (ex.: o app foi para segundo plano). */
    public void soltarTudo() {
        fisicos.clear();
        hat.clear();
        rawLx = rawLy = rawRx = rawRy = rawLt = rawRt = 0;
        toqueLx = toqueLy = toqueRx = toqueRy = 0;
        toqueBotoes = toqueLt = toqueRt = 0;
    }

    // ------------------------------------------------------------------ cálculo
    private static float[] processar(float x, float y, Stick c) {
        x -= c.cx;
        y -= c.cy;
        x = x >= 0 ? x / Math.max(0.05f, c.maxX) : x / Math.max(0.05f, -c.minX);
        y = y >= 0 ? y / Math.max(0.05f, c.maxY) : y / Math.max(0.05f, -c.minY);
        float m = (float) Math.hypot(x, y);
        if (m < 1e-4f) return new float[]{0, 0};
        float nx = x / m, ny = y / m;
        if (m > 1) m = 1;
        if (m < c.zonaMorta) return new float[]{0, 0};
        float t = (m - c.zonaMorta) / Math.max(0.01f, c.alcance - c.zonaMorta);
        if (t > 1) t = 1;
        t = (float) Math.pow(t, c.curva);
        t = c.antiZona + (1 - c.antiZona) * t;
        return new float[]{nx * t, ny * t};
    }

    private float gatilho(float v) {
        if (v < zonaGatilho) return 0;
        return Math.min(1f, (v - zonaGatilho) / Math.max(0.01f, 1f - zonaGatilho));
    }

    private static short paraShort(float v) {
        return (short) Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
    }

    public Saida calcular() {
        Saida s = new Saida();
        float lt = 0, rt = 0;
        Set<String> apertados = new HashSet<>(fisicos);
        apertados.addAll(hat);

        // Gatilhos analógicos: vão direto se não foram remapeados.
        boolean ltDireto = "LT".equals(mapa.get("LT"));
        boolean rtDireto = "RT".equals(mapa.get("RT"));
        float glt = gatilho(rawLt), grt = gatilho(rawRt);
        if (ltDireto) lt = glt; else if (glt > 0.5f) apertados.add("LT");
        if (rtDireto) rt = grt; else if (grt > 0.5f) apertados.add("RT");

        for (String n : apertados) {
            String alvo = mapa.get(n);
            if (alvo == null || alvo.isEmpty()) continue;
            if (alvo.equals("LT")) lt = 1;
            else if (alvo.equals("RT")) rt = 1;
            else {
                Integer b = BITS.get(alvo);
                if (b != null) s.botoes |= b;
            }
        }
        s.lt = Math.max(Math.round(lt * 255), toqueLt);
        s.rt = Math.max(Math.round(rt * 255), toqueRt);
        s.botoes |= toqueBotoes;

        float[] l = processar(rawLx, rawLy, esq);
        float[] r = processar(rawRx, rawRy, dir);
        s.plx = l[0]; s.ply = l[1]; s.prx = r[0]; s.pry = r[1];
        s.lx = paraShort(l[0]);
        s.ly = paraShort(esq.inverterY ? l[1] : -l[1]);
        s.rx = paraShort(r[0]);
        s.ry = paraShort(dir.inverterY ? r[1] : -r[1]);
        // Analógicos virtuais da tela (modo de toque "Analógico"): valem enquanto o dedo estiver lá
        if (toqueLx != 0 || toqueLy != 0) { s.lx = paraShort(toqueLx); s.ly = paraShort(toqueLy); }
        if (toqueRx != 0 || toqueRy != 0) { s.rx = paraShort(toqueRx); s.ry = paraShort(toqueRy); }
        return s;
    }

    // ------------------------------------------------------------------ calibragem
    public void calibrarCentro() {
        esq.cx = rawLx; esq.cy = rawLy;
        dir.cx = rawRx; dir.cy = rawRy;
    }

    public void iniciarAlcance() {
        med = new float[8];
        medindo = true;
    }

    private void medir() {
        float lx = rawLx - esq.cx, ly = rawLy - esq.cy, rx = rawRx - dir.cx, ry = rawRy - dir.cy;
        med[0] = Math.min(med[0], lx); med[1] = Math.max(med[1], lx);
        med[2] = Math.min(med[2], ly); med[3] = Math.max(med[3], ly);
        med[4] = Math.min(med[4], rx); med[5] = Math.max(med[5], rx);
        med[6] = Math.min(med[6], ry); med[7] = Math.max(med[7], ry);
    }

    /** @return true se mediu um alcance razoável nos dois analógicos. */
    public boolean terminarAlcance() {
        medindo = false;
        boolean ok = true;
        for (int i = 0; i < 8; i++) if (Math.abs(med[i]) < 0.3f) ok = false;
        if (!ok) return false;
        esq.minX = med[0]; esq.maxX = med[1]; esq.minY = med[2]; esq.maxY = med[3];
        dir.minX = med[4]; dir.maxX = med[5]; dir.minY = med[6]; dir.maxY = med[7];
        return true;
    }

    public boolean medindoAlcance() {
        return medindo;
    }

    public void restaurarPadrao() {
        copiar(new Stick(), esq);
        copiar(new Stick(), dir);
        zonaGatilho = 0.05f;
        for (String n : NOMES) mapa.put(n, n);
    }

    private static void copiar(Stick de, Stick para) {
        para.cx = de.cx; para.cy = de.cy;
        para.minX = de.minX; para.maxX = de.maxX; para.minY = de.minY; para.maxY = de.maxY;
        para.zonaMorta = de.zonaMorta; para.alcance = de.alcance; para.curva = de.curva;
        para.antiZona = de.antiZona; para.inverterY = de.inverterY;
    }

    // ------------------------------------------------------------------ salvar
    private static void salvarStick(SharedPreferences.Editor ed, String p, Stick s) {
        ed.putFloat(p + "cx", s.cx).putFloat(p + "cy", s.cy)
                .putFloat(p + "minX", s.minX).putFloat(p + "maxX", s.maxX)
                .putFloat(p + "minY", s.minY).putFloat(p + "maxY", s.maxY)
                .putFloat(p + "dz", s.zonaMorta).putFloat(p + "alc", s.alcance)
                .putFloat(p + "curva", s.curva).putFloat(p + "anti", s.antiZona)
                .putBoolean(p + "invY", s.inverterY);
    }

    private static void lerStick(SharedPreferences sp, String p, Stick s) {
        Stick d = new Stick();
        s.cx = sp.getFloat(p + "cx", d.cx); s.cy = sp.getFloat(p + "cy", d.cy);
        s.minX = sp.getFloat(p + "minX", d.minX); s.maxX = sp.getFloat(p + "maxX", d.maxX);
        s.minY = sp.getFloat(p + "minY", d.minY); s.maxY = sp.getFloat(p + "maxY", d.maxY);
        s.zonaMorta = sp.getFloat(p + "dz", d.zonaMorta); s.alcance = sp.getFloat(p + "alc", d.alcance);
        s.curva = sp.getFloat(p + "curva", d.curva); s.antiZona = sp.getFloat(p + "anti", d.antiZona);
        s.inverterY = sp.getBoolean(p + "invY", d.inverterY);
    }

    public void salvar(Context c) {
        SharedPreferences.Editor ed = c.getSharedPreferences("controle", Context.MODE_PRIVATE).edit();
        salvarStick(ed, "L_", esq);
        salvarStick(ed, "R_", dir);
        ed.putFloat("zonaGatilho", zonaGatilho);
        for (String n : NOMES) ed.putString("map_" + n, mapa.get(n));
        ed.apply();
    }

    public static Gamepad carregar(Context c) {
        Gamepad g = new Gamepad();
        SharedPreferences sp = c.getSharedPreferences("controle", Context.MODE_PRIVATE);
        lerStick(sp, "L_", g.esq);
        lerStick(sp, "R_", g.dir);
        g.zonaGatilho = sp.getFloat("zonaGatilho", g.zonaGatilho);
        for (String n : NOMES) g.mapa.put(n, sp.getString("map_" + n, n));
        return g;
    }
}
