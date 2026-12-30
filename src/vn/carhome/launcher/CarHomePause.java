// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

/**
 * Tạm dừng / bật lại Car Home bằng nút NGHE trên vô lăng bấm 5 lần liên tiếp (2026-11-23, chủ xe yêu cầu).
 *
 * Tạm dừng: gỡ mọi lớp phủ (dải vuốt mép trái / mép dưới, thanh home, viên RAM + Wi-Fi, MinAI), ngừng giữ phím giọng nói,
 * ngừng cầu nối âm lượng, rồi mở launcher gốc của hãng; bấm Home lúc này Car Home chỉ chuyển ngay sang launcher gốc (không
 * vẽ gì). Giữ nguyên qua khi tắt máy bật lại. Bấm nút nghe 5 lần nữa thì bật lại như cũ.
 * Không đổi cài đặt hệ thống nào, không đụng /system: chỉ là một cờ trong bộ nhớ riêng của Car Home.
 *
 * Lúc tạm dừng, dịch vụ Trợ năng vẫn chạy nhưng chỉ còn nghe phím (VoiceKey) để chờ bật lại — rất nhẹ.
 * Giới hạn: nếu Car Home hỏng tới mức dịch vụ không chạy được thì nút này cũng không có tác dụng (khi đó dùng ADB).
 */
final class CarHomePause {
    private static final String PREFS = "carhome", KEY = "paused", KEY_CODE_V2 = "pause_key_v2";
    private static final String TAG = "CarHomePause";
    static final int PRESSES = 5;
    static final long WINDOW_MS = 4000;
    /**
     * Mã phím nút nghe. Đọc trên xe 2026-11-23: nút chủ xe gọi là "nút nghe" gửi mã 130 — trùng phím giọng nói
     * (VoiceKey.KEYCODE_IVOKA). Bấm 1 lần vẫn mở MinAI; bấm liên tiếp thì MinAI không bật tắt loạn (BackGestureService).
     */
    static final int DEFAULT_KEY = VoiceKey.KEYCODE_IVOKA;
    /** Launcher gốc của hãng. */
    static final String VENDOR_LAUNCHER = "com.qinggan.app.launcher";

    private static Boolean paused;
    private static final long[] presses = new long[PRESSES];
    private static int pressCount;

    private CarHomePause() {}

    static synchronized boolean isPaused(Context c) {
        if (paused == null) paused = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
        return paused;
    }

    static int pauseKey(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CODE_V2, DEFAULT_KEY); }

    static void setPauseKey(Context c, int code) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CODE_V2, code).apply();
    }

    /** Một lần bấm nút nghe (luồng chính). Đủ 5 lần trong 4 giây thì đổi trạng thái. */
    static void onPress(BackGestureService s) {
        long now = android.os.SystemClock.uptimeMillis();
        presses[pressCount % PRESSES] = now;
        pressCount++;
        if (pressCount < PRESSES) return;
        long first = presses[pressCount % PRESSES]; // lần bấm cũ nhất trong 5 lần gần nhất
        if (now - first > WINDOW_MS) return;
        pressCount = 0;
        toggle(s);
    }

    static synchronized void toggle(BackGestureService s) {
        boolean p = !isPaused(s);
        if (p && !hasOtherHome(s)) { // không có màn hình chính nào khác để chuyển sang: không tạm dừng (kẻo màn hình trống)
            Log.w(TAG, "không có màn hình chính khác, không tạm dừng");
            Toast.makeText(s, "Không có màn hình chính khác để chuyển sang.", Toast.LENGTH_LONG).show();
            return;
        }
        paused = p;
        s.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, p).apply();
        Log.i(TAG, p ? "TẠM DỪNG Car Home" : "BẬT LẠI Car Home");
        if (p) {
            s.stopUi();
            cue(false);
            openVendorHome(s);
            Toast.makeText(s, "Car Home đã tạm dừng. Bấm nút nghe 5 lần để bật lại.", Toast.LENGTH_LONG).show();
        } else {
            s.startUi();
            s.fireReminders(); // lời nhắc tới giờ trong lúc tạm dừng
            cue(true);
            try {
                s.startActivity(new Intent(s, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) { }
            Toast.makeText(s, "Car Home đã bật lại.", Toast.LENGTH_SHORT).show();
        }
    }

    static boolean hasOtherHome(Context c) {
        try {
            for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
                String p = ri.activityInfo.packageName;
                if (!p.equals(c.getPackageName()) && !p.equals("com.android.settings")) return true;
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    /** Mở màn hình chính khác Car Home: launcher gốc của hãng, không có thì màn hình chính đầu tiên tìm được. */
    static boolean openVendorHome(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ComponentName pick = null;
        for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
            String p = ri.activityInfo.packageName;
            if (p.equals(c.getPackageName()) || p.equals("com.android.settings")) continue;
            ComponentName cn = new ComponentName(p, ri.activityInfo.name);
            if (p.equals(VENDOR_LAUNCHER)) { pick = cn; break; }
            if (pick == null) pick = cn;
        }
        if (pick == null) return false;
        try {
            c.startActivity(new Intent(home).setComponent(pick).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Tiếng báo: tạm dừng = hai tiếng đi xuống, bật lại = hai tiếng đi lên. */
    private static void cue(final boolean up) {
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85);
            tg.startTone(up ? ToneGenerator.TONE_PROP_ACK : ToneGenerator.TONE_PROP_NACK, 400);
            new Handler(Looper.getMainLooper()).postDelayed(tg::release, 800);
        } catch (RuntimeException ignored) { }
    }
}
