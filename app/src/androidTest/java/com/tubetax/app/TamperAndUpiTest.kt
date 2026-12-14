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
        // Instagram in a browser counts toward the same budget.
        assertTrue(Browser.mentionsLimitedSite("Reel by someone\nwww.instagram.com"))
        assertTrue(Browser.mentionsLimitedSite("instagram.com"))
        assertTrue(Browser.mentionsInstagram("m.instagram.com"))
        assertFalse(Browser.mentionsLimitedSite("notinstagram.com"))
        assertFalse(Browser.mentionsLimitedSite("google.com/search?q=instagram.com"))
        assertTrue(Usage.isInstagram("com.instagram.android"))
        assertTrue(Usage.isInstagram("com.instagram.lite"))
        assertTrue(Usage.YOUTUBE in Usage.LIMITED_APPS)
        // Netflix too: app and website.
        assertTrue(Usage.NETFLIX in Usage.LIMITED_APPS)
        assertTrue(Browser.mentionsLimitedSite("Stranger Things\nwww.netflix.com"))
        assertTrue(Browser.mentionsNetflix("netflix.com"))
        assertFalse(Browser.mentionsLimitedSite("notnetflix.com"))
        assertFalse(Browser.mentionsLimitedSite("google.com/search?q=netflix.com"))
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
    fun merchantIdsGetATransactionRefAndAppsGetTheirOwnLinks() {
        val personal = Upi.payIntent("friend@okicici", "Friend", 150, "x").data!!
        assertNull(personal.getQueryParameter("tr"))
        val merchant = Upi.payIntent("q1234@ybl", "Shop", 150, "x", merchant = true).data!!
        assertTrue(merchant.getQueryParameter("tr")!!.startsWith("TT"))

        val base = Upi.payIntent("friend@okicici", "Friend", 150, "TubeTax unlock")
        val gpay = Upi.intentsFor(base, "com.google.android.apps.nbu.paisa.user")
        assertEquals(2, gpay.size)
        assertEquals("tez", gpay[0].data!!.scheme)
        assertEquals("friend@okicici", gpay[0].data!!.getQueryParameter("pa"))
        assertEquals("150.00", gpay[0].data!!.getQueryParameter("am"))
        assertEquals("com.google.android.apps.nbu.paisa.user", gpay[0].`package`)
        assertEquals("upi", gpay[1].data!!.scheme)
        assertEquals("phonepe", Upi.intentsFor(base, "com.phonepe.app")[0].data!!.scheme)
        assertEquals(1, Upi.intentsFor(base, "com.example.unknownupi").size)
        assertEquals(listOf(base), Upi.intentsFor(base, null))
    }

    @Test
    fun upiQrDecodesToThePaymentLink() {
        val link = Upi.payIntent("friend@okicici", "Friend", 999, "TubeTax penalty").data.toString()
        val bmp = Qr.bitmap(link, 600)
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val src = com.google.zxing.RGBLuminanceSource(bmp.width, bmp.height, px)
        val decoded = com.google.zxing.qrcode.QRCodeReader()
            .decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(src))).text
        assertEquals(link, decoded)
        assertTrue(decoded.startsWith("upi://pay?pa=friend%40okicici"))
    }

    @Test
    fun readsReceiptTextFromAPicture() {
        // What text recognition typically returns: "₹" garbled, ID split into groups.
        val ocr = "Completed\nZ999\nPaid to Friend\nfriend@okicici\nUPI transaction ID\n4321 9876 5432\nGoogle transaction ID CICAgOj"
        assertEquals("432198765432", PaymentScreen.findUtr(ocr, 999, "friend@okicici", "Friend", loose = true))
        assertNull("strict mode needs ₹", PaymentScreen.findUtr(ocr, 999, "friend@okicici", "Friend"))
        // Real misreads seen on the emulator: "₹999" → "7999", "₹99" → "F99", "UPI" → "UPl".
        val seen = "Completed|7999|Paid to Friend|friend@okicici|UPl transaction ID|518812345678".replace('|', '\n')
        assertEquals("518812345678", PaymentScreen.findUtr(seen, 999, "friend@okicici", "Friend", loose = true))
        assertNull(PaymentScreen.findUtr(seen.replace("7999", "F99"), 999, "friend@okicici", "Friend", loose = true))
        assertNull("₹99 receipt for a ₹999 payment", PaymentScreen.findUtr(seen.replace("7999", "799"), 999, "friend@okicici", "Friend", loose = true))
        assertNull("other amount", PaymentScreen.findUtr(ocr.replace("Z999", "Z9990"), 999, "friend@okicici", "Friend", loose = true))
        assertNull("other payee", PaymentScreen.findUtr(ocr, 999, "else@ybl", "Someone", loose = true))
        assertNull("failed", PaymentScreen.findUtr(ocr.replace("Completed", "Payment failed"), 999, "friend@okicici", "Friend", loose = true))
    }

    @Test
    fun formatsDurations() {
        assertEquals("0m", Fmt.dur(-5))
        assertEquals("45m", Fmt.dur(45 * 60_000L))
        assertEquals("1h 30m", Fmt.dur(90 * 60_000L))
    }
}
