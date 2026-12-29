package com.example.smsapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** MMS پشتیبانی نمی‌شود؛ این گیرنده فقط برای پیش‌فرض شدن لازم است. */
public class WapPushReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
    }
}
