// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Tự bật lại dịch vụ Trợ năng của Car Home (BackGestureService: vuốt về, phím vô lăng, MinAI, đồng hồ taplo…) — 27/11, chủ xe duyệt.
 *
 * Android tắt hẳn Trợ năng của một app khi app đó bị BUỘC DỪNG (xoá khỏi ENABLED_ACCESSIBILITY_SERVICES) → trước đây phải vào Cài đặt
 * bật tay. Giờ mỗi lần màn hình chính Car Home hiện, thiếu thì ghi lại (cần WRITE_SECURE_SETTINGS — Car Home ký khoá platform nên có).
 * KHÔNG bật khi Car Home đang tạm dừng (bấm phím giọng nói 5 lần). Chống vòng lặp: dịch vụ chết ngay sau khi bật (sập liên tục) thì
 * tối đa 3 lần trong 10 phút, sau đó thôi cho tới lần khởi động máy sau.
 */
final class A11y {
    private static final String TAG = "CarHomeA11y";
    private static final long WINDOW_MS = 10 * 60_000;
    private static final int MAX_TRIES = 3;

    private A11y() {}

    static void ensure(Context c) {
        try {
            if (CarHomePause.isPaused(c)) return;
            ContentResolver cr = c.getContentResolver();
            String me = new ComponentName(c, BackGestureService.class).flattenToString();
            String cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            boolean listed = false;
            if (cur != null) for (String s : cur.split(":")) if (me.equalsIgnoreCase(s.trim())) listed = true;
            boolean on = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1;
            if (listed && on) return;
            if (c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Trợ năng Car Home đang tắt, nhưng không có quyền WRITE_SECURE_SETTINGS để bật lại");
                return;
            }
            SharedPreferences p = c.getSharedPreferences("carhome", Context.MODE_PRIVATE);
            long now = android.os.SystemClock.elapsedRealtime(), first = p.getLong("a11y_first", -1);
            int n = p.getInt("a11y_tries", 0);
            if (first < 0 || now < first || now - first > WINDOW_MS) { first = now; n = 0; } // now < first: máy vừa khởi động lại
            if (n >= MAX_TRIES) { Log.w(TAG, "đã bật lại " + n + " lần trong 10 phút mà vẫn tắt → thôi (tránh vòng lặp)"); return; }
            p.edit().putLong("a11y_first", first).putInt("a11y_tries", n + 1).apply();
            if (!listed) Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    cur == null || cur.trim().isEmpty() ? me : cur + ":" + me);
            if (!on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            Log.i(TAG, "Trợ năng Car Home bị tắt (buộc dừng?) → đã bật lại (lần " + (n + 1) + ")");
        } catch (Throwable e) {
            Log.w(TAG, "không bật lại được Trợ năng: " + e);
        }
    }
}
