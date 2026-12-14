package com.tubetax.app

import android.content.Context
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The numbers behind the Today and Week screens. */
object Insights {

    enum class Kind { KEPT, USED_BANK, UNLOCKED, PENALTY, NO_DATA }

    data class WeekDay(val day: Long, val label: String, val usedMs: Long, val kind: Kind, val isToday: Boolean)

    data class Week(
        val days: List<WeekDay>,
        val totalMs: Long,
        val appMs: Long,          // YouTube app
        val browserMs: Long,      // any of them in browsers
        val instagramMs: Long,    // Instagram app
        val netflixMs: Long,      // Netflix app
        val daysKept: Int,
        val daysCounted: Int,
        val bankDeltaMs: Long,
        val costRs: Int,
        val limitMs: Long,
    )

    enum class Tone { SAVED, SPENT, OWED, NEUTRAL }

    data class FeedItem(val day: Long, val title: String, val detail: String, val amount: String, val tone: Tone,
                        val payable: Penalty?)

    private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM")
    private val SHORT = DateTimeFormatter.ofPattern("EEE")
    fun dayName(day: Long): String = LocalDate.ofEpochDay(day).format(DAY_FMT)

    /** Today's time by where it was spent. */
    data class Split(val youtubeApp: Long, val browser: Long, val instagram: Long = 0, val netflix: Long = 0) {
        val total get() = youtubeApp + browser + instagram + netflix
    }

    fun todaySplit(ctx: Context, today: Long = Usage.today()): Split {
        val apps = Usage.appMsForDay(ctx, today)
        return Split(apps[Usage.YOUTUBE] ?: 0L, Prefs(ctx).browserYoutubeMs(today),
            apps.filterKeys { Usage.isInstagram(it) }.values.sum(), apps[Usage.NETFLIX] ?: 0L)
    }

    fun week(ctx: Context, today: Long = Usage.today(), todayUsed: Split = todaySplit(ctx, today)): Week {
        val p = Prefs(ctx)
        val hist = p.history.associateBy { it.day }
        val pens = p.penalties
        val limitNow = p.limitMin * 60_000L
        var app = 0L; var browser = 0L; var insta = 0L; var nflx = 0L; var kept = 0; var counted = 0; var bank = 0L
        val days = (today - 6..today).map { d ->
            val rec = hist[d]
            val isToday = d == today
            val used: Long; val within: Boolean
            when {
                rec != null -> {
                    used = rec.usedMs; within = rec.withinLimit
                    app += rec.appMs; browser += rec.browserMs; insta += rec.instagramMs; nflx += rec.netflixMs; bank += rec.bankDeltaMs; counted++
                    if (within) kept++
                }
                isToday -> {
                    used = todayUsed.total; within = used <= limitNow
                    app += todayUsed.youtubeApp; browser += todayUsed.browser; insta += todayUsed.instagram; nflx += todayUsed.netflix; counted++
                    if (within) kept++
                }
                else -> { used = 0; within = true }
            }
            val kind = when {
                pens.any { it.day == d && it.reason == Penalty.YOUTUBE && it.status != "unlock" } -> Kind.PENALTY
                d in p.unlockedDays || pens.any { it.day == d && it.status == "unlock" } -> Kind.UNLOCKED
                rec == null && !isToday -> Kind.NO_DATA
                !within -> Kind.USED_BANK
                else -> Kind.KEPT
            }
            WeekDay(d, LocalDate.ofEpochDay(d).format(SHORT), used, kind, isToday)
        }
        val cost = pens.filter { it.day in (today - 6)..today }.sumOf { it.amount }
        return Week(days, app + browser + insta + nflx, app, browser, insta, nflx, kept, counted, bank, cost, limitNow)
    }

    /** Money paid out this calendar month (penalties, unlocks, fees). */
    fun paidThisMonth(ctx: Context, today: Long = Usage.today()): Int {
        val first = LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay()
        return Prefs(ctx).penalties.filter { it.day >= first && !it.isDue }.sumOf { it.amount }
    }

    fun feed(ctx: Context, max: Int = 15): List<FeedItem> {
        val p = Prefs(ctx)
        val hist = p.history.associateBy { it.day }
        fun watched(d: Long) = hist[d]?.let { " · watched ${Fmt.dur(it.usedMs)}" } ?: ""
        fun ref(pen: Penalty) = pen.txnId?.takeIf { it.length >= 4 }?.let { " · UPI ref …${it.takeLast(4)}" } ?: ""

        val items = mutableListOf<FeedItem>()
        for (pen in p.penalties) {
            val date = dayName(pen.day)
            val amt = "−₹${pen.amount}"
            items += when {
                pen.reason == Penalty.TAMPER && pen.isDue ->
                    FeedItem(pen.day, "Protection switched off", date, amt, Tone.OWED, pen)
                pen.reason == Penalty.TAMPER ->
                    FeedItem(pen.day, "Protection fee paid", date + ref(pen), amt, Tone.SPENT, null)
                pen.status == "unlock" ->
                    FeedItem(pen.day, "Unlocked for the night", date + ref(pen), amt, Tone.SPENT, null)
                pen.status == "uninstall" ->
                    FeedItem(pen.day, "Uninstall fee paid", date + ref(pen), amt, Tone.SPENT, null)
                pen.isDue ->
                    FeedItem(pen.day, "Over the limit, unpaid", date + watched(pen.day), amt, Tone.OWED, pen)
                else ->
                    FeedItem(pen.day, "Penalty paid", date + ref(pen), amt, Tone.SPENT, null)
            }
        }
        for (rec in p.history) {
            val date = dayName(rec.day) + " · watched ${Fmt.dur(rec.usedMs)}"
            val m = Fmt.dur(kotlin.math.abs(rec.bankDeltaMs))
            when {
                rec.bankDeltaMs > 0 -> items += FeedItem(rec.day, "Saved $m", date, "+$m", Tone.SAVED, null)
                rec.bankDeltaMs < 0 -> items += FeedItem(rec.day, "Used $m of saved time", date, "−$m", Tone.NEUTRAL, null)
            }
        }
        // Newest first; on the same day, money before minutes.
        return items.sortedWith(compareByDescending<FeedItem> { it.day }.thenBy { if (it.amount.startsWith("−₹")) 0 else 1 })
            .take(max)
    }
}
