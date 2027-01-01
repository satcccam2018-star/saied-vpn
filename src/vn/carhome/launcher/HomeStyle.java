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
 *         máy đang lưu kiểu này thì dùng "شفق قطبی". Ảnh cũ: backup/src-0.29-truoc-go-khong-gian-*.tgz.
 *  16..18 Pixel — nền, xe, khung ô và chữ kiểu game 8-bit (phông VT323, giấy phép OFL).
 * Bố cục (vị trí xe / nhạc / ô / khung YouTube, CarPlay) chọn riêng: xem Layouts.
 */
final class HomeStyle {
    static final int HALVES = 0, CAR_AURORA = 1, CAR_STAGE = 2, CAR_DAY = 3, CAR_NEON = 4, CAR_MINIMAL = 5;
    static final int COLOR_FIRST = 6, SPACE_FIRST = 11, PIXEL_FIRST = 16;
    static final int COLOR_MINIMAL = COLOR_FIRST + 3; // "مینیمال" theo màu xe: không viền kính
    static final int COUNT = 19;
    static final String[] NAMES = {"دو نیمه", "شفق قطبی", "صحنه نور", "روز روشن", "شب نئونی", "مینیمال",
            "نمایشگاه", "شیشه هم‌رنگ خودرو", "غروب آفتاب", "مینیمال", "نئون شهری",
            "سحابی کارینا", "طلوع مداری", "طلوع زمین", "شفق قطبی", "میدان عمیق",
            "پیکسل: شب شهر", "پیکسل: غروب رترو", "پیکسل: گیم‌بوی"};
    static final String[] NOTES = {
            "چیدمان کلاسیک با دکمه شب و روز",
            "شیشه تیره با ساعت بزرگ",
            "حلقه نور دور خودرو",
            "پس‌زمینه روشن با دمای بزرگ",
            "بنفش و صورتی با نور چراغ",
            "گرافیتی بدون قاب شیشه‌ای",
            "نورپردازی استودیویی",
            "شیشه هماهنگ با رنگ خودرو",
            "آسمان غروب پشت خودرو",
            "تک‌رنگ و ساده با فونت درشت",
            "افق شبانه شهر",
            "Ảnh Hubble",
            "Ảnh từ trạm ISS",
            "Ảnh Apollo 17",
            "Ảnh từ trạm ISS",
            "Ảnh Hubble, ít rối mắt",
            "خودرو و شهر ۸ بیتی",
            "گرید مسابقه‌ای رترو",
            "چهار طیف سبز کلاسیک",
    };
    /** Nhóm (thẻ con trong Cài đặt → Giao diện). */
    static final String[] GROUPS = {"پایه", "هم‌رنگ خودرو", "پیکسلی"};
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

    /** Kiểu mới (6..18): xe ở giữa, vẽ phần giữa như "شفق قطبی" + nền ảnh. */
    static boolean isNew(int s) { return s >= COLOR_FIRST; }
    static boolean isPixel(int s) { return s >= PIXEL_FIRST && s < COUNT; }
    /** Bảng màu / nền đổi theo màu xe. */
    static boolean followsCarColor(int s) { return s >= COLOR_FIRST && s < SPACE_FIRST; }
}
