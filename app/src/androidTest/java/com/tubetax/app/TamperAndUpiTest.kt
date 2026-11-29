package com.tubetax.app

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class TamperAndUpiTest {

    private fun t(s: String, admin: Boolean = true, usage: Boolean = true) =
        Tamper.looksLikeTampering(s.lowercase(), admin, usage)

    @Test
    fun catchesScreensThatRemoveTubeTax() {
        assertTrue(t("App info\nTubeTax\nversion 1.0\nOpen\nUninstall\nForce stop"))
        assertTrue(t("TubeTax\nDo you want to uninstall this app?\nCancel\nOK"))
        assertTrue(t("Storage\nTubeTax\nClear storage\nClear cache"))
        assertTrue(t("TubeTax YouTube guard\nUse TubeTax YouTube guard\nOff"))
        assertTrue(t("Stop TubeTax YouTube guard?\nCancel\nStop"))
        assertTrue(t("Device admin apps\nTubeTax\nDeactivate this device admin app"))
        assertTrue(t("Usage access\nTubeTax\nPermit usage access"))
    }

    @Test
    fun ignoresSetupScreensAndUnrelatedScreens() {
        // Activating the admin for the first time (page also has an "Uninstall app" button).
        assertFalse(t("Activate device admin app?\nTubeTax\nActivate this admin app\nUninstall app", admin = false))
        // Granting usage access the first time.
        assertFalse(t("Usage access\nTubeTax\nPermit usage access", usage = false))
        // Other apps' uninstall pages, and plain lists.
        assertFalse(t("App info\nInstagram\nUninstall\nForce stop"))
        assertFalse(t("Apps\nCalculator\nTubeTax\nYouTube"))
        assertFalse(t("Notifications\nTubeTax\nAll TubeTax notifications"))
    }

    @Test
    fun watchedPackages() {
        assertTrue(Tamper.isWatchedPackage("com.android.settings"))
        assertTrue(Tamper.isWatchedPackage("com.google.android.packageinstaller"))
        assertTrue(Tamper.isWatchedPackage("com.miui.securitycenter"))
        assertFalse(Tamper.isWatchedPackage("com.google.android.youtube"))
        assertFalse(Tamper.isWatchedPackage("com.tubetax.app"))
    }

    @Test
    fun parsesUpiResults() {
        val ok = Upi.parse(Intent().putExtra("response", "txnId=ABC123&responseCode=00&Status=SUCCESS&txnRef=x"))
        assertTrue(ok.success)
        assertEquals("ABC123", ok.txnId)
        assertFalse(Upi.parse(Intent().putExtra("response", "txnId=&responseCode=ZD&Status=FAILURE")).success)
        assertFalse(Upi.parse(Intent().putExtra("response", "Status=SUBMITTED")).success)
        assertFalse(Upi.parse(null).success)
        assertFalse(Upi.parse(Intent()).success)
    }

    @Test
    fun buildsUpiLink() {
        val uri = Upi.payIntent("friend@okicici", "Friend Name", 150, "TubeTax penalty").data!!
        assertEquals("upi", uri.scheme)
        assertEquals("pay", uri.host)
        assertEquals("friend@okicici", uri.getQueryParameter("pa"))
        assertEquals("150.00", uri.getQueryParameter("am"))
        assertEquals("INR", uri.getQueryParameter("cu"))
    }

    @Test
    fun recognisesYoutubeInTheAddressBar() {
        for (u in listOf("youtube.com", "m.youtube.com/watch?v=abc", "https://www.youtube.com/shorts/x",
                "music.youtube.com", "youtu.be/abc", "HTTPS://M.YOUTUBE.COM", "youtube.com:443/feed")) {
            assertTrue(u, Browser.isYoutubeUrl(u))
        }
        for (u in listOf("google.com/search?q=youtube.com", "notyoutube.com", "youtube.com.evil.example",
                "Search or type web address", "youtube", "", "en.wikipedia.org/wiki/YouTube")) {
            assertFalse(u, Browser.isYoutubeUrl(u))
        }
        assertTrue(Browser.isBrowser("com.android.chrome"))
        assertTrue(Browser.isBrowser("com.sec.android.app.sbrowser"))
        assertFalse(Browser.isBrowser("com.google.android.youtube"))
    }

    private val gpaySuccess = """
        ₹999
        Paid to Friend
        friend@okicici
        Completed · 29 Nov 2026, 2:10 pm
        UPI transaction ID
        432198765432
        To: FRIEND KUMAR
        From: SAGAR (HDFC Bank 1234)
        Google transaction ID
        CICAgPj9xYz
    """.trimIndent()

    @Test
    fun readsSuccessfulPaymentScreens() {
        assertEquals("432198765432", PaymentScreen.findUtr(gpaySuccess, 999, "friend@okicici", "Friend"))
        // PhonePe-style
        assertEquals("612345678901", PaymentScreen.findUtr(
            "Transaction Successful\n₹ 999\nFriend Kumar\nfriend@okicici\nUTR: 612345678901\nTransaction ID T2611291410", 999, "friend@okicici", "Friend"))
        // Paytm-style, ₹1,500 with Indian grouping, payee matched by name only
        assertEquals("998877665544", PaymentScreen.findUtr(
            "Paid Successfully\nRs.1,500\nto Friend\nUPI Ref No: 998877665544", 1500, "friend@okicici", "Friend"))
        assertEquals("1,00,000", PaymentScreen.indianGrouping(100000))
    }

    @Test
    fun rejectsScreensThatDontProvePayment() {
        assertNull("wrong amount", PaymentScreen.findUtr(gpaySuccess, 99, "friend@okicici", "Friend"))
        assertNull("amount prefix", PaymentScreen.findUtr(gpaySuccess.replace("₹999", "₹9990"), 999, "friend@okicici", "Friend"))
        assertNull("wrong payee", PaymentScreen.findUtr(gpaySuccess, 999, "other@ybl", "Someone"))
        assertNull("failed", PaymentScreen.findUtr(gpaySuccess.replace("Completed", "Failed"), 999, "friend@okicici", "Friend"))
        assertNull("pending", PaymentScreen.findUtr(gpaySuccess.replace("Completed", "Pending"), 999, "friend@okicici", "Friend"))
        assertNull("pay screen before paying", PaymentScreen.findUtr(
            "Paying Friend\nfriend@okicici\n₹999\nAdd a note\nProceed to pay", 999, "friend@okicici", "Friend"))
        assertNull("no transaction id", PaymentScreen.findUtr(
            "Paid to Friend\nfriend@okicici\n₹999\nCompleted", 999, "friend@okicici", "Friend"))
    }

    @Test
    fun formatsDurations() {
        assertEquals("0m", Fmt.dur(-5))
        assertEquals("45m", Fmt.dur(45 * 60_000L))
        assertEquals("1h 30m", Fmt.dur(90 * 60_000L))
    }
}
