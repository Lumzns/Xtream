import br.kaua.stream360.Mp4Recorder;
import java.lang.reflect.Method;
public class TestAudio {
  public static void main(String[] a) throws Exception {
    Method m = Mp4Recorder.class.getDeclaredMethod("convertTo48k16", byte[].class, int.class, int.class);
    m.setAccessible(true);
    byte[] pcm48 = new byte[512*4];
    byte[] out = (byte[]) m.invoke(null, pcm48, 48000, 16);
    System.out.println("48k16: " + pcm48.length + " -> " + out.length);
    byte[] pcm24 = new byte[256*4];
    out = (byte[]) m.invoke(null, pcm24, 24000, 16);
    System.out.println("24k16: " + pcm24.length + " -> " + out.length);
    byte[] pcm8 = new byte[512*2];
    java.util.Arrays.fill(pcm8, (byte)128);
    out = (byte[]) m.invoke(null, pcm8, 48000, 8);
    System.out.println("48k8 silencio: " + pcm8.length + " -> " + out.length + " primeiro=" + out[0] + "," + out[1]);
    byte[] pcm441 = new byte[470*4];
    out = (byte[]) m.invoke(null, pcm441, 44100, 16);
    System.out.println("44.1k16: " + pcm441.length + " -> " + out.length);
  }
}
