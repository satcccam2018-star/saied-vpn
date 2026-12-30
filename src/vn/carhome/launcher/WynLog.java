// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.location.Location;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Ghi lại cảnh báo của app WYN khi xe chạy (2026-11-28, chủ xe yêu cầu): dữ liệu giới hạn tốc độ của Car Home (bản đồ mở) cũ /
 * sai → chủ xe muốn Car Home TỰ GHI những gì bong bóng WYN hiện, lúc dừng xe xem lại và TỰ TAY sửa dữ liệu của mình.
 * Lớp này CHỈ GHI NHẬT KÝ, không tự chép gì vào dữ liệu giới hạn tốc độ.
 *
 * Cách ghi (2 giây một lần, chỉ khi bong bóng WYN đang hiện):
 *   1. Tìm cửa sổ nổi của WYN qua dịch vụ Trợ năng (cửa sổ không phải app, thuộc gói com.wynauto.wyn).
 *   2. Thử đọc CHỮ trong cửa sổ (nếu WYN có khai cho Trợ năng) → cột "chu".
 *   3. Chụp riêng vùng bong bóng (SurfaceControl.screenshot, quyền READ_FRAME_BUFFER — không chụp phần màn hình khác). Phần BIỂN
 *      BÁO (nửa dưới bong bóng) đổi so với lần ghi trước thì lưu một ảnh nhỏ JPEG + một dòng nhật ký; không đổi thì thôi.
 * Mỗi dòng: giờ, vĩ độ, kinh độ, hướng, tốc độ xe (CAN), chữ đọc được, tên ảnh.
 * Nơi lưu: Android/data/vn.carhome.launcher/files/wyn-log/ (nhat-ky.csv + ảnh). Tối đa 1500 ảnh, đầy thì xoá ảnh cũ nhất.
 * Xe đứng yên (< 3 km/h và không đổi vị trí) vẫn ghi lần đổi đầu tiên, nhưng không ghi lặp.
 */
final class WynLog {
    private static final String TAG = "CarHomeWynLog";
    static final String WYN_PKG = "com.wynauto.wyn";
    /** Chỉ để thử trên máy ảo: ghi cửa sổ nổi của gói khác (--es state wynlogtest --es pkg vn.carhome.launcher). */
    static volatile String testPkg;
    private static final long TICK_MS = 2000;
    private static final int MAX_IMAGES = 1500, DIFF_THRESHOLD = 14;

    private final BackGestureService svc;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread io = new HandlerThread("CarHomeWynLog");
    private final Handler bg;
    private final File dir;
    private boolean destroyed, busy;
    private int[] lastSig;
    private String lastText = "";
    private int saved;
    private long lastNoWindowLog;

    WynLog(BackGestureService s) {
        svc = s;
        File base = s.getExternalFilesDir(null);
        dir = new File(base != null ? base : s.getFilesDir(), "wyn-log");
        io.start();
        bg = new Handler(io.getLooper());
        main.postDelayed(tick, TICK_MS);
        Log.i(TAG, "BẬT ghi cảnh báo WYN → " + dir);
    }

    void destroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        io.quitSafely();
        Log.i(TAG, "TẮT ghi cảnh báo WYN (đã lưu " + saved + " lần)");
    }

    private final Runnable tick = this::tickNow;

    private void tickNow() {
        if (destroyed) return;
        main.postDelayed(tick, TICK_MS);
        if (busy) return;
        final String pkg = testPkg != null ? testPkg : WYN_PKG;
        Rect frame = null;
        StringBuilder text = new StringBuilder();
        try { // cửa sổ nổi của WYN: không phải cửa sổ app, nhỏ hơn nửa màn hình
            android.util.DisplayMetrics dm = svc.getResources().getDisplayMetrics();
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                boolean mine = pkg.contentEquals(String.valueOf(root.getPackageName()));
                if (mine) {
                    Rect b = new Rect();
                    w.getBoundsInScreen(b);
                    if (b.width() > 20 && b.height() > 20 && b.width() < dm.widthPixels / 2) {
                        frame = b;
                        collect(root, text, 0);
                    }
                }
                root.recycle();
                if (frame != null) break;
            }
        } catch (RuntimeException e) { Log.w(TAG, "tìm bong bóng lỗi: " + e); }
        if (frame == null) {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastNoWindowLog > 10 * 60_000) { lastNoWindowLog = now; Log.i(TAG, "chưa thấy bong bóng của " + pkg); }
            return;
        }
        final Rect f = frame;
        final String t = text.toString().trim();
        final Location loc = UsbGps.recent(15_000);
        final int kmh = CarInfo.testSpeed >= 0 ? CarInfo.testSpeed : CarInfo.speedKmh();
        busy = true;
        bg.post(() -> { try { capture(f, t, loc, kmh); } catch (Throwable e) { Log.w(TAG, "ghi lỗi: " + e); } finally { busy = false; } });
    }

    private static void collect(AccessibilityNodeInfo n, StringBuilder out, int depth) {
        if (n == null || depth > 12 || out.length() > 300) return;
        CharSequence t = n.getText(), d = n.getContentDescription();
        if (t != null && t.length() > 0) out.append(t).append(" | ");
        else if (d != null && d.length() > 0) out.append(d).append(" | ");
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) { collect(c, out, depth + 1); c.recycle(); }
        }
    }

    /** Luồng phụ: chụp vùng bong bóng, so phần biển báo với lần trước, đổi thì lưu. */
    private void capture(Rect f, String text, Location loc, int kmh) throws Exception {
        Bitmap hw = (Bitmap) Class.forName("android.view.SurfaceControl")
                .getMethod("screenshot", Rect.class, int.class, int.class, int.class, int.class, boolean.class, int.class)
                .invoke(null, new Rect(f), f.width(), f.height(), 0, Integer.MAX_VALUE, false, 0);
        if (hw == null) { Log.w(TAG, "không chụp được vùng bong bóng"); return; }
        Bitmap bmp = hw.getConfig() == Bitmap.Config.ARGB_8888 && hw.isMutable() ? hw : hw.copy(Bitmap.Config.ARGB_8888, false);
        if (bmp != hw) hw.recycle();
        if (bmp == null) return;
        int[] sig = signature(bmp);
        boolean changed = lastSig == null || distance(sig, lastSig) > DIFF_THRESHOLD || !text.equals(lastText);
        if (!changed) { bmp.recycle(); return; }
        lastSig = sig;
        lastText = text;
        if (!dir.exists() && !dir.mkdirs()) { Log.w(TAG, "không tạo được thư mục " + dir); bmp.recycle(); return; }
        Date now = new Date();
        String name = new SimpleDateFormat("MMdd-HHmmss", Locale.US).format(now) + ".jpg";
        try (FileOutputStream o = new FileOutputStream(new File(dir, name))) { bmp.compress(Bitmap.CompressFormat.JPEG, 85, o); }
        bmp.recycle();
        File csv = new File(dir, "nhat-ky.csv");
        boolean fresh = !csv.exists();
        try (FileWriter w = new FileWriter(csv, true)) {
            if (fresh) w.write("gio,vi_do,kinh_do,huong,toc_do_xe_kmh,sai_so_m,chu,anh\n");
            w.write(String.format(Locale.US, "%s,%s,%s,%s,%s,%s,\"%s\",%s\n",
                    new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now),
                    loc == null ? "" : String.format(Locale.US, "%.6f", loc.getLatitude()),
                    loc == null ? "" : String.format(Locale.US, "%.6f", loc.getLongitude()),
                    loc == null || !loc.hasBearing() ? "" : String.valueOf(Math.round(loc.getBearing())),
                    kmh == CarInfo.UNKNOWN ? "" : String.valueOf(kmh),
                    loc == null ? "" : String.valueOf(Math.round(loc.getAccuracy())),
                    text.replace('"', '\'').replace('\n', ' '), name));
        }
        saved++;
        if (saved == 1 || saved % 20 == 0) Log.i(TAG, "đã ghi " + saved + " lần đổi (mới nhất " + name + (text.isEmpty() ? ", không đọc được chữ" : ", chữ: " + text) + ")");
        if (saved % 50 == 0) trim();
    }

    /** Dấu vân của phần BIỂN BÁO (nửa dưới bong bóng, bỏ vòng tốc độ ở trên đổi liên tục): lưới 8x6 độ sáng + độ đỏ. */
    private static int[] signature(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), gx = 8, gy = 6;
        int x0 = Math.round(w * 0.10f), x1 = Math.round(w * 0.90f), y0 = Math.round(h * 0.50f), y1 = Math.round(h * 0.86f);
        int[] sig = new int[gx * gy * 2];
        for (int j = 0; j < gy; j++) for (int i = 0; i < gx; i++) {
            int ax = x0 + (x1 - x0) * i / gx, bx = x0 + (x1 - x0) * (i + 1) / gx, ay = y0 + (y1 - y0) * j / gy, by = y0 + (y1 - y0) * (j + 1) / gy;
            long lum = 0, red = 0;
            int n = 0;
            for (int y = ay; y < by; y += 2) for (int x = ax; x < bx; x += 2) {
                int c = b.getPixel(Math.min(x, w - 1), Math.min(y, h - 1));
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
                lum += (r * 3 + g * 6 + bl) / 10;
                red += Math.max(0, r - (g + bl) / 2);
                n++;
            }
            sig[(j * gx + i) * 2] = n == 0 ? 0 : (int) (lum / n);
            sig[(j * gx + i) * 2 + 1] = n == 0 ? 0 : (int) (red / n);
        }
        return sig;
    }

    /** Chênh lệch trung bình giữa hai dấu vân (0..255). */
    private static int distance(int[] a, int[] b) {
        long d = 0;
        for (int i = 0; i < a.length; i++) d += Math.abs(a[i] - b[i]);
        return (int) (d / a.length);
    }

    private void trim() {
        File[] fs = dir.listFiles((d, n) -> n.endsWith(".jpg"));
        if (fs == null || fs.length <= MAX_IMAGES) return;
        java.util.Arrays.sort(fs, (x, y) -> x.getName().compareTo(y.getName()));
        for (int i = 0; i < fs.length - MAX_IMAGES; i++) fs[i].delete();
    }
}
