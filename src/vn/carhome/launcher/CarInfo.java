// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.IBinder;
import android.os.Parcel;

/**
 * CHỈ ĐỌC thông tin xe từ dịch vụ CAN của hãng ("qg.canbus", com.qinggan.canbus.service): trạng thái điều hoà,
 * nhiệt độ ngoài trời, trạng thái nổ máy. Không gửi lệnh nào xuống xe.
 *
 * Mã lệnh và thứ tự dữ liệu lấy từ thư viện của hãng (ICanBusService / AirCondition trong app Điều hoà,
 * com.qinggan.app.vehicle). Máy không có dịch vụ này (máy ảo) thì mọi hàm trả về null / giá trị lỗi.
 */
final class CarInfo {
    private static final String SERVICE = "qg.canbus";
    private static final String DESC = "com.qinggan.canbus.ICanBusService";
    private static final int TX_AMBIENT = 7, TX_AIR = 30, TX_ACC = 63, TX_GEAR = 6;
    static final int UNKNOWN = Integer.MIN_VALUE;
    static final int CIRC_OUTER = 1, CIRC_INNER = 2, CIRC_AUTO = 255;

    /** Trạng thái điều hoà đọc được. */
    static final class Air {
        boolean power;        // ac_power_switch == 1
        boolean ac;           // máy nén (nút A/C)
        int windSpeed;        // 0..8
        float temperature;    // nhiệt độ đặt, độ C (16 = LO, 32 = HI)
        float insideTemp, outsideTemp;
        /** Kiểu lấy gió (airCirculationMode): 1 = gió ngoài, 2 = gió trong, 255 = tự động, 0 / 3 = không rõ. */
        int circulation;

        @Override public String toString() {
            return "power=" + power + " ac=" + ac + " wind=" + windSpeed + " temp=" + temperature
                    + " in=" + insideTemp + " out=" + outsideTemp;
        }
    }

    private CarInfo() {}

    private static volatile IBinder cached;

    /** Nhớ mối nối tới dịch vụ xe (2026-11-27): trước đây MỖI lần đọc (4 lần / giây lúc xem số) lại tra ServiceManager. */
    private static IBinder service() {
        IBinder b = cached;
        if (b != null && b.isBinderAlive()) return b;
        try {
            b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, SERVICE);
        } catch (Exception e) {
            b = null;
        }
        cached = b;
        return b;
    }

    /** Nhiệt độ ngoài trời (độ C) như dòng "Outside" của hãng; UNKNOWN nếu không đọc được. */
    static int outsideTemperature() {
        Parcel r = call(TX_AMBIENT);
        if (r == null) return UNKNOWN;
        try { return r.readInt(); } finally { r.recycle(); }
    }

    // ---- Đèn pha (2026-11-27, đọc từ mã của hãng, CHƯA xác nhận trên xe; chỉ đọc) ----
    // Nguồn 1: dịch vụ tín hiệu xe "qg.carsignal", lệnh 40 getHeadLampStatus (đèn pha riêng; 41 là đèn định vị).
    // Nguồn 2 (dự phòng): "qg.canbus" lệnh 5 getLightStatus → trường headLight (ô thứ 14) — trên dòng xe này trường đó
    // gộp 2 bit đèn nên có thể sáng cả khi chỉ bật đèn định vị.
    private static volatile IBinder signal;
    static volatile int lastHeadLamp = UNKNOWN, lastCanHead = UNKNOWN; // để ghi nhật ký / xem lại trên xe

    /** Đèn pha đang bật? null nếu không đọc được. */
    static Boolean headlightsOn() {
        int a = UNKNOWN, b = UNKNOWN;
        try {
            IBinder s = signal;
            if (s == null || !s.isBinderAlive())
                signal = s = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "qg.carsignal");
            if (s != null) {
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try {
                    d.writeInterfaceToken("com.qinggan.carsignal.ICarSignalService");
                    s.transact(40, d, r, 0);
                    r.readException();
                    a = r.readInt();
                } finally { d.recycle(); r.recycle(); }
            }
        } catch (Exception e) { a = UNKNOWN; }
        Parcel r = call(5);
        if (r != null) {
            try {
                if (r.readInt() != 0) { for (int i = 0; i < 13; i++) r.readInt(); b = r.readInt(); }
            } catch (RuntimeException e) { b = UNKNOWN; } finally { r.recycle(); }
        }
        if (a != lastHeadLamp || b != lastCanHead) android.util.Log.i("CarHomeLights", "đèn pha: carsignal=" + a + " canbus=" + b);
        lastHeadLamp = a;
        lastCanHead = b;
        // Sửa 27/11 sau khi thử trên xe: qg.carsignal luôn trả 0 trên xe này (không được cấp dữ liệu) nên trước đây che mất
        // nguồn canbus. Giờ nguồn nào báo có đèn thì coi là có đèn. Xe chỉ báo MỘT tín hiệu (headLight), bật từ nấc đèn
        // định vị; dippedBeam / mainBeam luôn 0 → không tách được đèn pha riêng (chủ xe đồng ý: sáng từ nấc định vị).
        if (a > 0 || b > 0) return true;
        if ((a != UNKNOWN && a >= 0) || (b != UNKNOWN && b >= 0)) return false;
        return null;
    }

    /** Xe đang nổ máy / bật ACC (app Điều hoà của hãng từ chối thao tác khi tắt). null nếu không đọc được. */
    static Boolean accOn() {
        Parcel r = call(TX_ACC);
        if (r == null) return null;
        try { return r.readInt() != 0; } finally { r.recycle(); }
    }

    /**
     * Trạng thái nguồn do máy giải trí tự xét (qg.carsignal lệnh 34 getVoltageState): 0 bình thường, 1 thấp, 2 cao, 3 rất thấp,
     * 4 rất cao; -1 nếu không đọc được. Không phải số vôn.
     */
    static int voltageState() {
        try {
            IBinder s = signal;
            if (s == null || !s.isBinderAlive())
                signal = s = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "qg.carsignal");
            if (s == null) return -1;
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken("com.qinggan.carsignal.ICarSignalService");
                s.transact(34, d, r, 0);
                r.readException();
                return r.readInt();
            } finally { d.recycle(); r.recycle(); }
        } catch (Throwable e) { return -1; }
    }

    /** Chỉ để thử trên máy ảo: tốc độ giả (km/h), -1 = không thử. (Trước 28/11 nằm ở SpeedLimitWatcher, đã gỡ.) */
    static volatile int testSpeed = -1;

    /** Tốc độ xe (km/h) từ CAN, lệnh 26 getVehicleSpeed (đọc trên xe 2026-11-23: trả int); UNKNOWN nếu không đọc được. */
    static int speedKmh() {
        Parcel r = call(26);
        if (r == null) return UNKNOWN;
        try { return r.readInt(); } catch (RuntimeException e) { return UNKNOWN; } finally { r.recycle(); }
    }

    /** Số đang vào (GearState của hãng): P, R, N, D, (Battery), SPORT = gạt cần sang ngang khi ở D. */
    static final int GEAR_P = 0, GEAR_R = 1, GEAR_N = 2, GEAR_D = 3, GEAR_SPORT = 5;

    /** Đọc số đang vào; UNKNOWN nếu không đọc được. Trả lời: [có dữ liệu][thứ tự enum][giá trị]. */
    static int gear() {
        Parcel r = call(TX_GEAR);
        if (r == null) return UNKNOWN;
        try {
            if (r.readInt() == 0) return UNKNOWN;
            r.readInt();            // thứ tự trong enum
            return r.readInt();     // value (P=0, R=1, N=2, D=3, Battery=4, Sport=5)
        } catch (RuntimeException e) {
            return UNKNOWN;
        } finally {
            r.recycle();
        }
    }

    /** Đọc trạng thái điều hoà; null nếu không có dịch vụ hoặc lỗi. Thứ tự đọc khớp AirCondition.createFromParcel. */
    static Air air() {
        Parcel r = call(TX_AIR);
        if (r == null) return null;
        try {
            if (r.readInt() == 0) return null;   // null từ phía hãng
            Air a = new Air();
            r.readInt();                          // airSWStatus
            a.ac = r.readInt() == 1;              // airACStatus
            for (int i = 0; i < 7; i++) r.readInt(); // highWind, lowWind, DUAL, maxFront, rearLight, supply, displaySW
            a.windSpeed = r.readInt();            // airWindSpeed
            a.temperature = r.readFloat();        // airLeftTemperature
            r.readFloat();                        // right
            r.readFloat();                        // rear
            a.circulation = r.readInt();          // airCirculationMode (đọc trên xe 2026-11-23: 2 = gió trong)
            for (int i = 0; i < 19; i++) r.readInt(); // .. IGN_ON (còn 19 số nguyên)
            a.insideTemp = r.readFloat();         // airTempInCar
            a.outsideTemp = r.readFloat();        // airTempOutCar
            r.readInt();                          // ions_state
            r.readInt();                          // ions_switch
            a.power = r.readInt() == 1;           // ac_power_switch
            return a;
        } catch (RuntimeException e) {
            return null;
        } finally {
            r.recycle();
        }
    }

    /**
     * Xăng còn lại (27/11, chủ xe duyệt đưa lên ô trống): {phần trăm, km còn đi được}; số nào không đọc được thì NaN; cả hai không
     * được thì null. getFuelLevel = lệnh 9 → FuelLevel{capacity I, remain I, percentage F, …}; getOdometer = lệnh 1 →
     * Odometer{canTravel F, …} (đọc trên xe 27/11: 78–79 %, 512–523 km).
     */
    static float[] fuel() {
        float pct = Float.NaN, km = Float.NaN;
        Parcel r = call(9);
        if (r != null) try {
            if (r.readInt() != 0) { r.readInt(); r.readInt(); float p = r.readFloat(); if (p > 0 && p <= 100) pct = p; }
        } catch (RuntimeException ignored) { } finally { r.recycle(); }
        r = call(1);
        if (r != null) try {
            if (r.readInt() != 0) { float k = r.readFloat(); if (k > 0 && k < 2000) km = k; }
        } catch (RuntimeException ignored) { } finally { r.recycle(); }
        return Float.isNaN(pct) && Float.isNaN(km) ? null : new float[]{pct, km};
    }

    /** Gọi một lệnh ĐỌC không tham số; trả về phần trả lời đã qua readException, hoặc null. */
    private static Parcel call(int code) {
        IBinder s = service();
        if (s == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            long t0 = android.os.SystemClock.uptimeMillis();
            s.transact(code, d, r, 0);
            long ms = android.os.SystemClock.uptimeMillis() - t0;
            if (ms >= 15) android.util.Log.w("CarHomeLag", "dịch vụ xe trả lời chậm: lệnh " + code + " mất " + ms + " ms"
                    + (android.os.Looper.myLooper() == android.os.Looper.getMainLooper() ? " (luồng chính!)" : ""));
            r.readException();
            return r;
        } catch (Exception e) {
            r.recycle();
            return null;
        } finally {
            d.recycle();
        }
    }
}
