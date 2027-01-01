// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BitmapFactory;
import android.graphics.RadialGradient;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Màn hình chính "Hai nửa": trái là nhạc đang phát, phải là lưới 6 ô ứng dụng, thẻ dạng kính trên nền cực quang.
 *
 * Mọi thứ được vẽ bằng Canvas trong hệ toạ độ thiết kế 1776x720 (vùng nội dung của app trên xe:
 * màn hình 1920x720 trừ cột trái 144 px của hãng), rồi co giãn cho vừa kích thước thật. Không dùng ảnh.
 */
final class HomeView extends View {
    interface Listener {
        void onTile(int index);
        void onTileLongPress(int index);
        void onMediaCard();
        void onMediaKey(int which); // -1 = bài trước, 0 = phát/dừng, 1 = bài sau
        void onThemeToggle();
        void onAllApps();
        void onNeshan();
        void onTelewebion();
        void onCam360();
        void onDvr();
        void onBluetooth();
        void onWifiQuick();
        void onGallery();
    }

    static final float DW = 1776f, DH = 720f;
    // Bản chia sẻ (không Bản đồ, không MinAI): ô 0 = Điều hoà (app xe), ô 3 = Ứng dụng
    static final String[] LABELS = BuildConfig.LITE ? new String[]{"کولر", "تماس", "موسیقی", "برنامه‌ها", "یوتیوب", "تنظیمات"}
            : new String[]{"یوتیوب", "تماس", "موسیقی", "جیمی", "کارپلی", "تنظیمات"}; // ô 4: Video → CarPlay (chủ xe, 26/11)
    static final int[] ICON = BuildConfig.LITE ? new int[]{Icons.FAN, Icons.PHONE, Icons.MUSIC, Icons.APPS, Icons.VIDEO, Icons.SETTINGS}
            : new int[]{Icons.MAP, Icons.PHONE, Icons.MUSIC, Icons.MINAI, Icons.CARPLAY, Icons.SETTINGS};

    // Hình học (toạ độ thiết kế, cao 720). Bề rộng thiết kế là 1776 khi cột trái của hãng hiện; khi Car Home
    // chạy toàn màn hình (cột trái ẩn) thì rộng 1920 và phần dư được chia cho thẻ nhạc (1/2) và 3 ô (1/6 mỗi ô).
    static final float MX = 60, MY = 110, MH = 550;
    private float mediaH() { return 276f; }                     // thẻ nhạc
    private static final float CARD_GAP = 48;
    private float TY = 110, TH = 265, GAP = 20;                          // lưới ô (đổi theo kiểu màn hình)
    private int cols = 3;
    private float CTRL_Y = 580, playR = 56;
    private static final float SKIP_DX = 135;
    // Bố cục trong thẻ nhạc (đổi theo kiểu màn hình): ảnh bìa, chữ, thanh tiến trình
    private float coverX = MX + 40, coverY = MY + 40, coverS = 230, textX = MX + 310, srcY = MY + 112, titleY = MY + 172,
            artistY = MY + 222, titleSize = 38, barX = MX + 40, barY = MY + 336, barW = 720;
    private int style = HomeStyle.HALVES;
    private float lastWide = DW;
    private static final float THEME_Y = MY + 58;                        // nút sáng/tối
    private static final float RAD = 30;
    private float dw = DW, MW = 800, TX = 908, TW = 256, PLAY_X = 460, PREV_X = 325, NEXT_X = 595, THEME_X = MX + 800 - 58;
    private float titleW = 450;

    /** Tính lại vị trí các thẻ theo bề rộng thiết kế w (>= 1776). */
    private void layout(float w) {
        dw = w;
        lastWide = w;
        float extra = Math.max(0, w - DW);
        // پوسته یکپارچه و جمع‌وجور بایک U5 Plus برای همه استایل‌ها (بدون کاشی بزرگ و بدون هم‌پوشانی)
        MW = 460; cols = 6; TY = 616; TH = 68; GAP = 14;
        TW = (w - 120 - 5 * GAP) / 6f;
        TX = 60;
        coverX = MX + 20; coverY = MY + 20; coverS = 100;
        textX = MX + 138; srcY = MY + 48; titleY = MY + 86; artistY = MY + 118; titleSize = 26;
        titleW = MW - 156;
        barX = MX + 20; barW = MW - 40; barY = MY + 146;
        CTRL_Y = MY + 220; playR = 34;
        PLAY_X = MX + MW / 2;
        if (BuildConfig.LITE) { // 4 ô 2×2 chiếm đúng vùng của 6 ô cũ
            if (cols == 3) { TW = (3 * TW + GAP) / 2; cols = 2; } else TH = (3 * TH + GAP) / 2;
        }
        PREV_X = PLAY_X - (style == HomeStyle.CAR_MINIMAL ? 115 : SKIP_DX);
        NEXT_X = PLAY_X + (style == HomeStyle.CAR_MINIMAL ? 115 : SKIP_DX);
    }

    // Chuyển mờ nền khi đổi thường ↔ Sport: màu nhấn đổi ngay, nền cũ mờ dần trên nền mới trong 0,5 giây.
    private static final long THEME_FADE_MS = 500;
    private Theme fadeFrom;
    private long fadeStart;

    void setThemeAnimated(Theme t) {
        if (t == theme) return;
        fadeFrom = theme;
        fadeStart = android.os.SystemClock.uptimeMillis();
        setTheme(t);
    }

    /** Đổi kiểu màn hình chính (HomeStyle) cùng bảng màu của nó. */
    void setStyle(int s, Theme t) {
        style = s;
        layout(lastWide);
        setTheme(t);
    }

    int style() { return style; }
    private int liveSpeedKmh = 0;
    private float liveOdoKm = -1f;
    void setLiveSpeed(int kmh, float odoKm) {
        if (kmh < 0) kmh = 0;
        if (kmh == liveSpeedKmh && Math.abs(odoKm - liveOdoKm) < 0.5f) return;
        liveSpeedKmh = kmh;
        liveOdoKm = odoKm;
        invalidate();
    }

    // ---------- Bố cục (2026-11-27, chủ xe duyệt 10 mẫu "bo-cuc-10"): 0 = như cũ, 1..10 = Layouts ----------
    private int lay;

    void setLayoutId(int l) {
        l = l >= 0 && l < Layouts.COUNT ? l : 0;
        if (l == lay) return;
        lay = l;
        layout(lastWide); // trả các số đo của bố cục cũ (drawMusicAt có mượn cỡ chữ tên bài)
        cancelPress();
        hitN = 0;
        invalidate();
    }

    int layoutId() { return lay; }

    /** Có phần giữa (xe, giờ) cần đọc giờ / nhiệt độ: mọi kiểu có xe, và mọi bố cục mới. */
    /** Thanh trên cùng đang có dải danh sách phát YouTube (MainActivity gán). */
    java.util.function.BooleanSupplier topBusy;

    boolean hasCenter() { return lay != 0 || HomeStyle.hasCar(style); }

    // ---------- Chế độ bản đồ (2026-11-23, mẫu "ban-do/mau-2" chủ xe duyệt) ----------
    // Ô 0 là "Bản đồ". Bật: khung nhạc nhường chỗ cho bản đồ (MapPanel, View riêng nằm đè lên đúng chỗ thẻ nhạc),
    // nhạc thu thành thanh nhỏ dưới hình xe (kiểu "Hai nửa": dưới bản đồ). Tắt: như cũ, bản đồ được huỷ.
    private boolean mapMode;
    private static final float BAR_H = 76;

    void setMapMode(boolean on) {
        if (mapMode == on) return;
        mapMode = on;
        invalidate();
    }

    boolean mapMode() { return mapMode; }

    // ---------- CarPlay (2026-11-24): iPhone nối qua hộp CPC200 → khung CarPlay thay chỗ lưới ô bên phải ----------
    private boolean carPlayMode;
    private String carPlayMsg = "در حال باز کردن کارپلی…";

    void setCarPlayMode(boolean on) {
        if (carPlayMode == on) return;
        carPlayMode = on;
        if (on) ytRightSnap = SNAP_SMALL; // CarPlay vừa mở: ô YouTube sang cột phải ở nấc nhỏ (kéo to ra được)
        cancelPress();
        invalidate();
    }

    boolean carPlayMode() { return carPlayMode; }

    /** Lời nhắc trong khung CarPlay khi chưa có hình (null = đang có hình). */
    void setCarPlayMsg(String m) {
        String t = m == null ? "" : m + "\n\nبرای بستن لمس کنید";
        if (t.equals(carPlayMsg)) return;
        carPlayMsg = t;
        invalidate();
    }

    /** Chỗ khung CarPlay (toạ độ thiết kế), 2026-11-25 chủ xe chỉnh: sát mép phải + mép dưới màn hình, mép trên ngay dưới
     *  thanh giờ / nhiệt độ; rộng ít nhất 800 (CarPlay cần), mép trái lùi vào vùng giữa nếu lưới ô hẹp hơn. */
    private static final float CP_TOP = 70, CP_MIN_W = 800;
    /** Khe chừa ở mép màn hình cho khung bo tròn 4 góc (bản đồ, CarPlay) — mục G/H, 2026-11-26. */
    static final float EDGE_GAP = 16;

    /** Kiểu có xe: CarPlay nằm BÊN TRÁI (chỗ thẻ nhạc / bản đồ), mép trên dưới nút "برنامه‌ها". */
    private static final float CP_TOP_LEFT = HomeView.AY + HomeView.AH + 14;

    /**
     * 2026-11-25 chủ xe yêu cầu "đổi vị trí CarPlay với Map" (kiểu có xe): CarPlay sang trái (đè thẻ nhạc, thanh nhạc nhỏ
     * hiện ở cột giữa), Bản đồ sang phải (chỗ lưới ô). Không bật bản đồ thì lưới ô vẫn ở phải, dùng được khi đang có CarPlay.
     * Kiểu "Hai nửa" (không có cột giữa) giữ như cũ: CarPlay bên phải thay lưới ô.
     */
    boolean carPlayLeft() { return carPlayMode && style != HomeStyle.HALVES && lay == 0; }

    /**
     * Nấc cỡ CarPlay (2026-11-25, chủ xe kéo tay nắm ở mép phải khung): 0 = nhỏ (rộng 800, xe + đồng hồ ở giữa),
     * 1 = vừa (tới sát bản đồ / hộp nhạc ở cột phải), 2 = toàn màn hình (hết bề ngang). Chỉ ở kiểu có xe (CarPlay bên trái).
     */
    static final int SNAP_SMALL = 0, SNAP_MID = 1, SNAP_FULL = 2;
    private int cpSnap = SNAP_SMALL;

    void setCarPlaySnap(int s) {
        s = Math.max(SNAP_SMALL, Math.min(SNAP_FULL, s));
        if (s == cpSnap) return;
        cpSnap = s;
        cancelPress();
        invalidate();
    }

    int carPlaySnap() { return cpSnap; }

    /** Nấc đang dùng (chỉ khi CarPlay bên trái; còn lại coi như nhỏ). */
    private int snap() {
        if (carPlayLeft()) return cpSnap;
        if (lay != 0 && carPlayMode) return mapMode && cpSnap == SNAP_MID ? SNAP_SMALL : cpSnap; // mở cả YouTube: chỉ nhỏ / toàn màn hình
        return SNAP_SMALL;
    }

    /**
     * Khung to ở bố cục mới (2026-11-27, chủ xe: "bố cục nào cũng kéo giãn được YouTube / CarPlay 3 nấc"):
     * vừa = từ mép trái chỗ APP tới sát mép phải màn hình, chừa thanh trên; toàn màn hình = cả màn hình (chừa khe mép bo góc).
     */
    private void layBig(int snap, RectF out) {
        if (snap == SNAP_FULL) { out.set(EDGE_GAP, EDGE_GAP, dw - EDGE_GAP, DH - EDGE_GAP); return; }
        float[] a = Layouts.find(lay, true, Layouts.APP);
        RectF s = new RectF();
        if (a != null) slotRect(a, s); else s.set(EDGE_GAP, CP_TOP, dw - EDGE_GAP, DH - EDGE_GAP);
        out.set(s.left, s.top, dw - EDGE_GAP, DH - EDGE_GAP);
    }

    /** Bản đồ có chỗ hiện không (nấc toàn màn hình thì bị CarPlay che hết → MainActivity huỷ bản đồ cho nhẹ). */
    boolean mapVisible() { return mapMode && (snap() != SNAP_FULL || ytSnap == SNAP_FULL); } // YouTube toàn màn hình: nằm TRÊN CarPlay

    /** Lưới ô có hiện không (bị CarPlay hoặc bản đồ bên phải che thì không). */
    private boolean tilesShown() { return !carPlayMode || (carPlayLeft() && !mapMode && cpSnap == SNAP_SMALL); }

    /** Cột giữa (xe, đồng hồ lớn) — mất khi CarPlay hoặc ô YouTube to ra. */
    private boolean centerShown() { return lay != 0 ? !mapMode && !carPlayMode : snap() == SNAP_SMALL && ySnap() == SNAP_SMALL; }

    // ---------- Nấc cỡ ô YouTube (2026-11-26, chủ xe yêu cầu "kéo co dãn 3 kích thước như CarPlay") ----------
    private int ytSnap = SNAP_SMALL;

    void setYtSnap(int s) {
        s = Math.max(SNAP_SMALL, Math.min(SNAP_FULL, s));
        if (s == ytSnap) return;
        ytSnap = s;
        cancelPress();
        invalidate();
    }

    int ytSnap() { return ytSnap; }

    /**
     * Ô YouTube ở CỘT PHẢI khi CarPlay mở bên trái (2026-11-26, chủ xe: "không thể kéo YouTube to ra nữa"): tay nắm ở mép
     * TRÁI ô, kéo sang trái: nhỏ (cột phải) → vừa (tới sát CarPlay, che xe + đồng hồ; chỉ khi CarPlay ở nấc nhỏ) → toàn màn hình.
     */
    private int ytRightSnap = SNAP_SMALL;

    boolean ytRight() { return mapMode && carPlayLeft(); }

    void setYtRightSnap(int s) {
        s = s == SNAP_MID ? SNAP_MID : SNAP_SMALL;
        if (s == ytRightSnap) return;
        ytRightSnap = s;
        cancelPress();
        invalidate();
    }

    /** Nấc ô YouTube đang thật sự hiện (tính cả bên trái / bên phải). */
    int ytSnapNow() { return ySnap(); }

    /** Ô YouTube nằm bên trái (CarPlay đóng, kiểu có xe): kéo được 3 nấc. CarPlay mở thì ô ở cột phải: chỉ nhỏ / toàn màn hình. */
    boolean ytLeft() { return mapMode && !carPlayMode && (lay != 0 || style != HomeStyle.HALVES); }

    /** Ô YouTube đang to (nấc vừa / toàn màn hình): dùng cột nút dọc + viên bi vô lăng. */
    boolean ytBig() { return ySnap() != SNAP_SMALL; }

    /** Ô YouTube tràn toàn màn hình (nút trên video / kéo nấc 3). */
    boolean ytFull() { return mapMode && ytSnap == SNAP_FULL; }

    /** Nấc ô YouTube đang dùng. */
    private int ySnap() {
        if (!mapMode) return SNAP_SMALL;
        if (ytSnap == SNAP_FULL) return SNAP_FULL;
        if (lay != 0) return carPlayMode ? SNAP_SMALL : ytSnap; // bố cục mới: mở cả CarPlay thì YouTube chỉ nhỏ / toàn màn hình
        if (ytLeft()) return ytSnap;
        return ytRight() && ytRightSnap == SNAP_MID && cpSnap == SNAP_SMALL ? SNAP_MID : SNAP_SMALL;
    }

    /** Khung ô YouTube của một nấc (điểm ảnh) — null nếu nấc đó không dùng được lúc này (vừa khi CarPlay đang mở). */
    android.graphics.Rect ytRectPx(int snap) {
        RectF d = new RectF();
        if (snap == SNAP_MID && carPlayMode && !(carPlayLeft() && cpSnap == SNAP_SMALL)) return null;
        ytRectFor(snap, d);
        return new android.graphics.Rect(Math.round(ox + d.left * scale), Math.round(oy + d.top * scale),
                Math.round(ox + d.right * scale), Math.round(oy + d.bottom * scale));
    }

    private void ytRectFor(int snap, RectF out) {
        if (snap == SNAP_FULL) { // tràn hết màn hình, không khe, không bo góc
            out.set(-ox / scale, -oy / scale, (getWidth() - ox) / scale, (getHeight() - oy) / scale);
            return;
        }
        if (lay != 0) { if (snap == SNAP_MID && !carPlayMode) layBig(SNAP_MID, out); else ytSlot(out); return; }
        if (snap == SNAP_MID && carPlayLeft()) { // cột phải kéo sang trái tới sát CarPlay (nấc nhỏ)
            RectF cp = new RectF();
            carPlayRectFor(SNAP_SMALL, cp);
            out.set(cp.right + 20, CP_TOP_LEFT, dw - EDGE_GAP, DH - EDGE_GAP);
            return;
        }
        if (snap == SNAP_MID) { out.set(EDGE_GAP, CP_TOP_LEFT, TX - 20, DH - EDGE_GAP); return; }
        smallMapRect(out);
    }

    /** Hộp nhạc lớn nằm ở cột phải (nấc vừa, không bật bản đồ). */
    private boolean cardRight() { return snap() == SNAP_MID && !mapMode; }

    private boolean miniBarShown() {
        if (lay != 0) return false; // bố cục mới tự có thẻ nhạc gọn
        if (ySnap() != SNAP_SMALL) return false; // ô YouTube to: thanh nhạc nhỏ không còn chỗ (YouTube tự có nút)
        int sn = snap();
        if (sn == SNAP_FULL) return false;
        if (carPlayLeft()) return sn == SNAP_SMALL || mapMode;
        return mapMode;
    }

    private void carPlayRectFor(int snap, RectF out) {
        if (lay != 0) { if (snap == SNAP_SMALL || (snap == SNAP_MID && mapMode)) cpSlot(out); else layBig(snap, out); return; }
        float right = snap == SNAP_FULL ? dw - EDGE_GAP : snap == SNAP_MID ? TX - 20 : EDGE_GAP + CP_MIN_W;
        out.set(EDGE_GAP, CP_TOP_LEFT, right, DH - EDGE_GAP);
    }

    private void carPlayRectDesign(RectF out) {
        if (lay != 0) { carPlayRectFor(snap(), out); return; }
        if (carPlayLeft()) carPlayRectFor(cpSnap, out);
        else out.set(Math.min(TX, dw - EDGE_GAP - CP_MIN_W), CP_TOP, dw - EDGE_GAP, DH - EDGE_GAP);
    }

    /** Khung CarPlay của một nấc (điểm ảnh trong view) — để vẽ khung mờ lúc kéo. */
    android.graphics.Rect carPlayRectPx(int snap) {
        if (lay != 0 && mapMode && snap == SNAP_MID) return null; // bố cục mới, mở cả YouTube: không có nấc vừa
        RectF d = new RectF();
        carPlayRectFor(snap, d);
        return new android.graphics.Rect(Math.round(ox + d.left * scale), Math.round(oy + d.top * scale),
                Math.round(ox + d.right * scale), Math.round(oy + d.bottom * scale));
    }

    /** Mép trái của cột giữa: CarPlay bên trái thì bắt đầu sau khung CarPlay. */
    private float centerLeft() {
        if (!carPlayLeft()) return MX + MW;
        RectF d = new RectF();
        carPlayRectDesign(d);
        return Math.max(MX + MW, d.right + 20);
    }

    /** Mép phải của cột giữa (đồng hồ lớn, thanh nhạc, thẻ dẫn đường): dừng trước khung CarPlay / bản đồ bên phải. */
    private float centerRight() {
        if (!carPlayMode) return dw - 360f;
        RectF d = new RectF();
        if (carPlayLeft()) {
            if (!mapMode) return TX;
            mapRectDesign(d);
            return d.left - 20;
        }
        carPlayRectDesign(d);
        return Math.min(TX, d.left - 20);
    }

    /** Khung CarPlay (điểm ảnh trong view). */
    android.graphics.Rect carPlayRect() {
        RectF d = new RectF();
        carPlayRectDesign(d);
        return new android.graphics.Rect(Math.round(ox + d.left * scale), Math.round(oy + d.top * scale),
                Math.round(ox + d.right * scale), Math.round(oy + d.bottom * scale));
    }

    float carPlayRadiusPx() { return (style == HomeStyle.CAR_MINIMAL ? 26 : RAD) * scale; }

    /** Nền khung CarPlay (thấy trước khi có khung hình đầu tiên). */
    private void drawCarPlayBacking(Canvas c) {
        RectF d = new RectF();
        carPlayRectDesign(d);
        float r = style == HomeStyle.CAR_MINIMAL ? 26 : RAD; // bo đủ 4 góc (mục H)
        fillRound(c, d.left, d.top, d.width(), d.height(), r, 0xFF0B0E12);
        String[] lines = carPlayMsg.split("\n");
        float y = d.centerY() - (lines.length - 1) * 17;
        for (String ln : lines) { // nhiều dòng: lời nhắc + "Chạm để đóng"
            if (!ln.isEmpty()) label(c, ln, d.centerX(), y, 24, theme.sub, regular, Paint.Align.CENTER, 0, 0);
            y += 34;
        }
    }

    /** Chỗ của bản đồ (toạ độ thiết kế). */
    private void mapRectDesign(RectF out) {
        int ys = ySnap();
        if (ys != SNAP_SMALL) { ytRectFor(ys, out); return; }
        smallMapRect(out);
    }

    /** Chỗ bản đồ / YouTube ở nấc nhỏ (như trước). */
    private void smallMapRect(RectF out) {
        if (lay != 0) { ytSlot(out); return; }
        // Kiểu "Hai nửa": thanh nhạc nằm dưới bản đồ. Các kiểu khác: kéo bản đồ xuống gần đáy màn hình (mục G, chủ xe yêu cầu
        // 2026-11-25: hết khoảng trống ~60 px dưới bản đồ), chừa khe EDGE_GAP để 4 góc bo tròn vẫn thấy rõ.
        if (carPlayLeft()) { // CarPlay bên trái → bản đồ bên phải; nấc vừa: chừa thanh nhạc nhỏ dưới bản đồ
            out.set(TX, CP_TOP_LEFT, dw - EDGE_GAP, cpSnap == SNAP_MID ? DH - EDGE_GAP - BAR_H - 14 : DH - EDGE_GAP);
            return;
        }
        out.set(MX, MY, MX + MW, style == HomeStyle.HALVES ? MY + MH - BAR_H - 18 : DH - EDGE_GAP);
    }

    /** Chỗ của bản đồ (điểm ảnh trong view) và bán kính bo góc (điểm ảnh). */
    android.graphics.Rect mapRect() {
        RectF d = new RectF();
        mapRectDesign(d);
        return new android.graphics.Rect(Math.round(ox + d.left * scale), Math.round(oy + d.top * scale),
                Math.round(ox + d.right * scale), Math.round(oy + d.bottom * scale));
    }

    // ---------- Dẫn đường / biển tốc độ quanh đồng hồ lớn (2026-11-24) ----------
    /** Mép trái và tâm dọc của số giờ lớn (toạ độ thiết kế), ghi lại mỗi lần vẽ; NaN = kiểu này không có số giờ lớn. */
    private float clockLeft = Float.NaN, clockMidY = Float.NaN;

    /** Ghi chỗ của số giờ lớn vừa vẽ (để đặt biển tốc độ ngay trước số giờ). */
    private void noteClock(String s, float x, float baseline, float size, Typeface tf, Paint.Align align, float spacing) {
        text.setTypeface(pf(tf));
        text.setTextSize(ts(size));
        text.setLetterSpacing(spacing);
        float w = text.measureText(s);
        clockLeft = align == Paint.Align.CENTER ? x - w / 2 : align == Paint.Align.RIGHT ? x - w : x;
        clockMidY = baseline - size * 0.36f; // giữa chiều cao chữ số
    }

    /** Điểm (trên màn hình) ngay trước số giờ lớn, ở giữa chiều cao chữ số; null nếu chưa vẽ / kiểu không có số giờ. */
    android.graphics.Point clockAnchorOnScreen() {
        if (Float.isNaN(clockLeft) || !isAttachedToWindow() || !centerShown()) return null;
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        return new android.graphics.Point(Math.round(loc[0] + ox + clockLeft * scale), Math.round(loc[1] + oy + clockMidY * scale));
    }

    /** Chỗ thẻ dẫn đường (điểm ảnh trong view): dải trên cùng cột giữa, phía trên đồng hồ lớn. */
    android.graphics.Rect navBannerRect() {
        if (!centerShown()) return new android.graphics.Rect(-4000, 0, -4000 + 400, NavBanner.H); // CarPlay to: giấu thẻ
        if (lay != 0) { // bố cục mới: dải trên cùng, giữa màn hình (dưới đó là đồng hồ / xe)
            float w = 640, cx = dw / 2;
            return new android.graphics.Rect(Math.round(ox + (cx - w / 2) * scale), Math.round(oy + 10 * scale),
                    Math.round(ox + (cx + w / 2) * scale), Math.round(oy + (10 + NavBanner.H) * scale));
        }
        float cl = centerLeft(), cr = centerRight(), cx = (cl + cr) / 2, w = Math.min(640, cr - cl - 40);
        if (cr - cl < 400) { cl = MX + 240; cr = MX + MW; cx = (cl + cr) / 2; w = cr - cl; } // kiểu "Hai nửa": không có cột giữa → dải trên thẻ bản đồ
        float top = 10, bottom = top + NavBanner.H;
        return new android.graphics.Rect(Math.round(ox + (cx - w / 2) * scale), Math.round(oy + top * scale),
                Math.round(ox + (cx + w / 2) * scale), Math.round(oy + bottom * scale));
    }

    float mapRadiusPx() { return ySnap() == SNAP_FULL ? 0 : (style == HomeStyle.CAR_MINIMAL ? 26 : 32) * scale; }

    /** Thanh nhạc nhỏ (toạ độ thiết kế): dưới xe ở kiểu có xe, dưới bản đồ ở kiểu "Hai nửa". */
    private void miniBarRect(RectF out) {
        if (style == HomeStyle.HALVES) { out.set(MX, MY + MH - BAR_H, MX + MW, MY + MH); return; }
        if (snap() == SNAP_MID) { out.set(TX, DH - EDGE_GAP - BAR_H, dw - EDGE_GAP, DH - EDGE_GAP); return; } // dưới bản đồ
        float cl = centerLeft(), cr = centerRight(), cx = (cl + cr) / 2, w = Math.min(560, cr - cl - 40);
        out.set(cx - w / 2, 598, cx + w / 2, 598 + BAR_H);
    }

    private final RectF bar = new RectF();
    private float miniPlayX, miniPrevX, miniNextX;

    private void drawMiniBar(Canvas c) {
        Theme t = theme;
        miniBarRect(bar);
        if (!el(E_MINIBAR, bar.left, bar.top, bar.right, bar.bottom)) return;
        float h = bar.height(), rad = h / 2;
        // nền đặc (che chỗ viên thông tin cũ), viền mảnh
        if (t.pixel) t.pixelBox(c, paint, bar.left, bar.top, bar.width(), h, pressed == P_CARD); else {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed == P_CARD ? t.glassPressed : t.light ? 0xF2FFFFFF : 0xF0101828);
        c.drawRoundRect(bar, rad, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        paint.setColor(t.light ? 0x33000000 : 0x29FFFFFF);
        c.drawRoundRect(bar, rad, rad, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        float as = h - 20, ax = bar.left + 12, ay = bar.top + 10;
        if (art != null) {
            c.save();
            path.rewind();
            r.set(ax, ay, ax + as, ay + as);
            path.addRoundRect(r, 12, 12, Path.Direction.CW);
            c.clipPath(path);
            int w = art.getWidth(), hh = art.getHeight(), side = Math.min(w, hh);
            c.drawBitmap(art, new android.graphics.Rect((w - side) / 2, (hh - side) / 2, (w + side) / 2, (hh + side) / 2), r, artPaint);
            c.restore();
        } else {
            fillRound(c, ax, ay, as, as, 12, t.cover);
            Icons.draw(c, scale, Icons.MUSIC, ax + as / 2, ay + as / 2, as * 0.5f, t.coverIcon, 1.4f, paint);
        }
        float cy = bar.centerY();
        miniNextX = bar.right - 44;
        miniPlayX = miniNextX - 70;
        miniPrevX = miniPlayX - 70;
        float tx = ax + as + 16, tw = miniPrevX - 40 - tx;
        label(c, title, tx, cy - 4, 23, t.title, medium, Paint.Align.LEFT, 0, tw);
        label(c, artist, tx, cy + 24, 18, t.sub, regular, Paint.Align.LEFT, 0, tw);
        c.save();
        c.scale(0.62f, 0.62f, miniPrevX, cy);
        skip(c, miniPrevX, cy, -1, pressed == P_PREV ? t.accent : t.skip);
        c.restore();
        c.save();
        c.scale(0.62f, 0.62f, miniNextX, cy);
        skip(c, miniNextX, cy, 1, pressed == P_NEXT ? t.accent : t.skip);
        c.restore();
        float pr = 26;
        paint.setColor(pressed == P_PLAY ? t.accent : t.playBg);
        c.drawCircle(miniPlayX, cy, pr, paint);
        paint.setColor(t.playFg);
        float k = 0.5f;
        if (playing) {
            r.set(miniPlayX - 16 * k, cy - 20 * k, miniPlayX - 5 * k, cy + 20 * k);
            c.drawRoundRect(r, 2, 2, paint);
            r.set(miniPlayX + 5 * k, cy - 20 * k, miniPlayX + 16 * k, cy + 20 * k);
            c.drawRoundRect(r, 2, 2, paint);
        } else {
            path.rewind();
            path.moveTo(miniPlayX - 11 * k, cy - 22 * k);
            path.lineTo(miniPlayX - 11 * k, cy + 22 * k);
            path.lineTo(miniPlayX + 22 * k, cy);
            path.close();
            c.drawPath(path, paint);
        }
    }

    /** Nền chỗ bản đồ (thấy trong lúc bản đồ đang tải). */
    private void drawMapBacking(Canvas c) {
        RectF d = new RectF();
        mapRectDesign(d);
        if (style != HomeStyle.CAR_MINIMAL) glass(c, 6, d.left, d.top, d.width(), d.height(), 32, false);
        else fillRound(c, d.left, d.top, d.width(), d.height(), 26, 0x14FFFFFF);
        label(c, "در حال باز کردن نقشه…", d.centerX(), d.centerY(), 24, theme.sub, regular, Paint.Align.CENTER, 0, 0);
    }
    // Nút "برنامه‌ها" ở góc trên trái, ngang hàng với chữ trạng thái của hãng ở góc trên phải.
    static final float AX = MX, AY = 24, AW = 218, AH = 60;

    /** Dải danh sách phát trên thanh trên (DockStrip): từ sau nút "برنامه‌ها" tới trước viên Wi-Fi / RAM, cao bằng nút. */
    android.graphics.Rect dockStripRect() {
        float l = AX + AW + 24, r = 1262, t = AY, b = AY + AH;
        return new android.graphics.Rect(Math.round(ox + l * scale), Math.round(oy + t * scale), Math.round(ox + r * scale),
                Math.round(oy + b * scale));
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final Typeface regular = Theme.regular();
    private final Typeface medium = Theme.medium();

    private Theme theme;
    // Dải bóng và viền sáng cho 8 thẻ (0..5 = ô, 6 = thẻ nhạc, 7 = nút Ứng dụng); tạo lại khi đổi giao diện.
    private final Shader[] sheen = new Shader[8], rim = new Shader[8];

    private Listener listener;
    private float scale = 1, ox, oy;
    // 0..5 = ô, 10 = thẻ nhạc, 11/12/13 = trước/phát/sau, 14 = nút sáng/tối, 15 = nút Ứng dụng
    private int pressed = NONE;
    private static final int P_CENTER = 9; // phần giữa (xe, đồng hồ): chỉ để hiện dần, không bấm được
    private static final int NONE = -1, P_CARD = 10, P_PREV = 11, P_PLAY = 12, P_NEXT = 13, P_THEME = 14, P_APPS = 15, P_NESHAN = 16, P_TELEWEBION = 17, P_CAM360 = 18, P_DVR = 19, P_BT = 20, P_WIFI = 21, P_LANG = 23, P_GALLERY = 22, P_DOOR_LOCK = 24, P_CLOSE_WIN = 25;
    private boolean longFired;
    private float downX, downY;
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (pressed >= 0 && pressed < 6 && listener != null) {
                longFired = true;
                listener.onTileLongPress(pressed);
                pressed = NONE;
                invalidate();
            }
        }
    };

    // Trạng thái nhạc, do MainActivity cập nhật
    private String title = "موسیقی", artist = "برای باز کردن پلیر فلش و موسیقی لمس کنید", source = "موسیقی";
    private long posMs, durMs;
    private boolean playing, hasSession;
    private Bitmap art;
    private final Paint artPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    // Chữ chạy cho tên bài dài: dừng 1,5 giây ở đầu rồi chạy 60 px/giây theo nhịp màn hình.
    // Chỉ chạy khi tên dài hơn khung và màn hình chính đang hiện.
    private static final float TITLE_SIZE = 38, TITLE_W = 450, MARQUEE_GAP = 90, MARQUEE_SPEED = 60f;
    private static final long MARQUEE_PAUSE = 1500;
    /** Chạy xong một lượt thì đứng yên 60 giây mới chạy lại (2026-11-25, chủ xe chốt: đỡ vẽ lại cả màn hình, đỡ rối mắt). */
    private static final long MARQUEE_REST = 60_000;
    private boolean running;
    private long marqueeStart;
    private final Runnable marqueeTick = new Runnable() {
        @Override public void run() { invalidate(); }
    };

    HomeView(Context c, Theme t) {
        super(c);
        setTheme(t);
    }

    void setListener(Listener l) { listener = l; }

    void setRunning(boolean r) {
        running = r;
        touchDown = false; // bị che / quay về: bỏ cờ "đang chạm" (tránh kẹt khiến tự đổi không bao giờ chạy)
        if (!r) hidePalette();
        removeCallbacks(lightPoll);
        if (r) post(lightPoll); // xem đèn pha mỗi giây khi màn hình chính đang hiện
        marqueeStart = android.os.SystemClock.uptimeMillis();
        removeCallbacks(marqueeTick);
        if (r) invalidate();
    }

    void setArt(Bitmap b) {
        if (b == art) return;
        art = b;
        invalidate();
    }

    void setTheme(Theme t) {
        theme = t;
        for (int i = 0; i < 8; i++) {
            float x = i < 6 ? tileX(i) : i == 6 ? MX : AX, y = i < 6 ? tileY(i) : i == 6 ? MY : AY;
            float w = i < 6 ? TW : i == 6 ? MW : AW, h = i < 6 ? TH : i == 6 ? MH : AH;
            sheen[i] = t.sheen(x, y, w, h);
            rim[i] = t.rim(x, y, w, h);
        }
        invalidate();
    }

    void setMedia(boolean hasSession, String title, String artist, String source, long posMs, long durMs, boolean playing) {
        boolean changed = this.hasSession != hasSession || this.playing != playing || this.posMs / 1000 != posMs / 1000
                || this.durMs != durMs || !TextUtils.equals(this.title, title) || !TextUtils.equals(this.artist, artist)
                || !TextUtils.equals(this.source, source);
        if (!changed) return;
        this.hasSession = hasSession;
        // bài mới, hoặc nhạc vừa phát lại sau khi dừng: chạy chữ một lượt ngay để đọc được tên bài
        if (!TextUtils.equals(this.title, title) || (playing && !this.playing)) marqueeStart = android.os.SystemClock.uptimeMillis();
        this.title = title;
        this.artist = artist;
        this.source = source;
        this.posMs = posMs;
        this.durMs = durMs;
        this.playing = playing;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        // Cao luôn là 720 thiết kế; màn hình rộng hơn tỉ lệ 1776:720 thì dùng phần rộng thêm thay vì để lề.
        scale = Math.min(w / DW, h / DH);
        float wide = w / scale;
        layout(wide);
        ox = (w - wide * scale) / 2f;
        oy = (h - DH * scale) / 2f;
        setTheme(theme); // dải bóng/viền tạo theo vị trí thẻ mới
    }

    // Bản chia sẻ (2026-11-24, chủ xe chốt): bỏ hẳn ô 0 (Bản đồ) và ô 3 (MinAI) → còn 4 ô xếp 2×2, ô to hơn.
    private static final int[] SLOT = BuildConfig.LITE ? new int[]{-1, 0, 1, -1, 2, 3} : new int[]{0, 1, 2, 3, 4, 5};

    /** Ô này không hiện (bản chia sẻ). */
    static boolean hiddenTile(int i) { return i < 0 || i >= 6 || SLOT[i] < 0; }

    private float tileX(int i) { int s = Math.max(0, SLOT[i]); return TX + (s % cols) * (TW + GAP); }
    private float tileY(int i) { int s = Math.max(0, SLOT[i]); return TY + (s / cols) * (TH + GAP); }

    // ---------- Hiệu ứng cho cảm giác mượt (2026-11-22) ----------
    // Hiện dần: mỗi khi Car Home hiện lại, nút Ứng dụng → thẻ nhạc → 6 ô lần lượt hiện ra (mờ → rõ, nhỏ → vừa, trượt
    // lên nhẹ), mỗi phần 320 ms, cách nhau 45 ms. Lún khi chạm: phần đang chạm thu nhỏ 3% rồi bật lại.
    // Chỉ vẽ lại trong lúc hiệu ứng chạy (~0,6 giây); lớp trong suốt (saveLayerAlpha) chỉ to bằng một ô và chỉ có
    // trong lúc hiện dần.
    private static final long INTRO_MS = 320, INTRO_STAGGER = 45;
    private long introStart = -1;
    private final float[] press = new float[16]; // 0..5 ô, 10 thẻ nhạc, 15 nút Ứng dụng

    void playIntro() {
        introStart = android.os.SystemClock.uptimeMillis();
        introPending = true; // mốc thật = khung hình đầu tiên vẽ ra (xem onDraw)
        invalidate();
    }
    private boolean introPending;
    private static final android.graphics.DashPathEffect STAGE_DASH = new android.graphics.DashPathEffect(new float[]{6, 8}, 0);
    // Tam giác nút phát / bài trước / bài sau: giữ nguyên Path khi vị trí không đổi để GPU dùng lại ảnh đã tô (hình không đổi)
    private final Path[] triPath = {new Path(), new Path(), new Path()};
    private final float[][] triKey = {{Float.NaN, 0, 0}, {Float.NaN, 0, 0}, {Float.NaN, 0, 0}};

    /** Vị trí trên màn hình (điểm ảnh) của ô i (0..5), thẻ nhạc (10) hoặc nút Ứng dụng (15): để hiệu ứng mở app. */
    android.graphics.Rect screenRect(int which) {
        float x, y, w, h;
        RectF hr = lay != 0 ? hitRect(which) : null;
        if (lay != 0 && hr == null) return null;
        if (hr != null) { x = hr.left; y = hr.top; w = hr.width(); h = hr.height(); }
        else if (which >= 0 && which < 6) { x = tileX(which); y = tileY(which); w = TW; h = TH; }
        else if (which == P_CARD) { x = MX; y = MY; w = MW; h = MH; }
        else if (which == P_APPS) { x = AX; y = AY; w = AW; h = AH; }
        else return null;
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        return new android.graphics.Rect(Math.round(loc[0] + ox + x * scale), Math.round(loc[1] + oy + y * scale),
                Math.round(loc[0] + ox + (x + w) * scale), Math.round(loc[1] + oy + (y + h) * scale));
    }

    private boolean animating;

    /** Bắt đầu vẽ một phần có hiệu ứng; trả về true nếu đã save() (phải gọi c.restore() sau khi vẽ). */
    private boolean beginFx(Canvas c, int id, int order, float x, float y, float w, float h, long now) {
        float target = pressed == id ? 1f : 0f;
        press[id] += (target - press[id]) * 0.4f;
        if (Math.abs(target - press[id]) < 0.01f) press[id] = target; else animating = true;
        float e = 1f;
        if (introStart >= 0) {
            float t = (now - introStart - order * INTRO_STAGGER) / (float) INTRO_MS;
            t = Math.max(0f, Math.min(1f, t));
            if (t < 1f) animating = true;
            e = 1f - (1f - t) * (1f - t) * (1f - t); // chậm dần về cuối
        }
        float s = (0.94f + 0.06f * e) * (1f - 0.03f * press[id]);
        if (e >= 1f && s >= 0.9999f) return false;
        float cx = x + w / 2, cy = y + h / 2;
        // lớp mờ dài thêm đúng quãng nội dung đang trượt xuống (tới 24 px): trước đây mép dưới ô bị cắt phẳng ở đầu hiệu ứng
        if (e < 1f) c.saveLayerAlpha(x - 4, y - 4, x + w + 4, y + h + 4 + 24f * (1f - e), Math.round(255 * e));
        else c.save();
        c.translate(0, (1f - e) * 24f);
        c.scale(s, s, cx, cy);
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        // 2026-11-27: lấy giờ của KHUNG HÌNH (theo nhịp làm tươi màn hình) thay vì giờ lúc hàm chạy → mỗi khung hiệu ứng
        // nhích đều nhau. Hiệu ứng hiện dần bắt đầu tính từ khung đầu tiên thật sự vẽ (trước đây tính từ lúc quay về, nên
        // khung đầu — phải nạp ảnh xe, dựng nền — ăn mất 30–70 % đoạn đầu hiệu ứng).
        long now = getDrawingTime();
        if (introPending) { introPending = false; if (introStart >= 0) introStart = now; }
        dotsDrawn = false;
        carDrawn = false;
        animating = false;
        c.drawColor(theme.base);
        c.save();
        c.translate(ox, oy);
        c.scale(scale, scale);
        c.clipRect(0, 0, dw, DH);
        theme.drawBackdrop(c, dw);
        if (fadeFrom != null) {
            float ft = (now - fadeStart) / (float) THEME_FADE_MS;
            if (ft >= 1f) { fadeFrom = null; post(() -> Theme.releaseBackdrops(theme)); } // chuyển xong: chỉ giữ 1 nền
            else {
                fadeFrom.drawBackdrop(c, dw, Math.round(255 * (1f - ft)));
                animating = true;
            }
        }
        if (morph != null) {
            int sc = c.getSaveCount();
            try { drawMorph(c, now); }
            catch (Throwable e) { // ảnh khối lỗi / bị giải phóng…: bỏ hiệu ứng, vẽ bình thường — không để Car Home sập
                android.util.Log.w("CarHomeAutoTheme", "hiệu ứng đổi giao diện lỗi, bỏ qua", e);
                while (c.getSaveCount() > sc) c.restore();
                if (c.getSaveCount() < sc) { c.save(); c.translate(ox, oy); c.scale(scale, scale); } // drawMorph lỡ restore: dựng lại cho cân
                endMorph();
                drawContent(c, now);
            }
        } else drawContent(c, now);
        c.restore();
        if (introStart >= 0 && now - introStart > INTRO_MS + 8 * INTRO_STAGGER) introStart = -1;
        if (animating) postInvalidateOnAnimation();
        MainActivity.onHomeDrawn();
        LagWatch.drawn();
    }

    /** Mọi thứ trên nền (thẻ, ô, xe, đồng hồ…); only (ALL / REC / một khối) chọn vẽ gì — xem "Hiệu ứng bay". */
    private void drawContent(Canvas c, long now) {
        if (lay != 0) {
            drawLayout(c, now);
        } else {
        if (only == ALL && style != HomeStyle.HALVES && centerShown()) drawStyleBackdrop(c);
        boolean fx = beginFx(c, P_APPS, 0, AX, AY, AW, AH, now);
        drawAppsButton(c);
        if (fx) c.restore();
        if (mapMode && only == ALL) {
            drawMapBacking(c);
        }
        if (cardRight()) { // nấc vừa không bản đồ: hộp nhạc ở cột phải (cột phải rộng đúng bằng thẻ nhạc ở kiểu có xe)
            c.save();
            c.translate(TX - MX, 0);
            drawMedia(c);
            c.restore();
        }
        if (!mapMode && !carPlayLeft()) { // CarPlay bên trái đè chỗ thẻ nhạc
            fx = beginFx(c, P_CARD, 1, MX, MY, MW, MH, now);
            drawMedia(c);
            if (fx) c.restore();
        }
        if (carPlayMode && only == ALL) drawCarPlayBacking(c);
        float rrx = dw - 350f, rrw = 290f;
        if (x >= rrx + 20f && x < rrx + rrw - 20f) {
            if (y >= 452f && y < 500f) return P_DVR;
            if (y >= 514f && y < 562f) return 3;
        }
        float lbw = (MW - 52f) / 2f;
        if (y >= 524f && y < 568f) {
            if (x >= MX + 20f && x < MX + 20f + lbw) return P_DOOR_LOCK;
            if (x >= MX + 32f + lbw && x < MX + 32f + 2 * lbw) return P_CLOSE_WIN;
        }
        for (int i = 0; i < 6 && tilesShown(); i++) {
            if (hiddenTile(i)) continue;
            if (!el(E_TILE + i, tileX(i), tileY(i), tileX(i) + TW, tileY(i) + TH)) continue;
            fx = beginFx(c, i, 2 + i, tileX(i), tileY(i), TW, TH, now);
            drawTile(c, i);
            if (i == 0 && mapMode) { // ô Bản đồ đang bật: viền màu nhấn
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setColor(theme.accent);
                r.set(tileX(0) + 1.5f, tileY(0) + 1.5f, tileX(0) + TW - 1.5f, tileY(0) + TH - 1.5f);
                c.drawRoundRect(r, RAD, RAD, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (fx) c.restore();
        }
        if (style != HomeStyle.HALVES && !centerShown()) clockLeft = clockMidY = Float.NaN;
        if (centerShown()) {
            float cl = centerLeft(), cr = centerRight();
            fx = beginFx(c, P_CENTER, 1, cl, 60, cr - cl, 640, now);
            drawCenter(c);
            if (fx) c.restore();
        }
        if (miniBarShown()) drawMiniBar(c);
        }
    }

    /** Điểm ảnh thật / 1 đơn vị thiết kế. */
    float designScale() { return scale; }

    /** Sắp bung ô mở app: dừng mọi chuyển động của màn hình chính (lún, hiện dần, chữ chạy) để luồng vẽ chỉ lo ô bung. */
    void settle() {
        removeCallbacks(longPress);
        pressed = NONE;
        java.util.Arrays.fill(press, 0f);
        introStart = -1;
        setRunning(false);
        invalidate();
    }

    private static final int[] TOP_PIDS = {P_NESHAN, P_TELEWEBION, P_CAM360, P_DVR, P_BT, P_WIFI, P_GALLERY};
    private boolean isEn() { return UiLang.isEnglish(getContext()); }
    private String lbl(int i) {
        String[] en = {"YouTube", "Phone", "Music", "Jimmy", "CarPlay", "Settings"};
        return isEn() && i >= 0 && i < en.length ? en[i] : LABELS[i];
    }
    private static final String[] TOP_LABELS_EN = {"Neshan", "Telewebion", "DVR Rec", "Radio", "BT", "Wi-Fi", "Album"};
    private static final String[] TOP_LABELS = {"نشان", "تلوبیون", "دوربین ضبط", "رادیو", "بلوتوث", "وای‌فای", "آلبوم"};
    private static final float[] TOP_W = {112, 122, 146, 146, 118, 116, 108};

    private void drawAppsButton(Canvas c) {
        if (!el(E_APPS, AX, AY, AX + AW, AY + AH)) return;
        glass(c, 7, AX, AY, AW, AH, AH / 2, pressed == P_APPS);
        else if (pressed == P_APPS) fillRound(c, AX, AY, AW, AH, AH / 2, 0x1FFFFFFF);
        Icons.draw(c, scale, Icons.APPS, AX + 40, AY + AH / 2, 32, theme.icon, 1.6f, paint);
        label(c, isEn() ? "All Apps" : "همه برنامه‌ها", AX + 70, AY + AH / 2 + 9, 24, theme.label, regular, Paint.Align.LEFT, 0, AW - 84);
        float cx = AX + AW + 12;
        for (int i = 0; i < TOP_PIDS.length; i++) {
            float w = TOP_W[i];
            if (cx + w > DW - 24) break;
            glass(c, 7, cx, AY, w, AH, AH / 2, pressed == TOP_PIDS[i]);
            else if (pressed == TOP_PIDS[i]) fillRound(c, cx, AY, w, AH, AH / 2, 0x1FFFFFFF);
            int col = (TOP_PIDS[i] == P_NESHAN || TOP_PIDS[i] == P_CAM360) ? theme.accent : theme.title;
            label(c, isEn() ? TOP_LABELS_EN[i] : TOP_LABELS[i], cx + w / 2, AY + AH / 2 + 8, 21, col, medium, Paint.Align.CENTER, 0, w - 16);
            cx += w + 10;
        }
        float lw = 96;
        float lx = dw - 60 - lw;
        if (lx > cx + 8) {
            glass(c, 7, lx, AY, lw, AH, AH / 2, pressed == P_LANG);
            label(c, isEn() ? "فا | EN" : "EN | فا", lx + lw / 2, AY + AH / 2 + 8, 19, theme.accent, medium, Paint.Align.CENTER, 0, lw - 12);
        }
    }

    /** Thẻ kính: lớp màu trong suốt, dải bóng chéo và viền sáng ở góc trên trái. */
    private void glass(Canvas c, int k, float x, float y, float w, float h, float rad, boolean down) {
        r.set(x, y, x + w, y + h);
        theme.glass(c, paint, r, rad, down, sheen[k], rim[k], 1.6f);
    }

    private void fillRound(Canvas c, float x, float y, float w, float h, float rad, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, rad, rad, paint);
    }

    private void label(Canvas c, String s, float x, float y, float size, int color, Typeface tf, Paint.Align align, float spacing, float maxW) {
        text.setTypeface(pf(tf));
        text.setTextSize(ts(size));
        text.setAntiAlias(!theme.pixel);
        if (labelTag >= 0 && only != ALL) { // chữ thuộc khối "đồng hồ": chỉ vẽ ở lượt của khối đó; lượt ghi khung thì cộng khung chữ
            if (only == REC) {
                text.setTextAlign(align);
                text.setLetterSpacing(spacing);
                CharSequence o = maxW > 0 ? TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END) : s;
                float tw = text.measureText(o, 0, o.length()), sz = ts(size);
                float l = align == Paint.Align.CENTER ? x - tw / 2 : align == Paint.Align.RIGHT ? x - tw : x;
                recUnion(labelTag, l - 4, y - sz * 1.05f, l + tw + 10, y + sz * 0.35f + 8);
                return;
            }
            if (only != labelTag) return;
        }
        text.setColor(color);
        text.setTextAlign(align);
        text.setLetterSpacing(spacing);
        CharSequence out = maxW > 0 ? TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END) : s;
        c.drawText(out, 0, out.length(), x, y, text);
    }

    private void drawMedia(Canvas c) {
        Theme t = theme;
        boolean min = false;
        float mdx = cardRight() ? TX - MX : 0; // vẽ trong khung đã dời sang cột phải
        if (!el(E_MUSIC, MX + mdx - (min ? 16 : 0), MY, MX + mdx + MW + (min ? 16 : 0), MY + MH)) return;
        if (!min) glass(c, 6, MX, MY, MW, mediaH(), 28, pressed == P_CARD);
        else if (pressed == P_CARD) fillRound(c, MX - 16, MY + 20, MW + 32, MH - 20, 26, 0x14FFFFFF);
        float cs = coverS, crad = cs * 0.096f;
        if (art != null) {
            // Ảnh bìa cắt vuông ở giữa, bo góc.
            c.save();
            path.rewind();
            r.set(coverX, coverY, coverX + cs, coverY + cs);
            path.addRoundRect(r, crad, crad, Path.Direction.CW);
            c.clipPath(path);
            int w = art.getWidth(), h = art.getHeight(), side = Math.min(w, h);
            android.graphics.Rect src = new android.graphics.Rect((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2);
            c.drawBitmap(art, src, r, artPaint);
            c.restore();
        } else {
            fillRound(c, coverX, coverY, cs, cs, crad, t.cover);
            Icons.draw(c, scale, Icons.MUSIC, coverX + cs / 2, coverY + cs / 2, cs * 0.42f, t.coverIcon, 1.3f, paint);
        }

        if (style == HomeStyle.HALVES) {
            // Nút đổi sáng/tối ở góc trên phải thẻ nhạc: hiện biểu tượng của chế độ sẽ chuyển sang.
            paint.setColor(pressed == P_THEME ? t.glassPressed : t.cover);
            c.drawCircle(THEME_X, THEME_Y, 34, paint);
            Icons.draw(c, scale, t.light ? Icons.MOON : Icons.SUN, THEME_X, THEME_Y, 40, t.icon, 1.6f, paint);
        }

        label(c, source, textX, srcY, 19, t.accent, medium, Paint.Align.LEFT, 0.1f, Math.min(360, titleW));
        drawTitle(c, textX, titleY, t.title);
        label(c, artist, textX, artistY, min ? 28 : 26, t.sub, regular, Paint.Align.LEFT, 0, titleW);

        // Thanh tiến trình: chỉ hiện khi biết thời lượng bài hát.
        if (hasSession && durMs > 0) {
            float bx = barX, bw = barW, by = barY;
            float f = Math.max(0f, Math.min(1f, posMs / (float) durMs));
            fillRound(c, bx, by, bw, 5, 2.5f, t.track);
            fillRound(c, bx, by, bw * f, 5, 2.5f, t.progress);
            paint.setColor(t.progress);
            c.drawCircle(bx + bw * f, by + 2.5f, 9.5f, paint);
            label(c, time(posMs), bx, by + 44, 20, t.sub, regular, Paint.Align.LEFT, 0, 0);
            label(c, time(durMs), bx + bw, by + 44, 20, t.sub, regular, Paint.Align.RIGHT, 0, 0);
        }

        // Nút điều khiển
        float y = CTRL_Y, k = playR / 56f;
        skip(c, PREV_X, y, -1, pressed == P_PREV ? t.accent : t.skip);
        skip(c, NEXT_X, y, 1, pressed == P_NEXT ? t.accent : t.skip);
        int fg;
        if (min) { // vòng viền màu nhấn, biểu tượng màu nhấn
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(t.accent);
            c.drawCircle(PLAY_X, y, playR, paint);
            paint.setStyle(Paint.Style.FILL);
            if (pressed == P_PLAY) { paint.setColor(0x26FFFFFF); c.drawCircle(PLAY_X, y, playR, paint); }
            fg = t.accent;
        } else {
            paint.setColor(pressed == P_PLAY ? t.accent : t.playBg);
            if (pressed == P_PLAY && t.playBg == t.accent) paint.setColor(t.glassPressed);
            c.drawCircle(PLAY_X, y, playR, paint);
            fg = t.playFg;
        }
        paint.setColor(fg);
        if (playing) {
            r.set(PLAY_X - 16 * k, y - 20 * k, PLAY_X - 5 * k, y + 20 * k);
            c.drawRoundRect(r, 2.5f, 2.5f, paint);
            r.set(PLAY_X + 5 * k, y - 20 * k, PLAY_X + 16 * k, y + 20 * k);
            c.drawRoundRect(r, 2.5f, 2.5f, paint);
        } else {
            Path tp = triPath[0];
            float[] tk = triKey[0];
            if (tk[0] != PLAY_X || tk[1] != y || tk[2] != k) {
                tk[0] = PLAY_X; tk[1] = y; tk[2] = k;
                tp.rewind();
                tp.moveTo(PLAY_X - 13 * k, y - 23 * k);
                tp.lineTo(PLAY_X - 13 * k, y + 23 * k);
                tp.lineTo(PLAY_X + 23 * k, y);
                tp.close();
            }
            c.drawPath(tp, paint);
        }
    }

    /** Tên bài: vừa khung thì vẽ thẳng, dài hơn thì chạy chữ (chỉ khi màn hình đang hiện). */
    private void drawTitle(Canvas c, float x, float y, int color) {
        text.setTypeface(pf(regular));
        text.setTextSize(ts(titleSize));
        text.setAntiAlias(!theme.pixel);
        text.setColor(color);
        text.setTextAlign(Paint.Align.LEFT);
        text.setLetterSpacing(0);
        float w = text.measureText(title);
        if (w <= titleW) {
            c.drawText(title, x, y, text);
            return;
        }
        float cycle = w + MARQUEE_GAP;
        long runMs = (long) (cycle / MARQUEE_SPEED * 1000);
        long t = Math.max(0, getDrawingTime() - marqueeStart); // giờ khung hình: chữ chạy đúng 1 điểm ảnh mỗi khung, không giật
        long phase = t % (MARQUEE_PAUSE + runMs + MARQUEE_REST);
        boolean scrolling = running && playing && phase >= MARQUEE_PAUSE && phase < MARQUEE_PAUSE + runMs;
        removeCallbacks(marqueeTick);
        if (!scrolling) { // đứng yên: tên cắt bằng "…" (nhạc dừng / màn hình bị che thì không hẹn chạy lại)
            CharSequence out = TextUtils.ellipsize(title, text, titleW, TextUtils.TruncateAt.END);
            c.drawText(out, 0, out.length(), x, y, text);
            if (running && playing) {
                long wait = phase < MARQUEE_PAUSE ? MARQUEE_PAUSE - phase : MARQUEE_PAUSE + runMs + MARQUEE_REST - phase + MARQUEE_PAUSE;
                postDelayed(marqueeTick, wait);
            }
            return;
        }
        float off = (phase - MARQUEE_PAUSE) * MARQUEE_SPEED / 1000f;
        c.save();
        c.clipRect(x, y - ts(titleSize) * 1.2f, x + titleW, y + ts(titleSize) * 0.4f);
        c.drawText(title, x - off, y, text);
        c.drawText(title, x - off + cycle, y, text);
        c.restore();
        postInvalidateOnAnimation(); // đang chạy chữ: theo nhịp làm tươi màn hình cho chữ chạy đều
    }

    /** Nút bài trước (dir = -1) hoặc bài sau (dir = 1), tâm tại (x, y). */
    private void skip(Canvas c, float x, float y, int dir, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        Path tp = triPath[dir < 0 ? 1 : 2];
        float[] tk = triKey[dir < 0 ? 1 : 2];
        if (tk[0] != x || tk[1] != y) {
            tk[0] = x; tk[1] = y;
            tp.rewind();
            tp.moveTo(x + 17 * dir, y);
            tp.lineTo(x - 17 * dir, y - 22);
            tp.lineTo(x - 17 * dir, y + 22);
            tp.close();
        }
        c.drawPath(tp, paint);
        float bx = x + 26 * dir;
        r.set(bx - 3.5f, y - 22, bx + 3.5f, y + 22);
        c.drawRoundRect(r, 2.5f, 2.5f, paint);
    }

    private void drawTile(Canvas c, int i) {
        float x = tileX(i), y = tileY(i);
        int ic = i == 3 ? theme.accent : theme.icon;
        if (false) { // unified sleek horizontal dock
            fillRound(c, x, y, TW, TH, 26, pressed == i ? 0x24FFFFFF : 0x0BFFFFFF);
            Icons.draw(c, scale, ICON[i], x + 52, y + TH / 2, 46, ic, 1.5f, paint);
            label(c, lbl(i), x + 92, y + TH / 2 + 9, 25, theme.label, regular, Paint.Align.LEFT, 0, TW - 104);
            return;
        }
        if (TH <= 90) {
            glass(c, i, x, y, TW, TH, TH / 2f, pressed == i);
            Icons.draw(c, scale, ICON[i], x + 40, y + TH / 2f, 30, ic, 1.5f, paint);
            label(c, lbl(i), x + TW / 2f + 14, y + TH / 2f + 8, 22, theme.label, medium, Paint.Align.CENTER, 0, TW - 64);
        } else {
            glass(c, i, x, y, TW, TH, RAD, pressed == i);
            Icons.draw(c, scale, ICON[i], x + TW / 2, y + TH * 0.42f, Math.min(76, TH * 0.34f), ic, 1.4f, paint);
            label(c, lbl(i), x + TW / 2, y + TH * 0.79f, 25, theme.label, regular, Paint.Align.CENTER, 0, TW - 24);
        }
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private int hit(float x, float y) {
        if (lay != 0) return layoutHit(x, y);
        if (x >= AX - 10 && x < AX + AW + 10 && y >= AY - 14 && y < AY + AH + 14) return P_APPS;
        if (y >= AY - 14 && y < AY + AH + 14) {
            float cx = AX + AW + 12;
            for (int i = 0; i < TOP_PIDS.length; i++) {
                float w = TOP_W[i];
                if (cx + w > DW - 24) break;
                if (x >= cx && x < cx + w) return TOP_PIDS[i];
                cx += w + 10;
            }
            float lw = 96, lx = dw - 60 - lw;
            if (x >= lx && x < lx + lw) return P_LANG;
        }
        if (carPlayMode) { // khung CarPlay nhận chạm (CarPlayPanel nằm trên)
            RectF cp = new RectF();
            carPlayRectDesign(cp);
            if (cp.contains(x, y)) return NONE;
        }
        for (int i = 0; i < 6 && tilesShown(); i++) {
            if (hiddenTile(i)) continue;
            float tx = tileX(i), ty = tileY(i);
            if (x >= tx && x < tx + TW && y >= ty && y < ty + TH) return i;
        }
        if (miniBarShown()) {
            miniBarRect(bar);
            if (bar.contains(x, y)) {
                if (Math.abs(x - miniPrevX) <= 34) return P_PREV;
                if (Math.abs(x - miniPlayX) <= 36) return P_PLAY;
                if (Math.abs(x - miniNextX) <= 34) return P_NEXT;
                return P_CARD;
            }
        }
        if (cardRight()) x -= TX - MX; // hộp nhạc ở cột phải: đổi về toạ độ thẻ nhạc gốc
        else if (mapMode || carPlayLeft()) return NONE; // chỗ bản đồ: MapPanel nhận chạm; thẻ nhạc bị CarPlay đè
        if (x >= MX && x < MX + MW && y >= MY && y < MY + mediaH()) {
            if (style == HomeStyle.HALVES && Math.hypot(x - THEME_X, y - THEME_Y) <= 52) return P_THEME;
            if (Math.abs(y - CTRL_Y) <= 64) {
                if (Math.abs(x - PREV_X) <= 60) return P_PREV;
                if (Math.abs(x - PLAY_X) <= 66) return P_PLAY;
                if (Math.abs(x - NEXT_X) <= 60) return P_NEXT;
            }
            return P_CARD;
        }
        return NONE;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int am = e.getActionMasked();
        touchDown = am == MotionEvent.ACTION_DOWN || am == MotionEvent.ACTION_MOVE;
        if (morphing()) return true; // đang đổi giao diện (1 giây): bỏ qua chạm để khỏi bấm nhầm chỗ cũ / mới
        float x = (e.getX() - ox) / scale, y = (e.getY() - oy) / scale;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                LagWatch.down(e.getEventTime());
                if (paletteShown) { // bảng màu đang mở: chạm ô = đổi màu, chạm chỗ khác = ẩn bảng (lần chạm này không làm việc khác)
                    int ci = colorHit(x, y);
                    pressed = NONE;
                    if (ci >= 0) setCarColor(ci); else hidePalette();
                    return true;
                }
                carHold = carDrawn && carBox.contains(x, y) && hit(x, y) == NONE;
                if (carHold) postDelayed(carLong, ViewConfiguration.getLongPressTimeout());
            }
                pressed = hit(x, y);
                downX = x;
                downY = y;
                longFired = false;
                if (pressed >= 0 && pressed < 6) postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (carHold && Math.hypot(x - downX, y - downY) > 28) { carHold = false; removeCallbacks(carLong); }
                // Kéo ngón tay đi xa thì không tính là chạm.
                if (pressed != NONE && (hit(x, y) != pressed || Math.hypot(x - downX, y - downY) > 28)) cancelPress();
                return true;
            case MotionEvent.ACTION_UP: {
                carHold = false;
                removeCallbacks(carLong);
                int p = pressed;
                cancelPress();
                if (p != NONE && !longFired && listener != null) {
                    if (p < 6) listener.onTile(p);
                    else if (p == P_CARD) listener.onMediaCard();
                    else if (p == P_THEME) listener.onThemeToggle();
                    else if (p == P_APPS) listener.onAllApps();
                    else if (p == P_NESHAN) listener.onNeshan();
                    else if (p == P_TELEWEBION) listener.onTelewebion();
                    else if (p == P_CAM360) listener.onCam360();
                    else if (p == P_DVR) listener.onDvr();
                    else if (p == P_BT) listener.onBluetooth();
                    else if (p == P_WIFI) listener.onWifiQuick();
                    else if (p == P_GALLERY) listener.onGallery();
                    else listener.onMediaKey(p - P_PLAY);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                carHold = false;
                removeCallbacks(carLong);
                cancelPress();
                return true;
            default:
                return true;
        }
    }

    private void cancelPress() {
        removeCallbacks(longPress);
        if (pressed != NONE) {
            pressed = NONE;
            invalidate();
        }
    }

    // ---------- Phần giữa của các kiểu có xe (2026-11-23) ----------
    // Xe: ảnh BEIJING U5 Plus trắng chủ xe gửi, đã tách nền (res/drawable-nodpi/u5plus.png, 640x269, ~0,7 MB khi nạp — vừa cỡ vẽ).
    // Chỉ nạp khi dùng kiểu có xe; bóng phản chiếu tạo sẵn một lần (~0,5 MB). Giờ lấy theo máy chủ MinAI (đồng hồ xe
    // lệch 1 giờ), nhiệt độ ngoài trời và điều hoà đọc từ dịch vụ xe (MainActivity cập nhật).
    private String clock = "--:--", date = "", acText;
    private int outside = CarInfo.UNKNOWN;
    private static Bitmap carBmp, carRefl;
    private final Paint carPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Giờ, ngày, nhiệt độ ngoài trời (CarInfo.UNKNOWN nếu không đọc được), chữ điều hoà (null nếu không đọc được). */
    void setCarInfo(String clock, String date, int outside, String ac) {
        if (TextUtils.equals(this.clock, clock) && TextUtils.equals(this.date, date) && this.outside == outside
                && TextUtils.equals(acText, ac)) return;
        this.clock = clock;
        this.date = date;
        this.outside = outside;
        acText = ac;
        if (style != HomeStyle.HALVES) invalidate();
    }

    /** Bỏ ảnh xe + bóng phản chiếu khỏi RAM (Car Home bị che); lần vẽ sau nạp lại (~20 ms). */
    static void releaseCar() {
        carBmp = null; // không recycle(): khung hình cũ có thể còn giữ; Android tự giải phóng khi hết người dùng
        carRefl = null;
    }

    // ---- Màu xe (2026-11-27, chủ xe yêu cầu): 3 ô chọn màu cạnh xe — trắng / đen bóng / đỏ thẫm. Ảnh đen, đỏ do chủ xe gửi. ----
    private static final int[] CAR_RES = {R.drawable.u5plus, R.drawable.u5plus_den, R.drawable.u5plus_do};
    private static final int[] CAR_DOT = {0xFFF4F5F7, 0xFF17181C, 0xFF8A1226};
    private static int carColor = -1;
    /** Chỉ để đo độ sáng (lệnh thử lumatest): ép màu xe; -1 = đọc lại từ cài đặt. */
    static void debugCarColor(int i) { carColor = i; }
    private final float[] dotX = new float[3];
    private float dotY;
    private boolean dotsDrawn;
    // 2026-11-27 (chủ xe chốt): bảng màu KHÔNG hiện sẵn. Ấn giữ vào xe → hiện 3 ô; chạm ô để đổi màu (bảng vẫn mở để thử
    // màu khác); chạm chỗ khác → ẩn. Màu đang chọn được lưu (prefs car_color).
    private boolean paletteShown, carDrawn, carHold;
    private final RectF carBox = new RectF();
    private final Runnable carLong = new Runnable() {
        @Override public void run() {
            if (!carHold) return;
            carHold = false;
            paletteShown = true;
            preloadColors();
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            invalidate();
        }
    };
    /** Car Home bị che / đổi kiểu: thu bảng màu. */
    void hidePalette() { endWipe(); dropPreloaded(); removeCallbacks(carLong); carHold = false; if (paletteShown) { paletteShown = false; invalidate(); } }
    private static final float DOT_R = 13, DOT_GAP = 46;

    private int carColor() {
        if (Theme.sport) return 2; // حالت اسپرت: خودروی قرمز (u5plus_do)
        if (carColor < 0) carColor = Math.max(0, Math.min(2, getContext().getSharedPreferences("carhome", android.content.Context.MODE_PRIVATE).getInt("car_color", 0)));
        return carColor;
    }

    private void setCarColor(int i) {
        if (i == carColor()) return;
        // Hiệu ứng đổi màu (2026-11-27, chủ xe yêu cầu): màu mới quét từ ĐẦU xe (trái) về ĐUÔI xe (phải) trong 1 giây,
        // vẽ theo từng khung hình của màn hình. Giữ ảnh cũ trong 1 giây đó rồi bỏ.
        int old = carColor();
        pre[old] = carBmp;       // màu vừa rời đi: giữ làm ảnh nạp sẵn (bảng còn mở, chủ xe có thể chạm lại)
        preRefl[old] = carRefl;
        wipeFrom = carBmp;
        wipeFromRefl = carRefl;
        wipePending = wipeFrom != null;
        wipeStart = 0;
        carBmp = pre[i];      // ảnh đã nạp sẵn lúc mở bảng màu (null thì lần vẽ tới tự nạp như cũ)
        carRefl = carBmp == null ? null : preRefl[i];
        carColor = i;
        getContext().getSharedPreferences("carhome", android.content.Context.MODE_PRIVATE).edit().putInt("car_color", i).apply();
        if (theme.pixel) { endWipe(); carBmp = null; carRefl = null; }
        if (HomeStyle.followsCarColor(style)) setThemeAnimated(Theme.current(getContext())); // nền + màu nhấn theo màu xe mới
        invalidate();
    }

    // Nạp sẵn (2026-11-27, chủ xe duyệt): vừa mở bảng màu là nạp 2 ảnh màu còn lại + bóng phản chiếu ở luồng phụ và báo
    // GPU chuẩn bị trước, để lúc chạm ô màu hiệu ứng chạy ngay, khung đầu không bị trễ. Đóng bảng thì bỏ (~1,5 MB).
    private final Bitmap[] pre = new Bitmap[3], preRefl = new Bitmap[3];
    private int preGen;

    private void preloadColors() {
        final int gen = ++preGen, cur = carColor();
        final android.content.res.Resources res = getResources();
        new Thread(() -> {
            for (int i = 0; i < 3; i++) {
                if (i == cur) continue;
                final int idx = i;
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inScaled = false;
                    final Bitmap b = BitmapFactory.decodeResource(res, CAR_RES[i], o);
                    if (b == null) continue;
                    final Bitmap rf = reflection(b);
                    b.prepareToDraw();
                    if (rf != null) rf.prepareToDraw();
                    post(() -> { if (gen == preGen && paletteShown) { pre[idx] = b; preRefl[idx] = rf; } });
                } catch (Throwable ignored) { }
            }
        }, "CarHomeCarColors").start();
    }

    private void dropPreloaded() {
        preGen++;
        java.util.Arrays.fill(pre, null);
        java.util.Arrays.fill(preRefl, null);
    }

    private static final float[][] LAMPS_WHITE = {{0.34f, 0.53f, 0.08f}, {0.345f, 0.71f, 0.04f}, {0.05f, 0.52f, 0.045f}},
            LAMPS_NEW = {{0.355f, 0.50f, 0.08f}, {0.36f, 0.63f, 0.04f}, {0.045f, 0.46f, 0.045f}};
    private static final long LIGHT_MS = 1000;
    // Luồng đèn pha chiếu RA PHÍA TRƯỚC (2026-11-27, chủ xe yêu cầu): mỗi đèn một chùm hình nón toả về phía đầu xe (bên
    // trái, hơi chếch xuống theo phối cảnh), sáng nhất ở đèn và nhạt dần; 4 lớp nón lồng nhau cho mép mềm.
    private final Path[] beamPath = new Path[8];
    private final float[] beamKey = {Float.NaN, 0, 0, 0};
    private final float[][] beamOrg = new float[2][3]; // x, y, chiều dài của từng chùm
    private static final float[] BEAM_SPREAD = {0.05f, 0.09f, 0.14f, 0.20f};
    private static final int[] BEAM_ALPHA = {0x50, 0x38, 0x26, 0x18};

    private void drawBeams(Canvas c, float l, float top, float w, float h, float lv) {
        if (lv <= 0f) return;
        float[][] g = carColor() == 0 ? LAMPS_WHITE : LAMPS_NEW;
        if (beamKey[0] != l || beamKey[1] != top || beamKey[2] != w || beamKey[3] != h + carColor()) { // dựng lại khi xe đổi chỗ / đổi ảnh
            beamKey[0] = l; beamKey[1] = top; beamKey[2] = w; beamKey[3] = h + carColor();
            float dx = -0.975f, dy = 0.22f; // hướng đầu xe trên hình
            for (int k = 0; k < 2; k++) {
                float[] q = g[k == 0 ? 0 : 2];
                float x = l + q[0] * w, y = top + q[1] * h, len = (k == 0 ? 0.95f : 0.60f) * w;
                beamOrg[k][0] = x; beamOrg[k][1] = y; beamOrg[k][2] = len;
                for (int j = 0; j < 4; j++) {
                    Path p = beamPath[k * 4 + j] == null ? (beamPath[k * 4 + j] = new Path()) : beamPath[k * 4 + j];
                    float ex = x + dx * len, ey = y + dy * len, sp = BEAM_SPREAD[j] * w, s0 = 0.012f * w;
                    p.rewind();
                    p.moveTo(x - dy * s0, y + dx * s0);
                    p.lineTo(ex - dy * sp, ey + dx * sp);
                    p.lineTo(ex + dy * sp, ey - dx * sp);
                    p.lineTo(x + dy * s0, y - dx * s0);
                    p.close();
                }
            }
        }
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setAlpha(255);
        for (int k = 0; k < 2; k++) {
            float x = beamOrg[k][0], y = beamOrg[k][1], len = beamOrg[k][2];
            for (int j = 0; j < 4; j++) {
                int a = Math.round(BEAM_ALPHA[j] * lv * (k == 0 ? 1f : 0.8f));
                fxPaint.setShader(new RadialGradient(x, y, len, new int[]{(a << 24) | 0xD6F4FF, ((a / 3) << 24) | 0xBEF0FF, 0x00BEF0FF},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
                c.drawPath(beamPath[k * 4 + j], fxPaint);
            }
        }
        fxPaint.setShader(null);
    }
    private boolean lightsOn;
    private float lightFrom, lightNow;
    private long lightStart = -1; // -1: đứng yên · 0: chờ khung đầu
    private static android.os.Handler carIo; // luồng phụ đọc tín hiệu xe (không chặn luồng vẽ)
    /** Thử trên máy ảo: 1 bật, 0 tắt, -1 theo xe thật. */
    static volatile int debugLights = -1;

    void setHeadlights(boolean on) {
        if (on == lightsOn) return;
        lightsOn = on;
        android.util.Log.i("CarHomeLights", "đèn pha trên hình: " + (on ? "bật" : "tắt"));
        lightFrom = lightNow;
        lightStart = 0;
        invalidate();
    }

    private float lightLevel() {
        if (lightStart < 0) return lightNow;
        long now = getDrawingTime();
        if (lightStart == 0) lightStart = now;
        float t = Math.min(1f, (now - lightStart) / (float) LIGHT_MS), e = t * t * (3 - 2 * t), to = lightsOn ? 1f : 0f;
        lightNow = lightFrom + (to - lightFrom) * e;
        if (t >= 1f) lightStart = -1; else postInvalidateOnAnimation();
        return lightNow;
    }

    private final Runnable lightPoll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (carIo == null) {
                android.os.HandlerThread ht = new android.os.HandlerThread("CarHomeCarIo");
                ht.start();
                carIo = new android.os.Handler(ht.getLooper());
            }
            carIo.post(() -> {
                int dbg = debugLights;
                final Boolean on = dbg >= 0 ? Boolean.valueOf(dbg == 1) : CarInfo.headlightsOn();
                if (on != null) post(() -> setHeadlights(on));
            });
            postDelayed(this, 1000);
        }
    };

    private static final long WIPE_MS = 1000;
    private static final float WIPE_SOFT = 70, WIPE_SHINE = 110; // mép chuyển mềm + vệt sáng chạy theo mép (đơn vị thiết kế)
    private Bitmap wipeFrom, wipeFromRefl;
    private boolean wipePending;
    private long wipeStart;
    private final Paint wipeMask = new Paint(Paint.ANTI_ALIAS_FLAG), wipeShine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final android.graphics.PorterDuffXfermode X_OUT = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT),
            X_IN = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN),
            X_ATOP = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP);

    private void endWipe() { wipeFrom = null; wipeFromRefl = null; wipePending = false; }

    /** Tiến độ quét màu 0..1 (1 = không có hiệu ứng). Mốc bắt đầu = khung hình đầu tiên vẽ sau khi chạm. */
    private float wipeProgress() {
        if (wipeFrom == null) return 1f;
        long now = getDrawingTime();
        if (wipePending) { wipePending = false; wipeStart = now; }
        float t = (now - wipeStart) / (float) WIPE_MS;
        if (t >= 1f) { endWipe(); return 1f; }
        return Math.max(0f, t);
    }

    /** Thân xe lúc đang quét màu: ảnh cũ bị xoá dần từ trái, ảnh mới hiện dần từ trái, mép mềm + một vệt sáng lướt theo. */
    private void drawCarWipe(Canvas c, Bitmap b, float l, float top, float w, float h, float t) {
        float e = t * t * (3 - 2 * t);                      // vào êm, ra êm
        float edge = l - WIPE_SOFT + (w + WIPE_SOFT) * e;   // bên trái mép = màu mới
        float hOld = w * wipeFrom.getHeight() / wipeFrom.getWidth(), bottom = top + Math.max(h, hOld);
        wipeMask.setShader(new LinearGradient(edge, 0, edge + WIPE_SOFT, 0, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP));
        carPaint.setAlpha(255);
        int sc = c.saveLayer(l, top, l + w, bottom, null);
        r.set(l, top, l + w, top + hOld);
        c.drawBitmap(wipeFrom, null, r, carPaint);
        wipeMask.setXfermode(X_OUT);
        c.drawRect(l, top, l + w, bottom, wipeMask);
        c.restoreToCount(sc);
        sc = c.saveLayer(l, top, l + w, bottom, null);
        r.set(l, top, l + w, top + h);
        c.drawBitmap(b, null, r, carPaint);
        wipeShine.setShader(new LinearGradient(edge - WIPE_SHINE, 0, edge + WIPE_SOFT * 0.3f, 0,
                new int[]{0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        wipeShine.setXfermode(X_ATOP);                      // vệt sáng chỉ nằm trên thân xe
        c.drawRect(edge - WIPE_SHINE, top, edge + WIPE_SOFT * 0.3f, bottom, wipeShine);
        wipeMask.setXfermode(X_IN);
        c.drawRect(l, top, l + w, bottom, wipeMask);
        c.restoreToCount(sc);
        postInvalidateOnAnimation();                        // khung kế tiếp theo nhịp màn hình
    }

    /** Ô màu ở (x, y) (toạ độ thiết kế), hoặc -1. Vùng chạm rộng hơn hình để dễ bấm khi đang lái. */
    private int colorHit(float x, float y) {
        if (!dotsDrawn || Math.abs(y - dotY) > 26) return -1;
        for (int i = 0; i < 3; i++) if (Math.abs(x - dotX[i]) <= DOT_GAP / 2) return i;
        return -1;
    }

    private void drawColorDots(Canvas c, float l, float top) {
        int sel = carColor();
        dotY = top + 16;
        for (int i = 0; i < 3; i++) {
            float x = dotX[i] = l + 20 + i * DOT_GAP;
            fxPaint.setShader(null);
            fxPaint.setStyle(Paint.Style.FILL);
            fxPaint.setColor(CAR_DOT[i]);
            c.drawCircle(x, dotY, DOT_R, fxPaint);
            fxPaint.setStyle(Paint.Style.STROKE);
            fxPaint.setStrokeWidth(1.5f);
            fxPaint.setColor(theme.light ? 0x55000000 : 0x66FFFFFF);
            c.drawCircle(x, dotY, DOT_R, fxPaint);
            if (i == sel) { // ô đang chọn: thêm vòng màu nhấn
                fxPaint.setStrokeWidth(2.5f);
                fxPaint.setColor(theme.accent);
                c.drawCircle(x, dotY, DOT_R + 5.5f, fxPaint);
            }
            fxPaint.setStyle(Paint.Style.FILL);
        }
        dotsDrawn = true;
    }

    private static int carKind = -1; // màu xe * 4 + kiểu pixel (0 = ảnh thường) của carBmp đang giữ

    private Bitmap car() {
        int kind = carColor() * 4 + (theme.pixel ? theme.pxKind : 0);
        if (carBmp != null && carKind != kind) { carBmp = null; carRefl = null; endWipe(); }
        if (carBmp == null) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                carBmp = BitmapFactory.decodeResource(getResources(), CAR_RES[carColor()], o);
            } catch (Throwable e) { carBmp = null; }
            if (carBmp != null && theme.pixel) { carBmp = pixelate(carBmp, theme.pxKind == 3); carRefl = null; }
            else if (carBmp != null) carRefl = reflection(carBmp);
            carKind = kind;
        }
        return carBmp;
    }

    private static final int[] GB4 = {0xFF0F380F, 0xFF306230, 0xFF8BAC0F, 0xFF9BBC0F};

    /** Xe kiểu pixel (như ảnh mẫu): thu về rộng 150 điểm, mép cứng (không nửa trong suốt), giảm màu; máy chơi game: 4 sắc xanh. */
    private static Bitmap pixelate(Bitmap b, boolean gb) {
        try {
            int w = 150, h = Math.round(b.getHeight() * 150f / b.getWidth());
            Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
            if (!s.isMutable()) s = s.copy(Bitmap.Config.ARGB_8888, true);
            int[] px = new int[w * h];
            s.getPixels(px, 0, w, 0, 0, w, h);
            for (int i = 0; i < px.length; i++) {
                int c = px[i], a = c >>> 24;
                if (a <= 110) { px[i] = 0; continue; }
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
                if (a < 255) { r = Math.min(255, r * 255 / a); g = Math.min(255, g * 255 / a); bl = Math.min(255, bl * 255 / a); } // bỏ nhân trước alpha
                if (gb) {
                    float l = 0.3f * r + 0.59f * g + 0.11f * bl;
                    px[i] = GB4[l < 50 ? 0 : l < 95 ? 1 : l < 170 ? 2 : 3];
                } else {
                    r = Math.min(255, Math.round(r / 32f) * 32); g = Math.min(255, Math.round(g / 32f) * 32); bl = Math.min(255, Math.round(bl / 32f) * 32);
                    px[i] = 0xFF000000 | (r << 16) | (g << 8) | bl;
                }
            }
            s.setPixels(px, 0, w, 0, 0, w, h);
            return s;
        } catch (Throwable e) {
            return b;
        }
    }

    /** Nửa dưới của xe lật ngược, mờ dần (để vẽ bóng phản chiếu trên "sàn"). */
    private static Bitmap reflection(Bitmap b) {
        int w = b.getWidth(), h = Math.round(b.getHeight() * 0.4f);
        try {
            Bitmap r = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas rc = new Canvas(r);
            rc.translate(0, b.getHeight());
            rc.scale(1, -1);
            rc.drawBitmap(b, 0, 0, null);
            rc.setMatrix(null);
            Paint m = new Paint();
            m.setShader(new LinearGradient(0, 0, 0, h, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP));
            m.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            rc.drawRect(0, 0, w, h, m);
            return r;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Vẽ xe rộng w, cạnh trên tại top, giữa tại cx: bóng đổ, bóng phản chiếu, xe, (đêm) quầng đèn pha. */
    private void drawCar(Canvas c, float cx, float top, float w, boolean headlights) {
        Bitmap b = car();
        if (b == null) return;
        float h = w * b.getHeight() / b.getWidth(), l = cx - w / 2;
        boolean lit = headlights || lightsOn || lightNow > 0;
        if (!el(E_CAR, l - (lit ? w * 0.95f : 0), top - 14, l + w, top + h * 1.45f)) return;
        boolean light = theme.light;
        carPaint.setFilterBitmap(!theme.pixel); // pixel: phóng to giữ điểm vuông sắc nét
        // bóng đổ mềm dưới gầm
        if (theme.pixel) { // bóng đặc kiểu game
            fxPaint.setShader(null);
            fxPaint.setStyle(Paint.Style.FILL);
            fxPaint.setColor(theme.pxShadow);
            c.drawRect(l + w * 0.06f, top + h * 0.9f, l + w * 0.94f, top + h * 0.9f + 12, fxPaint);
        } else {
        c.save();
        c.translate(cx, top + h * 0.9f);
        c.scale(w * 0.5f, h * 0.11f);
        fxPaint.setShader(new RadialGradient(0, 0, 1, light ? 0x59000000 : 0xC0000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, 1, fxPaint);
        fxPaint.setShader(null);
        c.restore();
        }
        drawBeams(c, l, top, w, h, Math.max(headlights ? 1f : 0f, lightLevel())); // luồng sáng chiếu ra phía trước, nằm sau thân xe
        float wp = wipeProgress();
        if (wp < 1f && wipeFromRefl != null) { // bóng phản chiếu: mờ dần từ màu cũ sang màu mới
            float ho = w * wipeFrom.getHeight() / wipeFrom.getWidth();
            carPaint.setAlpha(Math.round((light ? 36 : 56) * (1f - wp)));
            r.set(l, top + ho - 3, l + w, top + ho - 3 + ho * 0.4f);
            c.drawBitmap(wipeFromRefl, null, r, carPaint);
        }
        if (carRefl != null) {
            carPaint.setAlpha(Math.round((light ? 36 : 56) * wp));
            r.set(l, top + h - 3, l + w, top + h - 3 + h * 0.4f);
            c.drawBitmap(carRefl, null, r, carPaint);
        }
        carPaint.setAlpha(255);
        if (wp < 1f) drawCarWipe(c, b, l, top, w, h, wp);
        else {
            r.set(l, top, l + w, top + h);
            c.drawBitmap(b, null, r, carPaint);
        }
        carBox.set(l, top, l + w, top + h);
        carDrawn = !mapMode && !carPlayLeft();
        if (paletteShown && carDrawn) drawColorDots(c, l, top);
        // Đèn pha trên hình (2026-11-27, chủ xe yêu cầu): bật đèn pha thật → đèn trên hình sáng dần trong 1 giây, tắt → tắt
        // dần 1 giây, vẽ theo nhịp màn hình. Kiểu Neon vốn luôn có quầng đèn thì giữ như cũ.
        float lv = Math.max(headlights ? 1f : 0f, lightLevel());
        if (lv > 0f) { // quầng sáng đèn pha (vị trí theo ảnh xe của từng màu)
            float[][] g = carColor() == 0 ? LAMPS_WHITE : LAMPS_NEW;
            fxPaint.setStyle(Paint.Style.FILL);
            fxPaint.setAlpha(255); // cọ này còn giữ độ mờ của phần nền kiểu màn hình → quầng đèn bị trong suốt
            for (float[] q : g) {
                float gx = l + q[0] * w, gy = top + q[1] * h, gr = q[2] * w;
                int a1 = Math.round(0xCC * lv), a2 = Math.round(0x38 * lv);
                fxPaint.setShader(new RadialGradient(gx, gy, gr * 2.4f, (a2 << 24) | 0xBEF0FF, 0x00BEF0FF, Shader.TileMode.CLAMP));
                c.drawCircle(gx, gy, gr * 2.4f, fxPaint); // vầng toả rộng, nhạt
                fxPaint.setShader(new RadialGradient(gx, gy, gr, (a1 << 24) | 0xBEF0FF, 0x00BEF0FF, Shader.TileMode.CLAMP));
                c.drawCircle(gx, gy, gr, fxPaint);        // lõi sáng
            }
            fxPaint.setShader(null);
        }
    }

    /** Nền riêng của từng kiểu (vẽ ngay trên nền đốm màu, dưới các thẻ). */
    private void drawStyleBackdrop(Canvas c) {
        float cx = (centerLeft() + centerRight()) / 2;
        fxPaint.setShader(null);
        switch (style) {
            case HomeStyle.CAR_STAGE: { // vòng sáng quanh xe
                fxPaint.setStyle(Paint.Style.STROKE);
                fxPaint.setStrokeWidth(1.5f);
                fxPaint.setColor((theme.accent & 0xFFFFFF) | 0x38000000);
                c.drawCircle(cx, 380, 320, fxPaint);
                fxPaint.setStrokeWidth(1f);
                fxPaint.setColor((theme.accent & 0xFFFFFF) | 0x24000000);
                c.drawCircle(cx, 380, 240, fxPaint);
                fxPaint.setPathEffect(STAGE_DASH); // dùng lại một nét đứt (trước đây tạo mới mỗi khung → vòng tròn bị tô lại mỗi khung)
                fxPaint.setColor((theme.accent & 0xFFFFFF) | 0x1F000000);
                c.drawCircle(cx, 380, 160, fxPaint);
                fxPaint.setPathEffect(null);
                fxPaint.setStyle(Paint.Style.FILL);
                break;
            }
            case HomeStyle.CAR_NEON: { // đường phối cảnh về điểm tụ giữa màn hình
                fxPaint.setStyle(Paint.Style.STROKE);
                fxPaint.setStrokeWidth(1.2f);
                fxPaint.setColor(0x477A5CFF);
                for (int i = -14; i <= 14; i++) c.drawLine(cx, 380, cx + i * 160, 720, fxPaint);
                fxPaint.setColor(0x387A5CFF);
                float y = 392, k = 8;
                while (y < 720) { c.drawLine(0, y, dw, y, fxPaint); y += k; k *= 1.35f; }
                fxPaint.setStyle(Paint.Style.FILL);
                break;
            }
            case HomeStyle.CAR_DAY: { // đường chân trời mảnh
                fxPaint.setShader(new LinearGradient(cx - 700, 0, cx + 700, 0, new int[]{0x001E3250, 0x2E1E3250, 0x001E3250},
                        null, Shader.TileMode.CLAMP));
                c.drawRect(cx - 700, 520, cx + 700, 521.5f, fxPaint);
                fxPaint.setShader(null);
                break;
            }
            case HomeStyle.CAR_MINIMAL: { // vầng sáng nhạt trên sàn dưới xe
                c.save();
                c.translate(cx, 560);
                c.scale(340, 90);
                fxPaint.setShader(new RadialGradient(0, 0, 1, 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(0, 0, 1, fxPaint);
                fxPaint.setShader(null);
                c.restore();
                break;
            }
            default:
        }
    }

    private String outsideText() { return outside == CarInfo.UNKNOWN ? null : "بیرون " + outside + "°"; }

    private void drawSpeedBadge(Canvas c, float unusedCx, float unusedY) {
        // ستون راست: سرعت‌سنج قوسی واقعی (بالا) + کارت ۸ دوربین و جیمی (پایین)
        float rx = dw - 350f, rw = 290f, rcx = rx + rw / 2f;
        glass(c, 7, rx, 108f, rw, 232f, 28, false);
        float gy = 228f, gr = 78f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(10f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(theme.track);
        r.set(rcx - gr, gy - gr, rcx + gr, gy + gr);
        c.drawArc(r, 140, 260, false, paint);
        float sweep = Math.min(1f, liveSpeedKmh / 180f) * 260f;
        paint.setColor(theme.accent);
        if (sweep > 1f) c.drawArc(r, 140, sweep, false, paint);
        paint.setStyle(Paint.Style.FILL);
        label(c, isEn() ? "LIVE SPEED" : "سرعت واقعی", rcx, 138f, 15, theme.sub, medium, Paint.Align.CENTER, 0, 180);
        label(c, String.valueOf(liveSpeedKmh), rcx, gy + 18, 60, theme.title, medium, Paint.Align.CENTER, 0, 130);
        label(c, "km/h", rcx, gy + 44, 17, theme.accent, medium, Paint.Align.CENTER, 0, 80);

        // کارت دوربین ضبط (۸ نما) و دستیار صوتی در ستون راست پایین
        glass(c, 7, rx, 358f, rw, 226f, 26, false);
        label(c, isEn() ? "DVR Recorder (8 Cams)" : "دوربین ضبط (۸ دوربین)", rcx, 396f, 18, theme.accent, medium, Paint.Align.CENTER, 0, rw - 24);
        label(c, isEn() ? "● Auto USB Rec ON" : "● ضبط خودکار روی فلش فعال", rcx, 428f, 15, 0xFF34D399, medium, Paint.Align.CENTER, 0, rw - 24);
        fillRound(c, rx + 20f, 452f, rw - 40f, 48f, 16, pressed == P_DVR ? 0x55EF4444 : 0x38EF4444);
        label(c, isEn() ? "Open 8 Cameras" : "پنجره ۸ دوربین", rcx, 483f, 17, theme.title, medium, Paint.Align.CENTER, 0, rw - 48);
        fillRound(c, rx + 20f, 514f, rw - 40f, 48f, 16, pressed == 3 ? 0x447FE3FF : 0x287FE3FF);
        label(c, isEn() ? "Jimmy Voice AI" : "دستیار صوتی جیمی ✦", rcx, 545f, 17, theme.title, medium, Paint.Align.CENTER, 0, rw - 48);

        // کارت کنترل سریع خودرو زیر پلیر (ستون چپ پایین)
        float lx = MX, lw = MW;
        glass(c, 7, lx, 400f, lw, 184f, 26, false);
        label(c, isEn() ? "Vehicle Quick Control" : "کنترل سریع خودرو", lx + lw / 2f, 434f, 17, theme.accent, medium, Paint.Align.CENTER, 0, lw - 30);
        label(c, isEn() ? "Driver Window: Auto on Off ✓" : "شیشه راننده: خودکار هنگام خاموشی ✓", lx + lw / 2f, 466f, 15, theme.title, regular, Paint.Align.CENTER, 0, lw - 30);
        label(c, isEn() ? "● USB Auto Loop Recording Active" : "● ضبط خودکار روی فلش USB فعال است", lx + lw / 2f, 496f, 15, 0xFF34D399, medium, Paint.Align.CENTER, 0, lw - 30);
        float bw = (lw - 52f) / 2f;
        fillRound(c, lx + 20f, 524f, bw, 44f, 14, pressed == P_DOOR_LOCK ? 0x33FFFFFF : 0x1AFFFFFF);
        label(c, isEn() ? "Lock Doors" : "قفل درها", lx + 20f + bw / 2f, 552f, 16, theme.title, medium, Paint.Align.CENTER, 0, bw - 12);
        fillRound(c, lx + 32f + bw, 524f, bw, 44f, 14, pressed == P_CLOSE_WIN ? 0x447FE3FF : 0x2A7FE3FF);
        label(c, isEn() ? "Close Window" : "بستن شیشه", lx + 32f + bw + bw / 2f, 552f, 16, theme.title, medium, Paint.Align.CENTER, 0, bw - 12);
    }

    private void drawCenter(Canvas c) {
        float cl = centerLeft(), cr = centerRight(), cx = (cl + cr) / 2, cw = cr - cl;
        Theme t = theme;
        Typeface thin = Theme.light();
        clockLeft = clockMidY = Float.NaN;
        int lt0 = labelTag;
        labelTag = E_CLOCK; // chữ của phần giữa (giờ, ngày, tên xe) = khối "đồng hồ"
        drawCenterInner(c, cl, cr, cx, cw, t, thin);
        drawSpeedBadge(c, dw - 170f, 122f);
        labelTag = lt0;
    }

    private void drawCenterInner(Canvas c, float cl, float cr, float cx, float cw, Theme t, Typeface thin) {
        switch (style) {
            case HomeStyle.CAR_AURORA:
                label(c, clock, cx, 186, 92, t.title, thin, Paint.Align.CENTER, 0.02f, 0);
                noteClock(clock, cx, 186, 92, thin, Paint.Align.CENTER, 0.02f);
                label(c, dateLine(), cx, 230, 24, t.sub, regular, Paint.Align.CENTER, 0, cw - 40);
                drawCar(c, cx, 318, Math.min(620, cw - 60), false);
                if (!mapMode && !carPlayLeft() && !stripAt(c, cx, 604, cw)) chips(c, cx, 612, outsideText(), acText, "BEIJING U5 PLUS");
                break;
            case HomeStyle.CAR_STAGE: {
                label(c, "BEIJING U5 PLUS", cx, 124, 20, t.accent, medium, Paint.Align.CENTER, 0.3f, 0);
                if (acText != null) chip(c, cl + 40, 200, acText, Paint.Align.LEFT, true);
                String o = outsideText();
                if (o != null) chip(c, cr - 40, 200, o, Paint.Align.RIGHT, false);
                drawCar(c, cx, 270, Math.min(600, cw - 60), false);
                if (!mapMode && !carPlayLeft() && stripAt(c, cx, 600, cw)) break;
                if (!mapMode && !carPlayLeft()) label(c, clock + (date.isEmpty() ? "" : " · " + date.split(",")[0]), cx, 640, 22, t.sub, regular,
                        Paint.Align.CENTER, 0, 0);
                break;
            }
            case HomeStyle.CAR_DAY: {
                label(c, "BEIJING U5 PLUS", cx, 132, 22, t.accent, medium, Paint.Align.CENTER, 0.32f, 0);
                String big = outside == CarInfo.UNKNOWN ? clock : outside + "°";
                String small = outside == CarInfo.UNKNOWN ? "" : " بیرون";
                text.setTypeface(thin);
                text.setTextSize(72);
                text.setLetterSpacing(0);
                float bw = text.measureText(big);
                text.setTypeface(regular);
                text.setTextSize(28);
                float sw = small.isEmpty() ? 0 : text.measureText(small);
                float x0 = cx - (bw + sw) / 2;
                label(c, big, x0, 212, 72, t.title, thin, Paint.Align.LEFT, 0, 0);
                noteClock(big, x0, 212, 72, thin, Paint.Align.LEFT, 0);
                if (!small.isEmpty()) label(c, small, x0 + bw, 212, 28, t.sub, regular, Paint.Align.LEFT, 0, 0);
                drawCar(c, cx, 300, Math.min(620, cw - 60), false);
                if (!mapMode && !carPlayLeft() && !stripAt(c, cx, 604, cw)) chips(c, cx, 612, outside == CarInfo.UNKNOWN ? null : clock, acText, null);
                break;
            }
            case HomeStyle.CAR_NEON: {
                text.setShadowLayer(26, 0, 0, (t.accent & 0xFFFFFF) | 0x99000000);
                label(c, clock, cx, 182, 84, t.title, thin, Paint.Align.CENTER, 0.03f, 0);
                noteClock(clock, cx, 182, 84, thin, Paint.Align.CENTER, 0.03f);
                text.clearShadowLayer();
                label(c, "BEIJING U5 PLUS", cx, 224, 22, t.sub, regular, Paint.Align.CENTER, 0.22f, 0);
                drawCar(c, cx, 318, Math.min(620, cw - 60), false); // đèn theo đèn thật của xe (27/11: chủ xe báo xe tắt đèn mà ảnh vẫn sáng)
                if (!mapMode && !carPlayLeft() && !stripAt(c, cx, 604, cw)) chips(c, cx, 612, outsideText(), acText, null);
                break;
            }
            case HomeStyle.CAR_MINIMAL: {
                label(c, clock, cx, 210, 120, t.title, thin, Paint.Align.CENTER, -0.01f, 0);
                noteClock(clock, cx, 210, 120, thin, Paint.Align.CENTER, -0.01f);
                String o = outsideText();
                String sub = date.split(",")[0] + (outside == CarInfo.UNKNOWN ? "" : " · " + outside + "° بیرون");
                label(c, sub, cx, 252, 24, t.sub, regular, Paint.Align.CENTER, 0, cw - 40);
                drawCar(c, cx, 330, Math.min(600, cw - 60), false);
                if (!mapMode && !carPlayLeft()) stripAt(c, cx, 608, cw);
                break;
            }
            default:
                if (!HomeStyle.isNew(style)) break;
                // 13 kiểu mới: giờ lớn + ngày, xe, dải số (như mẫu chủ xe duyệt); pixel: chữ có bóng đặc lệch 6 px
                if (t.pixel) text.setShadowLayer(0.5f, 6, 6, t.pxShadow);
                label(c, clock, cx, 186, 92, t.title, thin, Paint.Align.CENTER, 0.02f, 0);
                noteClock(clock, cx, 186, 92, thin, Paint.Align.CENTER, 0.02f);
                text.clearShadowLayer();
                label(c, dateLine(), cx, 230, 24, t.sub, regular, Paint.Align.CENTER, 0, cw - 40);
                drawCar(c, cx, 318, Math.min(620, cw - 60), false);
                if (!mapMode && !carPlayLeft() && !stripAt(c, cx, 604, cw)) chips(c, cx, 612, outsideText(), acText, null);
        }
    }

    /** Hàng viên thông tin canh giữa tại cx, cạnh trên y (bỏ qua mục null). */
    private void chips(Canvas c, float cx, float y, String a, String b, String d) {
        String[] items = {a, b, d};
        text.setTypeface(pf(regular));
        text.setTextSize(ts(21));
        text.setLetterSpacing(0);
        float total = 0;
        int n = 0;
        for (String s : items) if (s != null) { total += text.measureText(s) + 40; n++; }
        if (n == 0) return;
        total += (n - 1) * 14;
        float x = cx - total / 2;
        if (!el(E_DRIVE, x, y, x + total, y + 46)) return;
        int lt0 = labelTag;
        labelTag = ALL;
        chipsRow(c, x, y, items);
        labelTag = lt0;
    }

    private void chipsRow(Canvas c, float x, float y, String[] items) {
        text.setTypeface(pf(regular));
        text.setTextSize(ts(21));
        text.setLetterSpacing(0);
        for (String s : items) {
            if (s == null) continue;
            float w = text.measureText(s) + 40;
            chipAt(c, x, y, w, s, false);
            x += w + 14;
        }
    }

    /** Một viên thông tin; align LEFT: x là mép trái, RIGHT: x là mép phải. */
    private void chip(Canvas c, float x, float y, String s, Paint.Align align, boolean fan) {
        text.setTypeface(pf(regular));
        text.setTextSize(ts(21));
        text.setLetterSpacing(0);
        float w = text.measureText(s) + 40 + (fan ? 32 : 0);
        chipAt(c, align == Paint.Align.RIGHT ? x - w : x, y, w, s, fan);
    }

    private void chipAt(Canvas c, float x, float y, float w, String s, boolean fan) {
        if (labelTag >= 0 && only != ALL) { // viên trong phần chữ giữa (kiểu Sân khấu) thuộc khối đồng hồ
            if (only == REC) { recUnion(labelTag, x, y, x + w, y + 46); return; }
            if (only != labelTag) return;
        }
        boolean light = theme.light;
        r.set(x, y, x + w, y + 46);
        if (theme.pixel) theme.pixelBox(c, paint, x, y, w, 46, false); else {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fan ? (theme.accent & 0xFFFFFF) | 0x1A000000 : light ? 0x99FFFFFF : 0x14FFFFFF);
        c.drawRoundRect(r, 23, 23, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        paint.setColor(fan ? (theme.accent & 0xFFFFFF) | 0x59000000 : light ? 0xE6FFFFFF : 0x24FFFFFF);
        c.drawRoundRect(r, 23, 23, paint);
        paint.setStyle(Paint.Style.FILL);
        }
        float tx = x + 20;
        if (fan) {
            Icons.draw(c, scale, Icons.FAN, tx + 11, y + 23, 22, theme.accent, 1.6f, paint);
            tx += 32;
        }
        label(c, s, tx, y + 30, 21, theme.title, regular, Paint.Align.LEFT, 0, 0);
    }

    // =====================================================================================================================
    // 2026-11-27: phông pixel, dải số P R N D / nhiệt độ trong xe / mức gió, 10 bố cục mới (Layouts)
    // =====================================================================================================================

    /** Phông theo kiểu: pixel → VT323 (chữ nhỏ hơn Roboto nên phóng 1,3 lần). */
    private Typeface pf(Typeface t) { return theme != null && theme.pixel ? Theme.pixelFont() : t; }
    private float ts(float size) { return theme != null && theme.pixel ? size * 1.3f : size; }

    // ---- Số liệu lái (MainActivity cập nhật; không đọc được thì để trống → phần đó ẩn, KHÔNG hiện số giả) ----
    private int gear = CarInfo.UNKNOWN, fanLevel = -1, acPower = -1;
    private float cabin = Float.NaN;

    /** gear: CarInfo.GEAR_* hoặc UNKNOWN · cabinTemp: °C trong xe (NaN nếu không có) · fan: mức gió 0..8 (-1 không rõ) · power: điều hoà 1 bật / 0 tắt / -1 không rõ. */
    void setDrive(int gear, float cabinTemp, int fan, int power) {
        // 2026-11-27 (chủ xe chỉnh): số này là NHIỆT ĐỘ ĐẶT CỦA ĐIỀU HOÀ (16 = LO … 32 = HI), không phải nhiệt độ trong xe.
        // Ngoài khoảng đó (xe trả -1 / 0 khi chưa có số) thì không hiện.
        if (!(cabinTemp >= 15.5f && cabinTemp <= 32.5f)) cabinTemp = Float.NaN;
        if (this.gear == gear && this.fanLevel == fan && this.acPower == power
                && (Float.isNaN(cabin) ? Float.isNaN(cabinTemp) : cabin == cabinTemp)) return;
        this.gear = gear;
        cabin = cabinTemp;
        fanLevel = fan;
        acPower = power;
        if (hasCenter()) invalidate();
    }

    private boolean hasGear() { return gear == CarInfo.GEAR_P || gear == CarInfo.GEAR_R || gear == CarInfo.GEAR_N || gear == CarInfo.GEAR_D || gear == CarInfo.GEAR_SPORT; }
    /** Có nhiệt độ điều hoà để hiện: có số và điều hoà đang bật (tắt thì phần gió đã báo "خاموش"). */
    private boolean hasCabin() { return !Float.isNaN(cabin) && acPower != 0; }
    private boolean hasFan() { return fanLevel >= 0 && acPower >= 0; }
    private boolean stripOn() { return Features.on(Features.DRIVE_STRIP) && (hasGear() || hasCabin() || hasFan()); }

    /** Ngày; thêm nhiệt độ ngoài trời khi dải số đang thay chỗ viên "دمای بیرون". */
    private String dateLine() {
        return stripOn() && outside != CarInfo.UNKNOWN ? date + " · " + outside + "° بیرون" : date;
    }

    /** Vẽ dải số canh giữa tại cx (cạnh trên y) nếu bật + có số liệu; trả về true nếu đã vẽ. */
    private boolean stripAt(Canvas c, float cx, float y, float cw) {
        if (!stripOn()) return false;
        driveStrip(c, cx, y, Math.min(620, cw - 40), 62);
        return true;
    }

    private static final String[] GEARS = {"P", "R", "N", "D"};

    private int gearIndex() { return gear == CarInfo.GEAR_SPORT ? 3 : gear == CarInfo.GEAR_P ? 0 : gear == CarInfo.GEAR_R ? 1 : gear == CarInfo.GEAR_N ? 2 : gear == CarInfo.GEAR_D ? 3 : -1; }

    private float textW(String s, float size, Typeface tf) {
        text.setTypeface(pf(tf));
        text.setTextSize(ts(size));
        text.setLetterSpacing(0);
        return text.measureText(s);
    }

    /** Nhiệt độ đặt của điều hoà: LO / HI ở hai đầu, nửa độ thì "24,5°". */
    private String cabinText() {
        if (cabin <= 16) return "LO";
        if (cabin >= 32) return "HI";
        float r = Math.round(cabin * 2) / 2f;
        return r == (int) r ? (int) r + "°" : String.format(java.util.Locale.US, "%.1f°", r).replace('.', ',');
    }

    private static final String AC_LAB = "کولر";

    /** P R N D thành hàng ô vuông nhỏ (ô đang vào tô sáng), cạnh trái x, giữa dọc cy, cạnh ô cell. Trả về bề rộng. */
    private float gears(Canvas c, float x, float cy, float cell) {
        float gap = cell * 0.16f;
        int cur = gearIndex();
        for (int i = 0; i < 4; i++) {
            float gx = x + i * (cell + gap);
            if (i == cur) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(theme.light || theme.pixel ? theme.accent : 0xFFFFFFFF);
                r.set(gx, cy - cell / 2, gx + cell, cy + cell / 2);
                float rr = theme.pixel ? 0 : cell * 0.28f;
                c.drawRoundRect(r, rr, rr, paint);
            }
            int col = i == cur ? (theme.light || theme.pixel ? theme.playFg : 0xFF0F1114) : theme.sub;
            label(c, GEARS[i], gx + cell / 2, cy + cell * 0.25f, cell * 0.66f / (theme.pixel ? 1.3f : 1f), col, medium, Paint.Align.CENTER, 0, 0);
        }
        return 4 * cell + 3 * gap;
    }

    /** Vạch mức gió (7 vạch cao dần), cạnh trái x, đáy y. Trả về bề rộng. */
    private float fanBars(Canvas c, float x, float bottom, float h, int level) {
        int n = 7;
        float bw = 7, gap = 4;
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            float bh = h * (0.35f + 0.65f * i / (n - 1));
            paint.setColor(i < level ? theme.accent : theme.light ? 0x1F000000 : 0x2EFFFFFF);
            r.set(x + i * (bw + gap), bottom - bh, x + i * (bw + gap) + bw, bottom);
            float rr = theme.pixel ? 0 : 3;
            c.drawRoundRect(r, rr, rr, paint);
        }
        return n * (bw + gap) - gap;
    }

    private String fanText() { return acPower == 0 ? "خاموش" : String.valueOf(fanLevel); }

    /** Dải gọn: P R N D | 24° điều hoà | quạt + vạch mức gió. Phần nào không có số liệu thì bỏ. Canh giữa tại cx, rộng tối đa maxW. */
    private void driveStrip(Canvas c, float cx, float y, float maxW, float h) {
        boolean g = hasGear(), cb = hasCabin(), f = hasFan();
        float cell = h * 0.6f, pad = 30, sep = 30, ico = h * 0.5f;
        float gw = g ? 4 * cell + 3 * cell * 0.16f : 0;
        float cbw = cb ? textW(cabinText(), h * 0.46f, medium) + 8 + textW(AC_LAB, h * 0.3f, regular) : 0;
        float fw = f ? ico + 10 + (acPower == 0 ? 0 : 7 * 11 - 4 + 10) + textW(fanText(), h * 0.36f, medium) : 0;
        int parts = (g ? 1 : 0) + (cb ? 1 : 0) + (f ? 1 : 0);
        if (parts == 0) return;
        float inner = gw + cbw + fw + (parts - 1) * sep * 2;
        float w = Math.min(maxW, Math.max(inner + 2 * pad, h * 3)), x = cx - w / 2;
        if (!el(E_DRIVE, x, y, x + w, y + h)) return;
        int lt0 = labelTag;
        labelTag = ALL;
        driveStripBody(c, x, y, w, h, g, cb, f, cell, pad, sep, ico, gw, cbw, fw, parts, inner);
        labelTag = lt0;
    }

    private void driveStripBody(Canvas c, float x, float y, float w, float h, boolean g, boolean cb, boolean f, float cell, float pad,
                                float sep, float ico, float gw, float cbw, float fw, int parts, float inner) {
        glassAt(c, x, y, w, h, h / 2, false);
        float spare = Math.max(0, w - 2 * pad - inner) / (parts + 1);
        float px = x + pad + spare, cy = y + h / 2;
        boolean first = true;
        for (int k = 0; k < 3; k++) {
            if ((k == 0 && !g) || (k == 1 && !cb) || (k == 2 && !f)) continue;
            if (!first) { // vạch ngăn
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(theme.light ? 0x26000000 : 0x2EFFFFFF);
                c.drawRect(px + sep - 0.75f, cy - h * 0.25f, px + sep + 0.75f, cy + h * 0.25f, paint);
                px += sep * 2;
            }
            first = false;
            if (k == 0) px += gears(c, px, cy, cell) + spare;
            else if (k == 1) {
                float tw = textW(cabinText(), h * 0.46f, medium);
                label(c, cabinText(), px, cy + h * 0.16f, h * 0.46f, theme.title, medium, Paint.Align.LEFT, 0, 0);
                label(c, AC_LAB, px + tw + 8, cy + h * 0.14f, h * 0.3f, theme.sub, regular, Paint.Align.LEFT, 0, 0);
                px += cbw + spare;
            } else {
                Icons.draw(c, scale, Icons.FAN, px + ico / 2, cy, ico, acPower == 0 ? theme.sub : theme.accent, 1.6f, paint);
                float bx = px + ico + 10;
                if (acPower != 0) bx += fanBars(c, bx, cy + h * 0.25f, h * 0.5f, Math.min(7, fanLevel)) + 10;
                label(c, fanText(), bx, cy + h * 0.13f, h * 0.36f, theme.title, medium, Paint.Align.LEFT, 0, 0);
                px += fw + spare;
            }
        }
    }

    /** Thẻ lớn: "Điều hoà 24°" · "Gió · mức 3" + vạch · "دنده" P R N D (bố cục 3, 4, 5, 7). Ẩn cột không có số liệu. */
    private void driveCard(Canvas c, float x, float y, float w, float h) {
        if (!Features.on(Features.DRIVE_STRIP)) return;
        boolean g = hasGear(), cb = hasCabin(), f = hasFan();
        int n = (g ? 1 : 0) + (cb ? 1 : 0) + (f ? 1 : 0);
        if (n == 0) return;
        if (!el(E_DRIVE, x, y, x + w, y + h)) return;
        glassAt(c, x, y, w, h, 30, false);
        int k = 0;
        for (int i = 0; i < 3; i++) {
            if ((i == 0 && !cb) || (i == 1 && !f) || (i == 2 && !g)) continue;
            String lab = i == 0 ? "کولر" : i == 1 ? (acPower == 0 ? "کولر خاموش" : "باد · سطح " + fanLevel) : "دنده";
            if (w < 500) { // thẻ hẹp (bố cục 7): mỗi mục một hàng, chữ trái, số phải
                float rowH = (h - 20) / n, cy = y + 10 + rowH * (k + 0.5f), right = x + w - 24;
                label(c, lab, x + 24, cy + 7, 19, theme.sub, regular, Paint.Align.LEFT, 0, w * 0.45f);
                if (i == 0) label(c, cabinText(), right, cy + 11, 32, theme.title, medium, Paint.Align.RIGHT, 0, 0);
                else if (i == 1) {
                    if (acPower != 0) fanBars(c, right - (7 * 11 - 4), cy + 12, 24, Math.min(7, fanLevel));
                } else { float cell = Math.min(30, rowH * 0.6f); gears(c, right - (4 * cell + 3 * cell * 0.16f), cy, cell); }
            } else { // thẻ ngang: mỗi mục một cột
                float colW = w / n, cx0 = x + k * colW + 28, top = y + h / 2 - 40;
                label(c, lab, cx0, top + 18, 17, theme.sub, regular, Paint.Align.LEFT, 0, colW - 40);
                float cy = top + 60;
                if (i == 0) label(c, cabinText(), cx0, cy + 16, 48, theme.title, medium, Paint.Align.LEFT, 0, 0);
                else if (i == 1) {
                    Icons.draw(c, scale, Icons.FAN, cx0 + 19, cy, 38, acPower == 0 ? theme.sub : theme.icon, 1.6f, paint);
                    if (acPower != 0) fanBars(c, cx0 + 50, cy + 17, 34, Math.min(7, fanLevel));
                } else gears(c, cx0, cy, 40);
            }
            k++;
        }
    }

    private float fuelPct = Float.NaN, fuelKm = Float.NaN;

    /** Xăng còn lại (%) và quãng đường còn đi được (km) — NaN = không có số. */
    void setFuel(float pct, float km) {
        if (Float.compare(pct, fuelPct) == 0 && Float.compare(km, fuelKm) == 0) return;
        fuelPct = pct;
        fuelKm = km;
        invalidate();
    }

    /**
     * Ô số liệu (bento / thanh trái): kind 0 = ngoài trời, 1 = nhiệt độ đặt điều hoà.
     * 27/11 (chủ xe duyệt): ô nào không có số (vd điều hoà tắt) thì hiện XĂNG thay vào — ô 1: % xăng, ô 0: km còn đi được
     * (cả hai ô cùng trống thì ô 0 = % xăng, ô 1 = km). Không có cả số xăng thì bỏ trống (chỉ còn khung).
     */
    private void statBox(Canvas c, float x, float y, float w, float h, int kind) {
        String v0 = outside == CarInfo.UNKNOWN ? null : outside + "°", v1 = hasCabin() ? cabinText() : null;
        String v = kind == 0 ? v0 : v1, lab = kind == 0 ? "دمای بیرون" : "کولر";
        if (v == null) {
            String pct = Float.isNaN(fuelPct) ? null : Math.round(fuelPct) + "%", km = Float.isNaN(fuelKm) ? null : Math.round(fuelKm) + " km";
            boolean bothEmpty = v0 == null && v1 == null;
            if (bothEmpty && kind == 1) { // hai ô cùng trống: ô 0 = % xăng, ô 1 = km còn đi được
                if (km != null) { v = km; lab = "پیمایش"; }
            } else if (pct != null) { v = pct; lab = !bothEmpty && km != null ? "سوخت · " + km : "سوخت"; }
            else if (km != null && !bothEmpty) { v = km; lab = "پیمایش"; }
            else if (km != null && kind == 0) { v = km; lab = "پیمایش"; }
        }
        if (v == null) return;
        if (!el(E_STAT0 + kind, x, y, x + w, y + h)) return;
        glassAt(c, x, y, w, h, 24, false);
        float s = Math.min(48, h * 0.34f);
        label(c, v, x + 28, y + h / 2 + s * 0.2f, s, theme.title, medium, Paint.Align.LEFT, 0, w - 56);
        label(c, lab, x + 28, y + h / 2 + s * 0.2f + 30, 18, theme.sub, regular, Paint.Align.LEFT, 0, w - 56);
    }

    /** Thẻ kính tại khung bất kỳ (bóng / viền tạo theo khung). */
    private void glassAt(Canvas c, float x, float y, float w, float h, float rad, boolean down) {
        r.set(x, y, x + w, y + h);
        theme.glass(c, paint, r, rad, down, theme.sheen(x, y, w, h), theme.rim(x, y, w, h), 1.6f);
    }

    // ---- vùng chạm ghi lại lúc vẽ (bố cục mới) ----
    private final RectF[] hitR = new RectF[32];
    private final int[] hitId = new int[32];
    private int hitN;

    private void addHit(int id, float l, float t, float rr, float b) {
        if (hitN >= hitR.length) return;
        if (hitR[hitN] == null) hitR[hitN] = new RectF();
        hitR[hitN].set(l, t, rr, b);
        hitId[hitN++] = id;
    }

    private RectF hitRect(int id) {
        for (int k = 0; k < hitN; k++) if (hitId[k] == id) return hitR[k];
        return null;
    }

    private int layoutHit(float x, float y) {
        if (carPlayMode) {
            RectF cp = new RectF();
            carPlayRectDesign(cp);
            if (cp.contains(x, y)) return NONE;
        }
        if (mapMode) {
            RectF m = new RectF();
            mapRectDesign(m);
            if (m.contains(x, y)) return NONE;
        }
        for (int k = hitN - 1; k >= 0; k--) if (hitR[k].contains(x, y)) return hitId[k];
        return NONE;
    }

    private float X(float x) { return x * dw / 1920f; }

    private void slotRect(float[] e, RectF out) { out.set(X(e[1]), e[2], X(e[1] + e[3]), e[2] + e[4]); }

    /** Khung CarPlay ở bố cục mới: chỗ APP; YouTube cũng mở mà bố cục không có chỗ riêng → CarPlay nửa trái (ít nhất 800). */
    private void cpSlot(RectF out) {
        float[] a = Layouts.find(lay, true, Layouts.APP);
        if (a == null) { out.set(EDGE_GAP, CP_TOP, dw - EDGE_GAP, DH - EDGE_GAP); return; }
        slotRect(a, out);
        if (mapMode && Layouts.find(lay, true, Layouts.SIDE) == null)
            out.right = Math.min(out.right - 320, out.left + Math.max(CP_MIN_W, out.width() * 0.55f));
    }

    /** Khung YouTube / bản đồ ở bố cục mới: chỗ APP; CarPlay cũng mở → chỗ SIDE (hoặc phần phải của APP). */
    private void ytSlot(RectF out) {
        float[] a = Layouts.find(lay, true, Layouts.APP);
        if (a == null) { out.set(EDGE_GAP, CP_TOP, dw - EDGE_GAP, DH - EDGE_GAP); return; }
        if (carPlayMode) {
            float[] sd = Layouts.find(lay, true, Layouts.SIDE);
            if (sd != null) { slotRect(sd, out); return; }
            RectF cp = new RectF();
            cpSlot(cp);
            slotRect(a, out);
            out.left = cp.right + 20;
            return;
        }
        slotRect(a, out);
    }

    /** Vẽ cả màn hình theo bố cục mới. */
    private void drawLayout(Canvas c, long now) {
        boolean app = mapMode || carPlayMode;
        float[][] els = Layouts.L[lay][app ? 1 : 0];
        hitN = 0;
        clockLeft = clockMidY = Float.NaN;
        boolean hasBtn = false;
        for (float[] e : els) if ((int) e[0] == Layouts.APPS_BTN) hasBtn = true;
        // khung YouTube / CarPlay kéo to (nấc vừa / toàn màn hình) đè lên các khối khác → nền khung vẽ SAU cùng
        boolean big = (carPlayMode && snap() != SNAP_SMALL) || (mapMode && ySnap() != SNAP_SMALL);
        if (!big && mapMode && only == ALL) drawMapBacking(c);
        if (!big && carPlayMode && only == ALL) drawCarPlayBacking(c);
        boolean fx;
        for (float[] e : els) {
            int type = (int) e[0];
            float x = type == Layouts.APPS_BTN ? 0 : X(e[1]), y = type == Layouts.APPS_BTN ? 0 : e[2];
            float w = e.length > 3 ? X(e[3]) : 0, h = e.length > 4 ? e[4] : 0;
            switch (type) {
                case Layouts.APPS_BTN:
                    fx = beginFx(c, P_APPS, 0, AX, AY, AW, AH, now);
                    drawAppsButton(c);
                    if (fx) c.restore();
                    addHit(P_APPS, AX - 10, AY - 14, AX + AW + 10, AY + AH + 14);
                    { float cx = AX + AW + 12; for (int i = 0; i < TOP_PIDS.length; i++) { float tw = TOP_W[i]; if (cx + tw > DW - 24) break; addHit(TOP_PIDS[i], cx, AY - 14, cx + tw, AY + AH + 14); cx += tw + 10; } }
                    break;
                case Layouts.PANEL:
                    if (el(E_PANEL, x, y, x + w, y + h)) glassAt(c, x, y, w, h, 30, false);
                    break;
                case Layouts.MUSIC:
                    fx = beginFx(c, P_CARD, 1, x, y, w, h, now);
                    drawMusicAt(c, x, y, w, h, Layouts.at(e, 5) == 1 || h < 200);
                    if (fx) c.restore();
                    break;
                case Layouts.CLOCK:
                    fx = beginFx(c, P_CENTER, 1, x, y, w, h + 60, now);
                    drawClockAt(c, x, y, w, h, (int) Layouts.at(e, 5), Layouts.at(e, 6) == 1, els);
                    if (fx) c.restore();
                    break;
                case Layouts.CAR:
                    fx = beginFx(c, P_CENTER, 1, x, y, w, w * 0.45f, now);
                    drawCar(c, x + w / 2, y, w, false); // đèn theo đèn thật của xe
                    if (fx) c.restore();
                    break;
                case Layouts.TILES:
                    drawTilesAt(c, x, y, w, h, (int) e[5], (int) e[6], (int) Layouts.at(e, 7), Layouts.at(e, 8), Layouts.at(e, 9), Layouts.at(e, 10), now);
                    break;
                case Layouts.DOCK:
                    drawDock(c, x, y, w, h, Layouts.at(e, 5) == 1, Layouts.at(e, 6) == 1, !hasBtn);
                    break;
                case Layouts.STRIP:
                    // dải trên thanh trên cùng: nhường chỗ cho dải danh sách phát YouTube (DockStrip) khi nó đang hiện
                    // (2026-11-27, chủ xe chụp màn hình: hai dải chồng chữ lên nhau)
                    if (y < 100 && topBusy != null && topBusy.getAsBoolean()) break;
                    if (stripOn()) driveStrip(c, x + w / 2, y, w, h);
                    break;
                case Layouts.CARD:
                    driveCard(c, x, y, w, h);
                    break;
                case Layouts.STAT:
                    statBox(c, x, y, w, h, (int) Layouts.at(e, 5));
                    break;
                case Layouts.INFOBAR:
                    drawInfoBar(c, x, y, w, h);
                    break;
                default: // APP, SIDE: chỗ của khung YouTube / CarPlay (vẽ ở trên)
            }
        }
        if (big && mapMode && only == ALL) drawMapBacking(c);
        if (big && carPlayMode && only == ALL) drawCarPlayBacking(c);
    }

    /** Ô ứng dụng trong khung (x, y, w, h) chia cols × rows. flags: 1 = chỉ biểu tượng, 2 = không nền kính. */
    private void drawTilesAt(Canvas c, float x, float y, float w, float h, int cols, int rows, int flags, float gap, float icon, float font, long now) {
        float tw = (w - gap * (cols - 1)) / cols, th = (h - gap * (rows - 1)) / rows, rad = Math.min(30, th / 2);
        int k = 0;
        for (int i = 0; i < 6 && k < cols * rows; i++) {
            if (hiddenTile(i)) continue;
            float tx = x + (k % cols) * (tw + gap), ty = y + (k / cols) * (th + gap);
            k++;
            if (!el(E_TILE + i, tx, ty, tx + tw, ty + th)) { addHit(i, tx, ty, tx + tw, ty + th); continue; }
            boolean fx = beginFx(c, i, 2 + i, tx, ty, tw, th, now);
            if ((flags & 2) == 0) glassAt(c, tx, ty, tw, th, rad, pressed == i);
            else if (pressed == i) fillRound(c, tx, ty, tw, th, rad, theme.light ? 0x1A000000 : 0x24FFFFFF);
            boolean on = (i == 0 && mapMode) || (i == 4 && carPlayMode);
            int ic = on || i == 3 ? theme.accent : theme.icon;
            if ((flags & 1) != 0 || font <= 0) {
                Icons.draw(c, scale, ICON[i], tx + tw / 2, ty + th / 2, Math.min(icon, th * 0.6f), ic, 1.4f, paint);
            } else {
                float is = Math.min(icon, th * 0.42f), total = is + 10 + font;
                float icy = ty + (th - total) / 2 + is / 2;
                Icons.draw(c, scale, ICON[i], tx + tw / 2, icy, is, ic, 1.4f, paint);
                label(c, lbl(i), tx + tw / 2, icy + is / 2 + 10 + font * 0.8f, font, theme.label, regular, Paint.Align.CENTER, 0, tw - 16);
            }
            if (on) { // ô của app đang mở: viền màu nhấn
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setColor(theme.accent);
                r.set(tx + 1.5f, ty + 1.5f, tx + tw - 1.5f, ty + th - 1.5f);
                float rr = theme.pixel ? 0 : rad;
                c.drawRoundRect(r, rr, rr, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (fx) c.restore();
            addHit(i, tx, ty, tx + tw, ty + th);
        }
    }

    /** Thanh dock (ngang / dọc), mỗi ô một biểu tượng (+ chữ); withApps: thêm mục "برنامه‌ها" cuối thanh. */
    private void drawDock(Canvas c, float x, float y, float w, float h, boolean vertical, boolean withLabel, boolean withApps) {
        if (el(E_DOCK, x, y, x + w, y + h)) glassAt(c, x, y, w, h, vertical ? 30 : Math.min(w, h) / 2, false);
        int n = 0;
        for (int i = 0; i < 6; i++) if (!hiddenTile(i)) n++;
        if (withApps) n++;
        float step = (vertical ? h : w) / n;
        int k = 0;
        for (int i = 0; i <= 6; i++) {
            boolean apps = i == 6;
            if (apps ? !withApps : hiddenTile(i)) continue;
            int id = apps ? P_APPS : i;
            float cx = vertical ? x + w / 2 : x + step * (k + 0.5f), cy = vertical ? y + step * (k + 0.5f) : y + h / 2;
            k++;
            boolean on = !apps && ((i == 0 && mapMode) || (i == 4 && carPlayMode));
            boolean want = vertical ? el(id, x, cy - step / 2, x + w, cy + step / 2) : el(id, cx - step / 2, y, cx + step / 2, y + h);
            if (!want) {
                if (vertical) addHit(id, x, cy - step / 2, x + w, cy + step / 2); else addHit(id, cx - step / 2, y, cx + step / 2, y + h);
                continue;
            }
            float cw = vertical ? w - 20 : Math.min(step - 10, withLabel ? 150 : 100), ch = vertical ? Math.min(step - 10, 100) : h - 20;
            if (on || pressed == id) fillRound(c, cx - cw / 2, cy - ch / 2, cw, ch, theme.pixel ? 0 : 20,
                    on ? (theme.accent & 0xFFFFFF) | 0x38000000 : theme.light ? 0x1A000000 : 0x24FFFFFF);
            int ic = apps ? Icons.APPS : ICON[i];
            String lab = apps ? "برنامه‌ها" : LABELS[i];
            if (withLabel) {
                Icons.draw(c, scale, ic, cx, cy - 12, 42, on ? theme.accent : theme.icon, 1.5f, paint);
                label(c, lab, cx, cy + 34, 18, theme.label, regular, Paint.Align.CENTER, 0, step - 12);
            } else Icons.draw(c, scale, ic, cx, cy, 46, on ? theme.accent : theme.icon, 1.5f, paint);
            if (vertical) addHit(id, x, cy - step / 2, x + w, cy + step / 2);
            else addHit(id, cx - step / 2, y, cx + step / 2, y + h);
        }
    }

    /** Giờ (+ ngày) tại khung (x, y, w), cỡ chữ size; align 0 trái / 1 giữa / 2 phải. Chữ nhỏ (< 70): ngày nằm cùng dòng. */
    private void drawClockAt(Canvas c, float x, float y, float w, float size, int align, boolean withDate, float[][] els) {
        Typeface thin = Theme.light();
        Paint.Align a = align == 0 ? Paint.Align.LEFT : align == 1 ? Paint.Align.CENTER : Paint.Align.RIGHT;
        float ax = align == 0 ? x : align == 1 ? x + w / 2 : x + w;
        float fs = size * 0.86f, base = y + size * 0.92f;
        int lt0 = labelTag;
        labelTag = E_CLOCK;
        drawClockBody(c, x, w, size, a, ax, fs, base, withDate, els, align);
        labelTag = lt0;
    }

    private void drawClockBody(Canvas c, float x, float w, float size, Paint.Align a, float ax, float fs, float base, boolean withDate,
                               float[][] els, int align) {
        Typeface thin = Theme.light();
        boolean hasStat = false;
        for (float[] e : els) if ((int) e[0] == Layouts.STAT && Layouts.at(e, 5) == 0) hasStat = true;
        // đồng hồ hẹp (khung app đang mở): không ghép nhiệt độ ngoài trời (chữ của hãng góc phải trên đã có), kẻo dòng ngày dính vào xe
        String d = !hasStat && w >= 450 && outside != CarInfo.UNKNOWN ? date + " · " + outside + "° بیرون" : date;
        int col = theme.title;
        if (theme.pixel) text.setShadowLayer(0.5f, 6, 6, theme.pxShadow);
        label(c, clock, ax, base, fs, col, thin, a, 0.02f, 0);
        noteClock(clock, ax, base, fs, thin, a, 0.02f);
        text.clearShadowLayer();
        if (!withDate || d.isEmpty()) return;
        if (size < 70) { // cùng dòng, sau số giờ
            float cw = textW(clock, fs, thin);
            float dx = align == 0 ? ax + cw + 18 : align == 2 ? ax - cw - 18 : ax + cw / 2 + 18;
            label(c, d, dx, base, 22, theme.sub, regular, align == 2 ? Paint.Align.RIGHT : Paint.Align.LEFT, 0, w);
        } else label(c, d, ax, base + 40, 24, theme.sub, regular, a, 0, w);
    }

    /** Thẻ nhạc tại khung bất kỳ: đầy đủ (ảnh bìa, tên, thanh thời gian, 3 nút to) hoặc gọn (1 hàng như thanh nhạc nhỏ). */
    private void drawMusicAt(Canvas c, float x, float y, float w, float h, boolean compact) {
        Theme t = theme;
        if (!el(E_MUSIC, x, y, x + w, y + h)) { addHit(P_CARD, x, y, x + w, y + h); return; }
        glassAt(c, x, y, w, h, compact ? Math.min(30, h / 2) : 32, pressed == P_CARD);
        addHit(P_CARD, x, y, x + w, y + h);
        float cs = compact ? h - 24 : Math.min(200, h * 0.42f), cx0 = compact ? x + 12 : x + 34, cy0 = compact ? y + 12 : y + 34;
        drawCover(c, cx0, cy0, cs);
        float playR, py, pX, prevX, nextX;
        if (compact) {
            playR = Math.min(35, (h - 30) / 2);
            nextX = x + w - 44; pX = nextX - 74; prevX = pX - 74; py = y + h / 2;
            float tx = cx0 + cs + 20, tw = prevX - 40 - tx;
            float mid = y + h / 2;
            label(c, source, tx, mid - 20, 15, t.accent, medium, Paint.Align.LEFT, 0.12f, tw);
            titleSize = 24; titleW = Math.max(40, tw);
            drawTitle(c, tx, mid + 8, t.title);
            label(c, artist, tx, mid + 34, 18, t.sub, regular, Paint.Align.LEFT, 0, tw);
        } else {
            float tx = cx0 + cs + 30, tw = x + w - 34 - tx;
            label(c, source, tx, cy0 + cs * 0.32f, 19, t.accent, medium, Paint.Align.LEFT, 0.1f, tw);
            titleSize = 36; titleW = Math.max(40, tw);
            drawTitle(c, tx, cy0 + cs * 0.32f + 52, t.title);
            label(c, artist, tx, cy0 + cs * 0.32f + 92, 22, t.sub, regular, Paint.Align.LEFT, 0, tw);
            playR = Math.min(48, (h - cs - 120) / 2.6f);
            playR = Math.max(30, playR);
            py = y + h - 24 - playR;
            pX = x + w / 2; prevX = pX - Math.min(135, w * 0.22f); nextX = pX + Math.min(135, w * 0.22f);
            if (hasSession && durMs > 0 && h >= 300) {
                float bx = x + 34, bw = w - 68, by = py - playR - 44;
                float f = Math.max(0f, Math.min(1f, posMs / (float) durMs));
                fillRound(c, bx, by, bw, 6, 3, t.track);
                fillRound(c, bx, by, bw * f, 6, 3, t.progress);
            }
        }
        float k = playR / 56f;
        c.save();
        c.scale(compact ? 0.62f : Math.max(0.7f, k * 1.1f), compact ? 0.62f : Math.max(0.7f, k * 1.1f), prevX, py);
        skip(c, prevX, py, -1, pressed == P_PREV ? t.accent : t.skip);
        c.restore();
        c.save();
        c.scale(compact ? 0.62f : Math.max(0.7f, k * 1.1f), compact ? 0.62f : Math.max(0.7f, k * 1.1f), nextX, py);
        skip(c, nextX, py, 1, pressed == P_NEXT ? t.accent : t.skip);
        c.restore();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed == P_PLAY ? (t.playBg == t.accent ? t.glassPressed : t.accent) : t.playBg);
        if (t.pixel) c.drawRect(pX - playR, py - playR, pX + playR, py + playR, paint); else c.drawCircle(pX, py, playR, paint);
        paint.setColor(t.playFg);
        if (playing) {
            r.set(pX - 16 * k, py - 20 * k, pX - 5 * k, py + 20 * k);
            c.drawRoundRect(r, 2.5f, 2.5f, paint);
            r.set(pX + 5 * k, py - 20 * k, pX + 16 * k, py + 20 * k);
            c.drawRoundRect(r, 2.5f, 2.5f, paint);
        } else {
            path.rewind();
            path.moveTo(pX - 13 * k, py - 23 * k);
            path.lineTo(pX - 13 * k, py + 23 * k);
            path.lineTo(pX + 23 * k, py);
            path.close();
            c.drawPath(path, paint);
        }
        float hw = compact ? 36 : 62;
        addHit(P_PREV, prevX - hw, py - hw, prevX + hw, py + hw);
        addHit(P_NEXT, nextX - hw, py - hw, nextX + hw, py + hw);
        addHit(P_PLAY, pX - hw, py - hw, pX + hw, py + hw);
    }

    private void drawCover(Canvas c, float x, float y, float s) {
        float rad = theme.pixel ? 0 : s * 0.1f;
        if (art != null) {
            c.save();
            path.rewind();
            r.set(x, y, x + s, y + s);
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.clipPath(path);
            int w = art.getWidth(), hh = art.getHeight(), side = Math.min(w, hh);
            artPaint.setFilterBitmap(!theme.pixel);
            c.drawBitmap(art, new android.graphics.Rect((w - side) / 2, (hh - side) / 2, (w + side) / 2, (hh + side) / 2), r, artPaint);
            artPaint.setFilterBitmap(true);
            c.restore();
        } else {
            fillRound(c, x, y, s, s, rad, theme.cover);
            Icons.draw(c, scale, Icons.MUSIC, x + s / 2, y + s / 2, s * 0.45f, theme.coverIcon, 1.4f, paint);
        }
    }

    /** Thanh thông tin trên cùng (bố cục 6): nút Ứng dụng · giờ · ngày · P R N D · trong xe · gió · ngoài trời. */
    private void drawInfoBar(Canvas c, float x, float y, float w, float h) {
        if (!el(E_INFOBAR, x, y, x + w, y + h)) { addHit(P_APPS, x, y - 10, x + 300, y + h + 10); return; }
        glassAt(c, x, y, w, h, h / 2, false);
        float cy = y + h / 2, px = x + 16, bs = h - 20;
        if (pressed == P_APPS) fillRound(c, px, y + 10, bs + 120, bs, bs / 2, theme.light ? 0x1A000000 : 0x24FFFFFF);
        Icons.draw(c, scale, Icons.APPS, px + bs / 2, cy, 30, theme.icon, 1.6f, paint);
        label(c, isEn() ? "All Apps" : "همه برنامه‌ها", px + bs, cy + 8, 22, theme.label, regular, Paint.Align.LEFT, 0, 0);
        addHit(P_APPS, x, y - 10, px + bs + 130, y + h + 10);
        px += bs + 150;
        Typeface thin = Theme.light();
        label(c, clock, px, cy + 14, 40, theme.title, thin, Paint.Align.LEFT, 0, 0);
        noteClock(clock, px, cy + 14, 40, thin, Paint.Align.LEFT, 0);
        px += textW(clock, 40, thin) + 20;
        label(c, date, px, cy + 8, 22, theme.sub, regular, Paint.Align.LEFT, 0, 0);
        px += textW(date, 22, regular) + 44;
        if (Features.on(Features.DRIVE_STRIP)) {
            if (hasGear()) px += gears(c, px, cy, 34) + 40;
            if (hasCabin()) {
                label(c, cabinText(), px, cy + 9, 26, theme.title, medium, Paint.Align.LEFT, 0, 0);
                px += textW(cabinText(), 26, medium) + 8;
                label(c, AC_LAB, px, cy + 8, 18, theme.sub, regular, Paint.Align.LEFT, 0, 0);
                px += textW(AC_LAB, 18, regular) + 40;
            }
            if (hasFan()) {
                Icons.draw(c, scale, Icons.FAN, px + 15, cy, 30, acPower == 0 ? theme.sub : theme.accent, 1.6f, paint);
                px += 40;
                if (acPower != 0) px += fanBars(c, px, cy + 13, 26, Math.min(7, fanLevel)) + 10;
                label(c, fanText(), px, cy + 8, 22, theme.title, medium, Paint.Align.LEFT, 0, 0);
                px += textW(fanText(), 22, medium) + 40;
            }
        }
        if (outside != CarInfo.UNKNOWN && px < x + w - 200)
            label(c, outside + "° بیرون", px, cy + 8, 22, theme.sub, regular, Paint.Align.LEFT, 0, x + w - px - 30);
    }

    // ---------- Đổi giao diện / bố cục có hiệu ứng (2026-11-27, chủ xe yêu cầu) ----------
    // Nền mới QUÉT từ trái sang phải (như đổi màu xe); từng khối — xe, thẻ nhạc, đồng hồ, dải số, ô số liệu, 6 ô ứng dụng, nút
    // Ứng dụng — BAY từ chỗ cũ sang chỗ mới (đường cong nhẹ, vừa bay vừa đổi cỡ, hình cũ mờ dần sang hình mới). Khối chỉ có ở
    // một bên thì mờ dần đi / hiện dần lên tại chỗ. Khối nằm bên trái bay trước, theo nhịp vệt quét.
    // Cách làm (để 60 khung/giây): trước khi đổi, vẽ MỖI KHỐI một lần vào ảnh riêng (nền trong suốt) ở trạng thái cũ và mới;
    // trong 1 giây hiệu ứng mỗi khung chỉ vẽ lại các ảnh đó ở vị trí trung gian (GPU chép ảnh, không vẽ lại thẻ / chữ / xe).
    // Ảnh nền mới nạp sẵn ở luồng phụ. RAM thêm ~5–10 MB trong 1 giây rồi bỏ.
    private static final int ALL = -1, REC = -2;
    private static final int E_APPS = 1, E_MUSIC = 2, E_CLOCK = 3, E_CAR = 4, E_DRIVE = 5, E_STAT0 = 6, E_PANEL = 8, E_DOCK = 9,
            E_INFOBAR = 10, E_MINIBAR = 11, E_TILE = 20, E_MAX = 32;
    private int only = ALL;           // ALL: vẽ bình thường · REC: chỉ ghi khung từng khối · id: chỉ vẽ khối đó
    private int labelTag = ALL;       // chữ đang vẽ thuộc khối nào (ALL = khối đang vẽ đã được chọn rồi)
    private final RectF[] recB = new RectF[E_MAX];
    private final boolean[] recHas = new boolean[E_MAX];

    /** Bắt đầu một khối có khung (l, t, r, b): ghi khung (lượt REC) và cho biết có vẽ khối này không. */
    private boolean el(int id, float l, float t, float r, float b) {
        if (only == ALL) return true;
        if (only == REC) { recUnion(id, l, t, r, b); return false; }
        return only == id;
    }

    private void recUnion(int id, float l, float t, float r, float b) {
        if (id < 0 || id >= E_MAX) return;
        if (recB[id] == null) recB[id] = new RectF();
        if (!recHas[id]) { recB[id].set(l, t, r, b); recHas[id] = true; } else recB[id].union(l, t, r, b);
    }

    private static final class Layer { int id; final RectF r = new RectF(); Bitmap b; }

    private Layer[] mOld, mNew;
    private Bitmap mBg;                 // nền cũ (1/2 kích thước) để quét — null nếu kiểu không đổi
    private boolean morphPending;
    private int morphFrames;
    private long morphStart;
    private Object morph;               // khác null = đang chạy hiệu ứng
    private int wipeGen;
    private static final long MORPH_MS = 1000, FLY_MS = 650, FLY_SPREAD = 250;
    private static final float SW_SOFT = 90, SW_SHINE = 140;
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), swPaint = new Paint(Paint.FILTER_BITMAP_FLAG),
            swBand = new Paint(Paint.FILTER_BITMAP_FLAG), swShine = new Paint();
    private final android.graphics.Matrix swM = new android.graphics.Matrix(), swBm = new android.graphics.Matrix();
    private final android.graphics.Rect swSrc = new android.graphics.Rect();
    private final RectF swDst = new RectF(), mCur = new RectF();
    private LinearGradient swMaskG, swShineG;

    private long morphBegunAt;

    /** Đang chạy hiệu ứng đổi; quá 3 giây mà chưa xong (bị che giữa chừng, không vẽ) thì tự kết thúc — không chặn chạm / tự đổi mãi. */
    boolean morphing() {
        if (morph != null && android.os.SystemClock.uptimeMillis() - morphBegunAt > 3000) { endMorph(); invalidate(); }
        return morph != null;
    }

    private boolean touchDown;

    /** Ngón tay đang đặt trên màn hình chính (tự đổi giao diện chờ nhấc tay). */
    boolean touching() { return touchDown; }

    void clearTouch() { touchDown = false; }

    /** Đổi sang kiểu s (bảng màu t) — giữ bố cục. */
    void switchStyleWipe(int s, Theme t, Runnable after) { switchTo(s, t, lay, after); }

    /** Đổi kiểu và/hoặc bố cục có hiệu ứng bay + quét; after chạy ngay khi trạng thái mới đã áp (để MainActivity đặt lại khung). */
    void switchTo(final int s, final Theme t, final int l, final Runnable after) {
        final int gen = ++wipeGen;
        new Thread(() -> {
            t.preload(); // giải nén ảnh nền mới + báo GPU chuẩn bị
            post(() -> { if (gen == wipeGen) startMorph(s, t, l, after); });
        }, "CarHomeStyleWipe").start();
    }

    private void startMorph(int s, Theme t, int l, Runnable after) {
        if (HomeStyle.saved(getContext()) == s) t = Theme.current(getContext()); // lấy lại: Sport có thể vừa đổi trong lúc nạp ảnh
        boolean styleCh = s != style, layCh = l != lay;
        if (!styleCh && !layCh) { setTheme(t); if (after != null) after.run(); return; }
        endMorph();
        boolean ok = getWidth() > 0 && getHeight() > 0;
        Layer[] old = ok ? capture() : null;
        Bitmap bg = ok && styleCh ? captureBackdrop() : null;
        if (styleCh) setStyle(s, t); else if (t != theme) setTheme(t);
        if (layCh) setLayoutId(l);
        Layer[] neu = ok && old != null ? capture() : null;
        if (old != null && neu != null) {
            mOld = old; mNew = neu; mBg = bg;
            if (bg != null) {
                BitmapShader bs = new BitmapShader(bg, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                swBm.setScale(getWidth() / (float) bg.getWidth(), getHeight() / (float) bg.getHeight());
                bs.setLocalMatrix(swBm);
                float soft = SW_SOFT * scale, shine = SW_SHINE * scale;
                swMaskG = new LinearGradient(0, 0, soft, 0, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP); // tại mép: nền cũ trong suốt
                swBand.setShader(new android.graphics.ComposeShader(bs, swMaskG, android.graphics.PorterDuff.Mode.DST_IN));
                swShineG = new LinearGradient(0, 0, shine + soft * 0.3f, 0, new int[]{0x00FFFFFF, 0x40FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP);
                swShine.setShader(swShineG);
                bg.prepareToDraw();
            }
            for (Layer x : mOld) x.b.prepareToDraw();
            for (Layer x : mNew) x.b.prepareToDraw();
            morph = Boolean.TRUE;
            morphBegunAt = android.os.SystemClock.uptimeMillis();
            morphFrames = 3; // 3 khung "khởi động": đưa ảnh các khối mới lên GPU trước, rồi mới bắt đầu tính giờ
            cancelPress();
        }
        if (after != null) after.run();
        invalidate();
    }

    private void endMorph() {
        final Layer[] a = mOld, b = mNew;
        final Bitmap g = mBg;
        morph = null; mOld = mNew = null; mBg = null;
        swBand.setShader(null);
        // Trả RAM ngay (không chờ dọn rác): đợi vài khung cho chắc luồng vẽ không còn dùng ảnh cũ rồi mới giải phóng
        if (a != null || b != null || g != null) postDelayed(() -> {
            if (a != null) for (Layer x : a) x.b.recycle();
            if (b != null) for (Layer x : b) x.b.recycle();
            if (g != null) g.recycle();
        }, 300);
    }

    /** Vẽ từng khối của trạng thái hiện tại vào ảnh riêng (nền trong suốt), cỡ thật trên màn hình. */
    private Layer[] capture() {
        long is = introStart;
        introStart = -1;
        int pr = pressed;
        pressed = NONE;
        long now = getDrawingTime();
        java.util.Arrays.fill(recHas, false);
        Canvas dummy = new Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8));
        only = REC;
        try {
            dummy.translate(ox, oy);
            dummy.scale(scale, scale);
            drawContent(dummy, now);
            java.util.ArrayList<Layer> out = new java.util.ArrayList<>();
            int W = getWidth(), H = getHeight();
            for (int id = 0; id < E_MAX; id++) {
                if (!recHas[id]) continue;
                RectF d = recB[id];
                int L = Math.max(0, (int) Math.floor(ox + (d.left - 16) * scale)), T = Math.max(0, (int) Math.floor(oy + (d.top - 16) * scale));
                int R = Math.min(W, (int) Math.ceil(ox + (d.right + 16) * scale)), B = Math.min(H, (int) Math.ceil(oy + (d.bottom + 16) * scale));
                if (R - L < 2 || B - T < 2) continue;
                Layer x = new Layer();
                x.id = id;
                x.r.set(L, T, R, B);
                x.b = Bitmap.createBitmap(R - L, B - T, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(x.b);
                cv.translate(-L, -T);
                cv.translate(ox, oy);
                cv.scale(scale, scale);
                only = id;
                drawContent(cv, now);
                out.add(x);
            }
            return out.toArray(new Layer[0]);
        } catch (Throwable e) {
            return null;
        } finally {
            only = ALL;
            labelTag = ALL;
            introStart = is;
            pressed = pr;
        }
    }

    /** Nền hiện tại (ảnh nền + hoạ tiết của kiểu) ở 1/2 kích thước, để quét đi. */
    private Bitmap captureBackdrop() {
        try {
            Bitmap b = Bitmap.createBitmap(getWidth() / 2, getHeight() / 2, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.scale(0.5f, 0.5f);
            cv.drawColor(theme.base);
            cv.translate(ox, oy);
            cv.scale(scale, scale);
            theme.drawBackdrop(cv, dw);
            if (lay == 0 && style != HomeStyle.HALVES && centerShown()) drawStyleBackdrop(cv);
            return b;
        } catch (Throwable e) { return null; }
    }

    private static float smooth(float t) { t = Math.max(0f, Math.min(1f, t)); return t * t * (3 - 2 * t); }

    private static float easeInOut(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    }

    /** Một khung của hiệu ứng: nền mới (+ nền cũ đang bị quét), rồi các khối ở vị trí trung gian. */
    private void drawMorph(Canvas c, long now) {
        boolean warm = morphFrames > 0;
        if (warm) { if (--morphFrames == 0) morphStart = now; }
        float t = warm ? 0 : (now - morphStart) / (float) MORPH_MS;
        if (t >= 1f) { endMorph(); drawContent(c, now); return; }
        if (mapMode) drawMapBacking(c);
        if (carPlayMode) drawCarPlayBacking(c);
        c.restore(); // về toạ độ điểm ảnh (onDraw sẽ restore lần nữa → save lại cho cân)
        if (mBg != null) drawBgWipe(c, t);
        float W = getWidth();
        long el = morphFrames > 0 ? 0 : now - morphStart;
        for (Layer o : mOld) { // khối chỉ có ở bố cục cũ: mờ dần tại chỗ
            if (find(mNew, o.id) != null) continue;
            float e = smooth(phase(el, o.r.centerX(), W));
            mPaint.setAlpha(Math.round(255 * (1 - e)));
            if (e < 1) c.drawBitmap(o.b, null, o.r, mPaint);
        }
        for (Layer n : mNew) {
            Layer o = find(mOld, n.id);
            if (o == null) { // khối mới: hiện dần, hơi phóng từ 94 %
                float e = smooth(phase(el, n.r.centerX(), W)), k = 0.94f + 0.06f * e;
                mCur.set(n.r.centerX() - n.r.width() * k / 2, n.r.centerY() - n.r.height() * k / 2,
                        n.r.centerX() + n.r.width() * k / 2, n.r.centerY() + n.r.height() * k / 2);
                mPaint.setAlpha(Math.round(255 * e));
                c.drawBitmap(n.b, null, mCur, mPaint);
                continue;
            }
            float e = easeInOut(phase(el, Math.min(o.r.centerX(), n.r.centerX()), W));
            float l = o.r.left + (n.r.left - o.r.left) * e, tp = o.r.top + (n.r.top - o.r.top) * e;
            float r = o.r.right + (n.r.right - o.r.right) * e, b = o.r.bottom + (n.r.bottom - o.r.bottom) * e;
            float dist = (float) Math.hypot(n.r.centerX() - o.r.centerX(), n.r.centerY() - o.r.centerY());
            float arc = (float) Math.sin(Math.PI * e) * Math.min(60 * scale, dist * 0.18f); // bay vòng lên một chút
            mCur.set(l, tp - arc, r, b - arc);
            if (e < 1) { mPaint.setAlpha(Math.round(255 * (1 - smooth(e * 1.25f - 0.1f)))); c.drawBitmap(o.b, null, mCur, mPaint); }
            mPaint.setAlpha(Math.round(255 * smooth(e * 1.25f - 0.15f)));
            c.drawBitmap(n.b, null, mCur, mPaint);
        }
        if (warm) { // khung khởi động: vẽ mỗi ảnh khối mới vào 1 điểm gần như trong suốt → GPU nhận ảnh trước khi bay
            mPaint.setAlpha(1);
            mCur.set(0, 0, 1, 1);
            for (Layer n : mNew) c.drawBitmap(n.b, null, mCur, mPaint);
        }
        c.save();
        postInvalidateOnAnimation();
    }

    /** Tiến độ (0..1) của một khối theo chỗ ngang: khối bên trái đi trước, theo vệt quét. */
    private static float phase(long elapsed, float cx, float W) {
        float delay = FLY_SPREAD * Math.max(0f, Math.min(1f, cx / W));
        return (elapsed - delay) / (float) FLY_MS;
    }

    private static Layer find(Layer[] a, int id) {
        for (Layer x : a) if (x.id == id) return x;
        return null;
    }

    /** Nền cũ bị quét: phần bên phải mép còn nguyên, dải mép mềm, vệt sáng. Không lớp phụ, không tạo đối tượng mới. */
    private void drawBgWipe(Canvas c, float t) {
        float e = smooth(t), W = getWidth(), H = getHeight(), soft = SW_SOFT * scale, shine = SW_SHINE * scale;
        float edge = -soft + (W + soft) * e;
        int bw = mBg.getWidth(), bh = mBg.getHeight();
        float right = edge + soft;
        if (right < W) {
            int sx = Math.max(0, Math.min(bw, Math.round(right * bw / W)));
            swSrc.set(sx, 0, bw, bh);
            swDst.set(sx * W / bw, 0, W, H);
            c.drawBitmap(mBg, swSrc, swDst, swPaint);
        }
        swM.setTranslate(edge, 0);
        swMaskG.setLocalMatrix(swM);
        swBand.setShader(swBand.getShader());
        c.drawRect(Math.max(0, edge), 0, Math.min(W, right + 1), H, swBand);
        swM.setTranslate(edge - shine, 0);
        swShineG.setLocalMatrix(swM);
        swShine.setShader(swShineG);
        c.drawRect(edge - shine, 0, edge + soft * 0.3f, H, swShine);
    }
}
