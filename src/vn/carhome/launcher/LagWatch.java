// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * Đo độ trễ chạm (30/11, chủ xe: "chạm vào mục mất 1 lúc mới có hiệu ứng"). Chỉ bật bằng lệnh thử
 * `am broadcast -a vn.carhome.launcher.MINAI --es state lagwatch [--ei min N]` (mặc định 5 phút, tự tắt), ghi ra thẻ CarHomeLag:
 *  - việc nào trên luồng chính (luồng nhận chạm + vẽ) chạy từ 30 ms trở lên, kèm tên việc;
 *  - từ lúc đặt ngón tay đến lúc khung có hiệu ứng lún được vẽ (màn hình chính).
 * Tắt thì không tốn gì.
 */
final class LagWatch {
    private static final String TAG = "CarHomeLag";
    static volatile boolean on;
    private static long msgStart;
    private static String msgName;
    private static long downAt = -1;
    private static final Runnable off = LagWatch::stop;

    static void start(int minutes) {
        Handler h = new Handler(Looper.getMainLooper());
        h.removeCallbacks(off);
        h.post(() -> {
            on = true;
            Looper.getMainLooper().setMessageLogging(s -> {
                if (s.startsWith(">")) { msgStart = SystemClock.uptimeMillis(); msgName = s; }
                else if (msgStart > 0) {
                    long ms = SystemClock.uptimeMillis() - msgStart;
                    if (ms >= 30) Log.w(TAG, "luồng chính bận " + ms + " ms: " + shorten(msgName));
                    msgStart = 0;
                }
            });
            Log.i(TAG, "bắt đầu đo trễ " + minutes + " phút");
        });
        h.postDelayed(off, Math.max(1, minutes) * 60_000L);
    }

    static void stop() {
        on = false;
        Looper.getMainLooper().setMessageLogging(null);
        Log.i(TAG, "thôi đo trễ");
    }

    /** HomeView: ngón tay vừa đặt xuống (giờ của sự kiện chạm). */
    static void down(long eventTime) { if (on) downAt = eventTime; }

    /** HomeView vừa vẽ một khung: nếu đang chờ sau chạm thì ghi thời gian chạm → khung. */
    static void drawn() {
        if (!on || downAt < 0) return;
        long ms = SystemClock.uptimeMillis() - downAt;
        downAt = -1;
        Log.i(TAG, "chạm → khung đầu: " + ms + " ms");
    }

    private static String shorten(String s) {
        if (s == null) return "?";
        int i = s.indexOf('}');
        return s.length() > 160 ? s.substring(0, 160) : i > 0 && i < s.length() - 1 ? s.substring(i + 1).trim() : s;
    }

    private LagWatch() {}
}
