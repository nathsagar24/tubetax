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
        etVpa.setText(r.vpa)
        etName.setText(r.name)

        findViewById<Button>(R.id.btnUsage).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btnAccess).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Allow notification access")
                .setMessage("On the next screen, switch on TubeTax.\n\n" +
                    "TubeTax uses it to see when YouTube is playing in a browser (to count it and pause it at your limit) " +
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
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun save() {
        val limit = etLimit.text?.toString()?.toIntOrNull()
        val penalty = etPenalty.text?.toString()?.toIntOrNull()
        val maxBank = etMaxBank.text?.toString()?.toIntOrNull()
        val uninstallFee = etUninstallFee.text?.toString()?.toIntOrNull()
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
        toast(if (!wasConfigured) "Saved — rules are active now" else "Saved")
        refresh()
    }

    private fun refresh() {
        val p = Prefs(this)
        Ledger.closeFinishedDays(this).forEach { Notifier.penaltyDue(this, it) }

        // Permissions
        val usageOk = Usage.hasAccess(this)
        val guardOk = GuardListener.isEnabled(this)
        val overlayOk = Settings.canDrawOverlays(this)
        Protection.check(this)
        val notifOk = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val adminOk = AdminReceiver.isActive(this)
        findViewById<TextView>(R.id.tvPerms).text = buildString {
            append(if (usageOk) "✅" else "❌").append(" Usage access\n")
            append(if (guardOk) "✅" else "❌").append(" Notification access\n")
            append(if (overlayOk) "✅" else "❌").append(" Display over other apps\n")
            append(if (notifOk) "✅" else "❌").append(" Notifications\n")
            append(if (adminOk) "✅" else "❌").append(" Uninstall protection")
        }
        findViewById<Button>(R.id.btnUsage).visibility = if (usageOk) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnAccess).visibility = if (guardOk) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnOverlay).visibility = if (overlayOk) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnNotif).visibility = if (notifOk) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnAdmin).visibility = if (adminOk) View.GONE else View.VISIBLE

        // Today
        val tvRemaining = findViewById<TextView>(R.id.tvRemaining)
        val tvToday = findViewById<TextView>(R.id.tvToday)
        val progress = findViewById<LinearProgressIndicator>(R.id.progress)
        if (!p.configured) {
            tvRemaining.text = "—"
            tvToday.text = "Set your rules below and tap Save to start."
            progress.progress = 0
        } else {
            val s = Ledger.today(this)
            tvRemaining.text = if (s.unlocked) "Unlocked" else if (s.remainingMs <= 0) "0m" else Fmt.dur(s.remainingMs)
            tvToday.text = "Watched ${Fmt.dur(s.usedMs)} of ${Fmt.dur(s.allowanceMs)} " +
                "(${Fmt.dur(s.limitMs)} daily + ${Fmt.dur(s.bankMs)} saved)\n" +
                "Mode: ${if (p.strict) "strict (blocks at limit)" else "honour (penalty at day end)"} · ₹${p.penaltyRs}/missed day · " +
                "₹${p.uninstallFeeRs} to uninstall"
            progress.progress = if (s.allowanceMs <= 0) 1000
                else ((s.usedMs * 1000) / s.allowanceMs).coerceIn(0L, 1000L).toInt()
        }

        findViewById<TextView>(R.id.tvPending).text = if (p.pendingFromDay >= 0)
            "Rule changes saved — they start tomorrow: ${p.pendingLimitMin}m/day, ₹${p.pendingPenaltyRs}, " +
                "cap ${p.pendingMaxBankMin}m, ${if (p.pendingStrict) "strict" else "honour"} mode, " +
                "uninstall fee ₹${p.pendingUninstallFeeRs}, payee ${p.pendingName.ifBlank { p.pendingVpa.ifBlank { "none" } }}."
        else ""

        renderPenalties(p)
    }

    private fun renderPenalties(p: Prefs) {
        val list = findViewById<LinearLayout>(R.id.penaltyList)
        list.removeAllViews()
        val fmt = DateTimeFormatter.ofPattern("EEE d MMM")
        val items = p.penalties.sortedByDescending { it.day }.take(20)
        if (items.isEmpty()) {
            list.addView(TextView(this).apply { text = "None yet. Keep it that way 👀" })
            return
        }
        val due = items.filter { it.isDue }.sumOf { it.amount }
        if (due > 0) list.addView(TextView(this).apply {
            text = "Total due: ₹$due"; textSize = 16f; setTextColor(0xFFC62828.toInt())
        })
        items.forEach { pen ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            val label = (if (pen.reason == Penalty.TAMPER) "protection off · " else "") + when (pen.status) {
                "due" -> "due"
                "unlock" -> "paid to unlock"
                "uninstall" -> "uninstall fee"
                "paid_manual" -> "marked paid"
                else -> "paid"
            }
            row.addView(TextView(this).apply {
                text = "${LocalDate.ofEpochDay(pen.day).format(fmt)} · ₹${pen.amount} · $label"
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (pen.isDue) row.addView(Button(this).apply {
                text = "Pay"
                setOnClickListener {
                    startActivity(PayActivity.intent(this@MainActivity, PayActivity.KIND_PENALTY, pen.day, pen.amount, pen.reason))
                }
            })
            list.addView(row)
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
