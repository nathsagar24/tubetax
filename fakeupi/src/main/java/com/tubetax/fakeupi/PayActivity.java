package com.tubetax.fakeupi;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/** Logs the payment request and answers SUCCESS, the way real UPI apps report back. */
public class PayActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri u = getIntent().getData();
        Log.i("FakeUPI", "pay request: " + u);
        String txn = "FAKE" + System.currentTimeMillis();
        boolean refuse = "refuse".equals(getSharedPreferences("fake", MODE_PRIVATE).getString("mode", "succeed"));
        if (refuse || (u != null && "999.00".equals(u.getQueryParameter("am")))) {
            // Behave like Google Pay refusing the payment.
            setResult(RESULT_OK, new Intent().putExtra("response",
                    "txnId=&responseCode=U30&Status=FAILURE&txnRef=" + txn));
        } else {
            setResult(RESULT_OK, new Intent().putExtra("response",
                    "txnId=" + txn + "&responseCode=00&Status=SUCCESS&txnRef=" + txn));
        }
        finish();
    }
}
