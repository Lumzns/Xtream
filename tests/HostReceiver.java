import br.kaua.stream360.Protocol;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;

/**
 * Receptor de teste na JVM: usa o mesmo Protocol.java do app Android,
 * escuta numa porta, envia os comandos iniciais e resume os pacotes
 * recebidos do simulador do XEX (simulador_xex.py).
 * Uso: java HostReceiver [porta]
 */
public class HostReceiver {
    public static void main(String[] args) throws Exception {
        // Checagens unitarias rapidas do protocolo.
        assertEquals("D", new String(Protocol.presetPayload(0), "US-ASCII"));
        assertEquals("@640,480,60,5,1,30,0,0\n",
                new String(Protocol.presetPayload(1), "US-ASCII"));
        assertEquals("@640,480,60,5,1,60,0,0\n",
                new String(Protocol.presetPayload(2), "US-ASCII"));
        assertEquals("9", new String(Protocol.presetPayload(3), "US-ASCII"));
        assertEquals("DQTWZJ~LLO",
                new String(Protocol.initialCommands(Protocol.presetPayload(0), true), "US-ASCII"));
        assertEquals("DQTWZ K~LLO".replace(" ", ""),
                new String(Protocol.initialCommands(Protocol.presetPayload(0), false), "US-ASCII"));
        if (!Protocol.isValidAudio(48000, 16, 2048)) throw new AssertionError("audio valido");
        if (Protocol.isValidAudio(48000, 16, 2047)) throw new AssertionError("audio invalido");
        if (Protocol.isValidAudio(22050, 16, 2048)) throw new AssertionError("taxa invalida");
        byte[] silence = new byte[2048];
        int[] rp = Protocol.pcmRmsPeak(silence, 16);
        if (rp[0] != 0 || rp[1] != 0) throw new AssertionError("silencio rms/peak");
        System.out.println("UNIT OK");

        int port = args.length > 0 ? Integer.parseInt(args[0]) : 36001;
        ServerSocket server = new ServerSocket(port);
        System.out.println("ESCUTANDO " + port);
        System.out.flush();
        Socket socket = server.accept();
        OutputStream out = socket.getOutputStream();
        out.write(Protocol.initialCommands(Protocol.presetPayload(0), true));
        out.flush();
        InputStream in = socket.getInputStream();
        int status = 0, jpeg = 0, i420 = 0, audio = 0;
        long audioBytes = 0;
        String lastStatus = "";
        try {
            while (true) {
                Protocol.Header h = Protocol.parseHeader(
                        Protocol.readExact(in, Protocol.HEADER_SIZE));
                byte[] payload = Protocol.readExact(in, h.payloadBytes);
                switch (h.codec) {
                    case Protocol.CODEC_STATUS:
                        status++;
                        lastStatus = Protocol.statusText(payload);
                        System.out.println("STATUS " + lastStatus);
                        break;
                    case Protocol.CODEC_JPEG:
                        jpeg++;
                        if (h.width != 640 || h.height != 480) {
                            throw new AssertionError("jpeg dims " + h.width + "x" + h.height);
                        }
                        if (payload.length < 2
                                || (payload[0] & 0xFF) != 0xFF || (payload[1] & 0xFF) != 0xD8) {
                            throw new AssertionError("jpeg sem assinatura SOI");
                        }
                        break;
                    case Protocol.CODEC_I420:
                        i420++;
                        if (payload.length != h.width * h.height * 3 / 2) {
                            throw new AssertionError("i420 tamanho");
                        }
                        break;
                    case Protocol.CODEC_AUDIO:
                        audio++;
                        audioBytes += payload.length;
                        if (!Protocol.isValidAudio(h.quality, h.height, payload.length)) {
                            throw new AssertionError("audio invalido no stream");
                        }
                        break;
                    default:
                        throw new AssertionError("codec desconhecido " + h.codec);
                }
            }
        } catch (Exception e) {
            System.out.println("FIM " + e.getMessage());
        }
        System.out.println("RESUMO status=" + status + " jpeg=" + jpeg
                + " i420=" + i420 + " audio=" + audio + " audioBytes=" + audioBytes
                + " ultimoStatus=" + lastStatus);
        boolean ok = status == 4 && jpeg == 30 && i420 == 2 && audio == 20
                && "SAFE_TO_UNLOAD".equals(lastStatus);
        System.out.println(ok ? "TESTE OK" : "TESTE FALHOU");
        socket.close();
        server.close();
        if (!ok) System.exit(1);
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("esperado <" + expected + "> veio <" + actual + ">");
        }
    }
}
