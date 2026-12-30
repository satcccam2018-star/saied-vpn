// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Cuộc gọi chỉ phát ở loa ghế lái (29/11, chủ xe: "khi có cuộc gọi âm thanh chỉ phát loa chỗ người lái và định hướng
 * âm thanh vào tai người lái").
 *
 * Xe không có lệnh âm lượng từng loa; chip âm thanh chỉ có 4 nút: cân bằng trái / phải và trước / sau (libqg_hal:
 * Asp_Balance_Left/Right_Volume, Asp_Fader_Front/Rear_Volume). Dịch vụ hãng "qg.audio_policy" cho đặt cả hai bằng
 * setBalanceFaderLevel(cân bằng, trước-sau) (lệnh 0x1e), đọc bằng getBalanceFaderLevel (0x20, trả int[2]) và
 * getMaxBalanceFaderLevel (0x1f). Theo màn cân bằng của Cài đặt gốc (DragView: stepLeft = x − 1, stepFront = y − 1):
 * cân bằng 0 = hết sang TRÁI, trước-sau 0 = hết lên TRƯỚC → (0, 0) = chỉ loa trước trái (cửa lái + treble trái).
 *
 * Bắt đầu gọi: nhớ mức cũ (lưu cả vào prefs, Car Home có chết giữa cuộc gọi thì lần chạy sau tự trả lại) rồi dồn tiếng về
 * ghế lái. Hết cuộc gọi: trả đúng mức cũ. Lỗi / máy không có dịch vụ: bỏ qua, không đụng gì.
 */
final class CallDriverAudio {
    private static final String TAG = "CarHomeCallAudio";
    private static final String SERVICE = "qg.audio_policy";
    private static final String DESC = "com.qinggan.audiopolicy.IAudioPolicyService";
    private static final int TX_SET_BF = 0x1e, TX_GET_MAX_BF = 0x1f, TX_GET_BF = 0x20;
    private static final String PREF_SAVED = "call_bf_saved"; // "cân bằng,trước-sau" lúc trước cuộc gọi

    private static HandlerThread thread;
    private static Handler h;
    private static boolean active;

    private static synchronized Handler handler() {
        if (h == null) {
            thread = new HandlerThread("CarHomeCallAudio");
            thread.start();
            h = new Handler(thread.getLooper());
        }
        return h;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    /** Car Home vừa chạy: còn mức cũ chưa trả (chết giữa cuộc gọi) và không đang gọi → trả lại. */
    static void recover(Context c) {
        final Context app = c.getApplicationContext();
        handler().post(() -> {
            if (active || CallWatchdog.inCall) return;
            String s = prefs(app).getString(PREF_SAVED, null);
            if (s == null) return;
            Log.i(TAG, "trả lại cân bằng còn sót: " + s);
            restore(app);
        });
    }

    /** Cuộc gọi Bluetooth bắt đầu (đổ chuông / nghe) hoặc kết thúc. */
    static void onCall(Context c, boolean on) {
        final Context app = c.getApplicationContext();
        handler().post(() -> {
            if (on) {
                if (active || !Features.on(app, Features.CALL_DRIVER)) return;
                int[] cur = get();
                if (cur == null) { Log.w(TAG, "không đọc được cân bằng hiện tại → không đổi gì"); return; }
                if (prefs(app).getString(PREF_SAVED, null) == null) // chưa có (lần trước đã trả xong): nhớ mức người dùng đang để
                    prefs(app).edit().putString(PREF_SAVED, cur[0] + "," + cur[1]).commit();
                active = true;
                int r = set(0, 0);
                Log.i(TAG, "cuộc gọi: dồn tiếng về ghế lái (cũ " + cur[0] + "," + cur[1] + ", tối đa " + max() + ") → " + r);
            } else {
                if (!active && prefs(app).getString(PREF_SAVED, null) == null) return;
                active = false;
                restore(app);
            }
        });
    }

    private static void restore(Context app) {
        String s = prefs(app).getString(PREF_SAVED, null);
        if (s == null) return;
        try {
            String[] a = s.split(",");
            int r = set(Integer.parseInt(a[0]), Integer.parseInt(a[1]));
            Log.i(TAG, "hết cuộc gọi: trả cân bằng về " + s + " → " + r);
            if (r >= 0) prefs(app).edit().remove(PREF_SAVED).commit();
        } catch (RuntimeException e) {
            Log.w(TAG, "trả cân bằng lỗi: " + e);
            prefs(app).edit().remove(PREF_SAVED).commit();
        }
    }

    // ---------- gọi dịch vụ âm thanh của hãng ----------
    private static IBinder service() {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
        } catch (Exception e) { return null; }
    }

    private static int[] get() {
        IBinder s = service();
        if (s == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_GET_BF, d, r, 0);
            r.readException();
            int[] a = r.createIntArray();
            return a != null && a.length >= 2 ? a : null;
        } catch (Exception e) {
            Log.w(TAG, "đọc cân bằng lỗi: " + e);
            return null;
        } finally { d.recycle(); r.recycle(); }
    }

    private static int max() {
        IBinder s = service();
        if (s == null) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_GET_MAX_BF, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Exception e) { return -1; } finally { d.recycle(); r.recycle(); }
    }

    private static int set(int balance, int fader) {
        IBinder s = service();
        if (s == null) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            d.writeInt(balance);
            d.writeInt(fader);
            s.transact(TX_SET_BF, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Exception e) {
            Log.w(TAG, "đặt cân bằng lỗi: " + e);
            return -1;
        } finally { d.recycle(); r.recycle(); }
    }
}
