// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * Đọc vị trí từ bộ thu GPS USB của chủ xe (Beitian BN-808, chip u-blox, USB 1546:01a8, CDC-ACM) — 2026-11-23.
 *
 * ROM xe không tự dùng GPS USB (đọc trên xe: Android tạo /dev/ttyACM0 chỉ root đọc được, GPS gốc không có vị trí). Car Home
 * mở thẳng thiết bị bằng API USB host của Android (không cần root, không đụng /system), đọc câu NMEA ($xxRMC vị trí/tốc độ/
 * hướng, $xxGGA số vệ tinh/HDOP/độ cao) và báo vị trí cho bản đồ. Quyền USB: Car Home ký khoá hệ thống nên tự cấp bằng
 * UsbManager.grantPermission (quyền MANAGE_USB) — không hiện hộp thoại.
 *
 * Chạy suốt khi Car Home chạy (startShared trong BackGestureService); bản đồ và MinAI dùng chung vị trí.
 */
final class UsbGps {
    interface Listener { void onLocation(Location l); }

    private static final String TAG = "CarHomeGps";
    static final int VID_UBLOX = 0x1546;

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile Thread thread;

    // Số đo để báo chủ xe / Windows
    private long startedAt, firstFixAt = -1;
    private int sats, fixQuality;
    /** Số vệ tinh của câu GGA gần nhất (GpsBridge gắn vào vị trí cho app khác — WYN đọc ô này). */
    static volatile int satsNow;
    private float hdop = 99;
    private double altitude = Double.NaN;
    static volatile Location last;
    static volatile String status = "chưa chạy";

    UsbGps(Context c, Listener l) { ctx = c.getApplicationContext(); listener = l; }

    // Một bộ đọc dùng chung (2026-11-23): chạy suốt khi Car Home chạy (BackGestureService), để MinAI biết vị trí xe khi
    // tìm đường kể cả lúc chưa mở bản đồ. Nhẹ: 1 luồng chờ USB, mỗi giây vài câu NMEA. Bản đồ chỉ đăng ký nghe.
    private static UsbGps shared;
    private static final java.util.List<Listener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    static synchronized void startShared(Context c) {
        if (shared == null) shared = new UsbGps(c, l -> { for (Listener x : listeners) x.onLocation(l); });
        shared.start();
    }

    static synchronized void stopShared() { if (shared != null) shared.stop(); }

    static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    static void removeListener(Listener l) { listeners.remove(l); }

    /** Chỉ để thử trên máy ảo (không có bộ thu USB): đưa một vị trí giả cho bản đồ / MinAI / cảnh báo tốc độ. */
    static void injectTest(Location l) {
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        last = l;
        new Handler(Looper.getMainLooper()).post(() -> { for (Listener x : listeners) x.onLocation(l); });
    }

    /** Vị trí gần nhất nếu còn mới (dưới maxAgeMs), không thì null. */
    static Location recent(long maxAgeMs) {
        Location l = last;
        if (l == null) return null;
        long age = (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000;
        return age <= maxAgeMs ? l : null;
    }

    /** Bộ thu GPS USB đang cắm (u-blox, hoặc thiết bị có giao diện CDC). */
    static UsbDevice find(UsbManager um) {
        if (um == null) return null;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (d.getVendorId() == VID_UBLOX) return d;
        }
        return null;
    }

    void start() {
        if (running) return;
        running = true;
        startedAt = SystemClock.elapsedRealtime();
        thread = new Thread(this::loop, "CarHomeGps");
        thread.start();
    }

    /** Luồng này còn là luồng đọc hiện hành (dừng rồi bật lại nhanh thì luồng cũ tự thôi, không đọc song song). */
    private boolean mine() { return running && thread == Thread.currentThread(); }

    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private void loop() {
        UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
        while (mine()) {
            UsbDevice dev = find(um);
            if (dev == null) { status = "không thấy bộ thu GPS USB"; sleep(3000); continue; }
            if (!um.hasPermission(dev)) {
                try { // Car Home ký khoá hệ thống: tự cấp quyền USB (MANAGE_USB), không hỏi chủ xe
                    UsbManager.class.getMethod("grantPermission", UsbDevice.class).invoke(um, dev);
                } catch (Exception e) { Log.w(TAG, "không tự cấp được quyền USB: " + e); }
                if (!um.hasPermission(dev)) { status = "chưa có quyền USB"; sleep(3000); continue; }
            }
            read(um, dev);
            if (mine()) sleep(1000); // rút ra / lỗi: thử lại
        }
        status = "đã dừng";
    }

    private void read(UsbManager um, UsbDevice dev) {
        UsbInterface data = null;
        UsbEndpoint in = null;
        for (int i = 0; i < dev.getInterfaceCount() && in == null; i++) {
            UsbInterface itf = dev.getInterface(i);
            for (int e = 0; e < itf.getEndpointCount(); e++) {
                UsbEndpoint ep = itf.getEndpoint(e);
                if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.getDirection() == UsbConstants.USB_DIR_IN) {
                    data = itf; in = ep; break;
                }
            }
        }
        if (in == null) { status = "bộ thu không có cổng dữ liệu"; return; }
        UsbDeviceConnection conn = um.openDevice(dev);
        if (conn == null) { status = "không mở được bộ thu"; return; }
        try {
            if (!conn.claimInterface(data, true)) { status = "không giữ được cổng dữ liệu"; return; }
            status = "đang đọc";
            Log.i(TAG, "mở bộ thu " + Integer.toHexString(dev.getVendorId()) + ":" + Integer.toHexString(dev.getProductId())
                    + " " + dev.getProductName());
            byte[] buf = new byte[4096];
            StringBuilder line = new StringBuilder();
            int fastFails = 0;
            while (mine()) {
                long t0 = SystemClock.elapsedRealtime();
                int n = conn.bulkTransfer(in, buf, buf.length, 1500);
                if (n < 0) {
                    if (find(um) == null) { status = "đã rút bộ thu"; return; }
                    // 2026-11-27: lỗi trả về NGAY (không phải hết 1,5 giây chờ) mấy lần liền = cổng hỏng / bị giữ: đóng, nghỉ
                    // 1 giây rồi mở lại. Trước đây quay vòng không nghỉ, chiếm trọn một nhân CPU.
                    if (SystemClock.elapsedRealtime() - t0 < 1000 && ++fastFails >= 3) { status = "lỗi đọc, mở lại"; return; }
                    continue; // hết thời gian chờ: thử tiếp
                }
                fastFails = 0;
                for (int i = 0; i < n; i++) {
                    char ch = (char) (buf[i] & 0xFF);
                    if (ch == '\n') { handle(line.toString().trim()); line.setLength(0); }
                    else if (line.length() < 200) line.append(ch);
                }
            }
        } finally {
            try { conn.releaseInterface(data); } catch (RuntimeException ignored) { }
            conn.close();
        }
    }

    private void handle(String s) {
        if (s.length() < 7 || s.charAt(0) != '$' || !checksumOk(s)) return;
        String type = s.substring(3, 6);
        String[] f = s.substring(1, s.indexOf('*')).split(",", -1);
        try {
            if (type.equals("GGA") && f.length > 9) {
                fixQuality = f[6].isEmpty() ? 0 : Integer.parseInt(f[6]);
                sats = f[7].isEmpty() ? 0 : Integer.parseInt(f[7]);
                satsNow = sats;
                hdop = f[8].isEmpty() ? 99 : Float.parseFloat(f[8]);
                altitude = f[9].isEmpty() ? Double.NaN : Double.parseDouble(f[9]);
            } else if (type.equals("RMC") && f.length > 9) {
                if (!"A".equals(f[2])) { status = "đang bắt vệ tinh (" + sats + " vệ tinh)"; return; }
                double lat = coord(f[3], f[4]), lon = coord(f[5], f[6]);
                if (Double.isNaN(lat) || Double.isNaN(lon)) return;
                Location l = new Location("usb-gps");
                l.setLatitude(lat);
                l.setLongitude(lon);
                if (!f[7].isEmpty()) l.setSpeed(Float.parseFloat(f[7]) * 0.514444f); // hải lý/giờ → m/s
                if (!f[8].isEmpty()) l.setBearing(Float.parseFloat(f[8]));
                if (!Double.isNaN(altitude)) l.setAltitude(altitude);
                l.setAccuracy(Math.max(3f, hdop * 4f)); // ước lượng từ HDOP
                l.setTime(System.currentTimeMillis());
                l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                if (firstFixAt < 0) {
                    firstFixAt = SystemClock.elapsedRealtime();
                    Log.i(TAG, "có vị trí sau " + (firstFixAt - startedAt) / 1000 + " giây đọc, " + sats + " vệ tinh, HDOP " + hdop);
                }
                status = "có vị trí · " + sats + " vệ tinh · ±" + Math.round(l.getAccuracy()) + " m";
                last = l;
                main.post(() -> { if (running) listener.onLocation(l); });
            }
        } catch (NumberFormatException ignored) { }
    }

    /** ddmm.mmmm + hướng → độ thập phân. */
    private static double coord(String v, String hemi) {
        if (v.isEmpty()) return Double.NaN;
        int dot = v.indexOf('.');
        int degLen = (dot < 0 ? v.length() : dot) - 2;
        if (degLen < 1) return Double.NaN;
        double deg = Double.parseDouble(v.substring(0, degLen)), min = Double.parseDouble(v.substring(degLen));
        double d = deg + min / 60.0;
        return "S".equals(hemi) || "W".equals(hemi) ? -d : d;
    }

    private static boolean checksumOk(String s) {
        int star = s.indexOf('*');
        if (star < 0 || star + 3 > s.length()) return false;
        int x = 0;
        for (int i = 1; i < star; i++) x ^= s.charAt(i);
        try { return x == Integer.parseInt(s.substring(star + 1, star + 3), 16); } catch (NumberFormatException e) { return false; }
    }

    private void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }
}
