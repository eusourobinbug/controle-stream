package br.controle.stream;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Fala com o PC: canal TCP (login, qualidade, vibração, ping), UDP do controle
 * (estado completo a cada mudança + a cada 20 ms) e o socket que recebe a mídia.
 */
public class Conexao {
    public interface Ouvinte {
        void aoMensagem(JSONObject m);   // ok, formato, vib, stats, pong, aviso
        void aoFechar(String motivo);
    }

    public static final int PORTA = 9000;

    private final Config cfg;
    private final Ouvinte ouvinte;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean ativo = true;
    private Socket tcp;
    private OutputStream saida;
    private DatagramSocket udpEntrada;
    public final DatagramSocket midia;
    private InetAddress endereco;
    private volatile int portaEntrada;
    private volatile long token;

    private final Object trava = new Object();
    private Gamepad.Saida estado = new Gamepad.Saida();
    private boolean mudou;
    private int seq;
    private float mdx, mdy;
    private boolean mouseMudou, absMudou;
    private int absX, absY;
    private final java.util.concurrent.ExecutorService fila = java.util.concurrent.Executors.newSingleThreadExecutor();

    public Conexao(Config cfg, Ouvinte ouvinte) throws Exception {
        this.cfg = cfg;
        this.ouvinte = ouvinte;
        midia = new DatagramSocket();
        midia.setReceiveBufferSize(4 * 1024 * 1024);
        new Thread(this::rodarTcp, "tcp").start();
    }

    private void rodarTcp() {
        String motivo = "Conexão encerrada";
        try {
            endereco = InetAddress.getByName(cfg.host.trim());
            tcp = new Socket();
            tcp.setTcpNoDelay(true);
            tcp.connect(new InetSocketAddress(endereco, PORTA), 4000);
            saida = tcp.getOutputStream();
            mandar(cfg.json("ola", midia.getLocalPort()));
            udpEntrada = new DatagramSocket();
            udpEntrada.setTrafficClass(0xB8); // prioridade "voz/jogo" no Wi-Fi
            new Thread(this::rodarEntrada, "entrada").start();
            new Thread(this::rodarPing, "ping").start();

            BufferedReader in = new BufferedReader(new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8));
            String linha;
            while (ativo && (linha = in.readLine()) != null) {
                JSONObject m = new JSONObject(linha);
                String t = m.optString("t");
                if (t.equals("ok")) {
                    token = m.optLong("token");
                    portaEntrada = m.optInt("porta_entrada", PORTA + 1);
                } else if (t.equals("erro") && token == 0) {
                    motivo = m.optString("msg", "Recusado pelo PC");
                    break;
                }
                ui.post(() -> { if (ativo) ouvinte.aoMensagem(m); });
            }
        } catch (java.net.SocketTimeoutException e) {
            motivo = "O PC não respondeu. Confira o IP e se o programa está aberto no PC.";
        } catch (java.net.ConnectException e) {
            motivo = "Não conectou ao PC. O programa está aberto? O firewall liberou o Python?";
        } catch (java.net.UnknownHostException e) {
            motivo = "Endereço do PC inválido.";
        } catch (Exception e) {
            if (ativo) motivo = "Conexão perdida: " + e.getMessage();
        }
        final String m = motivo;
        boolean estavaAtivo = ativo;
        fechar();
        if (estavaAtivo) ui.post(() -> ouvinte.aoFechar(m));
    }

    private synchronized void mandar(JSONObject o) throws Exception {
        if (saida == null) return;
        saida.write((o.toString() + "\n").getBytes(StandardCharsets.UTF_8));
        saida.flush();
    }

    /** Envia sem travar a tela, sempre na ordem (importante para apertar/soltar teclas). */
    public void mandarAsync(JSONObject o) {
        try {
            fila.execute(() -> {
                try { mandar(o); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------- mouse e teclado do PC
    public void mouseBotao(int b, boolean v) {
        mandarAsync(json("t", "mb", "b", b, "v", v ? 1 : 0));
    }

    public void mouseRoda(int passos) {
        mandarAsync(json("t", "roda", "v", passos));
    }

    public void tecla(int vk, boolean v) {
        mandarAsync(json("t", "tecla", "vk", vk, "v", v ? 1 : 0));
    }

    public void texto(String s) {
        mandarAsync(json("t", "texto", "s", s));
    }

    /** Movimento relativo (acumula e manda junto com o próximo pacote do controle). */
    public void mouseMover(float dx, float dy) {
        synchronized (trava) {
            mdx += dx;
            mdy += dy;
            mouseMudou = true;
            trava.notify();
        }
    }

    /** Posição absoluta na tela do PC (0..1). */
    public void mouseAbsoluto(float x, float y) {
        synchronized (trava) {
            absX = Math.round(Math.max(0, Math.min(1, x)) * 65535);
            absY = Math.round(Math.max(0, Math.min(1, y)) * 65535);
            absMudou = true;
            trava.notify();
        }
    }

    private static JSONObject json(Object... kv) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        } catch (Exception ignored) {
        }
        return o;
    }

    /** Toque de verdade no Windows: todos os dedos encostados agora ({id, x, y} com x, y de 0 a 65535; vazio = soltou). */
    public void toque(int[][] dedos) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (int[] d : dedos) {
            org.json.JSONArray p = new org.json.JSONArray();
            p.put(d[0]).put(d[1]).put(d[2]);
            a.put(p);
        }
        mandarAsync(json("t", "toque", "p", a));
    }

    /** Pede ao PC a lista de monitores e aplicativos abertos (resposta: mensagem "janelas"). */
    public void pedirJanelas() {
        mandarAsync(json("t", "janelas"));
    }

    public void novaQualidade(Config c) {
        mandarAsync(c.json("config", midia.getLocalPort()));
    }

    private void rodarPing() {
        while (ativo) {
            try {
                JSONObject o = new JSONObject();
                o.put("t", "ping");
                o.put("ts", System.nanoTime() / 1000);
                mandar(o);
                Thread.sleep(1000);
            } catch (Exception e) {
                return;
            }
        }
    }

    // ------------------------------------------------------------- controle
    public void atualizarControle(Gamepad.Saida s) {
        synchronized (trava) {
            if (s.igual(estado)) return;
            estado = s;
            mudou = true;
            trava.notify();
        }
    }

    private void rodarEntrada() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        // tipo(1) token(4) seq(4) botões(2) lt(1) rt(1) lx ly rx ry(8) = 21 bytes, igual ao "<BIIHBBhhhh" do PC
        ByteBuffer bb = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN);
        DatagramPacket p = new DatagramPacket(bb.array(), 21);
        ByteBuffer mb = ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN);
        DatagramPacket pm = new DatagramPacket(mb.array(), 9);
        long ultimoControle = 0;
        while (ativo) {
            Gamepad.Saida s;
            boolean enviarControle;
            int dx = 0, dy = 0, ax = -1, ay = -1;
            synchronized (trava) {
                if (!mudou && !mouseMudou && !absMudou) {
                    try { trava.wait(20); } catch (InterruptedException e) { return; }
                }
                long agora = System.nanoTime();
                enviarControle = mudou || agora - ultimoControle > 18_000_000L;
                if (enviarControle) ultimoControle = agora;
                mudou = false;
                s = estado;
                if (mouseMudou) {
                    dx = Math.round(mdx);
                    dy = Math.round(mdy);
                    mdx -= dx;   // guarda a sobra (movimentos lentos não se perdem)
                    mdy -= dy;
                    mouseMudou = false;
                }
                if (absMudou) {
                    ax = absX;
                    ay = absY;
                    absMudou = false;
                }
            }
            if (token == 0 || portaEntrada == 0) continue;
            if (dx != 0 || dy != 0 || ax >= 0) {
                mb.clear();
                if (ax >= 0) mb.put((byte) 4).putInt((int) token).putShort((short) ax).putShort((short) ay);
                else mb.put((byte) 2).putInt((int) token)
                        .putShort((short) Math.max(-32000, Math.min(32000, dx)))
                        .putShort((short) Math.max(-32000, Math.min(32000, dy)));
                pm.setAddress(endereco);
                pm.setPort(portaEntrada);
                try { udpEntrada.send(pm); } catch (Exception ignored) { }
            }
            if (!enviarControle) continue;
            bb.clear();
            bb.put((byte) 1).putInt((int) token).putInt(seq++)
                    .putShort((short) s.botoes).put((byte) s.lt).put((byte) s.rt)
                    .putShort(s.lx).putShort(s.ly).putShort(s.rx).putShort(s.ry);
            p.setAddress(endereco);
            p.setPort(portaEntrada);
            try {
                udpEntrada.send(p);
            } catch (Exception ignored) {
            }
        }
    }

    public void fechar() {
        ativo = false;
        fila.shutdown();
        synchronized (trava) { trava.notifyAll(); }
        try { if (tcp != null) tcp.close(); } catch (Exception ignored) { }
        try { if (udpEntrada != null) udpEntrada.close(); } catch (Exception ignored) { }
    }

    public boolean ativo() {
        return ativo;
    }
}
