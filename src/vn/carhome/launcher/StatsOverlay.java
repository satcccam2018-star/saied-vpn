// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Handler;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Viên kính "◔ RAM 39%" trên thanh trạng thái, ngay bên trái icon Bluetooth của hãng, hiện trên mọi ứng dụng.
 * Bên trái nó là viên Wi-Fi tròn (2026-11-23, chủ xe yêu cầu): vạch sáng theo sóng khi đã kết nối; cam khi có Wi-Fi nhưng
 * không vào được internet; xám có gạch chéo khi chưa kết nối / Wi-Fi tắt. Wi-Fi cập nhật ngay khi đổi (Android báo),
 * không hỏi liên tục.
 * Vòng tròn và con số là phần RAM còn trống. Là cửa sổ Trợ năng không nhận chạm (chạm xuyên qua), do
 * BackGestureService tạo.
 *
 * Cập nhật 30 giây một lần (và ngay khi dịch vụ khởi động), chỉ khi màn hình đang bật; số liệu lấy từ ActivityManager.getMemoryInfo().
 * Vị trí đo trên ảnh chụp màn hình xe 1920x720: thanh trạng thái cao 74 px, icon Bluetooth bắt đầu ở x = 1542.
 */
final class StatsOverlay extends View {
    private static final long PERIOD = 30000;
    private static final float REF_W = 1920, BAR_H = 74, WIDTH = 380, RIGHT_EDGE = 1508, WIFI_W = 58, WIFI_GAP = 10;
    private static final float PILL_H = 46, CY = 35, PAD_L = 12, PAD_R = 20, RING = 10, RING_W = 4, GAP = 9;
    private static final int LOW = 0xFFFFB74D; // còn dưới 15% thì vòng và số màu cam

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Handler h = new Handler();
    private final ActivityManager am;
    private final ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
    private final PowerManager pm;
    private final float k;
    private int ramFree = -1;
    // Wi-Fi: -1 tắt / chưa kết nối, 0..3 số vạch sóng; wifiNet = có internet thật (Android đã kiểm tra)
    private int wifiLevel = -1;
    private boolean wifiNet;
    private final android.net.wifi.WifiManager wifi;
    private final android.net.ConnectivityManager cm;
    private final android.content.BroadcastReceiver wifiRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, android.content.Intent i) { updateWifi(); }
    };
    private final android.net.ConnectivityManager.NetworkCallback netCb = new android.net.ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities nc) { h.post(StatsOverlay.this::updateWifi); }
        @Override public void onLost(android.net.Network n) { h.post(StatsOverlay.this::updateWifi); }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (pm.isInteractive()) update();
            h.postDelayed(this, PERIOD);
        }
    };

    private StatsOverlay(Context c, float k) {
        super(c);
        this.k = k;
        am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        wifi = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        label.setTypeface(Theme.medium());
        label.setTextSize(18 * k);
        label.setLetterSpacing(0.055f);
        label.setColor(0xCCFFFFFF);
        num.setTypeface(Theme.light());
        num.setTextSize(24 * k);
    }

    /** Thêm viên kính lên màn hình; trả về null nếu không thêm được. */
    static StatsOverlay show(Context c) {
        android.util.DisplayMetrics dm0 = c.getResources().getDisplayMetrics();
        float k = Math.max(dm0.widthPixels, dm0.heightPixels) / REF_W; // 30/11: quảng cáo dọc xoay màn → widthPixels = 720, viên bị thu nhỏ
        StatsOverlay v = new StatsOverlay(c, k);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.round(WIDTH * k), Math.round(BAR_H * k),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.x = Math.round((REF_W - RIGHT_EDGE) * k);
        lp.setTitle("CarHomeStats");
        try {
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
        } catch (RuntimeException e) {
            return null;
        }
        return v;
    }

    void remove() {
        h.removeCallbacks(tick);
        try {
            ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this);
        } catch (RuntimeException ignored) { }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        update();
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(android.net.wifi.WifiManager.NETWORK_STATE_CHANGED_ACTION);
        f.addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(android.net.wifi.WifiManager.RSSI_CHANGED_ACTION);
        try { getContext().registerReceiver(wifiRx, f); } catch (RuntimeException ignored) { }
        try { cm.registerDefaultNetworkCallback(netCb); } catch (RuntimeException ignored) { }
        updateWifi();
        h.postDelayed(tick, PERIOD);
    }

    @Override protected void onDetachedFromWindow() {
        h.removeCallbacks(tick);
        try { getContext().unregisterReceiver(wifiRx); } catch (RuntimeException ignored) { }
        try { cm.unregisterNetworkCallback(netCb); } catch (RuntimeException ignored) { }
        super.onDetachedFromWindow();
    }

    private void update() {
        int v;
        try {
            am.getMemoryInfo(mi);
            v = mi.totalMem > 0 ? Math.round(100f * mi.availMem / mi.totalMem) : -1;
        } catch (RuntimeException e) {
            v = -1;
        }
        if (v != ramFree) {
            ramFree = v;
            invalidate();
        }
    }

    /** Đọc trạng thái Wi-Fi: đã kết nối chưa, mấy vạch sóng, có internet thật không. */
    private void updateWifi() {
        int lv = -1;
        boolean net = false;
        try {
            if (wifi != null && wifi.isWifiEnabled()) {
                android.net.wifi.WifiInfo wi = wifi.getConnectionInfo();
                if (wi != null && wi.getNetworkId() != -1
                        && wi.getSupplicantState() == android.net.wifi.SupplicantState.COMPLETED) {
                    lv = android.net.wifi.WifiManager.calculateSignalLevel(wi.getRssi(), 4);
                }
            }
            if (lv >= 0) {
                for (android.net.Network n : cm.getAllNetworks()) {
                    android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                            && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) net = true;
                }
            }
        } catch (RuntimeException ignored) { }
        if (lv != wifiLevel || net != wifiNet) {
            wifiLevel = lv;
            wifiNet = net;
            invalidate();
        }
    }

    /** Viên Wi-Fi tròn, mép phải tại right. */
    private void drawWifi(Canvas c, float right, float cy, float hh) {
        float w = WIFI_W * k, left = right - w;
        r.set(left, cy - hh, right, cy + hh);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x24FFFFFF);
        c.drawRoundRect(r, hh, hh, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * k);
        p.setColor(0x61FFFFFF);
        r.inset(0.75f * k, 0.75f * k);
        c.drawRoundRect(r, hh, hh, p);
        boolean on = wifiLevel >= 0;
        int lit = on ? (wifiNet ? 0xFFFFFFFF : LOW) : 0x47FFFFFF, dim = 0x47FFFFFF;
        float cx = left + w / 2, by = cy + 9 * k; // đáy biểu tượng
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(3.2f * k);
        for (int i = 1; i <= 3; i++) { // 3 cung, trong ra ngoài
            float rr = (5.5f * i + 1) * k;
            p.setColor(on && wifiLevel >= i ? lit : dim);
            r.set(cx - rr, by - rr, cx + rr, by + rr);
            c.drawArc(r, -135, 90, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(on ? lit : dim);
        c.drawCircle(cx, by - 0.5f * k, 2.6f * k, p);
        if (!on) { // gạch chéo
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.6f * k);
            p.setColor(0xD9FFFFFF);
            c.drawLine(cx - 11 * k, by - 19 * k, cx + 11 * k, by + 2 * k, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    @Override protected void onDraw(Canvas c) {
        boolean showRam = Features.on(Features.RAM), showWifi = Features.on(Features.WIFI); // công tắc trong Cài đặt
        float cy = CY * k, hh = PILL_H * k / 2;
        if (!showRam) { if (showWifi) drawWifi(c, getWidth(), cy, hh); return; } // chỉ Wi-Fi: sát chỗ viên RAM
        if (ramFree < 0) return;
        boolean low = ramFree < 15;
        String n = ramFree + "%";
        float lw = label.measureText("RAM"), sp = 6 * k, nw = num.measureText(n);
        float w = (PAD_L + 2 * RING + RING_W + GAP) * k + lw + sp + nw + PAD_R * k;
        // Đổi chỗ (chủ xe yêu cầu 2026-11-26): viên Wi-Fi nằm sát mép PHẢI, viên RAM nằm bên TRÁI nó (trước đây ngược lại).
        float right = getWidth() - (showWifi ? (WIFI_W + WIFI_GAP) * k : 0), left = right - w;
        if (showWifi) drawWifi(c, getWidth(), cy, hh);

        // Viên kính: lớp trắng trong suốt và viền sáng, giống thẻ của Car Home.
        r.set(left, cy - hh, right, cy + hh);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x24FFFFFF);
        c.drawRoundRect(r, hh, hh, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * k);
        p.setColor(0x61FFFFFF);
        r.inset(0.75f * k, 0.75f * k);
        c.drawRoundRect(r, hh, hh, p);

        // Vòng tròn: phần sáng là RAM còn trống.
        float rx = left + (PAD_L + RING_W / 2 + RING) * k, rr = RING * k;
        p.setStrokeWidth(RING_W * k);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0x47FFFFFF);
        c.drawCircle(rx, cy, rr, p);
        p.setColor(low ? LOW : 0xFFFFFFFF);
        r.set(rx - rr, cy - rr, rx + rr, cy + rr);
        c.drawArc(r, -90, 360f * ramFree / 100f, false, p);
        p.setStyle(Paint.Style.FILL);

        float tx = rx + rr + (RING_W / 2 + GAP) * k;
        c.drawText("RAM", tx, cy + 6.5f * k, label);
        num.setColor(low ? LOW : 0xFFFFFFFF);
        c.drawText(n, tx + lw + sp, cy + 8.5f * k, num);
    }
}
