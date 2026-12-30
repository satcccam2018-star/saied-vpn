// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;

/**
 * "Thông số xe" (2026-11-28, chủ xe duyệt 5 ảnh mẫu): ghi vòng tua máy, nhiên liệu, điện áp ắc quy theo chuyến / giờ, để màn
 * StatsActivity vẽ biểu đồ theo chuyến, ngày, tuần, tháng, năm. CHỈ ĐỌC / NGHE dịch vụ của xe, không gửi lệnh nào xuống xe.
 *
 * Nguồn (đọc từ mã VehicleService của hãng, dòng baic/c62x — CHƯA kiểm trên xe thật):
 *  - Vòng tua: hàm hỏi getEngineSpeed luôn trả 0 trên dòng xe này; số thật chỉ tới qua tin báo cho app đã đăng ký
 *    (ICanBusService.addCallback = lệnh 28, như TireWatch): ICanBusServiceCallback.onEngineSpeedChanged(int) = lệnh 13; -9999 = không hợp lệ.
 *  - Nhiên liệu: xe KHÔNG có mức tiêu hao tức thời. Có % xăng trong bình (onFuelLevelChanged = lệnh 17, và hàm hỏi lệnh 9 đã chạy
 *    trên xe 27/11) + mức tiêu hao trung bình của đồng hồ. Số lít đã dùng = phần % xăng TỤT đi × dung tích bình (bước 1 % ≈ 0,5 lít).
 *  - Điện áp: getBatteryState của dòng xe này trả rỗng → thử lần lượt tin báo onBatteryStateChanged (lệnh 26), các tệp
 *    /sys/class/power_supply/&#42;/voltage_now, tin pin của Android; chỉ nhận số trong khoảng 9–16,5 V. Không nguồn nào có → màn hình
 *    ghi rõ "xe chưa cho đọc điện áp" (không bịa số). Lệnh thử "statsprobe" ghi mọi số thô ra nhật ký CarHomeStats.
 *
 * Lưu (files/stats, vài chục KB / tháng): mỗi GIỜ một dòng trong tệp tháng "yyyy-MM.csv"; giờ đang chạy ở "cur.txt" (ghi lại mỗi
 * phút); mỗi CHUYẾN một tệp trong "trips/" (10 giây một dòng), giữ 300 chuyến gần nhất.
 */
final class CarStats {
    static final String TAG = "CarHomeStats";
    static final int[] BAND_TOP = {1000, 2000, 3000}; // dải tua: < 1000 (không tải), 1000–2000, 2000–3000, > 3000
    private static final long TICK_MS = 2000, TRIP_GAP_MS = 3 * 60_000, SAVE_MS = 60_000;
    private static final int RUN_RPM = 300, KEEP_TRIPS = 300;
    private static final long TRIP_SAMPLE_MS = 10_000;
    private static final float DEFAULT_TANK_L = 48f; // BEIJING U5 Plus (chủ xe sửa được: prefs "tank_l")

    /** Số liệu gộp của một khoảng (giờ / ngày / tháng…). */
    static final class Agg {
        final long[] band = new long[4];   // giây máy chạy ở từng dải tua
        long rpmSum, rpmN;
        int rpmMax, trips;
        double km, lit;
        float vMin = Float.NaN, vMax = Float.NaN, vRest = Float.NaN; // vRest: thấp nhất lúc máy chưa nổ

        long seconds() { return band[0] + band[1] + band[2] + band[3]; }
        int rpmAvg() { return rpmN > 0 ? (int) (rpmSum / rpmN) : 0; }
        boolean empty() { return seconds() == 0 && Float.isNaN(vRest) && Float.isNaN(vMin); }

        void volt(float v, boolean running) {
            if (running) { vMin = Float.isNaN(vMin) ? v : Math.min(vMin, v); vMax = Float.isNaN(vMax) ? v : Math.max(vMax, v); }
            else vRest = Float.isNaN(vRest) ? v : Math.min(vRest, v);
        }

        void add(Agg o) {
            for (int i = 0; i < 4; i++) band[i] += o.band[i];
            rpmSum += o.rpmSum; rpmN += o.rpmN; rpmMax = Math.max(rpmMax, o.rpmMax); trips += o.trips; km += o.km; lit += o.lit;
            if (!Float.isNaN(o.vMin)) vMin = Float.isNaN(vMin) ? o.vMin : Math.min(vMin, o.vMin);
            if (!Float.isNaN(o.vMax)) vMax = Float.isNaN(vMax) ? o.vMax : Math.max(vMax, o.vMax);
            if (!Float.isNaN(o.vRest)) vRest = Float.isNaN(vRest) ? o.vRest : Math.min(vRest, o.vRest);
        }

        String line(int key) {
            return String.format(Locale.US, "%d,%d,%d,%d,%d,%d,%d,%d,%.3f,%.3f,%s,%s,%s,%d", key, band[0], band[1], band[2], band[3],
                    rpmSum, rpmN, rpmMax, km, lit, f(vMin), f(vMax), f(vRest), trips);
        }

        private static String f(float v) { return Float.isNaN(v) ? "" : String.format(Locale.US, "%.2f", v); }
        private static float pf(String s) { return s.isEmpty() ? Float.NaN : Float.parseFloat(s); }

        /** Đọc một dòng; trả khoá yyyyMMddHH hoặc -1 nếu dòng hỏng. */
        int parse(String s) {
            try {
                String[] a = s.split(",", -1);
                if (a.length < 14) return -1;
                for (int i = 0; i < 4; i++) band[i] = Long.parseLong(a[1 + i]);
                rpmSum = Long.parseLong(a[5]); rpmN = Long.parseLong(a[6]); rpmMax = Integer.parseInt(a[7]);
                km = Double.parseDouble(a[8]); lit = Double.parseDouble(a[9]);
                vMin = pf(a[10]); vMax = pf(a[11]); vRest = pf(a[12]); trips = Integer.parseInt(a[13]);
                return Integer.parseInt(a[0]);
            } catch (RuntimeException e) { return -1; }
        }
    }

    // ---------- Số đang đọc (cập nhật từ luồng binder / luồng ghi) ----------
    static volatile int rpm = 0;                 // vòng/phút gần nhất xe báo
    static volatile long rpmAt;                  // uptime lúc nhận
    static volatile float fuelPct = Float.NaN, avgCons = Float.NaN, volt = Float.NaN, tankL = DEFAULT_TANK_L;
    static volatile String voltSource = "chưa có";
    static volatile int voltState = -1;          // carsignal getVoltageState: 0 bình thường, 1 thấp, 2 cao, 3 rất thấp, 4 rất cao
    /** Chỉ để thử trên máy ảo (lệnh "statsfake live"): vòng tua / điện áp / % xăng giả; -1 / NaN = không thử. */
    static volatile int testRpm = -1;
    static volatile float testVolt = Float.NaN, testFuel = Float.NaN;

    private static CarStats inst;
    private final Context ctx;
    private final File dir, tripDir;
    private final HandlerThread thread = new HandlerThread("CarHomeStats");
    private final Handler h;
    private Agg cur = new Agg();
    private int curKey;
    private long lastTickWall, lastSave, lastRunWall;
    private boolean inTrip;
    private File tripFile;
    private long tripStart;
    private double tripLit;
    private int tick, sRpmSum, sRpmN, sRpmMax;
    private float lastPct = Float.NaN, restV = Float.NaN;
    private int logged, slowLogged;
    private long lastSampleWall;
    private IBinder can;
    private boolean registered, destroyed;

    static CarStats get() { return inst; }

    static synchronized void start(Context c) {
        if (inst == null) inst = new CarStats(c.getApplicationContext());
    }

    static synchronized void stop() {
        if (inst != null) { inst.destroy(); inst = null; }
    }

    static File dir(Context c) { return new File(c.getFilesDir(), "stats"); }

    private CarStats(Context c) {
        ctx = c;
        dir = dir(c);
        tripDir = new File(dir, "trips");
        tripDir.mkdirs();
        tankL = c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getFloat("tank_l", DEFAULT_TANK_L);
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(() -> { loadCur(); register(); tickRun.run(); });
        startKernVolt();
    }

    private void destroy() {
        destroyed = true;
        Process kp = kernLog;
        if (kp != null) kp.destroy();
        h.post(() -> {
            h.removeCallbacksAndMessages(null);
            save();
            IBinder b = can;
            if (b != null && registered) {
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try { d.writeInterfaceToken(DESC); d.writeStrongBinder(cb); b.transact(TX_REMOVE, d, r, 0); }
                catch (Throwable ignored) { } finally { d.recycle(); r.recycle(); }
            }
            thread.quitSafely();
        });
    }

    // ---------- Nghe dịch vụ CAN của xe (chỉ đăng ký nghe) ----------
    private static final String SVC = "qg.canbus", DESC = "com.qinggan.canbus.ICanBusService", CB_DESC = "com.qinggan.canbus.ICanBusServiceCallback";
    private static final int TX_ADD = 28, TX_REMOVE = 29, CB_RPM = 13, CB_FUEL = 17, CB_CONS = 23, CB_BATTERY = 26;

    private final Binder cb = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) { if (reply != null) reply.writeString(CB_DESC); return true; }
            try {
                if (code == CB_RPM) {
                    data.enforceInterface(CB_DESC);
                    int v = data.readInt();
                    rpm = v < 0 || v > 9000 ? 0 : v;
                    rpmAt = SystemClock.uptimeMillis();
                    if (logged < 40) { logged++; Log.i(TAG, "xe báo vòng tua = " + v); }
                } else if (code == CB_FUEL) {
                    data.enforceInterface(CB_DESC);
                    if (data.readInt() == 0) return true;
                    int cap = data.readInt(), remain = data.readInt();
                    float pct = data.readFloat();
                    data.readInt(); // isFuelShortage
                    float inst = data.readFloat(), avg = data.readFloat();
                    if (pct > 0 && pct <= 100) fuelPct = pct;
                    if (avg > 0 && avg < 40) avgCons = avg;
                    if (cap > 20 && cap < 120) tankL = cap;
                    if (logged < 40) { logged++; Log.i(TAG, "xe báo xăng: bình=" + cap + " còn=" + remain + " %=" + pct + " tức thời=" + inst + " TB=" + avg); }
                } else if (code == CB_BATTERY) {
                    data.enforceInterface(CB_DESC);
                    if (data.readInt() == 0) return true;
                    int level = data.readInt(), value = data.readInt();
                    Log.i(TAG, "xe báo ắc quy: mức=" + level + " số thô=" + value);
                    for (float k : new float[]{0.1f, 0.01f, 0.02f, 0.001f}) { // chưa biết đơn vị: nhận hệ số nào cho ra 9–16,5 V
                        float v = value * k;
                        if (v >= 9 && v <= 16.5f) { canVolt = v; canVoltAt = SystemClock.uptimeMillis(); break; }
                    }
                } else if (code == CB_CONS && logged < 40) {
                    data.enforceInterface(CB_DESC);
                    logged++;
                    Log.i(TAG, "xe báo tiêu hao (số thô) = " + data.readInt());
                }
            } catch (Throwable e) { Log.w(TAG, "đọc tin của xe lỗi (lệnh " + code + "): " + e); }
            return true;
        }
    };
    private static volatile float canVolt = Float.NaN;
    private static volatile long canVoltAt;
    /**
     * 29/11 (chủ xe: "tìm cách làm điện áp ắc quy đi"): MCU của máy giải trí gửi điện áp ắc quy cho nhân Linux, nhân ghi
     * "cis_mcu_recv_handler>>battery_state: 00 05 61" (byte 2–3 = điện áp × 100 → 13,77 V). Dòng này có trong nhật ký nhân mà
     * logcat đọc được (-b kernel) với quyền READ_LOGS Car Home đã có — không cần root. MCU chỉ gửi khi điện áp đổi (nổ máy,
     * tắt máy, sạc…), nên giữ số cuối cùng; đo trên xe 29/11: tắt máy 12,60 V, nổ máy 13,77 V.
     */
    private static volatile float kernVolt = Float.NaN;
    private static volatile long kernVoltAt;
    private volatile Process kernLog;
    private static final java.util.regex.Pattern BATT = java.util.regex.Pattern.compile("battery_state:\\s*([0-9a-fA-F]{2})\\s+([0-9a-fA-F]{2})\\s+([0-9a-fA-F]{2})");

    /** Đọc một dòng nhật ký nhân; có điện áp hợp lệ thì nhớ lại. */
    static boolean kernLine(String s) {
        java.util.regex.Matcher m = BATT.matcher(s);
        if (!m.find()) return false;
        float v = ((Integer.parseInt(m.group(2), 16) << 8) | Integer.parseInt(m.group(3), 16)) / 100f;
        if (v < 9 || v > 16.5f) return false;
        kernVolt = v;
        kernVoltAt = SystemClock.uptimeMillis();
        return true;
    }

    /** Luồng phụ: lấy số cuối trong nhật ký nhân rồi theo dõi dòng mới (tiến trình logcat ngủ chờ, rất nhẹ). */
    private void startKernVolt() {
        Thread t = new Thread(() -> {
            int fails = 0;
            while (!destroyed && fails < 5) {
                try {
                    Process d = new ProcessBuilder("logcat", "-b", "kernel", "-d").redirectErrorStream(true).start();
                    try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(d.getInputStream()))) {
                        String s; while ((s = r.readLine()) != null) kernLine(s);
                    }
                    if (!Float.isNaN(kernVolt)) Log.i(TAG, "điện áp ắc quy (MCU, nhật ký nhân): " + kernVolt + " V");
                    Process p = new ProcessBuilder("logcat", "-b", "kernel", "-T", "1").redirectErrorStream(true).start();
                    kernLog = p;
                    try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                        String s; while ((s = r.readLine()) != null && !destroyed) kernLine(s);
                    }
                } catch (Throwable e) { Log.w(TAG, "đọc nhật ký nhân lỗi: " + e); }
                fails++;
                try { Thread.sleep(10_000); } catch (InterruptedException e) { return; }
            }
        }, "CarHomeVolt");
        t.setDaemon(true);
        t.start();
    }

    private final IBinder.DeathRecipient death = new IBinder.DeathRecipient() {
        @Override public void binderDied() { h.post(() -> { registered = false; can = null; h.postDelayed(CarStats.this::register, 30_000); }); }
    };

    private void register() {
        if (destroyed || registered) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SVC);
            if (b == null) { Log.i(TAG, "không có dịch vụ " + SVC + " (máy ảo?) — chỉ ghi số thử"); return; }
            d.writeInterfaceToken(DESC);
            d.writeStrongBinder(cb);
            b.transact(TX_ADD, d, r, 0);
            r.readException();
            can = b;
            registered = true;
            try { b.linkToDeath(death, 0); } catch (Exception ignored) { }
            Log.i(TAG, "đã đăng ký nghe vòng tua / xăng / ắc quy từ " + SVC);
        } catch (Throwable e) {
            Log.w(TAG, "đăng ký nghe lỗi: " + e + " → thử lại sau 30 giây");
            h.postDelayed(this::register, 30_000);
        } finally { d.recycle(); r.recycle(); }
    }

    // ---------- Điện áp ----------
    private File voltFile;
    private boolean voltScanned;

    /** Điện áp ắc quy (V) hoặc NaN. Thứ tự: số thử → tin CAN → tệp hệ thống → tin pin Android. */
    private float readVolt() {
        if (!Float.isNaN(testVolt)) { voltSource = "lệnh thử"; return testVolt; }
        if (!Float.isNaN(canVolt) && SystemClock.uptimeMillis() - canVoltAt < 60_000) { voltSource = "tin CAN của xe"; return canVolt; }
        if (!Float.isNaN(kernVolt)) { voltSource = "MCU (nhật ký nhân)"; return kernVolt; }
        if (!voltScanned) {
            voltScanned = true;
            File[] ps = new File("/sys/class/power_supply").listFiles();
            if (ps != null) for (File p : ps) {
                File f = new File(p, "voltage_now");
                float v = sysVolt(f);
                Log.i(TAG, "dò điện áp: " + f + " → " + v);
                if (v >= 9 && v <= 16.5f && voltFile == null) voltFile = f;
            }
        }
        if (voltFile != null) {
            float v = sysVolt(voltFile);
            if (v >= 9 && v <= 16.5f) { voltSource = voltFile.getParentFile().getName(); return v; }
        }
        try {
            Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            float v = i == null ? 0 : i.getIntExtra("voltage", 0) / 1000f;
            if (v >= 9 && v <= 16.5f) { voltSource = "pin Android"; return v; }
        } catch (Throwable ignored) { }
        voltSource = "xe chưa cho đọc";
        return Float.NaN;
    }

    private static float sysVolt(File f) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            double v = Double.parseDouble(r.readLine().trim());
            return (float) (v > 100_000 ? v / 1e6 : v > 100 ? v / 1e3 : v); // µV / mV / V
        } catch (Throwable e) { return Float.NaN; }
    }

    // ---------- Vòng ghi 2 giây ----------
    private static int hourKey(long wall) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(wall);
        return c.get(Calendar.YEAR) * 1_000_000 + (c.get(Calendar.MONTH) + 1) * 10_000 + c.get(Calendar.DAY_OF_MONTH) * 100 + c.get(Calendar.HOUR_OF_DAY);
    }

    private final Runnable tickRun = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            long t0 = SystemClock.uptimeMillis();
            try { tick(); } catch (Throwable e) { Log.w(TAG, "ghi lỗi: " + e); }
            long took = SystemClock.uptimeMillis() - t0;
            if (took > 500 && slowLogged++ < 20) Log.w(TAG, "một nhịp ghi mất " + took + " ms (dịch vụ xe trả lời chậm?)");
            h.postDelayed(this, TICK_MS);
        }
    };

    private void tick() {
        long wall = System.currentTimeMillis();
        boolean enabled = Features.on(ctx, Features.STATS);
        // Máy giải trí vừa ngủ dậy / đồng hồ nhảy: coi như lần đo trước đã cũ
        if (lastTickWall != 0 && Math.abs(wall - lastTickWall) > 30_000) { if (inTrip && wall - lastRunWall > TRIP_GAP_MS) endTrip(); }
        double dt = lastTickWall == 0 || Math.abs(wall - lastTickWall) > 30_000 ? 0 : (wall - lastTickWall) / 1000.0;
        lastTickWall = wall;
        int key = hourKey(wall);
        if (key != curKey) { flushHour(); curKey = key; }
        if (!enabled) { if (inTrip) endTrip(); return; }

        tick++;
        int r = testRpm >= 0 ? testRpm : rpm;
        if (testRpm < 0 && r > 0 && tick % 3 == 0) { // xe chỉ báo khi tua ĐỔI; tắt máy có thể không báo 0 → 6 giây hỏi ACC một lần
            Boolean acc = CarInfo.accOn();
            if (acc != null && !acc) r = rpm = 0;
        }
        boolean running = r >= RUN_RPM;
        float v = readVolt();
        volt = v;
        if (tick % 15 == 0 && registered) pollSlow(); // máy không có dịch vụ xe (máy ảo): mỗi lần tra tên dịch vụ chờ vài giây → bỏ
        float pct = !Float.isNaN(testFuel) ? testFuel : fuelPct;

        if (!Float.isNaN(v)) { cur.volt(v, running); if (!running) restV = v; }
        if (running) {
            lastRunWall = wall;
            if (!inTrip) startTrip(wall);
            int b = r < BAND_TOP[0] ? 0 : r < BAND_TOP[1] ? 1 : r < BAND_TOP[2] ? 2 : 3;
            long sec = Math.round(dt);
            cur.band[b] += sec;
            cur.rpmSum += (long) r * sec; cur.rpmN += sec; cur.rpmMax = Math.max(cur.rpmMax, r);
            int sp = CarInfo.testSpeed >= 0 ? CarInfo.testSpeed : CarInfo.speedKmh();
            if (sp > 0 && sp < 260) cur.km += sp * dt / 3600.0;
            // Xăng: cộng phần % TỤT; tăng ≥ 3 % = vừa đổ xăng; dao động nhỏ (xăng sóng sánh) bỏ qua
            if (!Float.isNaN(pct)) {
                if (Float.isNaN(lastPct) || pct > lastPct + 3) lastPct = pct;
                else if (pct < lastPct - 0.5f) { double l = (lastPct - pct) * tankL / 100.0; cur.lit += l; tripLit += l; lastPct = pct; }
            }
            sRpmSum += r; sRpmN++; sRpmMax = Math.max(sRpmMax, r);
            if (wall - lastSampleWall >= TRIP_SAMPLE_MS) { lastSampleWall = wall; tripSample(wall, sp, v); } // theo giờ thật, không theo số nhịp
        } else {
            if (!Float.isNaN(pct) && (Float.isNaN(lastPct) || pct > lastPct + 3)) lastPct = pct;
            if (inTrip && wall - lastRunWall > TRIP_GAP_MS) endTrip();
        }
        if (wall - lastSave > SAVE_MS || wall < lastSave) save();
    }

    /** Số ít đổi (30 giây một lần): % xăng bằng hàm hỏi (đã chạy trên xe 27/11), trạng thái điện áp của máy giải trí. */
    private void pollSlow() {
        float[] f = CarInfo.fuel();
        if (f != null && !Float.isNaN(f[0])) fuelPct = f[0];
        voltState = CarInfo.voltageState();
    }

    private void startTrip(long wall) {
        inTrip = true;
        tripStart = wall;
        tripLit = 0;
        lastSampleWall = wall;
        sRpmSum = sRpmN = sRpmMax = 0;
        cur.trips++;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(wall);
        tripFile = new File(tripDir, String.format(Locale.US, "%04d%02d%02d-%02d%02d%02d.csv", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND)));
        append(tripFile, "#start=" + wall + "\n" + (Float.isNaN(restV) ? "" : "#rest=" + String.format(Locale.US, "%.2f", restV) + "\n"));
        Log.i(TAG, "bắt đầu chuyến " + tripFile.getName() + " · ắc quy lúc nghỉ " + restV + " V (" + voltSource + ")");
        String[] old = tripDir.list();
        if (old != null && old.length > KEEP_TRIPS) { Arrays.sort(old); for (int i = 0; i < old.length - KEEP_TRIPS; i++) new File(tripDir, old[i]).delete(); }
    }

    private void tripSample(long wall, int speed, float v) {
        if (sRpmN == 0) return;
        if (tripFile != null) append(tripFile, String.format(Locale.US, "%d,%d,%d,%d,%.3f,%s\n", (wall - tripStart) / 1000, sRpmSum / sRpmN, sRpmMax,
                Math.max(0, speed), tripLit, Float.isNaN(v) ? "" : String.format(Locale.US, "%.2f", v)));
        sRpmSum = sRpmN = sRpmMax = 0;
    }

    private void endTrip() {
        Log.i(TAG, "hết chuyến " + (tripFile == null ? "" : tripFile.getName()));
        inTrip = false;
        tripFile = null;
        save();
    }

    // ---------- Tệp ----------
    private static void append(File f, String s) {
        try (FileWriter w = new FileWriter(f, true)) { w.write(s); } catch (Throwable e) { Log.w(TAG, "ghi " + f.getName() + " lỗi: " + e); }
    }

    static File monthFile(File dir, int key) { return new File(dir, String.format(Locale.US, "%04d-%02d.csv", key / 1_000_000, key / 10_000 % 100)); }

    private void loadCur() {
        curKey = hourKey(System.currentTimeMillis());
        File f = new File(dir, "cur.txt");
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            Agg a = new Agg();
            int k = a.parse(r.readLine());
            if (k == curKey) cur = a;
            else if (k > 0 && !a.empty()) append(monthFile(dir, k), a.line(k) + "\n");
        } catch (Throwable ignored) { }
        f.delete();
    }

    private void save() {
        lastSave = System.currentTimeMillis();
        if (cur.empty()) return;
        try (FileWriter w = new FileWriter(new File(dir, "cur.txt"), false)) { w.write(cur.line(curKey) + "\n"); } catch (Throwable e) { Log.w(TAG, "lưu lỗi: " + e); }
    }

    private void flushHour() {
        if (curKey != 0 && !cur.empty()) append(monthFile(dir, curKey), cur.line(curKey) + "\n");
        new File(dir, "cur.txt").delete();
        cur = new Agg();
    }

    /** Màn Thông số xe sắp đọc tệp: ghi số của giờ đang chạy ra đĩa trước. */
    static void flushNow() {
        CarStats s = inst;
        if (s == null) return;
        final Object lock = new Object();
        final boolean[] done = {false};
        s.h.post(() -> { s.save(); synchronized (lock) { done[0] = true; lock.notifyAll(); } });
        synchronized (lock) { try { if (!done[0]) lock.wait(300); } catch (InterruptedException ignored) { } }
    }

    // ---------- Đọc cho màn hình ----------
    /** Mọi dòng giờ của một tháng (cả giờ đang chạy), khoá yyyyMMddHH tăng dần không bắt buộc. */
    static void readMonth(Context c, int year, int month, ArrayList<Integer> keys, ArrayList<Agg> out) {
        File d = dir(c);
        File f = new File(d, String.format(Locale.US, "%04d-%02d.csv", year, month));
        readLines(f, year, month, keys, out);
        readLines(new File(d, "cur.txt"), year, month, keys, out);
    }

    private static void readLines(File f, int year, int month, ArrayList<Integer> keys, ArrayList<Agg> out) {
        if (!f.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String s;
            while ((s = r.readLine()) != null) {
                Agg a = new Agg();
                int k = a.parse(s);
                if (k > 0 && k / 1_000_000 == year && k / 10_000 % 100 == month) { keys.add(k); out.add(a); }
            }
        } catch (Throwable e) { Log.w(TAG, "đọc " + f.getName() + " lỗi: " + e); }
    }

    /** Tên tệp các chuyến, cũ → mới. */
    static String[] trips(Context c) {
        String[] a = new File(dir(c), "trips").list((d, n) -> n.endsWith(".csv"));
        if (a == null) return new String[0];
        Arrays.sort(a);
        return a;
    }

    /** Một chuyến đã đọc: các mẫu 10 giây. */
    static final class Trip {
        long start;
        float rest = Float.NaN;
        int n;
        int[] sec = new int[64], rpm = new int[64], rpmMax = new int[64], kmh = new int[64];
        float[] lit = new float[64], volt = new float[64];

        int duration() { return n == 0 ? 0 : sec[n - 1]; }
        double km() { double k = 0; for (int i = 1; i < n; i++) k += kmh[i] * (sec[i] - sec[i - 1]) / 3600.0; return k; }
    }

    static Trip readTrip(Context c, String name) {
        Trip t = new Trip();
        try (BufferedReader r = new BufferedReader(new FileReader(new File(new File(dir(c), "trips"), name)))) {
            String s;
            while ((s = r.readLine()) != null) {
                if (s.startsWith("#start=")) { t.start = Long.parseLong(s.substring(7)); continue; }
                if (s.startsWith("#rest=")) { t.rest = Float.parseFloat(s.substring(6)); continue; }
                String[] a = s.split(",", -1);
                if (a.length < 6) continue;
                if (t.n == t.sec.length) {
                    int m = t.n * 2;
                    t.sec = Arrays.copyOf(t.sec, m); t.rpm = Arrays.copyOf(t.rpm, m); t.rpmMax = Arrays.copyOf(t.rpmMax, m);
                    t.kmh = Arrays.copyOf(t.kmh, m); t.lit = Arrays.copyOf(t.lit, m); t.volt = Arrays.copyOf(t.volt, m);
                }
                t.sec[t.n] = Integer.parseInt(a[0]); t.rpm[t.n] = Integer.parseInt(a[1]); t.rpmMax[t.n] = Integer.parseInt(a[2]);
                t.kmh[t.n] = Integer.parseInt(a[3]); t.lit[t.n] = Float.parseFloat(a[4]); t.volt[t.n] = a[5].isEmpty() ? Float.NaN : Float.parseFloat(a[5]);
                t.n++;
            }
        } catch (Throwable e) { Log.w(TAG, "đọc chuyến " + name + " lỗi: " + e); }
        return t;
    }

    // ---------- Thử trên máy ảo ----------
    /** Lệnh thử "statsprobe": ghi mọi số đang đọc ra nhật ký (dùng lần đầu nối xe để kiểm nguồn). */
    static void probe(Context c) {
        CarStats s = inst;
        Log.i(TAG, "DÒ: vòng tua=" + rpm + " (nhận " + (rpmAt == 0 ? "chưa lần nào" : (SystemClock.uptimeMillis() - rpmAt) / 1000 + " giây trước") + ") · xăng %=" + fuelPct
                + " · tiêu hao TB=" + avgCons + " · bình=" + tankL + " L · điện áp=" + volt + " V (" + voltSource + ") · trạng thái điện áp của máy=" + CarInfo.voltageState()
                + " · ACC=" + CarInfo.accOn() + " · tốc độ=" + CarInfo.speedKmh() + " · đang ghi=" + (s != null) + " · đã đăng ký=" + (s != null && s.registered));
        File[] ps = new File("/sys/class/power_supply").listFiles();
        if (ps != null) for (File p : ps) Log.i(TAG, "DÒ: " + p + "/voltage_now → " + sysVolt(new File(p, "voltage_now")));
        try {
            Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            Log.i(TAG, "DÒ: pin Android voltage=" + (i == null ? "?" : i.getIntExtra("voltage", -1)) + " mV");
        } catch (Throwable ignored) { }
    }

    /** Lệnh thử "statsfake": sinh số liệu MẪU 12 tháng + 8 chuyến (xoá số cũ). Chỉ dùng trên máy ảo. */
    static void fake(Context c) {
        clear(c);
        File d = dir(c), td = new File(d, "trips");
        td.mkdirs();
        java.util.Random R = new java.util.Random(2811);
        Calendar now = Calendar.getInstance();
        Calendar day = (Calendar) now.clone();
        day.add(Calendar.DAY_OF_YEAR, -340);
        float rest = 12.72f;
        while (!day.after(now)) {
            int dow = day.get(Calendar.DAY_OF_WEEK);
            boolean weekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY;
            int[] hours = weekend ? new int[]{9, 10, 15, 16, 20} : new int[]{7, 8, 12, 17, 18};
            if (R.nextInt(12) == 0) hours = new int[0];
            rest -= 0.0012f;
            StringBuilder sb = new StringBuilder();
            int base = day.get(Calendar.YEAR) * 1_000_000 + (day.get(Calendar.MONTH) + 1) * 10_000 + day.get(Calendar.DAY_OF_MONTH) * 100;
            boolean first = true;
            for (int hh : hours) {
                if (day.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) && day.get(Calendar.YEAR) == now.get(Calendar.YEAR) && hh > now.get(Calendar.HOUR_OF_DAY)) break;
                Agg a = new Agg();
                int sec = (8 + R.nextInt(30)) * 60;
                float[] sh = {0.2f + R.nextFloat() * 0.06f, 0.5f, 0.24f, 0.04f + R.nextFloat() * 0.03f};
                for (int i = 0; i < 4; i++) a.band[i] = (long) (sec * sh[i] / (sh[0] + sh[1] + sh[2] + sh[3]));
                a.rpmN = a.seconds(); a.rpmSum = a.rpmN * (1500 + R.nextInt(250)); a.rpmMax = 2600 + R.nextInt(1900);
                a.km = sec / 3600.0 * (26 + R.nextInt(12)); a.lit = a.km * (7.0 + R.nextFloat() * 1.2) / 100;
                a.vMin = 13.9f + R.nextFloat() * 0.15f; a.vMax = 14.2f + R.nextFloat() * 0.15f;
                if (first) { a.vRest = rest + (R.nextFloat() - 0.5f) * 0.06f; a.trips = 1; first = false; } else a.trips = R.nextInt(2);
                sb.append(a.line(base + hh)).append('\n');
            }
            if (sb.length() > 0) append(monthFile(d, base), sb.toString());
            day.add(Calendar.DAY_OF_YEAR, 1);
        }
        for (int k = 7; k >= 0; k--) {
            Calendar t = (Calendar) now.clone();
            t.add(Calendar.HOUR_OF_DAY, -k * 7 - 1);
            StringBuilder sb = new StringBuilder("#start=" + t.getTimeInMillis() + "\n#rest=12.5" + k % 3 + "\n");
            int n = 120 + R.nextInt(140);
            double v = 800, lit = 0;
            for (int i = 0; i < n; i++) {
                double f = i / (double) (n - 1);
                double target = f < 0.04 || f > 0.97 ? 800 : 1500 + 700 * Math.sin(f * 9 + k) + (f > 0.42 && f < 0.5 ? 1300 : 0);
                v = Math.max(720, v + (target - v) * 0.35 + (R.nextDouble() - 0.5) * 280);
                int sp = (int) Math.max(0, (v - 800) / 28 + R.nextInt(6));
                if (i % 22 == 21) lit += 0.48;
                double volt = i == 0 ? 10.9 : 14.25 + 0.1 * Math.sin(f * 14) + (R.nextDouble() - 0.5) * 0.08;
                sb.append(String.format(Locale.US, "%d,%d,%d,%d,%.3f,%.2f\n", i * 10, (int) v, (int) (v + R.nextInt(300)), sp, lit, volt));
            }
            append(new File(td, String.format(Locale.US, "%04d%02d%02d-%02d%02d%02d.csv", t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1,
                    t.get(Calendar.DAY_OF_MONTH), t.get(Calendar.HOUR_OF_DAY), t.get(Calendar.MINUTE), 0)), sb.toString());
        }
        Log.i(TAG, "đã sinh số liệu MẪU trong " + d);
    }

    static void clear(Context c) {
        File d = dir(c);
        File[] a = d.listFiles();
        if (a != null) for (File f : a) {
            if (f.isDirectory()) { File[] b = f.listFiles(); if (b != null) for (File g : b) g.delete(); }
            else f.delete();
        }
        CarStats s = inst;
        if (s != null) s.h.post(() -> { s.cur = new Agg(); s.inTrip = false; s.tripFile = null; });
    }
}
