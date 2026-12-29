#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/mobile-report
# Fresh emulator only: confirm the previous QA app and its private synthetic marker
# remain present after installing the independent RC10 package.
bash scripts/check-qa-coexistence.sh build/previous-fixture/debug/app-debug.apk build/mobile-fixture/debug/app-debug.apk | tee build/mobile-report/coexistence.txt
adb install -r build/mobile-fixture/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | tee build/mobile-report/features.txt
adb logcat -c
adb shell am instrument -w -r -e class br.com.ultratv.nativeapp.PlaybackTest br.com.ultratv.nativeapp.qa108.test/androidx.test.runner.AndroidJUnitRunner | tee build/mobile-report/instrumentation.txt
grep -Eq 'OK \(44 tests\)' build/mobile-report/instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/mobile-report/instrumentation.txt
adb logcat -d -s 'UltraCineQA:I' '*:S' > build/mobile-report/startup.txt
grep -Eq 'QA_STARTUP auto_ms=[0-9]+ quick_ms=[0-9]+ buffer_ms=(750|1000)' build/mobile-report/startup.txt
grep -Eq 'QA_CATALOG_SCALE titles=73304 items=360494 import_ms=[0-9]+ two_pages_ms=[0-9]+ search_ms=[0-9]+ next_ms=[0-9]+ atomic_reject=true' build/mobile-report/startup.txt
grep -Eq 'QA_CATALOG_SHARE confirm=true cancel=true invalid_preserved=true content_only=true' build/mobile-report/startup.txt
grep -Eq 'QA_CATALOG_ONBOARDING home=true films=true series=true imported_count=true' build/mobile-report/startup.txt
adb pull /sdcard/Android/data/br.com.ultratv.nativeapp.qa108/files/epg-qa.png build/mobile-report/epg-qa.png || true

for capture in catalogo-sem-player-qa player-apos-clique-qa catalogo-apos-parar-qa; do
  adb pull "/sdcard/Android/data/br.com.ultratv.nativeapp.qa108/files/${capture}.png" "build/mobile-report/${capture}.png" || true
done
python3 scripts/capture-091.py > build/mobile-report/capturas.txt 2>&1 || echo "Captura visual não concluída" >> build/mobile-report/capturas.txt

# Disposable emulator: separate synthetic bundled-catalog validation after core suite.
adb shell am force-stop br.com.ultratv.nativeapp.qa108
adb install -r build/bundled-qa/synthetic-bundled.apk
adb shell pm clear br.com.ultratv.nativeapp.qa108
adb logcat -c
adb shell am instrument -w -r -e class br.com.ultratv.nativeapp.BundledCatalogTest br.com.ultratv.nativeapp.qa108.test/androidx.test.runner.AndroidJUnitRunner | tee build/mobile-report/bundled.txt
grep -Eq 'OK \(1 test\)' build/mobile-report/bundled.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/mobile-report/bundled.txt
adb logcat -d -s 'UltraCineQA:I' '*:S' > build/mobile-report/bundled-proof.txt
grep -F 'QA_BUNDLED_CATALOG first_start=true films=true series=true explicit_removal_respected=true' build/mobile-report/bundled-proof.txt
