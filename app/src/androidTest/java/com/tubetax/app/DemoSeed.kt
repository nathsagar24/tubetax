package com.tubetax.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

/** Not a test: fills in a believable past week for the demo video (scripts/demo.sh). */
@RunWith(AndroidJUnit4::class)
class DemoSeed {
    @Test
    fun seed() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val p = Prefs(ctx)
        val today = Usage.today()
        val m = 60_000L
        p.history = listOf(
            DayRecord(today - 6, 40 * m, 10 * m, 45 * m, 5 * m),
            DayRecord(today - 5, 30 * m, 6 * m, 45 * m, 15 * m),
            DayRecord(today - 4, 65 * m, 25 * m, 45 * m, -20 * m),
            DayRecord(today - 3, 70 * m, 20 * m, 45 * m, 0),
            DayRecord(today - 2, 45 * m, 12 * m, 45 * m, 0),
            DayRecord(today - 1, 45 * m, 9 * m, 45 * m, 0),
        )
        p.penalties = listOf(
            Penalty(today - 9, 150, "paid", "431198765432"),
            Penalty(today - 3, 150, "due"),
        )
        p.bankMs = 0
        p.lastClosedDay = today - 1
        // commit() so it's on disk before this process ends.
        ctx.getSharedPreferences("tubetax", Context.MODE_PRIVATE).edit()
            .putLong("seededAt", System.currentTimeMillis()).commit()
    }
}
