# TubeTax — a YouTube budget with a UPI penalty

## How it works
- **Daily limit**: you get N minutes of YouTube a day.
- **Rollover**: minutes you don't use go into a "saved" bank (capped, default 300 min) and are added to later days.
- **Penalty**: if you go over the limit and your saved minutes can't cover it, that day costs a fixed amount (₹), paid by UPI to the person you chose.
- **Browsers count too**: YouTube opened in Chrome, Samsung Internet, Firefox, Edge, Brave, Opera, Vivaldi, Kiwi, Mi Browser or DuckDuckGo (spotted from the address bar) adds to the same daily total, and is blocked the same way once your time is up.
- **Strict mode** (default): at zero, YouTube is closed and a block screen offers "Pay ₹X & unlock today".
  **Honour mode**: YouTube isn't blocked; the penalty becomes due when the day ends.
- **No cheating mid-binge**: after the first setup, every settings change (limit, penalty, mode, uninstall fee, *and the payee*) applies from tomorrow.
- **Uninstall fee**: uninstalling, force-stopping, clearing data, or switching off the guard / usage access sends you to a "Leaving TubeTax costs ₹X" screen. X = uninstall fee + any unpaid penalties. Pay it and you get a 10-minute window to uninstall. Use "Uninstall TubeTax…" at the bottom of the app to go through it on purpose.
- Unpaid penalties show as an ongoing notification (and come back daily) until paid.
- If you turn the guard off and watch anyway, the day is still charged: usage comes from Android's own usage log.

## Build (Android Studio)
1. Open this folder in Android Studio (Ladybug or newer). Let it sync. It downloads Gradle and the SDK.
2. Plug in your phone with USB debugging on and press **Run**,
   or **Build → Build App Bundle(s)/APK(s) → Build APK(s)** and copy `app/build/outputs/apk/debug/app-debug.apk` to your phone.

Command line, if you have the Android SDK: `./gradlew assembleDebug`

## Phone setup (one time)
1. Open TubeTax and tap **Grant usage access** → enable TubeTax.
2. Tap **Turn on TubeTax accessibility guard** → Installed apps → TubeTax YouTube guard → On.
   On Android 13+ a sideloaded app's accessibility switch is greyed out at first: Settings → Apps → TubeTax → ⋮ → **Allow restricted settings**, then try again.
3. Allow notifications.
4. Set your limit, penalty, rollover cap, uninstall fee, and the payee's UPI ID and name, then **Save**.
5. Tap **Turn on uninstall protection** → Activate. This makes TubeTax a device admin, which makes Android refuse a plain uninstall. It uses no admin powers (no lock/wipe/read).
6. Exempt TubeTax from battery optimisation (Settings → Apps → TubeTax → Battery → Unrestricted). This matters on Xiaomi/Oppo/Vivo/Samsung.

## Limits worth knowing
- **UPI can't pay without you.** No app can send UPI money silently. TubeTax opens your UPI app with the payee and amount filled in, and you enter your PIN. Truly automatic debits need UPI AutoPay mandates, which are only available to registered merchants.
- Some UPI apps (notably Google Pay/PhonePe at times) block or limit "pay via link" payments to personal UPI IDs. If one fails, pick BHIM, Paytm, or your bank's app in the chooser.
- Some UPI apps don't report success back to TubeTax. Use "I did pay" in that case.
- Tracked: the YouTube app and youtube.com in the browsers listed above. Not tracked: other browsers, YouTube Music app, ReVanced/modded apps, YouTube installed as a home-screen web app, and background/PiP audio.
- **Uninstall protection is strong but not absolute.** Determined routes still exist: booting into Safe Mode (third-party apps, including the guard, are off, so you could deactivate the admin and uninstall), `adb uninstall` from a computer, or a factory reset. Nothing a normal app can do blocks those; it would take a full device-owner setup, which needs a factory-reset phone.
- The guard spots tampering screens by reading their English text ("Uninstall", "Force stop", "Usage access"…). If your phone is in another language or uses unusual wording, some screens may slip through. Tell me the wording and it's a one-line fix.
- After setup, Settings screens that show TubeTax next to those words are off-limits. That includes the accessibility list and the usage-access list, so to manage *other* apps there you'd have to pay or go through the 10-minute window.
