// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;

/**
 * Xoay núm điều hoà khi xem riutube không bật bảng điều hoà của hãng (30/11, chủ xe: "phần điều hoà vẫn bật menu điều khiển gốc
 * khi xem youtube").
 *
 * Đo trên xe 30/11 11:18: CAN 0x513 mang cờ displaypop=1 → launcher GỐC của hãng (com.qinggan.app.launcher, vẫn chạy ngầm) gọi
 * startActivity(com.qinggan.app.vehicle/.MainActivity) — nhật ký "start app by air". Mã của nó (MainActivity$45.onAirConditionChanged)
 * chỉ bỏ qua khi đang ở chính app Vehicle, app điện thoại, app phản chiếu (qingcastdisplay) hoặc cờ isFirstIn — cờ này còn dùng
 * cho phím vô lăng / chuyển nguồn nên KHÔNG đụng; cũng không sửa /system. Nên Car Home làm phía sau: riutube đang ở trước mà app
 * Vehicle bật lên → đưa ngay riutube trở lại (moveTaskToFront). Số nhiệt độ / gió vẫn đổi trên cột trái riutube.
 */
final class AirBounce {
    private static final String TAG = "CarHomeAirBounce";
    static final String VEHICLE = "com.qinggan.app.vehicle";
    static final String YT = "vn.carhome.youtube";
    private static long lastBounce;
    private static volatile long watchAt = -1;

    /** Gọi mỗi lượt quét cửa sổ: nhớ lúc cuối thấy riutube đang xem (Car Home tạm dừng có thể tắt cờ toàn màn trước khi kịp xét). */
    static void note(Context c, String fg) {
        if (c.getPackageName().equals(fg) && YtPanel.watching()) watchAt = SystemClock.uptimeMillis();
    }
    /** YtPanel gọi đều đặn (sendCar, ~0,8 s) khi riutube đang xem. */
    static void mark() { watchAt = SystemClock.uptimeMillis(); }

    /** Đang xem riutube (hoặc vừa xem trong 3 giây): AirGuard đọc từ luồng binder — chỉ đọc cờ, không gọi hệ thống. */
    static boolean watchingNow() {
        return YtPanel.watching() || watchAt >= 0 && SystemClock.uptimeMillis() - watchAt < 3000;
    }

    private AirBounce() {}

    /** Gọi khi app trước mặt đổi (BackGestureService.winScan): prev → now. */
    static void onForeground(Context c, String prev, String now) {
        // riutube vẽ trong Car Home (Presentation) → app "trước mặt" lúc xem là chính Car Home
        if (!VEHICLE.equals(now) || !(YT.equals(prev) || c.getPackageName().equals(prev) && (YtPanel.watching() || watchAt >= 0 && SystemClock.uptimeMillis() - watchAt < 3000))) return;
        if (!Features.on(c, Features.AIR_NO_POPUP)) return;
        // AirGuard đang chặn từ gốc: bảng hãng không tự bật được nữa → app Vehicle lên trước = chủ xe TỰ mở (danh sách app):
        // để yên, không giật về riutube (tránh vòng: mở → bị đưa lại → mở lại)
        if (AirGuard.active) return;
        long t = SystemClock.uptimeMillis();
        if (t - lastBounce < 1500) return; // chủ xe tự mở lại bảng ngay sau đó → để yên
        lastBounce = t;
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            @SuppressWarnings("deprecation") List<ActivityManager.RunningTaskInfo> ts = am.getRunningTasks(6);
            for (ActivityManager.RunningTaskInfo ti : ts) {
                String p = ti.topActivity != null ? ti.topActivity.getPackageName() : null;
                if (prev.equals(p)) {
                    am.moveTaskToFront(ti.id, 0);
                    Log.i(TAG, "bảng điều hoà của hãng bật khi đang xem riutube → đưa riutube trở lại");
                    return;
                }
            }
            if (c.getPackageName().equals(prev)) { // Car Home là màn hình chính: mở lại chính nó
                c.startActivity(new android.content.Intent(c, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                Log.i(TAG, "bảng điều hoà của hãng bật khi đang xem riutube → mở lại Car Home");
                return;
            }
            Log.i(TAG, "không thấy cửa sổ riutube để đưa lại");
        } catch (RuntimeException e) { Log.w(TAG, "đưa riutube lại lỗi: " + e); }
    }
}
