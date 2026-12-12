#!/usr/bin/env bash
# Builds a signed APK without Android Studio.
# Ubuntu/Debian packages: openjdk-17-jdk android-sdk-platform-23 aapt dalvik-exchange apksigner zipalign
set -euo pipefail
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
SRC=app/src/main
OUT=build-apk
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes"
# NO_ENGINE=1 builds a small test version without Stockfish.
cp -r "$SRC/assets" "$OUT/assets"
[ "${NO_ENGINE:-0}" = 1 ] && rm -f "$OUT"/assets/*.nnue
sed 's|<manifest |<manifest package="com.castlora.app" |' "$SRC/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
aapt package -f -m -J "$OUT/gen" -M "$OUT/AndroidManifest.xml" -S "$SRC/res" -A "$OUT/assets" -I "$JAR" \
  --min-sdk-version 26 --target-sdk-version 35 --version-code 14 --version-name 1.5.1 -F "$OUT/unsigned.apk"
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -d "$OUT/classes" $(find "$SRC/java" "$OUT/gen" -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output="$OUT/classes.dex" "$OUT/classes"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
# Stockfish 19 for each processor type, built by tools/build_stockfish.sh. Android only runs programs from lib/.
if [ -d engine-bin ] && [ "${NO_ENGINE:-0}" != 1 ]; then
  for abi in arm64-v8a armeabi-v7a x86_64; do mkdir -p "$OUT/lib/$abi"; cp "engine-bin/$abi" "$OUT/lib/$abi/libstockfish.so"; done
  (cd "$OUT" && zip -q -r unsigned.apk lib)
fi
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f test-key.jks ] && [ -n "${CI:-}" ]; then echo "The signing key is missing: add the SIGNING_KEYSTORE_B64 secret." >&2; exit 1; fi
[ -f test-key.jks ] || keytool -genkeypair -keystore test-key.jks -storepass android -keypass android \
  -alias test -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Voice Chess test build"
apksigner sign --ks test-key.jks --ks-pass pass:android --key-pass pass:android --out "$OUT/Castlora.apk" "$OUT/aligned.apk"
apksigner verify "$OUT/Castlora.apk"
echo "Built $OUT/Castlora.apk"
