package com.tubetax.fakeupi;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Shows a payment receipt like a real UPI app's success screen (text from the "text" extra). */
public class ReceiptActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView tv = new TextView(this);
        tv.setTextSize(22);
        tv.setPadding(40, 120, 40, 40);
        tv.setText(getIntent().getStringExtra("text"));
        setContentView(tv);
    }
}
