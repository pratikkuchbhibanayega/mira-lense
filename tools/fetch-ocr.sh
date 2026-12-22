#!/usr/bin/env bash
# Fetches the on-device text reader: bundled ML Kit text recognition (Latin) and the libraries it needs.
#
# This build has no Gradle, so the artifacts are fetched once, unzipped, and used as plain jars plus one
# native library. Nothing here is committed: run this before a build on a fresh machine.
#   ./tools/fetch-ocr.sh
# It writes libs/*.jar and libs/jni/<abi>/libmlkit_google_ocr_pipeline.so for arm64-v8a, armeabi-v7a and
# x86_64 (the last one is only packaged by a qa build).
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p libs libs/jni/arm64-v8a libs/jni/armeabi-v7a libs/jni/x86_64 libs/cache
GOOGLE=https://dl.google.com/dl/android/maven2
fetch() {  # group path, artifact, version, extension
  local g=$1 a=$2 v=$3 e=$4
  local url="$GOOGLE/$(echo $g | tr '.' '/')/$a/$v/$a-$v.$e"
  local out="libs/cache/$a-$v.$e"
  [ -f "$out" ] || curl -fsSL --max-time 180 -o "$out" "$url"
  if [ "$e" = "aar" ]; then mkdir -p libs/aar; cp "$out" "libs/aar/$a-$v.aar"; fi
  if [ "$e" = "aar" ]; then
    unzip -p "$out" classes.jar > "libs/$a-$v.jar"
    for abi in arm64-v8a armeabi-v7a x86_64; do
      mkdir -p "libs/jni/$abi"
      unzip -o -j -q "$out" "jni/$abi/*.so" -d "libs/jni/$abi" 2>/dev/null || true
    done
  else
    cp "$out" "libs/$a-$v.jar"
  fi
  echo "  $a-$v"
}
echo "fetching the text reader"
fetch com.google.mlkit text-recognition 16.0.1 aar
fetch com.google.mlkit text-recognition-bundled-common 17.0.0 aar
fetch com.google.mlkit common 18.11.0 aar
fetch com.google.mlkit vision-common 17.3.0 aar
fetch com.google.mlkit vision-interfaces 16.3.0 aar
fetch com.google.android.gms play-services-mlkit-text-recognition 19.0.1 aar
fetch com.google.android.gms play-services-mlkit-text-recognition-common 19.1.0 aar
fetch com.google.android.gms play-services-base 18.5.0 aar
fetch com.google.android.gms play-services-basement 18.4.0 aar
fetch com.google.android.gms play-services-tasks 18.2.0 aar
fetch com.google.firebase firebase-components 16.1.0 aar
fetch com.google.firebase firebase-annotations 16.0.0 jar
fetch com.google.android.odml image 1.0.0-beta1 aar
echo "done: $(ls libs/*.jar | wc -l) jars, $(ls libs/jni/*/*.so 2>/dev/null | wc -l) native libraries"
