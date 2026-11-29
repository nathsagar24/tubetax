package com.tubetax.app

import android.content.Context
import android.provider.Settings

/**
 * TubeTax can't stop you switching its permissions off (that needs accessibility, which UPI apps
 * refuse to run alongside). Instead it notices and charges the uninstall fee, once per day.
 */
object Protection {

    data class Status(val usage: Boolean, val guard: Boolean, val overlay: Boolean, val admin: Boolean)

    fun status(ctx: Context) = Status(
        usage = Usage.hasAccess(ctx),
        guard = GuardListener.isEnabled(ctx),
        overlay = Settings.canDrawOverlays(ctx),
        admin = AdminReceiver.isActive(ctx),
    )

    fun check(ctx: Context) {
        val p = Prefs(ctx)
        if (!p.configured) return
        if (System.currentTimeMillis() < p.uninstallAllowedUntil) return
        val s = status(ctx)
        if (s.admin) p.adminWasActive = true
        // Start enforcing once everything has been switched on at least once (so setup isn't charged).
        if (s.usage && s.guard && s.overlay) p.protectionArmed = true
        if (!p.protectionArmed) return

        val off = buildList {
            if (!s.usage) add("Usage access")
            if (!s.guard) add("Notification access")
            if (!s.overlay) add("Display over other apps")
            if (p.adminWasActive && !s.admin) add("Uninstall protection")
        }
        if (off.isNotEmpty()) charge(ctx, off.joinToString(", "))
    }

    private fun charge(ctx: Context, what: String) {
        val p = Prefs(ctx)
        val day = Usage.today()
        if (p.penalties.any { it.day == day && it.reason == Penalty.TAMPER }) return
        val fee = p.uninstallFeeRs
        if (fee <= 0) return
        val pen = Penalty(day, fee, "due", null, Penalty.TAMPER)
        p.penalties = p.penalties + pen
        Notifier.simple(ctx, 5, "TubeTax protection switched off",
            "$what was turned off, so ₹$fee was added. Turn it back on in TubeTax.")
        Notifier.penaltyDue(ctx, pen)
    }
}
