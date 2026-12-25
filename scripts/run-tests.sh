#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk-17.0.21.1+2}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="$(mktemp -d)"
javac -encoding UTF-8 -d "$OUT" \
  app/src/main/java/be/circuitrgie/Engine.java \
  tests/be/circuitrgie/EngineTest.java
java -Dfile.encoding=UTF-8 -cp "$OUT" be.circuitrgie.EngineTest
