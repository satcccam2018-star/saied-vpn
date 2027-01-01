package vn.carhome.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * صفحه تنظیمات ۱۰۰٪ فارسی / انگلیسی (بدون حتی یک کلمه ویتنامی)
 * شامل: انتخاب زبان، رنگ خودرو، بستن خودکار شیشه، آدرس سرور صوتی ابونتو + تست زنده، و تست سخت‌افزار خودرو.
 */
public final class SettingsActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView diagTv;
    private TextView serverStatusTv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyFullScreen(this);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF070B12);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 24, 36, 36);

        // هدر
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(Lang.t(this, "تنظیمات کابین هوشمند BAIC U5 Plus", "BAIC U5 Plus Cockpit Settings"));
        title.setTypeface(Lang.fontBold(this));
        title.setTextColor(0xFF38BDF8);
        title.setTextSize(22);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(makeBtn(Lang.t(this, "🏠 بازگشت", "🏠 Back"), 0xFF334155, this::finish));
        root.addView(head);

        // بخش ۱: زبان و ظاهر خودرو
        LinearLayout sec1 = makeCard();
        sec1.addView(makeSectionTitle(Lang.t(this, "۱. زبان و رنگ خودرو", "1. Language & Car Color")));

        LinearLayout rowLang = new LinearLayout(this);
        rowLang.setOrientation(LinearLayout.HORIZONTAL);
        rowLang.setGravity(Gravity.CENTER_VERTICAL);
        rowLang.addView(makeBtn(Lang.isEn(this) ? "تغییر به فارسی (FA)" : "زبان فعلی: فارسی ✓  |  Switch to EN", 0xFF0284C7, () -> {
            Lang.toggleLang(this);
            recreate();
        }));
        rowLang.addView(makeBtn(Lang.t(this, "سفید", "White"), Lang.carColor(this) == 0 ? 0xFF059669 : 0xFF1E293B, () -> {
            Lang.setCarColor(this, 0);
            recreate();
        }));
        rowLang.addView(makeBtn(Lang.t(this, "مشکی", "Black"), Lang.carColor(this) == 1 ? 0xFF059669 : 0xFF1E293B, () -> {
            Lang.setCarColor(this, 1);
            recreate();
        }));
        rowLang.addView(makeBtn(Lang.t(this, "قرمز", "Red"), Lang.carColor(this) == 2 ? 0xFF059669 : 0xFF1E293B, () -> {
            Lang.setCarColor(this, 2);
            recreate();
        }));
        sec1.addView(rowLang);

        LinearLayout rowAuto = new LinearLayout(this);
        rowAuto.setOrientation(LinearLayout.HORIZONTAL);
        rowAuto.setPadding(0, 14, 0, 0);
        boolean autoWin = Lang.autoCloseWindow(this);
        rowAuto.addView(makeBtn(
                Lang.t(this, "بستن خودکار شیشه راننده هنگام پارک/خاموشی: " + (autoWin ? "روشن ✓" : "خاموش"),
                        "Auto-close driver window: " + (autoWin ? "ON ✓" : "OFF")),
                autoWin ? 0xFF059669 : 0xFF475569, () -> {
                    Lang.setAutoCloseWindow(this, !autoWin);
                    recreate();
                }));
        rowAuto.addView(makeBtn(Lang.t(this, "⚙ تنظیمات فابریک مانیتور", "⚙ Factory Settings"), 0xFF334155,
                () -> VehicleBridge.openSystemSettings(this)));
        sec1.addView(rowAuto);
        root.addView(sec1);

        // بخش ۲: سرور صوتی ابونتو و سرچ جیمینای
        LinearLayout sec2 = makeCard();
        sec2.addView(makeSectionTitle(Lang.t(this, "۲. سرور صوتی ابونتو و سرچ جیمی (Leda TTS)", "2. Ubuntu Voice Server & Gemini")));

        EditText urlEd = new EditText(this);
        urlEd.setText(Lang.serverUrl(this));
        urlEd.setTextColor(Color.WHITE);
        urlEd.setTypeface(Lang.fontRegular(this));
        urlEd.setTextSize(15);
        urlEd.setPadding(18, 12, 18, 12);
        GradientDrawable edBg = new GradientDrawable();
        edBg.setColor(0xFF0F172A);
        edBg.setCornerRadius(14f);
        edBg.setStroke(1, 0xFF334155);
        urlEd.setBackground(edBg);
        sec2.addView(urlEd);

        LinearLayout srvRow = new LinearLayout(this);
        srvRow.setOrientation(LinearLayout.HORIZONTAL);
        srvRow.setPadding(0, 12, 0, 0);
        srvRow.addView(makeBtn(Lang.t(this, "ذخیره آدرس", "Save URL"), 0xFF0284C7, () -> {
            Lang.setServerUrl(this, urlEd.getText().toString());
            Toast.makeText(this, Lang.t(this, "آدرس ذخیره شد", "Saved"), Toast.LENGTH_SHORT).show();
        }));
        srvRow.addView(makeBtn(Lang.t(this, "تست اتصال سرور ابونتو", "Test Server"), 0xFF059669, () -> {
            serverStatusTv.setText(Lang.t(this, "در حال بررسی اتصال...", "Checking..."));
            new Thread(() -> {
                String res = VoiceServerClient.health(this);
                ui.post(() -> serverStatusTv.setText(res));
            }).start();
        }));
        srvRow.addView(makeBtn(Lang.t(this, "🎙 باز کردن دستیار صوتی جیمی", "🎙 Open Gemini Voice"), 0xFF7C3AED, () -> {
            startActivity(new Intent(this, VoiceOverlayActivity.class));
        }));
        sec2.addView(srvRow);

        serverStatusTv = new TextView(this);
        serverStatusTv.setTypeface(Lang.fontRegular(this));
        serverStatusTv.setTextColor(0xFF94A3B8);
        serverStatusTv.setTextSize(14);
        serverStatusTv.setPadding(0, 10, 0, 0);
        serverStatusTv.setText(Lang.t(this, "آدرس فعلی: " + Lang.serverUrl(this), "Server: " + Lang.serverUrl(this)));
        sec2.addView(serverStatusTv);
        root.addView(sec2);

        // بخش ۳: تست سخت‌افزار خودرو و عیب‌یابی زنده
        LinearLayout sec3 = makeCard();
        sec3.addView(makeSectionTitle(Lang.t(this, "۳. تست سخت‌افزار خودرو و تشخیص زنده سرویس‌ها", "3. Vehicle Hardware Test & Diagnostics")));

        LinearLayout hwRow = new LinearLayout(this);
        hwRow.setOrientation(LinearLayout.HORIZONTAL);
        hwRow.addView(makeBtn(Lang.t(this, "تست بستن شیشه راننده", "Test Close Window"), 0xFF0284C7, () -> {
            boolean ok = VehicleBridge.closeDriverWindow();
            Toast.makeText(this, ok ? "فرمان شیشه ارسال شد ✓" : "ارسال ناموفق", Toast.LENGTH_SHORT).show();
        }));
        hwRow.addView(makeBtn(Lang.t(this, "تست قفل درها", "Test Door Lock"), 0xFF0F766E, () -> {
            boolean ok = VehicleBridge.setDoorLock(true);
            Toast.makeText(this, ok ? "فرمان قفل در ارسال شد ✓" : "ارسال ناموفق", Toast.LENGTH_SHORT).show();
        }));
        hwRow.addView(makeBtn(Lang.t(this, "تست زاویه عقب ۳۶۰", "Test 360 Rear"), 0xFF7C3AED, () -> {
            boolean ok = VehicleBridge.setAvmAngle(1);
            Toast.makeText(this, ok ? "فرمان دوربین عقب ارسال شد ✓" : "ارسال ناموفق", Toast.LENGTH_SHORT).show();
        }));
        hwRow.addView(makeBtn(Lang.t(this, "تست روشن کردن کولر", "Test AC On"), 0xFF0369A1, () -> {
            boolean ok = VehicleBridge.setAcPower(true);
            Toast.makeText(this, ok ? "فرمان کولر ارسال شد ✓" : "ارسال ناموفق", Toast.LENGTH_SHORT).show();
        }));
        sec3.addView(hwRow);

        diagTv = new TextView(this);
        diagTv.setTypeface(Lang.fontRegular(this));
        diagTv.setTextColor(0xFFCBD5E1);
        diagTv.setTextSize(13);
        diagTv.setPadding(0, 14, 0, 0);
        diagTv.setText("Canbus: " + VehicleBridge.canbusDiag()
                + "\nمنبع سرعت: " + VehicleBridge.speedSource() + " (" + VehicleBridge.readSpeedKmh() + " km/h)"
                + "\nدنده فعلی: " + VehicleBridge.readGearLabel(this));
        sec3.addView(diagTv);
        root.addView(sec3);

        scroll.addView(root);
        setContentView(scroll);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(24, 20, 24, 20);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF0D1526);
        gd.setCornerRadius(22f);
        gd.setStroke(1, 0xFF1E293B);
        card.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 18, 0, 0);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTypeface(Lang.fontBold(this));
        tv.setTextColor(0xFF38BDF8);
        tv.setTextSize(17);
        tv.setPadding(0, 0, 0, 12);
        return tv;
    }

    private Button makeBtn(String text, int color, Runnable click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTypeface(Lang.fontBold(this));
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setPadding(20, 11, 20, 11);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(16f);
        b.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 10, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> click.run());
        return b;
    }
}
