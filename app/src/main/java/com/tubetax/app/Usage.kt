package com.tubetax.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

/** Measures how long YouTube was on screen, using Android's usage-event log. */
object Usage {
    const val YOUTUBE = "com.google.android.youtube"

    // Raw event-type values (constants were renamed across API levels; values are stable).
    private const val RESUMED = 1            // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
    private const val PAUSED = 2             // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
    private const val SCREEN_OFF = 16        // SCREEN_NON_INTERACTIVE
    private const val STOPPED = 23           // ACTIVITY_STOPPED
    private const val SHUTDOWN = 26          // DEVICE_SHUTDOWN

    private const val LOOKBACK_MS = 6 * 60 * 60 * 1000L

    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun today(): Long = LocalDate.now().toEpochDay()

    fun dayStart(day: Long): Long =
        LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** YouTube on-screen time for a calendar day (up to now, if it's today). */
    fun youtubeMsForDay(ctx: Context, day: Long): Long {
        val start = dayStart(day)
        val end = minOf(dayStart(day + 1), System.currentTimeMillis())
        return youtubeMsBetween(ctx, start, end)
    }

    fun youtubeMsBetween(ctx: Context, start: Long, end: Long): Long {
        if (end <= start || !hasAccess(ctx)) return 0
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        // Look back a few hours so a session that started before midnight is caught (and clipped).
        val events = usm.queryEvents(start - LOOKBACK_MS, end)
        val e = UsageEvents.Event()
        val resumed = HashSet<String>()
        var openSince = -1L
        var total = 0L

        fun close(t: Long) {
            if (openSince >= 0) {
                total += maxOf(0L, minOf(t, end) - maxOf(openSince, start))
                openSince = -1
            }
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val t = e.timeStamp
            when (e.eventType) {
                RESUMED -> if (e.packageName == YOUTUBE) {
                    resumed.add(e.className ?: "")
                    if (openSince < 0) openSince = t
                }
                PAUSED, STOPPED -> if (e.packageName == YOUTUBE) {
                    resumed.remove(e.className ?: "")
                    if (resumed.isEmpty()) close(t)
                }
                SCREEN_OFF, SHUTDOWN -> {
                    resumed.clear()
                    close(t)
                }
            }
        }
        close(end) // still watching right now
        return total
    }
}
