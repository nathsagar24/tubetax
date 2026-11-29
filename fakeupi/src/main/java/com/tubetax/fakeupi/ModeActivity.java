package com.tubetax.fakeupi;

import android.app.Activity;
import android.os.Bundle;

/** Switches the fake UPI app between approving and refusing payments ("mode" extra: succeed | refuse). */
public class ModeActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String mode = getIntent().getStringExtra("mode");
        getSharedPreferences("fake", MODE_PRIVATE).edit().putString("mode", mode == null ? "succeed" : mode).commit();
        finish();
    }
}
