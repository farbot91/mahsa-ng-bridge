package com.farbod.mahsa.bridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int REQUEST_EXPORT = 12;
    private TextView status;
    private TextView count;
    private LinearLayout list;
    private Button startButton;
    private Button stopButton;
    private Button clearAllButton;
    private ConfigStore store;
    private boolean receiverRegistered;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String message = intent.getStringExtra(CaptureService.EXTRA_STATUS);
            if (message != null) status.setText(message);
            refreshConfigs();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(13, 30, 43));
        getWindow().setNavigationBarColor(Color.rgb(13, 30, 43));
        store = new ConfigStore(this);
        buildUi();
        refreshConfigs();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(CaptureService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
        receiverRegistered = true;
    }

    @Override protected void onStop() {
        if (receiverRegistered) { unregisterReceiver(receiver); receiverRegistered = false; }
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (store != null) store.close();
        super.onDestroy();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(244, 247, 249));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(28), dp(20), dp(28));
        scroll.addView(page);

        TextView title = text("MahsaNG Bridge", 26, Color.rgb(13, 30, 43), true);
        title.setGravity(Gravity.RIGHT);
        page.addView(title, matchWrap());
        TextView subtitle = text("ذخیره و کپی کانفیگ‌های دریافت‌شده", 15, Color.rgb(85, 104, 119), false);
        subtitle.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams subtitleLp = matchWrap(); subtitleLp.topMargin = dp(4);
        page.addView(subtitle, subtitleLp);

        LinearLayout stateCard = card();
        LinearLayout.LayoutParams cardLp = matchWrap(); cardLp.topMargin = dp(22);
        page.addView(stateCard, cardLp);
        TextView label = text("وضعیت ضبط", 13, Color.rgb(85, 104, 119), true);
        label.setGravity(Gravity.RIGHT);
        stateCard.addView(label, matchWrap());
        status = text("برای شروع، ضبط را روشن کن", 16, Color.rgb(13, 30, 43), true);
        status.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams statusLp = matchWrap(); statusLp.topMargin = dp(8);
        stateCard.addView(status, statusLp);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams controlsLp = matchWrap(); controlsLp.topMargin = dp(14);
        stateCard.addView(controls, controlsLp);
        startButton = button("شروع ضبط", Color.rgb(0, 130, 116), Color.WHITE);
        stopButton = button("توقف", Color.rgb(232, 239, 242), Color.rgb(13, 30, 43));
        controls.addView(startButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(48), 1); stopLp.leftMargin = dp(10);
        controls.addView(stopButton, stopLp);
        startButton.setOnClickListener(v -> startCapture());
        stopButton.setOnClickListener(v -> stopCapture());

        TextView steps = text("۱) شروع ضبط را بزن\n۲) در MahsaNG گزینهٔ Get Config را اجرا کن\n۳) کانفیگ‌های جدید به فهرست قبلی اضافه می‌شوند", 14, Color.rgb(85, 104, 119), false);
        steps.setGravity(Gravity.RIGHT);
        steps.setLineSpacing(dp(5), 1f);
        LinearLayout.LayoutParams stepsLp = matchWrap(); stepsLp.topMargin = dp(15);
        stateCard.addView(steps, stepsLp);

        LinearLayout section = new LinearLayout(this);
        section.setGravity(Gravity.CENTER_VERTICAL);
        section.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sectionLp = matchWrap(); sectionLp.topMargin = dp(25);
        page.addView(section, sectionLp);
        TextView sectionTitle = text("کانفیگ‌های ذخیره‌شده", 18, Color.rgb(13, 30, 43), true);
        sectionTitle.setGravity(Gravity.RIGHT);
        section.addView(sectionTitle, new LinearLayout.LayoutParams(0, dp(32), 1));
        count = text("۰", 14, Color.rgb(0, 112, 101), true);
        count.setGravity(Gravity.CENTER);
        section.addView(count, new LinearLayout.LayoutParams(dp(70), dp(30)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams actionsLp = matchWrap(); actionsLp.topMargin = dp(10);
        page.addView(actions, actionsLp);
        addActionRow(actions,
                button("کپی همه", Color.rgb(13, 30, 43), Color.WHITE),
                button("خروجی فایل", Color.rgb(232, 239, 242), Color.rgb(13, 30, 43)));
        Button copyAll = (Button) actions.getChildAt(0).findViewWithTag("first");
        Button export = (Button) actions.getChildAt(0).findViewWithTag("second");
        copyAll.setOnClickListener(v -> copyAll());
        export.setOnClickListener(v -> exportConfigs());

        clearAllButton = button("حذف همهٔ کانفیگ‌ها", Color.rgb(245, 228, 230), Color.rgb(145, 38, 48));
        LinearLayout.LayoutParams clearLp = matchWrap(); clearLp.topMargin = dp(8);
        actions.addView(clearAllButton, clearLp);
        clearAllButton.setOnClickListener(v -> confirmClearAll());

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = matchWrap(); listLp.topMargin = dp(8);
        page.addView(list, listLp);
        setContentView(scroll);
    }

    private void addActionRow(LinearLayout parent, Button first, Button second) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(row, matchWrap());
        addPair(row, first, second);
        first.setTag("first");
        second.setTag("second");
    }

    private void addPair(LinearLayout row, Button first, Button second) {
        row.addView(first, new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams secondLp = new LinearLayout.LayoutParams(0, dp(44), 1);
        secondLp.leftMargin = dp(8);
        row.addView(second, secondLp);
    }

    private void startCapture() {
        Intent intent = new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent); else startService(intent);
        status.setText("در حال روشن‌کردن پراکسی محلی…");
    }

    private void stopCapture() {
        Intent intent = new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_STOP);
        startService(intent);
        status.setText("درخواست توقف ارسال شد");
    }

    private void refreshConfigs() {
        if (list == null) return;
        List<ConfigItem> items;
        try { items = store.getAll(); } catch (Exception e) { return; }
        count.setText(items.size() + " مورد");
        list.removeAllViews();
        clearAllButton.setEnabled(!items.isEmpty());
        if (items.isEmpty()) {
            LinearLayout empty = card();
            TextView message = text("هنوز کانفیگی ذخیره نشده است. ضبط را روشن کن و در برنامهٔ اصلی Get Config را بزن.", 14, Color.rgb(85, 104, 119), false);
            message.setGravity(Gravity.RIGHT);
            empty.addView(message, matchWrap());
            list.addView(empty, matchWrap());
            return;
        }
        for (ConfigItem item : items) {
            LinearLayout row = card();
            LinearLayout.LayoutParams rowLp = matchWrap(); rowLp.bottomMargin = dp(9);
            list.addView(row, rowLp);
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(top, matchWrap());
            TextView alias = text(item.alias, 15, Color.rgb(13, 30, 43), true);
            alias.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            alias.setSingleLine(true);
            alias.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(alias, new LinearLayout.LayoutParams(0, dp(40), 1));
            Button copy = button("کپی", Color.rgb(0, 130, 116), Color.WHITE);
            LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(dp(62), dp(38)); copyLp.leftMargin = dp(7);
            top.addView(copy, copyLp);
            copy.setOnClickListener(v -> copy(item.url, item.alias));
            Button delete = button("حذف", Color.rgb(245, 228, 230), Color.rgb(145, 38, 48));
            LinearLayout.LayoutParams deleteLp = new LinearLayout.LayoutParams(dp(62), dp(38)); deleteLp.leftMargin = dp(7);
            top.addView(delete, deleteLp);
            delete.setOnClickListener(v -> confirmDelete(item));

            TextView url = text(item.url, 12, Color.rgb(85, 104, 119), false);
            url.setTextDirection(View.TEXT_DIRECTION_LTR);
            url.setGravity(Gravity.LEFT);
            url.setTextIsSelectable(true);
            LinearLayout.LayoutParams urlLp = matchWrap(); urlLp.topMargin = dp(5);
            row.addView(url, urlLp);
        }
    }

    private void copyAll() {
        List<ConfigItem> items = store.getAll();
        if (items.isEmpty()) { toast("هنوز کانفیگی نیست"); return; }
        StringBuilder text = new StringBuilder();
        for (ConfigItem item : items) text.append(item.url).append('\n');
        copy(text.toString(), items.size() + " کانفیگ");
    }

    private void copy(String value, String label) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText(label, value));
        toast("کپی شد");
    }

    private void confirmDelete(ConfigItem item) {
        new AlertDialog.Builder(this)
                .setTitle("حذف کانفیگ")
                .setMessage("«" + item.alias + "» از فهرست حذف شود؟")
                .setNegativeButton("لغو", null)
                .setPositiveButton("حذف", (dialog, which) -> {
                    store.delete(item.url);
                    refreshConfigs();
                }).show();
    }

    private void confirmClearAll() {
        if (store.getAll().isEmpty()) { toast("فهرست خالی است"); return; }
        new AlertDialog.Builder(this)
                .setTitle("حذف همهٔ نتایج")
                .setMessage("تمام کانفیگ‌های ذخیره‌شده پاک شوند؟")
                .setNegativeButton("لغو", null)
                .setPositiveButton("حذف همه", (dialog, which) -> {
                    store.clearAll();
                    refreshConfigs();
                    toast("فهرست پاک شد");
                }).show();
    }

    private void exportConfigs() {
        if (store.getAll().isEmpty()) { toast("هنوز کانفیگی نیست"); return; }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "MahsaNG-configs.txt");
        startActivityForResult(intent, REQUEST_EXPORT);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try (OutputStream output = getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IllegalStateException("No output stream");
            StringBuilder contents = new StringBuilder();
            for (ConfigItem item : store.getAll()) contents.append(item.url).append('\n');
            output.write(contents.toString().getBytes(StandardCharsets.UTF_8));
            toast("فایل خروجی ذخیره شد");
        } catch (Exception e) { toast("ذخیرهٔ فایل ناموفق بود"); }
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(14), dp(16), dp(14));
        layout.setBackgroundColor(Color.WHITE);
        return layout;
    }

    private Button button(String value, int background, int foreground) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(13);
        button.setTextColor(foreground);
        button.setAllCaps(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(background));
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTextDirection(View.TEXT_DIRECTION_RTL);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
