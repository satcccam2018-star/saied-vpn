// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/**
 * Nhật ký xe (2026-11-25, chủ xe yêu cầu): để thử thực tế trên xe KHÔNG cần nối máy tính. Bật trong Cài đặt → Nhật ký:
 *  - logcat của mọi app (main, system, crash; quyền READ_LOGS nhờ khoá platform) ghi liên tục vào files/carlog/logcat.txt,
 *    logcat tự xoay vòng 7 tệp × 4 MB (tối đa ~28 MB, tự bỏ phần cũ nhất);
 *  - mỗi phút một dòng trạng thái vào snap.txt (≤ 2 MB × 2): RAM, nhiệt độ, mạng, Bluetooth, app đang mở, tốc độ, số,
 *    5 tiến trình tốn CPU nhất;
 *  - nút "Đánh dấu lúc này": ghi một vạch "=== ĐÁNH DẤU #n ===" vào cả hai để biết chỗ cần xem;
 *  - nút "Gửi lên máy chủ": gộp + làm sạch + nén gzip rồi POST {gốc MinAI}/carlog (mã xe MinAI), máy chủ trả mã nhật ký.
 * Làm sạch trước khi gửi (máy chủ KHÔNG được lưu vị trí xe): toạ độ, câu NMEA, chuỗi polyline, số điện thoại, địa chỉ MAC
 * (lần ra vị trí qua Wi-Fi), mã / token / mật khẩu. Tệp trên xe để nguyên (chỉ Car Home đọc được).
 * Mặc định TẮT.
 */
final class CarLog {
    private static final String TAG = "CarHomeLog", MARK_TAG = "CarHomeMark";
    private static final String P_ON = "carlog_on", P_SINCE = "carlog_since", P_MARKS = "carlog_marks", P_LAST = "carlog_last",
            P_PID = "carlog_pid", P_FROM = "carlog_from";
    private static final int ROTATE_KB = 4096, ROTATE_N = 6;
    private static final long SNAP_MS = 60_000, SNAP_MAX = 2L << 20;
    /** Giới hạn phần chữ gộp lại để gửi (mới nhất trước); nén còn ~1/6. */
    private static final long SEND_MAX = 36L << 20;

    private static Process proc;
    private static HandlerThread thread;
    private static Handler worker;
    private static volatile String busy; // "Đang nén…" / "Đang gửi…" (null = rảnh)

    interface Done { void done(boolean ok, String msg); }

    private CarLog() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    static File dir(Context c) { return new File(c.getFilesDir(), "carlog"); }

    static boolean on(Context c) { return prefs(c).getBoolean(P_ON, false); }

    static void setOn(Context c, boolean v) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(P_ON, v);
        if (v && !on(c)) e.putLong(P_SINCE, System.currentTimeMillis());
        e.apply();
        apply(c.getApplicationContext());
    }

    /** Bật / tắt theo công tắc (gọi khi dịch vụ Car Home nối và khi đổi công tắc). */
    static synchronized void apply(Context c) {
        c = c.getApplicationContext();
        if (on(c)) start(c); else stop(c);
    }

    // ---------------------------------------------------------------- ghi
    private static void start(Context c) {
        if (proc != null && alive(proc)) return;
        File d = dir(c);
        d.mkdirs();
        killStale(c, d);
        try {
            File cur = new File(d, "logcat.txt");
            List<String> cmd = new ArrayList<>(java.util.Arrays.asList("logcat", "-v", "threadtime", "-b", "main,system,crash",
                    "-f", cur.getPath(), "-r", String.valueOf(ROTATE_KB), "-n", String.valueOf(ROTATE_N)));
            // Lần đầu: lấy cả phần log còn trong bộ đệm (vài phút trước khi bật). Chạy lại (Car Home bị tắt, vừa xoá): chỉ ghi
            // tiếp từ dòng cuối đã ghi / lúc xoá, khỏi chép lặp phần cũ.
            long from = Math.max(prefs(c).getLong(P_FROM, 0), cur.isFile() ? cur.lastModified() : 0);
            long now = System.currentTimeMillis();
            if (from > 0 && from <= now && now - from < 2 * 86_400_000L) { // đồng hồ xe từng bị lùi 1 giờ: mốc ở tương lai thì bỏ
                cmd.add("-T");
                cmd.add(new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date(from)));
            }
            proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            int pid = pidOf(proc);
            if (pid > 0) prefs(c).edit().putInt(P_PID, pid).apply();
            Log.i(TAG, "bắt đầu ghi nhật ký xe (logcat pid " + pid + ")");
        } catch (Exception e) {
            proc = null;
            Log.w(TAG, "không chạy được logcat: " + e);
        }
        if (thread == null) {
            thread = new HandlerThread("CarHomeLog");
            thread.start();
            worker = new Handler(thread.getLooper());
            final Context app = c;
            snap(app, "=== Car Home " + BuildConfig.VERSION_NAME + " bắt đầu ghi nhật ký ===");
            // 2026-11-27: giữ đúng luồng của lần bật này. Trước đây dùng biến chung: tắt Nhật ký đúng lúc đang chụp → sập
            // (worker = null); bấm Xoá đúng lúc đó → hai chuỗi chụp chạy song song mãi.
            final Handler w = worker;
            final HandlerThread me = thread;
            w.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!on(app) || thread != me) return;
                    if (proc == null || !alive(proc)) {
                        Log.w(TAG, "logcat đã dừng, chạy lại");
                        synchronized (CarLog.class) { if (thread == me) { proc = null; start(app); } }
                    }
                    snap(app, null);
                    if (thread == me) w.postDelayed(this, SNAP_MS);
                }
            }, 5_000);
        }
    }

    private static void stop(Context c) {
        if (proc != null) { proc.destroy(); proc = null; Log.i(TAG, "dừng ghi nhật ký xe"); }
        if (thread != null) {
            final HandlerThread t = thread;
            worker.post(() -> { snap(c, "=== dừng ghi nhật ký ==="); t.quitSafely(); });
            thread = null;
            worker = null;
        }
        prefs(c).edit().remove(P_PID).apply();
    }

    private static boolean alive(Process p) {
        try { p.exitValue(); return false; } catch (IllegalThreadStateException e) { return true; }
    }

    private static int pidOf(Process p) {
        try {
            java.lang.reflect.Field f = p.getClass().getDeclaredField("pid");
            f.setAccessible(true);
            return f.getInt(p);
        } catch (Exception e) {
            return -1;
        }
    }

    /** logcat của lần chạy trước (Car Home bị tắt bất ngờ) còn sống thì dừng nó, tránh hai tiến trình ghi một tệp. */
    private static void killStale(Context c, File d) {
        int pid = prefs(c).getInt(P_PID, -1);
        if (pid <= 0) return;
        try (FileInputStream in = new FileInputStream("/proc/" + pid + "/cmdline")) {
            byte[] b = new byte[512];
            int n = in.read(b);
            String cmd = n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8) : "";
            if (cmd.startsWith("logcat") && cmd.contains(d.getPath())) {
                android.os.Process.killProcess(pid);
                Log.i(TAG, "dừng logcat cũ " + pid);
            }
        } catch (Exception ignored) { }
    }

    /** Ghi vạch đánh dấu (chủ xe thấy lỗi lúc này) vào logcat + snap. Trả về số thứ tự. */
    static int mark(Context c) {
        int n = prefs(c).getInt(P_MARKS, 0) + 1;
        prefs(c).edit().putInt(P_MARKS, n).apply();
        String s = "=== ĐÁNH DẤU #" + n + " lúc " + clock(c) + " ===";
        Log.w(MARK_TAG, s);
        final Context app = c.getApplicationContext();
        if (worker != null) worker.post(() -> snap(app, s)); else new Thread(() -> snap(app, s)).start();
        return n;
    }

    private static String clock(Context c) {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT);
        f.setTimeZone(MinAiServer.VN);
        return f.format(new Date(MinAiServer.realNow(c)));
    }

    // ---------------------------------------------------------------- dòng trạng thái mỗi phút
    private static void snap(Context c, String note) {
        File f = new File(dir(c), "snap.txt");
        if (f.length() > SNAP_MAX) f.renameTo(new File(dir(c), "snap.txt.1"));
        StringBuilder s = new StringBuilder(1024);
        s.append('\n').append(clock(c)).append("  (máy ").append(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()))
                .append(", chạy ").append(SystemClock.elapsedRealtime() / 60000).append(" phút)");
        if (note != null) s.append("  ").append(note);
        s.append('\n');
        if (note == null) {
            try {
                ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                s.append("  RAM còn ").append(mi.availMem >> 20).append(" / ").append(mi.totalMem >> 20).append(" MB")
                        .append(mi.lowMemory ? " (THIẾU RAM)" : "");
                s.append(" · nhiệt CPU ").append(cpuTemp()).append('\n');
                s.append("  mạng: ").append(net(c)).append(" · Bluetooth nhạc: ").append(a2dp()).append('\n');
                BackGestureService bgs = BackGestureService.instance();
                String fg = bgs != null ? bgs.currentAppPackage() : null;
                int kmh = CarInfo.speedKmh(), gear = CarInfo.gear();
                s.append("  app trước: ").append(fg).append(" · tốc độ ").append(kmh == CarInfo.UNKNOWN ? "?" : kmh + " km/h")
                        .append(" · số ").append(gearName(gear)).append('\n');
                for (String l : top()) s.append("  ").append(l).append('\n');
            } catch (Throwable e) {
                s.append("  (lỗi đọc trạng thái: ").append(e).append(")\n");
            }
        }
        try (Writer w = new FileWriter(f, true)) { w.write(s.toString()); } catch (Exception e) { Log.w(TAG, "không ghi được snap: " + e); }
    }

    private static String gearName(int g) {
        switch (g) {
            case CarInfo.GEAR_P: return "P";
            case CarInfo.GEAR_R: return "R";
            case CarInfo.GEAR_N: return "N";
            case CarInfo.GEAR_D: return "D";
            case CarInfo.GEAR_SPORT: return "S";
            case CarInfo.UNKNOWN: return "?";
            default: return String.valueOf(g);
        }
    }

    private static String cpuTemp() {
        int best = Integer.MIN_VALUE;
        for (int i = 0; i < 30; i++) {
            File t = new File("/sys/class/thermal/thermal_zone" + i + "/temp");
            if (!t.exists()) break;
            try (BufferedReader r = new BufferedReader(new java.io.FileReader(t))) {
                int v = Integer.parseInt(r.readLine().trim());
                if (v > 1000) v /= 1000;
                if (v > 0 && v < 150) best = Math.max(best, v);
            } catch (Exception ignored) { }
        }
        return best == Integer.MIN_VALUE ? "?" : best + "°C";
    }

    @SuppressWarnings("deprecation")
    private static String net(Context c) {
        StringBuilder s = new StringBuilder();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            s.append(ni == null ? "không có mạng" : ni.getTypeName() + (ni.isConnected() ? "" : " (chưa nối)"));
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            if (wi != null && wi.getNetworkId() != -1)
                s.append(", Wi-Fi ").append(wi.getRssi()).append(" dBm ").append(wi.getLinkSpeed()).append(" Mb/s");
        } catch (Exception e) { s.append("?"); }
        return s.toString();
    }

    private static String a2dp() {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) return "không có";
            if (!a.isEnabled()) return "tắt";
            return a.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ? "đã nối" : "chưa nối";
        } catch (Exception e) { return "?"; }
    }

    /** CPU tổng + 5 tiến trình tốn CPU nhất (top của toybox Android 8.1: không có -m, sắp theo cột 2 = %CPU, đo 1 giây). */
    private static List<String> top() {
        List<String> out = new ArrayList<>();
        try {
            Process p = new ProcessBuilder("top", "-b", "-n", "1", "-d", "1", "-s", "2", "-o", "PID,%CPU,RES,CMDLINE").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String l; (l = r.readLine()) != null; ) {
                    l = l.replaceAll("\\s+", " ").trim();
                    if (l.isEmpty() || l.startsWith("Tasks") || l.startsWith("Mem") || l.startsWith("Swap") || l.contains(" top -b "))
                        continue;
                    out.add(l.length() > 110 ? l.substring(0, 110) : l);
                }
            }
            p.waitFor();
        } catch (Exception e) { out.add("(top lỗi: " + e + ")"); }
        return out.size() > 7 ? out.subList(0, 7) : out; // dòng %cpu tổng + tiêu đề + 5 tiến trình
    }

    // ---------------------------------------------------------------- trạng thái cho Cài đặt
    static long sizeBytes(Context c) {
        long n = 0;
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) n += f.length();
        return n;
    }

    static String status(Context c) {
        StringBuilder s = new StringBuilder();
        long mb10 = Math.round(sizeBytes(c) / 104857.6);
        String size = (mb10 / 10) + "," + (mb10 % 10) + " MB";
        int marks = prefs(c).getInt(P_MARKS, 0);
        if (on(c)) {
            SimpleDateFormat f = new SimpleDateFormat("HH:mm dd/MM", Locale.ROOT);
            f.setTimeZone(MinAiServer.VN);
            s.append("Đang ghi từ ").append(f.format(new Date(prefs(c).getLong(P_SINCE, System.currentTimeMillis()))))
                    .append(" · ").append(size).append(" · ").append(marks).append(" dấu");
        } else {
            s.append("Đang tắt").append(sizeBytes(c) > 0 ? " · còn " + size + " nhật ký cũ" : "");
        }
        return s.toString();
    }

    static String busy() { return busy; }

    static String lastSend(Context c) { return prefs(c).getString(P_LAST, ""); }

    /** Xoá hết nhật ký trên xe (giữ công tắc). Đang ghi thì logcat tự tạo tệp mới. */
    static synchronized void clear(Context c) {
        boolean wasOn = on(c);
        if (wasOn) stop(c);
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) f.delete();
        prefs(c).edit().putInt(P_MARKS, 0).putLong(P_SINCE, System.currentTimeMillis()).putLong(P_FROM, System.currentTimeMillis()).apply();
        if (wasOn) start(c);
    }

    // ---------------------------------------------------------------- gửi
    /** Gộp + làm sạch + nén + gửi. Chạy luồng phụ; done gọi trên luồng chính. */
    static void send(Context ctx, Done done) {
        final Context c = ctx.getApplicationContext();
        final Handler ui = new Handler(android.os.Looper.getMainLooper());
        if (busy != null) { ui.post(() -> done.done(false, busy)); return; }
        if (!MinAiServer.configured(c)) { ui.post(() -> done.done(false, "Chưa có mã MinAI (Ứng dụng → Máy chủ MinAI)")); return; }
        busy = "Đang nén…";
        new Thread(() -> {
            File gz = new File(c.getCacheDir(), "carlog-gui.gz");
            String msg;
            boolean ok = false;
            try {
                long raw = pack(c, gz);
                busy = "Đang gửi " + (gz.length() >> 10) + " KB…";
                JSONObject j = upload(c, gz, raw);
                ok = j.optBoolean("ok");
                String id = j.optString("id", "");
                msg = ok ? "Đã gửi lúc " + clock(c) + (id.isEmpty() ? "" : " · mã " + id) + " · " + (gz.length() >> 10) + " KB"
                        : "Gửi không được: " + j.optString("error", "lỗi máy chủ");
            } catch (Exception e) {
                Log.w(TAG, "gửi nhật ký lỗi", e);
                msg = "Gửi không được: " + (e.getMessage() != null ? e.getMessage() : e.toString());
            } finally {
                gz.delete();
                busy = null;
            }
            if (ok) prefs(c).edit().putString(P_LAST, msg).apply();
            Log.i(TAG, msg);
            final boolean fOk = ok;
            final String fMsg = msg;
            ui.post(() -> done.done(fOk, fMsg));
        }, "CarHomeLogSend").start();
    }

    /** Thứ tự cũ → mới: logcat.txt.6 … .1, logcat.txt, snap.txt.1, snap.txt. Quá SEND_MAX thì bỏ phần cũ nhất. */
    private static List<File> files(Context c) {
        File d = dir(c);
        List<File> logs = new ArrayList<>();
        for (int i = ROTATE_N + 2; i >= 1; i--) logs.add(new File(d, "logcat.txt." + i));
        logs.add(new File(d, "logcat.txt"));
        logs.add(new File(d, "snap.txt.1"));
        logs.add(new File(d, "snap.txt"));
        List<File> out = new ArrayList<>();
        long total = 0;
        for (int i = logs.size() - 1; i >= 0; i--) { // mới nhất trước để biết bỏ tệp nào
            File f = logs.get(i);
            if (!f.isFile() || f.length() == 0) continue;
            if (total + f.length() > SEND_MAX && !f.getName().startsWith("snap")) continue;
            total += f.length();
            out.add(0, f);
        }
        return out;
    }

    private static long pack(Context c, File gz) throws Exception {
        long raw = 0;
        String token = MinAiServer.token(c);
        try (OutputStream o = new GZIPOutputStream(new FileOutputStream(gz), 64 * 1024)) {
            StringBuilder h = new StringBuilder();
            h.append("##### NHẬT KÝ XE — Car Home ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE)
                    .append(")\n##### gửi lúc ").append(clock(c)).append(" · ").append(status(c))
                    .append("\n##### máy ").append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE)
                    .append(" · ").append(Build.FINGERPRINT)
                    .append("\n##### đã làm sạch: toạ độ, NMEA, polyline, số điện thoại, MAC, mã / token\n");
            o.write(h.toString().getBytes(StandardCharsets.UTF_8));
            for (File f : files(c)) {
                o.write(("\n##### TỆP " + f.getName() + " (" + f.length() + " byte)\n").getBytes(StandardCharsets.UTF_8));
                try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 64 * 1024)) {
                    for (String l; (l = r.readLine()) != null; ) {
                        String s = scrub(l, token) + "\n";
                        byte[] b = s.getBytes(StandardCharsets.UTF_8);
                        raw += b.length;
                        o.write(b);
                    }
                }
            }
        }
        return raw;
    }

    private static JSONObject upload(Context c, File gz, long raw) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(MinAiServer.base(c) + "/carlog").openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setConnectTimeout(10_000);
        h.setReadTimeout(60_000);
        h.setRequestProperty("Authorization", "Bearer " + MinAiServer.token(c));
        h.setRequestProperty("Content-Type", "application/gzip");
        h.setRequestProperty("Accept", "application/json");
        h.setRequestProperty("X-Carhome-Version", BuildConfig.VERSION_NAME + "/" + BuildConfig.VERSION_CODE);
        h.setRequestProperty("X-Carlog-Marks", String.valueOf(prefs(c).getInt(P_MARKS, 0)));
        h.setRequestProperty("X-Carlog-Raw-Bytes", String.valueOf(raw));
        h.setFixedLengthStreamingMode(gz.length());
        try {
            try (OutputStream o = h.getOutputStream(); InputStream in = new FileInputStream(gz)) {
                byte[] b = new byte[64 * 1024];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            }
            int code = h.getResponseCode();
            InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            if (in != null) try (InputStream i = in) {
                byte[] b = new byte[8192];
                for (int n; (n = i.read(b)) > 0; ) bo.write(b, 0, n);
            }
            String body = bo.toString("UTF-8").trim();
            JSONObject j;
            try { j = body.isEmpty() ? new JSONObject() : new JSONObject(body); } catch (Exception e) { j = new JSONObject(); }
            if (code != 200) {
                j.put("ok", false);
                if (!j.has("error")) j.put("error", code == 404 ? "máy chủ chưa có chỗ nhận nhật ký (404)" : "máy chủ trả mã " + code);
            }
            return j;
        } finally {
            h.disconnect();
        }
    }

    // ---------------------------------------------------------------- làm sạch
    // Cặp toạ độ "21.028511,105.804817" (Location[...], lat,lon trong URL / JSON).
    private static final Pattern PAIR = Pattern.compile("-?\\d{1,3}\\.\\d{3,}\\s*[,;/ ]\\s*-?\\d{1,3}\\.\\d{3,}");
    // Số lẻ ≥ 4 chữ số thập phân nằm trong khoảng vĩ độ (8..24) / kinh độ (102..110) của Việt Nam.
    private static final Pattern VN = Pattern.compile("(?<![\\d.])-?(?:[89]|1\\d|2[0-4]|10[2-9]|110)\\.\\d{4,}");
    // Giá trị đứng sau tên lat / lon (kể cả dạng số nguyên × 1e6 của dịch vụ xe). Không lọc mọi số nguyên dài vì sẽ xoá
    // nhầm cỡ bộ nhớ, thời gian… làm nhật ký khó đọc.
    private static final Pattern LATLON = Pattern.compile(
            "(?i)\\b(lat|lon|lng|latitude|longitude|mLatitude|mLongitude)(\\w*\"?\\s*[:=]\\s*\"?)-?[\\d.]{4,}");
    private static final Pattern NMEA = Pattern.compile("\\$G[PNLAB][A-Z]{3},\\S*");
    // Toạ độ kiểu NMEA đã tách (độ-phút): "2101.7106,N,10548.2890,E".
    private static final Pattern DM = Pattern.compile("\\d{3,5}\\.\\d+\\s*,\\s*[NS]\\s*,\\s*\\d{4,5}\\.\\d+\\s*,\\s*[EW]");
    private static final Pattern POLY = Pattern.compile("(?i)(polyline|geometry|overview_path|points|route)(\"?\\s*[:=]\\s*\"?)[^\"\\s,}]{12,}");
    private static final Pattern PHONE = Pattern.compile("(?<![\\d.])(?:\\+?84|0)\\d{8,10}(?![\\d.])");
    private static final Pattern MAC = Pattern.compile("(?i)\\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b");
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(bearer|token|authorization|api[_-]?key|apikey|password|passwd|pwd|secret|cookie)(\"?\\s*[:=]\\s*\"?|\\s+)([^\\s\"'&,;}]{4,})");

    /** Bỏ vị trí / số điện thoại / MAC / mã khỏi một dòng nhật ký. Có thể bỏ nhầm vài số không phải toạ độ (chấp nhận). */
    static String scrub(String l, String token) {
        if (token != null && token.length() >= 6 && l.contains(token)) l = l.replace(token, "[mã]");
        if (l.indexOf('$') >= 0) l = NMEA.matcher(l).replaceAll("[NMEA]");
        l = DM.matcher(l).replaceAll("[vị trí]");
        l = PAIR.matcher(l).replaceAll("[vị trí]");
        l = VN.matcher(l).replaceAll("[vt]");
        l = LATLON.matcher(l).replaceAll("$1$2[vt]");
        l = POLY.matcher(l).replaceAll("$1$2[tuyến]");
        l = PHONE.matcher(l).replaceAll("[số đt]");
        l = MAC.matcher(l).replaceAll("[mac]");
        Matcher m = SECRET.matcher(l);
        if (m.find()) l = m.replaceAll("$1$2[ẩn]");
        return l;
    }
}
