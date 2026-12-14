package com.tubetax.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

/** Measures how long YouTube, Instagram and Netflix were on screen, using Android's usage-event log. */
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

    /** Apps whose on-screen time comes out of the shared daily budget. */
    const val INSTAGRAM = "com.instagram.android"
    const val INSTAGRAM_LITE = "com.instagram.lite"
    const val NETFLIX = "com.netflix.mediaclient"
    val LIMITED_APPS = setOf(YOUTUBE, INSTAGRAM, INSTAGRAM_LITE, NETFLIX)
    fun isInstagram(pkg: String?) = pkg == INSTAGRAM || pkg == INSTAGRAM_LITE

    /** Time on screen per limited app for a calendar day (up to now, if it's today). */
    fun appMsForDay(ctx: Context, day: Long): Map<String, Long> {
        val start = dayStart(day)
        val end = minOf(dayStart(day + 1), System.currentTimeMillis())
        return appMsBetween(ctx, start, end)
    }

    /** YouTube app on-screen time for a day. */
    fun youtubeMsForDay(ctx: Context, day: Long): Long = appMsForDay(ctx, day)[YOUTUBE] ?: 0L

    /** Instagram (and Instagram Lite) on-screen time for a day. */
    fun instagramMsForDay(ctx: Context, day: Long): Long =
        appMsForDay(ctx, day).filterKeys { isInstagram(it) }.values.sum()

    /** Netflix app on-screen time for a day. */
    fun netflixMsForDay(ctx: Context, day: Long): Long = appMsForDay(ctx, day)[NETFLIX] ?: 0L

    /** All limited apps together for a day. */
    fun limitedAppsMsForDay(ctx: Context, day: Long): Long = appMsForDay(ctx, day).values.sum()

    fun youtubeMsBetween(ctx: Context, start: Long, end: Long): Long = appMsBetween(ctx, start, end)[YOUTUBE] ?: 0L

    fun appMsBetween(ctx: Context, start: Long, end: Long, apps: Set<String> = LIMITED_APPS): Map<String, Long> {
        if (end <= start || !hasAccess(ctx)) return emptyMap()
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        // Look back a few hours so a session that started before midnight is caught (and clipped).
        val events = usm.queryEvents(start - LOOKBACK_MS, end)
        val e = UsageEvents.Event()
        val resumed = HashMap<String, MutableSet<String>>()
        val openSince = HashMap<String, Long>()
        val total = HashMap<String, Long>()

        fun close(pkg: String, t: Long) {
            val since = openSince.remove(pkg) ?: return
            total[pkg] = (total[pkg] ?: 0L) + maxOf(0L, minOf(t, end) - maxOf(since, start))
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val t = e.timeStamp
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                RESUMED -> if (pkg in apps) {
                    resumed.getOrPut(pkg) { HashSet() }.add(e.className ?: "")
                    if (pkg !in openSince) openSince[pkg] = t
                }
                PAUSED, STOPPED -> if (pkg in apps) {
                    resumed[pkg]?.remove(e.className ?: "")
                    if (resumed[pkg].isNullOrEmpty()) close(pkg, t)
                }
                SCREEN_OFF, SHUTDOWN -> {
                    resumed.clear()
                    openSince.keys.toList().forEach { close(it, t) }
                }
            }
        }
        openSince.keys.toList().forEach { close(it, end) } // still on screen right now
        return total
    }
}
