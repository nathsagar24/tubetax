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
        setResult(RESULT_OK, new Intent().putExtra("response",
                "txnId=" + txn + "&responseCode=00&Status=SUCCESS&txnRef=" + txn));
        finish();
    }
}
