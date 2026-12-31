package com.example.smsapp;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * برنامه‌ی پیامک: فهرست گفتگوها، گفتگو با پاسخ سریع، نوشتن، مسدودها، تماس و تم.
 * همه‌ی خواندن‌ها در پس‌زمینه انجام می‌شود و صفحه هیچ‌وقت گیر نمی‌کند.
 */
public class MainActivity extends Activity {

    // ---------------------------------------------------------------- تم
    private static final String[] THEME_NAMES = {"نئون", "تاریک", "روشن", "سبز", "امروزی", "تصویری"};
    private static final int[][] THEMES = {
            {0xFF0A0420, 0xFF1E1A33, 0xFF00F0FF, 0xFFEFFBFF, 0xFF9E9AB5, 0xFFFF2BD6},
            {0xFF121212, 0xFF1E1E1E, 0xFF8AB4F8, 0xFFEEEEEE, 0xFF9AA0A6, 0xFFF28B82},
            {0xFFF5F5F5, 0xFFFFFFFF, 0xFF1A73E8, 0xFF202124, 0xFF5F6368, 0xFFD93025},
            {0xFF0D1F16, 0xFF1B3324, 0xFF39FF14, 0xFFE8FFE8, 0xFF8FBF9F, 0xFFFFE600},
            {0xFF101418, 0xFF1C232B, 0xFF7FD1B9, 0xFFE6EDF3, 0xFF8B98A5, 0xFFFF8A80},
            // تصویری: پس‌زمینه عکس است؛ کارت‌ها نیمه‌شفاف‌اند تا متن خوانا بماند
            {0xFF0B0F1A, 0xB8101826, 0xFF9BE7FF, 0xFFFFFFFF, 0xFFD0D8E0, 0xFFFF8FA3}
    };
    private static final int PIC_THEME = 5;
    private static final int REQ_IMG = 87;
    private boolean picMode = false;
    private int BGW = 0xFF000000; // رنگ پس‌زمینه‌ی فهرست‌ها (در حالت تصویری شفاف)
    private int BG, SURF, PRI, TXT, TXT2, ACC;
    private static final java.util.regex.Pattern LINK_HINT =
            java.util.regex.Pattern.compile("http|www\\.|@|[0-9]{7,}");

    // ---------------------------------------------------------------- حالت صفحه
    private static final int M_LIST = 0, M_THREAD = 1, M_COMPOSE = 2, M_BLOCKED = 3;
    private static final int REQ_PERMS = 81, REQ_PICK = 85, REQ_ROLE = 83;

    private FrameLayout content;
    private int mode = M_LIST;
    private String threadKey;          // گفتگوی باز
    private String threadAddress;      // نشانی نمایشی گفتگو
    private String composeTo = "";
    private String composeBody = "";
    private EditText pickTarget;

    // داده‌های خوانده‌شده (یک‌بار؛ با تغییر دوباره خوانده می‌شود)
    private List<SmsRepo.Msg> all = new ArrayList<>();
    private HashSet<String> blocked = new HashSet<>();
    private HashMap<String, String> names = new HashMap<>();
    private String listQuery = "";
    private boolean dirty = true; // داده‌ها باید از گوشی خوانده شوند؟

    // ---------------------------------------------------------------- چرخه‌ی برنامه

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        loadTheme();
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        content = new FrameLayout(this);
        content.setBackgroundColor(BGW);
        setContentView(content);
        applyPicture();
        requestNeededPermissions();
        if (!handleIntent(getIntent())) showList();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        dirty = true;
        if (!handleIntent(i)) refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        dirty = true;
        refresh();
    }

    @Override
    public void onBackPressed() {
        if (mode == M_LIST) {
            super.onBackPressed();
        } else {
            showList();
        }
    }

    private void refresh() {
        if (mode == M_THREAD && threadKey != null) showThread(threadKey, threadAddress);
        else if (mode == M_BLOCKED) showBlocked();
        else if (mode == M_COMPOSE) showCompose(composeTo, composeBody);
        else showList();
    }

    private boolean handleIntent(Intent i) {
        if (i == null) return false;
        if (i.hasExtra("open_key")) {
            String k = i.getStringExtra("open_key");
            if (k != null) {
                showThread(k, null);
                return true;
            }
        }
        if (i.hasExtra("compose_to") || i.hasExtra("compose_body")) {
            showCompose(i.getStringExtra("compose_to") == null ? "" : i.getStringExtra("compose_to"),
                    i.getStringExtra("compose_body") == null ? "" : i.getStringExtra("compose_body"));
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- تم

    private void loadTheme() {
        int idx = getSharedPreferences("sms_theme", MODE_PRIVATE).getInt("theme", 0);
        if (idx < 0 || idx >= THEMES.length) idx = 0;
        int[] c = THEMES[idx];
        picMode = idx == PIC_THEME;
        BG = c[0];
        BGW = picMode ? 0x00000000 : c[0];
        SURF = c[1];
        PRI = c[2];
        TXT = c[3];
        TXT2 = c[4];
        ACC = c[5];
    }

    /** عکس پس‌زمینه: عکس انتخابی کاربر (اگر باشد) یا عکس آماده‌ی برنامه؛ در پس‌زمینه بارگذاری می‌شود */
    private void applyPicture() {
        if (!picMode) {
            content.setBackground(null);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final android.graphics.Bitmap bmp = loadPicture();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (bmp != null && picMode) {
                            content.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), bmp));
                        }
                    }
                });
            }
        }).start();
    }

    private android.graphics.Bitmap loadPicture() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "bg.jpg");
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 1;
            if (f.exists()) return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            return android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.bg_pic, o);
        } catch (Throwable e) {
            return null;
        }
    }

    /** انتخاب عکس از گالری؛ عکس کوچک‌شده در فضای برنامه ذخیره و تم تصویری فعال می‌شود */
    private void pickPicture() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_IMG);
        } catch (Exception e) {
            Toast.makeText(this, "گالری پیدا نشد", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveChosenPicture(Uri uri) {
        java.io.InputStream in = null;
        java.io.FileOutputStream out = null;
        try {
            in = getContentResolver().openInputStream(uri);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in, null, o);
            if (bmp == null) return;
            out = new java.io.FileOutputStream(new java.io.File(getFilesDir(), "bg.jpg"));
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
            getSharedPreferences("sms_theme", MODE_PRIVATE).edit().putInt("theme", PIC_THEME).apply();
            recreate();
        } catch (Exception e) {
            Toast.makeText(this, "عکس خوانده نشد", Toast.LENGTH_SHORT).show();
        } finally {
            try {
                if (in != null) in.close();
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void chooseTheme() {
        new AlertDialog.Builder(this).setTitle("تم برنامه")
                .setItems(THEME_NAMES, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        getSharedPreferences("sms_theme", MODE_PRIVATE).edit().putInt("theme", which).apply();
                        recreate();
                    }
                }).setNegativeButton("انصراف", null).show();
    }

    // ---------------------------------------------------------------- مجوز و پیش‌فرض

    private boolean has(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestNeededPermissions() {
        String[] all = {Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS, "android.permission.WRITE_SMS",
                Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE};
        List<String> missing = new ArrayList<>();
        for (String p : all) if (!has(p)) missing.add(p);
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), REQ_PERMS);
    }

    private void requestDefault() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && !rm.isRoleHeld(RoleManager.ROLE_SMS)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), REQ_ROLE);
                }
            } else {
                Intent i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
                i.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
                startActivity(i);
            }
        } catch (Exception e) {
            Toast.makeText(this, "تغییر پیش‌فرض ممکن نشد", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] perms, int[] results) {
        super.onRequestPermissionsResult(rc, perms, results);
        refresh();
    }

    // ---------------------------------------------------------------- خواندن داده (پس‌زمینه)

    private void showLoading() {
        content.removeAllViews();
        TextView t = text("در حال بارگذاری…", 15, TXT2);
        t.setGravity(Gravity.CENTER);
        content.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void loadThen(final Runnable after) {
        if (!dirty) {
            after.run();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    all = SmsRepo.recent(MainActivity.this);
                    blocked = SmsRepo.blockedKeys(MainActivity.this);
                    names = SmsRepo.contactNames(MainActivity.this);
                } catch (Throwable e) {
                    // با خطا هم صفحه باز می‌شود
                }
                dirty = false;
                runOnUiThread(after);
            }
        }).start();
    }

    private String labelOf(String key, String address) {
        String name = names.get(key);
        String addr = address == null ? key : address;
        return (name == null || name.isEmpty()) ? addr : name;
    }

    // ---------------------------------------------------------------- فهرست گفتگوها

    private void showList() {
        mode = M_LIST;
        threadKey = null;
        if (dirty) showLoading();
        loadThen(new Runnable() {
            @Override
            public void run() {
                buildList();
            }
        });
    }

    private void buildList() {
        content.removeAllViews();
        LinearLayout box = vbox();
        box.setPadding(dp(12), dp(10), dp(12), dp(8));

        LinearLayout head = hrow();
        head.addView(text("پیامک‌ها", 20, PRI), weight());
        head.addView(pill("🖼", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickPicture();
            }
        }), wrap());
        head.addView(pill("🎨", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseTheme();
            }
        }), wrap());
        box.addView(head);

        if (!SmsRepo.isDefault(this)) {
            box.addView(text("برای حذف و مسدود کردن واقعی، این برنامه باید پیامک‌رسان پیش‌فرض باشد.", 13, ACC), margin(6));
            box.addView(pill("تنظیم به‌عنوان پیامک‌رسان پیش‌فرض", SURF, TXT, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestDefault();
                }
            }), margin(4));
        }

        LinearLayout actions = hrow();
        actions.addView(pill("✏ نوشتن", PRI, BG, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCompose("", "");
            }
        }), wrap());
        actions.addView(pill("🚫 مسدودها (" + blocked.size() + ")", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBlocked();
            }
        }), wrap());
        box.addView(actions, margin(6));

        final EditText search = field("جستجو: نام، شماره یا متن", InputType.TYPE_CLASS_TEXT, false);
        search.setText(listQuery);
        box.addView(search, margin(6));

        final List<SmsRepo.Conv> convs = SmsRepo.conversations(this, all, blocked);
        final ListView lv = new ListView(this);
        lv.setDividerHeight(dp(6));
        lv.setDivider(null);
        lv.setBackgroundColor(BGW);
        final ConvAdapter adapter = new ConvAdapter(convs, all);
        adapter.filter(listQuery);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                SmsRepo.Conv c = adapter.getItem(pos);
                showThread(c.key, c.address);
            }
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
            @Override
            public void afterTextChanged(android.text.Editable e) {
                listQuery = e.toString();
                adapter.filter(listQuery);
            }
        });
        box.addView(lv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        content.addView(box);
    }

    private class ConvAdapter extends BaseAdapter {
        private final List<SmsRepo.Conv> base;
        private final List<SmsRepo.Msg> messages;
        private final List<SmsRepo.Conv> shown = new ArrayList<>();

        ConvAdapter(List<SmsRepo.Conv> list, List<SmsRepo.Msg> msgs) {
            base = list;
            messages = msgs;
            shown.addAll(list);
        }

        void filter(String q) {
            String s = q == null ? "" : q.trim().toLowerCase(Locale.getDefault());
            HashSet<String> bodyHits = new HashSet<>();
            if (!s.isEmpty()) {
                for (SmsRepo.Msg m : messages) {
                    if (m.body.toLowerCase(Locale.getDefault()).contains(s)) bodyHits.add(SmsRepo.key(m.address));
                }
            }
            shown.clear();
            for (SmsRepo.Conv c : base) {
                if (s.isEmpty() || bodyHits.contains(c.key)
                        || labelOf(c.key, c.address).toLowerCase(Locale.getDefault()).contains(s)
                        || c.key.contains(s)) {
                    shown.add(c);
                }
            }
            notifyDataSetChanged();
        }

        @Override public int getCount() { return shown.size(); }
        @Override public SmsRepo.Conv getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int p, View convertView, ViewGroup parent) {
            SmsRepo.Conv c = shown.get(p);
            LinearLayout row = vbox();
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackground(round(SURF));
            LinearLayout top = hrow();
            top.addView(text(labelOf(c.key, c.address), 15, c.unread > 0 ? PRI : TXT), weight());
            top.addView(text(JalaliUtil.dateTime(c.lastDate), 11, TXT2), wrap());
            row.addView(top);
            TextView prev = text(c.lastBody, 13, TXT2);
            prev.setMaxLines(1);
            row.addView(prev);
            if (c.unread > 0) {
                row.addView(text("● " + c.unread + " پیام خوانده‌نشده", 11, ACC), margin(2));
            }
            return row;
        }
    }

    // ---------------------------------------------------------------- گفتگو

    private void showThread(final String key, final String address) {
        mode = M_THREAD;
        threadKey = key;
        threadAddress = address;
        boolean hadUnread = false;
        for (SmsRepo.Msg m : all) {
            if (!m.sent && !m.read && key.equals(SmsRepo.key(m.address))) {
                m.read = true;
                hadUnread = true;
            }
        }
        if (hadUnread) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    SmsRepo.markRead(MainActivity.this, key);
                }
            }).start();
        }
        if (dirty) showLoading();
        loadThen(new Runnable() {
            @Override
            public void run() {
                buildThread(key);
            }
        });
    }

    private void buildThread(final String key) {
        content.removeAllViews();
        String shownAddr = threadAddress == null ? key : threadAddress;
        for (SmsRepo.Msg m : all) {
            if (key.equals(SmsRepo.key(m.address))) {
                shownAddr = m.address;
                break;
            }
        }
        final String addr = shownAddr;
        final boolean isBlocked = blocked.contains(key);

        LinearLayout box = vbox();
        box.setPadding(dp(12), dp(10), dp(12), dp(8));

        LinearLayout head = hrow();
        head.addView(pill("←", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showList();
            }
        }), wrap());
        LinearLayout titles = vbox();
        titles.addView(text(labelOf(key, addr), 17, PRI));
        if (!labelOf(key, addr).equals(addr)) titles.addView(text(addr, 12, TXT2));
        head.addView(titles, weight());
        box.addView(head);

        LinearLayout actions = hrow();
        actions.addView(pill("📞", PRI, BG, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callNumber(addr);
            }
        }), wrap());
        actions.addView(pill(isBlocked ? "رفع مسدودی" : "🚫 مسدود", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SmsRepo.setBlocked(MainActivity.this, addr, !isBlocked);
                Toast.makeText(MainActivity.this, isBlocked ? "مسدودی برداشته شد" : "فرستنده مسدود شد",
                        Toast.LENGTH_SHORT).show();
                showThread(key, addr);
            }
        }), wrap());
        actions.addView(pill("🗑 گفتگو", SURF, ACC, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDeleteConversation(key, addr);
            }
        }), wrap());
        box.addView(actions, margin(6));

        // جستجو در متن پیام‌های همین گفتگو
        final EditText search = field("جستجو در این گفتگو", InputType.TYPE_CLASS_TEXT, false);
        box.addView(search, margin(6));

        final List<SmsRepo.Msg> msgs = SmsRepo.thread(all, key);
        final MsgAdapter adapter = new MsgAdapter(msgs);
        final ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(dp(6));
        lv.setBackgroundColor(BGW);
        lv.setAdapter(adapter);
        lv.setStackFromBottom(true);
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                showMessageOptions(adapter.getItem(pos), key, addr);
                return true;
            }
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
            @Override
            public void afterTextChanged(android.text.Editable e) {
                adapter.filter(e.toString());
            }
        });
        box.addView(lv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout reply = hrow();
        final EditText input = field("پاسخ…", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        reply.addView(input, weight());
        reply.addView(pill("ارسال", PRI, BG, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = input.getText().toString().trim();
                if (text.isEmpty()) return;
                sendSms(addr, text, key);
            }
        }), wrap());
        box.addView(reply, margin(6));

        content.addView(box);
    }

    private class MsgAdapter extends BaseAdapter {
        private final List<SmsRepo.Msg> all;
        private final List<SmsRepo.Msg> shown = new ArrayList<>();

        MsgAdapter(List<SmsRepo.Msg> list) {
            all = list;
            shown.addAll(list);
        }

        void filter(String q) {
            String s = q == null ? "" : q.trim().toLowerCase(Locale.getDefault());
            shown.clear();
            for (SmsRepo.Msg m : all) {
                if (s.isEmpty() || m.body.toLowerCase(Locale.getDefault()).contains(s)) shown.add(m);
            }
            notifyDataSetChanged();
        }

        @Override public int getCount() { return shown.size(); }
        @Override public SmsRepo.Msg getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return shown.get(p).id; }

        @Override
        public View getView(int p, View convertView, ViewGroup parent) {
            SmsRepo.Msg m = shown.get(p);
            LinearLayout row = vbox();
            row.setPadding(dp(10), dp(6), dp(10), dp(6));
            row.setBackground(round(m.sent ? PRI : SURF));
            TextView body = text(m.body, 15, m.sent ? BG : TXT);
            body.setTextIsSelectable(true);
            body.setLinkTextColor(PRI);
            if (LINK_HINT.matcher(m.body).find()) {
                Linkify.addLinks(body, Linkify.WEB_URLS | Linkify.PHONE_NUMBERS | Linkify.EMAIL_ADDRESSES);
                body.setMovementMethod(LinkMovementMethod.getInstance());
            }
            row.addView(body);
            row.addView(text(JalaliUtil.dateTime(m.date), 10, m.sent ? BG : TXT2));
            return row;
        }
    }

    /** گزینه‌های هر پیام: کپی، ارسال مجدد (برای پیام ارسالی) و حذف */
    private void showMessageOptions(final SmsRepo.Msg m, final String key, final String addr) {
        final List<String> items = new ArrayList<>();
        items.add("📋 کپی متن");
        if (m.sent) items.add("↪ ارسال مجدد");
        items.add("🗑 حذف این پیام");
        new AlertDialog.Builder(this).setTitle("پیام")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String what = items.get(w);
                        if (what.startsWith("📋")) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("sms", m.body));
                            Toast.makeText(MainActivity.this, "متن کپی شد", Toast.LENGTH_SHORT).show();
                        } else if (what.startsWith("↪")) {
                            sendSms(m.address, m.body, key);
                        } else {
                            deleteMessagesNow(java.util.Collections.singletonList(m.id), key, addr);
                        }
                    }
                }).setNegativeButton("انصراف", null).show();
    }

    /** حذف فوری از صفحه و سپس حذف از پایگاه‌داده در پس‌زمینه */
    private void deleteMessagesNow(final List<Long> ids, final String key, final String addr) {
        final HashSet<Long> gone = new HashSet<>(ids);
        List<SmsRepo.Msg> keep = new ArrayList<>();
        for (SmsRepo.Msg m : all) if (!gone.contains(m.id)) keep.add(m);
        all = keep;
        if (key != null) buildThread(key);
        else buildList();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int n = SmsRepo.deleteIds(MainActivity.this, ids);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        reportDelete(n);
                    }
                });
            }
        }).start();
    }

    /** حذف کل یک گفتگو: فوری از صفحه، و در پس‌زمینه از گوشی */
    private void deleteConversationNow(final String key) {
        final List<Long> ids = new ArrayList<>();
        List<SmsRepo.Msg> keep = new ArrayList<>();
        for (SmsRepo.Msg m : all) {
            if (key.equals(SmsRepo.key(m.address))) ids.add(m.id);
            else keep.add(m);
        }
        all = keep;
        buildList();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int n = SmsRepo.deleteIds(MainActivity.this, ids);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        reportDelete(n);
                    }
                });
            }
        }).start();
    }


    private void confirmDeleteConversation(final String key, final String addr) {
        new AlertDialog.Builder(this).setTitle("حذف کل گفتگو؟")
                .setPositiveButton("حذف", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        deleteConversationNow(key);
                    }
                }).setNegativeButton("انصراف", null).show();
    }

    private void reportDelete(int n) {
        if (n > 0) {
            Toast.makeText(this, "حذف شد (" + n + " پیام)", Toast.LENGTH_SHORT).show();
        } else if (!SmsRepo.isDefault(this)) {
            Toast.makeText(this, "حذف انجام نشد: اول این برنامه را پیامک‌رسان پیش‌فرض کنید", Toast.LENGTH_LONG).show();
            requestDefault();
        } else {
            Toast.makeText(this, "حذف انجام نشد؛ اجازه‌ی نوشتن پیامک را بدهید", Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{"android.permission.WRITE_SMS"}, REQ_PERMS);
        }
    }

    // ---------------------------------------------------------------- ارسال و تماس

    private void sendSms(final String to, final String body, final String key) {
        try {
            SmsManager sms = SmsManager.getDefault();
            sms.sendMultipartTextMessage(to, null, sms.divideMessage(body), null, null);
            SmsRepo.insert(this, to, body, System.currentTimeMillis(), true);
            dirty = true;
            Toast.makeText(this, "ارسال شد", Toast.LENGTH_SHORT).show();
            if (key != null) showThread(key, to);
            else showList();
        } catch (SecurityException e) {
            Toast.makeText(this, "اجازه‌ی ارسال پیامک داده نشده است", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "ارسال انجام نشد: " + e.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
        }
    }

    /** شماره‌های گیرنده از متن (جدا شده با , یا ; یا فاصله یا خط جدید) */
    private List<String> parseRecipients(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[,;\\s]+")) {
            String n = part.trim();
            if (n.replaceAll("[^0-9]", "").length() >= 3 && !out.contains(n)) out.add(n);
        }
        return out;
    }

    private void appendRecipient(EditText field, String number) {
        String cur = field.getText().toString().trim();
        field.setText(cur.isEmpty() ? number : cur + ", " + number);
        field.setSelection(field.getText().length());
    }

    /** ارسال یک متن به چند گیرنده؛ هر پیام جداگانه ثبت می‌شود */
    private void sendToMany(final List<String> recipients, final String body) {
        int ok = 0;
        int failed = 0;
        dirty = true;
        SmsManager sms = SmsManager.getDefault();
        for (String to : recipients) {
            try {
                sms.sendMultipartTextMessage(to, null, sms.divideMessage(body), null, null);
                SmsRepo.insert(this, to, body, System.currentTimeMillis(), true);
                ok++;
            } catch (SecurityException e) {
                failed++;
            } catch (Exception e) {
                failed++;
            }
        }
        String msg = "ارسال به " + ok + " شماره" + (failed > 0 ? " (ناموفق: " + failed + ")" : "");
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        showList();
    }

    private void callNumber(String number) {
        Uri u = Uri.parse("tel:" + Uri.encode(number));
        Intent i = has(Manifest.permission.CALL_PHONE) ? new Intent(Intent.ACTION_CALL, u)
                : new Intent(Intent.ACTION_DIAL, u);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "تماس انجام نشد", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- نوشتن

    private void showCompose(String to, String body) {
        mode = M_COMPOSE;
        composeTo = to == null ? "" : to;
        composeBody = body == null ? "" : body;
        content.removeAllViews();
        LinearLayout box = vbox();
        box.setPadding(dp(12), dp(10), dp(12), dp(8));
        LinearLayout head = hrow();
        head.addView(pill("←", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showList();
            }
        }), wrap());
        head.addView(text("پیامک جدید", 18, PRI), weight());
        box.addView(head);

        final EditText toField = field("گیرنده(ها): با , جدا کنید", InputType.TYPE_CLASS_PHONE, true);
        toField.setMinLines(1);
        toField.setText(composeTo);
        box.addView(toField, margin(10));
        box.addView(pill("👤 انتخاب از مخاطبین", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickTarget = toField;
                Intent i = new Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI);
                i.setType(ContactsContract.Contacts.CONTENT_TYPE);
                try {
                    startActivityForResult(i, REQ_PICK);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "برنامه‌ی مخاطبین پیدا نشد", Toast.LENGTH_SHORT).show();
                }
            }
        }), margin(6));
        final EditText bodyField = field("متن پیامک", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        bodyField.setMinLines(4);
        bodyField.setGravity(Gravity.TOP | Gravity.START);
        bodyField.setText(composeBody);
        box.addView(bodyField, margin(10));
        box.addView(pill("ارسال", PRI, BG, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = bodyField.getText().toString().trim();
                List<String> recipients = parseRecipients(toField.getText().toString());
                if (recipients.isEmpty() || text.isEmpty()) {
                    Toast.makeText(MainActivity.this, "گیرنده و متن را وارد کنید", Toast.LENGTH_SHORT).show();
                    return;
                }
                sendToMany(recipients, text);
            }
        }), margin(10));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BGW);
        sv.addView(box);
        content.addView(sv);
    }

    @Override
    protected void onActivityResult(int rc, int res, Intent data) {
        super.onActivityResult(rc, res, data);
        if (rc == REQ_IMG) {
            if (res == RESULT_OK && data != null && data.getData() != null) saveChosenPicture(data.getData());
            return;
        }
        if (rc == REQ_ROLE) {
            refresh();
            return;
        }
        if (rc != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null || pickTarget == null) return;
        String id = null;
        Cursor cur = null;
        try {
            cur = getContentResolver().query(data.getData(), new String[]{ContactsContract.Contacts._ID},
                    null, null, null);
            if (cur != null && cur.moveToFirst()) id = cur.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (id == null) return;
        final List<String> numbers = new ArrayList<>();
        Cursor pc = null;
        try {
            pc = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?", new String[]{id}, null);
            while (pc != null && pc.moveToNext()) {
                String n = pc.getString(0);
                if (n != null && !n.trim().isEmpty() && !numbers.contains(n.trim())) numbers.add(n.trim());
            }
        } catch (Exception ignored) {
        } finally {
            if (pc != null) pc.close();
        }
        if (numbers.isEmpty()) {
            Toast.makeText(this, "این مخاطب شماره ندارد", Toast.LENGTH_SHORT).show();
            return;
        }
        if (numbers.size() == 1) {
            appendRecipient(pickTarget, numbers.get(0));
            return;
        }
        final EditText target = pickTarget;
        final String[] items = numbers.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("کدام شماره؟")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        appendRecipient(target, items[w]);
                    }
                }).setNegativeButton("انصراف", null).show();
    }

    // ---------------------------------------------------------------- مسدودها

    private void showBlocked() {
        mode = M_BLOCKED;
        showLoading();
        loadThen(new Runnable() {
            @Override
            public void run() {
                buildBlocked();
            }
        });
    }

    private void buildBlocked() {
        content.removeAllViews();
        LinearLayout box = vbox();
        box.setPadding(dp(12), dp(10), dp(12), dp(8));
        LinearLayout head = hrow();
        head.addView(pill("←", SURF, TXT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showList();
            }
        }), wrap());
        head.addView(text("مسدودها", 18, ACC), weight());
        box.addView(head);
        if (blocked.isEmpty()) {
            box.addView(text("فرستنده‌ی مسدودی وجود ندارد.", 14, TXT2), margin(12));
        }
        // نمایش نام یا شماره‌ی ذخیره‌شده‌ی هر مسدود
        HashMap<String, String> shown = SmsRepo.blockedNames(this);
        for (final String k : blocked) {
            String addr = shown.containsKey(k) ? shown.get(k) : k;
            LinearLayout row = hrow();
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            row.setBackground(round(SURF));
            row.addView(text(labelOf(k, addr), 14, TXT), weight());
            row.addView(pill("رفع مسدودی", PRI, BG, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    SmsRepo.setBlocked(MainActivity.this, k, false);
                    showBlocked();
                }
            }), wrap());
            box.addView(row, margin(8));
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BGW);
        sv.addView(box);
        content.addView(sv);
    }

    // ---------------------------------------------------------------- ساخت نماها

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout hrow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s == null ? "" : s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private TextView pill(String s, int bg, int fg, View.OnClickListener l) {
        TextView t = text(s, 13, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        t.setBackground(round(bg));
        t.setOnClickListener(l);
        return t;
    }

    private EditText field(String hint, int type, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextColor(TXT);
        e.setHintTextColor(TXT2);
        e.setBackground(round(SURF));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (!multi) e.setSingleLine(true);
        return e;
    }

    private GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(14));
        return g;
    }

    private LinearLayout.LayoutParams margin(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(topDp), 0, 0);
        return p;
    }

    private LinearLayout.LayoutParams wrap() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(3), 0, dp(3), 0);
        return p;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
}
