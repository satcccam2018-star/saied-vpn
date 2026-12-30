// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;

/**
 * Kiểu màn hình chính, chọn trong "Cài đặt Car Home" (2026-11-23, chủ xe yêu cầu, theo 5 ảnh mẫu đã duyệt).
 * 0 = Hai nửa (giao diện cũ: thẻ nhạc lớn trái, 6 ô phải, có nút sáng/tối).
 * 1..5 = xe BEIJING U5 Plus trắng ở giữa, thẻ nhạc bên trái, 6 ô ứng dụng (2 cột) bên phải.
 *
 * 2026-11-27 (chủ xe duyệt các bộ mẫu): thêm 3 nhóm, mỗi nhóm một thẻ con trong Cài đặt → Giao diện.
 *  6..10  Theo màu xe — nền + màu nhấn tự đổi theo màu xe đang chọn (trắng / đen / đỏ).
 *  11..15 Không gian — ĐÃ GỠ 28/11 (chủ xe yêu cầu gỡ hình nền không gian): số 11..15 để trống cho các số khác khỏi lệch;
 *         máy đang lưu kiểu này thì dùng "Cực quang". Ảnh cũ: backup/src-0.29-truoc-go-khong-gian-*.tgz.
 *  16..18 Pixel — nền, xe, khung ô và chữ kiểu game 8-bit (phông VT323, giấy phép OFL).
 * Bố cục (vị trí xe / nhạc / ô / khung YouTube, CarPlay) chọn riêng: xem Layouts.
 */
final class HomeStyle {
    static final int HALVES = 0, CAR_AURORA = 1, CAR_STAGE = 2, CAR_DAY = 3, CAR_NEON = 4, CAR_MINIMAL = 5;
    static final int COLOR_FIRST = 6, SPACE_FIRST = 11, PIXEL_FIRST = 16;
    static final int COLOR_MINIMAL = COLOR_FIRST + 3; // "Tối giản" theo màu xe: không viền kính
    static final int COUNT = 19;
    static final String[] NAMES = {"Hai nửa", "Cực quang", "Sân khấu", "Ban ngày", "Đêm neon", "Tối giản",
            "Phòng trưng bày", "Kính nhuộm màu xe", "Hoàng hôn", "Tối giản", "Neon thành phố",
            "Tinh vân Carina", "Bình minh quỹ đạo", "Trái Đất mọc", "Cực quang", "Trường sâu",
            "Thành phố đêm", "Hoàng hôn retro", "Máy chơi game"};
    static final String[] NOTES = {
            "Giao diện cũ, có nút sáng / tối",
            "Kính tối, đồng hồ lớn",
            "Vòng sáng quanh xe",
            "Nền sáng, nhiệt độ lớn",
            "Hồng tím, đèn pha sáng",
            "Than chì, không thẻ kính",
            "Đèn chiếu, sàn bóng",
            "Kính nhuộm theo sơn xe",
            "Trời chiều sau xe",
            "Một màu, chữ to",
            "Chân trời thành phố",
            "Ảnh Hubble",
            "Ảnh từ trạm ISS",
            "Ảnh Apollo 17",
            "Ảnh từ trạm ISS",
            "Ảnh Hubble, ít rối mắt",
            "Xe pixel, nhà 8-bit",
            "Lưới đua xe thập niên 80",
            "Bốn sắc xanh lục",
    };
    /** Nhóm (thẻ con trong Cài đặt → Giao diện). */
    static final String[] GROUPS = {"Cơ bản", "Theo màu xe", "Pixel"};
    static final int[] GROUP_START = {0, COLOR_FIRST, PIXEL_FIRST}, GROUP_END = {COLOR_FIRST, SPACE_FIRST, COUNT};
    /** Số kiểu còn dùng (19 − 5 kiểu Không gian đã gỡ). */
    static final int SHOWN = COUNT - (PIXEL_FIRST - SPACE_FIRST);
    /** Kiểu Không gian cũ (11..15), đã gỡ 28/11. */
    static boolean removed(int s) { return s >= SPACE_FIRST && s < PIXEL_FIRST; }
    private static final String PREFS = "carhome", KEY = "home_style";

    private HomeStyle() {}

    static int saved(Context c) {
        int s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, HALVES);
        if (removed(s)) return CAR_AURORA; // kiểu Không gian đã gỡ
        return s >= 0 && s < COUNT ? s : HALVES;
    }

    static void save(Context c, int s) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, s).apply();
    }

    static boolean hasCar(int s) { return s != HALVES; }

    static int group(int s) {
        for (int g = GROUP_START.length - 1; g >= 0; g--) if (s >= GROUP_START[g]) return g;
        return 0;
    }

    /** Kiểu mới (6..18): xe ở giữa, vẽ phần giữa như "Cực quang" + nền ảnh. */
    static boolean isNew(int s) { return s >= COLOR_FIRST; }
    static boolean isPixel(int s) { return s >= PIXEL_FIRST && s < COUNT; }
    /** Bảng màu / nền đổi theo màu xe. */
    static boolean followsCarColor(int s) { return s >= COLOR_FIRST && s < SPACE_FIRST; }
}
