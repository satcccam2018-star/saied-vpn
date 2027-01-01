package vn.carhome.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;

/**
 * صفحه برنامه‌های کاملاً فارسی/انگلیسی با ردیف دسترسی سریع به برنامه‌های فابریک مانیتور.
 */
public final class AppsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyFullScreen(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF070B12);
        root.setPadding(24, 18, 24, 18);

        // هدر
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(Lang.t(this, "برنامه‌ها و امکانات خودرو", "Apps & Vehicle Tools"));
        title.setTypeface(Lang.fontBold(this));
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(makePill(Lang.t(this, "🏠 بازگشت به خانه", "🏠 Home"), 0xFF1E293B, this::finish));
        root.addView(head);

        // ردیف میانبرهای فابریک تاییدشده
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setGravity(Gravity.CENTER);
        quick.setPadding(0, 16, 0, 16);
        quick.addView(makePill(Lang.t(this, "🗺 نشان", "🗺 Neshan"), 0xFF0284C7, () -> VehicleBridge.openNeshan(this)));
        quick.addView(makePill(Lang.t(this, "📺 تلوبیون", "📺 Telewebion"), 0xFF7C3AED, () -> VehicleBridge.openTelewebion(this)));
        quick.addView(makePill(Lang.t(this, "📻 رادیو", "📻 Radio"), 0xFF0F766E, () -> VehicleBridge.launchPkg(this, VehicleBridge.PKG_RADIO)));
        quick.addView(makePill(Lang.t(this, "📱 بلوتوث", "📱 Bluetooth"), 0xFF1D4ED8, () -> VehicleBridge.launchPkg(this, VehicleBridge.PKG_BT, VehicleBridge.PKG_DIALER)));
        quick.addView(makePill(Lang.t(this, "🖼 آلبوم", "🖼 Gallery"), 0xFF9333EA, () -> VehicleBridge.launchPkg(this, VehicleBridge.PKG_GALLERY)));
        quick.addView(makePill(Lang.t(this, "🎵 موزیک فابریک", "🎵 Media"), 0xFF0369A1, () -> VehicleBridge.launchPkg(this, VehicleBridge.PKG_MEDIA, "com.android.car.media")));
        quick.addView(makePill(Lang.t(this, "🚗 کارپلی", "🚗 CarPlay"), 0xFF334155, () -> VehicleBridge.launchPkg(this, VehicleBridge.PKG_CARPLAY)));
        quick.addView(makePill(Lang.t(this, "⚙ تنظیمات سیستم", "⚙ Sys Settings"), 0xFF475569, () -> VehicleBridge.openSystemSettings(this)));
        root.addView(quick);

        // شبکه تمام برنامه‌های نصب‌شده
        ScrollView scroll = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(7);
        grid.setPadding(4, 8, 4, 24);

        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        Collections.sort(apps, (a, b) -> String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm))));

        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(12, 16, 12, 16);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF10192D);
            bg.setCornerRadius(20f);
            bg.setStroke(1, 0xFF1E293B);
            cell.setBackground(bg);

            ImageView iv = new ImageView(this);
            Drawable d = ri.loadIcon(pm);
            iv.setImageDrawable(d);
            cell.addView(iv, new LinearLayout.LayoutParams(72, 72));

            TextView tv = new TextView(this);
            tv.setText(ri.loadLabel(pm));
            tv.setTypeface(Lang.fontRegular(this));
            tv.setTextColor(0xFFE2E8F0);
            tv.setTextSize(13);
            tv.setMaxLines(1);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(4, 8, 4, 0);
            cell.addView(tv);

            cell.setOnClickListener(v -> {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                }
            });

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(8, 8, 8, 8);
            grid.addView(cell, glp);
        }

        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    private Button makePill(String label, int color, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Lang.fontBold(this));
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setPadding(18, 10, 18, 10);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(18f);
        b.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(6, 0, 6, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> click.run());
        return b;
    }
}
