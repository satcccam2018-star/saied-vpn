// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Đa nhiệm nhẹ (2026-11-24, chủ xe chốt "mẫu 5, bỏ ảnh"): bảng bên trái, mỗi dòng = icon + tên app + RAM app đang dùng
 * (thanh + số MB) + nút ✕ đóng; cuối bảng "Đóng tất cả"; đầu bảng "N ứng dụng · RAM trống X%". KHÔNG chụp ảnh app → gần như
 * không tốn RAM. Mở: chạm giữ thanh dưới cùng ~0,5 giây (HomeBar). Chạm dòng = mở lại app; chạm ra ngoài = đóng bảng.
 *
 * Danh sách = app vừa dùng (getRecentTasks, Car Home ký khoá hệ thống nên thấy mọi app — quyền REAL_GET_TASKS), bỏ Car Home,
 * launcher, app không có biểu tượng mở, và app hệ thống không được đóng (điện thoại Bluetooth…). RAM = PSS các tiến trình của
 * app, đo MỘT LẦN lúc mở bảng (luồng phụ). Đóng app = bỏ khỏi danh sách gần đây (removeTask) + dừng hẳn (forceStopPackage).
 */
final class RecentsPanel extends View {
    private static final String TAG = "CarHomeRecents";
    /** Không bao giờ hiện / đóng: đóng là hỏng chức năng xe. */
    private static final Set<String> PROTECTED = new HashSet<>(java.util.Arrays.asList(
            "com.qinggan.bluetoothphone", "com.android.systemui", "com.qinggan.speechservice", "com.android.packageinstaller",
            "com.android.bluetooth", "com.qinggan.app.factorytest"));

    // Tên dễ đọc cho app của hãng (tên gốc thô: "Radio Service", "Setting-release"...) — 2026-11-25
    private static final java.util.Map<String, String> NICE = new java.util.HashMap<>();
    static {
        NICE.put("com.qinggan.app.radio", "Radio");
        NICE.put("com.qinggan.app.setting", "Cài đặt xe");
        NICE.put("com.qinggan.app.music", "Nhạc của xe");
        NICE.put("com.qinggan.app.vehicle", "Xe");
        NICE.put("com.qinggan.app.video", "Video của xe");
        NICE.put("com.qinggan.bluetoothphone", "Điện thoại");
        NICE.put("com.android.settings", "Cài đặt Android");
    }

    /** Tên hiện trong bảng: tên đặt sẵn, không có thì bỏ đuôi thô kiểu "-release", " Service". */
    private static String niceLabel(String pkg, String raw) {
        String n = NICE.get(pkg);
        if (n != null) return n;
        String t = raw.replaceAll("(?i)[-_ ]?(release|signed|debug)\\b", "").replaceAll("(?i)\\s+service$", "").trim();
        return t.isEmpty() ? raw : t;
    }

    private static final class Item {
        String pkg, label;
        Drawable icon;
        int taskId = -1;
        long pssKb = -1; // -1 = không còn chạy
        boolean system;  // app hệ thống: "Đóng tất cả" bỏ qua
    }

    private static RecentsPanel showing;

    private final Context ctx;
    private final float k;
    private final List<Item> items = new ArrayList<>();
    private boolean loading = true;
    private long availKb, totalKb;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), sub = new TextPaint(Paint.ANTI_ALIAS_FLAG),
            name = new TextPaint(Paint.ANTI_ALIAS_FLAG), ram = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float scroll, downX, downY, downScroll;
    private boolean dragging;
    private final Handler ui = new Handler(Looper.getMainLooper());

    /** Mở bảng (gọi từ luồng chính, context = dịch vụ Trợ năng). */
    static void show(Context c) {
        if (showing != null || !Features.on(c, Features.RECENTS)) return; // tắt trong Cài đặt Car Home
        RecentsPanel v = new RecentsPanel(c);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("CarHomeRecents");
        try {
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
            showing = v;
            v.load();
        } catch (RuntimeException e) { Log.w(TAG, "không mở được đa nhiệm: " + e); }
    }

    static void hide() {
        RecentsPanel v = showing;
        showing = null;
        if (v == null) return;
        try { ((WindowManager) v.ctx.getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(v); }
        catch (RuntimeException ignored) { }
    }

    static boolean isShowing() { return showing != null; }

    private RecentsPanel(Context c) {
        super(c);
        ctx = c;
        k = c.getResources().getDisplayMetrics().widthPixels / 1920f;
        title.setTypeface(Theme.medium()); title.setColor(0xFFFFFFFF); title.setTextSize(30 * k);
        sub.setTypeface(Theme.regular()); sub.setColor(0x99FFFFFF); sub.setTextSize(19 * k);
        name.setTypeface(Theme.medium()); name.setColor(0xFFFFFFFF); name.setTextSize(24 * k);
        ram.setTypeface(Theme.medium()); ram.setColor(0xBFFFFFFF); ram.setTextSize(19 * k);
    }

    // ---------- Dữ liệu ----------
    private void load() {
        new Thread(() -> {
            List<Item> list = collect();
            long[] mem = memory();
            ui.post(() -> { items.clear(); items.addAll(list); availKb = mem[0]; totalKb = mem[1]; loading = false; invalidate(); });
        }, "CarHomeRecents").start();
    }

    private long[] memory() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return new long[]{mi.availMem / 1024, mi.totalMem / 1024};
    }

    @SuppressWarnings("deprecation")
    private List<Item> collect() {
        List<Item> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        Set<String> skip = new HashSet<>(PROTECTED);
        skip.add(ctx.getPackageName());
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0))
            if (!"com.android.settings".equals(ri.activityInfo.packageName)) // Cài đặt có màn "FallbackHome": vẫn hiện
                skip.add(ri.activityInfo.packageName); // launcher (Car Home + launcher gốc)
        Set<String> seen = new HashSet<>();
        // Xe chưa từng qua màn cài đặt ban đầu (user_setup_complete = 0): Android 8.1 giấu MỌI việc khỏi getRecentTasks
        // (đo trên xe 2026-11-25: 0 app). Nên đọc việc ĐANG CHẠY trước (getRunningTasks, không bị lọc), rồi thêm từ
        // danh sách gần đây (máy thường / máy ảo).
        List<String[]> found = new ArrayList<>(); // {gói, taskId}
        try {
            for (ActivityManager.RunningTaskInfo t : am.getRunningTasks(30)) {
                String pkg = t.baseActivity != null ? t.baseActivity.getPackageName()
                        : t.topActivity != null ? t.topActivity.getPackageName() : null;
                if (pkg != null && t.numActivities > 0) found.add(new String[]{pkg, String.valueOf(t.id)});
            }
        } catch (RuntimeException e) { Log.w(TAG, "không đọc được app đang chạy: " + e); }
        try {
            for (ActivityManager.RecentTaskInfo t : am.getRecentTasks(30, ActivityManager.RECENT_IGNORE_UNAVAILABLE)) {
                String pkg = t.baseIntent != null && t.baseIntent.getComponent() != null ? t.baseIntent.getComponent().getPackageName()
                        : t.baseActivity != null ? t.baseActivity.getPackageName() : null;
                if (pkg != null) found.add(new String[]{pkg, String.valueOf(t.persistentId)});
            }
        } catch (RuntimeException e) { Log.w(TAG, "không đọc được app gần đây: " + e); }
        for (String[] f : found) {
            String pkg = f[0];
            if (skip.contains(pkg) || !seen.add(pkg)) continue;
            if (pm.getLaunchIntentForPackage(pkg) == null) continue; // không phải app mở được (dịch vụ, màn phụ)
            Item it = new Item();
            it.pkg = pkg;
            it.taskId = Integer.parseInt(f[1]);
            try {
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                it.label = niceLabel(pkg, String.valueOf(pm.getApplicationLabel(ai)));
                it.system = (ai.flags & (android.content.pm.ApplicationInfo.FLAG_SYSTEM
                        | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                it.icon = pm.getApplicationIcon(pkg);
            } catch (PackageManager.NameNotFoundException e) { continue; }
            out.add(it);
            if (out.size() >= 12) break;
        }
        // RAM: gom PSS các tiến trình theo gói
        try {
            Map<String, List<Integer>> pids = new HashMap<>();
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs != null) for (ActivityManager.RunningAppProcessInfo pi : procs)
                if (pi.pkgList != null) for (String pk : pi.pkgList) {
                    List<Integer> l = pids.get(pk);
                    if (l == null) pids.put(pk, l = new ArrayList<>());
                    l.add(pi.pid);
                }
            for (Item it : out) {
                List<Integer> l = pids.get(it.pkg);
                if (l == null || l.isEmpty()) continue;
                int[] a = new int[l.size()];
                for (int i = 0; i < a.length; i++) a[i] = l.get(i);
                long kb = 0;
                for (android.os.Debug.MemoryInfo m : am.getProcessMemoryInfo(a)) kb += m.getTotalPss();
                it.pssKb = kb;
            }
        } catch (RuntimeException e) { Log.w(TAG, "không đo được RAM: " + e); }
        return out;
    }

    // ---------- Hành động ----------
    private void open(Item it) {
        hide();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        try {
            if (it.taskId >= 0 && it.pssKb >= 0) { am.moveTaskToFront(it.taskId, 0); return; }
        } catch (RuntimeException e) { Log.w(TAG, "không đưa lên trước được: " + e); }
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(it.pkg);
        if (i != null) try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException ignored) { }
    }

    private void close(Item it) {
        items.remove(it);
        invalidate();
        new Thread(() -> {
            kill(it);
            long[] mem = memory();
            ui.post(() -> { availKb = mem[0]; totalKb = mem[1]; invalidate(); });
        }, "CarHomeRecentsClose").start();
    }

    /** "Đóng tất cả": chỉ đóng app cài thêm; app hệ thống của hãng (radio, cài đặt xe...) giữ lại — đóng từng cái bằng ✕. */
    private void closeAll() {
        final List<Item> all = new ArrayList<>();
        for (java.util.Iterator<Item> i = items.iterator(); i.hasNext(); ) {
            Item it = i.next();
            if (!it.system) { all.add(it); i.remove(); }
        }
        invalidate();
        new Thread(() -> {
            for (Item it : all) kill(it);
            long[] mem = memory();
            ui.post(() -> { availKb = mem[0]; totalKb = mem[1]; invalidate(); if (items.isEmpty()) ui.postDelayed(RecentsPanel::hide, 900); });
        }, "CarHomeRecentsClose").start();
    }

    private void kill(Item it) {
        if (PROTECTED.contains(it.pkg)) return;
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        try { // bỏ khỏi danh sách gần đây
            Object svc = ActivityManager.class.getMethod("getService").invoke(null);
            svc.getClass().getMethod("removeTask", int.class).invoke(svc, it.taskId);
        } catch (Exception e) { Log.w(TAG, "removeTask " + it.pkg + ": " + e); }
        try { ActivityManager.class.getMethod("forceStopPackage", String.class).invoke(am, it.pkg); }
        catch (Exception e) { Log.w(TAG, "forceStop " + it.pkg + ": " + e); }
        Log.i(TAG, "đã đóng " + it.pkg);
    }

    // ---------- Vẽ ----------
    private float panelW() { return 700 * k; }
    private float rowTop(int i) { return 120 * k + i * 104 * k - scroll; }
    private float listBottom() { return 630 * k; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), pw = panelW();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x59050709); c.drawRect(pw, 0, w, h, p);       // phần còn lại tối nhẹ
        p.setColor(0xF70F141C); c.drawRect(0, 0, pw, h, p);         // bảng
        p.setColor(0x1AFFFFFF); c.drawRect(pw - 1.5f * k, 0, pw, h, p);
        c.drawText("Ứng dụng đang mở", 44 * k, 64 * k, title);
        String s = loading ? "Đang đọc…" : items.size() + " ứng dụng" + (totalKb > 0
                ? " · RAM trống " + Math.round(100f * availKb / totalKb) + "%" : "");
        c.drawText(s, 44 * k, 98 * k, sub);
        if (!loading && items.isEmpty()) c.drawText("Không có ứng dụng nào đang mở", 44 * k, 170 * k, name);
        long max = 1;
        for (Item it : items) max = Math.max(max, it.pssKb);
        c.save();
        c.clipRect(0, 112 * k, pw, listBottom());
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            float y = rowTop(i);
            if (y > listBottom() || y + 92 * k < 112 * k) continue;
            r.set(30 * k, y, 670 * k, y + 92 * k);
            p.setColor(0x0DFFFFFF); c.drawRoundRect(r, 18 * k, 18 * k, p);
            if (it.icon != null) { it.icon.setBounds(Math.round(50 * k), Math.round(y + 18 * k), Math.round(106 * k), Math.round(y + 74 * k)); it.icon.draw(c); }
            c.drawText(TextUtils.ellipsize(it.label, name, 440 * k, TextUtils.TruncateAt.END).toString(), 126 * k, y + 40 * k, name);
            float bx = 126 * k, by = y + 62 * k, bw = 300 * k;
            p.setColor(0x1AFFFFFF); r.set(bx, by, bx + bw, by + 8 * k); c.drawRoundRect(r, 4 * k, 4 * k, p);
            if (it.pssKb > 0) {
                float f = (float) it.pssKb / max;
                p.setColor(f > 0.7f ? 0xFFFF8C40 : 0xFF5CCCFF);
                r.set(bx, by, bx + bw * f, by + 8 * k); c.drawRoundRect(r, 4 * k, 4 * k, p);
            }
            c.drawText(it.pssKb < 0 ? "đã đóng" : Math.round(it.pssKb / 1024f) + " MB", bx + bw + 16 * k, by + 8 * k, ram);
            drawClose(c, 626 * k, y + 46 * k, 22 * k);
        }
        c.restore();
        if (!items.isEmpty()) drawButton(c, 350 * k, 676 * k);
    }

    private void drawClose(Canvas c, float cx, float cy, float rr) {
        p.setStyle(Paint.Style.FILL); p.setColor(0xD9141414); c.drawCircle(cx, cy, rr, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f * k); p.setColor(0x40FFFFFF); c.drawCircle(cx, cy, rr, p);
        p.setColor(0xFFFFFFFF); p.setStrokeWidth(rr * 0.16f); p.setStrokeCap(Paint.Cap.ROUND);
        float s = rr * 0.38f;
        c.drawLine(cx - s, cy - s, cx + s, cy + s, p); c.drawLine(cx - s, cy + s, cx + s, cy - s, p);
        p.setStyle(Paint.Style.FILL);
    }

    private final RectF btn = new RectF();

    private void drawButton(Canvas c, float cx, float cy) {
        String t = "Đóng tất cả";
        float tw = name.measureText(t), bw = tw + 64 * k, bh = 50 * k;
        btn.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
        p.setColor(0xF2E53935); c.drawRoundRect(btn, bh / 2, bh / 2, p);
        c.drawText(t, cx - tw / 2, cy - (name.descent() + name.ascent()) / 2, name);
    }

    // ---------- Chạm ----------
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downScroll = scroll; dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dy = e.getY() - downY;
                if (!dragging && Math.abs(dy) > 12 * k && downX < panelW()) dragging = true;
                if (dragging) {
                    float maxScroll = Math.max(0, items.size() * 104 * k - (listBottom() - 120 * k));
                    scroll = Math.max(0, Math.min(maxScroll, downScroll - dy));
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (!dragging) tap(e.getX(), e.getY());
                return true;
            default:
                return true;
        }
    }

    private void tap(float x, float y) {
        if (x > panelW()) { hide(); return; }                         // chạm ra ngoài: đóng bảng
        if (!items.isEmpty() && btn.contains(x, y)) { closeAll(); return; }
        if (y < 112 * k || y > listBottom()) return;
        for (int i = 0; i < items.size(); i++) {
            float top = rowTop(i);
            if (y < top || y > top + 92 * k) continue;
            Item it = items.get(i);
            if (Math.hypot(x - 626 * k, y - (top + 46 * k)) < 40 * k) close(it); else open(it);
            return;
        }
    }
}
