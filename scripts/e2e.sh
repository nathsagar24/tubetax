#!/usr/bin/env bash
# End-to-end checks on an emulator: logic + UI tests, then real-device behaviour checks.
set -uo pipefail
PKG=com.tubetax.app
LISTENER=$PKG/$PKG.GuardListener
OUT=e2e-out
mkdir -p "$OUT"
fail=0
check() { if eval "$2"; then echo "PASS: $1"; else echo "FAIL: $1"; fail=1; fi; }
top_activity() { adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -1; }
enable_guard() {
  adb shell cmd notification disallow_listener $LISTENER; sleep 1
  adb shell cmd notification allow_listener $LISTENER
  sleep 4
}
prefs() { adb exec-out run-as $PKG cat shared_prefs/tubetax.xml; }

adb logcat -c
adb install -r app/build/outputs/apk/sideload/debug/app-sideload-debug.apk
adb install -r app/build/outputs/apk/androidTest/sideload/debug/app-sideload-debug-androidTest.apk
adb install -r fakeupi/build/outputs/apk/debug/fakeupi-debug.apk
adb install -r fakebrowser/build/outputs/apk/debug/fakebrowser-debug.apk
adb shell pm grant com.tubetax.fakeupi android.permission.POST_NOTIFICATIONS
adb shell pm grant com.tubetax.fakebrowser android.permission.POST_NOTIFICATIONS

# Grant what the setup screen asks for.
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
enable_guard

RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
echo "=== Logic tests (rollover, penalties, rule changes, browser detection, SMS/UPI parsing) ==="
adb shell am instrument -w -r -e class $PKG.LedgerTest,$PKG.TamperAndUpiTest $RUNNER | tee "$OUT/logic-tests.txt"
check "logic tests" 'grep -q "^OK (" "$OUT/logic-tests.txt"'

echo "=== UI tests (these leave the app configured: 1-minute limit, strict mode) ==="
adb shell am instrument -w -r -e class $PKG.ScreensTest $RUNNER | tee "$OUT/ui-tests.txt"
check "UI tests" 'grep -q "^OK (" "$OUT/ui-tests.txt"'

enable_guard
adb shell dpm set-active-admin "$PKG/.AdminReceiver"
check "device admin active" 'adb shell dumpsys device_policy | grep -q "$PKG/.AdminReceiver"'

echo "=== Uninstall protection ==="
out=$(adb uninstall $PKG 2>&1); echo "adb uninstall -> $out"
check "plain uninstall is refused" '[[ "$out" != *Success* ]]'
check "app still installed" 'adb shell pm list packages | grep -q "package:$PKG$"'

echo "=== A non-YouTube video in a browser isn't counted ==="
adb shell am start -W -n com.tubetax.fakebrowser/.PlayActivity --es site www.wikipedia.org >/dev/null
sleep 20
t=$(top_activity); echo "$t"
check "Wikipedia video keeps playing" '[[ "$t" == *fakebrowser* ]]'
adb shell am force-stop com.tubetax.fakebrowser; sleep 2

echo "=== Instagram counts toward the same budget ==="
adb install -r fakeinstagram/build/outputs/apk/debug/fakeinstagram-debug.apk
adb shell monkey -p com.instagram.android -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 30
t=$(top_activity); echo "instagram after 30s: $t"
adb exec-out screencap -p > "$OUT/10a_instagram_open.png"
check "Instagram usable while under the limit" '[[ "$t" == *com.instagram.android* ]]'
adb shell input keyevent KEYCODE_HOME; sleep 1

echo "=== YouTube in a browser counts and gets paused + blocked at the limit ==="
adb shell am start -W -n com.tubetax.fakebrowser/.PlayActivity --es site m.youtube.com >/dev/null
sleep 15
t=$(top_activity); echo "browser after 15s: $t"
adb exec-out screencap -p > "$OUT/11a_browser_youtube_playing.png"
check "browser YouTube plays while under the limit" '[[ "$t" == *fakebrowser* ]]'
sleep 25
t=$(top_activity); echo "browser after 40s: $t"
adb exec-out screencap -p > "$OUT/11b_browser_youtube_blocked.png"
# 30 s Instagram + 40 s browser > 60 s: blocked now; browser time alone (40 s) wouldn't be.
check "blocked after 40s in the browser: Instagram time used the same budget" '[[ "$t" == *BlockActivity* ]]'
check "browser YouTube was paused" 'adb logcat -d | grep -q "FakeBrowser: paused by controller"'
check "browser time was recorded" 'prefs | grep -q browserYt'
adb shell am force-stop com.tubetax.fakebrowser

echo "=== The YouTube app shares the same allowance ==="
if adb shell pm list packages | grep -q "package:com.google.android.youtube$"; then
  adb shell pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS || true
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell monkey -p com.google.android.youtube -c android.intent.category.LAUNCHER 1 >/dev/null
  sleep 8
  t=$(top_activity); echo "youtube app: $t"
  adb exec-out screencap -p > "$OUT/11c_youtube_app_blocked.png"
  check "YouTube app blocked straight away (time already used in the browser)" '[[ "$t" == *BlockActivity* ]]'
else
  echo "FAIL: no YouTube on emulator"; fail=1
fi

echo "=== Instagram is blocked once the budget is used ==="
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell monkey -p com.instagram.android -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 8
t=$(top_activity); echo "instagram again: $t"
adb exec-out screencap -p > "$OUT/11d_instagram_blocked.png"
check "Instagram app blocked once the shared budget is used" '[[ "$t" == *BlockActivity* ]]'

echo "=== Netflix is blocked once the budget is used ==="
adb install -r fakenetflix/build/outputs/apk/debug/fakenetflix-debug.apk
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell monkey -p com.netflix.mediaclient -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 8
t=$(top_activity); echo "netflix: $t"
adb exec-out screencap -p > "$OUT/11e_netflix_blocked.png"
check "Netflix app blocked once the shared budget is used" '[[ "$t" == *BlockActivity* ]]'

echo "=== Switching off a protection costs the uninstall fee ==="
adb shell cmd notification disallow_listener $LISTENER; sleep 2
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 35
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 3   # reopen → checks again, past the 30 s grace
adb exec-out screencap -p > "$OUT/12_protection_off.png"
check "turning off notification access was charged" 'prefs | grep -q "tamper"'
enable_guard

echo "=== Collect ==="
for f in $(adb exec-out run-as $PKG ls files/shots 2>/dev/null); do
  adb exec-out run-as $PKG cat "files/shots/$f" > "$OUT/$f"
done
adb logcat -d > "$OUT/logcat.txt"
grep -E " TubeTax| FakeUPI| FakeBrowser" "$OUT/logcat.txt" | tail -60
grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -B2 -A10 "Process: $PKG" > "$OUT/crashes.txt" || true
check "no TubeTax crashes in logcat" '[ ! -s "$OUT/crashes.txt" ]'
cat "$OUT/crashes.txt"

ls -la "$OUT"
exit $fail
