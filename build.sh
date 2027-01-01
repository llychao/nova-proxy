#!/bin/bash
# 构建 Nova 代理 APK（无 Gradle：aapt + javac + D8 + apksigner）
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-/root/android-sdk}
JAR=${ANDROID_JAR:-$SDK/p33/android-13/android.jar}
D8JAR=${D8_JAR:-$SDK/bt/android-14/lib/d8.jar}
OUT=build
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)
APK_NAME="NovaProxy-v${VERSION}.apk"
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk/lib/arm64-v8a" "$OUT/apk/assets"

SRC=$(find src -name '*.java')
javac -source 8 -target 8 -cp "$JAR:libs/v2ray-classes.jar" -encoding UTF-8 -nowarn -d "$OUT/classes" $SRC

java -cp "$D8JAR" com.android.tools.r8.D8 --release --min-api 24 --lib "$JAR" \
    --output "$OUT/dex" $(find "$OUT/classes" -name '*.class') libs/v2ray-classes.jar

aapt package -f -M AndroidManifest.xml -S res -I "$JAR" -F "$OUT/app-unsigned.apk"
( cd "$OUT/dex" && aapt add ../app-unsigned.apk classes*.dex >/dev/null )
cp libs/libgojni.so "$OUT/apk/lib/arm64-v8a/libgojni.so"
cp assets/nodes.txt "$OUT/apk/assets/nodes.txt"
cp assets/backup_nodes.txt "$OUT/apk/assets/backup_nodes.txt"
( cd "$OUT/apk" && aapt add ../app-unsigned.apk lib/arm64-v8a/libgojni.so assets/nodes.txt assets/backup_nodes.txt >/dev/null )

zipalign -f -p 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
if [[ ${1:-} == --unsigned ]]; then exit 0; fi
KS=nova.keystore
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass nova123456 -keypass nova123456 \
    -alias nova -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Nova Proxy, OU=DSH, O=DSH, L=Local, S=Local, C=CN" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-key-alias nova --ks-pass pass:nova123456 \
    --key-pass pass:nova123456 --v1-signing-enabled true --v2-signing-enabled true \
    --out "$OUT/$APK_NAME" "$OUT/app-aligned.apk"
apksigner verify --verbose "$OUT/$APK_NAME" > "$OUT/signature-verify.txt"
head -6 "$OUT/signature-verify.txt"
ls -lh "$OUT/$APK_NAME"
