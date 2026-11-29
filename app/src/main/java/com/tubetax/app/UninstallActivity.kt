package com.tubetax.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Shown when you try to uninstall / disable TubeTax, or tap "Uninstall TubeTax" in the app. */
class UninstallActivity : AppCompatActivity() {

    /** Leave to the home screen, not back to the Settings page we covered (it would just trigger again). */
    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_block)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })
        findViewById<Button>(R.id.btnClose).apply {
            text = "Never mind, keep TubeTax"
            setOnClickListener { goHome() }
        }
    }

    override fun onResume() {
        super.onResume()
        val p = Prefs(this)

        // Play version: uninstalling is always free and immediate.
        if (!BuildConfig.LOCK_IN) {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
            finish()
            return
        }

        // Already paid: the 10-minute window is open, go straight to the uninstaller.
        if (System.currentTimeMillis() < p.uninstallAllowedUntil) {
            AdminReceiver.remove(this)
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
            finish()
            return
        }

        val fee = p.uninstallFeeRs
        val due = p.totalDueRs
        val total = fee + due
        findViewById<TextView>(R.id.tvBlockEmoji).text = "₹$total"
        findViewById<TextView>(R.id.tvBlockTitle).text = "Leaving TubeTax costs this"
        findViewById<TextView>(R.id.tvBlockInfo).text = buildString {
            append("Uninstalling, force-stopping, clearing data or switching off TubeTax's guard needs the uninstall fee")
            append(" (₹$fee)")
            if (due > 0) append(" plus your unpaid penalties (₹$due)")
            append(". After paying you get 10 minutes to uninstall.")
        }

        val pay = findViewById<Button>(R.id.btnPayUnlock)
        if (!p.hasPayee || total <= 0) {
            // Nothing to pay (no payee or fee set to ₹0): let it go.
            pay.text = "Uninstall"
            pay.setOnClickListener {
                p.uninstallAllowedUntil = System.currentTimeMillis() + 10 * 60_000L
                onResume()
            }
        } else {
            pay.text = "Pay ₹$total to ${p.payeeName.ifBlank { p.payeeVpa }} & uninstall"
            pay.setOnClickListener {
                startActivity(PayActivity.intent(this, PayActivity.KIND_UNINSTALL, Usage.today(), total))
            }
        }
    }
}
