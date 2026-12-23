#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/mobile-report
adb install -r build/mobile-fixture/debug/app-debug.apk
adb install -r build/mobile-fixture/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | tee build/mobile-report/features.txt
adb shell am instrument -w -r br.com.ultratv.nativeapp.qa087r2.test/androidx.test.runner.AndroidJUnitRunner | tee build/mobile-report/instrumentation.txt
grep -Eq 'OK \(25 tests\)' build/mobile-report/instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/mobile-report/instrumentation.txt
adb pull /sdcard/Android/data/br.com.ultratv.nativeapp.qa087r2/files/epg-qa.png build/mobile-report/epg-qa.png || true
python3 scripts/capture-087-r2.py > build/mobile-report/capturas.txt 2>&1 || echo "Captura visual não concluída" >> build/mobile-report/capturas.txt
