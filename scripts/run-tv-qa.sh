#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/tv-report
# Fresh emulator only: confirm the previous QA app and its private synthetic marker
# remain present after installing the independent RC10 package.
bash scripts/check-qa-coexistence.sh build/previous-fixture/debug/app-debug.apk build/tv-fixture/debug/app-debug.apk | tee build/tv-report/coexistence.txt
adb install -r build/tv-fixture/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | tee build/tv-report/features.txt
python3 scripts/test-tv-focus.py 2>&1 | tee build/tv-report/focus.txt
adb shell am force-stop br.com.ultratv.nativeapp.qa108
adb logcat -c
adb shell am instrument -w -r -e class br.com.ultratv.nativeapp.PlaybackTest br.com.ultratv.nativeapp.qa108.test/androidx.test.runner.AndroidJUnitRunner | tee build/tv-report/instrumentation.txt
grep -Eq 'OK \(44 tests\)' build/tv-report/instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/tv-report/instrumentation.txt
adb logcat -d -s 'UltraCineQA:I' '*:S' > build/tv-report/startup.txt
grep -Eq 'QA_STARTUP auto_ms=[0-9]+ quick_ms=[0-9]+ buffer_ms=(750|1000)' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_SCALE titles=73304 items=360494 import_ms=[0-9]+ two_pages_ms=[0-9]+ search_ms=[0-9]+ next_ms=[0-9]+ atomic_reject=true' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_SHARE confirm=true cancel=true invalid_preserved=true content_only=true' build/tv-report/startup.txt
grep -Eq 'QA_CATALOG_ONBOARDING home=true films=true series=true imported_count=true' build/tv-report/startup.txt

adb pull /sdcard/Android/data/br.com.ultratv.nativeapp.qa108/files/epg-qa.png build/tv-report/epg-qa.png || true

for capture in catalogo-sem-player-qa player-apos-clique-qa catalogo-apos-parar-qa; do
  adb pull "/sdcard/Android/data/br.com.ultratv.nativeapp.qa108/files/${capture}.png" "build/tv-report/${capture}.png" || true
done

# Disposable emulator: separate synthetic bundled-catalog validation after core suite.
adb shell am force-stop br.com.ultratv.nativeapp.qa108
adb install -r build/bundled-qa/synthetic-bundled.apk
adb shell pm clear br.com.ultratv.nativeapp.qa108
adb logcat -c
adb shell am instrument -w -r -e class br.com.ultratv.nativeapp.BundledCatalogTest br.com.ultratv.nativeapp.qa108.test/androidx.test.runner.AndroidJUnitRunner | tee build/tv-report/bundled.txt
grep -Eq 'OK \(1 test\)' build/tv-report/bundled.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/tv-report/bundled.txt
adb logcat -d -s 'UltraCineQA:I' '*:S' > build/tv-report/bundled-proof.txt
grep -F 'QA_BUNDLED_CATALOG first_start=true films=true series=true explicit_removal_respected=true' build/tv-report/bundled-proof.txt
