// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

/**
 * Hiệu ứng vuốt Back kiểu điện thoại đời mới (người dùng gửi video mẫu 2026-11-23):
 * 1) Đang vuốt từ mép trái: mũi tên "‹" trong viên tròn mờ hiện ngay cạnh mép, đúng độ cao ngón tay, to dần và tiến ra
 *    theo quãng vuốt; đủ xa để Back thì mũi tên đổi màu (thả là Back).
 * 2) Thả tay: lấy ảnh màn hình đã chụp sẵn ở luồng phụ lúc chạm mép, Back ngay phía dưới, rồi ảnh chụp thu nhỏ thành thẻ, trượt sang phải, mờ đi
 *    (~0,3 giây) — lộ ra màn hình trước đó. Chụp không được thì chỉ Back như cũ.
 * Hai cửa sổ chỉ tồn tại trong lúc vuốt / lúc thẻ bay đi, không nhận chạm.
 */
final class BackSwipeFx {
    private final Context ctx;
    private final WindowManager wm;
    private final float k;          // điểm ảnh / đơn vị thiết kế 1920
    private Arrow arrow;
    private int edgeLeft;
    private AppCardOverlay.Shot shot;   // chụp sẵn ở luồng phụ ngay lúc chạm mép, để thả tay là có ảnh ngay

    BackSwipeFx(Context c) {
        ctx = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        k = c.getResources().getDisplayMetrics().widthPixels / 1920f;
    }

    /** Bắt đầu vuốt: edgeLeft = mép trái vùng app trên màn hình (điểm ảnh). */
    void begin(int edgeLeft, float y) {
        cancel();
        this.edgeLeft = edgeLeft;
        shot = AppCardOverlay.Shot.start(ctx, null);
        arrow = new Arrow(ctx);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Math.round(180 * k),
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.START | Gravity.TOP;
        lp.x = edgeLeft;
        lp.windowAnimations = 0;
        lp.setTitle("CarHomeBackArrow");
        try { wm.addView(arrow, lp); } catch (RuntimeException e) { arrow = null; }
        if (arrow != null) arrow.set(0, y);
    }

    /** progress 0..1 (1 = đủ xa để Back), y = toạ độ ngón tay trên màn hình. */
    void move(float progress, float y) {
        if (arrow != null) arrow.set(progress, y);
    }

    /** Thả tay. commit = Back; back chạy SAU khi đã chụp ảnh và phủ thẻ lên. */
    void end(boolean commit, Runnable back) {
        Arrow a = arrow;
        arrow = null;
        if (a != null) a.fadeOut(wm);
        AppCardOverlay.Shot s = shot;
        shot = null;
        Bitmap b = s != null && s.ready() ? s.take() : null; // chưa chụp xong thì Back luôn, không chờ
        if (s != null && b == null) s.drop();
        if (!commit) { if (b != null) b.recycle(); return; }
        if (b == null || !ExitCard.show(ctx, wm, b, edgeLeft, k, back)) back.run();
    }

    void cancel() {
        if (shot != null) { shot.drop(); shot = null; }
        if (arrow != null) {
            try { wm.removeViewImmediate(arrow); } catch (RuntimeException ignored) { }
            arrow = null;
        }
    }

    /** Viên tròn mờ có mũi tên "‹", vẽ ở độ cao ngón tay. */
    private final class Arrow extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chevron = new Path();
        private float p, y, alpha = 1f;

        Arrow(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
        }

        void set(float progress, float rawY) {
            p = Math.max(0f, Math.min(1.2f, progress));
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            y = rawY - loc[1];
            invalidate();
        }

        void fadeOut(final WindowManager wm) {
            ValueAnimator a = ValueAnimator.ofFloat(alpha, 0f).setDuration(140);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator v) { alpha = (Float) v.getAnimatedValue(); invalidate(); }
            });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    try { wm.removeViewImmediate(Arrow.this); } catch (RuntimeException ignored) { }
                }
            });
            a.start();
        }

        @Override protected void onDraw(Canvas c) {
            float e = Math.min(1f, p);
            if (e <= 0.02f || alpha <= 0.01f) return;
            boolean ready = p >= 1f;
            float r = (16 + 14 * e) * k;                       // viên to dần
            float cx = (10 + 70 * e) * k;                      // tiến ra theo ngón tay
            int a = Math.round(255 * alpha * Math.min(1f, e * 1.6f));
            fill.setColor(ready ? 0xE6202B44 : 0xB3101420);
            fill.setAlpha(Math.round((ready ? 0xE6 : 0xB3) * alpha * Math.min(1f, e * 1.6f)));
            c.drawCircle(cx, y, r, fill);
            stroke.setStrokeWidth(Math.max(2f, 3.2f * k));
            stroke.setColor(ready ? 0xFF7FE3FF : 0xFFFFFFFF);
            stroke.setAlpha(a);
            float s = r * 0.42f;
            chevron.rewind();
            chevron.moveTo(cx + s * 0.45f, y - s);
            chevron.lineTo(cx - s * 0.55f, y);
            chevron.lineTo(cx + s * 0.45f, y + s);
            c.drawPath(chevron, stroke);
        }
    }

    /** Ảnh màn hình trước khi Back: thu nhỏ còn ~86%, trượt sang phải, bo góc, mờ đi. */
    private static final class ExitCard extends View {
        private static final long MS = 300;
        private final WindowManager wm;
        private final Bitmap shot;
        private final RectF app, rc = new RectF();
        private final float k, srcLeft;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private float t;

        /** shot: ảnh chụp nửa độ phân giải cả màn hình; thẻ giữ và tự giải phóng (kể cả khi trả về false). */
        static boolean show(Context c, final WindowManager wm, Bitmap shot, int appLeft, float k, Runnable back) {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            int W = dm.widthPixels, H = dm.heightPixels;
            final ExitCard v = new ExitCard(c, wm, shot, new RectF(appLeft, 0, W, H), k,
                    AppCardOverlay.srcLeft(shot, appLeft, W));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(W, H,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.windowAnimations = 0;
            lp.setTitle("CarHomeBackCard");
            try {
                wm.addView(v, lp);
            } catch (RuntimeException e) {
                shot.recycle();
                return false;
            }
            back.run(); // màn hình trước hiện ra phía dưới thẻ
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f).setDuration(MS);
            a.setInterpolator(new DecelerateInterpolator(1.4f));
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator x) { v.t = (Float) x.getAnimatedValue(); v.invalidate(); }
            });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    try { wm.removeViewImmediate(v); } catch (RuntimeException ignored) { }
                    v.shot.recycle();
                }
            });
            a.start();
            return true;
        }

        private ExitCard(Context c, WindowManager wm, Bitmap shot, RectF app, float k, float srcLeft) {
            super(c);
            this.srcLeft = srcLeft;
            this.wm = wm;
            this.shot = shot;
            this.app = app;
            this.k = k;
            paint.setShader(new BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas c) {
            float s = 1f - 0.14f * t;
            float w = app.width() * s, h = app.height() * s;
            float cx = app.centerX() + app.width() * 0.32f * t, cy = app.centerY();
            rc.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            float rad = 36 * k * Math.min(1f, t * 3f);
            int a = Math.round(255 * (1f - t * t));
            shadow.setColor(0x66000000);
            shadow.setAlpha(Math.round(0x66 * (1f - t)));
            c.drawRoundRect(rc.left - 6 * k, rc.top + 8 * k, rc.right - 6 * k, rc.bottom + 14 * k, rad, rad, shadow);
            AppCardOverlay.fit(m, shot, srcLeft, rc);
            paint.getShader().setLocalMatrix(m);
            paint.setAlpha(a);
            c.drawRoundRect(rc, rad, rad, paint);
        }
    }
}
