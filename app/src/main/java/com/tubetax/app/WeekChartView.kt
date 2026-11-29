package com.tubetax.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** Seven bars (minutes watched per day) against a dashed limit line. */
class WeekChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private var days: List<Insights.WeekDay> = emptyList()
    private var limitMs = 0L

    private val d = resources.displayMetrics.density
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * resources.displayMetrics.scaledDensity
        color = Colors.MUTED
        textAlign = Paint.Align.CENTER
    }
    private val todayLabel = Paint(label).apply { color = Colors.NAVY; typeface = Typeface.DEFAULT_BOLD }
    private val limitLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * d
        color = 0xFF94A3B8.toInt()
        pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f)
    }
    private val limitText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11 * resources.displayMetrics.scaledDensity
        color = Colors.MUTED
        textAlign = Paint.Align.RIGHT
    }

    fun setData(days: List<Insights.WeekDay>, limitMs: Long) {
        this.days = days
        this.limitMs = limitMs
        contentDescription = "Minutes watched each day this week: " + days.joinToString(", ") {
            "${it.label} ${Fmt.dur(it.usedMs)}"
        } + ". Daily limit ${Fmt.dur(limitMs)}."
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (days.isEmpty()) return
        val labelH = 22 * d
        val top = 18 * d
        val chartH = height - labelH - top
        val maxMs = maxOf(limitMs * 2, days.maxOf { it.usedMs }, 60_000L).toFloat()
        val gap = 10 * d
        val barW = (width - gap * (days.size - 1)) / days.size
        val baseY = top + chartH

        days.forEachIndexed { i, day ->
            val x = i * (barW + gap)
            val h = maxOf(3 * d, chartH * (day.usedMs / maxMs))
            bar.color = when (day.kind) {
                Insights.Kind.PENALTY -> Colors.RED
                Insights.Kind.UNLOCKED -> Colors.AMBER
                Insights.Kind.USED_BANK -> Colors.SLATE
                Insights.Kind.NO_DATA -> Colors.TRACK
                Insights.Kind.KEPT -> Colors.NAVY
            }
            canvas.drawRoundRect(RectF(x, baseY - h, x + barW, baseY), 6 * d, 6 * d, bar)
            canvas.drawText(day.label, x + barW / 2, height - 6 * d, if (day.isToday) todayLabel else label)
        }
        if (limitMs > 0) {
            val y = baseY - chartH * (limitMs / maxMs)
            canvas.drawLine(0f, y, width.toFloat(), y, limitLine)
            canvas.drawText("${Fmt.dur(limitMs)} limit", width.toFloat(), y - 4 * d, limitText)
        }
    }
}

object Colors {
    const val NAVY = 0xFF0B1F3A.toInt()
    const val MUTED = 0xFF4A5568.toInt()
    const val AMBER = 0xFFF59E0B.toInt()
    const val RED = 0xFFB91C1C.toInt()
    const val BLUE = 0xFF1D4ED8.toInt()
    const val SLATE = 0xFF64748B.toInt()
    const val TRACK = 0xFFE2E8F0.toInt()
    const val DIVIDER = 0xFFEDF0F4.toInt()
}
