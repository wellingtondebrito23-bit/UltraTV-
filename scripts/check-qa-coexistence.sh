#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 2 ]]; then echo "usage: check-qa-coexistence.sh previous.apk candidate.apk" >&2; exit 2; fi
# This script is for dedicated disposable QA emulators, never user devices.
old="br.com.ultratv.nativeapp.qa107"
new="br.com.ultratv.nativeapp.qa108"
printf '%s  %s\n' 'ab49283dfdeeb0707452c1cd4bdf15ca97090f6d8b16ba5a6d798bd73c094462' "$1" | sha256sum -c -
adb install -r "$1"
adb shell "run-as $old sh -c 'mkdir -p files && printf RC9_SENTINEL_QA > files/coexistence-qa.txt'"
adb shell run-as "$old" cat files/coexistence-qa.txt | tr -d '\r' | grep -Fx 'RC9_SENTINEL_QA'
adb install -r "$2"
adb shell pm path "$old" | grep -q '^package:'
adb shell pm path "$new" | grep -q '^package:'
adb shell run-as "$old" cat files/coexistence-qa.txt | tr -d '\r' | grep -Fx 'RC9_SENTINEL_QA'
echo "QA_COEXISTENCE old_package=$old new_package=$new synthetic_private_marker_preserved=true"
