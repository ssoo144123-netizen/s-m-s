package com.example.smsapp;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** همه‌ی کار با پیامک‌های گوشی: خواندن، ذخیره، حذف، خوانده‌شده، مسدودها و مخاطب‌ها */
public final class SmsRepo {

    private static final int READ_LIMIT = 1000;

    private SmsRepo() {
    }

    // ---------------------------------------------------------------- کلید فرستنده

    /** کلید یکتا برای هر فرستنده: آخرین ۹ رقم شماره، یا نام (با حروف کوچک) */
    public static String key(String address) {
        if (address == null) return null;
        String d = address.replaceAll("[^0-9]", "");
        if (d.isEmpty()) {
            String n = address.trim().toLowerCase(Locale.ROOT);
            return n.isEmpty() ? null : n;
        }
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    // ---------------------------------------------------------------- مسدودها

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sms_blocked", Context.MODE_PRIVATE);
    }

    public static HashSet<String> blockedKeys(Context c) {
        HashSet<String> set = new HashSet<>(prefs(c).getStringSet("keys", new HashSet<String>()));
        return set;
    }

    /** نام یا شماره‌ی نمایشی مسدودها (برای فهرست مسدودها) */
    public static HashMap<String, String> blockedNames(Context c) {
        HashMap<String, String> m = new HashMap<>();
        for (String entry : prefs(c).getStringSet("entries", new HashSet<String>())) {
            int sep = entry.indexOf('|');
            if (sep > 0) m.put(entry.substring(0, sep), entry.substring(sep + 1));
        }
        return m;
    }

    public static boolean isBlocked(Context c, String address) {
        String k = key(address);
        return k != null && blockedKeys(c).contains(k);
    }

    public static synchronized void setBlocked(Context c, String address, boolean on) {
        String k = key(address);
        if (k == null) return;
        HashSet<String> keys = blockedKeys(c);
        HashSet<String> entries = new HashSet<>(prefs(c).getStringSet("entries", new HashSet<String>()));
        // ورودی‌های قبلی همین کلید حذف می‌شوند
        for (String e : new ArrayList<>(entries)) {
            if (e.startsWith(k + "|")) entries.remove(e);
        }
        keys.remove(k);
        if (on) {
            keys.add(k);
            entries.add(k + "|" + address.trim());
        }
        prefs(c).edit().putStringSet("keys", keys).putStringSet("entries", entries).apply();
    }

    // ---------------------------------------------------------------- مخاطب‌ها (یک‌بار)

    /** کلید → نام مخاطب؛ یک پرس‌وجو برای همه‌ی مخاطب‌ها */
    public static HashMap<String, String> contactNames(Context c) {
        HashMap<String, String> map = new HashMap<>();
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME},
                    null, null, null);
            while (cur != null && cur.moveToNext()) {
                String k = key(cur.getString(0));
                String name = cur.getString(1);
                if (k != null && name != null && !map.containsKey(k)) map.put(k, name);
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return map;
    }

    // ---------------------------------------------------------------- پیامک‌ها

    public static class Msg {
        public long id;
        public String address;
        public String body;
        public long date;
        public boolean sent;
        public boolean read;
    }

    public static class Conv {
        public String key;
        public String address;   // نمایش (اولین نشانی دیده‌شده)
        public String lastBody;
        public long lastDate;
        public int count;
        public int unread;
    }

    /** خواندن پیام‌های اخیر (جدیدترین اول) */
    public static List<Msg> recent(Context c) {
        List<Msg> out = new ArrayList<>();
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{"_id", Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
                            Telephony.Sms.TYPE, Telephony.Sms.READ},
                    null, null, Telephony.Sms.DATE + " DESC");
            while (cur != null && cur.moveToNext() && out.size() < READ_LIMIT) {
                Msg m = new Msg();
                m.id = cur.getLong(0);
                m.address = cur.getString(1) == null ? "" : cur.getString(1);
                m.body = cur.getString(2) == null ? "" : cur.getString(2);
                m.date = cur.getLong(3);
                int type = cur.getInt(4);
                m.sent = type != Telephony.Sms.MESSAGE_TYPE_INBOX;
                m.read = cur.getInt(5) != 0;
                out.add(m);
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return out;
    }

    /** گفتگوها (بدون مسدودها)، جدیدترین اول */
    public static List<Conv> conversations(Context c, List<Msg> all, HashSet<String> blocked) {
        LinkedHashMap<String, Conv> map = new LinkedHashMap<>();
        for (Msg m : all) {
            String k = key(m.address);
            if (k == null || blocked.contains(k)) continue;
            Conv cv = map.get(k);
            if (cv == null) {
                cv = new Conv();
                cv.key = k;
                cv.address = m.address;
                cv.lastBody = m.body;
                cv.lastDate = m.date;
                map.put(k, cv);
            }
            cv.count++;
            if (!m.read && !m.sent) cv.unread++;
        }
        return new ArrayList<>(map.values());
    }

    /** پیام‌های یک گفتگو به ترتیب زمان (قدیمی به جدید)، حداکثر ۲۰۰ مورد آخر */
    public static List<Msg> thread(List<Msg> all, String k) {
        List<Msg> out = new ArrayList<>();
        for (Msg m : all) {
            if (k.equals(key(m.address))) out.add(m);
            if (out.size() >= 200) break;
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /** علامت خوانده‌شده برای پیام‌های دریافتی یک گفتگو (یک دستور، بدون خواندن همه‌ی پیام‌ها) */
    public static void markRead(Context c, String k) {
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.READ, 1);
            v.put(Telephony.Sms.SEEN, 1);
            boolean digits = k.matches("[0-9]+");
            String where = (digits ? "address LIKE ?" : "LOWER(address) = ?")
                    + " AND read = 0 AND type = " + Telephony.Sms.MESSAGE_TYPE_INBOX;
            String arg = digits ? "%" + k : k;
            c.getContentResolver().update(Telephony.Sms.CONTENT_URI, v, where, new String[]{arg});
        } catch (Exception ignored) {
        }
    }

    /** حذف مجموعه‌ای از پیام‌ها با شناسه (به‌صورت گروهی و سریع)؛ تعداد حذف‌شده */
    public static int deleteIds(Context c, List<Long> ids) {
        int removed = 0;
        for (int i = 0; i < ids.size(); i += 150) {
            List<Long> part = ids.subList(i, Math.min(ids.size(), i + 150));
            StringBuilder sel = new StringBuilder("_id IN (");
            String[] args = new String[part.size()];
            for (int k = 0; k < part.size(); k++) {
                sel.append(k == 0 ? "?" : ",?");
                args[k] = String.valueOf(part.get(k));
            }
            sel.append(")");
            try {
                removed += c.getContentResolver().delete(Telephony.Sms.CONTENT_URI, sel.toString(), args);
            } catch (Exception ignored) {
            }
        }
        return removed;
    }



    /** ثبت یک پیام در پایگاه‌داده (ارسال یا دریافت) */
    public static void insert(Context c, String address, String body, long date, boolean sent) {
        ContentValues v = new ContentValues();
        v.put(Telephony.Sms.ADDRESS, address);
        v.put(Telephony.Sms.BODY, body);
        v.put(Telephony.Sms.DATE, date);
        v.put(Telephony.Sms.READ, sent ? 1 : 0);
        v.put(Telephony.Sms.SEEN, sent ? 1 : 0);
        try {
            c.getContentResolver().insert(sent ? Telephony.Sms.Sent.CONTENT_URI
                    : Telephony.Sms.Inbox.CONTENT_URI, v);
        } catch (Exception ignored) {
        }
    }

    public static boolean isDefault(Context c) {
        return c.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(c));
    }
}
