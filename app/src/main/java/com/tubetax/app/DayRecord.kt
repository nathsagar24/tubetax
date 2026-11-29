package com.tubetax.app

import org.json.JSONObject

/** What happened on one finished day: YouTube watched (of which in a browser), the limit, and the bank change. */
data class DayRecord(val day: Long, val usedMs: Long, val browserMs: Long, val limitMs: Long, val bankDeltaMs: Long) {
    val appMs get() = usedMs - browserMs
    val withinLimit get() = usedMs <= limitMs

    fun toJson() = JSONObject().put("day", day).put("used", usedMs).put("browser", browserMs)
        .put("limit", limitMs).put("bank", bankDeltaMs)

    companion object {
        fun fromJson(o: JSONObject) = DayRecord(
            o.getLong("day"), o.getLong("used"), o.optLong("browser"), o.getLong("limit"), o.optLong("bank"),
        )
    }
}
