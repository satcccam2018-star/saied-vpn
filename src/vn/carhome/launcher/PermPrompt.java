// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Hộp xin quyền của Car Home (30/11) thay hộp gốc của Android (không hiện trên xe). Mở một app cài thêm còn thiếu quyền →
 * hiện giữa màn hình: tên app, các nhóm quyền (bấm để bỏ chọn), "Cho phép" / "Không, đừng hỏi lại" / "Để sau". Cho phép xong
 * gợi ý "Mở lại app" (app đã bị từ chối lúc mở thường phải chạy lại). Lớp phủ trợ năng của BackGestureService.
 */
final class PermPrompt {
    private static final int CARD = 0xF2131A24, INK = 0xFFF0EFEC, MUTED = 0xFF8F96A3, GREEN = 0xFF34C759;
    private static View shown;
    private static String shownPkg;
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** App vừa được trả lời (Cho phép / Không / Để sau / Đóng): không hỏi lại trong QUIET_MS (lớp phủ đóng làm app "lên trước" lại). */
    private static final java.util.HashMap<String, Long> answered = new java.util.HashMap<>();
    private static final long QUIET_MS = 30 * 60_000;

    /** Gọi khi app lên trước (từ BackGestureService.winScan). Chờ 1,2 giây cho app ổn định rồi xét. */
    static void onForeground(Context svc, String pkg) {
        main.removeCallbacksAndMessages("perm");
        if (pkg == null || pkg.equals(shownPkg)) return;
        main.postAtTime(() -> check(svc, pkg, false), "perm", android.os.SystemClock.uptimeMillis() + 1200);
    }

    /** force = lệnh thử "permask": hỏi cả khi đã bảo đừng hỏi / app của Car Home. */
    static void check(Context svc, String pkg, boolean force) {
        if (!Features.on(svc, Features.PERM_ASK) && !force) return;
        if (!force && !AppPerms.eligible(svc, pkg)) return;
        List<AppPerms.Group> gs = AppPerms.groups(svc, pkg);
        if (!AppPerms.missing(gs)) return;
        if (!force && AppPerms.muted(svc, pkg, gs)) return;
        Long at = answered.get(pkg);
        if (!force && at != null && android.os.SystemClock.uptimeMillis() - at < QUIET_MS) return;
        show(svc, pkg, gs);
    }

    static void hide(Context svc) {
        if (shownPkg != null) answered.put(shownPkg, android.os.SystemClock.uptimeMillis());
        View v = shown;
        shown = null;
        shownPkg = null;
        if (v != null) try { ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).removeView(v); } catch (RuntimeException ignored) { }
    }

    private static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    private static TextView text(Context c, String s, float px, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(bold ? Theme.medium() : Theme.regular());
        return t;
    }

    private static void show(Context svc, String pkg, List<AppPerms.Group> gs) {
        hide(svc);
        final float d = svc.getResources().getDisplayMetrics().widthPixels / 1920f;
        int accent = Theme.current(svc).accent;
        FrameLayout dim = new FrameLayout(svc);
        dim.setBackgroundColor(0x99000000);
        LinearLayout card = new LinearLayout(svc);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, 28 * d));
        int pad = Math.round(28 * d);
        card.setPadding(pad, pad, pad, pad);
        // đầu: biểu tượng + tên app
        LinearLayout head = new LinearLayout(svc);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ic = new ImageView(svc);
        ic.setImageDrawable(AppPerms.icon(svc, pkg));
        head.addView(ic, new LinearLayout.LayoutParams(Math.round(72 * d), Math.round(72 * d)));
        LinearLayout ht = new LinearLayout(svc);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setPadding(Math.round(20 * d), 0, 0, 0);
        ht.addView(text(svc, AppPerms.label(svc, pkg) + " xin quyền", 34 * d, INK, true));
        ht.addView(text(svc, "Hộp xin quyền của Android không hiện trên xe — Car Home hỏi thay", 18 * d, MUTED, false));
        head.addView(ht);
        card.addView(head);
        // các nhóm quyền còn thiếu: bấm để bỏ / chọn lại. Xếp 2 cột, khung cuộn có trần chiều cao → nút luôn nằm trong màn hình
        // (30/11 trên xe: Waze xin 7 nhóm, xếp 1 cột thì hộp cao quá 720 px, nút bị đẩy khuất, chủ xe bị kẹt).
        final java.util.ArrayList<AppPerms.Group> want = new java.util.ArrayList<>();
        LinearLayout list = new LinearLayout(svc);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = null;
        int cnt = 0;
        for (AppPerms.Group g : gs) {
            if (g.allGranted()) continue;
            want.add(g);
            if (cnt % 2 == 0) {
                line = new LinearLayout(svc);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
                ll.bottomMargin = Math.round(10 * d);
                list.addView(line, ll);
            }
            final TextView row = text(svc, "✓  " + g.name, 24 * d, INK, false);
            row.setBackground(round(0x1FFFFFFF, 16 * d));
            row.setSingleLine(true);
            row.setPadding(Math.round(20 * d), Math.round(12 * d), Math.round(20 * d), Math.round(12 * d));
            row.setOnClickListener(v -> {
                boolean on = want.contains(g);
                if (on) want.remove(g); else want.add(g);
                row.setText((on ? "○  " : "✓  ") + g.name);
                row.setTextColor(on ? MUTED : INK);
            });
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1);
            if (cnt % 2 == 0) rl.rightMargin = Math.round(10 * d);
            line.addView(row, rl);
            cnt++;
        }
        if (cnt % 2 == 1) line.addView(new View(svc), new LinearLayout.LayoutParams(0, 1, 1));
        android.widget.ScrollView sv = new android.widget.ScrollView(svc);
        sv.setVerticalScrollBarEnabled(true);
        sv.addView(list);
        int rows = (cnt + 1) / 2;
        int H = svc.getResources().getDisplayMetrics().heightPixels;
        // trần = màn hình − lề ngoài − đệm hộp − đầu (72) − nút (72+12) − khoảng cách
        int maxH = H - Math.round((40 + 2 * 28 + 72 + 84 + 36) * d);
        int needH = Math.round(rows * 68 * d); // ô 58 + cách 10
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.max(Math.round(60 * d), Math.min(needH, maxH)));
        sl.topMargin = Math.round(20 * d);
        sl.bottomMargin = Math.round(6 * d);
        card.addView(sv, sl);
        // nút
        LinearLayout btns = new LinearLayout(svc);
        btns.setPadding(0, Math.round(12 * d), 0, 0);
        TextView later = button(svc, "Để sau", 0x24FFFFFF, INK, d);
        TextView never = button(svc, "Không, đừng hỏi lại", 0x24FFFFFF, INK, d);
        TextView allow = button(svc, "Cho phép", accent, 0xFF0B1A16, d);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, Math.round(72 * d), 1);
        bl.rightMargin = Math.round(14 * d);
        btns.addView(later, bl);
        btns.addView(never, new LinearLayout.LayoutParams(bl));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(0, Math.round(72 * d), 1.2f);
        btns.addView(allow, al);
        card.addView(btns);
        later.setOnClickListener(v -> hide(svc));
        never.setOnClickListener(v -> { AppPerms.mute(svc, pkg, gs); hide(svc); });
        allow.setOnClickListener(v -> {
            int n = 0;
            for (AppPerms.Group g : want) n += AppPerms.set(svc, pkg, g, true);
            sv.getLayoutParams().height = -2;
            AppPerms.unmute(svc, pkg);
            Log.i(AppPerms.TAG, "hộp xin quyền: cấp " + n + " quyền cho " + pkg);
            // bước 2: gợi ý mở lại app
            list.removeAllViews();
            list.addView(text(svc, n > 0 ? "Đã cấp quyền. Nếu app vẫn báo thiếu quyền, mở lại app." : "Không cấp được quyền (xem nhật ký CarHomePerms).",
                    24 * d, n > 0 ? GREEN : 0xFFFF6B6B, false));
            btns.removeAllViews();
            TextView close = button(svc, "Đóng", 0x24FFFFFF, INK, d);
            TextView again = button(svc, "Mở lại app", accent, 0xFF0B1A16, d);
            close.setOnClickListener(x -> hide(svc));
            again.setOnClickListener(x -> { hide(svc); AppPerms.restart(svc, pkg); });
            btns.addView(close, new LinearLayout.LayoutParams(bl));
            btns.addView(again, new LinearLayout.LayoutParams(al));
        });
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Math.round(980 * d), -2, Gravity.CENTER);
        dim.addView(card, cl);
        dim.setOnClickListener(v -> { }); // chạm ngoài hộp: không xuyên xuống app
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.setTitle("CarHomePermPrompt");
        try {
            ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).addView(dim, lp);
            shown = dim;
            shownPkg = pkg;
            Log.i(AppPerms.TAG, "hiện hộp xin quyền cho " + pkg);
        } catch (RuntimeException e) {
            Log.w(AppPerms.TAG, "không hiện được hộp xin quyền: " + e);
        }
    }

    private static TextView button(Context c, String s, int bg, int fg, float d) {
        TextView b = text(c, s, 24 * d, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(bg, 36 * d));
        return b;
    }
}
