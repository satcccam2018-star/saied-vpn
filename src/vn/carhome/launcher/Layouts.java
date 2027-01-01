// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;

/**
 * 10 bố cục màn hình chính (2026-11-27, chủ xe duyệt bộ ảnh "bo-cuc-10", mẫu 1–10; mẫu 0 = bố cục đang dùng).
 * Mỗi bố cục có 2 trạng thái: màn chính, và lúc mở YouTube / CarPlay (khung app + các phần thu gọn bên cạnh).
 * Toạ độ thiết kế rộng 1920 × cao 720, chép từ ~/Music/car-ui-designs/make_10_bo_cuc.py; màn hình hẹp hơn (1776, cột trái
 * của hãng hiện) thì HomeView co toạ độ ngang theo tỉ lệ.
 *
 * Phần tử: {loại, x, y, w, h, a, b, c, d, e, f}
 */
final class Layouts {
    static final int MUSIC = 1,   // a = 1: thẻ gọn (1 hàng)
            CLOCK = 2,            // h = cỡ chữ, a = canh (0 trái, 1 giữa, 2 phải), b = 1: có ngày
            CAR = 3,              // x, y = góc trên trái, w = rộng
            TILES = 4,            // a = cột, b = hàng, c = 1 chỉ biểu tượng / 2 không nền kính, d = khe, e = cỡ biểu tượng, f = cỡ chữ
            DOCK = 5,             // a = 1 dọc, b = 1 có chữ
            STRIP = 6,            // dải số P R N D · nhiệt độ trong xe · mức gió
            CARD = 7,             // thẻ lớn: trong xe · gió · số
            STAT = 8,             // a = 0 nhiệt độ ngoài trời, 1 nhiệt độ trong xe
            PANEL = 9,            // nền kính trơn (khối bento, nền ô)
            INFOBAR = 10,         // thanh thông tin trên cùng (mẫu 6)
            APP = 11,             // chỗ khung YouTube / CarPlay
            SIDE = 12,            // chỗ YouTube khi CarPlay cũng đang mở (không có thì chia đôi khung APP)
            APPS_BTN = 13;        // nút "Ứng dụng" góc trên trái

    static final int COUNT = 11;
    static final String[] NAMES = {"چیدمان فعلی", "ستون آیکون فشرده", "خودرو در ستون راست", "موسیقی و کاشی‌ها راست", "نوار کناری چپ",
            "دو نیمه متقارن", "نوار اطلاعات بالا", "داک پایین", "شبکه بنتو", "داک متنی پایین", "روز روشن"};
    static final String[] NOTES = {"چیدمان استاندارد فعلی", "بیشترین فضای برنامه", "نمایش همیشگی خودرو", "ستون راست ثابت", "شبیه کارپلی",
            "نیمی برنامه، نیمی خودرو", "ساعت و دنده همیشه فعال", "داک ثابت در پایین", "کارت‌های منظم مربعی", "خوانایی بالا", "مناسب تم روز روشن"};

    private static final float[] BTN = {APPS_BTN};
    private static final float[] TOP_STRIP = {STRIP, 560, 24, 540, 56};

    // [bố cục][0 = màn chính, 1 = đang mở app][phần tử]
    static final float[][][][] L = {
            null, // 0: bố cục cũ (HomeView tự vẽ như trước)
            { // 1 · Cột ô thu gọn
                    {BTN, {MUSIC, 60, 110, 540, 550}, {CLOCK, 660, 110, 520, 110, 1, 1}, {CAR, 640, 300, 600},
                            {TILES, 1320, 110, 540, 550, 2, 3, 0, 20, 54, 25}, {STRIP, 660, 600, 600, 64}},
                    {BTN, {APP, 60, 110, 1640, 550}, {TILES, 1720, 110, 140, 550, 1, 6, 1, 14, 46, 0},
                            {CLOCK, 330, 22, 200, 54, 0, 0}, {STRIP, 560, 24, 520, 56}}},
            { // 2 · Xe ở cột phải
                    {BTN, {CLOCK, 60, 120, 600, 120, 0, 1}, {MUSIC, 60, 330, 600, 330}, {CAR, 700, 200, 620},
                            {TILES, 1360, 110, 500, 550, 2, 3, 0, 20, 54, 25}, {STRIP, 720, 600, 600, 64}},
                    {BTN, {APP, 60, 110, 1180, 550}, {SIDE, 1270, 110, 590, 550}, {CAR, 1280, 120, 560},
                            {MUSIC, 1270, 400, 590, 110, 1}, {TILES, 1270, 530, 590, 130, 6, 1, 1, 10, 40, 0}, TOP_STRIP}},
            { // 3 · Nhạc + ô bên phải
                    {BTN, {CLOCK, 1360, 20, 500, 52, 2, 0}, {CAR, 160, 90, 760}, {MUSIC, 1000, 110, 860, 300},
                            {TILES, 1000, 430, 860, 230, 3, 2, 0, 16, 44, 23}, {CARD, 160, 470, 780, 190}},
                    {BTN, {CLOCK, 1360, 20, 500, 52, 2, 0}, {APP, 60, 110, 1220, 550}, {SIDE, 1300, 110, 560, 550},
                            {MUSIC, 1300, 110, 560, 180, 1}, {TILES, 1300, 310, 560, 350, 2, 3, 0, 14, 40, 21}, TOP_STRIP}},
            { // 4 · Thanh điều hướng trái (nút Ứng dụng nằm trong thanh)
                    {{DOCK, 30, 30, 120, 660, 1, 0}, {CLOCK, 190, 34, 700, 44, 0, 1}, {CAR, 190, 150, 820},
                            {MUSIC, 1060, 110, 820, 330}, {STAT, 1060, 460, 400, 200, 0}, {STAT, 1480, 460, 400, 200, 1},
                            {CARD, 190, 520, 820, 140}},
                    {{DOCK, 30, 30, 120, 660, 1, 0}, {CLOCK, 190, 34, 400, 44, 0, 0}, {APP, 190, 110, 1690, 580},
                            {STRIP, 620, 30, 540, 56}}},
            { // 5 · Chia đôi màn
                    {BTN, {CLOCK, 60, 120, 600, 130, 0, 1}, {TILES, 60, 360, 600, 300, 3, 2, 0, 16, 46, 22}, {CAR, 700, 150, 620},
                            {MUSIC, 1340, 110, 520, 550}, {CARD, 700, 470, 620, 190}},
                    {BTN, {APP, 60, 110, 900, 550}, {SIDE, 1000, 110, 860, 550}, {CAR, 1000, 110, 480},
                            {CLOCK, 1480, 120, 380, 80, 2, 1}, {MUSIC, 1000, 340, 860, 150, 1},
                            {TILES, 1000, 510, 860, 150, 6, 1, 1, 12, 40, 0}, TOP_STRIP}},
            { // 6 · Thanh thông tin trên (giờ, ngày, số, nhiệt độ, gió luôn hiện; nút Ứng dụng ở đầu thanh)
                    {{INFOBAR, 30, 24, 1860, 80}, {CAR, 80, 170, 720}, {MUSIC, 860, 130, 500, 560},
                            {TILES, 1390, 130, 500, 560, 2, 3, 0, 18, 46, 23}},
                    {{INFOBAR, 30, 24, 1860, 80}, {APP, 30, 130, 1440, 560}, {SIDE, 1500, 130, 390, 560},
                            {MUSIC, 1500, 130, 390, 330}, {TILES, 1500, 480, 390, 210, 3, 2, 1, 12, 36, 0}}},
            { // 7 · Dock dưới
                    {BTN, {CAR, 520, 130, 1000}, {CLOCK, 60, 120, 500, 100, 0, 1}, {CARD, 60, 330, 380, 200},
                            {MUSIC, 60, 560, 760, 120, 1}, {DOCK, 860, 560, 1000, 120, 0, 0}},
                    {BTN, {APP, 60, 110, 1200, 420}, {CAR, 1290, 140, 580}, {CLOCK, 1300, 380, 520, 70, 0, 1},
                            {MUSIC, 60, 560, 760, 120, 1}, {DOCK, 860, 560, 1000, 120, 0, 0}, TOP_STRIP}},
            { // 8 · Lưới bento
                    {BTN, {PANEL, 60, 110, 820, 550}, {CAR, 100, 200, 760}, {CLOCK, 80, 120, 500, 80, 0, 1},
                            {MUSIC, 900, 110, 620, 260, 1}, {STAT, 1540, 110, 320, 125, 0}, {STAT, 1540, 245, 320, 125, 1},
                            {TILES, 900, 390, 960, 270, 3, 2, 0, 16, 44, 22}, {STRIP, 80, 590, 780, 60}},
                    {BTN, {APP, 60, 110, 1240, 550}, {SIDE, 1320, 110, 540, 550}, {PANEL, 1320, 110, 540, 250},
                            {CAR, 1350, 150, 480}, {CLOCK, 1340, 120, 300, 40, 0, 0}, {MUSIC, 1320, 380, 540, 120, 1},
                            {TILES, 1320, 520, 540, 140, 6, 1, 1, 10, 38, 0}, TOP_STRIP}},
            { // 9 · Dock có chữ dưới đáy (nút Ứng dụng nằm trong dock)
                    {{DOCK, 30, 590, 1860, 110, 0, 1}, {CLOCK, 60, 26, 300, 44, 0, 0}, {CAR, 80, 110, 900},
                            {MUSIC, 1020, 110, 840, 450}, {STRIP, 80, 505, 900, 60}},
                    {{DOCK, 30, 590, 1860, 110, 0, 1}, {CLOCK, 60, 26, 300, 44, 0, 0}, {APP, 30, 100, 1300, 470},
                            {SIDE, 1350, 100, 540, 470}, {MUSIC, 1350, 100, 540, 470}, {STRIP, 400, 22, 560, 56}}},
            { // 10 · Nền sáng ban ngày (hợp kiểu "Ban ngày" / "Tối giản" xe trắng)
                    {BTN, {CLOCK, 60, 130, 600, 120, 0, 1}, {CAR, 620, 150, 700}, {PANEL, 1360, 110, 500, 550},
                            {TILES, 1380, 130, 460, 510, 2, 3, 2, 16, 50, 24}, {MUSIC, 60, 470, 520, 190, 1},
                            {STRIP, 620, 600, 700, 60}},
                    {BTN, {APP, 60, 110, 1260, 550}, {SIDE, 1360, 110, 500, 550}, {CLOCK, 1360, 110, 500, 90, 0, 1},
                            {CAR, 1350, 290, 520}, {DOCK, 1360, 540, 500, 120, 0, 0}, TOP_STRIP}},
    };

    private static final String PREFS = "carhome", KEY = "home_layout";

    private Layouts() {}

    static int saved(Context c) {
        int l = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0);
        return l >= 0 && l < COUNT ? l : 0;
    }

    static void save(Context c, int l) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, l).apply();
    }

    /** Phần tử đầu tiên loại type trong trạng thái này (null nếu không có). */
    static float[] find(int lay, boolean app, int type) {
        if (lay <= 0 || lay >= COUNT) return null;
        for (float[] e : L[lay][app ? 1 : 0]) if ((int) e[0] == type) return e;
        return null;
    }

    static float at(float[] e, int i) { return i < e.length ? e[i] : 0; }
}
