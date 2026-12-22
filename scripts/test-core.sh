#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null; then
  javac --release 17 -encoding UTF-8 -d "$tmp" app/src/main/java/br/com/ultratv/nativeapp/LibraryCore.java app/src/main/java/br/com/ultratv/nativeapp/BackupCodec.java app/src/main/java/br/com/ultratv/nativeapp/GuideCore.java app/src/main/java/br/com/ultratv/nativeapp/ProfileCore.java tests/LibraryCoreTest.java tests/BackupCodecTest.java tests/GuideCoreTest.java tests/ProfileCoreTest.java
else
  java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -encoding UTF-8 -d "$tmp" app/src/main/java/br/com/ultratv/nativeapp/LibraryCore.java app/src/main/java/br/com/ultratv/nativeapp/BackupCodec.java app/src/main/java/br/com/ultratv/nativeapp/GuideCore.java app/src/main/java/br/com/ultratv/nativeapp/ProfileCore.java tests/LibraryCoreTest.java tests/BackupCodecTest.java tests/GuideCoreTest.java tests/ProfileCoreTest.java
fi
java -cp "$tmp" LibraryCoreTest

java -cp "$tmp" BackupCodecTest

java -cp "$tmp" GuideCoreTest

java -cp "$tmp" ProfileCoreTest
