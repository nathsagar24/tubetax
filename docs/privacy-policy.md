# TubeTax privacy policy

_Last updated: 29 November 2026_

TubeTax is a personal time limiter for YouTube, Instagram and Netflix. It runs on your phone. **TubeTax has no servers and no account. Your app usage, rules, payments and the screens and notifications it reads stay on your phone, and the developer cannot see anything you do in the app.** The one exception is Google ML Kit's diagnostics, described below.

## What TubeTax uses on your phone, and why

| Permission / data | Why TubeTax needs it | Where it goes |
|---|---|---|
| **Usage access** | To measure how long the YouTube, Instagram and Netflix apps are open each day, and to notice when it comes to the front. | Stays on your phone. |
| **Notification access** | (1) To see when a video is playing in a web browser and whether its site is YouTube, Instagram or Netflix, so that time counts toward your limit and can be paused at the limit. (2) To confirm a payment you chose to make, from your bank's SMS or your UPI app's payment notification. TubeTax only looks for media playback and payment confirmations; it does not store or forward other notifications. | Stays on your phone. Only the result (minutes watched, a payment's 12-digit UPI reference) is saved. |
| **Display over other apps** | To show the "time's up" screen over those apps or a browser when your limit is reached. | — |
| **Notifications** | To warn you before your limit and remind you of unpaid penalties. | — |
| **Photos you choose** | If you pick or share a payment receipt image, TubeTax reads its text on your phone (Google ML Kit, on-device) to confirm the payment. The image is not copied or uploaded. | Stays on your phone. |
| **Saved to Photos** | "Save QR" saves a UPI payment QR code to Pictures/TubeTax, only when you tap it. | Your phone's gallery. |

## Google ML Kit diagnostics

TubeTax uses Google's ML Kit to read payment receipts on your phone. ML Kit sends Google basic diagnostic information: device information (such as manufacturer, model and Android version), app information (package name and version) and performance metrics. Google uses it for diagnostics and usage analytics; it is encrypted in transit and not shared with third parties. Your receipt images and their text are not sent. See [ML Kit's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

## What TubeTax stores

On your phone only, in TubeTax's private storage: your rules (daily limit, penalty amount, payee's UPI ID and name), daily minutes in those apps, saved-up minutes, penalties and the UPI references of payments. Uninstalling TubeTax deletes all of it.

## Payments

TubeTax never handles money. When you choose to pay a penalty, TubeTax opens a UPI app you have installed (such as Google Pay, PhonePe or Paytm) with the payee and amount filled in, and you approve the payment there with your UPI PIN. TubeTax does not see your bank details, UPI PIN or balance.

## Children

TubeTax is meant for adults and is not directed at children under 18.

## Contact

Questions about this policy: open an issue at https://github.com/nathsagar24/tubetax/issues
