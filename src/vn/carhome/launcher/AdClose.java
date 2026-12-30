// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Nút "✕ Đóng quảng cáo" (30/11, chủ xe: "wyn … nút x tắt quảng cáo vẫn không tắt được, tôi không chạm được").
 *
 * Launcher của hãng (com.qinggan.app.launcher, cửa sổ "Sys2038") phủ một dải chạm trong suốt 30 px ở mép trên MỌI app; quảng cáo
 * toàn màn hình (AppLovin, AdMob…) đặt nút đóng / bỏ qua ở góc trên (cao ~40 px) → gần hết nút nằm dưới dải đó, chạm không tới,
 * phím Quay lại thì quảng cáo chặn. Car Home nhận ra hoạt động quảng cáo đang ở trước mặt (lớp activity của các bộ quảng cáo phổ
 * biến) → hiện viên to ngay dưới dải; bấm viên = Trợ năng bấm THẲNG vào nút đóng / bỏ qua của chính quảng cáo (ACTION_CLICK, không
 * đi qua màn cảm ứng nên dải của hãng không chặn được). Chỉ bấm nút đóng quảng cáo tự cung cấp — không chặn / ẩn quảng cáo.
 */
final class AdClose {
    private static final String TAG = "CarHomeAdClose";
    /** Lớp activity quảng cáo toàn màn hình của các bộ SDK hay gặp (so tiền tố). */
    private static final String[] AD_ACTIVITY = {
            "com.applovin.", "com.google.android.gms.ads.", "com.unity3d.", "com.facebook.ads.", "com.ironsource.",
            "com.vungle.", "com.mbridge.", "com.bytedance.sdk.openadsdk.", "com.inmobi.", "com.chartboost.", "com.adcolony.",
            "com.yandex.mobile.ads.", "com.fyber.", "com.startapp.", "com.smaato.", "com.my.target.", "com.pangle."};

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static TextView pill;
    private static String adClass;
    private static int presses;

    private AdClose() {}

    /** Gọi sau mỗi lượt quét cửa sổ (BackGestureService.winScan). */
    static void onWindows(AccessibilityService svc) {
        String cls = Features.on(svc, Features.AD_CLOSE) ? adActivity(svc) : null;
        if (cls == null) { hide(svc); adClass = null; return; }
        if (!cls.equals(adClass)) { adClass = cls; presses = 0; Log.i(TAG, "màn quảng cáo: " + cls); }
        show(svc);
    }

    /** Lớp activity trên cùng nếu là quảng cáo, không thì null. Car Home có REAL_GET_TASKS (khoá platform). */
    @SuppressWarnings("deprecation")
    private static String adActivity(Context c) {
        try {
            List<ActivityManager.RunningTaskInfo> t = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
            if (t == null || t.isEmpty() || t.get(0).topActivity == null) return null;
            String cls = t.get(0).topActivity.getClassName();
            for (String p : AD_ACTIVITY) if (cls.startsWith(p)) return cls;
        } catch (RuntimeException ignored) { }
        return null;
    }

    private static void show(AccessibilityService svc) {
        if (pill != null) return;
        android.util.DisplayMetrics dm = svc.getResources().getDisplayMetrics();
        float d = Math.min(dm.widthPixels, dm.heightPixels) / 720f; // quảng cáo dọc có thể xoay màn
        TextView t = new TextView(svc);
        t.setText("✕  Đóng quảng cáo");
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26 * d);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Theme.medium());
        t.setGravity(Gravity.CENTER);
        t.setPadding(Math.round(30 * d), 0, Math.round(30 * d), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6131A24);
        bg.setCornerRadius(34 * d);
        bg.setStroke(Math.round(2 * d), Theme.current(svc).accent);
        t.setBackground(bg);
        t.setOnClickListener(v -> press(svc));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, Math.round(68 * d),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Math.round(150 * d);   // tránh mép vuốt Back (0–24 px) và nút nhỏ của quảng cáo ở góc
        lp.y = Math.round(44 * d);    // ngay dưới dải chạm 30 px của hãng
        lp.setTitle("CarHomeAdClose");
        try {
            ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).addView(t, lp);
            pill = t;
        } catch (RuntimeException e) { Log.w(TAG, "không hiện được nút: " + e); }
    }

    static void hide(Context svc) {
        TextView t = pill;
        pill = null;
        if (t != null) try { ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).removeView(t); } catch (RuntimeException ignored) { }
    }

    /** Bấm viên: tìm nút đóng / bỏ qua trong cửa sổ quảng cáo, bấm bằng Trợ năng; 1,5 s sau vẫn còn → đưa màn chính của app lên. */
    private static void press(AccessibilityService svc) {
        presses++;
        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        int W = svc.getResources().getDisplayMetrics().widthPixels;
        android.util.DisplayMetrics dm = svc.getResources().getDisplayMetrics();
        float d = Math.min(dm.widthPixels, dm.heightPixels) / 720f; // quảng cáo dọc có thể xoay màn
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                Rect b = new Rect();
                while (!q.isEmpty()) {
                    AccessibilityNodeInfo n = q.poll();
                    for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo c = n.getChild(i); if (c != null) q.add(c); }
                    if (!n.isClickable() || !n.isVisibleToUser()) continue;
                    n.getBoundsInScreen(b);
                    int s = score(n, b, W, d);
                    if (s > bestScore) { bestScore = s; best = n; }
                }
            }
        } catch (RuntimeException e) { Log.w(TAG, "đọc giao diện quảng cáo lỗi: " + e); }
        if (best != null) {
            Rect b = new Rect();
            best.getBoundsInScreen(b);
            boolean ok = best.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Log.i(TAG, "bấm hộ nút " + b.toShortString() + " (điểm " + bestScore + ") → " + ok);
        }
        // 30/11 trên xe: có quảng cáo nhận "bấm" mà không đóng (nút còn khoá / quảng cáo đứng hình), phím Quay lại thì bị chặn.
        // Chắc ăn nhất: 1,5 giây sau vẫn còn quảng cáo → đưa màn chính của chính app đó lên trên (như mở lại app từ danh sách).
        final String cls = adClass;
        main.postDelayed(() -> {
            if (cls == null || !cls.equals(adActivity(svc))) return; // đã đóng
            String pkg = adPackage(svc);
            android.content.Intent i = pkg == null ? null : svc.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) { Log.i(TAG, "không mở lại được app của quảng cáo"); return; }
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            i.setPackage(null);
            try { svc.startActivity(i); Log.i(TAG, "quảng cáo chưa đóng → đưa màn chính " + pkg + " lên trên"); }
            catch (RuntimeException e) { Log.w(TAG, "đưa màn chính lên lỗi: " + e); }
        }, 1500);
    }

    @SuppressWarnings("deprecation")
    private static String adPackage(Context c) {
        try {
            List<ActivityManager.RunningTaskInfo> t = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
            return t.isEmpty() || t.get(0).topActivity == null ? null : t.get(0).topActivity.getPackageName();
        } catch (RuntimeException e) { return null; }
    }

    /** Điểm "giống nút đóng": chữ / mô tả close-skip-✕ là chắc nhất; không có chữ thì nút nhỏ sát góc trên. 0 = không phải. */
    private static int score(AccessibilityNodeInfo n, Rect b, int W, float d) {
        if (b.isEmpty()) return 0;
        String txt = (String.valueOf(n.getText()) + " " + n.getContentDescription() + " " + n.getViewIdResourceName()).toLowerCase();
        if (txt.matches(".*(close|skip|dismiss|đóng|bỏ qua|✕|×|\\bx\\b).*") && !txt.contains("install") && !txt.contains("shop")) return 100;
        int max = Math.round(120 * d);
        if (b.width() > max || b.height() > max) return 0;
        int top = Math.round(130 * d);
        if (b.top > top) return 0;
        int edge = Math.min(b.left, W - b.right);
        if (edge > Math.round(200 * d)) return 0;
        return 50 - Math.min(40, edge / Math.max(1, Math.round(5 * d))); // càng sát góc càng cao
    }
}
