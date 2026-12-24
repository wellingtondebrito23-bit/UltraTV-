#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
files=(app/src/main/java/br/com/ultratv/nativeapp/SeriesCore.java app/src/main/java/br/com/ultratv/nativeapp/LibraryCore.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncCodec.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncHttp.java tests/NativeSyncHostedTest.java)
if command -v javac >/dev/null; then javac --release 17 -encoding UTF-8 -d "$tmp" "${files[@]}"; else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -encoding UTF-8 -d "$tmp" "${files[@]}"; fi
java -cp "$tmp" NativeSyncHostedTest "$@"
