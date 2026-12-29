package com.example.smsapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** باز شدن پیامک از بیرون (smsto:) → همان برنامه با صفحه‌ی نوشتن */
public class SmsSendActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = new Intent(this, MainActivity.class);
        if (getIntent().getData() != null) {
            i.putExtra("compose_to", getIntent().getData().getSchemeSpecificPart());
        }
        String body = getIntent().getStringExtra("sms_body");
        if (body != null) i.putExtra("compose_body", body);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
        finish();
    }
}
