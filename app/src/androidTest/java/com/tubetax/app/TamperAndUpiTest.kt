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
    fun recognisesYoutubeInBrowserMediaNotifications() {
        for (u in listOf("youtube.com", "m.youtube.com/watch?v=abc", "https://www.youtube.com/shorts/x",
                "music.youtube.com", "youtu.be/abc", "HTTPS://M.YOUTUBE.COM", "youtube.com:443/feed")) {
            assertTrue(u, Browser.isYoutubeUrl(u))
        }
        for (u in listOf("google.com/search?q=youtube.com", "notyoutube.com", "youtube.com.evil.example", "youtube", "")) {
            assertFalse(u, Browser.isYoutubeUrl(u))
        }
        assertTrue(Browser.mentionsYoutube("Funny cat video\nm.youtube.com"))
        assertTrue(Browser.mentionsYoutube("Chrome • www.youtube.com"))
        assertTrue(Browser.mentionsYoutube("youtube.com"))
        assertFalse(Browser.mentionsYoutube("Funny cat video\nwww.wikipedia.org"))
        assertFalse(Browser.mentionsYoutube("notyoutube.com"))
        assertFalse(Browser.mentionsYoutube("google.com/search?q=youtube.com"))
        assertFalse(Browser.mentionsYoutube("YouTube Music"))
    }

    @Test
    fun recognisesBankSmsSenders() {
        for (s in listOf("AX-HDFCBK", "JD-SBIUPI-S", "VM-ICICIT", "ad-kotakb")) assertTrue(s, GuardListener.isBankSender(s))
        for (s in listOf("+919876543210", "HDFC Bank", "Mom", "AX HDFCBK", "98765")) assertFalse(s, GuardListener.isBankSender(s))
    }

    @Test
    fun readsBankSms() {
        // HDFC-style
        assertEquals("432198765432", PaymentScreen.findUtr(
            "Sent Rs.999.00\nFrom HDFC Bank A/C *1234\nTo FRIEND KUMAR\nOn 29/11/26\nRef 432198765432\nNot You? Call 18002586161",
            999, "friend@okicici", "Friend"))
        // SBI-style with VPA
        assertEquals("612345678901", PaymentScreen.findUtr(
            "Dear UPI user A/C X1234 debited by 999.0 on date 29Nov26 trf to friend@okicici Refno 612345678901. If not u? call 1800111109. -SBI",
            999, "friend@okicici", "Friend"))
        // Money to someone else isn't accepted
        assertNull(PaymentScreen.findUtr(
            "Sent Rs.999.00\nFrom HDFC Bank A/C *1234\nTo SAGAR NATH\nOn 29/11/26\nRef 432198765432",
            999, "friend@okicici", "Friend"))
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
