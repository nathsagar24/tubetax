package com.tubetax.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/**
 * 1. YouTube guard: while YouTube is in front, checks the remaining allowance every 15 s and,
 *    in strict mode, sends you home with the block screen at zero.
 * 2. Tamper guard: on Settings / package-installer screens, if the screen is about removing or
 *    disabling TubeTax, backs out and shows the "pay to uninstall" screen instead.
 */
class GuardService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var youtubeInFront = false
    private var imePackages: Set<String> = emptySet()
    private var lastIntercept = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!youtubeInFront) return
            checkYoutube()
            handler.postDelayed(this, 15_000)
        }
    }

    private val tamperCheck = Runnable { checkTamper() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        imePackages = getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.map { it.packageName }.toSet()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return

        if (Tamper.isWatchedPackage(pkg)) {
            // Debounce: settings screens fire many content-changed events while they draw.
            handler.removeCallbacks(tamperCheck)
            handler.postDelayed(tamperCheck, 250)
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // Keyboard and notification shade pop over YouTube without leaving it.
        if (pkg == "com.android.systemui" || pkg in imePackages) return

        val isYt = pkg == Usage.YOUTUBE
        if (isYt && !youtubeInFront) {
            youtubeInFront = true
            handler.removeCallbacks(tick)
            handler.post(tick)
        } else if (!isYt && youtubeInFront) {
            youtubeInFront = false
            handler.removeCallbacks(tick)
        }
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
        performGlobalAction(GLOBAL_ACTION_BACK)
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(
            Intent(this, UninstallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun checkYoutube() {
        val p = Prefs(this)
        if (!p.configured || !Usage.hasAccess(this)) return
        Ledger.closeFinishedDays(this).forEach { Notifier.penaltyDue(this, it) }

        val s = Ledger.today(this)
        if (s.unlocked) return
        val day = Usage.today()

        when {
            s.remainingMs <= 0 -> {
                if (p.strict) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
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
                    "After that, ${if (p.strict) "YouTube gets blocked" else "you owe ₹${p.penaltyRs}"}.")
            }
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
