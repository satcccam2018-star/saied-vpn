// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Cảnh báo lốp (27/11, chủ xe duyệt): xe báo lốp có vấn đề → bảng đỏ trên mọi màn hình + MinAI đọc.
 *
 * Nguồn: dịch vụ CAN của hãng "qg.canbus". Hàm hỏi getTPMSInfo luôn trả 0 trên xe này, nhưng dịch vụ GỬI cập nhật cho app đăng ký:
 *   ICanBusService.addCallback(ICanBusServiceCallback) = lệnh 28 (removeCallback = 29) — chỉ ĐĂNG KÝ NGHE, không gửi gì xuống xe;
 *   ICanBusServiceCallback.onTPMSInfoChange(TPMSInfo) = lệnh 45 (oneway): có-mặt(int) + mSystemStatus, 4 trạng thái lốp
 *   (trước trái, trước phải, sau trái, sau phải) kiểu int, rồi 4 nhiệt độ lốp kiểu float (giải mã từ Vehicle-release-signed 27/11).
 * Đồng hồ xe chỉ hiện "OK" → xe này nhiều khả năng KHÔNG có số áp suất; nhiệt độ có thể luôn 0 (chỉ ghi nhật ký).
 *
 * Ý nghĩa số (chủ xe đoán 27/11, chưa kiểm chứng): 0 = bình thường, 1 = có cảnh báo, 2 = không có / không cấu hình.
 * → Báo khi = 1 hoặc ≥ 3 (giá trị lạ cũng coi là có vấn đề), bỏ qua 0 và 2. mSystemStatus = 1 → "hệ thống cảm biến lốp lỗi".
 * Chống báo nhầm: trạng thái phải giữ ≥ 3 giây mới báo; cùng một tình trạng MinAI đọc lại tối đa 5 phút / lần. Mọi giá trị nhận
 * được đều ghi nhật ký thẻ CarHomeTire để kiểm chứng trên xe.
 */
final class TireWatch {
    private static final String TAG = "CarHomeTire";
    private static final String SVC = "qg.canbus", DESC = "com.qinggan.canbus.ICanBusService",
            CB_DESC = "com.qinggan.canbus.ICanBusServiceCallback";
    private static final int TX_ADD = 28, TX_REMOVE = 29, CB_TPMS = 45;
    private static final long HOLD_MS = 3000, SAY_GAP_MS = 5 * 60_000, SHOW_MS = 12_000, RETRY_MS = 30_000;
    static final String[] NAMES = {"trước trái", "trước phải", "sau trái", "sau phải"};

    private final BackGestureService svc;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IBinder can;
    private boolean registered, destroyed;
    private int[] pending, shown = new int[5]; // [hệ thống, 4 lốp]
    private String lastSaid;
    private long lastSayAt;
    private View banner;
    private String bannerText;
    private boolean bannerBad;

    private final Binder cb = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) { if (reply != null) reply.writeString(CB_DESC); return true; }
            if (code != CB_TPMS) return true; // các tin khác (tốc độ, vòng tua…) bỏ qua, trả lời ngay
            try {
                data.enforceInterface(CB_DESC);
                if (data.readInt() == 0) return true;
                final int[] v = {data.readInt(), data.readInt(), data.readInt(), data.readInt(), data.readInt()};
                float[] t = {data.readFloat(), data.readFloat(), data.readFloat(), data.readFloat()};
                Log.i(TAG, "TPMS: hệ thống=" + v[0] + " lốp TT/TP/ST/SP=" + v[1] + "/" + v[2] + "/" + v[3] + "/" + v[4]
                        + " nhiệt độ=" + t[0] + "/" + t[1] + "/" + t[2] + "/" + t[3]);
                main.post(() -> onInfo(v));
            } catch (Throwable e) { Log.w(TAG, "đọc tin lốp lỗi: " + e); }
            return true;
        }
    };

    private final IBinder.DeathRecipient death = () -> main.post(() -> {
        Log.w(TAG, "dịch vụ CAN của xe khởi động lại → đăng ký lại sau 30 giây");
        registered = false;
        can = null;
        main.postDelayed(this::register, RETRY_MS);
    });

    TireWatch(BackGestureService s) {
        svc = s;
        main.post(this::register);
    }

    private void register() {
        if (destroyed || registered) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SVC);
            if (b == null) { Log.i(TAG, "xe không có dịch vụ " + SVC + " (máy ảo?) — không theo dõi lốp"); return; }
            d.writeInterfaceToken(DESC);
            d.writeStrongBinder(cb);
            b.transact(TX_ADD, d, r, 0);
            r.readException();
            boolean ok = r.readInt() != 0;
            can = b;
            registered = true;
            try { b.linkToDeath(death, 0); } catch (Exception ignored) { }
            Log.i(TAG, "đã đăng ký nghe tin lốp từ " + SVC + " (trả " + ok + ")");
        } catch (Throwable e) {
            Log.w(TAG, "đăng ký nghe tin lốp lỗi: " + e + " → thử lại sau 30 giây");
            main.postDelayed(this::register, RETRY_MS);
        } finally { d.recycle(); r.recycle(); }
    }

    void destroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        hideBanner();
        IBinder b = can;
        can = null;
        if (b == null || !registered) return;
        registered = false;
        try { b.unlinkToDeath(death, 0); } catch (Exception ignored) { }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            d.writeStrongBinder(cb);
            b.transact(TX_REMOVE, d, r, 0);
        } catch (Throwable ignored) {
        } finally { d.recycle(); r.recycle(); }
    }

    private static boolean bad(int v) { return v == 1 || v >= 3; }

    /** Tin mới (luồng chính): đổi tình trạng thì chờ HOLD_MS xem có giữ nguyên không rồi mới báo. */
    void onInfo(int[] v) {
        if (destroyed) return;
        pending = v;
        main.removeCallbacks(settle);
        main.postDelayed(settle, HOLD_MS);
    }

    private final Runnable settle = this::settleNow;

    private void settleNow() {
        int[] v = pending;
        if (v == null) return;
        boolean was = anyBad(shown), now = anyBad(v);
        boolean changed = false;
        for (int i = 0; i < 5; i++) if (bad(v[i]) != bad(shown[i])) changed = true;
        shown = v.clone();
        if (!changed) return;
        if (now) {
            String txt = describe(v);
            showBanner("⚠  " + Character.toUpperCase(txt.charAt(0)) + txt.substring(1), true);
            long t = SystemClock.uptimeMillis();
            if (!txt.equals(lastSaid) || t - lastSayAt > SAY_GAP_MS) {
                lastSaid = txt;
                lastSayAt = t;
                svc.sayShort("Cảnh báo, " + txt + ". Hãy giảm tốc độ và dừng xe ở nơi an toàn để kiểm tra lốp.");
            }
        } else if (was) {
            showBanner("Lốp đã trở lại bình thường", false);
            lastSaid = null;
        }
    }

    private static boolean anyBad(int[] v) { for (int x : v) if (bad(x)) return true; return false; }

    static String describe(int[] v) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = 1; i < 5; i++) if (bad(v[i])) { sb.append(n++ == 0 ? "" : ", ").append(NAMES[i - 1]); }
        String s = n == 0 ? "" : n == 4 ? "cả bốn lốp có vấn đề" : "lốp " + sb + " có vấn đề";
        if (bad(v[0])) s = s.isEmpty() ? "hệ thống cảm biến lốp báo lỗi" : s + ", hệ thống cảm biến lốp báo lỗi";
        return s;
    }

    // ---------- bảng báo: dải đỏ trên cùng giữa màn hình, chạm để ẩn, tự ẩn sau 12 giây ----------
    private void showBanner(String text, boolean badState) {
        bannerText = text;
        bannerBad = badState;
        WindowManager wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
        float d = svc.getResources().getDisplayMetrics().density;
        if (banner == null) {
            banner = new View(svc) {
                final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                final RectF r = new RectF();
                @Override protected void onDraw(Canvas c) {
                    float dd = getResources().getDisplayMetrics().density, rad = getHeight() / 2f;
                    r.set(0, 0, getWidth(), getHeight());
                    p.setColor(bannerBad ? 0xF2C62828 : 0xF22E7D32);
                    c.drawRoundRect(r, rad, rad, p);
                    p.setColor(0xFFFFFFFF);
                    p.setTextSize(22 * dd);
                    p.setTextAlign(Paint.Align.CENTER);
                    p.setFakeBoldText(true);
                    String s = bannerText == null ? "" : bannerText;
                    while (p.measureText(s) > getWidth() - 40 * dd && p.getTextSize() > 12 * dd) p.setTextSize(p.getTextSize() - dd);
                    c.drawText(s, getWidth() / 2f, getHeight() / 2f - (p.descent() + p.ascent()) / 2, p);
                }
            };
            banner.setOnClickListener(v -> hideBanner());
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Math.round(760 * d), Math.round(64 * d),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = Math.round(96 * d);
            try { wm.addView(banner, lp); } catch (RuntimeException e) { Log.w(TAG, "không hiện được bảng lốp: " + e); banner = null; return; }
        }
        banner.invalidate();
        main.removeCallbacks(hide);
        main.postDelayed(hide, badState ? SHOW_MS * 2 : SHOW_MS / 2);
    }

    private final Runnable hide = this::hideBanner;

    private void hideBanner() {
        View b = banner;
        banner = null;
        main.removeCallbacks(hide);
        if (b != null) try { ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).removeView(b); } catch (RuntimeException ignored) { }
    }
}
