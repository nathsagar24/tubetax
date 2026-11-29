package com.tubetax.app

import android.content.Context
import org.json.JSONObject

/** Records completed payments, and tracks a manual payment that's waiting to be seen on a UPI app's screen. */
object Payments {

    /** Manual payments must be confirmed within this long. */
    private const val PENDING_TTL_MS = 30 * 60_000L

    data class Pending(val kind: String, val day: Long, val amount: Int, val startedAt: Long)

    fun startPending(ctx: Context, kind: String, day: Long, amount: Int) {
        Prefs(ctx).pendingPayJson = JSONObject()
            .put("kind", kind).put("day", day).put("amount", amount)
            .put("startedAt", System.currentTimeMillis()).toString()
    }

    fun pending(ctx: Context): Pending? {
        val raw = Prefs(ctx).pendingPayJson ?: return null
        val o = JSONObject(raw)
        val p = Pending(o.getString("kind"), o.getLong("day"), o.getInt("amount"), o.getLong("startedAt"))
        if (System.currentTimeMillis() - p.startedAt > PENDING_TTL_MS) {
            clearPending(ctx); return null
        }
        return p
    }

    fun clearPending(ctx: Context) { Prefs(ctx).pendingPayJson = null }

    fun isUsed(ctx: Context, utr: String) = utr in Prefs(ctx).usedUtrs

    /** Apply a successful payment. */
    fun complete(ctx: Context, kind: String, day: Long, amount: Int, status: String, txnId: String?) {
        val p = Prefs(ctx)
        if (!txnId.isNullOrBlank()) p.usedUtrs = p.usedUtrs + txnId
        when (kind) {
            PayActivity.KIND_UNINSTALL -> {
                Ledger.recordUninstallPaid(ctx, amount, txnId)
                p.penalties.forEach { Notifier.cancelPenalty(ctx, it.day) }
            }
            PayActivity.KIND_UNLOCK -> Ledger.recordUnlock(ctx, day, amount, txnId)
            else -> {
                Ledger.markPenalty(ctx, day, status, txnId)
                Notifier.cancelPenalty(ctx, day)
            }
        }
        clearPending(ctx)
    }

    fun doneMessage(kind: String, amount: Int) = when (kind) {
        PayActivity.KIND_UNINSTALL -> "Paid ₹$amount — you have 10 minutes to uninstall"
        PayActivity.KIND_UNLOCK -> "Paid ₹$amount — YouTube unlocked for the rest of today"
        else -> "Penalty of ₹$amount paid"
    }
}

/**
 * Reads a UPI app's screen (as lower-cased text) and decides whether it shows a successful payment
 * of the right amount to the right person. Returns the 12-digit UPI transaction ID (UTR) if so.
 */
object PaymentScreen {

    private val SUCCESS = listOf("paid", "successful", "success", "completed", "sent", "money sent")
    private val FAILURE = listOf("failed", "declined", "unsuccessful", "pending", "processing", "cancelled", "canceled")
    private val UTR_LABELED = Regex(
        "(utr|upi ref|upi reference|upi transaction id|upi txn id|transaction id|txn id|ref no|reference no|reference number)" +
            "[^0-9]{0,40}(?<!\\d)(\\d{12})(?!\\d)"
    )
    private val TWELVE = Regex("(?<!\\d)\\d{12}(?!\\d)")

    /** "1,000" (Indian grouping) and "1000", with or without ".00". */
    private fun amountRegex(amount: Int): Regex {
        val plain = amount.toString()
        val grouped = indianGrouping(amount)
        val forms = listOf(plain, grouped).distinct().joinToString("|") { Regex.escape(it) }
        return Regex("(₹|rs\\.?|inr)\\s*($forms)(\\.00?)?(?![\\d,])")
    }

    fun indianGrouping(n: Int): String {
        val s = n.toString()
        if (s.length <= 3) return s
        val last3 = s.takeLast(3)
        val rest = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return "$rest,$last3"
    }

    fun findUtr(text: String, amount: Int, vpa: String, name: String): String? {
        val t = text.lowercase()
        if (FAILURE.any { t.contains(it) }) return null
        if (SUCCESS.none { t.contains(it) }) return null
        if (!amountRegex(amount).containsMatchIn(t)) return null
        val payeeShown = (vpa.isNotBlank() && t.contains(vpa.lowercase().trim())) ||
            (name.trim().length >= 3 && t.contains(name.lowercase().trim()))
        if (!payeeShown) return null
        UTR_LABELED.find(t)?.let { return it.groupValues[2] }
        val all = TWELVE.findAll(t).map { it.value }.distinct().toList()
        return all.singleOrNull()
    }
}
