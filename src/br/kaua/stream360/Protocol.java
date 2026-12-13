package br.kaua.stream360;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;

/**
 * Protocolo do 360Stream (PERFORMER-AV v38), portado do viewer de PC
 * (PC-PERFORMER-AV-v38.py). Sem dependencias do Android de proposito:
 * esta classe tambem compila e roda na JVM do computador para os testes
 * com o simulador do XEX (tests/).
 *
 * O receptor escuta TCP 36000 e o Xbox conecta para o IP do PERFORMER-AV.ini.
 * Cada pacote: cabecalho de 28 bytes big-endian ">IBBHHHIIII" + payload.
 *   magic u32 = 0x48593337 ("HY37")
 *   codec u8  = 0 status ASCII | 1 JPEG | 2 I420 cru | 3 audio PCM
 *   mode  u8
 *   w     u16 = largura (audio: canais)
 *   h     u16 = altura  (audio: bits por amostra)
 *   quality u16         (audio: taxa de amostragem)
 *   payload_bytes u32
 *   frame_no u32
 *   capture_us u32      (audio: id do driver XAudio)
 *   encode_us u32
 */
public final class Protocol {
    public static final int PORT = 36000;
    public static final int MAGIC = 0x48593337;
    public static final int HEADER_SIZE = 28;
    public static final int MAX_PAYLOAD = 2 * 1024 * 1024;

    public static final int CODEC_STATUS = 0;
    public static final int CODEC_JPEG = 1;
    public static final int CODEC_I420 = 2;
    public static final int CODEC_AUDIO = 3;

    private Protocol() {
    }

    public static final class Header {
        public int magic;
        public int codec;
        public int mode;
        public int width;
        public int height;
        public int quality;
        public int payloadBytes;
        public long frameNo;
        public long captureUs;
        public long encodeUs;
    }

    public static Header parseHeader(byte[] b) throws IOException {
        if (b == null || b.length < HEADER_SIZE) {
            throw new IOException("Cabecalho curto demais");
        }
        Header h = new Header();
        h.magic = (int) u32(b, 0);
        h.codec = b[4] & 0xFF;
        h.mode = b[5] & 0xFF;
        h.width = u16(b, 6);
        h.height = u16(b, 8);
        h.quality = u16(b, 10);
        long payload = u32(b, 12);
        if (h.magic != MAGIC) {
            throw new IOException("Magic invalido: 0x" + Integer.toHexString(h.magic));
        }
        if (payload < 0 || payload > MAX_PAYLOAD) {
            throw new IOException("Payload invalido: " + payload);
        }
        h.payloadBytes = (int) payload;
        h.frameNo = u32(b, 16);
        h.captureUs = u32(b, 20);
        h.encodeUs = u32(b, 24);
        return h;
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static long u32(byte[] b, int off) {
        return ((long) (b[off] & 0xFF) << 24)
                | ((long) (b[off + 1] & 0xFF) << 16)
                | ((long) (b[off + 2] & 0xFF) << 8)
                | (b[off + 3] & 0xFF);
    }

    /** Le exatamente n bytes ou lanca IOException se a conexao cair. */
    public static byte[] readExact(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(buf, got, n - got);
            if (r < 0) {
                throw new IOException("Xbox desconectou");
            }
            got += r;
        }
        return buf;
    }

    /**
     * Comandos iniciais, na mesma ordem do viewer de PC:
     * controle do preset, Q (engine otimizada), T (worker LUT),
     * W (tear guard desligado), Z (Kaze LUT), J/K (audio liga/desliga),
     * ~L (audio CPU legacy), L+O (48 kHz / 16 bits).
     */
    public static byte[] initialCommands(byte[] presetPayload, boolean audioEnabled) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(presetPayload);
            out.write('Q');
            out.write('T');
            out.write('W');
            out.write('Z');
            out.write(audioEnabled ? 'J' : 'K');
            out.write('~');
            out.write('L');
            out.write('L');
            out.write('O');
        } catch (IOException ignored) {
            // ByteArrayOutputStream nunca falha.
        }
        return out.toByteArray();
    }

    /** Payload customizado "@largura,altura,qualidade,workers,capture,fps,sampling,two_pass\n". */
    public static byte[] customPayload(int width, int height, int quality, int workers,
                                       int capture, int fps, int sampling, int twoPass) {
        String s = "@" + width + "," + height + "," + quality + "," + workers + ","
                + capture + "," + fps + "," + sampling + "," + twoPass + "\n";
        return s.getBytes(Charset.forName("US-ASCII"));
    }

    /** Presets oferecidos na tela do celular (rotulo em pt-BR + payload). */
    public static final String[] PRESET_LABELS = {
            "Dinâmico 30",
            "640x480 · 30 FPS",
            "640x480 · 60 FPS",
            "Leve Q45"
    };

    public static byte[] presetPayload(int index) {
        switch (index) {
            case 1:
                // Recomendado do README, a 30 FPS: 640x480 Q60 C1 5 workers 4:2:0 1-pass.
                return customPayload(640, 480, 60, 5, 1, 30, 0, 0);
            case 2:
                // Idem, a 60 FPS.
                return customPayload(640, 480, 60, 5, 1, 60, 0, 0);
            case 3:
                // Codigo "9" do viewer original: 480p30 Q45 (referencia, mais leve).
                return new byte[]{'9'};
            case 0:
            default:
                // "D": escada dinamica de 30 FPS (padrao do viewer de PC).
                return new byte[]{'D'};
        }
    }

    public static boolean isValidAudio(int sampleRate, int bits, int payloadBytes) {
        if (bits != 8 && bits != 16) {
            return false;
        }
        if (sampleRate != 12000 && sampleRate != 24000
                && sampleRate != 44100 && sampleRate != 48000) {
            return false;
        }
        int bytesPerSample = (bits == 8) ? 1 : 2;
        return payloadBytes > 0 && payloadBytes % (2 * bytesPerSample) == 0;
    }

    /** RMS e pico de um payload PCM estereo (16 bits little-endian ou 8 bits sem sinal). */
    public static int[] pcmRmsPeak(byte[] payload, int bits) {
        long total = 0;
        int peak = 0;
        int count = 0;
        // Amostra 1 a cada 4 valores: suficiente para escolher o driver ativo
        // sem gastar CPU do celular em todo pacote.
        if (bits == 8) {
            for (int i = 0; i < payload.length; i += 4) {
                int v = (payload[i] & 0xFF) - 128;
                int av = Math.abs(v);
                if (av > peak) peak = av;
                total += (long) v * v;
                count++;
            }
        } else {
            for (int i = 0; i + 1 < payload.length; i += 8) {
                int v = (short) ((payload[i] & 0xFF) | (payload[i + 1] << 8));
                int av = Math.abs(v);
                if (av > peak) peak = av;
                total += (long) v * v;
                count++;
            }
        }
        int rms = count == 0 ? 0 : (int) Math.sqrt((double) total / count);
        return new int[]{rms, peak};
    }

    public static String statusText(byte[] payload) {
        return new String(payload, Charset.forName("US-ASCII")).trim();
    }
}
