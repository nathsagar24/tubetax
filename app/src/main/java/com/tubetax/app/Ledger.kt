package com.tubetax.app

import android.content.Context

data class TodayStatus(
    val usedMs: Long,
    val limitMs: Long,
    val bankMs: Long,
    val allowanceMs: Long,
    val remainingMs: Long,
    val unlocked: Boolean,
)

/**
 * The rules:
 *  - Each day you get `limit` minutes plus whatever you've saved up (the "bank").
 *  - Under the limit → the unused minutes go into the bank (capped at maxBank).
 *  - Over the limit → the overage is taken from the bank. If the bank can't cover it,
 *    the bank goes to zero and that day costs you the penalty (unless you already paid to unlock it).
 *  - Days are closed out lazily the next time anything in the app runs, so nothing is missed
 *    even if the phone was off.
 */
object Ledger {

    fun closeFinishedDays(ctx: Context): List<Penalty> =
        closeFinishedDays(ctx, Usage.today(), { Prefs(ctx).browserYoutubeMs(it) }, { Usage.instagramMsForDay(ctx, it) },
            { Usage.netflixMsForDay(ctx, it) }) {
            youtubeMsForDay(ctx, it)
        }

    /**
     * Everything that counts toward the shared budget for a day: YouTube, Instagram and Netflix apps (from
     * Android's usage log) + any of them playing in a browser (from the guard).
     */
    fun youtubeMsForDay(ctx: Context, day: Long): Long =
        Usage.limitedAppsMsForDay(ctx, day) + Prefs(ctx).browserYoutubeMs(day)

    /** Testable core: `usageFor(day)` gives YouTube ms watched on that epoch day. */
    @Synchronized
    fun closeFinishedDays(
        ctx: Context, today: Long, browserFor: (Long) -> Long = { 0L }, instagramFor: (Long) -> Long = { 0L },
        netflixFor: (Long) -> Long = { 0L },
        usageFor: (Long) -> Long,
    ): List<Penalty> {
        val p = Prefs(ctx)
        if (!p.configured) return emptyList()
        if (p.lastClosedDay < 0) p.lastClosedDay = today - 1

        val newPenalties = mutableListOf<Penalty>()
        val all = p.penalties.toMutableList()
        var bank = p.bankMs
        var d = p.lastClosedDay + 1
        val history = p.history.toMutableList()
        while (d < today) {
            applyPendingRulesIfDue(p, d)
            val used = usageFor(d)
            val limit = p.limitMin * 60_000L
            val cap = p.maxBankMin * 60_000L
            val bankBefore = bank
            if (used <= limit) {
                bank = minOf(cap, bank + (limit - used))
            } else {
                val over = used - limit
                if (bank >= over) {
                    bank -= over
                } else {
                    bank = 0
                    val alreadyPaid = d in p.unlockedDays || all.any { it.day == d && it.reason == Penalty.YOUTUBE }
                    if (!alreadyPaid && p.penaltyRs > 0) {
                        val pen = Penalty(d, p.penaltyRs, "due")
                        all += pen
                        newPenalties += pen
                    }
                }
            }
            history.removeAll { it.day == d }
            val browser = minOf(used, browserFor(d))
            val insta = minOf(used - browser, instagramFor(d))
            val nflx = minOf(used - browser - insta, netflixFor(d))
            history += DayRecord(d, used, browser, limit, bank - bankBefore, insta, nflx)
            p.lastClosedDay = d
            d++
        }
        p.history = history.sortedBy { it.day }.takeLast(90)
        applyPendingRulesIfDue(p, today)
        p.bankMs = bank
        p.penalties = all
        // Keep the unlocked-days set small.
        p.unlockedDays = p.unlockedDays.filter { it >= today - 30 }.toSet()
        return newPenalties
    }

    fun today(ctx: Context): TodayStatus {
        val p = Prefs(ctx)
        val day = Usage.today()
        val used = youtubeMsForDay(ctx, day)
        val limit = p.limitMin * 60_000L
        val allowance = limit + p.bankMs
        return TodayStatus(
            usedMs = used,
            limitMs = limit,
            bankMs = p.bankMs,
            allowanceMs = allowance,
            remainingMs = allowance - used,
            unlocked = day in p.unlockedDays,
        )
    }

    data class Rules(
        val limitMin: Int, val penaltyRs: Int, val maxBankMin: Int, val strict: Boolean,
        val uninstallFeeRs: Int, val vpa: String, val name: String,
    )

    fun currentOrPendingRules(p: Prefs) = if (p.pendingFromDay >= 0)
        Rules(p.pendingLimitMin, p.pendingPenaltyRs, p.pendingMaxBankMin, p.pendingStrict,
            p.pendingUninstallFeeRs, p.pendingVpa, p.pendingName)
    else Rules(p.limitMin, p.penaltyRs, p.maxBankMin, p.strict, p.uninstallFeeRs, p.payeeVpa, p.payeeName)

    /**
     * First save applies immediately. After that every change (including who gets paid)
     * waits until tomorrow, so you can't dodge a penalty by editing settings in the moment.
     */
    fun saveRules(ctx: Context, r: Rules) {
        val p = Prefs(ctx)
        if (!p.configured) {
            p.limitMin = r.limitMin; p.penaltyRs = r.penaltyRs; p.maxBankMin = r.maxBankMin; p.strict = r.strict
            p.uninstallFeeRs = r.uninstallFeeRs; p.payeeVpa = r.vpa; p.payeeName = r.name
            p.lastClosedDay = Usage.today() - 1
            p.configured = true
            return
        }
        val active = Rules(p.limitMin, p.penaltyRs, p.maxBankMin, p.strict, p.uninstallFeeRs, p.payeeVpa, p.payeeName)
        if (r == active) {
            p.pendingFromDay = -1
            return
        }
        // Filling in a missing payee is allowed right away (nothing to dodge yet).
        if (!p.hasPayee && r.copy(vpa = p.payeeVpa, name = p.payeeName) == active) {
            p.payeeVpa = r.vpa; p.payeeName = r.name
            p.pendingFromDay = -1
            return
        }
        p.pendingLimitMin = r.limitMin
        p.pendingPenaltyRs = r.penaltyRs
        p.pendingMaxBankMin = r.maxBankMin
        p.pendingStrict = r.strict
        p.pendingUninstallFeeRs = r.uninstallFeeRs
        p.pendingVpa = r.vpa
        p.pendingName = r.name
        p.pendingFromDay = Usage.today() + 1
    }

    private fun applyPendingRulesIfDue(p: Prefs, day: Long) {
        val from = p.pendingFromDay
        if (from in 0..day) {
            p.limitMin = p.pendingLimitMin
            p.penaltyRs = p.pendingPenaltyRs
            p.maxBankMin = p.pendingMaxBankMin
            p.strict = p.pendingStrict
            p.uninstallFeeRs = p.pendingUninstallFeeRs
            p.payeeVpa = p.pendingVpa
            p.payeeName = p.pendingName
            p.pendingFromDay = -1
        }
    }

    fun markPenalty(ctx: Context, day: Long, status: String, txnId: String?, reason: String = Penalty.YOUTUBE) {
        val p = Prefs(ctx)
        p.penalties = p.penalties.map {
            if (it.day == day && it.reason == reason && it.isDue) it.copy(status = status, txnId = txnId) else it
        }
    }

    /** Paid the uninstall fee: settle all dues, record it, and open a 10-minute uninstall window. */
    fun recordUninstallPaid(ctx: Context, amount: Int, txnId: String?) {
        val p = Prefs(ctx)
        val settled = p.penalties.map { if (it.isDue) it.copy(status = "paid", txnId = txnId) else it }
        p.penalties = settled + Penalty(Usage.today(), amount, "uninstall", txnId)
        p.uninstallAllowedUntil = System.currentTimeMillis() + 10 * 60_000L
    }

    fun recordUnlock(ctx: Context, day: Long, amount: Int, txnId: String?) {
        val p = Prefs(ctx)
        p.unlockedDays = p.unlockedDays + day
        p.penalties = p.penalties.filterNot { it.day == day && it.reason == Penalty.YOUTUBE } +
            Penalty(day, amount, "unlock", txnId)
    }
}
