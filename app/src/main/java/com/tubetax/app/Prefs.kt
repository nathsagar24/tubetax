package com.tubetax.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One penalty. status: "due", "paid", "unlock" (paid to unlock that day), "uninstall".
 * reason: YOUTUBE (went over the limit) or TAMPER (a protection was switched off).
 */
data class Penalty(
    val day: Long, val amount: Int, var status: String, var txnId: String? = null, val reason: String = YOUTUBE,
) {
    val isDue get() = status == "due"

    fun toJson() = JSONObject().put("day", day).put("amount", amount).put("status", status)
        .put("txn", txnId ?: "").put("reason", reason)

    companion object {
        const val YOUTUBE = "youtube"
        const val TAMPER = "tamper"

        fun fromJson(o: JSONObject) = Penalty(
            o.getLong("day"), o.getInt("amount"), o.getString("status"),
            o.optString("txn").ifBlank { null }, o.optString("reason").ifBlank { YOUTUBE },
        )
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("tubetax", Context.MODE_PRIVATE)

    // ---- Active rules ----
    var limitMin: Int
        get() = sp.getInt("limitMin", 60)
        set(v) = sp.edit().putInt("limitMin", v).apply()
    var penaltyRs: Int
        get() = sp.getInt("penaltyRs", 100)
        set(v) = sp.edit().putInt("penaltyRs", v).apply()
    var maxBankMin: Int
        get() = sp.getInt("maxBankMin", 300)
        set(v) = sp.edit().putInt("maxBankMin", v).apply()
    var strict: Boolean
        get() = sp.getBoolean("strict", true)
        set(v) = sp.edit().putBoolean("strict", v).apply()

    // ---- Rule changes waiting to take effect (from tomorrow) ----
    var pendingFromDay: Long
        get() = sp.getLong("pendingFrom", -1)
        set(v) = sp.edit().putLong("pendingFrom", v).apply()
    var pendingLimitMin: Int
        get() = sp.getInt("pLimitMin", 60)
        set(v) = sp.edit().putInt("pLimitMin", v).apply()
    var pendingPenaltyRs: Int
        get() = sp.getInt("pPenaltyRs", 100)
        set(v) = sp.edit().putInt("pPenaltyRs", v).apply()
    var pendingMaxBankMin: Int
        get() = sp.getInt("pMaxBankMin", 300)
        set(v) = sp.edit().putInt("pMaxBankMin", v).apply()
    var pendingStrict: Boolean
        get() = sp.getBoolean("pStrict", true)
        set(v) = sp.edit().putBoolean("pStrict", v).apply()

    var uninstallFeeRs: Int
        get() = sp.getInt("uninstallFeeRs", 500)
        set(v) = sp.edit().putInt("uninstallFeeRs", v).apply()
    var pendingUninstallFeeRs: Int
        get() = sp.getInt("pUninstallFeeRs", 500)
        set(v) = sp.edit().putInt("pUninstallFeeRs", v).apply()
    var pendingVpa: String
        get() = sp.getString("pVpa", "") ?: ""
        set(v) = sp.edit().putString("pVpa", v).apply()
    var pendingName: String
        get() = sp.getString("pName", "") ?: ""
        set(v) = sp.edit().putString("pName", v).apply()

    /** Wall-clock ms until which uninstalling/disabling is allowed (after paying the uninstall fee). */
    var uninstallAllowedUntil: Long
        get() = sp.getLong("uninstallUntil", 0)
        set(v) = sp.edit().putLong("uninstallUntil", v).apply()

    // ---- Payee (after first setup, changes apply from tomorrow like the rules) ----
    var payeeVpa: String
        get() = sp.getString("vpa", "") ?: ""
        set(v) = sp.edit().putString("vpa", v).apply()
    var payeeName: String
        get() = sp.getString("payeeName", "") ?: ""
        set(v) = sp.edit().putString("payeeName", v).apply()

    // ---- Ledger state ----
    var configured: Boolean
        get() = sp.getBoolean("configured", false)
        set(v) = sp.edit().putBoolean("configured", v).apply()
    var bankMs: Long
        get() = sp.getLong("bankMs", 0)
        set(v) = sp.edit().putLong("bankMs", v).apply()
    /** Last calendar day (epochDay) that has been closed out. */
    var lastClosedDay: Long
        get() = sp.getLong("lastClosed", -1)
        set(v) = sp.edit().putLong("lastClosed", v).apply()
    var unlockedDays: Set<Long>
        get() = (sp.getStringSet("unlocked", emptySet()) ?: emptySet()).mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("unlocked", v.map { it.toString() }.toSet()).apply()

    // ---- One-shot notification bookkeeping ----
    var warned5Day: Long
        get() = sp.getLong("warned5", -1)
        set(v) = sp.edit().putLong("warned5", v).apply()
    var warnedOverDay: Long
        get() = sp.getLong("warnedOver", -1)
        set(v) = sp.edit().putLong("warnedOver", v).apply()
    var remindedDay: Long
        get() = sp.getLong("reminded", -1)
        set(v) = sp.edit().putLong("reminded", v).apply()

    var penalties: List<Penalty>
        get() {
            val arr = JSONArray(sp.getString("penalties", "[]"))
            return (0 until arr.length()).map { Penalty.fromJson(arr.getJSONObject(it)) }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(it.toJson()) }
            sp.edit().putString("penalties", arr.toString()).apply()
        }

    // ---- YouTube watched in a browser: per-day totals, {epochDay: ms} ----
    fun browserYoutubeMs(day: Long): Long =
        JSONObject(sp.getString("browserYt", "{}") ?: "{}").optLong(day.toString(), 0L)

    @Synchronized
    fun addBrowserYoutubeMs(day: Long, ms: Long) {
        if (ms <= 0) return
        val o = JSONObject(sp.getString("browserYt", "{}") ?: "{}")
        o.put(day.toString(), o.optLong(day.toString(), 0L) + ms)
        // Keep two weeks.
        o.keys().asSequence().toList().filter { (it.toLongOrNull() ?: 0) < day - 14 }.forEach { o.remove(it) }
        sp.edit().putString("browserYt", o.toString()).apply()
    }

    /** A manual payment waiting to be seen on a UPI app's success screen (JSON), or null. */
    var pendingPayJson: String?
        get() = sp.getString("pendingPay", null)
        set(v) = sp.edit().putString("pendingPay", v).commit().let { }
    /** UPI transaction IDs already used, so one payment can't be counted twice. */
    var usedUtrs: Set<String>
        get() = sp.getStringSet("usedUtrs", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("usedUtrs", v.toSet()).commit().let { }

    var adminWasActive: Boolean
        get() = sp.getBoolean("adminWasActive", false)
        set(v) = sp.edit().putBoolean("adminWasActive", v).apply()
    var protectionOffSince: Long
        get() = sp.getLong("offSince", 0L)
        set(v) = sp.edit().putLong("offSince", v).apply()
    var protectionArmed: Boolean
        get() = sp.getBoolean("armed", false)
        set(v) = sp.edit().putBoolean("armed", v).apply()

    /** Finished days, oldest first (last 90). */
    var history: List<DayRecord>
        get() {
            val arr = JSONArray(sp.getString("history", "[]"))
            return (0 until arr.length()).map { DayRecord.fromJson(arr.getJSONObject(it)) }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(it.toJson()) }
            sp.edit().putString("history", arr.toString()).apply()
        }

    /** The payee's UPI ID is a business (merchant) one: UPI apps accept app-started payments to these. */
    var payeeIsMerchant: Boolean
        get() = sp.getBoolean("payeeMerchant", false)
        set(v) = sp.edit().putBoolean("payeeMerchant", v).apply()

    var lastUpiPackage: String?
        get() = sp.getString("lastUpiPkg", null)
        set(v) = sp.edit().putString("lastUpiPkg", v).apply()

    val hasPayee get() = payeeVpa.contains("@")
    val totalDueRs get() = penalties.filter { it.isDue }.sumOf { it.amount }
}
