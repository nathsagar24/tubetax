package com.tubetax.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object Notifier {
    private const val CHANNEL = "tubetax"

    private fun ensureChannel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Limits & penalties", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun canPost(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun simple(ctx: Context, id: Int, title: String, text: String) {
        if (!canPost(ctx)) return
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {}
    }

    fun penaltyDue(ctx: Context, pen: Penalty) {
        if (!canPost(ctx)) return
        ensureChannel(ctx)
        val p = Prefs(ctx)
        val date = LocalDate.ofEpochDay(pen.day).format(DateTimeFormatter.ofPattern("EEE d MMM"))
        val who = p.payeeName.ifBlank { p.payeeVpa.ifBlank { "your payee" } }
        val payPi = PendingIntent.getActivity(
            ctx, idFor(pen.day, pen.reason),
            PayActivity.intent(ctx, PayActivity.KIND_PENALTY, pen.day, pen.amount, pen.reason),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val why = if (pen.reason == Penalty.TAMPER) "A TubeTax protection was switched off on $date."
            else "You went over your YouTube, Instagram + Netflix limit on $date."
        val text = "$why Tap to send ₹${pen.amount} to $who."
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("₹${pen.amount} penalty due")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(payPi)
            .addAction(0, "Pay ₹${pen.amount}", payPi)
            .setOngoing(true) // stays until paid
            .build()
        try { NotificationManagerCompat.from(ctx).notify(idFor(pen.day, pen.reason), n) } catch (_: SecurityException) {}
    }

    fun cancelPenalty(ctx: Context, day: Long, reason: String = Penalty.YOUTUBE) =
        NotificationManagerCompat.from(ctx).cancel(idFor(day, reason))

    private fun idFor(day: Long, reason: String) =
        (if (reason == Penalty.TAMPER) 200_000 else 100_000) + (day % 90_000).toInt()
}

object Fmt {
    fun dur(ms: Long): String {
        val m = maxOf(0L, ms) / 60_000
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }
}
