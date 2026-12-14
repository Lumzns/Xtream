package br.xtream.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Gravacao MP4 (H.264 + AAC) via MediaCodec/MediaMuxer.
 *
 * Video: frames JPEG ja decodificados (Bitmap) sao convertidos para
 * YUV420 e codificados em H.264. Audio: PCM do Xbox convertido para
 * 48 kHz/16 bits estereo e codificado em AAC.
 * Timestamps vem da chegada dos pacotes (relativos ao botao REC);
 * o audio usa relogio de amostras ancorado na primeira chegada,
 * com correcao se houver buraco maior que 200 ms.
 *
 * Destino: Movies/360Stream (MediaStore no Android 10+, arquivo
 * direto nas versoes antigas).
 */
public final class Mp4Recorder {
    public interface Listener {
        void onFinished(String displayName);
        void onError(String message);
    }

    private static final int AUDIO_RATE = 48000;
    private static final int AUDIO_CHANNELS = 2;

    private static final class Event {
        static final int VIDEO = 1;
        static final int AUDIO = 2;
        int type;
        Bitmap bitmap;
        byte[] pcm;
        int sampleRate;
        int bits;
        long ptsUs;
    }

    private static final class PendingSample {
        int track;
        byte[] data;
        MediaCodec.BufferInfo info;
    }

    private final ArrayBlockingQueue<Event> queue = new ArrayBlockingQueue<Event>(240);
    private volatile boolean recording = false;
    private volatile boolean stopping = false;
    private Thread thread;
    private Listener listener;
    private int width;
    private int height;
    private int fps;
    private volatile long droppedVideo = 0;
    private volatile long startedAtMs = 0;

    // Estado usado so na thread de gravacao.
    private MediaCodec videoCodec;
    private MediaCodec audioCodec;
    private MediaMuxer muxer;
    private int videoTrack = -1;
    private int audioTrack = -1;
    private boolean muxerStarted = false;
    private final List<PendingSample> pending = new ArrayList<PendingSample>();
    private long basePtsUs = -1;
    private long lastVideoPtsUs = -1;
    private long lastAudioPtsUs = -1;
    private long audioSamplesWritten = 0;
    private long audioClockOffsetUs = -1;
    private int videoColorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar;
    private Context appContext;
    private Uri mediaUri;
    private ParcelFileDescriptor pfd;
    private File outFile;
    private String displayName;

    public boolean isRecording() {
        return recording;
    }

    public long droppedVideoFrames() {
        return droppedVideo;
    }

    public long elapsedMs() {
        return recording ? System.currentTimeMillis() - startedAtMs : 0;
    }

    public boolean start(Context context, int w, int h, int fpsHint, Listener l) {
        if (recording) return false;
        // H.264 pede dimensoes pares.
        width = Math.max(16, w & ~1);
        height = Math.max(16, h & ~1);
        fps = fpsHint > 45 ? 60 : 30;
        listener = l;
        // Contexto ja localizado pelo chamador (idioma da UI); guardar
        // como veio para as mensagens de erro sairem no mesmo idioma.
        appContext = context;
        // Reseta TODO o estado da gravacao anterior. Sem isso, a segunda
        // gravacao reutilizava muxerStarted/tracks antigos e o MediaMuxer
        // novo (nunca iniciado) lancava "Can't write, muxer is not started".
        videoCodec = null;
        audioCodec = null;
        muxer = null;
        videoTrack = -1;
        audioTrack = -1;
        muxerStarted = false;
        pending.clear();
        basePtsUs = -1;
        lastVideoPtsUs = -1;
        lastAudioPtsUs = -1;
        audioSamplesWritten = 0;
        audioClockOffsetUs = -1;
        mediaUri = null;
        pfd = null;
        outFile = null;
        displayName = null;
        queue.clear();
        droppedVideo = 0;
        stopping = false;
        recording = true;
        startedAtMs = System.currentTimeMillis();
        thread = new Thread(new Runnable() {
            @Override public void run() {
                runLoop();
            }
        }, "gravador-mp4");
        thread.start();
        return true;
    }

    public void offerVideo(Bitmap bitmap, long ptsUs) {
        if (!recording || stopping || bitmap == null) return;
        Event e = new Event();
        e.type = Event.VIDEO;
        e.bitmap = bitmap;
        e.ptsUs = ptsUs;
        if (!queue.offer(e)) {
            // Fila cheia: descarta o frame mais antigo de video e tenta de novo.
            Event old = queue.poll();
            if (old != null && old.type == Event.VIDEO) droppedVideo++;
            if (!queue.offer(e)) droppedVideo++;
        }
    }

    public void offerAudio(byte[] pcm, int sampleRate, int bits, long ptsUs) {
        if (!recording || stopping || pcm == null || pcm.length == 0) return;
        Event e = new Event();
        e.type = Event.AUDIO;
        e.pcm = pcm;
        e.sampleRate = sampleRate;
        e.bits = bits;
        e.ptsUs = ptsUs;
        if (!queue.offer(e)) {
            queue.poll();
            queue.offer(e);
        }
    }

    /** Pede a finalizacao; o Listener avisa quando o MP4 estiver pronto (ou falhar). */
    public void stop() {
        if (!recording) return;
        stopping = true;
    }

    private void runLoop() {
        String error = null;
        try {
            openDestination();
            setupCodecs();
            boolean eosSent = false;
            boolean videoEos = false;
            boolean audioEos = false;
            while (!videoEos || !audioEos) {
                Event e = queue.poll(50, TimeUnit.MILLISECONDS);
                if (e != null) {
                    if (basePtsUs < 0) basePtsUs = e.ptsUs;
                    if (e.type == Event.VIDEO) {
                        feedVideo(e);
                    } else {
                        feedAudio(e);
                    }
                }
                if (stopping && queue.isEmpty() && !eosSent) {
                    signalEos(videoCodec);
                    signalEos(audioCodec);
                    eosSent = true;
                }
                videoEos |= drain(videoCodec, true);
                audioEos |= drain(audioCodec, false);
                if (!stopping && e == null) {
                    // Nada a fazer; continua esperando pacotes.
                }
                if (eosSent && videoEos && audioEos) break;
            }
            if (muxerStarted) {
                muxer.stop();
            } else {
                error = appContext.getString(R.string.rec_no_frames);
            }
        } catch (Exception ex) {
            error = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        } finally {
            cleanup(error == null);
            recording = false;
            stopping = false;
            Listener l = listener;
            if (l != null) {
                if (error == null) l.onFinished(displayName);
                else l.onError(error);
            }
        }
    }

    private void openDestination() throws IOException {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        displayName = "360Stream-" + stamp + ".mp4";
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, displayName);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/360Stream");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            ContentResolver resolver = appContext.getContentResolver();
            mediaUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (mediaUri == null) throw new IOException(appContext.getString(R.string.rec_gallery_create_failed));
            pfd = resolver.openFileDescriptor(mediaUri, "rw");
            if (pfd == null) throw new IOException(appContext.getString(R.string.rec_open_failed));
            muxer = new MediaMuxer(pfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } else {
            File movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
            File dir = new File(movies, "360Stream");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException(appContext.getString(R.string.rec_folder_create_failed));
            }
            outFile = new File(dir, displayName);
            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        }
    }

    private void setupCodecs() throws IOException {
        MediaFormat videoFormat = MediaFormat.createVideoFormat("video/avc", width, height);
        videoColorFormat = chooseColorFormat();
        videoFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, videoColorFormat);
        int bitrate = (int) Math.max(800000, Math.min(6000000,
                (long) width * height * fps * 0.12));
        videoFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        videoFormat.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        videoFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        videoCodec = MediaCodec.createEncoderByType("video/avc");
        videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        videoCodec.start();

        MediaFormat audioFormat = MediaFormat.createAudioFormat(
                "audio/mp4a-latm", AUDIO_RATE, AUDIO_CHANNELS);
        audioFormat.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
        audioFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        audioFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        audioCodec = MediaCodec.createEncoderByType("audio/mp4a-latm");
        audioCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        audioCodec.start();
    }

    private int chooseColorFormat() {
        try {
            MediaCodec probe = MediaCodec.createEncoderByType("video/avc");
            MediaCodecInfo.CodecCapabilities caps = probe.getCodecInfo()
                    .getCapabilitiesForType("video/avc");
            probe.release();
            boolean semi = false, planar = false, flexible = false;
            for (int f : caps.colorFormats) {
                if (f == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) semi = true;
                if (f == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) planar = true;
                if (f == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) flexible = true;
            }
            if (semi) return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar;
            if (planar) return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar;
            if (flexible) return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
        } catch (Exception ignored) {
        }
        return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar;
    }

    private void feedVideo(Event e) throws IOException {
        Bitmap bmp = e.bitmap;
        if (bmp.getWidth() != width || bmp.getHeight() != height) {
            bmp = Bitmap.createScaledBitmap(bmp, width, height, true);
        }
        long pts = Math.max(0, e.ptsUs - basePtsUs);
        if (pts <= lastVideoPtsUs) pts = lastVideoPtsUs + 1000;
        int index = dequeueInput(videoCodec, 250);
        if (index < 0) {
            droppedVideo++;
            return;
        }
        if (videoColorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                && Build.VERSION.SDK_INT >= 21) {
            Image image = videoCodec.getInputImage(index);
            if (image != null) {
                fillImage(image, bmp);
                videoCodec.queueInputBuffer(index, 0, 0, pts, 0);
            } else {
                videoCodec.queueInputBuffer(index, 0, 0, pts, 0);
                droppedVideo++;
                return;
            }
        } else {
            ByteBuffer buf = inputBuffer(videoCodec, index);
            buf.clear();
            fillYuvBuffer(buf, bmp,
                    videoColorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
            videoCodec.queueInputBuffer(index, 0, buf.position(), pts, 0);
        }
        lastVideoPtsUs = pts;
    }

    private void feedAudio(Event e) throws IOException {
        byte[] pcm48 = convertTo48k16(e.pcm, e.sampleRate, e.bits);
        if (pcm48.length == 0) return;
        long arrival = Math.max(0, e.ptsUs - basePtsUs);
        if (audioClockOffsetUs < 0) {
            audioClockOffsetUs = arrival;
        }
        long expected = audioClockOffsetUs + audioSamplesWritten * 1000000L / AUDIO_RATE;
        if (arrival - expected > 200000) {
            // Buraco no audio (troca de driver/cena): realinha com o video.
            audioClockOffsetUs += (arrival - expected);
            expected = arrival;
        }
        int offset = 0;
        while (offset < pcm48.length) {
            int index = dequeueInput(audioCodec, 250);
            if (index < 0) return; // descarta o resto deste pacote
            ByteBuffer buf = inputBuffer(audioCodec, index);
            buf.clear();
            int chunk = Math.min(buf.capacity(), pcm48.length - offset);
            chunk -= chunk % 4; // amostras estereo de 16 bits
            if (chunk <= 0) {
                audioCodec.queueInputBuffer(index, 0, 0, expected, 0);
                return;
            }
            buf.put(pcm48, offset, chunk);
            long pts = audioClockOffsetUs + audioSamplesWritten * 1000000L / AUDIO_RATE;
            if (pts <= lastAudioPtsUs && lastAudioPtsUs >= 0) pts = lastAudioPtsUs + 1000;
            audioCodec.queueInputBuffer(index, 0, chunk, pts, 0);
            lastAudioPtsUs = pts;
            audioSamplesWritten += chunk / 4;
            offset += chunk;
        }
    }

    /** Converte PCM estereo (8/16 bits, 12/24/44.1/48 kHz) para 48 kHz/16 bits. */
    static byte[] convertTo48k16(byte[] pcm, int sampleRate, int bits) {
        int bytesPerSample = bits == 8 ? 1 : 2;
        int frames = pcm.length / (2 * bytesPerSample);
        if (frames == 0) return new byte[0];
        int outFrames = (int) ((long) frames * AUDIO_RATE / sampleRate);
        if (outFrames == 0) outFrames = 1;
        byte[] out = new byte[outFrames * 4];
        for (int i = 0; i < outFrames; i++) {
            double srcPos = (double) i * sampleRate / AUDIO_RATE;
            int src = (int) srcPos;
            if (src >= frames) src = frames - 1;
            int next = Math.min(frames - 1, src + 1);
            double frac = srcPos - src;
            for (int ch = 0; ch < 2; ch++) {
                int a = sampleAt(pcm, src, ch, bits);
                int b = sampleAt(pcm, next, ch, bits);
                int v = (int) Math.round(a + (b - a) * frac);
                if (v > 32767) v = 32767;
                if (v < -32768) v = -32768;
                int o = i * 4 + ch * 2;
                out[o] = (byte) (v & 0xFF);
                out[o + 1] = (byte) ((v >> 8) & 0xFF);
            }
        }
        return out;
    }

    private static int sampleAt(byte[] pcm, int frame, int channel, int bits) {
        if (bits == 8) {
            int v = (pcm[frame * 2 + channel] & 0xFF) - 128;
            return v << 8;
        }
        int o = frame * 4 + channel * 2;
        return (short) ((pcm[o] & 0xFF) | (pcm[o + 1] << 8));
    }

    private int dequeueInput(MediaCodec codec, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            int index = codec.dequeueInputBuffer(10000);
            if (index >= 0) return index;
            drainQuiet(codec);
            if (System.currentTimeMillis() >= deadline) return -1;
        }
    }

    private void drainQuiet(MediaCodec codec) {
        try {
            drain(codec, codec == videoCodec);
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private ByteBuffer inputBuffer(MediaCodec codec, int index) {
        if (Build.VERSION.SDK_INT >= 21) {
            return codec.getInputBuffer(index);
        }
        return codec.getInputBuffers()[index];
    }

    @SuppressWarnings("deprecation")
    private ByteBuffer outputBuffer(MediaCodec codec, int index) {
        if (Build.VERSION.SDK_INT >= 21) {
            return codec.getOutputBuffer(index);
        }
        return codec.getOutputBuffers()[index];
    }

    private void signalEos(MediaCodec codec) {
        try {
            int index = dequeueInput(codec, 500);
            if (index >= 0) {
                long pts = codec == videoCodec
                        ? Math.max(0, lastVideoPtsUs + 1000)
                        : Math.max(0, lastAudioPtsUs + 1000);
                codec.queueInputBuffer(index, 0, 0, pts,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
        } catch (Exception ignored) {
        }
    }

    /** @return true quando o fim do fluxo (EOS) deste codec foi recebido. */
    private boolean drain(MediaCodec codec, boolean isVideo) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int index = codec.dequeueOutputBuffer(info, 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return false;
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat format = codec.getOutputFormat();
                if (isVideo) {
                    videoTrack = muxer.addTrack(format);
                } else {
                    audioTrack = muxer.addTrack(format);
                }
                if (videoTrack >= 0 && audioTrack >= 0 && !muxerStarted) {
                    muxer.start();
                    muxerStarted = true;
                    for (PendingSample p : pending) {
                        writeSample(p.track, ByteBuffer.wrap(p.data), p.info);
                    }
                    pending.clear();
                }
            } else if (index >= 0) {
                ByteBuffer buf = outputBuffer(codec, index);
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (buf != null && info.size > 0
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    int track = isVideo ? videoTrack : audioTrack;
                    if (muxerStarted && track >= 0) {
                        writeSample(track, buf, info);
                    } else if (track >= 0) {
                        PendingSample p = new PendingSample();
                        p.track = track;
                        p.data = new byte[info.size];
                        buf.get(p.data);
                        p.info = new MediaCodec.BufferInfo();
                        p.info.set(0, info.size, info.presentationTimeUs, info.flags);
                        pending.add(p);
                    }
                }
                codec.releaseOutputBuffer(index, false);
                if (eos) return true;
            }
        }
    }

    private void writeSample(int track, ByteBuffer buf, MediaCodec.BufferInfo info) {
        MediaCodec.BufferInfo copy = new MediaCodec.BufferInfo();
        copy.set(info.offset, info.size, info.presentationTimeUs, info.flags);
        muxer.writeSampleData(track, buf, copy);
    }

    private void fillYuvBuffer(ByteBuffer buf, Bitmap bmp, boolean semiPlanar) {
        int w = width, h = height;
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        byte[] yPlane = new byte[w * h];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            yPlane[i] = (byte) clamp(((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
        }
        buf.put(yPlane);
        if (semiPlanar) {
            // NV12: U e V intercalados.
            for (int j = 0; j < h; j += 2) {
                for (int i = 0; i < w; i += 2) {
                    int c = pixels[j * w + i];
                    int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                    buf.put((byte) clamp(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128));
                    buf.put((byte) clamp(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128));
                }
            }
        } else {
            // I420: plano U depois plano V.
            byte[] u = new byte[(w / 2) * (h / 2)];
            byte[] v = new byte[(w / 2) * (h / 2)];
            int k = 0;
            for (int j = 0; j < h; j += 2) {
                for (int i = 0; i < w; i += 2) {
                    int c = pixels[j * w + i];
                    int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                    u[k] = (byte) clamp(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                    v[k] = (byte) clamp(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
                    k++;
                }
            }
            buf.put(u);
            buf.put(v);
        }
    }

    private void fillImage(Image image, Bitmap bmp) {
        int w = width, h = height;
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        int yRow = planes[0].getRowStride();
        int yPix = planes[0].getPixelStride();
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int c = pixels[j * w + i];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                yBuf.put(j * yRow + i * yPix,
                        (byte) clamp(((66 * r + 129 * g + 25 * b + 128) >> 8) + 16));
            }
        }
        for (int p = 1; p <= 2; p++) {
            ByteBuffer buf = planes[p].getBuffer();
            int row = planes[p].getRowStride();
            int pix = planes[p].getPixelStride();
            for (int j = 0; j < h / 2; j++) {
                for (int i = 0; i < w / 2; i++) {
                    int c = pixels[(j * 2) * w + i * 2];
                    int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                    int value = p == 1
                            ? clamp(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128)
                            : clamp(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
                    buf.put(j * row + i * pix, (byte) value);
                }
            }
        }
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    private void cleanup(boolean success) {
        try { if (videoCodec != null) { videoCodec.stop(); videoCodec.release(); } } catch (Exception ignored) {}
        try { if (audioCodec != null) { audioCodec.stop(); audioCodec.release(); } } catch (Exception ignored) {}
        try { if (muxer != null) muxer.release(); } catch (Exception ignored) {}
        try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        if (mediaUri != null) {
            ContentResolver resolver = appContext.getContentResolver();
            if (success) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                try { resolver.update(mediaUri, values, null, null); } catch (Exception ignored) {}
            } else {
                try { resolver.delete(mediaUri, null, null); } catch (Exception ignored) {}
            }
        }
        if (!success && outFile != null) {
            try { outFile.delete(); } catch (Exception ignored) {}
        }
    }
}
