// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tự đổi giao diện (2026-11-27, chủ xe yêu cầu): sau 5 / 15 / 30 / 60 phút, 1 ngày, hoặc mỗi lần nổ máy.
 * Chỉ đổi khi màn hình chính Car Home đang hiện (MainActivity.tick chỉ chạy lúc đó; YouTube / CarPlay toàn màn hình cũng bỏ qua).
 * Tới giờ mà đang bị app khác che thì để dành, đổi ngay khi quay về màn hình chính (có hiệu ứng quét trái → phải).
 * "Mỗi lần nổ máy": BackGestureService đánh dấu khi màn hình xe bật lại / khởi động.
 */
final class AutoTheme {
    static final String[] LABELS = {"Tắt", "5 phút", "15 phút", "30 phút", "60 phút", "1 ngày", "Mỗi lần nổ máy"};
    private static final long MIN = 60_000L;
    private static final long[] MS = {0, 5 * MIN, 15 * MIN, 30 * MIN, 60 * MIN, 24 * 60 * MIN, 0};
    static final int OFF = 0, IGNITION = 6;
    private static final String K_MODE = "auto_theme", K_ALL = "auto_theme_all", K_AT = "auto_theme_at", K_PENDING = "auto_theme_pending";

    private AutoTheme() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    static int mode(Context c) { int m = p(c).getInt(K_MODE, OFF); return m >= 0 && m < LABELS.length ? m : OFF; }

    static void setMode(Context c, int m) {
        p(c).edit().putInt(K_MODE, m).putLong(K_AT, System.currentTimeMillis()).putBoolean(K_PENDING, false).apply();
    }

    /** true = đổi qua cả 19 kiểu; false = chỉ trong nhóm của kiểu đang dùng. */
    static boolean all(Context c) { return p(c).getBoolean(K_ALL, false); }

    static void setAll(Context c, boolean v) { p(c).edit().putBoolean(K_ALL, v).apply(); }

    /** true = mỗi lần đổi chuyển luôn sang bố cục kế tiếp (các khối bay sang chỗ mới). */
    static boolean layouts(Context c) { return p(c).getBoolean("auto_theme_layouts", false); }

    static void setLayouts(Context c, boolean v) { p(c).edit().putBoolean("auto_theme_layouts", v).apply(); }

    /**
     * Dịch vụ Car Home vừa chạy: chỉ coi là "nổ máy" nếu máy THẬT SỰ vừa khởi động lại (số lần khởi động của Android đổi).
     * Trước đây mọi lần dịch vụ chạy lại đều đánh dấu → nếu lúc đổi giao diện mà Car Home sập, Android chạy lại dịch vụ → lại đánh
     * dấu → lại đổi → lại sập: vòng lặp. Không đọc được số lần khởi động thì dùng "máy mới chạy < 3 phút".
     */
    static void markBoot(Context c) {
        int boot = -1;
        try { boot = android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT); }
        catch (Throwable ignored) { }
        boolean fresh;
        if (boot >= 0) {
            fresh = p(c).getInt("auto_theme_boot", -1) != boot;
            p(c).edit().putInt("auto_theme_boot", boot).apply();
        } else fresh = android.os.SystemClock.elapsedRealtime() < 3 * 60_000;
        if (fresh) markIgnition(c);
    }

    /** Màn hình xe vừa bật lại / khởi động (coi như vừa nổ máy). */
    static void markIgnition(Context c) {
        if (mode(c) == IGNITION) p(c).edit().putBoolean(K_PENDING, true).apply();
    }

    /** Mili-giây còn lại tới lần đổi kế (chế độ theo giờ); -1 nếu không theo giờ. */
    static long remaining(Context c) {
        int m = mode(c);
        if (MS[m] <= 0) return -1;
        long at = p(c).getLong(K_AT, 0);
        if (at <= 0) { at = System.currentTimeMillis(); p(c).edit().putLong(K_AT, at).apply(); }
        long left = at + MS[m] - System.currentTimeMillis();
        if (left > MS[m]) { p(c).edit().putLong(K_AT, System.currentTimeMillis()).apply(); left = MS[m]; } // đồng hồ xe bị lùi
        return Math.max(0, left);
    }

    static boolean due(Context c) {
        int m = mode(c);
        if (m == OFF) return false;
        if (m == IGNITION) return p(c).getBoolean(K_PENDING, false);
        return remaining(c) == 0;
    }

    /** Chỉ để thử: coi như đã tới giờ đổi. */
    static void forceDue(Context c) { p(c).edit().putLong(K_AT, 1).putBoolean(K_PENDING, true).apply(); }

    static void done(Context c) { p(c).edit().putLong(K_AT, System.currentTimeMillis()).putBoolean(K_PENDING, false).apply(); }

    /** Kiểu kế tiếp sau cur, không xét trời tối (thứ tự xoay vòng gốc). */
    private static int step(Context c, int cur) {
        if (all(c)) { int n = (cur + 1) % HomeStyle.COUNT; while (HomeStyle.removed(n)) n = (n + 1) % HomeStyle.COUNT; return n; } // bỏ qua kiểu đã gỡ
        int g = HomeStyle.group(cur), a = HomeStyle.GROUP_START[g], b = HomeStyle.GROUP_END[g];
        return cur + 1 < b ? cur + 1 : a;
    }

    /**
     * Kiểu kế tiếp sau cur. Trời tối + công tắc "không đổi sang giao diện sáng" bật → bỏ qua các kiểu SÁNG (chói mắt ban đêm).
     * Không còn kiểu tối nào để đổi (vd. nhóm chỉ toàn kiểu sáng) → trả về cur (không đổi).
     */
    static int next(Context c, int cur) {
        int n = step(c, cur);
        if (!skipBright(c) || !nightNow()) return n;
        for (int k = 0; k < HomeStyle.COUNT && n != cur; k++) {
            if (!bright(c, n)) return n;
            n = step(c, n);
        }
        return cur;
    }

    // ---------- Trời tối không đổi sang giao diện sáng (2026-11-28, chủ xe yêu cầu) ----------
    private static final String K_SKIP = "auto_theme_skip_bright";

    /** Công tắc trong Cài đặt → Tự đổi, mặc định BẬT. */
    static boolean skipBright(Context c) { return p(c).getBoolean(K_SKIP, true); }

    static void setSkipBright(Context c, boolean v) { p(c).edit().putBoolean(K_SKIP, v).apply(); }

    /** Ngưỡng độ sáng trung bình cả màn hình (0–255): từ mức này trở lên coi là giao diện SÁNG. */
    static final int BRIGHT_AT = 100;
    /**
     * Độ sáng trung bình ĐO THẬT của từng kiểu (vẽ cả màn hình chính bằng HomeView rồi lấy trung bình độ chói Rec.601, lệnh thử
     * "lumatest"). Đo lại mỗi khi thêm kiểu / đổi ảnh nền. Kiểu theo màu xe: {xe trắng, xe đen, xe đỏ}; kiểu khác: một số.
     * "Hai nửa" (0): {tối, sáng} theo nút sáng / tối trên thẻ nhạc.
     */
    private static final int[][] LUMA = {
            {34, 221},                  // 0 Hai nửa: tối / SÁNG
            {37}, {25}, {213}, {27}, {25}, // 1 Cực quang, 2 Sân khấu, 3 Ban ngày (SÁNG), 4 Đêm neon, 5 Tối giản
            {38, 30, 27}, {52, 31, 31}, {81, 50, 53}, {231, 26, 29}, {35, 25, 25}, // 6..10 theo màu xe; 9 Tối giản xe trắng = SÁNG
            {}, {}, {}, {}, {},         // 11..15 Không gian (đã gỡ)
            {44}, {50}, {128},          // 16 Thành phố đêm, 17 Hoàng hôn retro, 18 Máy chơi game (nền xanh lục, SÁNG)
            // Đo 28/11 trên máy ảo: nhóm tối 25–81, nhóm sáng 128–231 → ngưỡng 100 nằm giữa khoảng trống.
    };

    /** Độ sáng trung bình (0–255) của kiểu s với màu xe + nút sáng/tối đang lưu. */
    static int luma(Context c, int s) {
        if (s < 0 || s >= LUMA.length) return 0;
        int[] v = LUMA[s];
        if (v.length == 0) return 0;
        if (s == HomeStyle.HALVES) return v[Theme.savedLight(c) ? 1 : 0];
        if (v.length == 1) return v[0];
        return v[Math.max(0, Math.min(2, p(c).getInt("car_color", 0)))];
    }

    static boolean bright(Context c, int s) { return luma(c, s) >= BRIGHT_AT; }

    /** Số kiểu sáng trong phạm vi đang tự đổi (để ghi trong Cài đặt). */
    static int brightCount(Context c, int cur) {
        int n = 0;
        if (all(c)) { for (int s = 0; s < HomeStyle.COUNT; s++) if (!HomeStyle.removed(s) && bright(c, s)) n++; return n; }
        int g = HomeStyle.group(cur);
        for (int s = HomeStyle.GROUP_START[g]; s < HomeStyle.GROUP_END[g]; s++) if (bright(c, s)) n++;
        return n;
    }

    /** Chỉ để thử: -1 = tự xét, 0 = coi như trời sáng, 1 = coi như trời tối. */
    static volatile int debugNight = -1;
    private static long nightAt;
    private static boolean nightVal;
    static volatile String nightWhy = "";

    /**
     * Trời đang tối? (1) Xe báo đang bật đèn (đèn tự động bật khi tối / vào hầm) → tối. (2) Không thì theo giờ mặt trời lặn / mọc
     * tính từ ngày + vị trí (GPS USB nếu có, không thì Hải Phòng): tối từ 15 phút sau lặn tới 15 phút trước mọc.
     * Nhớ kết quả 2 giây (đọc đèn là một lệnh gọi sang dịch vụ của xe).
     */
    static boolean nightNow() {
        if (debugNight >= 0) { nightWhy = "lệnh thử"; return debugNight == 1; }
        long now = android.os.SystemClock.uptimeMillis();
        if (nightAt != 0 && now - nightAt < 2000) return nightVal;
        nightAt = now;
        Boolean lamp = null;
        try { lamp = CarInfo.headlightsOn(); } catch (Throwable ignored) { }
        if (lamp != null && lamp) { nightWhy = "xe đang bật đèn"; return nightVal = true; }
        double lat = 20.845, lon = 106.688;
        try {
            android.location.Location l = UsbGps.last;
            if (l != null) { lat = l.getLatitude(); lon = l.getLongitude(); }
        } catch (Throwable ignored) { }
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int[] sun = sunTimes(cal.get(java.util.Calendar.DAY_OF_YEAR), lat, lon, cal.getTimeZone().getOffset(cal.getTimeInMillis()) / 60000);
        int m = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
        nightVal = m < sun[0] - 15 || m > sun[1] + 15;
        nightWhy = "mặt trời mọc " + hm(sun[0]) + ", lặn " + hm(sun[1]);
        return nightVal;
    }

    private static String hm(int min) { return (min / 60) + ":" + (min % 60 < 10 ? "0" : "") + (min % 60); }

    /** {phút mọc, phút lặn} theo giờ địa phương (công thức NOAA rút gọn, sai số vài phút). */
    static int[] sunTimes(int dayOfYear, double lat, double lon, int tzMin) {
        double g = 2 * Math.PI / 365 * (dayOfYear - 1);
        double eq = 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g) - 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
        double dec = 0.006918 - 0.399912 * Math.cos(g) + 0.070257 * Math.sin(g) - 0.006758 * Math.cos(2 * g) + 0.000907 * Math.sin(2 * g)
                - 0.002697 * Math.cos(3 * g) + 0.00148 * Math.sin(3 * g);
        double la = Math.toRadians(lat);
        double x = Math.cos(Math.toRadians(90.833)) / (Math.cos(la) * Math.cos(dec)) - Math.tan(la) * Math.tan(dec);
        x = Math.max(-1, Math.min(1, x));
        double ha = Math.toDegrees(Math.acos(x));
        double noon = 720 - 4 * lon - eq + tzMin;
        return new int[]{(int) Math.round(noon - 4 * ha), (int) Math.round(noon + 4 * ha)};
    }

    /** "12 phút", "3 giờ 5 phút". */
    static String fmt(long ms) {
        long m = (ms + MIN - 1) / MIN;
        return m >= 60 ? (m / 60) + " giờ" + (m % 60 > 0 ? " " + (m % 60) + " phút" : "") : m + " phút";
    }
}
