// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Cài đặt → "Quyền ứng dụng" (30/11): mọi app cài thêm có xin quyền (vị trí, micro, máy ảnh…), mỗi nhóm một nút bật / tắt —
 * thay màn quyền gốc của Android. Trên cùng: công tắc "Tự hỏi khi mở app thiếu quyền" (hộp PermPrompt).
 */
public final class PermsActivity extends Activity {
    private static final int CARD = 0xEB131A24, INK = 0xFFF0EFEC, MUTED = 0xFF8F96A3, GREEN = 0xFF34C759;
    private float d;
    private LinearLayout list;
    private int accent;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().heightPixels / 720f;
        Theme th = Theme.current(this);
        accent = th.accent;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B1018);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int m = px(36);
        col.setPadding(m, px(30), m, 0);
        // hàng đầu: quay lại + tiêu đề + công tắc tự hỏi
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = pill("‹  Quay lại", 0x24FFFFFF, INK);
        back.setOnClickListener(v -> { finish(); overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit); });
        top.addView(back, new LinearLayout.LayoutParams(px(150), px(48)));
        TextView title = text("Quyền ứng dụng", 36, INK, true);
        title.setPadding(px(26), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView ask = pill("", 0, 0xFF0B1A16);
        refreshAsk(ask);
        ask.setOnClickListener(v -> { Features.set(this, Features.PERM_ASK, !Features.on(this, Features.PERM_ASK)); refreshAsk(ask); });
        col.addView(top);
        // hàng 2: chú thích + công tắc tự hỏi (góc phải hàng 1 có viên RAM / Wi-Fi của Car Home)
        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(0, px(14), 0, px(6));
        TextView sub = text("Hộp xin quyền gốc của Android không hiện trên xe. Bật / tắt từng nhóm quyền ở đây — đổi có tác dụng ngay.", 17, MUTED, false);
        row2.addView(sub, new LinearLayout.LayoutParams(0, -2, 1));
        row2.addView(ask, new LinearLayout.LayoutParams(px(420), px(48)));
        col.addView(row2);
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, px(30));
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
        load();
    }

    private void refreshAsk(TextView t) {
        boolean on = Features.on(this, Features.PERM_ASK);
        t.setText(on ? "✓  Tự hỏi khi mở app thiếu quyền" : "Tự hỏi khi mở app thiếu quyền: tắt");
        t.setBackground(round(on ? GREEN : 0x24FFFFFF, px(24)));
        t.setTextColor(on ? 0xFF0B1A16 : INK);
    }

    private void load() {
        list.removeAllViews();
        List<String> apps = AppPerms.apps(this);
        if (apps.isEmpty()) {
            list.addView(text("Chưa có app cài thêm nào xin quyền.", 22, MUTED, false));
            return;
        }
        for (String pkg : apps) list.addView(appCard(pkg));
    }

    private View appCard(String pkg) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(round(CARD, px(22)));
        card.setPadding(px(22), px(16), px(22), px(16));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(AppPerms.icon(this, pkg));
        card.addView(ic, new LinearLayout.LayoutParams(px(56), px(56)));
        LinearLayout name = new LinearLayout(this);
        name.setOrientation(LinearLayout.VERTICAL);
        name.setPadding(px(18), 0, px(18), 0);
        name.addView(text(String.valueOf(AppPerms.label(this, pkg)), 22, INK, true));
        name.addView(text(pkg, 14, MUTED, false));
        card.addView(name, new LinearLayout.LayoutParams(px(360), -2));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        for (AppPerms.Group g : AppPerms.groups(this, pkg)) {
            TextView ch = pill("", 0, INK);
            style(ch, g);
            ch.setOnClickListener(v -> {
                AppPerms.set(this, pkg, g, !g.allGranted());
                // đọc lại thật từ hệ thống (cấp có thể không ăn)
                for (AppPerms.Group n : AppPerms.groups(this, pkg)) if (n.id.equals(g.id)) { g.granted = n.granted; break; }
                style(ch, g);
            });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, px(48));
            cl.rightMargin = px(10);
            chips.addView(ch, cl);
        }
        hs.addView(chips);
        card.addView(hs, new LinearLayout.LayoutParams(0, -2, 1));
        TextView again = pill("Mở lại app", 0x24FFFFFF, INK);
        again.setOnClickListener(v -> AppPerms.restart(this, pkg));
        card.addView(again, new LinearLayout.LayoutParams(px(160), px(48)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(12);
        card.setLayoutParams(lp);
        return card;
    }

    private void style(TextView ch, AppPerms.Group g) {
        boolean on = g.allGranted(), part = !on && g.granted > 0;
        ch.setText((on ? "✓  " : part ? "◐  " : "○  ") + g.name);
        ch.setBackground(round(on ? accent : part ? 0x55FFFFFF : 0x24FFFFFF, px(24)));
        ch.setTextColor(on ? 0xFF0B1A16 : INK);
        ch.setPadding(px(20), 0, px(20), 0);
    }

    private int px(float v) { return Math.round(v * d); }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * d);
        t.setTextColor(color);
        t.setTypeface(bold ? Theme.medium() : Theme.regular());
        return t;
    }

    private TextView pill(String s, int bg, int fg) {
        TextView t = text(s, 19, fg, true);
        t.setGravity(Gravity.CENTER);
        if (bg != 0) t.setBackground(round(bg, px(24)));
        return t;
    }
}
