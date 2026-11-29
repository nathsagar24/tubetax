#!/usr/bin/env bash
# Films a walkthrough of TubeTax on the emulator, one .mp4 per scene, into demo-out/.
set -u
PKG=com.tubetax.app
OUT=demo-out
mkdir -p "$OUT"
log() { echo "[demo] $*"; }

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null; }
tap_text() {  # tap_text "Label" [contains]
  for i in 1 2 3 4 5 6; do
    ui; local p; p=$(python3 scripts/find_bounds.py /tmp/ui.xml "$1" ${2:-})
    if [ -n "$p" ]; then adb shell input tap $p; sleep 1.2; return 0; fi
    sleep 1
  done
  log "WARN: '$1' not found"; return 1
}
scroll_down() { adb shell input swipe 540 1100 540 450 400; sleep 0.8; }
hide_kb() { adb shell dumpsys input_method | grep -q "mInputShown=true" && adb shell input keyevent KEYCODE_BACK; sleep 0.8; }
scroll_up() { adb shell input swipe 540 500 540 1500 300; sleep 0.5; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1; }
type_into() {  # type_into id:fieldId "value"
  tap_text "$1" || return
  adb shell input keyevent KEYCODE_MOVE_END
  for i in 1 2 3 4 5 6 7 8; do adb shell input keyevent KEYCODE_DEL; done
  adb shell input text "$2"; sleep 0.6
}
REC=""
rec_start() { SCENE=$1; adb shell rm -f /sdcard/$SCENE.mp4; adb shell screenrecord --bit-rate 8000000 /sdcard/$SCENE.mp4 & REC=$!; sleep 1.5; log "scene $SCENE"; }
rec_stop() { sleep 1; adb shell pkill -INT screenrecord; wait $REC 2>/dev/null; sleep 2; adb pull /sdcard/$SCENE.mp4 "$OUT/$SCENE.mp4" >/dev/null && log "saved $SCENE"; }
open_app() { adb shell am start -n $PKG/.MainActivity -f 0x24000000 >/dev/null; sleep 2; }  # CLEAR_TOP + SINGLE_TOP: drop any Settings pages left on top

# ---------- prepare ----------
adb logcat -c
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell settings put global heads_up_notifications_enabled 1
adb shell wm size; adb shell wm density
adb install -r fakeupi/build/outputs/apk/debug/fakeupi-debug.apk >/dev/null
adb install -r fakebrowser/build/outputs/apk/debug/fakebrowser-debug.apk >/dev/null
adb shell pm grant com.tubetax.fakeupi android.permission.POST_NOTIFICATIONS
adb shell pm grant com.tubetax.fakebrowser android.permission.POST_NOTIFICATIONS
adb install -r app/build/outputs/apk/androidTest/sideload/debug/app-sideload-debug-androidTest.apk >/dev/null
adb shell input keyevent KEYCODE_HOME

# ---------- 01 install + first launch ----------
rec_start 01_install
adb install -r app/build/outputs/apk/sideload/release/app-sideload-release.apk
sleep 1
adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
scroll_down; sleep 1; scroll_up; sleep 1
rec_stop

# ---------- 02 permissions ----------
rec_start 02_permissions
tap_text "1. Grant usage access"; sleep 1.5
tap_text "TubeTax"; sleep 1.5
tap_text "class:android.widget.Switch"; sleep 1.5
back; back; open_app
adb shell appops get $PKG GET_USAGE_STATS | grep -q allow || adb shell appops set $PKG GET_USAGE_STATS allow

tap_text "2. Allow notification access" contains; sleep 1
tap_text "Open settings"; sleep 1.5
tap_text "TubeTax"; sleep 1.5
tap_text "class:android.widget.Switch"; sleep 1.5
tap_text "Allow"; sleep 1.5
back; back; open_app
adb shell cmd notification allow_listener $PKG/$PKG.GuardListener

tap_text "3. Allow display over other apps" contains; sleep 2
tap_text "TubeTax"; sleep 1.5
tap_text "Allow display over other apps" || tap_text "class:android.widget.Switch"; sleep 1.5
back; open_app
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow

tap_text "4. Allow notifications"; sleep 2
tap_text "Allow"; sleep 1.5
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
open_app; sleep 2
rec_stop

# ---------- 03 rules ----------
rec_start 03_rules
scroll_down
type_into id:etLimit "1"
type_into id:etPenalty "150"
scroll_down
type_into id:etUninstallFee "700"
scroll_down; scroll_down
type_into id:etVpa "friend@okicici"
scroll_down
type_into id:etName "Friend"
hide_kb; scroll_down; sleep 0.5
hide_kb; tap_text id:btnSave || { scroll_down; tap_text id:btnSave; }; sleep 3
rec_stop

# ---------- 04 uninstall protection ----------
rec_start 04_protection
tap_text id:btnFinishSetup; sleep 1.5
for i in 1 2 3 4 5 6; do scroll_up; done
tap_text id:btnAdmin; sleep 2.5
scroll_down
tap_text "Activate" contains; sleep 2
adb shell dpm set-active-admin $PKG/.AdminReceiver >/dev/null 2>&1
open_app; tap_text id:navRules; sleep 2.5
tap_text id:navToday; sleep 1.5
rec_stop

# Seed a week of history for the Today / Week screens (not filmed).
adb shell am instrument -w -e class $PKG.DemoSeed $PKG.test/androidx.test.runner.AndroidJUnitRunner
adb shell cmd notification allow_listener $PKG/$PKG.GuardListener; sleep 3

# ---------- 05 today + week ----------
rec_start 05_today_week
open_app; sleep 3
scroll_down; sleep 2; scroll_up; sleep 1
tap_text id:navWeek; sleep 4
scroll_down; sleep 2; scroll_up
tap_text id:navToday; sleep 2
rec_stop

# ---------- 06 YouTube in a browser → blocked ----------
rec_start 06_browser_block
adb shell am start -n com.tubetax.fakebrowser/.PlayActivity --es site m.youtube.com >/dev/null
sleep 75
rec_stop

# ---------- 07 pay to unlock ----------
rec_start 07_unlock
sleep 2
tap_text id:btnPayUnlock; sleep 5
open_app; sleep 3
scroll_down; sleep 2; scroll_up
rec_stop

# ---------- 08 a refused payment → pay by QR → confirmed ----------
adb shell am start -n com.tubetax.fakeupi/.ModeActivity --es mode refuse >/dev/null; sleep 1
rec_start 08_pay_by_qr
open_app; sleep 1
tap_text id:btnPayOwed; sleep 3
tap_text "Pay by QR"; sleep 3
tap_text "Save QR"; sleep 3
# The UPI app's "payment successful" notification arrives → TubeTax confirms it.
adb shell am start -n com.tubetax.fakeupi/.ReceiptActivity \
  --es text "'Payment successful ₹150 paid to Friend friend@okicici UPI transaction ID 533412345678'" >/dev/null
sleep 5
open_app; sleep 3
scroll_down; sleep 2
rec_stop
adb shell am start -n com.tubetax.fakeupi/.ModeActivity --es mode succeed >/dev/null

# ---------- 09 trying to uninstall ----------
rec_start 09_uninstall
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$PKG >/dev/null; sleep 4
back; open_app
tap_text id:navRules; sleep 1
for i in 1 2 3 4 5 6; do scroll_down; done
tap_text id:btnUninstall; sleep 4
tap_text "Never mind" contains; sleep 2
rec_stop

adb logcat -d > "$OUT/logcat.txt"
grep " TubeTax" "$OUT/logcat.txt" | tail -80
ls -la "$OUT"
exit 0
