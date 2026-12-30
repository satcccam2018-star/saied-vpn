// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.io.File;

/**
 * Hai giao diện Tối / Sáng theo mẫu "kính tối trên nền cực quang".
 *
 * Tiết kiệm RAM: không dùng ảnh nào. Nền là vài đốm màu loang (RadialGradient) vẽ thẳng bằng GPU; vì nền đã
 * mờ sẵn nên thẻ kính chỉ cần một lớp màu trong suốt + viền sáng là trông như kính mờ, không phải tạo
 * ảnh mờ. Toạ độ theo hệ thiết kế 1776x720 của HomeView.
 */
final class Theme {
    private static final String PREFS = "carhome", KEY_LIGHT = "light";

    final boolean light;
    final int base;                        // màu nền dưới cùng
    private final float[] bx, by, br;      // tâm và bán kính các đốm màu
    private final Shader[] blobs;
    private final int[] colors;
    final int glass, glassPressed;         // lớp màu của thẻ kính
    final int rim, rimSoft, sheen, sheenSoft;
    final int title, sub, label, icon, accent, cover, coverIcon, track, progress, playBg, playFg, skip;

    private Theme(boolean light, int base, float[] bx, float[] by, float[] br, int[] colors,
                  int glass, int glassPressed, int rim, int rimSoft, int sheen, int sheenSoft,
                  int title, int sub, int label, int icon, int accent, int cover, int coverIcon,
                  int track, int progress, int playBg, int playFg, int skip) {
        this.light = light;
        this.base = base;
        this.colors = colors;
        this.bx = bx;
        this.by = by;
        this.br = br;
        blobs = new Shader[colors.length];
        for (int i = 0; i < colors.length; i++) {
            int c = colors[i];
            int half = (((c >>> 24) / 2) << 24) | (c & 0xFFFFFF);
            blobs[i] = new RadialGradient(bx[i], by[i], br[i], new int[]{c, half, c & 0xFFFFFF},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        this.glass = glass;
        this.glassPressed = glassPressed;
        this.rim = rim;
        this.rimSoft = rimSoft;
        this.sheen = sheen;
        this.sheenSoft = sheenSoft;
        this.title = title;
        this.sub = sub;
        this.label = label;
        this.icon = icon;
        this.accent = accent;
        this.cover = cover;
        this.coverIcon = coverIcon;
        this.track = track;
        this.progress = progress;
        this.playBg = playBg;
        this.playFg = playFg;
        this.skip = skip;
    }

    private static Theme dark, lightTheme;

    static Theme get(boolean light) {
        if (light) {
            if (lightTheme == null) lightTheme = new Theme(true, 0xFFE6ECF4,
                    new float[]{470, 1230, 1180, 520, 1560}, new float[]{130, 600, 160, 650, -150},
                    new float[]{560, 560, 420, 460, 560},
                    // đốm xanh đậm góc trên phải giữ chữ trắng "Outside 20℃ 11:20" của hãng dễ đọc
                    new int[]{0x8C6CCBEA, 0x80B3A2F2, 0x7380E0CC, 0x738FAEF2, 0xF2264D85},
                    0x73FFFFFF, 0xB3FFFFFF, 0xE6FFFFFF, 0x59FFFFFF, 0x80FFFFFF, 0x33FFFFFF,
                    0xFF13202E, 0xFF4C5866, 0xFF27323F, 0xFF1B2733, 0xFF0A93BC, 0x59FFFFFF, 0xFF8995A3,
                    0x1F000000, 0xFF13202E, 0xFF13202E, 0xFFFFFFFF, 0xFF13202E);
            return lightTheme;
        }
        if (dark == null) dark = new Theme(false, 0xFF05070D,
                new float[]{490, 1210, 1390, 510}, new float[]{150, 570, 50, 670},
                new float[]{560, 560, 440, 460},
                new int[]{0xD90F6D8C, 0xCC3A2A8F, 0x8C11A39A, 0x991B3F9E},
                0x61121824, 0x2EFFFFFF, 0x61FFFFFF, 0x0FFFFFFF, 0x1AFFFFFF, 0x0DFFFFFF,
                0xFFFFFFFF, 0x9EFFFFFF, 0xD1FFFFFF, 0xFFFFFFFF, 0xFF7FE3FF, 0x14FFFFFF, 0x8CFFFFFF,
                0x38FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF111111, 0xFFFFFFFF);
        return dark;
    }

    // ---------- Các kiểu màn hình chính có xe ở giữa (2026-11-23, theo 5 ảnh mẫu chủ xe duyệt) ----------
    // 1 Cực quang = giao diện tối hiện tại; 3 Ban ngày = giao diện sáng hiện tại (đổi điểm nhấn sang xanh dương);
    // 2 Sân khấu, 4 Neon, 5 Tối giản là bảng màu mới. Kính, chữ dùng chung cách vẽ của giao diện tối.
    private static Theme stage, day, neon, graphite;

    /** Bảng màu cho kiểu màn hình chính (HomeStyle). light chỉ dùng cho kiểu Hai nửa (nút sáng/tối trên thẻ nhạc). */
    static Theme forStyle(int style, boolean light) {
        switch (style) {
            case HomeStyle.CAR_AURORA: return get(false);
            case HomeStyle.CAR_STAGE:
                if (stage == null) stage = darkVariant(0xFF070B12,
                        new float[]{300, 1500, 900, 1300}, new float[]{-60, 600, 520, -100}, new float[]{520, 560, 420, 380},
                        new int[]{0x730F5E7A, 0x802C2370, 0x661D2A3A, 0x40143A55}, 0xFF7FE3FF);
                return stage;
            case HomeStyle.CAR_DAY:
                if (day == null) day = new Theme(true, 0xFFE6ECF4,
                        new float[]{300, 1500, 900, 1560}, new float[]{-60, 640, -80, -150},
                        new float[]{560, 600, 380, 520},
                        // đốm xanh đậm góc trên phải giữ chữ trắng trạng thái của hãng dễ đọc
                        new int[]{0xB3BFE3FF, 0x99E7D9FF, 0xCCFFFFFF, 0xF2264D85},
                        0x99FFFFFF, 0xD9FFFFFF, 0xF2FFFFFF, 0x80FFFFFF, 0x99FFFFFF, 0x40FFFFFF,
                        0xFF0F1622, 0xFF505C6B, 0xFF1B2733, 0xFF0F1622, 0xFF2F7CF6, 0x59FFFFFF, 0xFF8995A3,
                        0x26000000, 0xFF2F7CF6, 0xFF2F7CF6, 0xFFFFFFFF, 0xFF0F1622);
                return day;
            case HomeStyle.CAR_NEON:
                if (neon == null) neon = darkVariant(0xFF0A0B1C,
                        new float[]{960, 900, 300, 1600}, new float[]{300, 600, -100, 700}, new float[]{560, 420, 420, 420},
                        new int[]{0x38FF3FA4, 0x333AD7FF, 0x40271A66, 0x66140D2B}, 0xFFFF3FA4);
                return neon;
            case HomeStyle.CAR_MINIMAL:
                if (graphite == null) graphite = darkVariant(0xFF0E1013,
                        new float[]{900, 300}, new float[]{560, -100}, new float[]{420, 400},
                        new int[]{0x1AFFFFFF, 0x0DFFFFFF}, 0xFF9AD8C5);
                return graphite;
            default:
                if (HomeStyle.isNew(style)) return newStyle(style);
                return get(light);
        }
    }

    // ---------- 13 kiểu mới (2026-11-27, chủ xe duyệt ảnh mẫu): nền là ẢNH dựng sẵn (res/drawable-nodpi/bg_*) ----------
    // Theo màu xe / Không gian: mỗi kiểu 3 ảnh + 3 màu nhấn theo màu xe (0 trắng, 1 đen, 2 đỏ — như HomeView.CAR_RES).
    // Pixel: 1 ảnh 320x120 vẽ không làm mịn (mỗi điểm = 6 px), khung ô viền cứng, chữ VT323.
    static volatile int carColor;                 // màu xe đang chọn (prefs car_color), đọc ở current()
    static android.content.res.Resources res;     // để nạp ảnh nền (Theme không giữ Context)
    private static final Theme[] newThemes = new Theme[HomeStyle.COUNT * 3];
    private static final float[] NONE_F = {};
    private static final int[] NONE_I = {};

    int bgRes;                    // ảnh nền thay cho đốm màu (0 = đốm màu như cũ)
    boolean noRim;                // không viền / bóng kính (Tối giản)
    boolean pixel;                // kiểu pixel
    int pxPanel, pxEdge, pxShadow;
    int pxKind;                   // 1 thành phố đêm, 2 hoàng hôn retro, 3 máy chơi game (xe đổi sang 4 sắc xanh lục)

    // [kiểu-6][màu xe] = {màu nền, màu nhấn, lớp kính}
    private static final int[][][] COLOR_PAL = {
            {{0xFF070A10, 0xFF59C6F0, 0x12FFFFFF}, {0xFF08090B, 0xFFD6DDE6, 0x12FFFFFF}, {0xFF0B0709, 0xFFFF6A5C, 0x12FFFFFF}}, // Phòng trưng bày
            {{0xFF0A1420, 0xFF7FD6FF, 0x1AA0D2FF}, {0xFF08090C, 0xFF9CC4FF, 0x14C8D7EB}, {0xFF12070B, 0xFFFF5A6A, 0x1AFF788C}}, // Kính nhuộm
            {{0xFF0E1B3A, 0xFFFFB36B, 0x660A0E1E}, {0xFF05070F, 0xFFFFCF8A, 0x73050814}, {0xFF120B24, 0xFFFFB36B, 0x6B0A0818}}, // Hoàng hôn
            {{0xFFE9EDF2, 0xFF0A84FF, 0xD9FFFFFF}, {0xFF0C0D0F, 0xFFFFFFFF, 0x0DFFFFFF}, {0xFF141012, 0xFFE23A48, 0x0DFFFFFF}}, // Tối giản
            {{0xFF050816, 0xFF3EE0FF, 0xD10C1224}, {0xFF040507, 0xFFB48CFF, 0xD610101A}, {0xFF0A0510, 0xFFFF3E7A, 0xD11C0A18}}, // Neon
    };
    private static final int[] SPACE_ACC = {0xFF8FD8FF, 0xFFC8D2E6, 0xFFFF6A78};
    // pixel: {nền, khung, viền, bóng, nhấn, chữ, chữ phụ}
    private static final int[][] PIXEL_PAL = {
            {0xFF0B0F2A, 0xFF141A3C, 0xFFF2F2F2, 0xFF05071A, 0xFFFF4D6D, 0xFFF2F2F2, 0xFF9AA4D6},
            {0xFF1A0B2E, 0xFF2A1250, 0xFFFFD166, 0xFF0D0518, 0xFFFF6EC7, 0xFFFFF4E0, 0xFFE0A8FF},
            {0xFF9BBC0F, 0xFF8BAC0F, 0xFF0F380F, 0xFF306230, 0xFF0F380F, 0xFF0F380F, 0xFF306230},
    };
    private static final int[][] BG_COLOR = {
            {R.drawable.bg_mau1_0, R.drawable.bg_mau1_1, R.drawable.bg_mau1_2},
            {R.drawable.bg_mau2_0, R.drawable.bg_mau2_1, R.drawable.bg_mau2_2},
            {R.drawable.bg_mau3_0, R.drawable.bg_mau3_1, R.drawable.bg_mau3_2},
            {R.drawable.bg_mau4_0, R.drawable.bg_mau4_1, R.drawable.bg_mau4_2},
            {R.drawable.bg_mau5_0, R.drawable.bg_mau5_1, R.drawable.bg_mau5_2},
    };
    private static final int[] BG_PIXEL = {R.drawable.bg_px1, R.drawable.bg_px2, R.drawable.bg_px3};

    /** Chữ / biểu tượng trên nền màu nhấn: tối nếu màu nhấn sáng (vd. trắng), trắng nếu không. */
    private static int onAccent(int a) {
        float l = 0.299f * ((a >> 16) & 0xFF) + 0.587f * ((a >> 8) & 0xFF) + 0.114f * (a & 0xFF);
        return l > 170 ? 0xFF111111 : 0xFFFFFFFF;
    }

    private static Theme plain(boolean light, int base, int glass, int accent) {
        if (light) return new Theme(true, base, NONE_F, NONE_F, NONE_F, NONE_I,
                glass, 0xFFFFFFFF, 0xF2FFFFFF, 0x80FFFFFF, 0x99FFFFFF, 0x40FFFFFF,
                0xFF0F1622, 0xFF505C6B, 0xFF1B2733, 0xFF0F1622, accent, 0x59FFFFFF, 0xFF8995A3,
                0x26000000, accent, accent, onAccent(accent), 0xFF0F1622);
        return new Theme(false, base, NONE_F, NONE_F, NONE_F, NONE_I,
                glass, 0x2EFFFFFF, 0x61FFFFFF, 0x0FFFFFFF, 0x1AFFFFFF, 0x0DFFFFFF,
                0xFFFFFFFF, 0x9EFFFFFF, 0xD1FFFFFF, 0xFFFFFFFF, accent, 0x14FFFFFF, 0x8CFFFFFF,
                0x38FFFFFF, accent, accent, onAccent(accent), 0xFFFFFFFF);
    }

    private static Theme newStyle(int style) {
        int cc = Math.max(0, Math.min(2, carColor)), key = HomeStyle.isPixel(style) ? style * 3 : style * 3 + cc;
        if (newThemes[key] != null) return newThemes[key];
        Theme t;
        if (HomeStyle.isPixel(style)) {
            int k = style - HomeStyle.PIXEL_FIRST;
            int[] p = PIXEL_PAL[k];
            boolean light = k == 2;
            t = new Theme(light, p[0], NONE_F, NONE_F, NONE_F, NONE_I,
                    p[1], p[3], 0, 0, 0, 0,
                    p[5], p[6], p[5], p[5], p[4], p[3], p[6],
                    (p[6] & 0xFFFFFF) | 0x66000000, p[4], p[4], light ? 0xFF9BBC0F : 0xFFFFFFFF, p[5]);
            t.pixel = true;
            t.pxPanel = p[1]; t.pxEdge = p[2]; t.pxShadow = p[3]; t.pxKind = k + 1;
            t.bgRes = BG_PIXEL[k];
        } else if (style < HomeStyle.SPACE_FIRST) {
            int k = style - HomeStyle.COLOR_FIRST;
            int[] p = COLOR_PAL[k][cc];
            t = plain(k == 3 && cc == 0, p[0], p[2], p[1]);
            t.noRim = k == 3;
            t.bgRes = BG_COLOR[k][cc];
        } else {
            // kiểu Không gian đã gỡ 28/11 (HomeStyle.saved đã đổi sang "Cực quang"); lỡ tới đây thì nền trơn, không ảnh
            t = plain(false, 0xFF05060A, 0x9E0E1018, SPACE_ACC[cc]);
        }
        newThemes[key] = t;
        return t;
    }

    private static Typeface pixelFont;

    /** Phông VT323 (res/font, có dấu tiếng Việt); lỗi thì dùng Roboto. */
    static Typeface pixelFont() {
        if (pixelFont == null) {
            try { pixelFont = res.getFont(R.font.vt323); } catch (Throwable e) { pixelFont = regular(); }
        }
        return pixelFont;
    }

    /** Bảng màu đang dùng theo cài đặt (kiểu màn hình chính + sáng/tối). */
    static Theme current(Context c) {
        res = c.getApplicationContext().getResources();
        carColor = Math.max(0, Math.min(2, c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("car_color", 0)));
        Theme t = forStyle(HomeStyle.saved(c), savedLight(c));
        return sport ? t.sportVariant() : t;
    }

    private static Theme darkVariant(int base, float[] bx, float[] by, float[] br, int[] colors, int accent) {
        return new Theme(false, base, bx, by, br, colors,
                0x61121824, 0x2EFFFFFF, 0x61FFFFFF, 0x0FFFFFFF, 0x1AFFFFFF, 0x0DFFFFFF,
                0xFFFFFFFF, 0x9EFFFFFF, 0xD1FFFFFF, 0xFFFFFFFF, accent, 0x14FFFFFF, 0x8CFFFFFF,
                0x38FFFFFF, accent, accent, 0xFFFFFFFF, 0xFFFFFFFF);
    }

    // ---------- Chế độ lái Sport (2026-11-23): gạt cần số sang ngang khi ở D, đồng hồ taplo đổi đỏ ----------
    // MainActivity đọc số đang vào (CarInfo.gear) mỗi giây khi màn hình chính hiện; ở Sport mọi giao diện chuyển sang
    // tông đỏ: đốm nền đỏ / cam / đỏ thẫm, màu nhấn đỏ. Về D thì trở lại như cũ.
    static volatile boolean sport;
    private Theme sportTheme;
    private static final int[] SPORT_DARK = {0xFFB3121F, 0xFF5E0A14, 0xFFE0452B, 0xFF7A1020, 0xFF3A0A12};
    private static final int[] SPORT_LIGHT = {0xFFFFB3B3, 0xFFFFD6C2, 0xFFFFFFFF, 0xFF8C1C2B, 0xFFFFC2C2};

    /** Bản đỏ của bảng màu này (tạo một lần). */
    Theme sportVariant() {
        if (sportTheme != null) return sportTheme;
        int[] pal = light ? SPORT_LIGHT : SPORT_DARK;
        int[] cs = new int[colors.length];
        for (int i = 0; i < cs.length; i++) cs[i] = (colors[i] & 0xFF000000) | (pal[i % pal.length] & 0xFFFFFF);
        int red = light ? 0xFFD3202E : 0xFFFF4B4B;
        sportTheme = new Theme(light, light ? 0xFFF4E8E8 : 0xFF0D0507, bx, by, br, cs,
                glass, glassPressed, rim, rimSoft, sheen, sheenSoft,
                title, sub, label, icon, red, cover, coverIcon,
                track, red, playBg == accent ? red : playBg, playBg == accent ? 0xFFFFFFFF : playFg, skip);
        sportTheme.bgRes = bgRes; // kiểu có ảnh nền: giữ ảnh, chỉ đổi màu nhấn sang đỏ
        sportTheme.noRim = noRim;
        sportTheme.pixel = pixel;
        sportTheme.pxPanel = pxPanel; sportTheme.pxEdge = pxEdge; sportTheme.pxShadow = pxShadow; sportTheme.pxKind = pxKind;
        return sportTheme;
    }

    static boolean savedLight(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_LIGHT, false);
    }

    static void saveLight(Context c, boolean light) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LIGHT, light).apply();
    }

    // Nền chỉ gồm các dải màu loang mịn, nên vẽ sẵn một lần vào ảnh nhỏ 1/4 kích thước (444x180, khoảng 320 KB)
    // rồi phóng to khi vẽ: nhìn như nhau nhưng GPU đỡ phải tô 5 hình tròn lớn ở mỗi khung hình (gây giật chữ chạy).
    private static final int BG_DIV = 4;
    private Bitmap bg;
    private static final Theme[] bgOwners = new Theme[2]; // [0] cũ hơn, [1] mới nhất

    /** Bỏ ảnh nền của mọi bảng màu trừ keep (null = bỏ hết): Car Home bị che, hoặc vừa chuyển mờ xong. */
    static void releaseBackdrops(Theme keep) {
        for (int i = 0; i < bgOwners.length; i++) {
            Theme t = bgOwners[i];
            if (t == null || t == keep) continue;
            t.bg = null; // không recycle(): để Android tự giải phóng khi không còn khung hình nào dùng
            bgOwners[i] = null;
        }
    }

    /**
     * Dọn bộ đệm GPU của tiến trình (ảnh đã đưa lên GPU, phông chữ, lớp tạm): Car Home bị che, hoặc sau màn chào Sport.
     * Cửa sổ nào còn hiện sẽ tự đưa lại phần cần dùng ở khung hình kế (vài ms). Hàm ẩn của Android, lỗi thì bỏ qua.
     */
    static void trimGpu() {
        try {
            Class.forName("android.view.ThreadedRenderer").getMethod("trimMemory", int.class)
                    .invoke(null, android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
        } catch (Throwable ignored) { }
    }
    private final RectF full = new RectF(0, 0, 1776, 720);
    private final Paint bgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Rect bgSrc = new android.graphics.Rect();
    private volatile Bitmap preBg;

    /** Nạp sẵn ảnh nền (gọi ở luồng phụ trước khi đổi sang kiểu này) để khung đầu không phải giải nén ảnh. */
    void preload() {
        if (bgRes == 0 || bg != null || preBg != null || res == null) return;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inScaled = false;
            Bitmap b = android.graphics.BitmapFactory.decodeResource(res, bgRes, o);
            if (b != null) { b.prepareToDraw(); preBg = b; }
        } catch (Throwable ignored) { }
    }

    /**
     * Vẽ nền phủ vùng rộng w, cao 720 (canvas đã được scale về hệ thiết kế cao 720). Ảnh nền vẽ theo 1776 rồi
     * giãn ngang cho vừa w (1920 khi chạy toàn màn hình); nền chỉ là các đốm màu loang nên giãn không lộ.
     */
    void drawBackdrop(Canvas c, float w) { drawBackdrop(c, w, 255); }

    /** Như trên, với độ đậm alpha (0..255) để lộ nhẹ app bên dưới (lớp phủ MinAI). */
    void drawBackdrop(Canvas c, float w, int alpha) {
        bgPaint.setAlpha(alpha);
        full.right = w;
        if (bg == null) {
            // Chỉ giữ ảnh nền của 2 bảng màu dùng gần nhất (cần 2 lúc chuyển mờ thường ↔ Sport), mỗi ảnh ~0,3 MB
            // (ảnh nền của kiểu mới: 0,05–3 MB).
            if (bgOwners[0] != null && bgOwners[0] != this && bgOwners[1] != null && bgOwners[1] != this) {
                if (bgOwners[0].bg != null) { bgOwners[0].bg.recycle(); bgOwners[0].bg = null; }
                bgOwners[0] = null;
            }
            if (bgRes != 0 && preBg != null) { bg = preBg; preBg = null; } // đã nạp sẵn ở luồng phụ (đổi có hiệu ứng)
            else if (bgRes != 0 && res != null) { // kiểu có ảnh nền
                try {
                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inScaled = false;
                    bg = android.graphics.BitmapFactory.decodeResource(res, bgRes, o);
                } catch (Throwable e) { bg = null; }
            }
            if (bg == null) {
                bg = Bitmap.createBitmap(1776 / BG_DIV, 720 / BG_DIV, Bitmap.Config.ARGB_8888);
                Canvas bc = new Canvas(bg);
                bc.scale(1f / BG_DIV, 1f / BG_DIV);
                bc.drawColor(base);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
                for (int i = 0; i < blobs.length; i++) {
                    bp.setShader(blobs[i]);
                    bc.drawCircle(bx[i], by[i], br[i], bp);
                }
                if ((base >>> 24) == 0xFF) bg.setHasAlpha(false); // nền đặc: GPU khỏi phải trộn màu cả màn hình (hình không đổi)
            }
            if (bgOwners[0] == null) { bgOwners[0] = bgOwners[1]; bgOwners[1] = this; }
            else if (bgOwners[1] == null) bgOwners[1] = this;
            if (bgOwners[0] == null && bgOwners[1] != this) bgOwners[0] = this;
        } else if (bgOwners[1] != this) { // dùng lại: đưa lên mới nhất
            if (bgOwners[0] == this) { bgOwners[0] = bgOwners[1]; bgOwners[1] = this; }
        }
        if (bgRes != 0) { // ảnh 1920 rộng: màn hình hẹp hơn (1776) thì cắt bớt hai bên thay vì bóp ảnh
            int iw = bg.getWidth(), ih = bg.getHeight(), cw = Math.min(iw, Math.round(iw * w / 1920f));
            bgSrc.set((iw - cw) / 2, 0, (iw + cw) / 2, ih);
            bgPaint.setFilterBitmap(!pixel); // pixel: phóng to giữ ô vuông sắc nét
            c.drawBitmap(bg, bgSrc, full, bgPaint);
            return;
        }
        c.drawBitmap(bg, null, full, bgPaint);
    }

    // ---------- Thẻ kính ----------
    /** Dải bóng chéo của thẻ kính chiếm khung (x, y, w, h). */
    Shader sheen(float x, float y, float w, float h) {
        return new LinearGradient(x, y, x + w, y + h,
                new int[]{sheen, sheen & 0xFFFFFF, sheen & 0xFFFFFF, sheenSoft},
                new float[]{0f, 0.38f, 0.7f, 1f}, Shader.TileMode.CLAMP);
    }

    /** Viền sáng (đậm ở góc trên trái) của thẻ kính chiếm khung (x, y, w, h). */
    Shader rim(float x, float y, float w, float h) {
        return new LinearGradient(x, y, x + w, y + h,
                new int[]{rim, rimSoft, rimSoft, rim & 0x7FFFFFFF},
                new float[]{0f, 0.4f, 0.6f, 1f}, Shader.TileMode.CLAMP);
    }

    /** Vẽ thẻ kính tại r với hai shader tạo từ sheen()/rim() cho đúng khung đó. r bị thu vào 0,8 px. */
    void glass(Canvas c, Paint p, RectF r, float rad, boolean down, Shader sh, Shader rm, float stroke) {
        if (pixel) { pixelBox(c, p, r.left, r.top, r.width(), r.height(), down); return; }
        p.setStyle(Paint.Style.FILL);
        if (noRim) { // Tối giản: chỉ một lớp màu, không viền, không bóng
            p.setColor(down ? glassPressed : glass);
            c.drawRoundRect(r, rad, rad, p);
            return;
        }
        p.setColor(down ? glassPressed : glass);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(sh);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(rm);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        r.inset(stroke / 2, stroke / 2);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    /** Khung kiểu game 8-bit: nền đặc, viền cứng 6 px (không bo góc), bóng đặc lệch 12 px xuống phải. */
    void pixelBox(Canvas c, Paint p, float x, float y, float w, float h, boolean down) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        boolean aa = p.isAntiAlias();
        p.setAntiAlias(false);
        p.setColor(pxShadow);
        c.drawRect(x + 12, y + 12, x + w + 12, y + h + 12, p);
        p.setColor(pxEdge);
        c.drawRect(x, y - 6, x + w, y + h + 6, p);
        c.drawRect(x - 6, y, x + w + 6, y + h, p);
        p.setColor(down ? pxShadow : pxPanel);
        c.drawRect(x, y, x + w, y + h, p);
        p.setAntiAlias(aa);
    }

    // ---------- Phông chữ ----------
    // Phông mặc định của xe là phông Trung Quốc, vẽ chữ "à" rộng bất thường. Dùng thẳng Roboto có sẵn trên
    // xe (chỉ đọc file); thiếu file thì dùng phông mặc định.
    private static Typeface regular, medium, thin;

    static Typeface regular() { return regular != null ? regular : (regular = font("Roboto-Regular", "sans-serif")); }
    static Typeface medium() { return medium != null ? medium : (medium = font("Roboto-Medium", "sans-serif-medium")); }
    static Typeface light() { return thin != null ? thin : (thin = font("Roboto-Light", "sans-serif-light")); }

    /**
     * Chữ đậm trong một đoạn chữ. KHÔNG dùng StyleSpan(Typeface.BOLD) trên xe: ROM sửa fonts.xml nên
     * Typeface.create(…, BOLD) trả null → StyleSpan.apply gọi null.getStyle() → Car Home sập (2026-11-24, chạm Bản đồ).
     * Span này gán thẳng Roboto-Medium do Car Home tự nạp.
     */
    static android.text.style.MetricAffectingSpan boldSpan() {
        return new android.text.style.MetricAffectingSpan() {
            @Override public void updateMeasureState(android.text.TextPaint p) { apply(p); }
            @Override public void updateDrawState(android.text.TextPaint p) { apply(p); }
            private void apply(android.text.TextPaint p) {
                Typeface t = medium();
                if (t != null) p.setTypeface(t); else p.setFakeBoldText(true);
            }
        };
    }

    private static Typeface font(String file, String family) {
        File f = new File("/system/fonts/" + file + ".ttf");
        if (f.canRead()) {
            try {
                return Typeface.createFromFile(f);
            } catch (RuntimeException ignored) { /* dùng phông mặc định */ }
        }
        return Typeface.create(family, Typeface.NORMAL);
    }
}
