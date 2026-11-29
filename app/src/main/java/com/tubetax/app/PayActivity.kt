package com.tubetax.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Opens the UPI app for either:
 *  - KIND_UNLOCK: pay the penalty now to unlock YouTube for the rest of today (strict mode), or
 *  - KIND_PENALTY: pay a penalty that was recorded for a past day.
 */
class PayActivity : AppCompatActivity() {

    companion object {
        const val KIND_UNLOCK = "unlock"
        const val KIND_PENALTY = "penalty"
        const val KIND_UNINSTALL = "uninstall"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_DAY = "day"
        private const val EXTRA_AMOUNT = "amount"

        fun intent(ctx: Context, kind: String, day: Long, amount: Int) =
            Intent(ctx, PayActivity::class.java)
                .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_DAY, day).putExtra(EXTRA_AMOUNT, amount)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private lateinit var kind: String
    private var day = 0L
    private var amount = 0

    private val upiLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val r = Upi.parse(res.data)
        if (r.success) onPaid("paid", r.txnId) else askWhatHappened()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_PENALTY
        day = intent.getLongExtra(EXTRA_DAY, Usage.today())
        amount = intent.getIntExtra(EXTRA_AMOUNT, Prefs(this).penaltyRs)
        if (savedInstanceState == null) launchUpi()
    }

    private fun launchUpi() {
        val p = Prefs(this)
        if (!p.hasPayee) {
            Toast.makeText(this, "Set the payee's UPI ID in TubeTax first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java)); finish(); return
        }
        val date = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("d MMM"))
        val note = when (kind) {
            KIND_UNLOCK -> "TubeTax unlock $date"
            KIND_UNINSTALL -> "TubeTax uninstall fee"
            else -> "TubeTax YouTube penalty $date"
        }
        val base = Upi.payIntent(p.payeeVpa, p.payeeName, amount, note)
        // Don't trust "is there a UPI app?" checks (some phones say no even with GPay installed):
        // just try to open it, falling back to each installed UPI app we know by name.
        for (intent in Upi.candidates(this, base)) {
            try {
                upiLauncher.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Toast.makeText(this, "Couldn't open a UPI app. Install BHIM, GPay, PhonePe or Paytm.", Toast.LENGTH_LONG).show()
        finish()
    }

    private fun askWhatHappened() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Payment not confirmed")
            .setMessage("The UPI app didn't report a successful payment of ₹$amount. " +
                "Some UPI apps don't send a result back even when the payment went through.")
            .setPositiveButton("Try again") { _, _ -> launchUpi() }
            .apply {
                // No honour-system escape hatch for the uninstall fee.
                if (kind != KIND_UNINSTALL) setNeutralButton("I did pay") { _, _ -> onPaid("paid_manual", null) }
            }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun onPaid(status: String, txnId: String?) {
        if (kind == KIND_UNINSTALL) {
            Ledger.recordUninstallPaid(this, amount, txnId)
            Prefs(this).penalties.forEach { Notifier.cancelPenalty(this, it.day) }
            Toast.makeText(this, "Paid ₹$amount — you have 10 minutes to uninstall", Toast.LENGTH_LONG).show()
        } else if (kind == KIND_UNLOCK) {
            Ledger.recordUnlock(this, day, amount, txnId)
            Toast.makeText(this, "Paid ₹$amount — YouTube unlocked for the rest of today", Toast.LENGTH_LONG).show()
        } else {
            Ledger.markPenalty(this, day, status, txnId)
            Notifier.cancelPenalty(this, day)
            Toast.makeText(this, "Penalty of ₹$amount marked as paid", Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
