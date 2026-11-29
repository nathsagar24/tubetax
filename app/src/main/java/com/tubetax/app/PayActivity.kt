package com.tubetax.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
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
        private const val EXTRA_REASON = "reason"

        fun intent(ctx: Context, kind: String, day: Long, amount: Int, reason: String = Penalty.YOUTUBE) =
            Intent(ctx, PayActivity::class.java)
                .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_DAY, day).putExtra(EXTRA_AMOUNT, amount)
                .putExtra(EXTRA_REASON, reason)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private lateinit var kind: String
    private var day = 0L
    private var amount = 0
    private var reason = Penalty.YOUTUBE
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

    /** "Check receipt": pick a screenshot / saved receipt of the payment. */
    private val pickReceipt = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        ReceiptCheck.check(this, uri) { r ->
            when (r) {
                is ReceiptCheck.Result.Paid -> {
                    manualDialog?.dismiss()
                    Toast.makeText(this, "Payment confirmed. " + Payments.doneMessage(kind, amount), Toast.LENGTH_LONG).show()
                    finish()
                }
                is ReceiptCheck.Result.Rejected -> Toast.makeText(this, r.why, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_PENALTY
        day = intent.getLongExtra(EXTRA_DAY, Usage.today())
        amount = intent.getIntExtra(EXTRA_AMOUNT, Prefs(this).penaltyRs)
        reason = intent.getStringExtra(EXTRA_REASON) ?: Penalty.YOUTUBE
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
        return Upi.payIntent(p.payeeVpa, p.payeeName, amount, note(), p.payeeIsMerchant)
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
                .setNeutralButton("QR or UPI ID") { _, _ -> showManual() }
                .setNegativeButton("Cancel") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    private fun launch(pkg: String?) {
        triedPackage = pkg
        for (intent in Upi.intentsFor(baseIntent(), pkg)) {
            try {
                upiLauncher.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        pkg?.let { failedPackages += it }
        if (pkg == null) showManual() else chooseAppAndPay()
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
                    (if (others.isNotEmpty()) "Try another UPI app (PhonePe, Paytm and BHIM usually work), or pay by QR: Google Pay accepts that."
                    else "Pay by QR from any UPI app (Google Pay accepts that); TubeTax confirms it from your bank's SMS.")
            )
            .apply {
                if (others.isNotEmpty()) setPositiveButton("Try another UPI app") { _, _ -> chooseAppAndPay() }
                else setPositiveButton("Try again") { _, _ -> failedPackages.clear(); chooseAppAndPay() }
            }
            .setNeutralButton("Pay by QR") { _, _ -> showManual() }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /**
     * Pay by hand inside any UPI app. TubeTax's guard confirms it from the bank's SMS (sent from a
     * bank sender ID like "AX-HDFCBK") or the UPI app's own notification; there's no number to type in.
     */
    private fun showManual() {
        val p = Prefs(this)
        Payments.startPending(this, kind, day, amount, reason)
        waitingManual = true
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val qr = Qr.bitmap(baseIntent().data.toString())

        fun button(label: String, outlined: Boolean, onClick: () -> Unit) =
            com.google.android.material.button.MaterialButton(
                this, null,
                if (outlined) com.google.android.material.R.attr.materialButtonOutlinedStyle
                else com.google.android.material.R.attr.borderlessButtonStyle
            ).apply { text = label; setOnClickListener { onClick() } }

        val guardOn = GuardListener.isEnabled(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(8))
            addView(TextView(this@PayActivity).apply {
                text = "To ${p.payeeName.ifBlank { "your payee" }} · ${p.payeeVpa}"
                textSize = 14f
            })
            addView(ImageView(this@PayActivity).apply {
                setImageBitmap(qr)
                contentDescription = "UPI QR code for ₹$amount to ${p.payeeVpa}"
            }, LinearLayout.LayoutParams(dp(200), dp(200)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL; topMargin = dp(8)
            })
            addView(TextView(this@PayActivity).apply {
                text = "1. Pay. Google Pay: Save QR, then in GPay tap Scan → gallery icon → pick the TubeTax QR. " +
                    "Any UPI app: copy the UPI ID and pay ₹$amount to it.\n" +
                    "2. Confirm. On the payment receipt tap Share → TubeTax, or tap Check receipt below and pick a " +
                    "screenshot of it. (A bank SMS also confirms it, if your bank sends one.)" +
                    (if (guardOn) "" else "\n\n⚠️ Notification access is off, so TubeTax can't confirm payments.")
                textSize = 13f
                setPadding(0, dp(8), 0, 0)
            })
            addView(LinearLayout(this@PayActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
                addView(button("Save QR", true) {
                    val uri = Qr.saveToPhotos(this@PayActivity, qr, "TubeTax-pay-${amount}-${System.currentTimeMillis()}")
                    lastSavedQr = uri
                    Toast.makeText(this@PayActivity,
                        if (uri != null) "QR saved to Photos (Pictures/TubeTax)" else "Couldn't save: take a screenshot of the QR instead",
                        Toast.LENGTH_LONG).show()
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(button("Copy UPI ID", true) {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("UPI ID", p.payeeVpa))
                    Toast.makeText(this@PayActivity, "UPI ID copied: ${p.payeeVpa}", Toast.LENGTH_SHORT).show()
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(com.google.android.material.button.MaterialButton(this@PayActivity).apply {
                text = "Check receipt"
                setOnClickListener {
                    pickReceipt.launch(androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) })
            addView(button("Cancel", false) { manualDialog?.cancel() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        manualDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Pay ₹$amount by QR or UPI ID")
            .setView(android.widget.ScrollView(this).apply { addView(content) })
            .setOnCancelListener { Payments.clearPending(this); finish() }
            .create()
        manualDialog?.show()
    }

    /** For tests: where the last QR was saved. */
    var lastSavedQr: android.net.Uri? = null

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
        Payments.complete(this, kind, day, amount, status, txnId, reason)
        Toast.makeText(this, Payments.doneMessage(kind, amount), Toast.LENGTH_LONG).show()
        finish()
    }
}
