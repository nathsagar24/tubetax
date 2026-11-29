package com.tubetax.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

object Upi {

    /** Well-known UPI apps, tried one by one if the generic upi:// link doesn't open anything. */
    val KNOWN_APPS = listOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "in.amazon.mShop.android.shopping",       // Amazon Pay
        "com.dreamplug.androidapp",               // CRED
        "com.naviapp",                            // Navi
        "money.super.payments",                   // super.money
        "com.mobikwik_new",                       // MobiKwik
        "com.freecharge.android",                 // Freecharge
        "com.whatsapp",                           // WhatsApp Pay
        "com.sbi.upi",                            // SBI Pay
        "com.csam.icici.bank.imobile",            // iMobile
        "com.snapwork.hdfc",                      // HDFC
        "com.axis.mobile",                        // Axis
        "com.myairtelapp",                        // Airtel Thanks
        "com.fampay.in",                          // FamPay
    )

    /** Standard UPI deep link. The UPI app opens pre-filled; you confirm with your UPI PIN. */
    fun payIntent(vpa: String, name: String, amountRs: Int, note: String): Intent {
        val uri = Uri.Builder()
            .scheme("upi").authority("pay")
            .appendQueryParameter("pa", vpa.trim())
            .appendQueryParameter("pn", name.ifBlank { "Friend" })
            .appendQueryParameter("am", "%d.00".format(amountRs))
            .appendQueryParameter("cu", "INR")
            .appendQueryParameter("tn", note.take(50))
            .build()
        return Intent(Intent.ACTION_VIEW, uri)
    }

    /**
     * Intents to try, best first: the plain link (Android shows its app picker),
     * then the same link aimed at each installed UPI app we know.
     * Some phones report "nothing handles upi://" for the plain link even with GPay installed.
     */
    fun candidates(ctx: Context, base: Intent): List<Intent> {
        val pm = ctx.packageManager
        val installed = KNOWN_APPS.filter {
            try { pm.getPackageInfo(it, 0); true } catch (_: PackageManager.NameNotFoundException) { false }
        }
        return listOf(base) + installed.map { Intent(base).setPackage(it) }
    }

    data class Result(val success: Boolean, val txnId: String?, val raw: String?)

    /** UPI apps return e.g. "txnId=...&responseCode=00&Status=SUCCESS&txnRef=..." */
    fun parse(data: Intent?): Result {
        val raw = data?.getStringExtra("response") ?: data?.getStringExtra("Status")
        if (raw.isNullOrBlank()) return Result(false, null, raw)
        val map = raw.split("&").mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).lowercase() to it.substring(i + 1) else null
        }.toMap()
        val status = (map["status"] ?: raw).lowercase()
        return Result(status.contains("success"), map["txnid"] ?: map["approvalrefno"], raw)
    }
}
