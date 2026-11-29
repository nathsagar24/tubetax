package com.tubetax.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class LedgerTest {

    private lateinit var ctx: Context
    private val today = Usage.today()
    private fun min(m: Int) = m * 60_000L

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("tubetax", Context.MODE_PRIVATE).edit().clear().commit()
        // 60 min/day, ₹100 penalty, 300 min rollover cap, ₹500 uninstall fee
        Ledger.saveRules(ctx, Ledger.Rules(60, 100, 300, true, 500, "friend@okicici", "Friend"))
    }

    private fun close(usage: Map<Long, Int>, upTo: Long = today) =
        Ledger.closeFinishedDays(ctx, upTo) { day -> min(usage[day] ?: 0) }

    @Test
    fun firstSaveAppliesImmediatelyAndStartsFromToday() {
        val p = Prefs(ctx)
        assertTrue(p.configured)
        assertEquals(60, p.limitMin)
        assertEquals("friend@okicici", p.payeeVpa)
        assertEquals(today - 1, p.lastClosedDay)
        assertTrue(close(emptyMap()).isEmpty()) // nothing in the past gets judged
    }

    @Test
    fun unusedMinutesRollOverAndAreCapped() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 3
        close(mapOf(today - 2 to 20, today - 1 to 50)) // saves 40 + 10
        assertEquals(min(50), p.bankMs)
        assertEquals(min(110), Ledger.today(ctx).allowanceMs) // 60 + 50

        p.lastClosedDay = today - 11
        close((1..10).associate { today - it to 0 }) // 10 × 60 = 600 saved, capped at 300
        assertEquals(min(300), p.bankMs)
    }

    @Test
    fun overageCoveredBySavedMinutesCostsNothing() {
        val p = Prefs(ctx)
        p.bankMs = min(30)
        p.lastClosedDay = today - 2
        val pens = close(mapOf(today - 1 to 80)) // 20 over, bank 30
        assertTrue(pens.isEmpty())
        assertEquals(min(10), p.bankMs)
    }

    @Test
    fun overageBeyondSavedMinutesCreatesOnePenalty() {
        val p = Prefs(ctx)
        p.bankMs = min(10)
        p.lastClosedDay = today - 2
        val pens = close(mapOf(today - 1 to 90)) // 30 over, bank 10
        assertEquals(1, pens.size)
        assertEquals(100, pens[0].amount)
        assertTrue(pens[0].isDue)
        assertEquals(0L, p.bankMs)
        assertEquals(100, p.totalDueRs)
        // Running again doesn't double-charge.
        assertTrue(close(mapOf(today - 1 to 90)).isEmpty())
        assertEquals(1, p.penalties.size)
    }

    @Test
    fun dayAlreadyUnlockedByPayingIsNotChargedAgain() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 2
        Ledger.recordUnlock(ctx, today - 1, 100, "T1")
        assertTrue(close(mapOf(today - 1 to 200)).isEmpty())
        assertEquals(0, p.totalDueRs)
    }

    @Test
    fun severalMissedDaysAreAllClosed() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 4
        val pens = close(mapOf(today - 3 to 120, today - 2 to 0, today - 1 to 200))
        // day -3: 60 over, no bank → penalty. day -2: +60 bank. day -1: 140 over, bank 60 → penalty.
        assertEquals(listOf(today - 3, today - 1), pens.map { it.day })
        assertEquals(today - 1, p.lastClosedDay)
    }

    @Test
    fun ruleAndPayeeChangesWaitUntilTomorrow() {
        val p = Prefs(ctx)
        Ledger.saveRules(ctx, Ledger.Rules(500, 1, 300, false, 0, "me@ybl", "Me"))
        assertEquals(60, p.limitMin)
        assertEquals("friend@okicici", p.payeeVpa)
        assertEquals(500, p.uninstallFeeRs)
        assertEquals(today + 1, p.pendingFromDay)

        close(emptyMap(), upTo = today)
        assertEquals(60, p.limitMin) // still today

        // Tomorrow: today is judged with the OLD rules, then the new ones take over.
        val pens = close(mapOf(today to 200), upTo = today + 1)
        assertEquals(1, pens.size)
        assertEquals(100, pens[0].amount)
        assertEquals(500, p.limitMin)
        assertEquals(1, p.penaltyRs)
        assertEquals(0, p.uninstallFeeRs)
        assertEquals("me@ybl", p.payeeVpa)
        assertFalse(p.strict)
        assertEquals(-1L, p.pendingFromDay)
    }

    @Test
    fun savingUnchangedRulesCancelsPendingChange() {
        val p = Prefs(ctx)
        Ledger.saveRules(ctx, Ledger.Rules(90, 100, 300, true, 500, "friend@okicici", "Friend"))
        assertEquals(today + 1, p.pendingFromDay)
        Ledger.saveRules(ctx, Ledger.Rules(60, 100, 300, true, 500, "friend@okicici", "Friend"))
        assertEquals(-1L, p.pendingFromDay)
    }

    @Test
    fun missingPayeeCanBeFilledInImmediately() {
        ctx.getSharedPreferences("tubetax", Context.MODE_PRIVATE).edit().clear().commit()
        Ledger.saveRules(ctx, Ledger.Rules(60, 100, 300, true, 500, "", ""))
        Ledger.saveRules(ctx, Ledger.Rules(60, 100, 300, true, 500, "pal@upi", "Pal"))
        val p = Prefs(ctx)
        assertEquals("pal@upi", p.payeeVpa)
        assertEquals(-1L, p.pendingFromDay)
    }

    @Test
    fun payingUninstallFeeSettlesDuesAndOpensWindow() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 2
        close(mapOf(today - 1 to 200))
        assertEquals(100, p.totalDueRs)
        val before = System.currentTimeMillis()
        Ledger.recordUninstallPaid(ctx, 600, "TX")
        assertEquals(0, p.totalDueRs)
        assertTrue(p.uninstallAllowedUntil >= before + 9 * 60_000L)
        assertTrue(p.penalties.any { it.status == "uninstall" && it.amount == 600 })
    }

    @Test
    fun browserYoutubeTimeCountsTowardTheLimit() {
        val p = Prefs(ctx)
        p.addBrowserYoutubeMs(today, min(25))
        p.addBrowserYoutubeMs(today, min(5))
        assertEquals(min(30), p.browserYoutubeMs(today))
        assertTrue(Ledger.today(ctx).usedMs >= min(30))

        // A past day: 40 min app + 30 min browser = 70 > 60 → penalty.
        p.lastClosedDay = today - 2
        p.addBrowserYoutubeMs(today - 1, min(30))
        val pens = Ledger.closeFinishedDays(ctx, today) { d -> min(if (d == today - 1) 40 else 0) + p.browserYoutubeMs(d) }
        assertEquals(1, pens.size)
    }

    @Test
    fun protectionPenaltyIsSeparateFromYoutubePenalty() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 2
        p.penalties = listOf(Penalty(today - 1, 500, "due", null, Penalty.TAMPER))
        // Going over the limit the same day still costs the YouTube penalty too.
        val pens = close(mapOf(today - 1 to 200))
        assertEquals(1, pens.size)
        assertEquals(600, p.totalDueRs)
        // Paying one doesn't pay the other.
        Ledger.markPenalty(ctx, today - 1, "paid", "X1", Penalty.TAMPER)
        assertEquals(100, p.totalDueRs)
        Ledger.markPenalty(ctx, today - 1, "paid", "X2")
        assertEquals(0, p.totalDueRs)
    }

    @Test
    fun markingPenaltyPaidClearsIt() {
        val p = Prefs(ctx)
        p.lastClosedDay = today - 2
        close(mapOf(today - 1 to 200))
        Ledger.markPenalty(ctx, today - 1, "paid", "UPI123")
        assertEquals(0, p.totalDueRs)
        assertEquals("UPI123", p.penalties.single().txnId)
    }
}
