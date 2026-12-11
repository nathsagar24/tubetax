package com.tubetax.app

import org.json.JSONObject

/**
 * What happened on one finished day: time used (YouTube + Instagram, of which in a browser and in the
 * Instagram app), the limit, and the bank change.
 */
data class DayRecord(
    val day: Long, val usedMs: Long, val browserMs: Long, val limitMs: Long, val bankDeltaMs: Long,
    val instagramMs: Long = 0,
) {
    /** YouTube app time. */
    val appMs get() = usedMs - browserMs - instagramMs
    val withinLimit get() = usedMs <= limitMs

    fun toJson() = JSONObject().put("day", day).put("used", usedMs).put("browser", browserMs)
        .put("limit", limitMs).put("bank", bankDeltaMs).put("insta", instagramMs)

    companion object {
        fun fromJson(o: JSONObject) = DayRecord(
            o.getLong("day"), o.getLong("used"), o.optLong("browser"), o.getLong("limit"), o.optLong("bank"),
            o.optLong("insta"),
        )
    }
}
