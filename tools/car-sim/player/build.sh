#!/bin/sh
# Builds the test music player (t.player) into $1
set -e
cd "$(dirname "$0")"; OUT="$1"; SDK="$LOCALAPPDATA/Android/Sdk"; BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"; J="$SDK/platforms/android-35/android.jar"
JB="/c/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin"; mkdir -p "$OUT/c"; W() { cygpath -w "$1"; }
"$JB/javac.exe" -encoding UTF-8 -source 17 -target 17 -nowarn -cp "$(W "$J")" -d "$(W "$OUT/c")" src/t/player/*.java 2>&1 | grep -v "^warning\|^Note" || true
export PATH="$JB:$PATH" JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot"
"$BT/aapt2.exe" link -o "$(W "$OUT/u.apk")" -I "$(W "$J")" --manifest AndroidManifest.xml
cmd //c "$(W "$BT/d8.bat")" --min-api 33 --lib "$(W "$J")" --output "$(W "$OUT")" $(find "$OUT/c" -name "*.class" | while read f; do W "$f"; done)
(cd "$OUT" && python -c "import zipfile; z=zipfile.ZipFile('u.apk','a'); z.write('classes.dex'); z.close()")
"$BT/zipalign.exe" -f 4 "$(W "$OUT/u.apk")" "$(W "$OUT/player.apk")"
cmd //c "$(W "$BT/apksigner.bat")" sign --ks "$(W "$HOME/.android/debug.keystore")" --ks-pass pass:android "$(W "$OUT/player.apk")"
ls -la "$OUT/player.apk"
