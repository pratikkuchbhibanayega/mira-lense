#!/usr/bin/env bash
# Builds the web build from the SAME brain the Android build uses: the map, audit and core packages are
# compiled straight out of the Android tree, not copied, so the two cannot drift apart.
set -euo pipefail
CORE=${CORE:-/tmp/mira-repo/java/com/mira/tester}
OUT=/tmp/mira-web/out
rm -rf "$OUT" && mkdir -p "$OUT"
/tmp/sdk/jdk-17.0.21.1+2/bin/javac -encoding UTF-8 -nowarn -d "$OUT" \
  $(find "$CORE/map" "$CORE/audit" "$CORE/core" -name '*.java') \
  "$CORE/app/HttpLlm.java" \
  $(find /tmp/mira-web/java -name '*.java')
echo "built $OUT"
