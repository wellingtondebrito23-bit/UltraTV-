#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"; server=""
trap 'if [ -n "$server" ]; then kill "$server" 2>/dev/null || true; wait "$server" 2>/dev/null || true; fi; rm -rf "$tmp"' EXIT
openssl req -x509 -newkey rsa:2048 -sha256 -nodes -keyout "$tmp/key.pem" -out "$tmp/cert.pem" -days 1 -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' >/dev/null 2>&1
mkdir "$tmp/vault" "$tmp/classes"
TLS_CERT="$tmp/cert.pem" TLS_KEY="$tmp/key.pem" VAULT_DIR="$tmp/vault" PORT=0 HOST=127.0.0.1 node sync-relay/server.cjs >"$tmp/relay.log" 2>&1 &
server=$!
for _ in $(seq 1 40); do if grep -q '^READY ' "$tmp/relay.log"; then break; fi; sleep .25; done
port="$(awk '/^READY /{print $2;exit}' "$tmp/relay.log")"; test -n "$port"
source=app/src/main/java/br/com/ultratv/nativeapp
classes=("$source/LibraryCore.java" "$source/SeriesCore.java" "$source/NativeSyncCodec.java" "$source/NativeSyncHttp.java" tests/NativeSyncHttpsTest.java)
if command -v javac >/dev/null; then javac --release 17 -encoding UTF-8 -d "$tmp/classes" "${classes[@]}"; else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -encoding UTF-8 -d "$tmp/classes" "${classes[@]}"; fi
java -cp "$tmp/classes" NativeSyncHttpsTest "https://127.0.0.1:$port" "$tmp/cert.pem" "$tmp/vault"
