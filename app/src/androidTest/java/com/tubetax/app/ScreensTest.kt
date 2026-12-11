package com.tubetax.app

import android.app.UiAutomation
import android.content.Context
import android.content.Intent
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
    // Don't let the test's UiAutomation switch off TubeTax's own accessibility guard.
    private val ua: UiAutomation by lazy { inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES) }
    private val ctx: Context = inst.targetContext

    private fun shot(name: String) {
        Thread.sleep(1500)
        val bmp: Bitmap = ua.takeScreenshot() ?: return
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
            onView(withId(R.id.navRules)).perform(click())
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

    private fun sh(cmd: String) {
        val pfd = ua.executeShellCommand(cmd)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private fun showReceipt(text: String) {
        ctx.startActivity(Intent().setClassName("com.tubetax.fakeupi", "com.tubetax.fakeupi.ReceiptActivity")
            .putExtra("text", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
    }

    private fun savedQrCount(): Int {
        val c = ctx.contentResolver.query(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(android.provider.MediaStore.Images.Media._ID),
            "${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("TubeTax-pay-999-%"), null)
        return c?.use { it.count } ?: 0
    }

    private val receipt999 = "Payment successful\n₹999\nPaid to Friend\nfriend@okicici\nUPI transaction ID\n432198765432"

    @Test
    fun c1_failedUpiPaymentIsConfirmedOnlyFromARealPaymentNotification() {
        // Make sure the guard (notification listener) is running in this process.
        // (Pause protection checks while we flip it, or that would count as switching it off.)
        Prefs(ctx).uninstallAllowedUntil = System.currentTimeMillis() + 60_000
        sh("cmd notification disallow_listener com.tubetax.app/com.tubetax.app.GuardListener")
        Thread.sleep(1000)
        sh("cmd notification allow_listener com.tubetax.app/com.tubetax.app.GuardListener")
        Thread.sleep(3000)
        Prefs(ctx).uninstallAllowedUntil = 0

        val today = Usage.today()
        Prefs(ctx).penalties = listOf(Penalty(today - 2, 999, "due")) // fake UPI refuses ₹999
        // Let the restarted guard settle; launching during that can leave the scenario without a state.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(1500)
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withText("Pay")).perform(scrollTo(), click())
            Thread.sleep(3000)
            onView(withText("Payment didn't go through")).inRoot(isDialog()).check(matches(isDisplayed()))
            shot("04b_payment_failed")
            onView(withText("Pay by QR")).inRoot(isDialog()).perform(click())
            Thread.sleep(800)
            shot("04c_pay_by_qr")
            onView(withText("Copy UPI ID")).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("Cancel")).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("Save QR")).inRoot(isDialog()).perform(scrollTo(), click())
            Thread.sleep(800)
            assertTrue("QR saved to Photos", savedQrCount() > 0)
            assertEquals(999, Payments.pending(ctx)?.amount)

            // A payment notification for the wrong amount doesn't count.
            showReceipt(receipt999.replace("₹999", "₹99"))
            Thread.sleep(4000)
            assertEquals(999, Prefs(ctx).totalDueRs)

            // The right one does.
            showReceipt(receipt999)
            Thread.sleep(4000)
            shot("04d_receipt_seen")
        }
        val pen = Prefs(ctx).penalties.single()
        assertEquals("paid", pen.status)
        assertEquals("432198765432", pen.txnId)
        assertEquals(null, Payments.pending(ctx))

        // The same payment can't pay a second penalty.
        Prefs(ctx).penalties = listOf(Penalty(today - 3, 999, "due"))
        Payments.startPending(ctx, PayActivity.KIND_PENALTY, today - 3, 999)
        showReceipt(receipt999)
        Thread.sleep(4000)
        assertEquals(999, Prefs(ctx).totalDueRs)
        Payments.clearPending(ctx)
        Prefs(ctx).penalties = emptyList()
    }

    private fun receiptImage(lines: List<String>): android.net.Uri {
        val bmp = Bitmap.createBitmap(1080, 1500, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK; textSize = 56f
        }
        lines.forEachIndexed { i, l -> c.drawText(l, 80f, 200f + i * 110f, paint) }
        val f = File(ctx.cacheDir, "receipt-${System.nanoTime()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return android.net.Uri.fromFile(f)
    }

    private fun checkReceipt(uri: android.net.Uri): ReceiptCheck.Result {
        val latch = java.util.concurrent.CountDownLatch(1)
        var result: ReceiptCheck.Result? = null
        inst.runOnMainSync { ReceiptCheck.check(ctx, uri) { r -> result = r; latch.countDown() } }
        assertTrue("OCR finished", latch.await(30, java.util.concurrent.TimeUnit.SECONDS))
        return result!!
    }

    @Test
    fun c2_paymentConfirmedFromAReceiptPicture() {
        val today = Usage.today()
        Prefs(ctx).penalties = listOf(Penalty(today - 4, 999, "due"))
        Payments.startPending(ctx, PayActivity.KIND_PENALTY, today - 4, 999)
        val receipt = listOf("Completed", "₹999", "Paid to Friend", "friend@okicici", "UPI transaction ID", "518812345678")

        val wrong = checkReceipt(receiptImage(receipt.map { if (it == "₹999") "₹99" else it }))
        assertTrue("wrong amount rejected: $wrong", wrong is ReceiptCheck.Result.Rejected)
        assertEquals(999, Prefs(ctx).totalDueRs)

        val ok = checkReceipt(receiptImage(receipt))
        assertEquals(ReceiptCheck.Result.Paid("518812345678"), ok)
        assertEquals(0, Prefs(ctx).totalDueRs)

        // The same receipt can't be used again.
        Prefs(ctx).penalties = listOf(Penalty(today - 5, 999, "due"))
        Payments.startPending(ctx, PayActivity.KIND_PENALTY, today - 5, 999)
        val again = checkReceipt(receiptImage(receipt))
        assertTrue("reuse rejected: $again", again is ReceiptCheck.Result.Rejected)
        Payments.clearPending(ctx)
        Prefs(ctx).penalties = emptyList()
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
                val amount = a.findViewById<TextView>(R.id.tvBlockEmoji).text.toString()
                assertTrue(amount, amount.contains("₹700")) // fee only: the penalty was paid in test c
            }
        }
    }

    @Test
    fun w_ledgerTodayAndWeekScreens() {
        val p = Prefs(ctx)
        val today = Usage.today()
        val m = 60_000L
        val savedHistory = p.history
        val savedPens = p.penalties
        p.history = listOf(
            DayRecord(today - 6, 0, 0, 45 * m, 45 * m),
            DayRecord(today - 5, 110 * m, 30 * m, 45 * m, -45 * m),
            DayRecord(today - 4, 40 * m, 10 * m, 45 * m, 5 * m),
            DayRecord(today - 3, 63 * m, 20 * m, 45 * m, -5 * m),
            DayRecord(today - 2, 30 * m, 0, 45 * m, 15 * m),
            DayRecord(today - 1, 32 * m, 12 * m, 45 * m, 13 * m),
        )
        p.penalties = listOf(
            Penalty(today - 5, 150, "unlock", "432198765432"),
            Penalty(today - 3, 150, "due"),
        )
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                shot("07a_ledger_today")
                sc.onActivity { a ->
                    assertEquals("₹150", a.findViewById<TextView>(R.id.tvOwed).text.toString())
                    val feed = a.findViewById<android.widget.LinearLayout>(R.id.penaltyList)
                    assertTrue("feed has rows", feed.childCount >= 8)
                }
                onView(withId(R.id.navWeek)).perform(click())
                shot("07b_ledger_week")
                sc.onActivity { a ->
                    // 4 of the 6 finished days were within the limit, plus today (0m so far).
                    assertEquals("5 / 7", a.findViewById<TextView>(R.id.tvDaysKept).text.toString())
                    assertEquals("₹300", a.findViewById<TextView>(R.id.tvCost).text.toString())
                    assertEquals("+28m", a.findViewById<TextView>(R.id.tvBanked).text.toString())
                    assertEquals("1h 12m", a.findViewById<TextView>(R.id.tvBrowserTime).text.toString())
                }
                onView(withId(R.id.navRules)).perform(click())
                shot("07c_ledger_rules")
            }
        } finally {
            p.history = savedHistory
            p.penalties = savedPens
        }
    }

    @Test
    fun y_switchingOffAProtectionCostsTheUninstallFee() {
        val p = Prefs(ctx)
        p.penalties = emptyList()
        Protection.check(ctx)
        assertTrue("all protections on → armed", p.protectionArmed)
        assertEquals(0, p.totalDueRs)
        sh("appops set com.tubetax.app SYSTEM_ALERT_WINDOW deny")
        Thread.sleep(500)
        val t0 = System.currentTimeMillis()
        Protection.check(ctx, t0)
        Protection.check(ctx, t0 + 10_000)
        assertEquals("a brief 'off' isn't charged", 0, p.totalDueRs)
        Protection.check(ctx, t0 + 31_000)
        Protection.check(ctx, t0 + 40_000) // only once per day
        val pen = p.penalties.single()
        assertEquals(Penalty.TAMPER, pen.reason)
        assertEquals(700, pen.amount)
        sh("appops set com.tubetax.app SYSTEM_ALERT_WINDOW allow")
        Thread.sleep(500)
        Protection.check(ctx)
        assertEquals(0L, p.protectionOffSince)
        p.penalties = emptyList()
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
