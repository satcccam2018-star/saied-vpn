// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

/**
 * Tự đóng KÍNH LÁI (2026-11-24). Chủ xe chọn trước "khi khoá xe", thử thật thì: khoá từ NGOÀI (đã mở cửa lái xuống xe) kính
 * KHÔNG lên — mở cửa lái sau khi tắt máy là xe ngắt điện kính; khoá bằng nút TRONG xe (cửa chưa mở) thì kính lên.
 * ⇒ chủ xe chốt: ĐÓNG KHI TẮT MÁY — tắt máy mà kính lái đang mở (đọc lúc máy còn nổ, lúc đó số liệu đúng): đọc "Kính lái
 * đang mở, đóng sau 3 giây" rồi đóng; mở cửa lái trong lúc chờ thì huỷ. Vẫn giữ: khoá (nút trong xe) khi máy tắt → đóng.
 * Ghi chú các lần thử:
 *  - Tắt máy thì máy giải trí còn thức ~2 phút rồi ngủ (không thức lại khi khoá) → chỉ chạy được khi khoá trong 2 phút đó.
 *  - Tín hiệu khoá tới ngay (lệnh 2 DoorStatus, fLDoorLock: 1 = chưa khoá → 0 = đã khoá; chủ xe xác nhận "khoá rồi mở khoá").
 *  - Sau khi tắt máy, lệnh 44 báo kính SAI (luôn "mở 100%") → không biết kính có mở không ⇒ khi khoá thì LUÔN gửi 1 lệnh đóng
 *    (kính đã đóng thì không động). Đã thử: máy tắt, gửi `55 [1, 30, 203] 0` → kính lái lên hết.
 *  - Ba kính còn lại máy giải trí không điều khiển được (đã thử 2026-11-23) — cục OBD của chủ xe lo.
 *
 * An toàn: chỉ khi máy không nổ (ACC ≠ 2), xe ở số P (hoặc không đọc được số khi đã tắt máy) và tốc độ 0 / không đọc được;
 * mỗi lần khoá chỉ gửi 1 lệnh. Tắt trong prefs "carhome" / "auto_close_window" (mặc định bật).
 * Đọc mỗi giây trên luồng phụ (3 lệnh đọc nhẹ). Không đụng /system.
 */
final class AutoWindow {
    private static final String TAG = "CarHomeWindow";
    private static final String DESC = "com.qinggan.canbus.ICanBusService";
    private static final int TX_DOOR = 2, TX_WINDOW = 44, TX_SET_STATE = 55, TX_ACC = 63;
    private static final long CLOSE_DELAY_MS = 4000; // đủ để đọc xong câu báo (giọng đọc lấy từ máy chủ ~1–2 giây)
    private static final int ACC_RUN = 2;
    // VehicleState DRIVER_WINDOW_CONTROL: thứ tự 30, giá trị 203; tham số 0 = đóng
    private static final int VS_DRIVER_WINDOW_ORDINAL = 30, VS_DRIVER_WINDOW_VALUE = 203, WINDOW_CLOSE = 0;

    private final Context ctx;
    private final HandlerThread thread = new HandlerThread("CarHomeWindow");
    private final Handler work;
    private boolean stopped;
    private int lastLock = -1;      // fLDoorLock lần đọc trước (-1 = chưa biết)
    private long lastSentAt;
    private int lastAcc = -1;
    private boolean driverOpen;     // kính lái đang mở (đọc khi máy nổ)
    private long openReadAt, windowReadAt;
    private long closeAt;           // > 0: hẹn đóng kính lúc này (sau khi tắt máy)

    AutoWindow(Context c) {
        ctx = c.getApplicationContext();
        thread.start();
        work = new Handler(thread.getLooper());
        work.post(tick);
    }

    void destroy() {
        stopped = true;
        work.removeCallbacksAndMessages(null);
        thread.quitSafely();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            try { step(); } catch (RuntimeException e) { Log.w(TAG, "lỗi: " + e); }
            work.postDelayed(this, 1000);
        }
    };

    private void step() {
        IBinder s = service();
        if (s == null) return; // máy ảo: không có dịch vụ
        long now = SystemClock.uptimeMillis();
        int accNow = acc(s);
        int[] door = doors(s); // {fLDoor, fLDoorLock} hoặc null
        // 1) Máy nổ: nhớ kính lái có mở không (mỗi 2 giây)
        if (accNow == ACC_RUN) {
            closeAt = 0;
            if (now - windowReadAt >= 2000) {
                windowReadAt = now;
                int w = driverWindow(s);
                if (w >= 0) { driverOpen = w == 1; openReadAt = now; }
            }
        } else if (lastAcc == ACC_RUN && accNow >= 0) {
            // 2) Vừa tắt máy: kính lái đang mở (số đọc ≤ 5 giây trước) → báo rồi hẹn đóng
            if (driverOpen && now - openReadAt <= 5000 && enabled()) {
                closeAt = now + CLOSE_DELAY_MS;
                Log.i(TAG, "tắt máy, kính lái đang mở → đóng sau " + CLOSE_DELAY_MS / 1000 + " giây");
                BackGestureService b = BackGestureService.instance();
                if (b != null) b.sayShort("شیشه راننده باز است، تا ۳ ثانیه دیگر بسته می‌شود");
            }
        }
        if (accNow >= 0) lastAcc = accNow;
        if (closeAt > 0) {
            if (door != null && door[0] != 0) { closeAt = 0; Log.i(TAG, "cửa lái mở: huỷ đóng kính"); }
            else if (now >= closeAt) { closeAt = 0; driverOpen = false; send(s, "tắt máy"); }
        }
        // 3) Khoá (nút trong xe, cửa chưa mở) khi máy tắt → đóng
        if (door == null) return;
        int lock = door[1];
        int prev = lastLock;
        lastLock = lock;
        if (!(prev == 1 && lock == 0)) return;              // chỉ khi vừa chuyển chưa khoá → đã khoá
        int acc = accNow;
        if (acc == ACC_RUN) { Log.i(TAG, "khoá khi máy đang nổ: không đóng kính"); return; }
        if (!enabled()) return;
        send(s, "xe vừa khoá (máy tắt, ACC " + acc + ")");
    }

    private boolean enabled() {
        return ctx.getSharedPreferences("carhome", Context.MODE_PRIVATE).getBoolean("auto_close_window", true);
    }

    /** Gửi 1 lệnh đóng kính lái nếu xe đứng yên ở số P (tối đa 1 lần / 10 giây). */
    private void send(IBinder s, String why) {
        int gear = CarInfo.gear(), v = CarInfo.speedKmh();
        if (gear != CarInfo.UNKNOWN && gear != CarInfo.GEAR_P) { Log.i(TAG, why + ": không ở số P, không đóng kính"); return; }
        if (v != CarInfo.UNKNOWN && v > 0 && v < 250) { Log.i(TAG, why + ": xe đang chạy, không đóng kính"); return; }
        long now = SystemClock.uptimeMillis();
        if (now - lastSentAt < 10_000) return;
        lastSentAt = now;
        boolean ok = closeDriverWindow(s);
        Log.i(TAG, why + " → đóng kính lái: " + (ok ? "đã gửi" : "lỗi"));
    }

    private static IBinder service() {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "qg.canbus");
        } catch (Exception e) { return null; }
    }

    /** ACC: 0 tắt hẳn · 1 · 2 nổ máy · 3 đang đề; -1 nếu lỗi. */
    private static int acc(IBinder s) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_ACC, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Exception e) { return -1; } finally { d.recycle(); r.recycle(); }
    }

    /**
     * Kính lái (WindowStatus, lệnh 44) khi MÁY NỔ: 1 mở, 0 đóng; -1 nếu lỗi. Mở một phần: ô fLWindow = 1 hoặc vị trí > 0.
     * (Tắt máy thì số này sai — luôn "mở 100%" — nên chỉ gọi khi máy nổ.)
     */
    private static int driverWindow(IBinder s) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_WINDOW, d, r, 0);
            r.readException();
            if (r.readInt() == 0) return -1;
            int fl = r.readInt();                 // fLWindow
            for (int i = 0; i < 8; i++) r.readInt(); // fR, rL, rR, sunroof, roll, …
            float pos = r.readFloat();            // vị trí kính lái (%) — 100 = mở hết (đọc trên xe)
            return fl != 0 || pos > 1f ? 1 : 0;
        } catch (Exception e) { return -1; } finally { d.recycle(); r.recycle(); }
    }

    /** {fLDoor (1 mở), fLDoorLock (1 chưa khoá, 0 đã khoá)}; null nếu lỗi. */
    private static int[] doors(IBinder s) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_DOOR, d, r, 0);
            r.readException();
            if (r.readInt() == 0) return null;
            r.readInt();                          // bonnetDoor
            int door = r.readInt();               // fLDoor
            int lock = r.readInt();               // fLDoorLock
            return new int[]{door, lock};
        } catch (Exception e) { return null; } finally { d.recycle(); r.recycle(); }
    }

    /** Khoá cửa lái (DoorStatus.fLDoorLock): 1 chưa khoá, 0 đã khoá; -1 nếu lỗi. */
    private static int driverLock(IBinder s) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            s.transact(TX_DOOR, d, r, 0);
            r.readException();
            if (r.readInt() == 0) return -1; // null
            r.readInt();                      // bonnetDoor
            r.readInt();                      // fLDoor
            return r.readInt();               // fLDoorLock
        } catch (Exception e) { return -1; } finally { d.recycle(); r.recycle(); }
    }

    /** setVehicleState(DRIVER_WINDOW_CONTROL, 0): [khác null, thứ tự, giá trị] + tham số. */
    private static boolean closeDriverWindow(IBinder s) {
        if (AdayoCanbus.closeDriverWindow()) return true;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            d.writeInt(1);
            d.writeInt(VS_DRIVER_WINDOW_ORDINAL);
            d.writeInt(VS_DRIVER_WINDOW_VALUE);
            d.writeInt(WINDOW_CLOSE);
            s.transact(TX_SET_STATE, d, r, 0);
            r.readException();
            return true;
        } catch (Exception e) { return false; } finally { d.recycle(); r.recycle(); }
    }
}
