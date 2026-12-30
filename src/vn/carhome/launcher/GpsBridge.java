// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.AppOpsManager;
import android.content.Context;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * Cầu GPS (2026-11-28, chủ xe yêu cầu để dùng app WYN): đưa vị trí của bộ thu GPS USB vào Android, để MỌI app trên xe
 * (WYN, bản đồ khác…) nhận được vị trí như từ GPS của máy.
 *
 * Vì sao cần: bộ định vị có sẵn trong đầu xe không cho vị trí (đo 26/11); Car Home đọc GPS USB thẳng từ cổng USB
 * (UsbGps) nên app khác không thấy.
 *
 * Cách làm — dùng đúng cơ chế "vị trí thử" có sẵn của Android, KHÔNG đụng /system:
 *   1. Car Home tự cho chính nó quyền "cấp vị trí thử" (AppOps MOCK_LOCATION; Car Home ký khoá platform nên đặt được).
 *      Đây là một cài đặt của xe → CHỈ làm khi chủ xe BẬT công tắc "Cầu GPS cho app khác" (mặc định TẮT); tắt công tắc
 *      thì trả về như cũ.
 *   2. Thay nguồn "gps" của Android bằng nguồn thử (addTestProvider) — nguồn thật vốn không có dữ liệu; gỡ nguồn thử
 *      (tắt công tắc) thì Android tự trả lại nguồn thật.
 *   3. Mỗi vị trí UsbGps đọc được (1 lần / giây) → setTestProviderLocation.
 *
 * Hạn chế: vị trí mang cờ "vị trí thử" — app nào từ chối vị trí thử thì vẫn không dùng được (WYN: CHƯA thử trên xe).
 * Không có danh sách vệ tinh. Không cắm GPS USB thì không có gì để cấp. Bản chia sẻ không có (không có UsbGps).
 */
final class GpsBridge implements UsbGps.Listener {
    private static final String TAG = "CarHomeGpsCau", GPS = LocationManager.GPS_PROVIDER;
    private static final int MODE_ALLOWED = 0, MODE_ERRORED = 2; // AppOpsManager.MODE_*; ERRORED là mặc định của MOCK_LOCATION
    private static final long RETRY_MS = 30_000, LOG_MS = 5 * 60_000;

    /** Cho lệnh thử "gpsstatus" và màn Nhật ký. */
    static volatile String status = "tắt";

    private final Context c;
    private final LocationManager lm;
    private boolean ready, destroyed;
    private long retryAt, logAt;
    private int sent;

    GpsBridge(Context ctx) {
        c = ctx.getApplicationContext();
        lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        open();
        UsbGps.addListener(this);
    }

    private static int opMock() {
        try { return AppOpsManager.class.getField("OP_MOCK_LOCATION").getInt(null); }
        catch (Exception e) { return 58; } // giá trị từ Android 6 tới nay
    }

    /** Cho / thôi cho Car Home quyền cấp vị trí thử. */
    private boolean setOp(int mode) {
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            AppOpsManager.class.getMethod("setMode", int.class, int.class, String.class, int.class)
                    .invoke(ao, opMock(), android.os.Process.myUid(), c.getPackageName(), mode);
            return true;
        } catch (Exception e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            Log.w(TAG, "không đặt được quyền cấp vị trí thử: " + t);
            return false;
        }
    }

    private void open() {
        ready = false;
        if (lm == null) { status = "máy không có dịch vụ vị trí"; return; }
        if (!setOp(MODE_ALLOWED)) { status = "không xin được quyền cấp vị trí"; return; }
        try { lm.removeTestProvider(GPS); } catch (Exception ignored) { } // sót từ lần chạy trước (nếu có)
        try {
            lm.addTestProvider(GPS, false, true, false, false, true, true, true, Criteria.POWER_HIGH, Criteria.ACCURACY_FINE);
            lm.setTestProviderEnabled(GPS, true);
            ready = true;
            status = "đã bật, chờ vị trí từ GPS USB";
            Log.i(TAG, "BẬT cầu GPS: nguồn \"gps\" của Android lấy vị trí từ GPS USB");
        } catch (Exception e) {
            status = "không bật được: " + e.getClass().getSimpleName();
            Log.w(TAG, "không bật được cầu GPS: " + e);
        }
    }

    @Override public void onLocation(Location src) {
        if (destroyed || src == null) return;
        long now = SystemClock.uptimeMillis();
        if (!ready) { // lần trước không bật được (vd. dịch vụ vị trí chưa sẵn sàng lúc khởi động): 30 giây thử lại một lần
            if (now < retryAt) return;
            retryAt = now + RETRY_MS;
            open();
            if (!ready) return;
        }
        Location l = new Location(src);
        l.setProvider(GPS);
        if (!l.hasAccuracy()) l.setAccuracy(5f);
        if (l.getTime() == 0) l.setTime(System.currentTimeMillis());
        if (l.getElapsedRealtimeNanos() == 0) l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        // 28/11 (trên xe: WYN nhận vị trí nhưng bong bóng luôn 0 km/h dù vị trí có vel = 15 m/s): bổ sung cho đủ như GPS thật.
        //  - Tốc độ: ưu tiên tốc độ của xe (CAN, đúng như đồng hồ) nếu đọc được; không thì tốc độ GPS.
        //  - Độ chính xác của tốc độ / hướng / độ cao: nhiều app bỏ qua tốc độ khi thiếu các ô này.
        int can = CarInfo.testSpeed >= 0 ? CarInfo.testSpeed : canSpeed(now);
        if (can >= 0 && can < 300) l.setSpeed(can / 3.6f);
        else if (!l.hasSpeed()) l.setSpeed(0f);
        if (!l.hasBearing()) l.setBearing(lastBearing); else lastBearing = l.getBearing();
        if (!l.hasAltitude()) l.setAltitude(0);
        try {
            l.setSpeedAccuracyMetersPerSecond(0.5f);
            l.setBearingAccuracyDegrees(10f);
            l.setVerticalAccuracyMeters(10f);
        } catch (Throwable ignored) { } // Android < 8
        // 30/11 (trên xe: vị trí mang 30 km/h mà WYN vẫn 0 km/h). WYN dùng plugin geolocator: số vệ tinh lấy từ ô phụ
        // geolocator_mslSatelliteCount / …UsedInFix (bình thường do câu NMEA của GPS thật điền) → nguồn thử không có NMEA
        // nên ô trống, WYN coi như chưa bắt GPS. Gắn số vệ tinh thật của GPS USB vào (cả ô "satellites" chuẩn của Android).
        int sv = UsbGps.satsNow > 0 ? UsbGps.satsNow : 8;
        android.os.Bundle ex = l.getExtras() != null ? new android.os.Bundle(l.getExtras()) : new android.os.Bundle();
        ex.putInt("satellites", sv);
        ex.putDouble("geolocator_mslSatelliteCount", sv);
        ex.putDouble("geolocator_mslSatellitesUsedInFix", sv);
        l.setExtras(ex);
        try {
            lm.setTestProviderLocation(GPS, l);
            sent++;
            status = "đang cấp vị trí · " + sent + " lần · ±" + Math.round(l.getAccuracy()) + " m";
            if (sent == 1 || now - logAt > LOG_MS) {
                logAt = now;
                Log.i(TAG, "đã cấp " + sent + " vị trí cho Android (mới nhất ±" + Math.round(l.getAccuracy()) + " m, "
                        + Math.round(l.getSpeed() * 3.6f) + " km/h)");
            }
        } catch (Exception e) { // bị thu quyền / nguồn thử bị gỡ từ bên ngoài → bật lại sau
            ready = false;
            retryAt = now + RETRY_MS;
            status = "mất quyền cấp vị trí, sẽ thử lại";
            Log.w(TAG, "cấp vị trí lỗi: " + e);
        }
    }

    private float lastBearing;
    private int canKmh = -1;
    private long canAt;

    /** Tốc độ xe từ CAN (km/h), đọc tối đa 1 lần / giây; -1 nếu không đọc được (máy ảo, xe không trả). */
    private int canSpeed(long now) {
        if (now - canAt >= 900) {
            canAt = now;
            int v = CarInfo.speedKmh();
            canKmh = v == CarInfo.UNKNOWN ? -1 : v;
        }
        return canKmh;
    }

    /** Tắt cầu: gỡ nguồn thử (Android trả lại nguồn thật) và thu lại quyền cấp vị trí thử. */
    void destroy() {
        destroyed = true;
        UsbGps.removeListener(this);
        if (lm != null) try { lm.removeTestProvider(GPS); } catch (Exception ignored) { }
        setOp(MODE_ERRORED);
        ready = false;
        status = "tắt";
        Log.i(TAG, "TẮT cầu GPS (đã cấp " + sent + " vị trí)");
    }
}
