#!/usr/bin/env bash
# End-to-end checks on an emulator: UI tests, then real uninstall-protection checks.
set -uo pipefail
PKG=com.tubetax.app
OUT=e2e-out
mkdir -p "$OUT"
fail=0
check() { if eval "$2"; then echo "PASS: $1"; else echo "FAIL: $1"; fail=1; fi; }
top_activity() { adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -1; }
enable_guard() {
  adb shell settings put secure enabled_accessibility_services null; sleep 1
  adb shell settings put secure enabled_accessibility_services "$PKG/$PKG.GuardService"
  adb shell settings put secure accessibility_enabled 1
  sleep 4
}

adb logcat -c
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r fakeupi/build/outputs/apk/debug/fakeupi-debug.apk

# Grant what the setup screen would ask for.
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
enable_guard

RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
echo "=== Logic tests (rollover, penalties, rule changes, tamper detection, UPI) ==="
adb shell am instrument -w -r -e class $PKG.LedgerTest,$PKG.TamperAndUpiTest $RUNNER | tee "$OUT/logic-tests.txt"
check "logic tests" 'grep -q "^OK (" "$OUT/logic-tests.txt"'

echo "=== UI tests (these leave the app configured for the checks below) ==="
adb shell am instrument -w -r -e class $PKG.ScreensTest $RUNNER | tee "$OUT/ui-tests.txt"
check "UI tests" 'grep -q "^OK (" "$OUT/ui-tests.txt"'

enable_guard
adb shell dpm set-active-admin "$PKG/.AdminReceiver"
check "device admin active" 'adb shell dumpsys device_policy | grep -q "$PKG/.AdminReceiver"'

echo "=== Uninstall protection ==="
out=$(adb uninstall $PKG 2>&1); echo "adb uninstall -> $out"
check "plain uninstall is refused" '[[ "$out" != *Success* ]]'
check "app still installed" 'adb shell pm list packages | grep -q "package:$PKG$"'

adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d "package:$PKG"; sleep 6
t=$(top_activity); echo "$t"
adb exec-out screencap -p > "$OUT/07_open_app_info_for_tubetax.png"
check "TubeTax App info (Uninstall/Force stop) is intercepted" '[[ "$t" == *UninstallActivity* ]]'

adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d "package:com.android.settings"; sleep 6
t=$(top_activity); echo "$t"
adb exec-out screencap -p > "$OUT/08_other_app_info_allowed.png"
check "another app's App info is NOT intercepted" '[[ "$t" != *tubetax* ]]'

adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -a android.settings.ACCESSIBILITY_SETTINGS; sleep 6
t=$(top_activity); echo "$t"
adb exec-out screencap -p > "$OUT/09_accessibility_settings.png"
check "switching off the guard is intercepted" '[[ "$t" == *UninstallActivity* ]]'

adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -a android.settings.USAGE_ACCESS_SETTINGS; sleep 6
t=$(top_activity); echo "$t"
adb exec-out screencap -p > "$OUT/10_usage_access_settings.png"
check "revoking usage access is intercepted" '[[ "$t" == *UninstallActivity* ]]'

adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -a android.settings.SETTINGS; sleep 4
t=$(top_activity); echo "$t"
check "normal Settings still usable" '[[ "$t" != *tubetax* ]]'

echo "=== Strict mode on YouTube ==="
if adb shell pm list packages | grep -q "package:com.google.android.youtube$" \
   || adb install -r fakeyoutube/build/outputs/apk/debug/fakeyoutube-debug.apk; then
  adb shell pm list packages --show-versioncode com.google.android.youtube
  # Skip YouTube's own first-launch "allow notifications?" prompt.
  adb shell pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS || true
  adb shell monkey -p com.google.android.youtube -c android.intent.category.LAUNCHER 1 >/dev/null
  sleep 20
  t=$(top_activity); echo "after 20s: $t"
  adb exec-out screencap -p > "$OUT/11a_youtube_open.png"
  check "YouTube usable while under the limit" '[[ "$t" == *com.google.android.youtube* ]]'
  sleep 70
  t=$(top_activity); echo "after 90s: $t"
  adb exec-out screencap -p > "$OUT/11b_youtube_blocked.png"
  check "YouTube blocked once the 1-minute limit is used" '[[ "$t" == *BlockActivity* ]]'
  adb shell monkey -p com.google.android.youtube -c android.intent.category.LAUNCHER 1 >/dev/null
  sleep 6
  t=$(top_activity); echo "reopen: $t"
  adb exec-out screencap -p > "$OUT/11c_youtube_reopened.png"
  check "reopening YouTube is blocked again immediately" '[[ "$t" == *BlockActivity* ]]'
else
  echo "FAIL: no YouTube to test with"; fail=1
fi

echo "=== YouTube in Chrome after the limit ==="
if adb shell pm list packages | grep -q "package:com.android.chrome$"; then
  # Skip Chrome's first-run screens.
  adb shell am set-debug-app --persistent com.android.chrome
  adb shell 'echo "chrome --disable-fre --no-default-browser-check --no-first-run --disable-signin-promo" > /data/local/tmp/chrome-command-line'
  adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS || true
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -a android.intent.action.VIEW -d "https://www.wikipedia.org" -p com.android.chrome; sleep 12
  t=$(top_activity); echo "chrome other site: $t"
  adb exec-out screencap -p > "$OUT/12a_chrome_other_site.png"
  check "other websites in Chrome still work" '[[ "$t" == *com.android.chrome* ]]'
  adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com" -p com.android.chrome; sleep 12
  t=$(top_activity); echo "chrome youtube: $t"
  adb exec-out screencap -p > "$OUT/12b_chrome_youtube.png"
  check "YouTube in Chrome is blocked after the limit" '[[ "$t" == *BlockActivity* ]]'
else
  echo "FAIL: Chrome not on emulator"; fail=1
fi

echo "=== Collect ==="
for f in $(adb exec-out run-as $PKG ls files/shots 2>/dev/null); do
  adb exec-out run-as $PKG cat "files/shots/$f" > "$OUT/$f"
done
adb logcat -d > "$OUT/logcat.txt"
grep -E " TubeTax| FakeUPI" "$OUT/logcat.txt" | tail -60
grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -B2 -A10 "Process: $PKG" > "$OUT/crashes.txt" || true
check "no TubeTax crashes in logcat" '[ ! -s "$OUT/crashes.txt" ]'
cat "$OUT/crashes.txt"

ls -la "$OUT"
exit $fail
