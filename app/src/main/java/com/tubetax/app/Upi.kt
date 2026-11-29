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
    fun payIntent(vpa: String, name: String, amountRs: Int, note: String, merchant: Boolean = false): Intent {
        val b = Uri.Builder()
            .scheme("upi").authority("pay")
            .appendQueryParameter("pa", vpa.trim())
            .appendQueryParameter("pn", name.ifBlank { "Friend" })
            .appendQueryParameter("am", "%d.00".format(amountRs))
            .appendQueryParameter("cu", "INR")
            .appendQueryParameter("tn", note.take(50))
        // Merchant (business) UPI IDs expect a unique transaction reference; personal ones can reject it.
        if (merchant) b.appendQueryParameter("tr", "TT" + System.currentTimeMillis())
        return Intent(Intent.ACTION_VIEW, b.build())
    }

    /** Each app's own payment link; tried before the generic upi:// link aimed at that app. */
    val APP_SCHEMES = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "tez://upi/pay",
        "com.phonepe.app" to "phonepe://pay",
        "net.one97.paytm" to "paytmmp://pay",
        "in.org.npci.upiapp" to "bhim://upi/pay",
        "com.dreamplug.androidapp" to "credpay://upi/pay",
        "com.naviapp" to "navi://pay",
        "in.amazon.mShop.android.shopping" to "amazonpay://upi/pay",
    )

    /** Intents to try for one app (or Android's own pick when pkg is null), best first. */
    fun intentsFor(base: Intent, pkg: String?): List<Intent> {
        if (pkg == null) return listOf(base)
        val query = base.data?.encodedQuery.orEmpty()
        val own = APP_SCHEMES[pkg]?.let { Intent(Intent.ACTION_VIEW, Uri.parse("$it?$query")).setPackage(pkg) }
        return listOfNotNull(own, Intent(base).setPackage(pkg))
    }

    data class App(val pkg: String, val label: String)

    private const val GPAY = "com.google.android.apps.nbu.paisa.user"

    /**
     * UPI apps on this phone: whatever Android says handles upi:// links, plus any well-known
     * UPI app that's installed (some phones report nothing for upi:// even with GPay installed).
     * Order: the app that last worked first, Google Pay last (it often refuses these payments).
     */
    fun installedApps(ctx: Context, base: Intent, lastWorked: String?): List<App> {
        val pm = ctx.packageManager
        val handlers = try {
            pm.queryIntentActivities(base, 0).map { it.activityInfo.packageName }
        } catch (_: Exception) { emptyList() }
        val known = KNOWN_APPS.filter {
            try { pm.getPackageInfo(it, 0); true } catch (_: PackageManager.NameNotFoundException) { false }
        }
        val pkgs = (handlers + known).distinct().filter { it != ctx.packageName }
        val sorted = pkgs.sortedWith(compareBy({ it != lastWorked }, { it == GPAY }))
        return sorted.map { pkg ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            App(pkg, when {
                pkg == lastWorked -> "$label (worked last time)"
                pkg == GPAY -> "$label (may refuse payments to people)"
                else -> label
            })
        }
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
