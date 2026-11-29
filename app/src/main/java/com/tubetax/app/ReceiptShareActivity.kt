package com.tubetax.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Receives a receipt shared from a UPI app ("Share" on the payment screen → TubeTax). */
class ReceiptShareActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        if (uri == null) { finish(); return }
        ReceiptCheck.check(this, uri) { r ->
            val msg = when (r) {
                is ReceiptCheck.Result.Paid -> "Payment confirmed."
                is ReceiptCheck.Result.Rejected -> r.why
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
