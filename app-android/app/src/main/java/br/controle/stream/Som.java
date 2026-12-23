package br.controle.stream;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Toca o som do PC (PCM 48 kHz estéreo) com o menor atraso possível. */
public class Som {
    private static final int TAXA = 48000;
    private final int maxAtraso;   // em quadros de áudio: acima disso joga fora e volta ao tempo real

    private final AudioTrack track;
    private long escritos;

    public Som() {
        this(false);
    }

    /** @param seguro buffer maior: menos estalos em Wi-Fi ruim, um pouco mais de atraso. */
    public Som(boolean seguro) {
        maxAtraso = TAXA * (seguro ? 160 : 80) / 1000;
        int min = AudioTrack.getMinBufferSize(TAXA, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(min, TAXA * 4 * (seguro ? 90 : 40) / 1000);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(TAXA)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build();
        track.play();
    }

    public void alimentar(byte[] dados, int off, int len) {
        try {
            long tocados = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            if (escritos - tocados > maxAtraso) {
                // Acumulou atraso (Wi-Fi engasgou): joga fora e volta ao tempo real.
                track.pause();
                track.flush();
                track.play();
                escritos = 0;
            }
            int n = track.write(dados, off, len, AudioTrack.WRITE_NON_BLOCKING);
            if (n > 0) escritos += n / 4;
        } catch (Exception ignored) {
        }
    }

    public void liberar() {
        try { track.stop(); } catch (Exception ignored) { }
        track.release();
    }
}
