package com.tubetax.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Takes a payment for either:
 *  - KIND_UNLOCK: pay now to unlock YouTube for the rest of today (strict mode),
 *  - KIND_PENALTY: pay a penalty recorded for a past day,
 *  - KIND_UNINSTALL: pay the uninstall fee (+ unpaid penalties).
 *
 * Flow: pick a UPI app (remembered) → UPI app opens pre-filled → success comes back.
 * If it fails (Google Pay often refuses app-started payments to personal UPI IDs with a
 * bogus "bank limit" error), offer another UPI app or a manual payment confirmed by UTR.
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
    private var triedPackage: String? = null
    private val failedPackages = mutableSetOf<String>()

    private val upiLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val r = Upi.parse(res.data)
        if (r.success) {
            triedPackage?.let { Prefs(this).lastUpiPackage = it }
            onPaid("paid", r.txnId)
        } else {
            triedPackage?.let { failedPackages += it }
            showFailed()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_PENALTY
        day = intent.getLongExtra(EXTRA_DAY, Usage.today())
        amount = intent.getIntExtra(EXTRA_AMOUNT, Prefs(this).penaltyRs)
        if (savedInstanceState != null) return
        val p = Prefs(this)
        if (!p.hasPayee) {
            Toast.makeText(this, "Set the payee's UPI ID in TubeTax first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java)); finish(); return
        }
        chooseAppAndPay()
    }

    private fun note(): String {
        val date = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("d MMM"))
        return when (kind) {
            KIND_UNLOCK -> "TubeTax unlock $date"
            KIND_UNINSTALL -> "TubeTax uninstall fee"
            else -> "TubeTax YouTube penalty $date"
        }
    }

    private fun baseIntent(): Intent {
        val p = Prefs(this)
        return Upi.payIntent(p.payeeVpa, p.payeeName, amount, note())
    }

    /** Installed UPI apps not yet failed this time, last-successful first. */
    private fun apps(): List<Upi.App> =
        Upi.installedApps(this, baseIntent(), Prefs(this).lastUpiPackage).filter { it.pkg !in failedPackages }

    private fun chooseAppAndPay() {
        val apps = apps()
        when {
            apps.isEmpty() && failedPackages.isEmpty() -> launch(null) // let Android find one
            apps.isEmpty() -> showManual()
            apps.size == 1 -> launch(apps[0].pkg)
            else -> MaterialAlertDialogBuilder(this)
                .setTitle("Pay ₹$amount with…")
                .setItems(apps.map { it.label }.toTypedArray()) { _, i -> launch(apps[i].pkg) }
                .setNeutralButton("Pay manually") { _, _ -> showManual() }
                .setNegativeButton("Cancel") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    private fun launch(pkg: String?) {
        triedPackage = pkg
        val intent = baseIntent().apply { if (pkg != null) setPackage(pkg) }
        try {
            upiLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            pkg?.let { failedPackages += it }
            if (pkg == null) showManual() else chooseAppAndPay()
        } catch (_: SecurityException) {
            pkg?.let { failedPackages += it }
            if (pkg == null) showManual() else chooseAppAndPay()
        }
    }

    private fun showFailed() {
        val others = apps()
        val tried = triedPackage
        val gpay = tried == "com.google.android.apps.nbu.paisa.user"
        MaterialAlertDialogBuilder(this)
            .setTitle("Payment didn't go through")
            .setMessage(
                (if (gpay) "Google Pay often refuses payments that another app starts to a personal UPI ID, " +
                    "showing a false \"bank limit\" error. "
                else "The UPI app didn't report a successful payment of ₹$amount. ") +
                    (if (others.isNotEmpty()) "Try another UPI app (PhonePe, Paytm and BHIM usually work), or pay manually."
                    else "You can pay manually from any UPI app; TubeTax confirms it from the UPI app's success screen.")
            )
            .apply {
                if (others.isNotEmpty()) setPositiveButton("Try another UPI app") { _, _ -> chooseAppAndPay() }
                else setPositiveButton("Try again") { _, _ -> failedPackages.clear(); chooseAppAndPay() }
            }
            .setNeutralButton("Pay manually") { _, _ -> showManual() }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /**
     * Pay by hand inside any UPI app. TubeTax's guard reads the UPI app's success screen and
     * confirms automatically; there's no number to type in (a typed number can't be checked).
     */
    private fun showManual() {
        val p = Prefs(this)
        Payments.startPending(this, kind, day, amount)
        waitingManual = true
        val copy = com.google.android.material.button.MaterialButton(
            this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "Copy UPI ID"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("UPI ID", p.payeeVpa))
                Toast.makeText(this@PayActivity, "UPI ID copied: ${p.payeeVpa}", Toast.LENGTH_SHORT).show()
            }
        }
        val cancel = com.google.android.material.button.MaterialButton(
            this, null, com.google.android.material.R.attr.borderlessButtonStyle
        ).apply {
            text = "Cancel"
            setOnClickListener { manualDialog?.cancel() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 10, 60, 20)
            addView(copy, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(cancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val guardOn = GuardStatus.isEnabled(this)
        manualDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Pay ₹$amount manually")
            .setMessage(
                "To: ${p.payeeName.ifBlank { "your payee" }} (${p.payeeVpa})\n\n" +
                    "1. Copy the UPI ID.\n" +
                    "2. In any UPI app (Google Pay works this way), pay ₹$amount to that UPI ID.\n" +
                    "3. Leave the success screen up for a moment. TubeTax confirms by itself.\n\n" +
                    "Not confirmed? Open the payment's details (with the UPI transaction ID)." +
                    (if (guardOn) "" else "\n\n⚠️ The TubeTax guard is off, so payments can't be confirmed. Turn it on first.")
            )
            .setView(box)
            .setOnCancelListener { Payments.clearPending(this); finish() }
            .create()
        manualDialog?.show()
    }

    private var waitingManual = false
    private var manualDialog: AlertDialog? = null

    override fun onResume() {
        super.onResume()
        // The guard confirmed the manual payment while we were in the UPI app.
        if (waitingManual && Payments.pending(this) == null) {
            manualDialog?.dismiss()
            Toast.makeText(this, "Payment confirmed. " + Payments.doneMessage(kind, amount), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun onPaid(status: String, txnId: String?) {
        Payments.complete(this, kind, day, amount, status, txnId)
        Toast.makeText(this, Payments.doneMessage(kind, amount), Toast.LENGTH_LONG).show()
        finish()
    }
}
