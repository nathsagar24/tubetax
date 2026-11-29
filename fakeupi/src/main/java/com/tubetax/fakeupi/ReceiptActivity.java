package com.tubetax.fakeupi;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Bundle;
import android.widget.TextView;

/** Posts a payment-confirmation notification (text from the "text" extra), like a UPI app does. */
public class ReceiptActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String text = getIntent().getStringExtra("text");
        TextView tv = new TextView(this);
        tv.setTextSize(22);
        tv.setPadding(40, 120, 40, 40);
        tv.setText(text);
        setContentView(tv);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("pay", "Payments", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify((int) (System.currentTimeMillis() % 100000), new Notification.Builder(this, "pay")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Payment successful")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .build());
        finish();
    }
}
