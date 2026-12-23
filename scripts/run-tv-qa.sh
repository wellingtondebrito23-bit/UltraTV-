#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/tv-report
adb install -r build/tv-fixture/debug/app-debug.apk
adb install -r build/tv-fixture/androidTest/debug/app-debug-androidTest.apk
adb shell pm list features | tee build/tv-report/features.txt
python3 scripts/test-tv-focus.py 2>&1 | tee build/tv-report/focus.txt
adb shell am force-stop br.com.ultratv.nativeapp.qa087r2
adb shell am instrument -w -r br.com.ultratv.nativeapp.qa087r2.test/androidx.test.runner.AndroidJUnitRunner | tee build/tv-report/instrumentation.txt
grep -Eq 'OK \(25 tests\)' build/tv-report/instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' build/tv-report/instrumentation.txt

adb pull /sdcard/Android/data/br.com.ultratv.nativeapp.qa087r2/files/epg-qa.png build/tv-report/epg-qa.png || true
