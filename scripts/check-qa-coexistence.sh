#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 2 ]]; then echo "usage: check-qa-coexistence.sh previous.apk candidate.apk" >&2; exit 2; fi
# This script is for dedicated disposable QA emulators, never user devices.
old="br.com.ultratv.nativeapp.qa106"
new="br.com.ultratv.nativeapp.qa107"
printf '%s  %s\n' 'd4c927e739d64d18761427c726b2ca1bfd4cbf6a76b7d47fb979155e126d4f17' "$1" | sha256sum -c -
adb install -r "$1"
adb shell "run-as $old sh -c 'mkdir -p files && printf RC8_SENTINEL_QA > files/coexistence-qa.txt'"
adb shell run-as "$old" cat files/coexistence-qa.txt | tr -d '\r' | grep -Fx 'RC8_SENTINEL_QA'
adb install -r "$2"
adb shell pm path "$old" | grep -q '^package:'
adb shell pm path "$new" | grep -q '^package:'
adb shell run-as "$old" cat files/coexistence-qa.txt | tr -d '\r' | grep -Fx 'RC8_SENTINEL_QA'
echo "QA_COEXISTENCE old_package=$old new_package=$new synthetic_private_marker_preserved=true"
