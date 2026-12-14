package com.tubetax.app

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    private lateinit var etLimit: TextInputEditText
    private lateinit var etPenalty: TextInputEditText
    private lateinit var etMaxBank: TextInputEditText
    private lateinit var etUninstallFee: TextInputEditText
    private lateinit var etVpa: TextInputEditText
    private lateinit var etName: TextInputEditText
    private lateinit var swStrict: MaterialSwitch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        DayCloseWorker.schedule(this)

        etLimit = findViewById(R.id.etLimit)
        etPenalty = findViewById(R.id.etPenalty)
        etMaxBank = findViewById(R.id.etMaxBank)
        etUninstallFee = findViewById(R.id.etUninstallFee)
        etVpa = findViewById(R.id.etVpa)
        etName = findViewById(R.id.etName)
        swStrict = findViewById(R.id.swStrict)

        val r = Ledger.currentOrPendingRules(Prefs(this))
        etLimit.setText(r.limitMin.toString())
        etPenalty.setText(r.penaltyRs.toString())
        etMaxBank.setText(r.maxBankMin.toString())
        etUninstallFee.setText(r.uninstallFeeRs.toString())
        swStrict.isChecked = r.strict
        findViewById<MaterialSwitch>(R.id.swMerchant).isChecked = Prefs(this).payeeIsMerchant
        etVpa.setText(r.vpa)
        etName.setText(r.name)

        findViewById<Button>(R.id.btnUsage).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btnAccess).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Allow notification access")
                .setMessage("On the next screen, switch on TubeTax.\n\n" +
                    "TubeTax uses it to see when YouTube, Instagram or Netflix is playing in a browser (to count it and pause it at your limit) " +
                    "and to confirm manual payments from your bank's SMS. It doesn't store or send your notifications anywhere.\n\n" +
                    "If it's greyed out (\"Restricted setting\"): Settings → Apps → TubeTax → ⋮ menu → " +
                    "\"Allow restricted settings\", then try again.")
                .setPositiveButton("Open settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                .setNeutralButton("Open app info") { _, _ ->
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
                .show()
        }
        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        findViewById<Button>(R.id.btnAdmin).setOnClickListener {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Stops TubeTax from being uninstalled without paying the uninstall fee. " +
                        "TubeTax uses no admin powers: it can't lock, wipe or read your phone."))
        }
        findViewById<Button>(R.id.btnUninstall).setOnClickListener {
            startActivity(Intent(this, UninstallActivity::class.java))
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { save() }

        findViewById<View>(R.id.navToday).setOnClickListener { show(Tab.TODAY) }
        findViewById<View>(R.id.navWeek).setOnClickListener { show(Tab.WEEK) }
        findViewById<View>(R.id.navRules).setOnClickListener { show(Tab.RULES) }
        findViewById<Button>(R.id.btnFinishSetup).setOnClickListener { show(Tab.RULES) }
        legend(R.id.lgKept, Colors.NAVY)
        legend(R.id.lgBank, Colors.SLATE)
        legend(R.id.lgUnlock, Colors.AMBER)
        legend(R.id.lgPenalty, Colors.RED)
        tab = if (Prefs(this).configured) Tab.TODAY else Tab.RULES
        if (!BuildConfig.LOCK_IN) {
            // Play version: no uninstall lock, so no fee to set and nothing charged for switching things off.
            (etUninstallFee.parent.parent as View).visibility = View.GONE
            findViewById<TextView>(R.id.tvRulesNote).text =
                "Unused minutes roll over (up to the cap). A day only costs money if you go past the limit AND your " +
                    "saved minutes can't cover it. After first setup, every change here (including the payee) applies " +
                    "from tomorrow, so you can't dodge a penalty in the moment."
            findViewById<Button>(R.id.btnUninstall).text = "Uninstall TubeTax"
        }
    }

    override fun onResume() {
        super.onResume()
        show(tab)
    }

    private fun save() {
        val limit = etLimit.text?.toString()?.toIntOrNull()
        val penalty = etPenalty.text?.toString()?.toIntOrNull()
        val maxBank = etMaxBank.text?.toString()?.toIntOrNull()
        val uninstallFee = if (BuildConfig.LOCK_IN) etUninstallFee.text?.toString()?.toIntOrNull() else 0
        val vpa = etVpa.text?.toString()?.trim().orEmpty()
        val name = etName.text?.toString()?.trim().orEmpty()

        if (limit == null || limit !in 1..1440) return toast("Daily limit must be 1–1440 minutes")
        if (penalty == null || penalty !in 0..100_000) return toast("Penalty must be ₹0–₹1,00,000")
        if (maxBank == null || maxBank < 0) return toast("Rollover cap must be 0 or more")
        if (uninstallFee == null || uninstallFee !in 0..100_000) return toast("Uninstall fee must be ₹0–₹1,00,000")
        if (vpa.isNotEmpty() && !Regex("^[\\w.\\-]{2,256}@[a-zA-Z][\\w.\\-]{1,64}$").matches(vpa))
            return toast("That doesn't look like a UPI ID (name@bank)")

        val wasConfigured = Prefs(this).configured
        Ledger.saveRules(this, Ledger.Rules(limit, penalty, maxBank, swStrict.isChecked, uninstallFee, vpa, name))
        Prefs(this).payeeIsMerchant = findViewById<MaterialSwitch>(R.id.swMerchant).isChecked
        toast(if (!wasConfigured) "Saved — rules are active now" else "Saved")
        if (!wasConfigured) show(Tab.TODAY) else refresh()
    }

    // ---------- tabs ----------

    private enum class Tab { TODAY, WEEK, RULES }
    private var tab = Tab.TODAY

    private fun show(t: Tab) {
        tab = t
        findViewById<View>(R.id.tabToday).visibility = if (t == Tab.TODAY) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tabWeek).visibility = if (t == Tab.WEEK) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tabRules).visibility = if (t == Tab.RULES) View.VISIBLE else View.GONE
        for ((id, which) in listOf(R.id.navToday to Tab.TODAY, R.id.navWeek to Tab.WEEK, R.id.navRules to Tab.RULES)) {
            val v = findViewById<TextView>(id)
            val on = which == t
            v.setBackgroundResource(if (on) R.drawable.bg_tab_on else android.R.color.transparent)
            v.setTextColor(if (on) 0xFFFFFFFF.toInt() else Colors.NAVY)
            v.isSelected = on
        }
        refresh()
    }

    // ---------- refresh ----------

    private fun refresh() {
        val p = Prefs(this)
        Ledger.closeFinishedDays(this).forEach { Notifier.penaltyDue(this, it) }
        Protection.check(this)
        val setupLeft = renderSetup()
        findViewById<TextView>(R.id.tvPending).text = if (p.pendingFromDay >= 0)
            "Changes saved. They start tomorrow: ${p.pendingLimitMin}m/day, ₹${p.pendingPenaltyRs}, " +
                "cap ${p.pendingMaxBankMin}m, ${if (p.pendingStrict) "strict" else "honour"} mode, " +
                "uninstall fee ₹${p.pendingUninstallFeeRs}, payee ${p.pendingName.ifBlank { p.pendingVpa.ifBlank { "none" } }}."
        else ""
        if (!p.configured) {
            renderToday(p, setupLeft)
            return
        }
        when (tab) {
            Tab.TODAY -> renderToday(p, setupLeft)
            Tab.WEEK -> renderWeek()
            Tab.RULES -> {}
        }
    }

    /** Fills the setup card; returns how many steps are still to do. */
    private fun renderSetup(): Int {
        val steps = listOfNotNull(
            Triple(R.id.btnUsage, "Usage access", Usage.hasAccess(this)),
            Triple(R.id.btnAccess, "Notification access", GuardListener.isEnabled(this)),
            Triple(R.id.btnOverlay, "Display over other apps", Settings.canDrawOverlays(this)),
            Triple(R.id.btnNotif, "Notifications", NotificationManagerCompat.from(this).areNotificationsEnabled()),
            if (BuildConfig.LOCK_IN) Triple(R.id.btnAdmin, "Uninstall protection", AdminReceiver.isActive(this)) else null,
        )
        if (!BuildConfig.LOCK_IN) findViewById<Button>(R.id.btnAdmin).visibility = View.GONE
        findViewById<TextView>(R.id.tvPerms).text = steps.joinToString("\n") { (_, name, ok) -> (if (ok) "✓  " else "✗  ") + name }
        steps.forEach { (id, _, ok) -> findViewById<Button>(id).visibility = if (ok) View.GONE else View.VISIBLE }
        return steps.count { !it.third }
    }

    private fun renderToday(p: Prefs, setupLeft: Int) {
        val today = Usage.today()
        findViewById<TextView>(R.id.tvDate).text = Insights.dayName(today)

        val banner = findViewById<View>(R.id.setupBanner)
        banner.visibility = if (!p.configured || setupLeft > 0) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.tvSetupBanner).text = when {
            !p.configured -> "Set your rules to start."
            else -> "$setupLeft setup step${if (setupLeft == 1) "" else "s"} left. TubeTax can't fully guard YouTube, Instagram and Netflix yet."
        }

        val tvBank = findViewById<TextView>(R.id.tvBank)
        val tvToday = findViewById<TextView>(R.id.tvToday)
        val tvRemaining = findViewById<TextView>(R.id.tvRemaining)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val progress = findViewById<LinearProgressIndicator>(R.id.progress)
        if (!p.configured) {
            tvBank.text = "0m"
            findViewById<TextView>(R.id.tvBankCap).text = ""
            tvToday.text = "No rules yet"
            tvRemaining.text = "—"
            tvStatus.text = ""
            progress.progress = 0
        } else {
            val s = Ledger.today(this)
            tvBank.text = Fmt.dur(s.bankMs)
            findViewById<TextView>(R.id.tvBankCap).text = "cap ${Fmt.dur(p.maxBankMin * 60_000L)}"
            tvToday.text = "Today ${Fmt.dur(s.usedMs)} of ${Fmt.dur(s.limitMs)}"
            tvRemaining.text = when {
                s.unlocked -> "Unlocked till midnight"
                s.remainingMs <= 0 -> "Nothing left today"
                s.usedMs < s.limitMs -> "${Fmt.dur(s.limitMs - s.usedMs)} before the bank"
                else -> "${Fmt.dur(s.remainingMs)} left in the bank"
            }
            progress.progress = if (s.limitMs <= 0) 1000 else ((s.usedMs * 1000) / s.limitMs).coerceIn(0L, 1000L).toInt()
            tvStatus.text = (if (p.strict) "Strict: blocks at zero" else "Honour mode: charged at day end") +
                " · ₹${p.penaltyRs} per missed day"
        }

        // Owed / paid
        val due = p.penalties.filter { it.isDue }.sortedBy { it.day }
        val owed = due.sumOf { it.amount }
        val tvOwed = findViewById<TextView>(R.id.tvOwed)
        tvOwed.text = "₹$owed"
        tvOwed.setTextColor(if (owed > 0) Colors.RED else Colors.NAVY)
        val payOwed = findViewById<Button>(R.id.btnPayOwed)
        payOwed.visibility = if (owed > 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tvOwedNone).visibility = if (owed > 0) View.GONE else View.VISIBLE
        payOwed.setOnClickListener {
            due.firstOrNull()?.let { pen ->
                startActivity(PayActivity.intent(this, PayActivity.KIND_PENALTY, pen.day, pen.amount, pen.reason))
            }
        }
        findViewById<TextView>(R.id.tvPaidMonth).text = "₹${Insights.paidThisMonth(this, today)}"
        findViewById<TextView>(R.id.tvPaidTo).text = "to ${p.payeeName.ifBlank { p.payeeVpa.ifBlank { "your payee" } }}"

        renderFeed()
    }

    private fun renderFeed() {
        val list = findViewById<LinearLayout>(R.id.penaltyList)
        list.removeAllViews()
        val items = Insights.feed(this)
        if (items.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Nothing yet. Each finished day shows up here: minutes saved, penalties, payments."
                setTextColor(Colors.MUTED); textSize = 13f
                setPadding(0, dp(6), 0, dp(12))
            })
            return
        }
        items.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                minimumHeight = dp(52)
            }
            list.addView(View(this).apply { setBackgroundColor(Colors.DIVIDER) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply { text = item.title; textSize = 14f; setTextColor(Colors.NAVY) })
            texts.addView(TextView(this).apply { text = item.detail; textSize = 12f; setTextColor(Colors.MUTED) })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = item.amount
                textSize = 14f
                typeface = android.graphics.Typeface.MONOSPACE
                setTextColor(when (item.tone) {
                    Insights.Tone.SAVED -> Colors.BLUE
                    Insights.Tone.OWED -> Colors.RED
                    Insights.Tone.SPENT -> Colors.NAVY
                    Insights.Tone.NEUTRAL -> Colors.SLATE
                })
            })
            item.payable?.let { pen ->
                row.addView(com.google.android.material.button.MaterialButton(this).apply {
                    text = "Pay"
                    minimumHeight = dp(44)
                    setOnClickListener {
                        startActivity(PayActivity.intent(this@MainActivity, PayActivity.KIND_PENALTY, pen.day, pen.amount, pen.reason))
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(10) })
            }
            list.addView(row)
        }
    }

    private fun renderWeek() {
        val today = Usage.today()
        val w = Insights.week(this, today)
        val fmt = DateTimeFormatter.ofPattern("d MMM")
        findViewById<TextView>(R.id.tvWeekRange).text =
            "${LocalDate.ofEpochDay(today - 6).format(fmt)} – ${LocalDate.ofEpochDay(today).format(fmt)}"
        findViewById<TextView>(R.id.tvWeekTotal).text = Fmt.dur(w.totalMs)
        findViewById<TextView>(R.id.tvWeekAvg).text =
            if (w.daysCounted > 0) "avg ${Fmt.dur(w.totalMs / w.daysCounted)} / day" else ""
        findViewById<WeekChartView>(R.id.chart).setData(w.days, w.limitMs)
        findViewById<TextView>(R.id.tvDaysKept).text = "${w.daysKept} / ${w.daysCounted}"
        findViewById<TextView>(R.id.tvBanked).apply {
            text = (if (w.bankDeltaMs >= 0) "+" else "−") + Fmt.dur(kotlin.math.abs(w.bankDeltaMs))
            setTextColor(if (w.bankDeltaMs >= 0) Colors.BLUE else Colors.SLATE)
        }
        findViewById<TextView>(R.id.tvCost).text = "₹${w.costRs}"
        findViewById<TextView>(R.id.tvAppTime).text = Fmt.dur(w.appMs)
        findViewById<TextView>(R.id.tvBrowserTime).text = Fmt.dur(w.browserMs)
        findViewById<TextView>(R.id.tvInstaTime).text = Fmt.dur(w.instagramMs)
        findViewById<TextView>(R.id.tvNetflixTime).text = Fmt.dur(w.netflixMs)
    }

    private fun legend(id: Int, color: Int) {
        val dot = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.dot)!!.mutate()
        dot.setTint(color)
        findViewById<TextView>(id).setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
