package br.controle.stream;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Decodifica H.264/HEVC no hardware do celular e desenha direto na tela. */
public class Decodificador {
    private static class Item {
        final byte[] dados;
        final boolean chave;
        Item(byte[] d, boolean c) { dados = d; chave = c; }
    }

    private final Surface surface;
    private final String mime;
    private final boolean hevc;
    private final int w, h;
    private final ArrayBlockingQueue<Item> fila = new ArrayBlockingQueue<>(6);
    private volatile boolean ativo = true;
    private volatile boolean esperandoChave = true;
    private MediaCodec codec;
    private final Thread thread;

    // Estatísticas (lidas e zeradas pela tela uma vez por segundo)
    public volatile int exibidos;
    public volatile long somaLatenciaUs;
    public volatile int nLatencia;
    public volatile String erro;

    private final int ritmo, modo;

    public Decodificador(Surface surface, String codec, int w, int h) {
        this(surface, codec, w, h, 0, 0);
    }

    /** @param ritmo 0 menor atraso, 1 equilibrado, 2 mais suave · @param modo 0 hardware rápido, 1 hardware padrão, 2 software */
    public Decodificador(Surface surface, String codec, int w, int h, int ritmo, int modo) {
        this.ritmo = ritmo;
        this.modo = modo;
        this.surface = surface;
        this.hevc = "hevc".equals(codec);
        this.mime = hevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
        this.w = w;
        this.h = h;
        thread = new Thread(this::rodar, "decodificador");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        saida = new Thread(this::rodarSaida, "video-saida");
        saida.setPriority(Thread.MAX_PRIORITY);
        saida.start();
    }

    private final Thread saida;

    /**
     * Thread só para a saída: fica esperando o hardware terminar um quadro e manda
     * para a tela na mesma hora (antes, o quadro pronto esperava o próximo chegar).
     */
    private void rodarSaida() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (ativo) {
            MediaCodec c = codec;
            if (c == null) {
                try { Thread.sleep(2); } catch (InterruptedException e) { return; }
                continue;
            }
            try {
                int o = c.dequeueOutputBuffer(info, 8000);
                if (o < 0) continue;
                if (ritmo == 0) {
                    // Menor atraso: se já tem outro quadro pronto atrás deste, pula este (mostra sempre o mais novo).
                    int prox = c.dequeueOutputBuffer(info, 0);
                    while (prox >= 0) {
                        c.releaseOutputBuffer(o, false);
                        o = prox;
                        prox = c.dequeueOutputBuffer(info, 0);
                    }
                }
                long lat = System.nanoTime() / 1000 - info.presentationTimeUs;
                if (lat >= 0 && lat < 1_000_000) {
                    somaLatenciaUs += lat;
                    nLatencia++;
                }
                if (ritmo == 2) c.releaseOutputBuffer(o, System.nanoTime());   // a tela apresenta no próximo vsync
                else c.releaseOutputBuffer(o, true);
                exibidos++;
            } catch (Exception e) {
                // codec trocado/liberado pela outra thread: tenta de novo com o atual
                try { Thread.sleep(2); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** Recebe um quadro completo (Annex B). */
    public void enfileirar(byte[] quadro, boolean chave) {
        if (!ativo) return;
        if (esperandoChave && !chave) return;
        if (chave) esperandoChave = false;
        if (!fila.offer(new Item(quadro, chave))) {
            // Decodificador atrasado: descarta e recomeça no próximo quadro-chave.
            fila.clear();
            esperandoChave = true;
            if (chave) {
                esperandoChave = false;
                fila.offer(new Item(quadro, true));
            }
        }
    }

    public boolean precisaChave() {
        return esperandoChave;
    }

    private void rodar() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        while (ativo) {
            try {
                Item it = fila.poll(50, TimeUnit.MILLISECONDS);
                if (it != null) {
                    if (codec == null) {
                        if (!it.chave) continue;
                        configurar(it.dados);
                        if (codec == null) continue;
                    }
                    int idx = codec.dequeueInputBuffer(15000);
                    if (idx >= 0) {
                        ByteBuffer b = codec.getInputBuffer(idx);
                        if (b != null && b.capacity() >= it.dados.length) {
                            b.clear();
                            b.put(it.dados);
                            long pts = System.nanoTime() / 1000;
                            codec.queueInputBuffer(idx, 0, it.dados.length, pts,
                                    it.chave ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                        } else {
                            codec.queueInputBuffer(idx, 0, 0, 0, 0);
                        }
                    }
                }
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                erro = String.valueOf(e.getMessage());
                liberarCodec();
                esperandoChave = true;
            }
        }
        liberarCodec();
    }

    private static List<byte[]> nals(byte[] d) {
        List<byte[]> lista = new ArrayList<>();
        int i = 0, inicio = -1;
        while (i + 3 <= d.length) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                if (inicio >= 0) {
                    int fim = i;
                    if (fim > inicio && d[fim - 1] == 0) fim--;
                    lista.add(java.util.Arrays.copyOfRange(d, inicio, fim));
                }
                inicio = i + 3;
                i += 3;
            } else {
                i++;
            }
        }
        if (inicio >= 0 && inicio < d.length) lista.add(java.util.Arrays.copyOfRange(d, inicio, d.length));
        return lista;
    }

    private static final byte[] INICIO = {0, 0, 0, 1};

    private void configurar(byte[] chave) throws Exception {
        MediaFormat f = MediaFormat.createVideoFormat(mime, w, h);
        ByteArrayOutputStream csd0 = new ByteArrayOutputStream(), csd1 = new ByteArrayOutputStream();
        for (byte[] n : nals(chave)) {
            if (n.length == 0) continue;
            if (hevc) {
                int t = (n[0] >> 1) & 0x3F;
                if (t == 32 || t == 33 || t == 34) { csd0.write(INICIO); csd0.write(n); }
            } else {
                int t = n[0] & 0x1F;
                if (t == 7) { csd0.write(INICIO); csd0.write(n); }
                if (t == 8) { csd1.write(INICIO); csd1.write(n); }
            }
        }
        if (csd0.size() > 0) f.setByteBuffer("csd-0", ByteBuffer.wrap(csd0.toByteArray()));
        if (csd1.size() > 0) f.setByteBuffer("csd-1", ByteBuffer.wrap(csd1.toByteArray()));
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(w * h, 1 << 20));

        if (modo == 2) {   // software (compatibilidade)
            MediaCodec c = criarSoftware();
            if (c != null) {
                try {
                    c.configure(f, surface, null, 0);
                    c.start();
                    codec = c;
                    return;
                } catch (Exception e) {
                    c.release();
                }
            }
        }
        if (modo == 1) {   // hardware padrão, sem os modos especiais
            MediaCodec c = MediaCodec.createDecoderByType(mime);
            c.configure(f, surface, null, 0);
            c.start();
            codec = c;
            return;
        }
        MediaCodec c = MediaCodec.createDecoderByType(mime);
        try {
            MediaFormat rapido = MediaFormat.createVideoFormat(mime, w, h);
            copiarCsd(f, rapido);
            rapido.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(w * h, 1 << 20));
            if (Build.VERSION.SDK_INT >= 30) rapido.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            rapido.setInteger(MediaFormat.KEY_PRIORITY, 0);
            rapido.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
            rapido.setInteger("vendor.qti-ext-dec-low-latency.enable", 1);   // Qualcomm
            rapido.setInteger("vendor.rtc-ext-dec-low-latency.enable", 1);   // MediaTek
            rapido.setInteger("vendor.low-latency.enable", 1);               // Exynos
            c.configure(rapido, surface, null, 0);
        } catch (Exception e) {
            c.release();
            c = MediaCodec.createDecoderByType(mime);
            c.configure(f, surface, null, 0);
        }
        c.start();
        codec = c;
    }

    private MediaCodec criarSoftware() {
        String[] nomes = hevc ? new String[]{"c2.android.hevc.decoder", "OMX.google.hevc.decoder"}
                : new String[]{"c2.android.avc.decoder", "OMX.google.h264.decoder"};
        for (String n : nomes) {
            try {
                return MediaCodec.createByCodecName(n);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static void copiarCsd(MediaFormat de, MediaFormat para) {
        if (de.containsKey("csd-0")) para.setByteBuffer("csd-0", de.getByteBuffer("csd-0"));
        if (de.containsKey("csd-1")) para.setByteBuffer("csd-1", de.getByteBuffer("csd-1"));
    }

    private void liberarCodec() {
        MediaCodec c = codec;
        codec = null;
        if (c != null) {
            try { c.stop(); } catch (Exception ignored) { }
            try { c.release(); } catch (Exception ignored) { }
        }
    }

    public void liberar() {
        ativo = false;
        thread.interrupt();
        try { thread.join(500); } catch (InterruptedException ignored) { }
        try { saida.join(100); } catch (InterruptedException ignored) { }
    }
}
