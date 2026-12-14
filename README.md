# TubeTax — a YouTube, Instagram & Netflix budget with a UPI penalty

[![Watch the TubeTax demo (3:47)](docs/demo-poster.jpg)](docs/TubeTax-demo.mp4)

**[▶ Watch the demo (3:47)](docs/TubeTax-demo.mp4)**: install, setup, rules, YouTube blocked in a browser, paying to unlock, Pay by QR, and uninstall protection, filmed on an Android 14 emulator. The APK and this video are also attached to every [release](../../releases/latest).

## How it works
- **Daily limit**: you get N minutes a day, shared across YouTube, Instagram (incl. Lite) and Netflix.
- **Rollover**: minutes you don't use are saved (capped, default 300 min) and added to later days.
- **Penalty**: go over the limit with no saved minutes to cover it and that day costs a fixed amount (₹), paid by UPI to the person you chose.
- **Browsers count too**: youtube.com, instagram.com or netflix.com *playing* in any browser (Chrome, Samsung Internet, Firefox, …) is counted from the browser's media session and added to the same daily total.
- **Strict mode** (default): at zero, the video is paused and a block screen offers "Pay ₹X & unlock today" (unlimited for the rest of the day). **Honour mode**: nothing is blocked; the penalty becomes due when the day ends.
- **No cheating mid-binge**: after first setup, every settings change (limit, penalty, mode, uninstall fee, payee) applies from tomorrow.
- **Uninstall**: blocked by device admin; "Uninstall TubeTax…" in the app charges the uninstall fee (+ unpaid penalties) and opens a 10-minute window.
- **Switching protections off** (usage access, notification access, display over other apps, uninstall protection) is charged the uninstall fee, once per day.
- **Payments**: pick your UPI app (the one that last worked comes first). If the UPI app refuses (Google Pay often refuses app-started payments to people), "Pay manually" lets you pay the UPI ID in any app; TubeTax confirms it from your bank's SMS (sent from a bank sender ID like AX-HDFCBK) or the UPI app's notification: right amount, right payee, unused 12-digit reference.

## Why no accessibility service?
UPI apps (Google Pay first) block **all** payments while an accessibility app installed outside the Play Store is switched on (NPCI security framework). TubeTax therefore uses notification access + usage access + display-over-other-apps instead.

## Build
GitHub Actions builds the APK, runs the logic and UI tests, and runs end-to-end checks on an Android 14 emulator (with a fake browser and fake UPI app) on every push. The APK is attached to the latest GitHub Release.

Locally: open in Android Studio, or `./gradlew assembleDebug`.

## Phone setup
1. Install the APK. If Play Protect blocks it: Play Store → profile → Play Protect → ⚙️ → turn off "Scan apps with Play Protect", install, turn it back on.
2. Settings → Apps → TubeTax → ⋮ → **Allow restricted settings** (needed for notification access on sideloaded apps).
3. In TubeTax: grant usage access, notification access, display over other apps, notifications.
4. Set limit, penalty, rollover cap, uninstall fee, payee UPI ID and name (as their bank shows it), then **Save**.
5. Turn on uninstall protection. 6. Battery → Unrestricted for TubeTax.

## Limits
- Browser YouTube is counted while a video **plays with sound/media session**; muted autoplay previews aren't.
- Not counted: YouTube Music app, modded YouTube apps.
- Uninstall protection can be bypassed via Safe Mode, `adb`, or factory reset.
- Manual-payment SMS check is tuned to common Indian bank formats; if yours isn't recognised, open an issue with the SMS text.

## Re-filming the demo
`scripts/demo.sh` taps through the app on an emulator and records each scene. Push the commit to the `demo-video` branch and the **demo-video** workflow films it; the clips land on the `demo-output` branch, ready to edit into `docs/TubeTax-demo.mp4`.
