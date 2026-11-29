package com.tubetax.app

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Confirms a manual payment from a picture of the UPI app's receipt (shared from GPay/PhonePe,
 * or a screenshot). Text is read on the phone (ML Kit); nothing is uploaded.
 */
object ReceiptCheck {

    sealed class Result {
        data class Paid(val utr: String) : Result()
        data class Rejected(val why: String) : Result()
    }

    fun check(ctx: Context, image: Uri, done: (Result) -> Unit) {
        val pend = Payments.pending(ctx)
        if (pend == null) { done(Result.Rejected("No TubeTax payment is waiting. Start it from TubeTax first.")); return }
        val input = try {
            InputImage.fromFilePath(ctx, image)
        } catch (e: Exception) {
            done(Result.Rejected("Couldn't open that picture.")); return
        }
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
            .addOnSuccessListener { text ->
                Log.i("TubeTax", "receipt text: " + text.text.replace('\n', '|').take(300))
                done(judge(ctx, text.text, pend))
            }
            .addOnFailureListener { e ->
                Log.w("TubeTax", "receipt OCR failed", e)
                done(Result.Rejected("Couldn't read that picture."))
            }
    }

    /** Separate from OCR so it can be tested with plain text. */
    fun judge(ctx: Context, text: String, pend: Payments.Pending): Result {
        val p = Prefs(ctx)
        val utr = PaymentScreen.findUtr(text, pend.amount, p.payeeVpa, p.payeeName, loose = true)
            ?: return Result.Rejected(
                "That doesn't look like a successful payment of ₹${pend.amount} to ${p.payeeName.ifBlank { p.payeeVpa }}. " +
                    "Use the receipt that shows the amount, their name or UPI ID, and the UPI transaction ID.")
        if (Payments.isUsed(ctx, utr)) return Result.Rejected("That payment (…${utr.takeLast(4)}) was already used.")
        Payments.complete(ctx, pend.kind, pend.day, pend.amount, "paid", utr, pend.reason)
        Log.i("TubeTax", "manual payment confirmed from receipt")
        return Result.Paid(utr)
    }
}
