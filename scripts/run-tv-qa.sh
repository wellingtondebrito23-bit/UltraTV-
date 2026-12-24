#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/tv-report
# Fresh emulator only: confirm the previous QA app and its private synthetic marker
# remain present after installing the independent RC5 package.
bash scripts/check-qa-coexistence.sh build/previous-fixture/debug/app-debug.apk build/tv-fixture/debug/app-debug.apk | tee build/tv-report/coexistence.txt
adb install -r build/tv-fixture/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | tee build/tv-report/features.txt
python3 scripts/test-tv-focus.py 2>&1 | tee build/tv-report/focus.txt
adb shell am force-stop br.com.ultratv.nativeapp.qa103
adb logcat -c
adb shell am instrument -w -r br.com.ultratv.nativeapp.qa103.test/androidx.test.runner.AndroidJUnitRunner | tee build/tv-report/instrumentation.txt
grep -Eq 'OK \(38 tests\)' build/tv-report/instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/tv-report/instrumentation.txt
adb logcat -d -s 'UltraCineQA:I' '*:S' > build/tv-report/startup.txt
grep -Eq 'QA_STARTUP auto_ms=[0-9]+ quick_ms=[0-9]+ buffer_ms=(750|1000)' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_SCALE titles=73304 items=360494 import_ms=[0-9]+ two_pages_ms=[0-9]+ search_ms=[0-9]+ next_ms=[0-9]+ atomic_reject=true' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_SHARE confirm=true cancel=true invalid_preserved=true content_only=true' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_ONBOARDING home=true films=true series=true imported_count=true' build/tv-report/startup.txt

adb pull /sdcard/Android/data/br.com.ultratv.nativeapp.qa103/files/epg-qa.png build/tv-report/epg-qa.png || true

for capture in catalogo-sem-player-qa player-apos-clique-qa catalogo-apos-parar-qa; do
  adb pull "/sdcard/Android/data/br.com.ultratv.nativeapp.qa103/files/${capture}.png" "build/tv-report/${capture}.png" || true
done
