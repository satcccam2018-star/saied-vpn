// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

/**
 * Chặn bảng điều hoà của hãng TRƯỚC khi nó hiện, lúc đang xem riutube (30/11, chủ xe: AirBounce để bảng hiện ra rồi mới tự đóng
 * → "nhìn rất khó chịu").
 *
 * Launcher gốc của hãng mở bảng bằng startActivity(Intent không action, chỉ có component com.qinggan.app.vehicle/.MainActivity
 * + extra "type") — xem AirBounce. Android cho MỘT app ký khoá hệ thống đăng ký "bộ duyệt mở màn hình" (IActivityController,
 * cách công cụ monkey của Android dùng; quyền SET_ACTIVITY_WATCHER): mỗi lần có màn hình sắp mở, hệ thống hỏi trước — trả
 * "không" thì màn hình đó không mở, bên gọi không bị lỗi. Car Home chỉ trả "không" cho đúng bảng điều hoà khi riutube đang
 * xem; mọi thứ khác cho qua như bình thường. Chỉ có hiệu lực khi Car Home chạy (Car Home tắt thì hệ thống tự bỏ), không sửa
 * /system, không đổi cài đặt xe. Mở app Vehicle từ danh sách app (có action MAIN) vẫn được.
 *
 * LƯU Ý: hệ thống gọi hàm duyệt trong lúc đang giữ khoá của trình quản lý màn hình → ở đây tuyệt đối không gọi ngược vào
 * ActivityManager, chỉ xét cờ trong bộ nhớ rồi trả lời ngay.
 */
final class AirGuard extends Binder {
    private static final String TAG = "CarHomeAirGuard";
    private static final String DESC = "android.app.IActivityController";
    // Thứ tự hàm trong IActivityController.aidl (Android 8.1)
    private static final int TX_STARTING = 1, TX_RESUMING = 2, TX_CRASHED = 3, TX_EARLY_ANR = 4, TX_ANR = 5, TX_SYS_HANG = 6;
    private static final ComponentName PANEL = new ComponentName(AirBounce.VEHICLE, AirBounce.VEHICLE + ".MainActivity");

    private static AirGuard current;
    static volatile boolean active;
    private static volatile long lastBlock;

    private AirGuard() { attachInterface(null, DESC); }

    /** Đăng ký (BackGestureService.onServiceConnected). Không được thì AirBounce vẫn làm cách cũ. */
    static synchronized void install() {
        if (active) return;
        try {
            AirGuard g = new AirGuard();
            Class<?> ic = Class.forName(DESC);
            Object ctrl = Class.forName(DESC + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, g);
            Object am = android.app.ActivityManager.class.getMethod("getService").invoke(null);
            am.getClass().getMethod("setActivityController", ic, boolean.class).invoke(am, ctrl, false);
            current = g;
            active = true;
            Log.i(TAG, "đã đăng ký: chặn bảng điều hoà của hãng (bật mục Bảng điều hoà Car Home)");
        } catch (Throwable e) {
            Log.w(TAG, "không đăng ký được (dùng cách cũ: hiện rồi đưa riutube lại): " + e);
        }
    }

    /** Gỡ (dịch vụ tắt). */
    static synchronized void uninstall() {
        if (!active) return;
        active = false;
        current = null;
        try {
            Class<?> ic = Class.forName(DESC);
            Object am = android.app.ActivityManager.class.getMethod("getService").invoke(null);
            am.getClass().getMethod("setActivityController", ic, boolean.class).invoke(am, null, false);
        } catch (Throwable e) { Log.w(TAG, "gỡ lỗi: " + e); }
    }

    /** true = cho mở. */
    private static boolean allow(Intent it) {
        if (it == null || !PANEL.equals(it.getComponent())) return true;
        if (it.getAction() != null || it.getCategories() != null) return true; // chủ xe tự mở app Vehicle → cho
        // 30/11 (chủ xe chọn mẫu 3E): có bảng Car Home (AirHud) thay thì chặn MỌI LÚC (cả CarPlay toàn màn hình); không có thì
        // chỉ chặn lúc đang xem riutube như trước
        if (!Features.on(Features.AIR_NO_POPUP) || !(AirHud.active || AirBounce.watchingNow())) return true;
        lastBlock = SystemClock.uptimeMillis();
        AirHud.armed(); // người vừa xoay núm: bảng Car Home đọc số ngay
        return false;
    }

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws android.os.RemoteException {
        switch (code) {
            case TX_STARTING: {
                data.enforceInterface(DESC);
                Intent it = data.readInt() != 0 ? Intent.CREATOR.createFromParcel(data) : null;
                data.readString(); // gói
                boolean ok = true;
                try { ok = allow(it); } catch (Throwable ignored) { } // lỗi gì cũng cho qua, không bao giờ chặn nhầm
                reply.writeNoException();
                reply.writeInt(ok ? 1 : 0);
                if (!ok) Log.i(TAG, "chặn bảng điều hoà của hãng");
                return true;
            }
            case TX_RESUMING:
            case TX_CRASHED: // true = xử lý app lỗi như bình thường
                data.enforceInterface(DESC);
                reply.writeNoException();
                reply.writeInt(1);
                return true;
            case TX_EARLY_ANR:
            case TX_ANR: // 0 = như bình thường
                data.enforceInterface(DESC);
                reply.writeNoException();
                reply.writeInt(0);
                return true;
            case TX_SYS_HANG: // -1 = để hệ thống tự xử như bình thường
                data.enforceInterface(DESC);
                reply.writeNoException();
                reply.writeInt(-1);
                return true;
            default:
                return super.onTransact(code, data, reply, flags);
        }
    }
}
