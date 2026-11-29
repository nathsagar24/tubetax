package com.tubetax.app

import android.content.Context
import android.graphics.Bitmap
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.FileOutputStream

/**
 * Runs on a real (emulated) phone. Drives the actual screens, checks the saved state,
 * and saves screenshots to the app's files dir (pulled by scripts/e2e.sh).
 * Leaves the app configured so the e2e script can test uninstall protection afterwards.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ScreensTest {

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = inst.targetContext

    private fun shot(name: String) {
        Thread.sleep(1500)
        val bmp: Bitmap = inst.uiAutomation.takeScreenshot() ?: return
        val dir = File(ctx.filesDir, "shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun type(id: Int, text: String) = onView(withId(id)).perform(scrollTo(), replaceText(text))

    @Test
    fun a_setupThroughTheUi() {
        ctx.getSharedPreferences("tubetax", Context.MODE_PRIVATE).edit().clear().commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("01_main_fresh")
            type(R.id.etLimit, "45")
            type(R.id.etPenalty, "150")
            type(R.id.etMaxBank, "200")
            type(R.id.etUninstallFee, "700")
            type(R.id.etVpa, "friend@okicici")
            type(R.id.etName, "Friend")
            closeSoftKeyboard()
            onView(withId(R.id.btnSave)).perform(scrollTo(), click())

            val p = Prefs(ctx)
            assertTrue(p.configured)
            assertEquals(45, p.limitMin)
            assertEquals(150, p.penaltyRs)
            assertEquals(200, p.maxBankMin)
            assertEquals(700, p.uninstallFeeRs)
            assertEquals("friend@okicici", p.payeeVpa)
            assertEquals("Friend", p.payeeName)
            assertTrue(p.strict)

            onView(withId(R.id.tvRemaining)).perform(scrollTo())
            shot("02_main_configured")
        }
    }

    @Test
    fun b_badUpiIdIsRejectedAndChangesWaitForTomorrow() {
        ActivityScenario.launch(MainActivity::class.java).use {
            type(R.id.etVpa, "not-a-upi-id")
            closeSoftKeyboard()
            onView(withId(R.id.btnSave)).perform(scrollTo(), click())
            assertEquals("friend@okicici", Prefs(ctx).payeeVpa)
            assertEquals(-1L, Prefs(ctx).pendingFromDay)

            type(R.id.etVpa, "me@ybl")
            type(R.id.etLimit, "300")
            closeSoftKeyboard()
            onView(withId(R.id.btnSave)).perform(scrollTo(), click())
            val p = Prefs(ctx)
            assertEquals("friend@okicici", p.payeeVpa) // not yet
            assertEquals(45, p.limitMin)               // not yet
            assertEquals(Usage.today() + 1, p.pendingFromDay)
            onView(withId(R.id.tvPending)).perform(scrollTo())
            shot("03_pending_change")

            // Put it back so the rest of the run uses the original rules.
            type(R.id.etVpa, "friend@okicici")
            type(R.id.etLimit, "45")
            closeSoftKeyboard()
            onView(withId(R.id.btnSave)).perform(scrollTo(), click())
            assertEquals(-1L, Prefs(ctx).pendingFromDay)
        }
    }

    @Test
    fun c1_failedUpiPaymentCanBePaidManuallyWithUtr() {
        Prefs(ctx).penalties = listOf(Penalty(Usage.today() - 2, 999, "due")) // fake UPI refuses ₹999
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withText("Pay")).perform(scrollTo(), click())
            Thread.sleep(3000)
            onView(withText("Payment didn't go through")).inRoot(isDialog()).check(matches(isDisplayed()))
            shot("04b_payment_failed")
            onView(withText("Pay manually")).inRoot(isDialog()).perform(click())
            Thread.sleep(800)
            shot("04c_pay_manually")
            onView(withText("Copy UPI ID")).inRoot(isDialog()).perform(click())
            val clip = InstrumentationRegistry.getInstrumentation().runOnMainSync {}.let {
                ctx.getSystemService(android.content.ClipboardManager::class.java)
            }
            Thread.sleep(300)
            onView(withHint(PayActivity.UTR_HINT)).inRoot(isDialog()).perform(replaceText("12345"))
            onView(withText("Confirm")).inRoot(isDialog()).perform(click())
            Thread.sleep(500)
            assertEquals(999, Prefs(ctx).totalDueRs) // bad UTR rejected
            onView(withHint(PayActivity.UTR_HINT)).inRoot(isDialog()).perform(replaceText("123456789012"))
            onView(withText("Confirm")).inRoot(isDialog()).perform(click())
            Thread.sleep(1500)
        }
        val pen = Prefs(ctx).penalties.single()
        assertEquals("paid_manual", pen.status)
        assertEquals("123456789012", pen.txnId)
    }

    @Test
    fun c_payingAPenaltyThroughUpiMarksItPaid() {
        val p = Prefs(ctx)
        p.penalties = listOf(Penalty(Usage.today() - 1, 150, "due"))
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.penaltyList)).perform(scrollTo())
            shot("04_penalty_due")
            onView(withText("Pay")).perform(scrollTo(), click()) // → fake UPI app → SUCCESS
            Thread.sleep(4000)
        }
        val pen = Prefs(ctx).penalties.single()
        assertEquals("paid", pen.status)
        assertTrue(pen.txnId.orEmpty(), pen.txnId.orEmpty().startsWith("FAKE"))
        assertEquals(0, Prefs(ctx).totalDueRs)
    }

    @Test
    fun d_blockScreenWhenTimeIsUp() {
        val p = Prefs(ctx)
        p.limitMin = 0
        p.bankMs = 0
        try {
            ActivityScenario.launch(BlockActivity::class.java).use { sc ->
                shot("05_block_screen")
                sc.onActivity { a ->
                    val btn = a.findViewById<Button>(R.id.btnPayUnlock).text.toString()
                    assertTrue(btn, btn.contains("₹150") && btn.contains("Friend"))
                }
                // Pay to unlock → fake UPI app → SUCCESS → today unlocked.
                onView(withId(R.id.btnPayUnlock)).perform(click())
                Thread.sleep(4000)
                assertTrue(Ledger.today(ctx).unlocked)
                assertTrue(Prefs(ctx).penalties.any { it.status == "unlock" && it.amount == 150 })
            }
        } finally {
            p.limitMin = 45
        }
    }

    @Test
    fun e_uninstallScreenChargesFeePlusDues() {
        ActivityScenario.launch(UninstallActivity::class.java).use { sc ->
            shot("06_uninstall_screen")
            sc.onActivity { a ->
                val title = a.findViewById<TextView>(R.id.tvBlockTitle).text.toString()
                assertTrue(title, title.contains("₹700")) // fee only: the penalty was paid in test c
            }
        }
    }

    @Test
    fun z_prepareForYoutubeEndToEnd() {
        // scripts/e2e.sh then opens a stand-in YouTube and expects the block screen after ~1 minute.
        // commit() (not apply()) so it's on disk before the test process is killed.
        ctx.getSharedPreferences("tubetax", Context.MODE_PRIVATE).edit()
            .putInt("limitMin", 1).putLong("bankMs", 0).remove("unlocked").commit()
        assertEquals(60_000L, Ledger.today(ctx).allowanceMs)
    }
}
