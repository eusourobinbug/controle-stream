package br.controle.stream;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * Recebe vídeo e som por UDP, remonta os quadros, recupera pacotes perdidos
 * com a paridade (FEC) e entrega ao decodificador.
 */
public class Receptor {
    private static final int CAB = 17;

    private static class Quadro {
        int total, grupo;
        boolean chave;
        byte[][] partes;
        byte[][] paridade;
        int[] tamParidade;
        int recebidos;
    }

    private final DatagramSocket sock;
    private final boolean congelar;
    private volatile Decodificador decod;
    private volatile Som som;
    private volatile boolean ativo = true;
    private final TreeMap<Integer, Quadro> pendentes = new TreeMap<>();
    private int ultimoEntregue = -1;
    private boolean esperandoChave = true;
    private long ultimoSeq = -1;

    // Estatísticas
    public volatile int pacotes, perdidos, recuperados, quadros, quadrosPerdidos, bytes;

    public Receptor(DatagramSocket sock, boolean congelar) {
        this.sock = sock;
        this.congelar = congelar;
        Thread t = new Thread(this::rodar, "receptor");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    public void definirDecodificador(Decodificador d) {
        decod = d;
    }

    public void definirSom(Som s) {
        som = s;
    }

    /** O PC reiniciou a transmissão (nova qualidade): os números recomeçam. */
    public synchronized void reiniciar() {
        pendentes.clear();
        ultimoEntregue = -1;
        esperandoChave = true;
        ultimoSeq = -1;
    }

    public void parar() {
        ativo = false;
        sock.close();
    }

    private void rodar() {
        // Recebe vídeo e som: prioridade de áudio (a mais alta que um app comum pode pedir).
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        byte[] buf = new byte[2048];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        while (ativo) {
            try {
                p.setLength(buf.length);
                sock.receive(p);
                processar(buf, p.getLength());
            } catch (Exception e) {
                if (!ativo) break;
            }
        }
    }

    private synchronized void processar(byte[] buf, int len) {
        if (len < 5) return;
        int tipo = buf[0] & 0xFF;
        if (tipo == 3) {
            Som s = som;
            if (s != null) s.alimentar(buf, 5, len - 5);
            return;
        }
        if (tipo != 2 || len < CAB) return;
        ByteBuffer bb = ByteBuffer.wrap(buf, 0, len).order(ByteOrder.LITTLE_ENDIAN);
        bb.get();
        int flags = bb.get() & 0xFF;
        long seq = bb.getInt() & 0xFFFFFFFFL;
        int id = bb.getInt();
        int idx = bb.getShort() & 0xFFFF;
        int total = bb.getShort() & 0xFFFF;
        int grupo = bb.get() & 0xFF;
        int tam = bb.getShort() & 0xFFFF;

        pacotes++;
        bytes += len;
        if (ultimoSeq >= 0) {
            long d = seq - ultimoSeq;
            if (d > 0 && d < 5000) {
                perdidos += (int) (d - 1);
                ultimoSeq = seq;
            } else if (d <= -5000 || d >= 5000) {
                ultimoSeq = seq; // transmissão reiniciada
            }
        } else {
            ultimoSeq = seq;
        }

        if (id <= ultimoEntregue) {
            if (ultimoEntregue - id > 10000) reiniciar(); // contador recomeçou
            else return;
        }
        if (total == 0 || total > 4000) return;

        Quadro q = pendentes.get(id);
        if (q == null) {
            q = new Quadro();
            q.total = total;
            q.grupo = grupo;
            q.partes = new byte[total][];
            if (grupo > 0) {
                int ng = (total + grupo - 1) / grupo;
                q.paridade = new byte[ng][];
                q.tamParidade = new int[ng];
            }
            pendentes.put(id, q);
            while (pendentes.size() > 40) pendentes.pollFirstEntry();
        }
        q.chave |= (flags & 1) != 0;

        int g;
        if ((flags & 4) != 0) {
            if (q.paridade == null || idx >= q.paridade.length) return;
            q.paridade[idx] = Arrays.copyOfRange(buf, CAB, len);
            q.tamParidade[idx] = tam;
            g = idx;
        } else {
            if (idx >= total || q.partes[idx] != null) return;
            q.partes[idx] = Arrays.copyOfRange(buf, CAB, CAB + Math.min(tam, len - CAB));
            q.recebidos++;
            g = q.grupo > 0 ? idx / q.grupo : -1;
        }
        if (g >= 0 && q.paridade != null) recuperar(q, g);
        if (q.recebidos == q.total) entregar(id, q);
    }

    private void recuperar(Quadro q, int g) {
        if (q.paridade[g] == null) return;
        int ini = g * q.grupo, fim = Math.min(ini + q.grupo, q.total);
        int faltando = -1;
        for (int i = ini; i < fim; i++) {
            if (q.partes[i] == null) {
                if (faltando >= 0) return; // mais de um perdido: não dá
                faltando = i;
            }
        }
        if (faltando < 0) return;
        byte[] r = q.paridade[g].clone();
        int tam = q.tamParidade[g];
        for (int i = ini; i < fim; i++) {
            if (i == faltando) continue;
            byte[] p = q.partes[i];
            tam ^= p.length;
            for (int j = 0; j < p.length && j < r.length; j++) r[j] ^= p[j];
        }
        if (tam < 0 || tam > r.length) return;
        q.partes[faltando] = Arrays.copyOf(r, tam);
        q.recebidos++;
        recuperados++;
    }

    private void entregar(int id, Quadro q) {
        boolean perdeu = false;
        Iterator<Map.Entry<Integer, Quadro>> it = pendentes.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Quadro> e = it.next();
            if (e.getKey() < id) {
                it.remove();
                quadrosPerdidos++;
                perdeu = true;
            } else break;
        }
        if (ultimoEntregue >= 0 && id != ultimoEntregue + 1) {
            quadrosPerdidos += Math.max(0, id - ultimoEntregue - 1 - (perdeu ? 1 : 0));
            perdeu = true;
        }
        pendentes.remove(id);
        ultimoEntregue = id;

        if (perdeu && congelar) esperandoChave = true;
        if (esperandoChave && !q.chave) return;
        if (q.chave) esperandoChave = false;

        int total = 0;
        for (byte[] p : q.partes) total += p.length;
        byte[] dados = new byte[total];
        int pos = 0;
        for (byte[] p : q.partes) {
            System.arraycopy(p, 0, dados, pos, p.length);
            pos += p.length;
        }
        quadros++;
        Decodificador d = decod;
        if (d != null) d.enfileirar(dados, q.chave);
    }
}
