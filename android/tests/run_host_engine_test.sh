#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
OUT=$(mktemp -d "${TMPDIR:-/tmp}/tv1-engine-test.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
find "$HERE/host" -name '*.java' -print > "$OUT/sources.txt"
printf '%s\n' "$HERE/../restoration-engine/src/main/java/vn/tv1/restoration/RestorationEngine.java" "$HERE/../restoration-engine/src/main/java/vn/tv1/restoration/PatchProcessor.java" >> "$OUT/sources.txt"
javac -d "$OUT" @"$OUT/sources.txt"
java -Djava.io.tmpdir="$OUT" -cp "$OUT" vn.tv1.restoration.EngineControlTest
