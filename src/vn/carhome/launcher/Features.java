// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Công tắc tính năng trong Cài đặt Car Home (2026-11-25, chủ xe yêu cầu). Mặc định BẬT (như trước khi có công tắc), trừ mục ghi def = false.
 * Lưu trong prefs "carhome" với khoá "f_<tên>". Đổi công tắc → có tác dụng ngay (BackGestureService.applyFeatures()).
 */
final class Features {
    static final class F {
        final String key, label, note;
        final boolean full; // chỉ có ở bản đầy đủ (bản chia sẻ không có máy chủ MinAI / bản đồ)
        final boolean def; // mặc định khi chủ xe chưa đụng tới công tắc (hầu hết BẬT)
        volatile boolean on;
        F(String key, String label, String note, boolean full) { this(key, label, note, full, true); }
        F(String key, String label, String note, boolean full, boolean def) {
            this.key = key; this.label = label; this.note = note; this.full = full; this.def = def; on = def;
        }
    }

    // Nhóm giao diện
    static final F RECENTS = new F("recents", "Recents", "Hold bottom edge bar to view open apps", false);
    static final F WIFI = new F("wifi_pill", "Wi-Fi Icon", "Show Wi-Fi pill on top bar", false);
    static final F RAM = new F("ram_pill", "RAM Icon", "Show free RAM pill on top bar", false);
    static final F SPORT = new F("sport_fx", "Sport Mode FX", "Splash animation on Sport gear", false);
    static final F BACK = new F("back_edge", "Swipe Left to Back", "Use left edge swipe as Back", false);
    static final F LAUNCH_FX = new F("launch_fx", "App Launch FX", "Expand tile animation on launch", false);
    static final F LANDSCAPE = new F("landscape_lock", "Lock Landscape", "Prevent apps from rotating portrait", false);
    static final F YT_FILL = new F("yt_fill", "YouTube: Fill Frame", "Scale video to fill frame", false);
    /** 30/11: mục "Nhạc" của riutube mặc định chỉ nghe (chỉ tải tiếng, đỡ 4G). */
    static final F YT_MUSIC_LISTEN = new F("yt_music_listen", "YouTube: Audio Only Music", "Audio only in Music tab", false, false);
    static final F DRIVE_STRIP = new F("drive_strip", "Gear / Temp / Fan", "Show P R N D gear, temp, and fan", false);
    // Nhóm lái xe
    static final F AUTO_WINDOW = new F("auto_window", "Auto Close Driver Window", "Close driver window on engine off", true);
    static final F CLUSTER = new F("cluster_nav", "Cluster Navigation", "Show turn arrows on dashboard", true);
    static final F REMOTE = new F("wheel_remote", "Steering Remote", "Triple-press reject call to toggle", false);
    static final F MINAI_KEY = new F("minai_key", "Voice Button Assistant", "Steering voice key opens Assistant", true);
    /** 28/11: MẶC ĐỊNH TẮT — bật là đổi một cài đặt của xe (quyền cấp vị trí thử), nên phải do chủ xe tự bật. */
    static final F GPS_BRIDGE = new F("gps_bridge", "USB GPS Bridge", "Share USB GPS with Android apps", true, false);
    static final F WYN_LOG = new F("wyn_log", "Speed Warning Log", "Save speed sign screenshots", true);
    static final F TIRE = new F("tire_warn", "Tire Warning", "Alert and speak on tire pressure issue", true);
    /** 29/11: có cuộc gọi Bluetooth → dồn tiếng về loa ghế lái (cân bằng trái + trước), hết gọi trả lại như cũ. */
    static final F CALL_DRIVER = new F("call_driver", "Driver Speaker Calls", "Route BT calls to driver speaker", false);
    /** 30/11: mở app cài thêm còn thiếu quyền → Car Home hiện hộp xin quyền (hộp gốc của Android không hiện trên xe). Bật / tắt ở trang Quyền ứng dụng. */
    static final F PERM_ASK = new F("perm_ask", "Auto Permission Prompt", "Show permission dialog for apps", false);
    /** 30/11: quảng cáo toàn màn hình (Wyn…) có nút đóng nằm dưới dải chạm 30 px của launcher hãng → Car Home hiện nút to, bấm hộ. */
    static final F AD_CLOSE = new F("ad_close", "Ad Close Button", "Big close button over full-screen ads", false);
    /** 30/11: xoay núm điều hoà khi xem riutube → launcher gốc bật bảng điều hoà của hãng; Car Home đưa riutube trở lại ngay. */
    static final F AIR_NO_POPUP = new F("air_no_popup", "AC Overlay HUD", "Show Car Home AC overlay", false);
    static final F STATS = new F("car_stats", "Car Stats Logging", "Record RPM, fuel, battery voltage", false);
    static final F VENDOR_VOICE_OFF = new F("vendor_voice_off", "Disable Chinese Voice", "Free mic for Voice Assistant", true);

    static final F[] UI = {RECENTS, WIFI, RAM, SPORT, BACK, AD_CLOSE, LAUNCH_FX, DRIVE_STRIP, LANDSCAPE, YT_FILL, YT_MUSIC_LISTEN, AIR_NO_POPUP};
    static final F[] DRIVE = {TIRE, AUTO_WINDOW, CLUSTER, REMOTE, MINAI_KEY, VENDOR_VOICE_OFF, GPS_BRIDGE, WYN_LOG, STATS, CALL_DRIVER, PERM_ASK};

    /** Cài đặt kiểu iPad (28/11): mỗi mục ở cột trái một nhóm công tắc, mỗi nhóm chia vài phần có tiêu đề nhỏ. */
    static final String[] PAGES = {"Display", "Controls", "Driving"};
    static final String[][] SECTION_NAMES = {
            {"STATUS BAR", "HOME SCREEN", "EFFECTS"},
            {"GESTURES", "STEERING & VOICE"},
            {"SAFETY", "NAVIGATION & GPS", "VEHICLE STATS"}};
    static final F[][][] SECTIONS = {
            {{WIFI, RAM}, {DRIVE_STRIP, LANDSCAPE, YT_FILL, YT_MUSIC_LISTEN, AIR_NO_POPUP}, {SPORT, LAUNCH_FX}},
            {{BACK, RECENTS, AD_CLOSE}, {REMOTE, MINAI_KEY, VENDOR_VOICE_OFF}},
            {{TIRE, AUTO_WINDOW}, {CLUSTER, GPS_BRIDGE, WYN_LOG}, {STATS}}};

    /** Nhóm có ít nhất một công tắc trong bản đang chạy (bản chia sẻ thiếu vài mục). */
    static boolean pageAvailable(int page) {
        for (F[] sec : SECTIONS[page]) for (F f : sec) if (available(f)) return true;
        return false;
    }

    private static volatile boolean loaded;

    private Features() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    /** Đọc công tắc (gọi sớm ở MainActivity / BackGestureService; gọi lại nhiều lần không sao). */
    static void load(Context c) {
        SharedPreferences p = prefs(c);
        for (F f : UI) f.on = p.getBoolean("f_" + f.key, f.def);
        for (F f : DRIVE) f.on = p.getBoolean("f_" + f.key, f.def);
        loaded = true;
    }

    static boolean on(Context c, F f) {
        if (!loaded && c != null) load(c);
        return f.on;
    }

    /** Dùng ở chỗ không có Context (chưa đọc thì coi như bật, đúng mặc định). */
    static boolean on(F f) { return f.on; }

    static void set(Context c, F f, boolean v) {
        f.on = v;
        prefs(c).edit().putBoolean("f_" + f.key, v).apply();
        BackGestureService s = BackGestureService.instance();
        if (s != null) s.applyFeatures();
    }

    /** Công tắc có trong bản đang chạy không (bản chia sẻ bỏ các mục cần máy chủ / bản đồ). */
    static boolean available(F f) { return !(f.full && BuildConfig.LITE); }
}
