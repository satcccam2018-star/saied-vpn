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
    static final F RECENTS = new F("recents", "Đa nhiệm", "Giữ thanh mép dưới để xem app đang mở", false);
    static final F WIFI = new F("wifi_pill", "Biểu tượng Wi-Fi", "Viên sóng Wi-Fi trên thanh trạng thái", false);
    static final F RAM = new F("ram_pill", "Biểu tượng RAM", "Viên RAM còn trống trên thanh trạng thái", false);
    static final F SPORT = new F("sport_fx", "Hiệu ứng chế độ Sport", "Màn chào khi gạt sang Sport", false);
    static final F BACK = new F("back_edge", "Vuốt mép trái để Back", "Thay cho nút Back", false);
    static final F LAUNCH_FX = new F("launch_fx", "Hiệu ứng mở app", "Ô bung ra rồi mới mở app", false);
    static final F LANDSCAPE = new F("landscape_lock", "Giữ màn hình ngang", "Không cho app nào xoay dọc màn hình xe", false);
    static final F YT_FILL = new F("yt_fill", "riutube: video lấp đầy khung", "Phóng video cho kín khung, cắt phần thừa (tắt: hiện trọn hình, có viền đen)", false);
    /** 30/11: mục "Nhạc" của riutube mặc định chỉ nghe (chỉ tải tiếng, đỡ 4G). */
    static final F YT_MUSIC_LISTEN = new F("yt_music_listen", "riutube: mục Nhạc chỉ nghe", "Mở bài từ mục Nhạc thì chỉ tải tiếng, không tải hình (đỡ tốn 4G)", false, false);
    static final F DRIVE_STRIP = new F("drive_strip", "Số P R N D · nhiệt độ · gió", "Dải số đang vào, nhiệt độ điều hoà, mức gió", false);
    // Nhóm lái xe
    static final F AUTO_WINDOW = new F("auto_window", "Tự đóng kính lái", "Đóng kính lái ngay khi tắt máy", true);
    static final F CLUSTER = new F("cluster_nav", "Chỉ dẫn lên đồng hồ", "Mũi tên rẽ, tên đường trên táp-lô", true);
    static final F REMOTE = new F("wheel_remote", "Vô lăng điều khiển SmartTube", "Bấm nút từ chối cuộc gọi 3 lần để bật", false);
    static final F MINAI_KEY = new F("minai_key", "MinAI bằng phím giọng nói", "Phím giọng nói trên vô lăng gọi MinAI", true);
    /** 28/11: MẶC ĐỊNH TẮT — bật là đổi một cài đặt của xe (quyền cấp vị trí thử), nên phải do chủ xe tự bật. */
    static final F GPS_BRIDGE = new F("gps_bridge", "Cầu GPS cho app khác", "Đưa vị trí GPS USB vào Android (WYN…)", true, false);
    static final F WYN_LOG = new F("wyn_log", "Ghi cảnh báo của WYN", "Lưu ảnh bong bóng WYN mỗi khi biển đổi, để xem lại", true);
    static final F TIRE = new F("tire_warn", "Cảnh báo lốp", "Bảng đỏ + MinAI đọc khi xe báo lốp có vấn đề", true);
    /** 29/11: có cuộc gọi Bluetooth → dồn tiếng về loa ghế lái (cân bằng trái + trước), hết gọi trả lại như cũ. */
    static final F CALL_DRIVER = new F("call_driver", "Cuộc gọi chỉ ở loa ghế lái", "Khi gọi điện: tiếng dồn về loa trước bên lái, hết gọi trả lại", false);
    /** 30/11: mở app cài thêm còn thiếu quyền → Car Home hiện hộp xin quyền (hộp gốc của Android không hiện trên xe). Bật / tắt ở trang Quyền ứng dụng. */
    static final F PERM_ASK = new F("perm_ask", "Tự hỏi khi app thiếu quyền", "Car Home hiện hộp xin quyền thay hộp gốc của Android", false);
    /** 30/11: quảng cáo toàn màn hình (Wyn…) có nút đóng nằm dưới dải chạm 30 px của launcher hãng → Car Home hiện nút to, bấm hộ. */
    static final F AD_CLOSE = new F("ad_close", "Nút Đóng quảng cáo", "Quảng cáo che kín màn hình: hiện nút to, Car Home bấm hộ nút đóng", false);
    /** 30/11: xoay núm điều hoà khi xem riutube → launcher gốc bật bảng điều hoà của hãng; Car Home đưa riutube trở lại ngay. */
    static final F AIR_NO_POPUP = new F("air_no_popup", "Bảng điều hoà Car Home", "Xoay núm: hiện nhiệt độ / gió của Car Home đè lên mọi app, không mở bảng hãng", false);
    static final F STATS = new F("car_stats", "Ghi thông số xe", "Vòng tua, xăng, điện áp ắc quy cho mục Thông số xe", false);
    static final F VENDOR_VOICE_OFF = new F("vendor_voice_off", "Tắt giọng nói tiếng Trung", "Nhường micro cho MinAI (khi có mã MinAI)", true);

    static final F[] UI = {RECENTS, WIFI, RAM, SPORT, BACK, AD_CLOSE, LAUNCH_FX, DRIVE_STRIP, LANDSCAPE, YT_FILL, YT_MUSIC_LISTEN, AIR_NO_POPUP};
    static final F[] DRIVE = {TIRE, AUTO_WINDOW, CLUSTER, REMOTE, MINAI_KEY, VENDOR_VOICE_OFF, GPS_BRIDGE, WYN_LOG, STATS, CALL_DRIVER, PERM_ASK};

    /** Cài đặt kiểu iPad (28/11): mỗi mục ở cột trái một nhóm công tắc, mỗi nhóm chia vài phần có tiêu đề nhỏ. */
    static final String[] PAGES = {"Hiển thị", "Điều khiển", "Lái xe"};
    static final String[][] SECTION_NAMES = {
            {"THANH TRẠNG THÁI", "MÀN HÌNH CHÍNH", "HIỆU ỨNG"},
            {"CỬ CHỈ", "VÔ LĂNG & GIỌNG NÓI"},
            {"AN TOÀN", "DẪN ĐƯỜNG & VỊ TRÍ", "THÔNG SỐ XE"}};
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
