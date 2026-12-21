#!/usr/bin/env bash
# Builds a debug-signed APK without Gradle (javac + d8 + aapt2 + apksigner).
# Usage: bash build-apk.sh   ->  dist/FitTracker.apk
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-/c/Users/Windows 10/AppData/Local/Android/Sdk}"
BT="$SDK/build-tools/35.0.0"; JAR="$SDK/platforms/android-35/android.jar"
JDK="${JDK_HOME:-/c/Program Files/Java/jdk-24}"
export JAVA_HOME="$JDK"; export PATH="$JDK/bin:$PATH"
W=build; rm -rf $W; mkdir -p $W/classes $W/dex dist native/assets

# bundle the web app (no service worker needed inside the app)
for f in index.html manifest.webmanifest icon-192.png icon-512.png; do cp "../$f" native/assets/; done
[ -n "${INDEX_SRC:-}" ] && cp "$INDEX_SRC" native/assets/index.html   # testing: bundle a different page version

"$BT/aapt2.exe" compile --dir native/res -o $W/res.zip
"$BT/aapt2.exe" link -o $W/base.apk -I "$JAR" --manifest native/AndroidManifest.xml \
  -A native/assets --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0.0 $W/res.zip
javac --release 11 -cp "$JAR" -d $W/classes native/src/com/slicxy/fittracker/*.java
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --lib "$JAR" --min-api 24 --output $W/dex $(find $W/classes -name '*.class')
python - <<PY
import zipfile
z=zipfile.ZipFile("$W/base.apk","a",zipfile.ZIP_DEFLATED); z.write("$W/dex/classes.dex","classes.dex"); z.close()
PY
"$BT/zipalign.exe" -f -p 4 $W/base.apk $W/aligned.apk
KS="$HOME/.android/fit-tracker-debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias fit \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Fit Tracker Debug"
fi
java -jar "$BT/lib/apksigner.jar" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --ks-key-alias fit \
  --out dist/FitTracker.apk $W/aligned.apk
java -jar "$BT/lib/apksigner.jar" verify --verbose dist/FitTracker.apk | head -4
"$BT/aapt2.exe" dump badging dist/FitTracker.apk | grep -E "^package|sdkVersion|targetSdk|application-label:|launchable"
ls -la dist/FitTracker.apk
