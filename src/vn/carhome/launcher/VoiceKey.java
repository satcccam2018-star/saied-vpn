// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.KeyEvent;

/**
 * NGHE phím giọng nói trên vô lăng qua dịch vụ phím của hãng ("qg.key_manager", com.qinggan.keymanager.service),
 * giống các app của hãng (Radio, launcher...).
 *
 * CHẶN phím giọng nói (2026-11-22, người dùng yêu cầu): khi nhận phím 130 mà chưa chiếu điện thoại, launcher gốc của
 * hãng (SrcSwitchService) hiện thông báo "Voice function is not supported". Dịch vụ phím gửi phím cho danh sách CHẶN
 * trước (registerInterceptListener, lệnh 3), sắp theo mức ưu tiên giảm dần; ai trả true thì phím dừng ở đó. Các app
 * của hãng (nguồn điện, điện thoại BT, launcher, nhạc, âm thanh) đều dùng mức 50 → Car Home đăng ký 51 để đứng trước.
 * Chỉ giữ phím giọng nói và chỉ khi màn hình đang bật: nguồn điện (BaicC62XPolicy.releaseKeyCodes có 130) dùng phím
 * này để bật lại màn hình đang tắt, nên lúc đó để phím đi qua. Mọi phím khác luôn đi qua.
 *
 * Phím giọng nói = KEYCODE_IVOKA (130). Nhấn ngắn = hành động 8192 (QGKeyEvent.KEYACTION_SHORT). Đã thấy trên xe ngày
 * 2026-11-22: mọi lần bấm (kể cả giữ lâu) đều chỉ báo nhấn ngắn. Mã lệnh lấy từ IKeyManagerService / IKeyManagerCallback.
 * Máy không có dịch vụ này (máy ảo) thì không làm gì.
 */
final class VoiceKey {
    interface Listener {
        void onVoiceKey();
        /** Một lần bấm (đã bỏ trùng) của phím bất kỳ, luồng chính — dùng đếm nút nghe để tạm dừng Car Home. */
        void onKeyPress(int keyCode);
    }

    static final int KEYCODE_IVOKA = 130, KEYCODE_C40D = AdayoCanbus.KEYCODE_VOICE_C40D, ACTION_SHORT = 8192;
    private static final String SERVICE = "qg.key_manager";
    private static final String SERVICE_DESC = "com.qinggan.system.IKeyManagerService";
    private static final String CALLBACK_DESC = "com.qinggan.system.IKeyManagerCallback";
    private static final int TX_REGISTER = 1, TX_UNREGISTER = 2, TX_REGISTER_INTERCEPT = 3, TX_UNREGISTER_INTERCEPT = 4;
    private static final int INTERCEPT_PRIORITY = 51; // các app của hãng đều 50
    private static final int CB_ON_KEY_EVENT = 1, CB_ON_EVENT = 2;
    private static final int FLAGS = 1, PRIORITY = 50; // như KeyManager của hãng
    private static final String TAG = "CarHomeVoiceKey";

    private final String pkg;
    private final Listener listener;
    private final android.content.Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IBinder token = new Binder();
    private IBinder service;
    private boolean stopped;
    private long lastFire;
    private int tries;

    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code != CB_ON_KEY_EVENT && code != CB_ON_EVENT) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(CALLBACK_DESC);
            KeyEvent e = data.readInt() != 0 ? KeyEvent.CREATOR.createFromParcel(data) : null;
            boolean paused = CarHomePause.isPaused(ctx);
            boolean voice = e != null && (e.getKeyCode() == KEYCODE_IVOKA || e.getKeyCode() == KEYCODE_C40D);
            boolean consume = voice && !BuildConfig.LITE && !paused && screenOn()
                    && Features.on(Features.MINAI_KEY) // tắt công tắc MinAI bằng phím: trả phím về hãng (trước đây bị nuốt, không ai dùng)
                    && !CallWatchdog.inCall;           // đang có cuộc gọi: phím về app điện thoại của hãng // bản chia sẻ: phím giọng nói về hãng // tạm dừng: không giữ phím nào, để hãng xử lý như gốc
            // Chế độ điều khiển SmartTube (RemoteMode): giữ các phím vô lăng đang dùng làm remote, hãng không nhận.
            if (e != null && !paused && RemoteMode.consumes(e.getKeyCode())) consume = true;
            if (e != null) press(e);
            if (voice && !paused && (e.getAction() == ACTION_SHORT || e.getAction() == KeyEvent.ACTION_UP || e.getAction() == AdayoCanbus.MCU_ACTION_SHORT)) {
                Log.i(TAG, "phím giọng nói, " + (consume ? "giữ lại (màn hình bật)" : "cho đi qua (màn hình tắt)"));
                fire();
            }
            if (reply != null) {
                reply.writeNoException();
                reply.writeInt(consume ? 1 : 0); // 1 = đã xử lý, phím không tới launcher gốc
            }
            return true;
        }
    };

    private final IBinder.DeathRecipient died = new IBinder.DeathRecipient() {
        @Override public void binderDied() {
            main.post(new Runnable() { @Override public void run() { service = null; retryLater(); } });
        }
    };

    VoiceKey(android.content.Context c, Listener l) {
        ctx = c.getApplicationContext();
        pkg = c.getPackageName();
        listener = l;
        callback.attachInterface(null, CALLBACK_DESC);
        register();
    }

    void destroy() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        IBinder s = service;
        if (s == null) return;
        unregister(s, TX_UNREGISTER_INTERCEPT);
        unregister(s, TX_UNREGISTER);
    }

    private void unregister(IBinder s, int code) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            d.writeStrongBinder(callback);
            d.writeString(pkg);
            s.transact(code, d, r, 0);
            r.readException();
        } catch (Exception ignored) {
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Màn hình đang bật (Android tỉnh và màn hình chính ở trạng thái ON). Không chắc thì coi như tắt (không chặn). */
    private boolean screenOn() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(android.content.Context.POWER_SERVICE);
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) ctx.getSystemService(android.content.Context.DISPLAY_SERVICE);
            android.view.Display disp = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            return pm != null && pm.isInteractive() && disp != null && disp.getState() == android.view.Display.STATE_ON;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Mỗi phím ghi vào nhật ký (để biết mã của nút nghe trên xe) và báo một lần mỗi lần bấm. Một lần bấm có thể tới
    // qua cả hai đường (onKeyEvent / onEvent) và có cả xuống / lên: chỉ tính lần nhấn ngắn hoặc nhả phím, bỏ trùng theo
    // thời điểm nhấn xuống.
    private long lastPressDown = -1;
    private int lastPressCode = -1;

    private void press(final KeyEvent e) {
        final int code = e.getKeyCode(), action = e.getAction();
        Log.i(TAG, "phím " + code + " (" + KeyEvent.keyCodeToString(code) + ") hành động " + action);
        if (action != ACTION_SHORT && action != KeyEvent.ACTION_UP) return;
        // Phím của hãng không ghi thời điểm nhấn xuống (đọc trên xe 2026-11-23: bỏ trùng theo downTime làm mất 4/5 lần
        // bấm) → bỏ trùng theo giờ thật: hai đường báo của cùng một lần bấm tới cách nhau < 150 ms, người bấm nhanh nhất
        // cũng cách nhau > 250 ms.
        main.post(new Runnable() {
            @Override public void run() {
                long now = android.os.SystemClock.uptimeMillis();
                if (code == lastPressCode && now - lastPressDown < 150) return;
                lastPressDown = now;
                lastPressCode = code;
                listener.onKeyPress(code);
            }
        });
    }

    /** Một lần bấm có thể tới qua cả hai đường (onKeyEvent / onEvent): bỏ lần trùng trong 400 ms. */
    private void fire() {
        main.post(new Runnable() {
            @Override public void run() {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastFire < 400) return;
                lastFire = now;
                Log.i(TAG, "phím giọng nói");
                listener.onVoiceKey();
            }
        });
    }

    private void register() {
        if (stopped) return;
        try {
            service = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, SERVICE);
        } catch (Exception e) {
            service = null;
        }
        if (service == null) { retryLater(); return; }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            d.writeStrongBinder(token);
            d.writeStrongBinder(callback);
            d.writeString(pkg);
            d.writeInt(FLAGS);
            d.writeInt(PRIORITY);
            service.transact(TX_REGISTER, d, r, 0);
            r.readException();
            Log.i(TAG, "đăng ký nghe phím → " + r.readInt());
            registerIntercept(service);
            service.linkToDeath(died, 0);
        } catch (Exception e) {
            Log.w(TAG, "đăng ký nghe phím lỗi: " + e);
            service = null;
            retryLater();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Vào danh sách chặn (lệnh 3, cùng tham số với lệnh 1), mức 51. Lỗi thì vẫn nghe bình thường như trước. */
    private void registerIntercept(IBinder s) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            d.writeStrongBinder(token);
            d.writeStrongBinder(callback);
            d.writeString(pkg);
            d.writeInt(FLAGS);
            d.writeInt(INTERCEPT_PRIORITY);
            s.transact(TX_REGISTER_INTERCEPT, d, r, 0);
            r.readException();
            Log.i(TAG, "đăng ký chặn phím (mức " + INTERCEPT_PRIORITY + ") → " + r.readInt());
        } catch (Exception e) {
            Log.w(TAG, "đăng ký chặn phím lỗi: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Dịch vụ phím chưa sẵn sàng (mới khởi động) hoặc vừa khởi động lại: thử lại sau 10 giây. */
    private void retryLater() {
        if (stopped) return;
        tries++;
        main.postDelayed(new Runnable() { @Override public void run() { register(); } }, tries < 6 ? 10000 : 60000);
    }
}
