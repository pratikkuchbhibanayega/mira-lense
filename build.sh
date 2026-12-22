#!/usr/bin/env bash
# Builds Mira (chatbot tester) or Mira Lens (app tester) with the Android SDK build-tools. No Gradle.
#   ./build.sh        the chatbot tester, com.mira.tester
#   ./build.sh lens   the app tester, com.mira.lens, a separate app that installs alongside it
set -euo pipefail
FLAVOR=${1:-chat}
# The native ABIs this build carries. A phone build is the two phone ABIs; "qa" adds x86_64 so the same file
# also runs on an emulator. The list is explicit rather than "whatever is in libs/jni", so a directory left
# behind by a QA build can never change what a production build ships.
QA=${2:-}
ABIS="arm64-v8a armeabi-v7a"
if [ "$QA" = "qa" ]; then ABIS="$ABIS x86_64"; fi
if [ "$FLAVOR" = "lens" ]; then
  MANIFEST=AndroidManifest-lens.xml
  APK=mira-lens-1.1.82.apk
  VCODE=88
  VNAME=1.1.82
else
  MANIFEST=AndroidManifest.xml
  APK=mira-v9-7.apk
  VCODE=41
  VNAME=2.1.6
fi
# A QA build is its own file, so it can never be mistaken for the production build of the same version.
if [ "$QA" = "qa" ] && [ "$FLAVOR" = "lens" ]; then APK="${APK%.apk}-qa.apk"; fi
SDK=${SDK:-/tmp/sdk}
BT=$SDK/android-14
PLATFORM=$SDK/android-35/android.jar
JDK=$SDK/jdk-17.0.21.1+2/bin
OUT=build
# The on-device text reader: plain jars and one native library, fetched once by tools/fetch-ocr.sh.
LIBS=${LIBS:-libs}
rm -rf "$OUT"; mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "1/6 aapt2 compile"
$BT/aapt2 compile --dir res -o "$OUT/res/resources.zip"

echo "2/6 aapt2 link"
$BT/aapt2 link -o "$OUT/base.apk" -I "$PLATFORM" --manifest "$MANIFEST" \
  --custom-package com.mira.tester \
  --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 34 \
  --version-code $VCODE --version-name $VNAME "$OUT/res/resources.zip"

echo "3/6 javac"
$JDK/javac -encoding UTF-8 -source 8 -target 8 -nowarn -bootclasspath "$PLATFORM" \
  -classpath "$LIBS/*" \
  -d "$OUT/classes" $(find java "$OUT/gen" -name '*.java') 2> "$OUT/javac.log" || { cat "$OUT/javac.log"; exit 1; }
grep -v 'bootstrap class path' "$OUT/javac.log" | grep -v 'obsolete' | grep -v 'source value 8' | grep -v 'target value 8' | grep -v '^Note:' | head -20 || true

echo "4/6 d8"
$BT/d8 --release --lib "$PLATFORM" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') $(ls "$LIBS"/*.jar 2>/dev/null || true)

echo "5/6 package + align"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
# Every dex, not just the first: the text reader's libraries push this app past one dex.
( cd "$OUT/dex" && zip -q ../unsigned.apk classes*.dex )
# The text reader's model files live under assets/ inside the AARs, and its libraries carry small
# .properties descriptors at their jar roots. d8 copies .class files only, so both are placed into the APK
# by hand: without the assets the detector cannot initialise ("Failed to initialize detector"), and without
# the properties ML Kit refuses to start ("Failed to init text recognizer").
if [ -d "$LIBS/aar" ]; then
  for aar in "$LIBS"/aar/*.aar; do
    [ -f "$aar" ] || continue
    unzip -o -q "$aar" 'assets/*' -d "$OUT/assets-tmp" 2>/dev/null || true
  done
  if [ -d "$OUT/assets-tmp/assets" ]; then
    ( cd "$OUT/assets-tmp" && zip -q -r "../unsigned.apk" assets )
    echo "   reader model: $(find "$OUT/assets-tmp/assets" -type f | wc -l) files, $(du -sh "$OUT/assets-tmp/assets" | cut -f1)"
  fi
fi
# The same libraries carry .properties files at their jar roots.
mkdir -p "$OUT/assets-root"
for jar in "$LIBS"/*.jar; do
  [ -f "$jar" ] || continue
  unzip -o -j -q "$jar" '*.properties' -d "$OUT/assets-root" 2>/dev/null || true
done
if [ -n "$(ls -A "$OUT/assets-root" 2>/dev/null)" ]; then
  ( cd "$OUT/assets-root" && zip -q -r "../unsigned.apk" . )
  echo "   reader properties: $(ls "$OUT/assets-root" | tr '\n' ' ')"
fi

# The native half of the text reader, for both phone ABIs.
if [ -d "$LIBS/jni" ]; then
  for name in $ABIS; do
    abi="$LIBS/jni/$name"
    [ -d "$abi" ] || { echo "   no $name libraries in $LIBS/jni"; continue; }
    mkdir -p "$OUT/lib/$name"
    cp "$abi"/*.so "$OUT/lib/$name/" 2>/dev/null || true
    echo "   $name: $(ls "$abi"/*.so 2>/dev/null | wc -l) library(ies)"
  done
  ( cd "$OUT" && zip -q -r unsigned.apk lib )
fi
$BT/zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "6/6 sign"
# The signing key lives outside this repository, in private storage: it is never committed and never
# zipped. Every release must use the same key, or Android refuses to install it over the previous one.
KEYSTORE=${MIRA_KEYSTORE:-/downloads/mira-android/mira-release.jks}
PASSFILE=${MIRA_KEYSTORE_PASS_FILE:-$(dirname "$KEYSTORE")/.mira-keystore-pass}
if [ ! -f "$KEYSTORE" ]; then
  echo "ERROR: the signing keystore is not at $KEYSTORE." >&2
  echo "       Put mira-release.jks there, or set MIRA_KEYSTORE, then build again." >&2
  echo "       A new key would not install over the app already on the phone." >&2
  exit 1
fi
if [ -n "${MIRA_KEYSTORE_PASS:-}" ]; then
  KSPASS=$MIRA_KEYSTORE_PASS
elif [ -f "$PASSFILE" ]; then
  KSPASS=$(cat "$PASSFILE")
else
  echo "ERROR: no keystore password. Set MIRA_KEYSTORE_PASS or put it in $PASSFILE." >&2
  exit 1
fi
$BT/apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --out "$APK" "$OUT/aligned.apk"
$BT/apksigner verify --print-certs "$APK" | head -4
$BT/aapt2 dump badging "$APK" | head -1
ls -la "$APK"
