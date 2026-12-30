// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Hiệu ứng "app thu nhỏ thành thẻ" khi vuốt lên từ thanh home (giống ảnh người dùng gửi, 2026-11-22).
 *
 * Lúc chạm thanh: chụp màn hình ở nửa độ phân giải trên luồng phụ (Shot; SurfaceControl.screenshot, cần quyền
 * READ_FRAME_BUFFER — Car Home ký khoá platform nên có). Có ảnh thì phủ một cửa sổ toàn màn hình (không nhận chạm) vẽ
 * nền Car Home phía sau và ảnh app thành thẻ bo góc: kéo càng cao thẻ càng nhỏ (tới 55%) và đi theo ngón tay. Thả:
 * - về Car Home: thẻ bay tiếp theo đà ngón tay, thu nhỏ, mờ đi (0,2–0,32 giây tuỳ tốc độ vuốt) trong lúc Car Home mở
 *   lên phía dưới (không chạy hiệu ứng các ô hiện dần); nền giả mờ đi ngay khi Car Home thật đã vẽ xong, rồi gỡ cửa sổ;
 * - huỷ: thẻ trở lại đầy màn hình rồi gỡ cửa sổ.
 * Cửa sổ và ảnh chỉ tồn tại trong lúc vuốt (<1 giây): ảnh ~1,4 MB, cửa sổ vẽ bằng GPU.
 */
final class AppCardOverlay extends View {
    private static final String TAG = "CarHomeCard";
    private static final long COMMIT_MIN_MS = 200, COMMIT_MAX_MS = 320, CANCEL_MS = 200, FADE_BG_MS = 200;
    private static final long HOME_WAIT_MAX_MS = 1500; // Car Home chậm hiện quá lâu thì vẫn mờ nền đi

    private final WindowManager wm;
    private final Bitmap shot;
    private final RectF app;          // vùng app trên màn hình (điểm ảnh)
    private final float k;            // điểm ảnh / 1 đơn vị thiết kế 1920
    private final float srcLeft;      // cột ảnh chụp ứng với mép trái vùng app
    private final Theme theme;
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final RectF rc = new RectF();

    private float dy, dx;             // quãng kéo hiện tại
    private int mode;                 // 0 kéo, 1 về Car Home, 2 huỷ
    private long animStart;
    private float fromP, fromDy, fromDx;
    private float toDy;               // về Car Home: thẻ bay tiếp tới đây theo đà ngón tay
    private long commitMs = COMMIT_MAX_MS, bgFadeStart = -1;
    private boolean removed;

    private AppCardOverlay(Context c, WindowManager wm, Bitmap shot, RectF app, float k, float srcLeft) {
        super(c);
        this.srcLeft = srcLeft;
        this.wm = wm;
        this.shot = shot;
        this.app = app;
        this.k = k;
        theme = Theme.current(c);
        BitmapShader bs = new BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        cardPaint.setShader(bs);
    }

    /**
     * Hiện lớp phủ với ảnh đã chụp sẵn (Shot); null nếu không thêm được cửa sổ (khi đó dùng kiểu vuốt cũ).
     * appLeft: mép trái vùng app trên màn hình. Lớp phủ giữ ảnh và tự giải phóng khi xong.
     */
    static AppCardOverlay show(Context c, Bitmap shot, int appLeft) {
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int W = dm.widthPixels, H = dm.heightPixels;
        RectF app = new RectF(appLeft, 0, W, H);
        AppCardOverlay v = new AppCardOverlay(c, wm, shot, app, W / 1920f, srcLeft(shot, appLeft, W));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(W, H,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.windowAnimations = 0;
        lp.setTitle("CarHomeAppCard");
        try {
            wm.addView(v, lp);
        } catch (RuntimeException e) {
            shot.recycle();
            return null;
        }
        return v;
    }

    /** Cột ảnh (điểm ảnh của ảnh chụp) ứng với mép trái vùng app: vẽ bỏ qua phần cột của hãng, không cắt / sao ảnh. */
    static float srcLeft(Bitmap shot, int appLeft, int screenW) {
        return Math.max(0f, Math.min(shot.getWidth() - 2f, shot.getWidth() * appLeft / (float) screenW));
    }

    /** Đặt ma trận để ảnh chụp (bỏ srcLeft cột đầu) phủ đúng khung rc. */
    static void fit(Matrix m, Bitmap shot, float srcLeft, RectF rc) {
        float sx = rc.width() / (shot.getWidth() - srcLeft), sy = rc.height() / shot.getHeight();
        m.setScale(sx, sy);
        m.postTranslate(rc.left - srcLeft * sx, rc.top);
    }

    /**
     * Chụp màn hình ở LUỒNG PHỤ (2026-11-23): trước đây chụp ngay trên luồng vẽ lúc ngón tay chạm, máy đứng hình
     * vài chục ms nên thẻ hiện trễ rồi nhảy tới ngón tay. Giờ chạm xuống thì bắt đầu chụp nền, có ảnh mới hiện thẻ
     * (onReady chạy trên luồng chính). Ảnh nửa độ phân giải, giữ nguyên (không cắt, không sao chép thêm).
     * Mọi hàm trừ phần chụp đều gọi trên luồng chính.
     */
    static final class Shot {
        private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
        private Bitmap bmp;
        private boolean ready, dropped;
        private final Runnable onReady;

        private Shot(Runnable onReady) { this.onReady = onReady; }

        static Shot start(Context c, Runnable onReady) {
            DisplayMetrics dm = new DisplayMetrics();
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            final int w = dm.widthPixels / 2, h = dm.heightPixels / 2;
            final Shot s = new Shot(onReady);
            Thread th = new Thread(() -> {
                final Bitmap b = screenshot(w, h);
                MAIN.post(() -> {
                    if (s.dropped) { if (b != null) b.recycle(); return; }
                    s.bmp = b;
                    s.ready = true;
                    if (s.onReady != null) s.onReady.run();
                });
            }, "CarHomeShot");
            th.setPriority(Thread.MAX_PRIORITY);
            th.start();
            return s;
        }

        boolean ready() { return ready && !dropped; }

        /** Lấy ảnh (người lấy chịu trách nhiệm giải phóng); null nếu chưa có / chụp lỗi. */
        Bitmap take() {
            Bitmap b = dropped ? null : bmp;
            bmp = null;
            dropped = true;
            return b;
        }

        /** Không cần nữa: giải phóng ảnh (kể cả ảnh tới muộn). */
        void drop() {
            dropped = true;
            if (bmp != null) { bmp.recycle(); bmp = null; }
        }
    }

    static Bitmap screenshot(int w, int h) {
        try {
            return (Bitmap) Class.forName("android.view.SurfaceControl").getMethod("screenshot", int.class, int.class)
                    .invoke(null, w, h);
        } catch (Throwable e) {
            Log.w(TAG, "không chụp được màn hình: " + e);
            return null;
        }
    }

    void drag(float dy, float dx) {
        if (mode != 0) return;
        this.dy = dy;
        this.dx = dx;
        invalidate();
    }

    /**
     * commit: true = đang về Car Home. vy: tốc độ ngón tay lúc thả (điểm ảnh/giây, dương = lên).
     * Về Car Home (2026-11-23): thẻ bay tiếp theo đà ngón tay, thời gian tính sao cho tốc độ lúc đầu khớp tốc độ
     * ngón tay (đường cong chậm dần bậc 3 có độ dốc đầu = 3 × quãng / thời gian) — vuốt nhanh thì thẻ đi nhanh, không
     * bị hãm lại ở 0,3 giây cố định.
     */
    void release(boolean commit, float vy) {
        if (mode != 0) return;
        mode = commit ? 1 : 2;
        animStart = SystemClock.uptimeMillis();
        fromP = progress(dy);
        fromDy = dy;
        fromDx = dx;
        if (commit) {
            float v = Math.max(0f, vy);
            toDy = Math.min(app.height() * 0.5f, Math.max(dy, app.height() * 0.2f) + v * 0.06f);
            float dist = Math.abs(toDy - fromDy) + app.height() * 0.1f; // + phần thu nhỏ còn lại
            commitMs = v > 1f ? (long) Math.max(COMMIT_MIN_MS, Math.min(COMMIT_MAX_MS, 3000f * dist / v)) : COMMIT_MAX_MS;
        }
        invalidate();
    }

    private float progress(float dy) { return Math.min(1f, dy / (app.height() * 0.6f)); }

    private static float ease(float t) { return 1f - (1f - t) * (1f - t) * (1f - t); }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float p01, cdy = dy, cdx = dx, cardAlpha = 1f, bgAlpha, extraShrink = 0f;
        boolean done = false;
        if (mode == 0) {
            p01 = progress(dy);
            bgAlpha = Math.min(1f, 0.35f + p01 * 1.3f);
        } else if (mode == 2) { // huỷ: trở lại đầy màn hình
            float t = Math.min(1f, (now - animStart) / (float) CANCEL_MS), e = ease(t);
            p01 = fromP * (1 - e);
            cdy = fromDy * (1 - e);
            cdx = fromDx * (1 - e);
            bgAlpha = (1 - e) * Math.min(1f, 0.35f + fromP * 1.3f);
            done = t >= 1f;
        } else {
            // Về Car Home: thẻ thu nhỏ, bay tiếp theo đà, mờ đi. Nền giả bắt đầu mờ khi thẻ đã đi được nửa đường VÀ
            // Car Home thật đã vẽ xong bên dưới (không còn hai hiệu ứng nối đuôi nhau như trước).
            float t = Math.min(1f, (now - animStart) / (float) commitMs), e = ease(t);
            p01 = fromP + (1f - fromP) * e;
            cdy = fromDy + (toDy - fromDy) * e;
            cdx = fromDx * (1 - e);
            extraShrink = 0.25f * e;
            cardAlpha = 1f - e;
            if (bgFadeStart < 0 && t >= 0.5f
                    && (MainActivity.homeShownMs() >= 34 || now - animStart > HOME_WAIT_MAX_MS)) bgFadeStart = now;
            bgAlpha = bgFadeStart < 0 ? 1f : Math.max(0f, 1f - (now - bgFadeStart) / (float) FADE_BG_MS);
            done = t >= 1f && bgFadeStart >= 0 && bgAlpha <= 0f;
        }
        // nền Car Home phía sau (vẽ theo hệ 720 điểm cao) + lớp tối nhẹ cho nổi thẻ
        if (bgAlpha > 0) {
            float H = getHeight(), sc = H / 720f;
            c.save();
            c.scale(sc, sc);
            theme.drawBackdrop(c, getWidth() / sc, Math.round(255 * bgAlpha));
            c.restore();
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (bgAlpha * 0x40) << 24));
            c.drawRect(0, 0, getWidth(), getHeight(), p);
        }
        // thẻ app
        float s = (1f - 0.45f * p01) * (1f - extraShrink);
        float w = app.width() * s, h = app.height() * s;
        float cx = app.centerX() + cdx * 0.35f, cy = app.centerY() - cdy * 0.75f;
        cy = Math.max(h / 2 + 12 * k, cy);
        rc.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        float rad = 40 * k * Math.min(1f, p01 * 3f + extraShrink * 4f);
        if (cardAlpha > 0.01f) {
            p.setStyle(Paint.Style.FILL); // bóng mềm dưới thẻ
            p.setColor((int) (0x55 * cardAlpha * Math.min(1f, p01 * 3f)) << 24);
            c.drawRoundRect(rc.left + 6 * k, rc.top + 14 * k, rc.right + 6 * k, rc.bottom + 18 * k, rad, rad, p);
            fit(m, shot, srcLeft, rc);
            cardPaint.getShader().setLocalMatrix(m);
            cardPaint.setAlpha(Math.round(255 * cardAlpha));
            c.drawRoundRect(rc, rad, rad, cardPaint);
        }
        if (done) { remove(); return; }
        if (mode != 0) postInvalidateOnAnimation();
    }

    private void remove() {
        if (removed) return;
        removed = true;
        post(new Runnable() {
            @Override public void run() {
                try { wm.removeViewImmediate(AppCardOverlay.this); } catch (RuntimeException ignored) { }
                shot.recycle();
            }
        });
    }
}
