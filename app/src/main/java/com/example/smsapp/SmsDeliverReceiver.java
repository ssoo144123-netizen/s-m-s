package com.example.smsapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/**
 * پیامک ورودی.
 * پیش‌فرض بودن: پیام از SMS_DELIVER گرفته و ذخیره می‌شود.
 * فرستنده‌ی مسدود: اصلاً ذخیره و اعلان نمی‌شود.
 */
public class SmsDeliverReceiver extends BroadcastReceiver {

    private static final String CHANNEL = "sms_in";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        boolean deliver = Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(action);
        boolean received = Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(action);
        if (!deliver && !received) return;
        // وقتی برنامه پیش‌فرض است، همان پیام از SMS_DELIVER هم می‌رسد؛ دوبار پردازش نشود
        if (received && SmsRepo.isDefault(ctx)) return;

        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        String sender = parts[0].getDisplayOriginatingAddress();
        StringBuilder body = new StringBuilder();
        for (SmsMessage p : parts) {
            if (p != null && p.getDisplayMessageBody() != null) body.append(p.getDisplayMessageBody());
        }
        if (SmsRepo.isBlocked(ctx, sender)) return;

        if (deliver) SmsRepo.insert(ctx, sender, body.toString(), System.currentTimeMillis(), false);
        notifyNew(ctx, sender, body.toString());
    }

    private void notifyNew(Context ctx, String sender, String body) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "پیامک", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(ctx, CHANNEL);
        } else {
            b = new Notification.Builder(ctx);
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setDefaults(Notification.DEFAULT_ALL);
        }
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra("open_key", SmsRepo.key(sender));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, flags);
        b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(sender)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
    }
}
