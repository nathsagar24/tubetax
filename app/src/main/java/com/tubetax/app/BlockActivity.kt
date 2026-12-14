package com.tubetax.app

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class BlockActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_block)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })
        findViewById<Button>(R.id.btnClose).setOnClickListener { goHome() }
    }

    override fun onResume() {
        super.onResume()
        val p = Prefs(this)
        val s = Ledger.today(this)
        if (s.unlocked || s.remainingMs > 0) { finish(); return }

        findViewById<TextView>(R.id.tvBlockInfo).text =
            "You've spent ${Fmt.dur(s.usedMs)} on YouTube, Instagram and Netflix today. Your allowance was ${Fmt.dur(s.allowanceMs)} " +
                "(${Fmt.dur(s.limitMs)} daily + ${Fmt.dur(s.bankMs)} saved up)."

        val pay = findViewById<Button>(R.id.btnPayUnlock)
        if (p.hasPayee && p.penaltyRs > 0) {
            pay.text = "Pay ₹${p.penaltyRs} to ${p.payeeName.ifBlank { p.payeeVpa }} & unlock today"
            pay.isEnabled = true
            pay.setOnClickListener {
                startActivity(PayActivity.intent(this, PayActivity.KIND_UNLOCK, Usage.today(), p.penaltyRs))
            }
        } else {
            pay.text = "Set a payee in TubeTax to allow paid unlocks"
            pay.isEnabled = false
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
