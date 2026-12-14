# Xtream

**English** | [Português](README.pt-BR.md) | [Español](README.es.md)

**Watch and record your RGH Xbox 360 screen straight on your Android phone — no capture card, no PC.**

Xtream is an Android app that receives, over your local network, the picture
and audio captured on the console by the `Xbox360Stream.xex` module
(360Stream/PERFORMER-AV). On your phone you see the game screen in real time
and record MP4 video (H.264 + AAC) with one tap.

Current public version: **v1.1.3** — download the APK from the
[releases page](../../releases).

## What's new in v1.1.3

- **Automatic language** — English, Português or Español, following
  your phone language, with a manual selector (🌐) in the app.
- **Phone IP big at the top** of the screen — tap it to copy. That IP
  is the `PC_IP` value for `PERFORMER-AV.ini`.
- **New quality presets**, including **Potato 320×240** for heavy
  games or weak Wi-Fi (full list below).
- **"What's new" screen** shown once after updating.
- **Update notice** — when a new version is released, the app shows
  it with a download button. It checks at most once a day; tap
  **Check for updates** to check right away.

Tested on a real RGH Xbox 360: 640×480 at about 24 FPS with audio and MP4
recording working, including back-to-back recordings.

## Requirements

- Xbox 360 with **RGH**
- Android phone and Xbox on the **same local network** (same router;
  a wired connection for the Xbox helps stability)
- USB drive with `Xbox360Stream.xex` and `PERFORMER-AV.ini` in the **root**
  (files from the module's original package — not included in this
  repository; the module zip is attached to the release)
- **XBGuard** installed on the console, to load the module

## Setup and usage

1. Install the APK from the [release](../../releases). Android will warn
   about an "unknown source" — that is normal for an APK outside the
   Play Store.
2. Open **Xtream** and note the **phone IP** shown big at the top of
   the app (tap it to copy).
3. Edit `PERFORMER-AV.ini` on the USB drive: set `PC_IP` to **your
   phone's IP** (despite the name `PC_IP`, the phone IP goes here).
4. Put `Xbox360Stream.xex` and `PERFORMER-AV.ini` loose in the **root of
   the USB drive** and plug the drive into the Xbox.
5. Launch the game you want to record. Leave the app open on the
   "Waiting for the Xbox..." screen.
6. In **XBGuard**, open the *module loader* and load
   `Xbox360Stream.xex` **while already inside the game**.

   > ⚠️ **Important:** `Xbox360Stream.xex` is a **load module**, not a
   > game. It **does not work as a DashLaunch plugin** (putting it in a
   > plugin slot was tested and does not connect), and launching it from
   > Aurora/XeXMenu does nothing. The only working path is loading it
   > through the **XBGuard** *module loader*, already inside the game,
   > with the phone app waiting for the connection.

7. Within a few seconds the app shows "Xbox connected", with picture
   and sound. Tap **● RECORD** to save the MP4 to `Movies/360Stream`.

## Quality presets

| Preset | When to use |
|---|---|
| Dynamic 30 | Default — start with this one |
| Balanced 640×480 · 30 FPS | Stable |
| 640×480 · 60 FPS | Smoother; heavier on the game and the network |
| Light Q45 | Heavy game or breaking picture |
| Quality 640×480 · 30 FPS Q75 | Sharper picture; heavier |
| Quality 640×480 · 60 FPS Q75 | Sharpest and smoothest; heaviest |
| Very light 426×320 Q40 | Heavy game or weak Wi-Fi |
| Potato 320×240 Q35 | Weakest Wi-Fi / heaviest games |

## Stopping

- For a quick pause, use **⏸ Pause** — the connection stays up.
- **Prepare to close** stops capture in the module.
  Wait for the "✅ Safe to unload the XEX now" message. To use it again you must **restart the Xbox** and
  load the module again inside the game — XBGuard has no unload button,
  and loading the module over the resident one does not reconnect.

## Known limitations

- **Switching games drops the connection.** Launching or switching games
  with the module already loaded freezes capture and drops the
  connection; tapping a preset does not unfreeze it. Recovery: restart
  the Xbox, launch the new game, and load the module again inside it.
  Within a single game, capture runs stably for minutes.
- **Very heavy games may stutter** — the console captures and compresses
  the picture while running the game. Use **Light Q45**, **Very light**
  or **Potato**.
- Quality is that of a local 640×480 capture, not an HDMI capture card.

## Troubleshooting

- The `PC_IP` in the `.ini` must be the IP the app shows **right now** —
  the phone IP can change when it reconnects to Wi-Fi.
- Xbox and phone must be on the same router. Turn off mobile data on
  the phone and, if your router has it, "client/AP isolation".
- Do not use the `.xex` as a DashLaunch plugin: it will not connect
  that way. Load it through the XBGuard *module loader*, inside the game.
- Check the app log: listening on port 36000 means the app is ready;
  an accepted connection means the Xbox reached the phone.

## Building from source

Pure Java, no Gradle/AndroidX. Requires OpenJDK 17 and the Android SDK
(`platforms;android-34`, `build-tools;34.0.0`) in `~/android-sdk`
(or set in `$ANDROID_SDK_ROOT`):

```bash
./build.sh
```

The script generates a local signing key (`debug.keystore`) if one does
not exist. APKs you build yourself will have a different signature from
the official release and will not install over it without uninstalling
first.

Protocol test without a console (module simulator on the JVM):

```bash
javac -encoding UTF-8 -d /tmp/teste src/br/xtream/app/Protocol.java tests/HostReceiver.java
java -cp /tmp/teste HostReceiver 36001 &
python3 tests/simulador_xex.py 127.0.0.1 36001
```

## Credits

- `Xbox360Stream.xex` / PERFORMER-AV module: credits — **author not
  found**.
- Xtream is an unofficial fan-made Android port of the 360Stream /
  PERFORMER-AV PC viewer. Not affiliated with Microsoft.
