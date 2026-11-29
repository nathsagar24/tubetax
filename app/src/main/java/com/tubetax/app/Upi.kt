package com.tubetax.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

object Upi {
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

    fun hasUpiApp(ctx: Context): Boolean =
        ctx.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")), PackageManager.MATCH_DEFAULT_ONLY
        ).isNotEmpty()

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
