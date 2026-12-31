#!/usr/bin/env bash
# Build 发票拼版打印 v0.1.2 APK with local JDK + Android SDK only.
# Signing key lives outside this folder; password read from a private file.
set -euo pipefail
cd "$(dirname "$0")"

JDK="${JAVA_HOME:?set JAVA_HOME to your JDK}"
SDK="${ANDROID_SDK_ROOT:?set ANDROID_SDK_ROOT to your Android SDK}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
KEYSTORE="${INVOICEPRINT_KEYSTORE:?set INVOICEPRINT_KEYSTORE to your release keystore}"
PASS_FILE="${INVOICEPRINT_KEYSTORE_PASS_FILE:?set INVOICEPRINT_KEYSTORE_PASS_FILE to a file containing the keystore password}"
OUT="${INVOICEPRINT_OUT:-$PWD/invoice-print-v0.1.2.apk}"
export PATH="$JDK/bin:$PATH"

rm -rf build/classes build/dex build/apk
mkdir -p build/classes build/dex build/apk "$(dirname "$OUT")"

echo "== compile =="
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
  -d build/classes \
  $(find src -name '*.java')

echo "== dex =="
"$BT/d8" --release --lib "$ANDROID_JAR" --output build/dex \
  $(find build/classes -name '*.class')

echo "== package =="
"$BT/aapt2" compile --dir res -o build/apk/res.zip
"$BT/aapt2" link -o build/apk/unsigned.apk \
  -I "$ANDROID_JAR" --manifest AndroidManifest.xml build/apk/res.zip \
  --min-sdk-version 24 --target-sdk-version 28 \
  --version-code 3 --version-name 0.1.2
cd build/dex && zip -q ../apk/unsigned.apk classes.dex && cd ../..

echo "== align + sign =="
"$BT/zipalign" -f 4 build/apk/unsigned.apk build/apk/aligned.apk
"$BT/apksigner" sign \
  --ks "$KEYSTORE" --ks-key-alias invoiceprint \
  --ks-pass "file:$PASS_FILE" --key-pass "file:$PASS_FILE" \
  --out "$OUT" build/apk/aligned.apk

echo "== verify =="
"$BT/apksigner" verify --print-certs "$OUT" | head -3
"$BT/aapt" dump badging "$OUT" | head -3
ls -l "$OUT"
sha256sum "$OUT"
