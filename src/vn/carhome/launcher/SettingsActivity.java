// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;

/**
 * Cài đặt Car Home (2026-11-23, chủ xe yêu cầu): mở từ ô "تنظیمات Car Home" ở màn hình chính (cài đặt của xe vẫn vào từ bảng
 * kéo xuống của hãng). Hiện chọn "پوسته صفحه اصلی": 6 kiểu, mỗi kiểu một ảnh thu nhỏ vẽ thật bằng chính
 * HomeView (không dùng ảnh có sẵn). Chạm một kiểu: lưu lại, đánh dấu, rồi quay về màn hình chính với kiểu mới.
 *
 * Ảnh thu nhỏ 480x180 (1/4 màn hình), 6 ảnh ~2 MB, chỉ tồn tại khi màn hình này mở; vẽ lần lượt mỗi khung một ảnh để
 * màn hình hiện ra ngay.
 *
 * 2026-11-28 (0.44, chủ xe: "đang rối, làm gọn kiểu iPad"): cột danh mục bên trái (Giao diện, Bố cục, Tự đổi, Hiển thị, Điều khiển,
 * Lái xe, Nhật ký), nội dung bên phải; công tắc gom thành thẻ có tiêu đề nhỏ, mỗi dòng một công tắc kiểu iOS. Vùng chạm ghi lại
 * ngay lúc vẽ (hit()) nên hình và chỗ bấm luôn khớp nhau.
 */
public final class SettingsActivity extends Activity {
    private SettingsView view;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        view = new SettingsView(this);
        setContentView(view);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.fullScreen(this);
    }

    /** Vẽ màn hình chính kiểu s, bố cục l (1920x720) thu nhỏ còn w x h bằng chính HomeView (số liệu mẫu, để xem trước / đo độ sáng). */
    static Bitmap renderHome(Context c, int s, int l, boolean light, int w, int h) {
        try {
            HomeView hv = new HomeView(c, Theme.forStyle(s, light));
            hv.setStyle(s, Theme.forStyle(s, light));
            hv.setLayoutId(l);
            hv.setDrive(CarInfo.GEAR_D, 24, 3, 1);
            hv.setCarInfo("22:16", "جمعه ۱۱ دی", 27, "کولر ۲۲° · باد ۳");
            hv.setMedia(true, "Anh Nhớ Em", "Tuấn Hưng", "موسیقی", 102_000, 271_000, true);
            hv.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            hv.layout(0, 0, 1920, 720);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.scale(w / 1920f, h / 720f);
            hv.draw(cv);
            return b;
        } catch (Throwable e) {
            return Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        }
    }

    /** Độ sáng trung bình 0–255 (độ chói Rec.601) của cả màn hình chính kiểu s — để xếp kiểu "sáng" / "tối" (AutoTheme.LUMA). */
    static int measureLuma(Context c, int s, boolean light) {
        Bitmap b = renderHome(c, s, Layouts.saved(c), light, 240, 90);
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        b.recycle();
        long sum = 0;
        for (int v : px) sum += (299 * ((v >> 16) & 255) + 587 * ((v >> 8) & 255) + 114 * (v & 255)) / 1000;
        return (int) (sum / Math.max(1, px.length));
    }

    @Override protected void onDestroy() {
        view.release();
        super.onDestroy();
    }

    private static final class SettingsView extends View {
        // ----- Khung kiểu iPad: cột danh mục trái + nội dung phải (toạ độ thiết kế, cao 720) -----
        private static final float M = 36, SIDE_Y = 22, SIDE_W = 310, SIDE_H = 676, ITEM_Y = 150, ITEM_STEP = 59, ITEM_H = 52;
        private static final float ROW_H = 70, SW_W = 64, SW_H = 36;
        private static final int ON_GREEN = 0xFF34C759; // công tắc bật: xanh lá như iOS
        // Trang: 0 kiểu, 1 bố cục, 2 tự đổi, 3..5 = nhóm công tắc Features.PAGES, 6 nhật ký
        private static final int PG_STYLE = 0, PG_LAYOUT = 1, PG_AUTO = 2, PG_FEAT = 3, PG_LOG = 6, PG_STATS = 7, PG_SOUND = 8, PG_PERM = 9, PG_DONATE = 10; // PG_STATS / PG_SOUND / PG_PERM: mở màn riêng; PG_DONATE: mã QR ủng hộ (cuối danh mục)
        private static final String[] PG_NAMES = {"ظاهر و پوسته", "چیدمان صفحه", "تغییر خودکار", Features.PAGES[0], Features.PAGES[1], Features.PAGES[2], "گزارش سیستم", "اطلاعات خودرو", "صدا", "مجوزهای برنامه", "Ủng hộ tôi"};
        private static final int[] PG_COLORS = {0xFF0A84FF, 0xFF5E5CE6, 0xFFFF9F0A, 0xFF30B0C7, 0xFF34C759, 0xFFFF453A, 0xFF8E8E93, 0xFFBF5AF2, 0xFFFF2D55, 0xFF64D2FF, 0xFFFF375F};
        private final int[] pages;        // các trang có trong bản đang chạy (bản chia sẻ thiếu "Lái xe")
        private int page = PG_STYLE;

        private final Activity act;
        private final Handler handler = new Handler();
        private final Bitmap[] thumbs = new Bitmap[HomeStyle.COUNT];
        private final Bitmap[] layThumbs = new Bitmap[Layouts.COUNT];
        private int sub;                  // nhóm kiểu đang xem (HomeStyle.GROUPS)
        private int selectedLayout;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path clip = new android.graphics.Path();
        private Theme theme;
        private int selected, pressed = NONE;
        private static final int NONE = -1, HIT_BACK = -20, HIT_SUB = -30, HIT_PAGE = -100, HIT_LAYOUT = 300, HIT_AUTO = 400, HIT_AUTO_ROW = 420,
                HIT_FEATURE = 500, HIT_YTQ = 700, HIT_LOG_ON = 200, HIT_LOG_MARK = 201, HIT_LOG_SEND = 202, HIT_LOG_CLEAR = 203;
        // Vùng chạm: ghi lại lúc vẽ
        private final float[] hx0 = new float[96], hy0 = new float[96], hx1 = new float[96], hy1 = new float[96];
        private final int[] hid = new int[96];
        private int hits;
        private final java.util.ArrayList<Features.F> rowsF = new java.util.ArrayList<>();
        private String logMsg;            // kết quả bấm gần nhất (đánh dấu / gửi / xoá)
        private boolean logMsgBad;
        private long clearArmedUntil;     // bấm Xoá lần 1 → trong 3 giây bấm lần nữa mới xoá
        private final Runnable logTick = new Runnable() {
            @Override public void run() { if (page == PG_LOG || page == PG_AUTO) { invalidate(); handler.postDelayed(this, 1000); } }
        };
        private float scale = 1, dw = HomeView.DW;
        private boolean closing;
        private Bitmap qr;                // ảnh mã QR ủng hộ: chỉ giữ khi đang xem trang "Ủng hộ tôi"

        SettingsView(Activity a) {
            super(a);
            act = a;
            selected = HomeStyle.saved(a);
            selectedLayout = Layouts.saved(a);
            sub = HomeStyle.group(selected);
            Features.load(a);
            theme = Theme.current(a);
            int n = 0;
            int[] tmp = new int[PG_NAMES.length];
            for (int i = 0; i < PG_NAMES.length; i++)
                if (i < PG_FEAT || i >= PG_LOG || Features.pageAvailable(i - PG_FEAT)) tmp[n++] = i;
            { // "اطلاعات خودرو", "صدا" lên đầu; còn lại giữ thứ tự (Quyền ứng dụng nằm cuối, sau Nhật ký)
                int[] o = new int[n]; int k = 0;
                o[k++] = PG_STATS; o[k++] = PG_SOUND;
                for (int i = 0; i < n; i++) if (tmp[i] != PG_STATS && tmp[i] != PG_SOUND) o[k++] = tmp[i];
                tmp = o;
            }
            pages = java.util.Arrays.copyOf(tmp, n);
            handler.post(makeNext);
        }

        /** Vẽ ảnh thu nhỏ kế tiếp (mỗi lần một ảnh để không chặn khung hình). */
        private final Runnable makeNext = new Runnable() {
            @Override public void run() {
                if (page == PG_LAYOUT) {
                    for (int l = 0; l < Layouts.COUNT; l++) {
                        if (layThumbs[l] != null) continue;
                        layThumbs[l] = renderHome(getContext(), selected, l, Theme.savedLight(getContext()), 480, 180);
                        invalidate();
                        handler.post(this);
                        return;
                    }
                    return;
                }
                if (page != PG_STYLE) return;
                for (int i = HomeStyle.GROUP_START[sub]; i < HomeStyle.GROUP_END[sub]; i++) {
                    if (thumbs[i] != null) continue;
                    thumbs[i] = renderHome(getContext(), i, selectedLayout, Theme.savedLight(getContext()), 480, 180);
                    invalidate();
                    handler.post(this);
                    return;
                }
            }
        };

        /** Bỏ ảnh thu nhỏ không còn hiện (đỡ RAM, ảnh nền kiểu mới nặng) rồi vẽ ảnh của trang / nhóm đang xem. */
        private void refreshThumbs() {
            for (int i = 0; i < thumbs.length; i++)
                if (thumbs[i] != null && (page != PG_STYLE || HomeStyle.group(i) != sub)) { thumbs[i].recycle(); thumbs[i] = null; }
            if (page != PG_LAYOUT) for (int l = 0; l < layThumbs.length; l++) if (layThumbs[l] != null) { layThumbs[l].recycle(); layThumbs[l] = null; }
            Theme.releaseBackdrops(theme);
            handler.removeCallbacks(makeNext);
            handler.post(makeNext);
            handler.removeCallbacks(logTick);
            if (page == PG_LOG || page == PG_AUTO) handler.post(logTick); // trạng thái / đếm ngược
            if (page == PG_DONATE) {
                if (qr == null) try { qr = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.ung_ho_qr); } catch (Throwable e) { qr = null; }
            } else if (qr != null) { qr.recycle(); qr = null; }
        }

        private void setPage(int p) {
            if (p == PG_STATS || p == PG_SOUND || p == PG_PERM) { // màn riêng, toàn màn hình
                act.startActivity(new android.content.Intent(act, p == PG_STATS ? StatsActivity.class : p == PG_SOUND ? SoundActivity.class : PermsActivity.class));
                act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit);
                return;
            }
            if (p != page) { page = p; refreshThumbs(); }
        }

        private void setSub(int k) { if (k != sub) { sub = k; refreshThumbs(); } }

        void release() {
            handler.removeCallbacksAndMessages(null);
            for (int i = 0; i < thumbs.length; i++) if (thumbs[i] != null) { thumbs[i].recycle(); thumbs[i] = null; }
            for (int i = 0; i < layThumbs.length; i++) if (layThumbs[i] != null) { layThumbs[i].recycle(); layThumbs[i] = null; }
            if (qr != null) { qr.recycle(); qr = null; }
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            scale = h / HomeView.DH;
            dw = w / scale;
        }

        private float cx() { return M + SIDE_W + 34; }   // mép trái nội dung
        private float cr() { return dw - M; }            // mép phải nội dung

        private void zone(int id, float x0, float y0, float x1, float y1) {
            if (hits >= hid.length) return;
            hid[hits] = id; hx0[hits] = x0; hy0[hits] = y0; hx1[hits] = x1; hy1[hits] = y1; hits++;
        }

        private int hit(float x, float y) {
            for (int i = hits - 1; i >= 0; i--) if (x >= hx0[i] && x <= hx1[i] && y >= hy0[i] && y <= hy1[i]) return hid[i];
            return NONE;
        }

        private int cardColor(Theme t) { return t.light ? 0xA6FFFFFF : 0x1CFFFFFF; }
        private int lineColor(Theme t) { return t.light ? 0x1F000000 : 0x1FFFFFFF; }
        private static final int ON_ACCENT = 0xFF0B1A16;

        @Override protected void onDraw(Canvas c) {
            Theme t = theme;
            hits = 0;
            rowsF.clear();
            c.save();
            c.scale(scale, scale);
            t.drawBackdrop(c, dw);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(t.light ? 0x33FFFFFF : 0x66000000); // làm dịu nền cho thẻ nổi lên
            c.drawRect(0, 0, dw, HomeView.DH, paint);
            drawSidebar(c, t);
            float x = cx(), w = cr() - x;
            label(c, PG_NAMES[page], x, 76, 38, t.title, Theme.medium(), 0, 0);
            if (page == PG_STYLE) drawStyles(c, t, x, w);
            else if (page == PG_LAYOUT) drawLayouts(c, t, x, w);
            else if (page == PG_AUTO) drawAuto(c, t, x, w);
            else if (page == PG_LOG) drawLog(c, t, x, w);
            else if (page == PG_DONATE) drawDonate(c, t, x, w);
            else drawFeatures(c, t, x, w, page - PG_FEAT);
            c.restore();
        }

        /** Cột trái: nút Quay lại (xe không có phím Back), tiêu đề, danh mục, dòng phiên bản + bản quyền. */
        private void drawSidebar(Canvas c, Theme t) {
            r.set(M, SIDE_Y, M + SIDE_W, SIDE_Y + SIDE_H);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(t.light ? 0x8CFFFFFF : 0x24FFFFFF);
            c.drawRoundRect(r, 28, 28, paint);
            float x = M + 14, w = SIDE_W - 28;
            pill(c, t, x, 38, 150, 48, pressed == HIT_BACK, false);
            label(c, "‹  Quay lại", x + 75, 38 + 32, 22, t.title, Theme.regular(), 0, 0, Paint.Align.CENTER);
            zone(HIT_BACK, x - 6, 28, x + 170, 96);
            label(c, "تنظیمات Car Home", x + 10, 130, 34, t.title, Theme.medium(), 0, 0);
            final float ITEM_STEP = pages.length > 10 ? 44 : pages.length > 9 ? 48 : pages.length > 8 ? 52 : SettingsView.ITEM_STEP, ITEM_H = pages.length > 10 ? 40 : pages.length > 9 ? 44 : pages.length > 8 ? 48 : SettingsView.ITEM_H; // 30/11: thêm "Ủng hộ tôi" → 11 mục // 29/11: thêm "صدا" → 9 mục, thu khoảng cách cho khỏi đè dòng bản quyền
            for (int i = 0; i < pages.length; i++) {
                int pg = pages[i];
                float y = ITEM_Y + i * ITEM_STEP;
                boolean on = pg == page, down = pressed == HIT_PAGE - i;
                if (on || down) {
                    r.set(x, y, x + w, y + ITEM_H);
                    paint.setColor(on ? t.accent : t.light ? 0x14000000 : 0x1FFFFFFF);
                    c.drawRoundRect(r, 14, 14, paint);
                }
                float is = Math.min(36, ITEM_H - 6), ix = x + 10, iy = y + (ITEM_H - is) / 2;
                r.set(ix, iy, ix + is, iy + is);
                paint.setColor(PG_COLORS[pg]);
                c.drawRoundRect(r, 10, 10, paint);
                glyph(c, pg, ix + is / 2, iy + is / 2);
                label(c, PG_NAMES[pg], x + 62, y + ITEM_H / 2 + 9, 24, on ? ON_ACCENT : t.title, on ? Theme.medium() : Theme.regular(), 0, w - 76);
                zone(HIT_PAGE - i, x, y - 4, x + w, y + ITEM_H + 4);
            }
            label(c, "Car Home " + BuildConfig.VERSION_NAME, x + 10, 662, 17, t.sub, Theme.regular(), 0, w - 20);
            label(c, "© 2026 legiatien97 + AI", x + 10, 685, 17, t.sub, Theme.regular(), 0, w - 20);
        }

        /** Hình nhỏ màu trắng trong ô màu của danh mục (chỉ dùng nét thẳng / tròn / chữ nhật: không dùng Path phóng to). */
        private void glyph(Canvas c, int pg, float x, float y) {
            paint.setColor(0xFFFFFFFF);
            paint.setStrokeWidth(2.4f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            switch (pg) {
                case PG_STYLE: // khung ảnh + mặt trời
                    r.set(x - 10, y - 8, x + 10, y + 8); c.drawRoundRect(r, 3, 3, paint);
                    paint.setStyle(Paint.Style.FILL); c.drawCircle(x - 4, y - 2, 2.6f, paint);
                    paint.setStyle(Paint.Style.STROKE); c.drawLine(x - 2, y + 5, x + 3, y, paint); c.drawLine(x + 3, y, x + 7, y + 4, paint);
                    break;
                case PG_LAYOUT: // lưới: 1 ô lớn + 2 ô nhỏ
                    paint.setStyle(Paint.Style.FILL);
                    r.set(x - 10, y - 9, x - 1, y + 9); c.drawRoundRect(r, 2.5f, 2.5f, paint);
                    r.set(x + 2, y - 9, x + 10, y - 1); c.drawRoundRect(r, 2.5f, 2.5f, paint);
                    r.set(x + 2, y + 2, x + 10, y + 9); c.drawRoundRect(r, 2.5f, 2.5f, paint);
                    break;
                case PG_AUTO: // đồng hồ
                    c.drawCircle(x, y, 10, paint); c.drawLine(x, y, x, y - 6, paint); c.drawLine(x, y, x + 4.5f, y + 2.5f, paint);
                    break;
                case PG_FEAT: // màn hình
                    r.set(x - 11, y - 9, x + 11, y + 5); c.drawRoundRect(r, 3, 3, paint);
                    c.drawLine(x - 5, y + 10, x + 5, y + 10, paint); c.drawLine(x, y + 5, x, y + 10, paint);
                    break;
                case PG_FEAT + 1: // vô lăng
                    c.drawCircle(x, y, 10, paint);
                    paint.setStyle(Paint.Style.FILL); c.drawCircle(x, y, 2.8f, paint); paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(x - 9.5f, y - 1, x - 3, y, paint); c.drawLine(x + 3, y, x + 9.5f, y - 1, paint); c.drawLine(x, y + 3, x, y + 9.5f, paint);
                    break;
                case PG_FEAT + 2: // đồng hồ tốc độ
                    r.set(x - 10, y - 8, x + 10, y + 12); c.drawArc(r, 180, 180, false, paint);
                    c.drawLine(x, y + 3, x + 5, y - 3, paint);
                    paint.setStyle(Paint.Style.FILL); c.drawCircle(x, y + 3, 2.2f, paint);
                    break;
                case PG_STATS: // biểu đồ cột
                    paint.setStyle(Paint.Style.FILL);
                    r.set(x - 10, y + 1, x - 5, y + 9); c.drawRoundRect(r, 1.5f, 1.5f, paint);
                    r.set(x - 2.5f, y - 9, x + 2.5f, y + 9); c.drawRoundRect(r, 1.5f, 1.5f, paint);
                    r.set(x + 5, y - 3, x + 10, y + 9); c.drawRoundRect(r, 1.5f, 1.5f, paint);
                    break;
                case PG_DONATE: { // trái tim: 2 hình tròn + 1 hình vuông xoay 45°
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(x - 4.2f, y - 3, 5.6f, paint);
                    c.drawCircle(x + 4.2f, y - 3, 5.6f, paint);
                    c.save(); c.rotate(45, x, y + 2);
                    r.set(x - 5.9f, y - 3.9f, x + 5.9f, y + 7.9f); c.drawRect(r, paint);
                    c.restore();
                    break;
                }
                default: // nhật ký: 3 dòng
                    for (int k = -1; k <= 1; k++) {
                        paint.setStyle(Paint.Style.FILL); c.drawCircle(x - 9, y + k * 6.5f, 1.6f, paint);
                        paint.setStyle(Paint.Style.STROKE); c.drawLine(x - 4, y + k * 6.5f, x + 10, y + k * 6.5f, paint);
                    }
            }
            paint.setStyle(Paint.Style.FILL);
        }

        /** Trang "ظاهر و پوسته": thanh chọn nhóm kiểu iOS + 6 ảnh thu nhỏ (3 cột). */
        private void drawStyles(Canvas c, Theme t, float x, float w) {
            float segW = 190, segH = 50, segY = 100;
            int n = HomeStyle.GROUPS.length;
            r.set(x, segY, x + n * segW, segY + segH);
            paint.setColor(t.light ? 0x1A000000 : 0x24FFFFFF);
            c.drawRoundRect(r, 15, 15, paint);
            for (int k = 0; k < n; k++) {
                float sx = x + k * segW;
                boolean on = k == sub;
                if (on) {
                    r.set(sx + 4, segY + 4, sx + segW - 4, segY + segH - 4);
                    paint.setColor(t.accent);
                    c.drawRoundRect(r, 11, 11, paint);
                }
                label(c, HomeStyle.GROUPS[k], sx + segW / 2, segY + 33, 22, on ? ON_ACCENT : t.title, Theme.medium(), 0, segW - 16, Paint.Align.CENTER);
                zone(HIT_SUB - k, sx, segY - 6, sx + segW, segY + segH + 6);
            }
            String hint = sub == 1 ? "رنگ پس‌زمینه هماهنگ با رنگ خودرو (برای تغییر رنگ روی خودرو نگه دارید)" : sub == 2 ? "سبک رترو ۸ بیتی" : "برای انتخاب یک پوسته لمس کنید";
            label(c, hint, cr(), segY + 33, 19, t.sub, Theme.regular(), 0, w - n * segW - 30, Paint.Align.RIGHT);
            float gap = 24, tw = (w - 2 * gap) / 3, th = tw * 0.375f, top = 176, step = th + 64;
            for (int i = HomeStyle.GROUP_START[sub]; i < HomeStyle.GROUP_END[sub]; i++) {
                int cell = i - HomeStyle.GROUP_START[sub];
                float tx = x + (cell % 3) * (tw + gap), ty = top + (cell / 3) * step;
                boolean sel = i == selected;
                thumb(c, t, thumbs[i], tx, ty, tw, th, 18, sel, pressed == i);
                boolean br = AutoTheme.bright(getContext(), i);
                label(c, HomeStyle.NAMES[i], tx + 2, ty + th + 32, 23, sel ? t.accent : t.title, Theme.medium(), 0, tw * 0.48f);
                label(c, (br ? "☀ Sáng · " : "") + HomeStyle.NOTES[i], tx + tw - 2, ty + th + 32, 16, t.sub, Theme.regular(), 0, tw * 0.52f, Paint.Align.RIGHT);
                zone(i, tx, ty, tx + tw, ty + th + 44);
            }
        }

        /** Ảnh thu nhỏ bo góc + viền chọn + dấu tích. */
        private void thumb(Canvas c, Theme t, Bitmap b, float x, float y, float w, float h, float rad, boolean sel, boolean down) {
            r.set(x, y, x + w, y + h);
            c.save();
            if (down) c.scale(0.97f, 0.97f, r.centerX(), r.centerY());
            if (b != null) {
                clip.rewind();
                clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                c.drawBitmap(b, null, r, bmp);
                c.restore();
            } else {
                paint.setColor(0x26FFFFFF);
                c.drawRoundRect(r, rad, rad, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sel ? 4 : 1.5f);
            paint.setColor(sel ? t.accent : t.light ? 0x59000000 : 0x40FFFFFF);
            c.drawRoundRect(r, rad, rad, paint);
            paint.setStyle(Paint.Style.FILL);
            if (sel) { // dấu chọn ở góc trên phải
                float kx = r.right - 24, ky = r.top + 24;
                paint.setColor(t.accent);
                c.drawCircle(kx, ky, 15, paint);
                paint.setColor(0xFFFFFFFF);
                paint.setStrokeWidth(3.2f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(kx - 7, ky, kx - 2, ky + 5, paint);
                c.drawLine(kx - 2, ky + 5, kx + 8, ky - 5, paint);
            }
            c.restore();
        }

        /** Trang "چیدمان صفحه": 11 ảnh thu nhỏ (4 cột), vẽ bằng kiểu đang chọn. */
        private void drawLayouts(Canvas c, Theme t, float x, float w) {
            label(c, "چیدمان خودرو، موزیک، کاشی‌ها و کارپلی", x + 150, 76, 19, t.sub, Theme.regular(), 0, w - 150 - 520);
            float gap = 20, tw = (w - 3 * gap) / 4, th = tw * 0.375f, top = 106, step = th + 46;
            for (int l = 0; l < Layouts.COUNT; l++) {
                float tx = x + (l % 4) * (tw + gap), ty = top + (l / 4) * step;
                boolean sel = l == selectedLayout;
                thumb(c, t, layThumbs[l], tx, ty, tw, th, 14, sel, pressed == HIT_LAYOUT + l);
                label(c, l + ". " + Layouts.NAMES[l], tx + 2, ty + th + 27, 20, sel ? t.accent : t.title, Theme.medium(), 0, tw * 0.62f);
                label(c, Layouts.NOTES[l], tx + tw - 2, ty + th + 27, 15, t.sub, Theme.regular(), 0, tw * 0.38f, Paint.Align.RIGHT);
                zone(HIT_LAYOUT + l, tx, ty, tx + tw, ty + th + 34);
            }
        }

        /** Tiêu đề nhỏ của một phần (chữ hoa, xám như iOS). */
        private void section(Canvas c, Theme t, String s, float x, float y) {
            label(c, s, x + 6, y, 16, t.sub, Theme.medium(), 0.08f, 0);
        }

        /** Nền thẻ gom nhóm n dòng. */
        private void card(Canvas c, Theme t, float x, float y, float w, int n) {
            r.set(x, y, x + w, y + n * ROW_H);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(cardColor(t));
            c.drawRoundRect(r, 18, 18, paint);
            paint.setColor(lineColor(t));
            for (int k = 1; k < n; k++) c.drawRect(x + 22, y + k * ROW_H - 0.75f, x + w, y + k * ROW_H + 0.75f, paint);
        }

        /** Một dòng trong thẻ: tên, ghi chú nhỏ, công tắc kiểu iOS bên phải. */
        private void row(Canvas c, Theme t, int id, String title, String note, boolean on, float x, float y, float w) {
            if (pressed == id) {
                r.set(x + 3, y + 3, x + w - 3, y + ROW_H - 3);
                paint.setColor(t.light ? 0x12000000 : 0x14FFFFFF);
                c.drawRoundRect(r, 15, 15, paint);
            }
            float tw = w - 22 - SW_W - 44;
            if (note == null || note.isEmpty()) label(c, title, x + 22, y + 44, 24, t.title, Theme.regular(), 0, tw);
            else {
                label(c, title, x + 22, y + 31, 24, t.title, Theme.regular(), 0, tw);
                label(c, note, x + 22, y + 55, 16, t.sub, Theme.regular(), 0, tw);
            }
            float sx = x + w - 22 - SW_W, sy = y + (ROW_H - SW_H) / 2;
            r.set(sx, sy, sx + SW_W, sy + SW_H);
            paint.setColor(on ? ON_GREEN : t.light ? 0x33000000 : 0x40FFFFFF);
            c.drawRoundRect(r, SW_H / 2, SW_H / 2, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(on ? sx + SW_W - SW_H / 2 : sx + SW_H / 2, sy + SW_H / 2, SW_H / 2 - 3, paint);
            zone(id, x, y, x + w, y + ROW_H);
        }

        /** Trang "تغییر خودکار": khoảng thời gian, 3 công tắc, trạng thái lần đổi tới. */
        private void drawAuto(Canvas c, Theme t, float x, float w) {
            Context ctx = getContext();
            int mode = AutoTheme.mode(ctx), n = AutoTheme.LABELS.length;
            section(c, t, "تغییر خودکار پوسته پس از", x, 120);
            float gap = 10, bw = (w - (n - 1) * gap) / n, by = 132, bh = 54;
            for (int m = 0; m < n; m++) {
                float bx = x + m * (bw + gap);
                pill(c, t, bx, by, bw, bh, pressed == HIT_AUTO + m, m == mode);
                label(c, AutoTheme.LABELS[m], bx + bw / 2, by + 35, 22, m == mode ? ON_ACCENT : t.title, Theme.medium(), 0, bw - 14, Paint.Align.CENTER);
                zone(HIT_AUTO + m, bx, by - 6, bx + bw, by + bh + 6);
            }
            section(c, t, "KHI ĐỔI", x, 224);
            float cy = 236;
            card(c, t, x, cy, w, 3);
            int g = HomeStyle.group(selected);
            row(c, t, HIT_AUTO_ROW, "Đổi qua tất cả " + HomeStyle.SHOWN + " مدل", "Tắt: chỉ đổi trong nhóm “" + HomeStyle.GROUPS[g] + "” của kiểu đang dùng",
                    AutoTheme.all(ctx), x, cy, w);
            row(c, t, HIT_AUTO_ROW + 1, "Đổi cả bố cục", "Xe, thẻ nhạc, đồng hồ và các ô bay sang chỗ mới (đang mở YouTube / CarPlay thì giữ bố cục)",
                    AutoTheme.layouts(ctx), x, cy + ROW_H, w);
            boolean skip = AutoTheme.skipBright(ctx), night = AutoTheme.nightNow();
            StringBuilder br = new StringBuilder();
            for (int s = 0; s < HomeStyle.COUNT; s++)
                if (!HomeStyle.removed(s) && AutoTheme.bright(ctx, s)) br.append(br.length() > 0 ? ", " : "").append(HomeStyle.NAMES[s]);
            String note = "فعلی: " + (night ? "trời tối" : "trời sáng") + " (" + AutoTheme.nightWhy + ")  ·  Kiểu sáng: " + (br.length() > 0 ? br : "ندارد");
            row(c, t, HIT_AUTO_ROW + 2, "در شب به حالت روشن تغییر نکند", note, skip, x, cy + 2 * ROW_H, w);

            int nx = AutoTheme.next(ctx, selected);
            String next = nx == selected ? "giữ nguyên (không có kiểu tối khác)" : HomeStyle.NAMES[nx];
            String st;
            if (mode == AutoTheme.OFF) st = "Đang tắt: giao diện chỉ đổi khi bạn chọn.";
            else if (mode == AutoTheme.IGNITION) st = "Đổi ở lần nổ máy tới  →  " + next;
            else {
                long left = AutoTheme.remaining(ctx);
                st = left <= 0 ? "Đổi ngay khi về màn hình chính  →  " + next : "Lần đổi tới: còn " + AutoTheme.fmt(left) + "  →  " + next;
            }
            label(c, st, x + 6, 498, 27, t.title, Theme.medium(), 0, w);
            label(c, "Chỉ đổi khi màn hình chính đang hiện; đang bị app khác che thì đổi khi bạn quay về. Có hiệu ứng quét trong 1 giây.",
                    x + 6, 536, 18, t.sub, Theme.regular(), 0, w);
        }

        /** Trang công tắc (Hiển thị / Điều khiển / Lái xe): các phần xếp 2 cột, mỗi phần một thẻ. */
        private void drawFeatures(Canvas c, Theme t, float x, float w, int pg) {
            float gap = 28, colW = (w - gap) / 2;
            float[] y = {104, 104};
            Features.F[][] secs = Features.SECTIONS[pg];
            for (int s = 0; s < secs.length; s++) {
                int n = 0;
                for (Features.F f : secs[s]) if (Features.available(f)) n++;
                if (n == 0) continue;
                int col = y[0] <= y[1] ? 0 : 1; // phần kế tiếp vào cột đang thấp hơn
                float sx = x + col * (colW + gap), sy = y[col];
                section(c, t, Features.SECTION_NAMES[pg][s], sx, sy + 20);
                card(c, t, sx, sy + 32, colW, n);
                int k = 0;
                for (Features.F f : secs[s]) {
                    if (!Features.available(f)) continue;
                    row(c, t, HIT_FEATURE + rowsF.size(), f.label, f.note, f.on, sx, sy + 32 + k * ROW_H, colW);
                    rowsF.add(f);
                    k++;
                }
                y[col] = sy + 32 + n * ROW_H + 26;
            }
            if (pg == 0) { // 30/11: chất lượng YouTube mặc định (trang Hiển thị) — 5 nút chọn một
                int col = y[0] <= y[1] ? 0 : 1;
                float sx = x + col * (colW + gap), sy = y[col];
                section(c, t, "YOUTUBE (RIUTUBE)", sx, sy + 20);
                r.set(sx, sy + 32, sx + colW, sy + 32 + ROW_H + 64);
                paint.setStyle(Paint.Style.FILL); paint.setColor(cardColor(t)); c.drawRoundRect(r, 18, 18, paint);
                label(c, "کیفیت پیش‌فرض ویدیو", sx + 22, sy + 32 + 31, 24, t.title, Theme.regular(), 0, colW - 44);
                label(c, "حداکثر 1080p · قابل تغییر برای هر ویدیو", sx + 22, sy + 32 + 55, 16, t.sub, Theme.regular(), 0, colW - 44);
                int cur = YtPanel.quality(getContext());
                float bx = sx + 22, bw = (colW - 44 - 4 * 8) / 5f, by = sy + 32 + ROW_H + 6;
                for (int i = 0; i < YtPanel.QUALITIES.length; i++) {
                    boolean on = YtPanel.QUALITIES[i] == cur;
                    r.set(bx + i * (bw + 8), by, bx + i * (bw + 8) + bw, by + 44);
                    paint.setColor(on ? t.accent : t.light ? 0x14000000 : 0x1FFFFFFF);
                    c.drawRoundRect(r, 22, 22, paint);
                    label(c, YtPanel.QUALITY_NAMES[i], bx + i * (bw + 8) + bw / 2, by + 30, 19, on ? ON_ACCENT : t.title, on ? Theme.medium() : Theme.regular(), 0, 0, Paint.Align.CENTER);
                    zone(HIT_YTQ + i, bx + i * (bw + 8), by - 4, bx + i * (bw + 8) + bw, by + 48);
                }
            }
            label(c, "تغییرات بلافاصله اعمال می‌شوند.", cr(), 690, 17, t.sub, Theme.regular(), 0, 0, Paint.Align.RIGHT);
        }

        /** Trang Nhật ký: công tắc ghi, trạng thái, 3 nút Đánh dấu / Gửi / Xoá, lời giải thích. */
        /** Trang "Ủng hộ tôi": ảnh mã QR chuyển khoản (VietQR) giữa vùng nội dung + một dòng chữ bên dưới. */
        private void drawDonate(Canvas c, Theme t, float x, float w) {
            float top = 104, maxH = 520;
            float bw = qr != null ? qr.getWidth() : 843, bh = qr != null ? qr.getHeight() : 923;
            float h = maxH, wq = h * bw / bh, qx = x + (w - wq) / 2;
            r.set(qx - 14, top - 14, qx + wq + 14, top + h + 14);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);                     // nền trắng: điện thoại quét mã dễ hơn kể cả khi giao diện tối
            c.drawRoundRect(r, 28, 28, paint);
            if (qr != null && !qr.isRecycled()) {
                r.set(qx, top, qx + wq, top + h);
                c.drawBitmap(qr, null, r, bmp);
            } else label(c, "Không tải được mã QR", x + w / 2, top + h / 2, 22, 0xFF8E8E93, Theme.regular(), 0, 0, Paint.Align.CENTER);
            label(c, "Car Home فارسی — نسخه اختصاصی بایک U5 Plus", x + w / 2, top + h + 62, 26, t.title, Theme.medium(), 0, w, Paint.Align.CENTER);
        }

        private void drawLog(Canvas c, Theme t, float x, float w) {
            Context ctx = getContext();
            section(c, t, "NHẬT KÝ XE · THỬ XE THỰC TẾ KHÔNG CẦN NỐI MÁY TÍNH", x, 124);
            card(c, t, x, 136, w, 1);
            boolean on = CarLog.on(ctx);
            row(c, t, HIT_LOG_ON, "ثبت گزارش خودرو", "Log mọi app + trạng thái xe mỗi phút (RAM, nhiệt, mạng, Bluetooth, tốc độ). Tối đa ~30 MB, tự bỏ phần cũ.",
                    on, x, 136, w);
            label(c, CarLog.status(ctx), x + 6, 256, 25, t.title, Theme.regular(), 0, w);
            String busy = CarLog.busy();
            String sub = busy != null ? busy : logMsg != null ? logMsg : CarLog.lastSend(ctx);
            if (sub != null && !sub.isEmpty())
                label(c, sub, x + 6, 292, 20, busy == null && logMsgBad ? 0xFFFFB547 : t.sub, Theme.regular(), 0, w);
            float gap = 20, bw = (w - 2 * gap) / 3, by = 322, bh = 76;
            boolean armed = SystemClock.uptimeMillis() < clearArmedUntil;
            String[] names = {"Đánh dấu lúc này", busy != null ? "Đang gửi…" : "ارسال به سرور", armed ? "برای پاک کردن دوباره لمس کنید" : "پاک کردن گزارش"};
            for (int i = 0; i < 3; i++) {
                float bx = x + i * (bw + gap);
                boolean primary = i == 0 && on;
                pill(c, t, bx, by, bw, bh, pressed == HIT_LOG_MARK + i, primary);
                int col = primary ? ON_ACCENT : i == 2 && armed ? 0xFFFFB547 : t.title;
                label(c, names[i], bx + bw / 2, by + 48, 25, col, Theme.medium(), 0, bw - 30, Paint.Align.CENTER);
                zone(HIT_LOG_MARK + i, bx, by, bx + bw, by + bh);
            }
            float y = 456;
            String[] notes = {
                    "Thấy lỗi lúc đang thử xe: mở đây bấm “Đánh dấu lúc này” để máy tính biết chỗ cần xem.",
                    "Trước khi gửi, Car Home xoá vị trí GPS, số điện thoại, địa chỉ MAC và mã MinAI khỏi nhật ký.",
                    "Gửi xong máy chủ trả mã nhật ký: báo mã đó cho máy tính để tải về phân tích. Cần mã MinAI và có mạng."};
            for (String s : notes) { label(c, "•  " + s, x + 6, y, 19, t.sub, Theme.regular(), 0, w); y += 38; }
        }

        private void logAction(int p) {
            Context ctx = getContext();
            if (p == HIT_LOG_ON) {
                CarLog.setOn(ctx, !CarLog.on(ctx));
                logMsg = CarLog.on(ctx) ? "Đã bật ghi nhật ký" : "Đã tắt ghi (nhật ký cũ vẫn còn, gửi được)";
                logMsgBad = false;
            } else if (p == HIT_LOG_MARK) {
                if (!CarLog.on(ctx)) { logMsg = "Bật \u201cGhi nhật ký xe\u201d trước rồi mới đánh dấu"; logMsgBad = true; return; }
                logMsg = "Đã đánh dấu #" + CarLog.mark(ctx);
                logMsgBad = false;
            } else if (p == HIT_LOG_SEND) {
                if (CarLog.sizeBytes(ctx) == 0) { logMsg = "Chưa có nhật ký để gửi"; logMsgBad = true; return; }
                logMsg = null;
                CarLog.send(ctx, (ok, msg) -> { logMsg = msg; logMsgBad = !ok; invalidate(); });
            } else if (p == HIT_LOG_CLEAR) {
                long now = SystemClock.uptimeMillis();
                if (now < clearArmedUntil) {
                    clearArmedUntil = 0;
                    CarLog.clear(ctx);
                    logMsg = "Đã xoá nhật ký trên xe";
                    logMsgBad = false;
                } else {
                    clearArmedUntil = now + 3000;
                    handler.postDelayed(this::invalidate, 3100);
                }
            }
        }

        private void pill(Canvas c, Theme t, float x, float y, float w, float h, boolean down, boolean active) {
            r.set(x, y, x + w, y + h);
            if (down) r.inset(2, 2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(active ? t.accent : t.light ? 0x1F000000 : 0x24FFFFFF);
            c.drawRoundRect(r, h / 2, h / 2, paint);
            if (!active) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f);
                paint.setColor(t.light ? 0x40000000 : 0x40FFFFFF);
                c.drawRoundRect(r, h / 2, h / 2, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private void label(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf,
                           float spacing, float maxW) {
            label(c, s, x, y, size, color, tf, spacing, maxW, Paint.Align.LEFT);
        }

        private void label(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf,
                           float spacing, float maxW, Paint.Align align) {
            text.setTypeface(tf);
            text.setTextSize(size);
            text.setColor(color);
            text.setLetterSpacing(spacing);
            text.setTextAlign(align);
            CharSequence out = maxW > 0 ? TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END) : s;
            c.drawText(out, 0, out.length(), x, y, text);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (closing) return true;
            float x = e.getX() / scale, y = e.getY() / scale;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = hit(x, y);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pressed != NONE && hit(x, y) != pressed) { pressed = NONE; invalidate(); }
                    return true;
                case MotionEvent.ACTION_UP: {
                    int p = pressed;
                    pressed = NONE;
                    Context ctx = getContext();
                    if (p == HIT_BACK) { closing = true; act.finish(); act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit); }
                    else if (p <= HIT_PAGE && p > HIT_PAGE - pages.length) setPage(pages[HIT_PAGE - p]);
                    else if (p <= HIT_SUB && p > HIT_SUB - HomeStyle.GROUPS.length) setSub(HIT_SUB - p);
                    else if (p >= HIT_YTQ && p < HIT_YTQ + YtPanel.QUALITIES.length) YtPanel.setQuality(ctx, YtPanel.QUALITIES[p - HIT_YTQ]);
                    else if (p >= HIT_FEATURE && p < HIT_FEATURE + rowsF.size()) { Features.F f = rowsF.get(p - HIT_FEATURE); Features.set(ctx, f, !f.on); }
                    else if (p == HIT_AUTO_ROW) AutoTheme.setAll(ctx, !AutoTheme.all(ctx));
                    else if (p == HIT_AUTO_ROW + 1) AutoTheme.setLayouts(ctx, !AutoTheme.layouts(ctx));
                    else if (p == HIT_AUTO_ROW + 2) AutoTheme.setSkipBright(ctx, !AutoTheme.skipBright(ctx));
                    else if (p >= HIT_AUTO && p < HIT_AUTO + AutoTheme.LABELS.length) AutoTheme.setMode(ctx, p - HIT_AUTO);
                    else if (p >= HIT_LAYOUT && p < HIT_LAYOUT + Layouts.COUNT) chooseLayout(p - HIT_LAYOUT);
                    else if (p >= HIT_LOG_ON && p <= HIT_LOG_CLEAR) logAction(p);
                    else if (p >= 0 && p < HomeStyle.COUNT) choose(p);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    pressed = NONE;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        /** Lưu bố cục rồi về màn hình chính sau một chút để thấy dấu chọn. */
        private void chooseLayout(int l) {
            selectedLayout = l;
            Layouts.save(getContext(), l);
            closing = true;
            invalidate();
            handler.postDelayed(() -> {
                act.finish();
                act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit);
            }, 260);
        }

        /** Lưu kiểu, đổi nền màn hình này theo kiểu mới, rồi về màn hình chính sau một chút để thấy dấu chọn. */
        private void choose(int s) {
            selected = s;
            HomeStyle.save(getContext(), s);
            theme = Theme.current(getContext());
            closing = true;
            invalidate();
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    act.finish();
                    act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit);
                }
            }, 260);
        }
    }
}
