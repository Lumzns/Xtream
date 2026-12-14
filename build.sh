#!/bin/bash
# Build manual do APK (sem Gradle): aapt2 + javac + d8 + zipalign + apksigner.
# Requer: OpenJDK 17 e Android SDK com platforms;android-34 e build-tools;34.0.0
# em $ANDROID_SDK_ROOT (padrao ~/android-sdk).
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="${1:-$HOME/workspace/your_files/Xtream-v1.1.1-publico.apk}"
WORK=build
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen" "$(dirname "$OUT")"

echo "== aapt2 compile (res) + link (manifest) =="
mkdir -p "$WORK/res"
"$BT/aapt2" compile --dir res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java "$WORK/gen" \
  --min-sdk-version 21 --target-sdk-version 34 \
  "$WORK/res.zip"

echo "== javac =="
{ find src -name '*.java'; find "$WORK/gen" -name '*.java'; } > "$WORK/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d "$WORK/classes" @"$WORK/sources.txt" 2>&1 | grep -v "bootstrap class path" || true

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 21 --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')

echo "== empacota classes.dex =="
cp "$WORK/unsigned.apk" "$WORK/with-dex.apk"
(cd "$WORK/dex" && zip -q ../with-dex.apk classes.dex)

echo "== zipalign + assinatura (chave debug local) =="
"$BT/zipalign" -f 4 "$WORK/with-dex.apk" "$WORK/aligned.apk"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Xtream Debug,O=Xtream,C=BR" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" "$WORK/aligned.apk"

echo "== verificacao =="
"$BT/apksigner" verify --verbose "$OUT"
"$BT/aapt2" dump badging "$OUT"
ls -lh "$OUT"
echo "APK pronto: $OUT"
