// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Bảng chọn khi chạm ô "CarPlay" trên màn hình chính (2026-11-26, chủ xe yêu cầu): (1) hộp CPC200 — khung CarPlay của Car
 * Home, (2) DiPlay — CarPlay không dây. Chỉ một trong hai chạy: chọn cái này thì tắt cái kia (hai bên giành iPhone + tiếng).
 * Tự vẽ bằng phông của Car Home (hộp thoại Android trên xe có thể sập vì lỗi phông của ROM). Chạm ra ngoài = đóng.
 */
final class CarPlayChoice {
    static final String DIPLAY = "com.shihab.diplay";
    static final int CPC200 = 0, DIPLAY_APP = 1, MIRROR = 2, ANDROID_AUTO = 3;

    interface Pick { void pick(int which); }

    private static View showing;

    private CarPlayChoice() {}

    static boolean isShowing() { return showing != null; }

    static void dismiss() {
        View v = showing;
        showing = null;
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    static void show(Activity a, boolean hasDiPlay, final Pick pick) {
        dismiss();
        final float k = a.getResources().getDisplayMetrics().widthPixels / 1920f;
        FrameLayout dim = new FrameLayout(a);
        dim.setBackgroundColor(0xB3000000);
        dim.setOnClickListener(v -> dismiss());

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(px(k, 40), px(k, 30), px(k, 40), px(k, 40));
        card.setBackground(round(0xF2161B26, px(k, 36), 0x33FFFFFF, px(k, 1.5f)));
        card.setClickable(true); // chạm trong thẻ không đóng

        TextView title = text(a, "Mở CarPlay / Android Auto", 34 * k, 0xFFFFFFFF, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(option(a, k, "Hộp CPC200", "Cắm hộp vào cổng USB\nHiện trong khung Car Home", true, v -> { dismiss(); pick.pick(CPC200); }));
        row.addView(option(a, k, "DiPlay", hasDiPlay ? "Không dây, không cần hộp\nMở app DiPlay" : "Chưa cài app DiPlay", hasDiPlay,
                v -> { dismiss(); pick.pick(DIPLAY_APP); }));
        // 02/12 (0.65, chủ xe: "loại bỏ phần phản chiếu màn hình trong CarPlay"): bỏ lựa chọn "Phản chiếu iPhone"
        // 02/12 (0.66): Android Auto cho điện thoại Android — cắm dây USB, hiện trong khung Car Home 3 cỡ như CarPlay
        boolean hasAa = CarPlayPanel.aaInstalled(a);
        row.addView(option(a, k, "Android Auto", hasAa ? "Điện thoại Android cắm USB\nHiện trong khung Car Home" : "Chưa cài\nChạm để vào Cửa hàng", true,
                v -> { dismiss(); pick.pick(ANDROID_AUTO); }));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = px(k, 26);
        card.addView(row, rp);

        dim.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        a.addContentView(dim, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dim.setAlpha(0f);
        dim.animate().alpha(1f).setDuration(160).withLayer().start(); // vẽ một lần vào lớp GPU rồi chỉ đổi độ mờ (hình giống hệt)
        showing = dim;
    }

    private static View option(Activity a, float k, String name, String sub, boolean enabled, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(a);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(px(k, 28), px(k, 24), px(k, 28), px(k, 24));
        b.setBackground(round(enabled ? 0x24FFFFFF : 0x12FFFFFF, px(k, 28), enabled ? 0x55FFFFFF : 0x22FFFFFF, px(k, 1.5f)));
        TextView n = text(a, name, 40 * k, enabled ? 0xFFFFFFFF : 0x80FFFFFF, true);
        TextView s = text(a, sub, 24 * k, enabled ? 0xB3FFFFFF : 0x66FFFFFF, false);
        n.setGravity(Gravity.CENTER);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, px(k, 10), 0, 0);
        b.addView(n);
        b.addView(s);
        if (enabled) b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(k, 420), px(k, 220)); // 3 lựa chọn vừa màn 1920
        lp.leftMargin = px(k, 14);
        lp.rightMargin = px(k, 14);
        b.setLayoutParams(lp);
        return b;
    }

    private static TextView text(Activity a, String s, float sizePx, int color, boolean medium) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx);
        t.setTypeface(medium ? Theme.medium() : Theme.regular());
        return t;
    }

    private static GradientDrawable round(int fill, float r, int stroke, float sw) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(r);
        g.setStroke(Math.round(sw), stroke);
        return g;
    }

    private static int px(float k, float v) { return Math.round(v * k); }
}
