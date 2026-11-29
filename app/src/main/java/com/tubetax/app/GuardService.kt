package com.tubetax.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/**
 * 1. YouTube app: while it's in front, checks the remaining allowance every 15 s and,
 *    in strict mode, covers it with the block screen at zero.
 * 2. YouTube in a browser: while a browser is in front, reads its address bar every 3 s.
 *    Time on youtube.com counts toward the allowance, and it gets covered at zero too.
 * 3. Tamper guard: on Settings / package-installer screens about removing or disabling
 *    TubeTax, covers them with the "pay to uninstall" screen.
 */
object GuardStatus {
    fun isEnabled(ctx: android.content.Context): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = android.content.ComponentName(ctx, GuardService::class.java)
        return enabled.split(':').any { android.content.ComponentName.unflattenFromString(it) == me }
    }
}

class GuardService : AccessibilityService() {

    companion object { private const val TAG = "TubeTax" }

    private val handler = Handler(Looper.getMainLooper())
    private var youtubeInFront = false
    private var browserInFront: String? = null
    private var browserOnYoutube = false
    private var lastBrowserTick = 0L
    private var imePackages: Set<String> = emptySet()
    private var lastIntercept = 0L

    private val appTick = object : Runnable {
        override fun run() {
            if (!youtubeInFront) return
            checkLimit("app")
            handler.postDelayed(this, 15_000)
        }
    }

    private val browserTick = object : Runnable {
        override fun run() {
            val pkg = browserInFront ?: return
            checkBrowser(pkg)
            handler.postDelayed(this, 3_000)
        }
    }

    private val tamperCheck = Runnable { checkTamper() }
    private val paymentCheck = Runnable { checkPayment() }
    private var upiPackages: Set<String> = emptySet()
    private var upiPackagesAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        imePackages = getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.map { it.packageName }.toSet()
        Log.i(TAG, "guard connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return

        if (Tamper.isWatchedPackage(pkg)) {
            // Debounce: settings screens fire many content-changed events while they draw.
            handler.removeCallbacks(tamperCheck)
            handler.postDelayed(tamperCheck, 250)
        }

        if (isUpiApp(pkg) && Payments.pending(this) != null) {
            handler.removeCallbacks(paymentCheck)
            handler.postDelayed(paymentCheck, 400)
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // Keyboard and notification shade pop over apps without leaving them.
        if (pkg == "com.android.systemui" || pkg in imePackages) return

        val isYt = pkg == Usage.YOUTUBE
        if (isYt != youtubeInFront) {
            youtubeInFront = isYt
            handler.removeCallbacks(appTick)
            if (isYt) handler.post(appTick)
            Log.i(TAG, "youtube app in front: $isYt")
        }

        val browser = pkg.takeIf { Browser.isBrowser(it) }
        if (browser != browserInFront) {
            if (browserInFront != null) recordBrowserTime() // flush time up to leaving
            browserInFront = browser
            browserOnYoutube = false
            lastBrowserTick = 0
            handler.removeCallbacks(browserTick)
            if (browser != null) handler.post(browserTick)
            Log.i(TAG, "browser in front: $browser")
        } else if (browser != null) {
            // New page/tab inside the same browser: check soon.
            handler.removeCallbacks(browserTick)
            handler.postDelayed(browserTick, 500)
        }
    }

    private fun checkBrowser(pkg: String) {
        val root = rootInActiveWindow
        if (root != null && root.packageName?.toString() == pkg) {
            // If the bar isn't visible (fullscreen video), keep the last known answer.
            Browser.addressBarText(root, pkg)?.let {
                val yt = Browser.isYoutubeUrl(it)
                if (yt != browserOnYoutube) Log.i(TAG, "browser youtube=$yt")
                recordBrowserTime()
                browserOnYoutube = yt
            }
        }
        recordBrowserTime()
        if (browserOnYoutube) checkLimit("browser")
    }

    /** Adds the time since the last tick to today's browser-YouTube total, if we were on YouTube. */
    private fun recordBrowserTime() {
        val now = SystemClock.elapsedRealtime()
        if (browserOnYoutube && lastBrowserTick > 0) {
            Prefs(this).addBrowserYoutubeMs(Usage.today(), minOf(now - lastBrowserTick, 10_000L))
        }
        lastBrowserTick = now
    }

    private fun isUpiApp(pkg: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - upiPackagesAt > 60_000 || upiPackagesAt == 0L) {
            upiPackages = Upi.installedApps(this, Upi.payIntent("x@y", "x", 1, "x"), null).map { it.pkg }.toSet()
            upiPackagesAt = now
        }
        return pkg in upiPackages
    }

    /** A manual payment is waiting: does the UPI app on screen show it as done? */
    private fun checkPayment() {
        val pend = Payments.pending(this) ?: return
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (!isUpiApp(pkg)) return
        val p = Prefs(this)
        val utr = PaymentScreen.findUtr(Tamper.screenText(root, 1500), pend.amount, p.payeeVpa, p.payeeName) ?: return
        if (Payments.isUsed(this, utr)) {
            Log.i(TAG, "payment screen seen but UTR already used")
            return
        }
        Log.i(TAG, "manual payment confirmed from $pkg")
        Payments.complete(this, pend.kind, pend.day, pend.amount, "paid", utr)
        Notifier.simple(this, 3, "Payment confirmed", Payments.doneMessage(pend.kind, pend.amount))
    }

    private fun checkTamper() {
        val p = Prefs(this)
        if (!p.configured || System.currentTimeMillis() < p.uninstallAllowedUntil) return
        val root = rootInActiveWindow ?: return
        if (!Tamper.isWatchedPackage(root.packageName?.toString() ?: "")) return
        val text = Tamper.screenText(root)
        if (!Tamper.looksLikeTampering(text, AdminReceiver.isActive(this), Usage.hasAccess(this))) return

        val now = SystemClock.uptimeMillis()
        if (now - lastIntercept < 1500) return
        lastIntercept = now
        Log.i(TAG, "tamper screen intercepted")
        // Cover the screen directly. (Pressing Home first makes Android hold back
        // activity starts for ~5 s, so the cover would never show up.)
        startActivity(
            Intent(this, UninstallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun checkLimit(where: String) {
        val p = Prefs(this)
        if (!p.configured) return
        Ledger.closeFinishedDays(this).forEach { Notifier.penaltyDue(this, it) }

        val s = Ledger.today(this)
        Log.i(TAG, "check($where): used=${s.usedMs / 1000}s allowance=${s.allowanceMs / 1000}s unlocked=${s.unlocked}")
        if (s.unlocked) return
        val day = Usage.today()

        when {
            s.remainingMs <= 0 -> {
                if (p.strict) {
                    Log.i(TAG, "blocking ($where)")
                    startActivity(
                        Intent(this, BlockActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                } else if (p.warnedOverDay != day) {
                    p.warnedOverDay = day
                    Notifier.simple(this, 2,
                        "You're over today's YouTube allowance",
                        "Your saved-up minutes are used too, so today will cost ₹${p.penaltyRs}. Watching more won't add to it, but it won't help either.")
                }
            }
            s.remainingMs <= 5 * 60_000L && p.warned5Day != day -> {
                p.warned5Day = day
                Notifier.simple(this, 1, "5 minutes of YouTube left",
                    "After that, ${if (p.strict) "YouTube gets blocked (app and browser)" else "you owe ₹${p.penaltyRs}"}.")
            }
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
