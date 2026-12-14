package com.tubetax.app

import android.app.Notification
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat

/**
 * TubeTax's guard. Uses notification access (not accessibility, which UPI apps refuse to work alongside).
 *
 * Every 3 s while the screen is on:
 *  - YouTube, Instagram or Netflix app in front?  (from Android's usage events)
 *  - any of them playing in a browser?  (media sessions + their notifications showing the site)
 *    → that playback time is added to today's total.
 *  - At zero allowance (strict mode): pause the video and put the time's-up screen in front.
 *
 * Also: confirms manual payments from the bank's SMS / the UPI app's notification,
 * and checks that TubeTax's protections are still switched on.
 */
class GuardListener : NotificationListenerService() {

    companion object {
        private const val TAG = "TubeTax"
        private const val TICK_MS = 3_000L

        fun component(ctx: Context) = ComponentName(ctx, GuardListener::class.java)
        fun isEnabled(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        private val SMS_APPS = setOf(
            "com.google.android.apps.messaging", "com.android.mms", "com.android.messaging",
            "com.samsung.android.messaging", "com.motorola.messaging", "com.oneplus.mms",
            "com.miui.smsextra", "com.truecaller",
        )
        /** Indian commercial SMS sender IDs (DLT headers) like "AX-HDFCBK", "JD-SBIUPI-S". A person can't send from one. */
        private val DLT_SENDER = Regex("^[A-Z]{2}-[A-Z0-9]{3,9}(-[A-Z])?$")
        fun isBankSender(title: String) = DLT_SENDER.matches(title.trim().uppercase())
    }

    private val handler = Handler(Looper.getMainLooper())
    private var foreground: String? = null
    private val resumed = HashMap<String, MutableSet<String>>()
    private var lastEventQuery = 0L
    private var lastTick = 0L
    private var lastBlockAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            try { onTick() } catch (e: Exception) { Log.w(TAG, "tick failed", e) }
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onListenerConnected() {
        Log.i(TAG, "guard connected")
        foreground = null
        resumed.clear()
        lastEventQuery = System.currentTimeMillis() - 3 * 60 * 60_000L
        lastTick = 0
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "guard disconnected")
        handler.removeCallbacks(tick)
        requestRebind(component(this))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------- the 3-second loop ----------

    private fun onTick() {
        val p = Prefs(this)
        Protection.check(this)
        if (!p.configured) return
        if (!getSystemService(PowerManager::class.java).isInteractive) { lastTick = 0; return }

        updateForeground()
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTick == 0L) 0L else minOf(now - lastTick, 2 * TICK_MS)
        lastTick = now

        val sessions = mediaControllers()
        val browserYt = sessions.filter { it.packageName !in Usage.LIMITED_APPS && isPlaying(it) && showsLimitedSite(it) }
        if (browserYt.isNotEmpty() && dt > 0) p.addBrowserYoutubeMs(Usage.today(), dt)

        val appInFront = foreground in Usage.LIMITED_APPS
        if (appInFront || browserYt.isNotEmpty()) {
            val ytApp = sessions.filter { it.packageName in Usage.LIMITED_APPS && isPlaying(it) }
            checkLimit(browserYt + ytApp, if (browserYt.isNotEmpty()) "browser" else "app")
        }
    }

    /** Keeps track of which app is in front, from usage events since the last check. */
    private fun updateForeground() {
        if (!Usage.hasAccess(this)) return
        val now = System.currentTimeMillis()
        // Android files these events a moment after their timestamp, so re-read the last 30 s each time
        // (replaying them in order always ends in the right state).
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(lastEventQuery - 30_000, now)
        lastEventQuery = now
        val e = UsageEvents.Event()
        val before = foreground
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val cls = e.className ?: ""
            when (e.eventType) {
                1 -> {                                                            // ACTIVITY_RESUMED
                    resumed.getOrPut(pkg) { mutableSetOf() }.add(cls)
                    foreground = pkg
                }
                2, 23 -> {                                                        // PAUSED / STOPPED
                    // Track each screen: an app's launcher screen can report "stopped" after
                    // the app's main screen has already opened.
                    resumed[pkg]?.remove(cls)
                    if (pkg == foreground && resumed[pkg].isNullOrEmpty()) foreground = null
                }
                16 -> { resumed.clear(); foreground = null }                      // SCREEN_NON_INTERACTIVE
            }
        }
        if (foreground != before) Log.i(TAG, "in front: $foreground")
    }

    private fun mediaControllers(): List<MediaController> = try {
        getSystemService(MediaSessionManager::class.java).getActiveSessions(component(this))
    } catch (e: SecurityException) {
        emptyList()
    }

    private fun isPlaying(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING

    /** Does this browser media session belong to a YouTube, Instagram or Netflix page? */
    private fun showsLimitedSite(c: MediaController): Boolean {
        val sb = StringBuilder()
        c.metadata?.let { md ->
            for (k in md.keySet()) md.getString(k)?.let { sb.append(it).append('\n') }
        }
        val notifs = try { activeNotifications } catch (_: Exception) { null } ?: emptyArray()
        for (n in notifs) if (n.packageName == c.packageName) sb.append(notificationText(n.notification)).append('\n')
        return Browser.mentionsLimitedSite(sb.toString())
    }

    private fun checkLimit(playing: List<MediaController>, where: String) {
        val p = Prefs(this)
        Ledger.closeFinishedDays(this).forEach { Notifier.penaltyDue(this, it) }
        val s = Ledger.today(this)
        Log.i(TAG, "check($where): used=${s.usedMs / 1000}s allowance=${s.allowanceMs / 1000}s unlocked=${s.unlocked}")
        if (s.unlocked) return
        val day = Usage.today()

        when {
            s.remainingMs <= 0 -> {
                if (p.strict) {
                    playing.forEach {
                        Log.i(TAG, "pausing ${it.packageName}")
                        it.transportControls.pause()
                    }
                    showBlockScreen(where)
                } else if (p.warnedOverDay != day) {
                    p.warnedOverDay = day
                    Notifier.simple(this, 2, "You're over today's YouTube, Instagram + Netflix allowance",
                        "Your saved-up minutes are used too, so today will cost ₹${p.penaltyRs}.")
                }
            }
            s.remainingMs <= 5 * 60_000L && p.warned5Day != day -> {
                p.warned5Day = day
                Notifier.simple(this, 1, "5 minutes of YouTube, Instagram + Netflix left",
                    "After that, ${if (p.strict) "YouTube, Instagram and Netflix get paused and blocked (apps and browser)" else "you owe ₹${p.penaltyRs}"}.")
            }
        }
    }

    private fun showBlockScreen(where: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBlockAt < 2_500) return
        lastBlockAt = now
        Log.i(TAG, "blocking ($where)")
        if (Settings.canDrawOverlays(this)) {
            startActivity(Intent(this, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } else {
            Notifier.simple(this, 4, "Time's up for YouTube, Instagram and Netflix today",
                "Allow \"Display over other apps\" for TubeTax so it can show the block screen.")
        }
    }

    // ---------- payment confirmation ----------

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { checkPayment(sbn) } catch (e: Exception) { Log.w(TAG, "payment check failed", e) }
    }

    private fun checkPayment(sbn: StatusBarNotification) {
        val pend = Payments.pending(this) ?: return
        if (sbn.postTime < pend.startedAt - 60_000) return
        val n = sbn.notification
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val pkg = sbn.packageName
        val fromUpiApp = pkg in Upi.installedApps(this, Upi.payIntent("x@y", "x", 1, "x"), null).map { it.pkg }
        val fromBankSms = (pkg in SMS_APPS || pkg == Telephony.Sms.getDefaultSmsPackage(this)) &&
            (isBankSender(title) || messagingSenders(n).any { isBankSender(it) })
        if (!fromUpiApp && !fromBankSms) return

        val p = Prefs(this)
        val utr = PaymentScreen.findUtr(notificationText(n), pend.amount, p.payeeVpa, p.payeeName) ?: return
        if (Payments.isUsed(this, utr)) {
            Log.i(TAG, "payment notification seen but UTR already used")
            return
        }
        Log.i(TAG, "manual payment confirmed from $pkg")
        Payments.complete(this, pend.kind, pend.day, pend.amount, "paid", utr, pend.reason)
        Notifier.simple(this, 3, "Payment confirmed", Payments.doneMessage(pend.kind, pend.amount))
    }

    // ---------- notification text helpers ----------

    private fun notificationText(n: Notification): String {
        val x: Bundle = n.extras
        val sb = StringBuilder()
        for (k in listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_INFO_TEXT,
                Notification.EXTRA_SUMMARY_TEXT)) {
            x.getCharSequence(k)?.let { sb.append(it).append('\n') }
        }
        x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { sb.append(it).append('\n') }
        messages(n).forEach { sb.append(it.getCharSequence("text") ?: "").append('\n') }
        return sb.toString()
    }

    @Suppress("DEPRECATION")
    private fun messages(n: Notification): List<Bundle> =
        n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { it as? Bundle }.orEmpty()

    /** Sender names in a MessagingStyle (SMS) notification. */
    private fun messagingSenders(n: Notification): List<String> = messages(n).mapNotNull { b ->
        b.getCharSequence("sender")?.toString()
            ?: (if (android.os.Build.VERSION.SDK_INT >= 28)
                b.getParcelable<android.app.Person>("sender_person")?.name?.toString() else null)
    }
}
