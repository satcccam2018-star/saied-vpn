// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chỉ dẫn rẽ của DiPlay (CarPlay không dây, app ngoài) lên ĐỒNG HỒ taplo — cách A, chủ xe chọn 27/11.
 *
 * DiPlay nhận chỉ dẫn rẽ của iPhone (iAP2 RouteGuidanceUpdate) và tự ghi vào nhật ký Android, thẻ "DiPlay-BYD-HUD":
 *   route frame=0x5201 change=GUIDANCE guidance=BydHudGuidance(distanceMeters=6, maneuver=11, gaode=11, road=, arrivalEpochSeconds=…)
 *   route frame=0x5201 change=CLEAR guidance=null        (hết dẫn đường)
 * Car Home (có quyền đọc nhật ký nhờ khoá platform) nghe đúng thẻ đó, đổi mã mũi tên AMap ("gaode") sang mã của ClusterNav rồi
 * đưa lên đồng hồ (đường đã chạy thật 24/11). Không sửa DiPlay, không đụng hệ thống. Bản đồ của Car Home đang dẫn thì nhường.
 *
 * Nhật ký là chữ DiPlay tự in — bản DiPlay mới có thể đổi cách in; khi đó không đọc ra thì chỉ là không có mũi tên, không lỗi gì.
 * Lệnh đọc nhật ký chết (hiếm) thì mở lại sau 10 → 20 → … tối đa 5 phút (không lặp dồn dập).
 */
final class DiPlayNav {
    private static final String TAG = "CarHomeDiPlayNav";
    private static final long STALE_MS = 20_000; // DiPlay gửi ~5 giây / lần khi đang dẫn đường
    private static final Pattern P = Pattern.compile(
            "BydHudGuidance\\(distanceMeters=(-?\\d+), maneuver=(-?\\d+), gaode=(-?\\d+), road=(.*?), arrivalEpochSeconds=(-?\\d+)\\)");
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile boolean running;
    private static volatile Process proc;
    private static boolean showing;
    private static long retryMs = 10_000;

    private DiPlayNav() {}

    private static final Runnable stale = () -> {
        if (showing && !NavGuide.active()) { Log.i(TAG, "DiPlay thôi gửi chỉ dẫn → xoá trên đồng hồ"); ClusterNav.end(false); }
        showing = false;
    };

    /** Bắt đầu nghe (gọi khi dịch vụ Car Home chạy; gọi lại nhiều lần không sao). */
    static synchronized void start() {
        if (running || BuildConfig.LITE) return;
        running = true;
        Thread t = new Thread(DiPlayNav::loop, "CarHomeDiPlayNav");
        t.setDaemon(true);
        t.start();
    }

    static synchronized void stop() {
        running = false;
        Process p = proc;
        if (p != null) p.destroy();
    }

    private static void loop() {
        while (running) {
            long began = SystemClock.uptimeMillis();
            try {
                // chỉ thẻ của DiPlay, từ bây giờ trở đi (-T 1): rất nhẹ, tiến trình logcat ngủ chờ dòng mới
                proc = new ProcessBuilder("logcat", "-v", "brief", "-T", "1", "-s", "DiPlay-BYD-HUD:V").redirectErrorStream(true).start();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"))) {
                    String line;
                    while (running && (line = r.readLine()) != null) handle(line);
                }
            } catch (Exception e) {
                Log.w(TAG, "đọc nhật ký DiPlay lỗi: " + e);
            } finally {
                Process p = proc;
                proc = null;
                if (p != null) p.destroy();
            }
            if (!running) break;
            if (SystemClock.uptimeMillis() - began > 60_000) retryMs = 10_000; // chạy ổn lâu rồi mới chết: mở lại nhanh
            Log.i(TAG, "mở lại đọc nhật ký DiPlay sau " + retryMs / 1000 + " giây");
            SystemClock.sleep(retryMs);
            retryMs = Math.min(300_000, retryMs * 2);
        }
    }

    private static void handle(String line) {
        if (line.contains("change=CLEAR")) { main.post(DiPlayNav::clear); return; }
        if (!line.contains("change=GUIDANCE")) return;
        Matcher m = P.matcher(line);
        if (!m.find()) return;
        final int dist = parse(m.group(1)), gaode = parse(m.group(3));
        final String road = m.group(4).trim();
        final long arrive = parseL(m.group(5));
        main.post(() -> show(dist, gaode, road, arrive));
    }

    private static void show(int dist, int gaode, String road, long arrive) {
        if (NavGuide.active()) return; // bản đồ của Car Home đang dẫn: không ghi đè
        int remainSec = arrive > 0 ? (int) Math.max(0, arrive - System.currentTimeMillis() / 1000) : -1;
        Log.i(TAG, "DiPlay chỉ dẫn: mã AMap " + gaode + ", còn " + dist + " m, đường \"" + road + "\", tới nơi sau " + remainSec + " s");
        main.removeCallbacks(stale);
        showing = true;
        ClusterNav.guide(ClusterNav.GS_GUIDING, sign(gaode), Math.max(0, dist), 0, remainSec, "", road, "");
        main.postDelayed(stale, STALE_MS);
    }

    private static void clear() {
        main.removeCallbacks(stale);
        if (showing && !NavGuide.active()) { Log.i(TAG, "DiPlay hết dẫn đường → xoá trên đồng hồ"); ClusterNav.end(false); }
        showing = false;
    }

    /** Mã mũi tên chuẩn AMap (Gaode) → mã kiểu GraphHopper mà ClusterNav dùng. */
    static int sign(int g) {
        switch (g) {
            case 2: return -2;            // rẽ trái
            case 3: return 2;             // rẽ phải
            case 4: return -1;            // chếch trái (trái phía trước)
            case 5: return 1;             // chếch phải
            case 6: return -3;            // ngoặt gấp trái (trái phía sau)
            case 7: return 3;             // ngoặt gấp phải
            case 8: case 19: return -8;   // quay đầu
            case 11: case 17: return 6;   // vào vòng xuyến
            case 12: case 18: return -6;  // ra vòng xuyến
            case 15: return 4;            // tới đích
            case 10: return 5;            // điểm dừng giữa đường
            default: return 0;            // đi thẳng (9), qua hầm / trạm / dịch vụ…
        }
    }

    private static int parse(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return -1; } }
    private static long parseL(String s) { try { return Long.parseLong(s); } catch (Exception e) { return -1; } }
}
