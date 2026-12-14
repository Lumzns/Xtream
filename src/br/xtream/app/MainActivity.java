package br.xtream.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * 360Stream no celular: receptor do Xbox360Stream.xex (porta TCP 36000),
 * portado do viewer de PC (PERFORMER-AV v38). Interface traduzida
 * (ingles padrao, portugues e espanhol; ver res/values*), botoes
 * grandes embaixo.
 */
public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView ipView;
    private TextView statusView;
    private TextView statsView;
    private TextView logView;
    private ScrollView logScroll;
    private ImageView preview;
    private Button recButton;
    private Button audioButton;
    private Button unloadButton;
    private Button pauseButton;
    private Button languageButton;
    private Button updateButton;
    private boolean updateDialogShowing = false;
    private final Button[] presetButtons = new Button[8];
    private volatile String currentIp;
    private Bitmap lastBitmap;
    private boolean recFinishing = false;
    // Estado do status para redesenhar no idioma novo sem perder a tela.
    private static final int ST_WAITING = 0;
    private static final int ST_CONNECTED = 1;
    private static final int ST_CLOSING = 2;
    private static final int ST_SAFE = 3;
    private static final int ST_ERROR = 4;
    private volatile int statusKind = ST_WAITING;
    private volatile String statusArg = "";
    private volatile int statusColor = Color.rgb(255, 193, 7);

    private volatile boolean running = false;
    private volatile Socket client;
    private volatile ServerSocket serverSocket;
    private final Object sendLock = new Object();
    private volatile int presetIndex = 0;
    private volatile boolean audioEnabled = true;
    private volatile boolean connected = false;
    private volatile boolean safeToUnload = false;
    private volatile boolean paused = false;
    private volatile long lastFrameMs = 0;


    private final Mp4Recorder recorder = new Mp4Recorder();
    private volatile long recStartNs = 0;
    private volatile int lastWidth = 640;
    private volatile int lastHeight = 480;

    // Estatisticas (thread de rede escreve, UI le).
    private volatile long statFrames = 0;
    private volatile long statBytes = 0;
    private volatile long statWindowStartMs = System.currentTimeMillis();
    private volatile double statFps = 0;
    private volatile double statMbps = 0;
    private volatile long statDrops = 0;
    private volatile String statResolution = "-";

    // Audio ao vivo.
    private final ArrayBlockingQueue<byte[]> audioQueue = new ArrayBlockingQueue<byte[]>(24);
    private volatile int audioRate = 48000;
    private volatile int audioBits = 16;
    private AudioTrack audioTrack;
    private Thread audioThread;
    private final Map<Long, long[]> drivers = new HashMap<Long, long[]>(); // id -> {rms, peak, lastSeenMs}

    private PowerManager.WakeLock wakeLock;
    private final List<String> logLines = new ArrayList<String>();

    // ------------------------------------------------------------- Idioma
    // Padrao: idioma do celular (pt -> portugues, es -> espanhol, resto
    // ingles). O botao no cabecalho permite fixar um idioma; a escolha
    // fica salva e vale na proxima abertura.

    private Resources locRes;

    private String languagePref() {
        return getSharedPreferences("xtream", MODE_PRIVATE)
                .getString("language", "auto");
    }

    private Context localizedContext() {
        String lang = languagePref();
        if ("auto".equals(lang)) return this;
        Locale locale = "pt".equals(lang) ? new Locale("pt", "BR") : new Locale(lang);
        Configuration config = new Configuration(getResources().getConfiguration());
        config.setLocale(locale);
        return createConfigurationContext(config);
    }

    private Resources loc() {
        if (locRes == null) locRes = localizedContext().getResources();
        return locRes;
    }

    private String s(int id, Object... args) {
        return loc().getString(id, args);
    }

    private String presetLabel(int idx) {
        int[] ids = {R.string.preset_dynamic, R.string.preset_640_30,
                R.string.preset_640_60, R.string.preset_light,
                R.string.preset_quality_30, R.string.preset_quality_60,
                R.string.preset_very_light, R.string.preset_potato};
        return s(ids[idx]);
    }

    private String languageShort() {
        String lang = languagePref();
        if ("pt".equals(lang)) return "PT";
        if ("en".equals(lang)) return "EN";
        if ("es".equals(lang)) return "ES";
        return s(R.string.language_auto_short);
    }

    private void showLanguageDialog() {
        final String[] values = {"auto", "en", "pt", "es"};
        String[] options = {s(R.string.language_auto), "English",
                "Portugu\u00eas", "Espa\u00f1ol"};
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(languagePref())) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(s(R.string.language_title))
                .setSingleChoiceItems(options, checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                SharedPreferences.Editor ed =
                                        getSharedPreferences("xtream", MODE_PRIVATE).edit();
                                ed.putString("language", values[which]);
                                ed.apply();
                                locRes = null;
                                rebuildUi();
                                log(s(R.string.language_changed, languageShort()));
                            }
                        })
                .show();
    }

    /** "O que ha de novo": uma vez por versao, na primeira abertura. */
    private void maybeShowWhatsNew() {
        SharedPreferences prefs = getSharedPreferences("xtream", MODE_PRIVATE);
        if (prefs.getInt("last_seen_version", 0) >= 5) return;
        prefs.edit().putInt("last_seen_version", 5).apply();
        new AlertDialog.Builder(this)
                .setTitle(s(R.string.whats_new_title))
                .setMessage(s(R.string.whats_new_body))
                .setPositiveButton(s(R.string.whats_new_close), null)
                .show();
    }


    // ------------------------------------------------- Aviso de atualizacao
    // Ao abrir, no maximo 1x/dia; o botao "Verificar
    // atualizacao" (texto claro, abaixo do IP) verifica na hora.
    // Consulta a release publica mais recente no GitHub (sem conta).
    // Falha de rede na checagem automatica e silenciosa.

    private String currentVersion() {
        try {
            return getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.1.3";
        }
    }

    private void maybeCheckUpdate(final boolean manual) {
        final SharedPreferences prefs =
                getSharedPreferences("xtream", MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!manual && now - prefs.getLong("last_update_check_ms", 0)
                < 24L * 60 * 60 * 1000) {
            return;
        }
        prefs.edit().putLong("last_update_check_ms", now).apply();
        if (manual) toast(s(R.string.update_checking));
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final UpdateChecker.Release release =
                            UpdateChecker.fetchLatest();
                    final String current = currentVersion();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            onUpdateResult(release, current, manual);
                        }
                    });
                } catch (Exception e) {
                    if (manual) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                toast(s(R.string.update_failed));
                            }
                        });
                    }
                }
            }
        }, "verifica-atualizacao").start();
    }

    private void onUpdateResult(final UpdateChecker.Release release,
                                final String current, boolean manual) {
        if (isFinishing()) return;
        if (!UpdateChecker.isNewer(release.tag, current)) {
            if (manual) toast(s(R.string.update_up_to_date, current));
            return;
        }
        log(s(R.string.update_log_available, release.tag, current));
        SharedPreferences prefs = getSharedPreferences("xtream", MODE_PRIVATE);
        if (!manual && release.tag.equals(
                prefs.getString("update_dismissed_tag", ""))) {
            return; // ja tocou "Depois" nesta versao; botao mostra de novo
        }
        if (updateDialogShowing || recorder.isRecording()) return;
        updateDialogShowing = true;
        String summary = UpdateChecker.summarize(release.body, 600);
        new AlertDialog.Builder(this)
                .setTitle(s(R.string.update_available_title, release.tag))
                .setMessage(s(R.string.update_available_body,
                        release.tag, current, summary))
                .setPositiveButton(s(R.string.update_download),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                updateDialogShowing = false;
                                try {
                                    startActivity(new Intent(Intent.ACTION_VIEW,
                                            Uri.parse(release.htmlUrl)));
                                } catch (Exception ignored) {}
                            }
                        })
                .setNegativeButton(s(R.string.update_later),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                updateDialogShowing = false;
                                getSharedPreferences("xtream", MODE_PRIVATE)
                                        .edit()
                                        .putString("update_dismissed_tag", release.tag)
                                        .apply();
                            }
                        })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) {
                        updateDialogShowing = false;
                    }
                })
                .show();
    }

    /** Reconstroi a tela no idioma novo, mantendo conexao e estado. */
    private void rebuildUi() {
        buildUi();
        refreshIp();
        renderStatus();
        synchronized (logLines) {
            StringBuilder sb = new StringBuilder();
            for (String line : logLines) sb.append(line).append('\n');
            logView.setText(sb.toString());
        }
        if (lastBitmap != null) preview.setImageBitmap(lastBitmap);
    }

    /** Traduz as mensagens tecnicas do Protocol (sem acento, p/ testes). */
    private String translateError(String message) {
        if (message == null) return "";
        if (message.equals("Cabecalho curto demais")) return s(R.string.err_header_short);
        if (message.equals("Xbox desconectou")) return s(R.string.err_xbox_disconnected);
        if (message.startsWith("Magic invalido: ")) {
            return s(R.string.err_invalid_magic, message.substring(16));
        }
        if (message.startsWith("Payload invalido: ")) {
            return s(R.string.err_invalid_payload, message.substring(18));
        }
        return message;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        refreshIp();
        log(s(R.string.log_welcome));
        log(s(R.string.log_put_ip));
        maybeShowWhatsNew();
        maybeCheckUpdate(false);
        running = true;
        new Thread(new Runnable() {
            @Override public void run() { serverLoop(); }
        }, "servidor-36000").start();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "360Stream:stream");
            wakeLock.setReferenceCounted(false);
        }
        startAudioThread();
        ui.postDelayed(statsTicker, 1000);
    }

    @Override
    protected void onDestroy() {
        running = false;
        if (recorder.isRecording()) recorder.stop();
        closeClient();
        ServerSocket ss = serverSocket;
        serverSocket = null;
        if (ss != null) { try { ss.close(); } catch (IOException ignored) {} }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ UI

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // Paleta do Xtream.
    private static final int C_BG = Color.rgb(11, 18, 32);        // #0B1220
    private static final int C_CARD = Color.rgb(19, 30, 51);      // #131E33
    private static final int C_STROKE = Color.rgb(36, 54, 90);    // #24365A
    private static final int C_GREEN = Color.rgb(82, 176, 67);    // #52B043
    private static final int C_GREEN_DARK = Color.rgb(46, 125, 50);
    private static final int C_RED = Color.rgb(198, 40, 40);
    private static final int C_TEXT = Color.rgb(237, 243, 236);
    private static final int C_MUTED = Color.rgb(147, 167, 196);
    private static final int C_AMBER = Color.rgb(255, 193, 7);
    private static final int C_CHIP = Color.rgb(27, 40, 66);

    private GradientDrawable rounded(int bg, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(bg);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private void setButtonColor(Button b, int bg) {
        b.setBackground(rounded(bg, 16, 0));
    }

    private Button bigButton(String text, int bg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(bg, 16, 0));
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        ScrollView contentScroll = new ScrollView(this);
        contentScroll.addView(content);
        root.addView(contentScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Cabecalho: nome + selo de versao.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("Xtream", 26, C_TEXT, true);
        header.addView(title);
        TextView badge = label(s(R.string.version_badge), 12, Color.WHITE, true);
        badge.setBackground(rounded(C_GREEN_DARK, 10, 0));
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.setMargins(dp(10), 0, 0, 0);
        header.addView(badge, badgeLp);
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        languageButton = bigButton("\uD83C\uDF10 " + languageShort(), C_CHIP);
        languageButton.setTextSize(13);
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        langLp.setMargins(dp(4), dp(2), dp(2), dp(2));
        languageButton.setLayoutParams(langLp);
        languageButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLanguageDialog(); }
        });
        header.addView(languageButton);
        content.addView(header);

        ipView = label(s(R.string.phone_ip_placeholder), 22, Color.WHITE, true);
        ipView.setGravity(Gravity.CENTER);
        ipView.setBackground(rounded(C_CARD, 14, C_GREEN_DARK));
        ipView.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        ipLp.setMargins(0, dp(8), 0, 0);
        ipView.setLayoutParams(ipLp);
        ipView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copyIp(); }
        });
        content.addView(ipView);
        TextView ipHint = label(s(R.string.ip_tap_copy), 12, C_MUTED, false);
        ipHint.setGravity(Gravity.CENTER);
        ipHint.setPadding(0, dp(3), 0, 0);
        content.addView(ipHint);

        // Botao com texto claro (emoji sozinho ninguem entende):
        // "Verificar atualizacao" / "Check for updates" /
        // "Buscar actualizaciones", largo e logo abaixo do IP.
        updateButton = bigButton(s(R.string.update_check), C_CHIP);
        updateButton.setTextSize(15);
        LinearLayout.LayoutParams updLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        updLp.setMargins(dp(4), dp(8), dp(4), dp(2));
        updateButton.setLayoutParams(updLp);
        updateButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { maybeCheckUpdate(true); }
        });
        content.addView(updateButton);

        statusView = label(s(R.string.status_waiting), 15, C_AMBER, true);
        statusView.setBackground(rounded(C_CARD, 12, C_STROKE));
        statusView.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(0, dp(8), 0, dp(8));
        content.addView(statusView, statusLp);

        // Preview em cartao, proporcao 4:3.
        LinearLayout previewCard = new LinearLayout(this);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setBackground(rounded(C_CARD, 18, C_STROKE));
        previewCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        preview = new ImageView(this);
        preview.setBackgroundColor(Color.BLACK);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int previewH = (screenW - dp(36)) * 3 / 4;
        preview.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, previewH));
        previewCard.addView(preview);
        content.addView(previewCard);

        statsView = label(s(R.string.no_signal), 13, C_MUTED, false);
        statsView.setGravity(Gravity.CENTER);
        statsView.setPadding(0, dp(6), 0, dp(2));
        content.addView(statsView);

        // Presets como chips (2 colunas): dinamico, equilibrado, qualidade,
        // 60 FPS, leve, muito leve e batata. Indices do protocolo sao
        // estaveis; esta e so a ordem de exibicao.
        final int[] displayOrder = {0, 1, 4, 2, 5, 3, 6, 7};
        for (int row = 0; row < 4; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int idx = displayOrder[row * 2 + col];
                Button b = bigButton(presetLabel(idx), C_CHIP);
                b.setTextSize(13);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
                lp.setMargins(dp(4), dp(3), dp(4), dp(3));
                b.setLayoutParams(lp);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { selectPreset(idx); }
                });
                presetButtons[idx] = b;
                line.addView(b);
            }
            content.addView(line);
        }
        markPreset();


        // Log visivel de verdade (antes dp(28) = uma linha so, ilegivel).
        logView = label("", 11, Color.rgb(110, 128, 155), false);
        logScroll = new ScrollView(this);
        logScroll.addView(logView);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(84));
        logLp.setMargins(dp(4), dp(2), dp(4), dp(2));
        content.addView(logScroll, logLp);

        // Botoes secundarios.
        LinearLayout line2 = new LinearLayout(this);
        line2.setOrientation(LinearLayout.HORIZONTAL);
        audioButton = bigButton(s(audioEnabled ? R.string.audio_on : R.string.audio_off), C_CHIP);
        audioButton.setLayoutParams(halfParams());
        audioButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleAudio(); }
        });
        line2.addView(audioButton);

        pauseButton = bigButton(s(paused ? R.string.resume : R.string.pause), C_CHIP);
        pauseButton.setLayoutParams(halfParams());
        pauseButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePause(); }
        });
        if (paused) setButtonColor(pauseButton, C_GREEN_DARK);
        line2.addView(pauseButton);
        root.addView(line2);

        LinearLayout line3 = new LinearLayout(this);
        line3.setOrientation(LinearLayout.HORIZONTAL);
        unloadButton = bigButton(s(R.string.prepare_close), Color.rgb(122, 90, 32));
        LinearLayout.LayoutParams unloadLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        unloadLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        unloadButton.setLayoutParams(unloadLp);
        unloadButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { prepareUnload(); }
        });
        line3.addView(unloadButton);

        root.addView(line3);

        // Botao grande embaixo.
        recButton = bigButton(s(recorder.isRecording() ? R.string.stop_recording
                : recFinishing ? R.string.finishing : R.string.record), C_RED);
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58));
        recLp.setMargins(dp(4), dp(4), dp(4), dp(2));
        recButton.setLayoutParams(recLp);
        recButton.setTextSize(22);
        recButton.setEnabled(!recFinishing);
        recButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleRecord(); }
        });
        root.addView(recButton);

        setContentView(root);
    }

    private LinearLayout.LayoutParams halfParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private void togglePause() {
        paused = !paused;
        pauseButton.setText(s(paused ? R.string.resume : R.string.pause));
        setButtonColor(pauseButton, paused ? C_GREEN_DARK : C_CHIP);
        if (paused) audioQueue.clear();
        log(s(paused ? R.string.paused_log : R.string.resumed_log));
    }


    private void markPreset() {
        for (int i = 0; i < presetButtons.length; i++) {
            if (presetButtons[i] != null) {
                boolean sel = i == presetIndex;
                presetButtons[i].setBackground(rounded(sel ? C_GREEN : C_CHIP, 21,
                        sel ? 0 : C_STROKE));
                presetButtons[i].setTextColor(sel ? Color.WHITE : C_MUTED);
            }
        }
    }

    private void setStatus(int kind, String arg, int color) {
        statusKind = kind;
        statusArg = arg != null ? arg : "";
        statusColor = color;
        ui.post(new Runnable() {
            @Override public void run() { renderStatus(); }
        });
    }

    private void renderStatus() {
        if (statusView == null) return;
        String text;
        switch (statusKind) {
            case ST_CONNECTED:
                text = "\u25cf " + s(R.string.status_connected, statusArg);
                break;
            case ST_CLOSING:
                text = "\u25cf " + s(R.string.status_closing);
                break;
            case ST_SAFE:
                text = s(R.string.status_safe_unload);
                break;
            case ST_ERROR: {
                String[] parts = statusArg.split("\\|", 2);
                int port = Protocol.PORT;
                String msg = statusArg;
                if (parts.length == 2) {
                    try { port = Integer.parseInt(parts[0]); } catch (NumberFormatException ignored) {}
                    msg = parts[1];
                }
                text = "\u25cf " + s(R.string.status_port_error, port, msg);
                break;
            }
            case ST_WAITING:
            default:
                text = s(R.string.status_waiting);
                break;
        }
        statusView.setText(text);
        statusView.setTextColor(statusColor);
    }

    private void log(final String message) {
        ui.post(new Runnable() {
            @Override public void run() {
                synchronized (logLines) {
                    logLines.add(message);
                    while (logLines.size() > 30) logLines.remove(0);
                    StringBuilder sb = new StringBuilder();
                    for (String line : logLines) sb.append(line).append('\n');
                    logView.setText(sb.toString());
                }
                logScroll.post(new Runnable() {
                    @Override public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }
                });
            }
        });
    }

    private void toast(final String message) {
        ui.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private final Runnable statsTicker = new Runnable() {
        @Override public void run() {
            if (!running) return;
            refreshIp();
            StringBuilder sb = new StringBuilder();
            if (connected) {
                sb.append(statResolution)
                        .append(" · ").append(String.format(Locale.US, "%.0f FPS", statFps))
                        .append(" · ").append(String.format(Locale.US, "%.1f Mbps", statMbps));
                if (statDrops > 0) sb.append(s(R.string.stat_drops, statDrops));
            } else {
                sb.append(s(R.string.no_signal));
            }
            if (paused) sb.append(s(R.string.stat_paused));
            if (recorder.isRecording()) {
                long s = recorder.elapsedMs() / 1000;
                sb.append(" · ● REC ").append(String.format(Locale.US, "%d:%02d", s / 60, s % 60));
                long dropped = recorder.droppedVideoFrames();
                if (dropped > 0) sb.append(s(R.string.stat_dropped_frames, dropped));
            }
            statsView.setText(sb.toString());
            ui.postDelayed(this, 500);
        }
    };

    private void copyIp() {
        String ip = currentIp != null ? currentIp : localIp();
        if (ip == null) {
            toast(s(R.string.no_network));
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("PC_IP", ip));
            toast(s(R.string.ip_copied, ip));
            log(s(R.string.ip_copied, ip));
        }
    }

    private void refreshIp() {
        final String ip = localIp();
        currentIp = ip;
        ui.post(new Runnable() {
            @Override public void run() {
                ipView.setText(ip != null
                        ? s(R.string.phone_ip, ip)
                        : s(R.string.no_network));
            }
        });
    }

    private String localIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip.startsWith("192.168.") || ip.startsWith("10.")
                                || ip.startsWith("172.")) {
                            return ip;
                        }
                        if (fallback == null) fallback = ip;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (fallback != null) return fallback;
        try {
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.getConnectionInfo() != null) {
                int ip = wm.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "."
                            + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------- Controles

    private void selectPreset(int idx) {
        if (idx == presetIndex && connected) return;
        presetIndex = idx;
        markPreset();
        if (recorder.isRecording()) {
            recorder.stop();
            log(s(R.string.recording_stopped_preset));
        }
        send(Protocol.presetPayload(idx));
        log(s(R.string.preset_log, presetLabel(idx))
                + (connected ? "" : s(R.string.preset_when_connected)));
    }

    private void toggleAudio() {
        audioEnabled = !audioEnabled;
        audioButton.setText(s(audioEnabled ? R.string.audio_on : R.string.audio_off));
        if (!audioEnabled) audioQueue.clear();
        send(new byte[]{(byte) (audioEnabled ? 'J' : 'K')});
        log(s(audioEnabled ? R.string.audio_on_log : R.string.audio_off_log));
    }

    private void prepareUnload() {
        if (!connected) {
            toast(s(R.string.xbox_not_connected));
            return;
        }
        safeToUnload = false;
        send(new byte[]{'X'});
        setStatus(ST_CLOSING, "", Color.rgb(255, 193, 7));
        log(s(R.string.close_request_log));
    }

    private void toggleRecord() {
        if (recorder.isRecording()) {
            recorder.stop();
            recFinishing = true;
            recButton.setText(s(R.string.finishing));
            recButton.setEnabled(false);
            return;
        }
        if (!connected) {
            toast(s(R.string.connect_first));
            return;
        }
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7);
            toast(s(R.string.allow_storage));
            return;
        }
        recStartNs = System.nanoTime();
        boolean ok = recorder.start(localizedContext(), lastWidth, lastHeight,
                (presetIndex == 2 || presetIndex == 5) ? 60 : 30, new Mp4Recorder.Listener() {
                    @Override public void onFinished(final String name) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                recFinishing = false;
                                recButton.setText(s(R.string.record));
                                recButton.setEnabled(true);
                                log(s(R.string.video_saved_log, name));
                                toast(s(R.string.video_saved_toast, name));
                            }
                        });
                    }

                    @Override public void onError(final String message) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                recFinishing = false;
                                recButton.setText(s(R.string.record));
                                recButton.setEnabled(true);
                                log(s(R.string.recording_error, message));
                                toast(s(R.string.recording_error, message));
                            }
                        });
                    }
                });
        if (ok) {
            recButton.setText(s(R.string.stop_recording));
            log(s(R.string.recording_mp4_log));
        } else {
            toast(s(R.string.recording_start_failed));
        }
    }

    private long recPtsUs() {
        return (System.nanoTime() - recStartNs) / 1000L;
    }

    private void send(byte[] payload) {
        synchronized (sendLock) {
            Socket s = client;
            if (s == null) return;
            try {
                OutputStream out = s.getOutputStream();
                out.write(payload);
                out.flush();
            } catch (IOException e) {
                log(s(R.string.send_command_failed, e.getMessage()));
            }
        }
    }

    // --------------------------------------------------------------- Servidor

    private void serverLoop() {
        while (running) {
            ServerSocket server = null;
            try {
                server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress("0.0.0.0", Protocol.PORT), 5);
                serverSocket = server;
                log(s(R.string.listening_log, Protocol.PORT));
                while (running) {
                    Socket socket = server.accept();
                    String from = socket.getInetAddress() != null
                            ? socket.getInetAddress().getHostAddress() : "?";
                    log(s(R.string.connection_accepted, from));
                    socket.setTcpNoDelay(true);
                    socket.setReceiveBufferSize(4 * 1024 * 1024);
                    try {
                        handleClient(socket);
                    } catch (RuntimeException e) {
                        log(s(R.string.unexpected_connection_error, String.valueOf(e)));
                        try { socket.close(); } catch (IOException ignored) {}
                    }
                }
            } catch (IOException e) {
                if (running) {
                    setStatus(ST_ERROR, Protocol.PORT + "|" + e.getMessage(), Color.RED);
                    log(s(R.string.server_error_log, e.getMessage()));
                }
            } finally {
                if (serverSocket == server) serverSocket = null;
                try { if (server != null) server.close(); } catch (IOException ignored) {}
            }
            if (running) {
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void handleClient(Socket socket) {
        client = socket;
        connected = true;
        safeToUnload = false;
        statDrops = 0;
        synchronized (drivers) { drivers.clear(); }
        if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire();
        String from = socket.getInetAddress() != null
                ? socket.getInetAddress().getHostAddress() : "?";
        lastFrameMs = System.currentTimeMillis();
        setStatus(ST_CONNECTED, from, Color.rgb(80, 220, 120));
        log(s(R.string.xbox_connected_log, from));
        try {
            OutputStream out = socket.getOutputStream();
            synchronized (sendLock) {
                out.write(Protocol.initialCommands(
                        Protocol.presetPayload(presetIndex), audioEnabled));
                out.flush();
            }
            InputStream in = socket.getInputStream();
            long lastFrameNo = -1;
            while (running) {
                byte[] headerBytes = Protocol.readExact(in, Protocol.HEADER_SIZE);
                Protocol.Header h = Protocol.parseHeader(headerBytes);
                byte[] payload = Protocol.readExact(in, h.payloadBytes);
                statBytes += Protocol.HEADER_SIZE + h.payloadBytes;

                if (h.codec == Protocol.CODEC_STATUS) {
                    onStatus(Protocol.statusText(payload));
                    continue;
                }
                if (h.codec == Protocol.CODEC_AUDIO) {
                    onAudio(h, payload);
                    continue;
                }
                if (h.codec != Protocol.CODEC_JPEG && h.codec != Protocol.CODEC_I420) {
                    throw new IOException(s(R.string.unknown_codec, h.codec));
                }
                if (lastFrameNo >= 0 && h.frameNo > lastFrameNo + 1) {
                    statDrops += h.frameNo - lastFrameNo - 1;
                }
                lastFrameNo = h.frameNo;
                lastFrameMs = System.currentTimeMillis();
                lastWidth = h.width;
                lastHeight = h.height;
                statResolution = h.width + "x" + h.height;
                onVideoFrame(h, payload);
                updateStatsWindow();
            }
        } catch (IOException e) {
            if (!safeToUnload) {
                log(s(R.string.disconnected_log, translateError(e.getMessage())));
            }
        } finally {
            connected = false;
            closeClient();
            if (recorder.isRecording()) {
                recorder.stop();
                log(s(R.string.recording_stopped_disconnect));
            }
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
            if (!safeToUnload) {
                setStatus(ST_WAITING, "", Color.rgb(255, 193, 7));
            }
            log(s(R.string.waiting_new_connection, Protocol.PORT));
        }
    }

    private void closeClient() {
        Socket s = client;
        client = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private void updateStatsWindow() {
        statFrames++;
        long now = System.currentTimeMillis();
        long dt = now - statWindowStartMs;
        if (dt >= 1000) {
            statFps = statFrames * 1000.0 / dt;
            statMbps = statBytes * 8.0 / (dt / 1000.0) / 1000000.0;
            statFrames = 0;
            statBytes = 0;
            statWindowStartMs = now;
        }
    }

    private void onStatus(String message) {
        log(s(R.string.xbox_message_log, message));
        if ("SAFE_TO_UNLOAD".equals(message)) {
            safeToUnload = true;
            setStatus(ST_SAFE, "", Color.rgb(80, 220, 120));
            toast(s(R.string.safe_unload_toast));
        } else if ("STOPPING_AUDIO".equals(message) || "STOPPING_WORKERS".equals(message)) {
            setStatus(ST_CLOSING, "", Color.rgb(255, 193, 7));
        } else if ("AUDIO_HOOK_INSTALLED".equals(message)) {
            log(s(R.string.xbox_audio_connected_log));
        } else if ("AV_STREAM_V38_CONNECTED".equals(message)) {
            log(s(R.string.av_stream_connected_log));
        }
    }

    private volatile boolean previewBusy = false;

    private void onVideoFrame(Protocol.Header h, byte[] payload) {
        if (paused) return; // drena o socket sem mostrar/gravar
        Bitmap bitmap;
        if (h.codec == Protocol.CODEC_JPEG) {
            bitmap = BitmapFactory.decodeByteArray(payload, 0, payload.length);
        } else {
            bitmap = decodeI420(h.width, h.height, payload);
        }
        if (bitmap == null) return;
        lastBitmap = bitmap;
        if (recorder.isRecording()) {
            recorder.offerVideo(bitmap, recPtsUs());
        }
        if (!previewBusy) {
            previewBusy = true;
            final Bitmap shown = bitmap;
            ui.post(new Runnable() {
                @Override public void run() {
                    preview.setImageBitmap(shown);
                    previewBusy = false;
                }
            });
        }
    }

    /** I420 cru -> Bitmap (BT.601, faixa limitada). */
    private Bitmap decodeI420(int w, int h, byte[] raw) {
        int expected = w * h * 3 / 2;
        if (w <= 0 || h <= 0 || raw.length < expected) return null;
        int[] pixels = new int[w * h];
        int ySize = w * h;
        int cSize = (w / 2) * (h / 2);
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int y = (raw[j * w + i] & 0xFF) - 16;
                int ci = (j / 2) * (w / 2) + (i / 2);
                int u = (raw[ySize + ci] & 0xFF) - 128;
                int v = (raw[ySize + cSize + ci] & 0xFF) - 128;
                int r = (298 * y + 409 * v + 128) >> 8;
                int g = (298 * y - 100 * u - 208 * v + 128) >> 8;
                int b = (298 * y + 516 * u + 128) >> 8;
                pixels[j * w + i] = Color.rgb(clamp(r), clamp(g), clamp(b));
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    // ------------------------------------------------------------------ Áudio

    private void onAudio(Protocol.Header h, byte[] payload) {
        int sampleRate = h.quality;
        int bits = h.height;
        long driver = h.captureUs;
        if (!Protocol.isValidAudio(sampleRate, bits, payload.length)) {
            log(s(R.string.invalid_audio_packet, sampleRate, bits));
            return;
        }
        int[] rmsPeak = Protocol.pcmRmsPeak(payload, bits);
        long now = System.currentTimeMillis();
        long activeDriver;
        synchronized (drivers) {
            drivers.put(driver, new long[]{rmsPeak[0], rmsPeak[1], now});
            activeDriver = driver;
            long bestRms = -1;
            for (Map.Entry<Long, long[]> e : drivers.entrySet()) {
                long[] d = e.getValue();
                if (now - d[2] < 1000 && d[0] > bestRms) {
                    bestRms = d[0];
                    activeDriver = e.getKey();
                }
            }
        }
        if (activeDriver != driver) return; // outro driver é o que está tocando
        if (paused) return;
        if (recorder.isRecording()) {
            recorder.offerAudio(payload, sampleRate, bits, recPtsUs());
        }
        if (!audioEnabled) return;
        if (sampleRate != audioRate || bits != audioBits) {
            audioRate = sampleRate;
            audioBits = bits;
            audioQueue.clear();
            restartAudioTrack();
        }
        if (!audioQueue.offer(payload)) {
            audioQueue.poll(); // descarta o mais antigo para não atrasar
            audioQueue.offer(payload);
        }
    }

    private void startAudioThread() {
        audioThread = new Thread(new Runnable() {
            @Override public void run() {
                while (running) {
                    try {
                        byte[] pcm = audioQueue.take();
                        AudioTrack track = audioTrack;
                        if (track != null && audioEnabled) {
                            track.write(pcm, 0, pcm.length);
                        }
                    } catch (InterruptedException e) {
                        return;
                    } catch (Exception ignored) {
                    }
                }
            }
        }, "audio-ao-vivo");
        audioThread.start();
        restartAudioTrack();
    }

    private synchronized void restartAudioTrack() {
        try {
            if (audioTrack != null) {
                audioTrack.stop();
                audioTrack.release();
                audioTrack = null;
            }
            int encoding = audioBits == 8
                    ? AudioFormat.ENCODING_PCM_8BIT : AudioFormat.ENCODING_PCM_16BIT;
            int minBuf = AudioTrack.getMinBufferSize(audioRate,
                    AudioFormat.CHANNEL_OUT_STEREO, encoding);
            if (minBuf <= 0) minBuf = 8192;
            audioTrack = new AudioTrack(AudioManager.STREAM_MUSIC, audioRate,
                    AudioFormat.CHANNEL_OUT_STEREO, encoding,
                    Math.max(minBuf, 16384), AudioTrack.MODE_STREAM);
            audioTrack.play();
        } catch (Exception e) {
            log(s(R.string.live_audio_unavailable, e.getMessage()));
        }
    }
}
