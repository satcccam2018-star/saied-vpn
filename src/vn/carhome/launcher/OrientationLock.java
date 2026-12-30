// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Giữ màn hình xe luôn nằm NGANG (2026-11-28, chủ xe yêu cầu): app nào đòi xoay dọc (vd. quảng cáo toàn màn hình của WYN ép
 * chiều dọc → cả màn hình xe xoay 90°, nút đóng nhỏ xíu nằm lệch góc) cũng không xoay được màn hình.
 *
 * Cách làm: một lớp phủ 1x1 điểm ảnh, trong suốt, không nhận chạm, của dịch vụ Trợ năng, khai hướng LANDSCAPE. Android lấy
 * hướng của cửa sổ nằm trên app trước → màn hình giữ ngang. Không đổi cài đặt nào của xe; gỡ lớp phủ là trả về như cũ.
 * App dọc sẽ được Android vẽ trong khung ngang (có thể bị co / viền đen) — đúng chiều nhìn, không còn nằm nghiêng.
 */
final class OrientationLock {
    private static final String TAG = "CarHomeNgang";
    private final Context c;
    private View v;

    private OrientationLock(Context c) { this.c = c; }

    static OrientationLock show(Context c) {
        OrientationLock o = new OrientationLock(c);
        View v = new View(c);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        lp.setTitle("CarHomeNgang");
        try {
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
            o.v = v;
            Log.i(TAG, "giữ màn hình ngang: BẬT");
        } catch (RuntimeException e) {
            Log.w(TAG, "không đặt được lớp giữ màn hình ngang: " + e);
        }
        return o;
    }

    void remove() {
        if (v == null) return;
        try { ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(v); } catch (RuntimeException ignored) { }
        v = null;
        Log.i(TAG, "giữ màn hình ngang: TẮT");
    }
}
