package com.tubetax.app

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Runs about hourly: closes out finished days and makes sure unpaid penalties stay visible. */
class DayCloseWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        Protection.check(ctx)
        Ledger.closeFinishedDays(ctx)
        // (Re)post every unpaid penalty once per day, so a dismissed one comes back.
        val p = Prefs(ctx)
        val today = Usage.today()
        if (p.remindedDay != today) {
            p.penalties.filter { it.isDue }.forEach { Notifier.penaltyDue(ctx, it) }
            p.remindedDay = today
        }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "day-close",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DayCloseWorker>(1, TimeUnit.HOURS).build()
            )
        }
    }
}
