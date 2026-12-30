// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;

/**
 * Dải mép dưới (cửa sổ trong suốt cao 24 dp do BackGestureService thêm) kiêm THANH HOME (2026-11-22, người dùng yêu cầu):
 *
 * - Trong app cài thêm (SmartTube, Firefox...): vẽ một thanh nhỏ ở giữa mép dưới như điện thoại đời mới. Vuốt lên từ
 *   đây thì app thu nhỏ thành thẻ chạy theo ngón tay (AppCardOverlay); thả đủ xa / vuốt nhanh thì về Car Home, thả sớm
 *   thì thẻ trở lại như cũ.
 * - Ở Car Home và các app gốc của xe: không có thanh, vuốt lên quá 80 dp thì về Car Home như trước (không thẻ).
 * - Bảng kéo xuống của hãng đang mở thì BackGestureService cho chạm đi xuyên qua dải này (không vào đây).
 * - Tự ẩn (2026-11-22, người dùng yêu cầu): không chạm màn hình 3 giây thì thanh mờ dần rồi ẩn (xem video không bị
 *   vướng); chạm bất kỳ đâu thì hiện lại. Cửa sổ dải bật FLAG_WATCH_OUTSIDE_TOUCH nên nhận ACTION_OUTSIDE mỗi khi ngón
 *   tay chạm xuống chỗ khác (Android không cho biết toạ độ, chỉ báo là có chạm). Thanh ẩn vẫn vuốt lên được như thường.
 */
final class HomeBar extends View {
    interface Host {
        boolean panelOpen();
        void goHome(boolean withCard);
        /** Chạm giữ thanh dưới ~0,5 giây: mở đa nhiệm nhẹ (RecentsPanel). */
        void openRecents();
    }

    private static final long HOLD_MS = 550;
    private final Runnable hold = new Runnable() {
        @Override public void run() {
            if (fired) return;
            fired = true; // không về Car Home nữa cho lần chạm này
            if (shot != null) { shot.drop(); shot = null; }
            if (card != null) { card.release(false, 0); card = null; }
            invalidate();
            if (!host.panelOpen()) host.openRecents();
        }
    };

    private final Host host;
    private final float d, trigger;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean showBar;
    private static final long IDLE_MS = 3000;
    private float shown;                       // độ hiện của thanh 0..1
    private android.animation.ValueAnimator fade;
    private final Runnable hide = new Runnable() { @Override public void run() { fadeTo(0f, 450); } };
    // Hẹn giờ riêng: View.postDelayed bị hoãn theo nhịp vẽ của cửa sổ (đo trên máy ảo: 3 giây thành ~5 giây).
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());

    private float x0, y0;
    private boolean fired;
    private AppCardOverlay card;
    private AppCardOverlay.Shot shot;          // ảnh đang chụp ở luồng phụ (chưa có thẻ)
    private float lastDy, lastDx;
    private VelocityTracker vt;

    HomeBar(Context c, Host h, float density, float triggerPx) {
        super(c);
        host = h;
        d = density;
        trigger = triggerPx;
    }

    /** Bật / tắt thanh (chỉ bật trong app cài thêm). Bật thì hiện ngay rồi tự ẩn nếu không ai chạm. */
    void setShowBar(boolean s) {
        if (s == showBar) return;
        showBar = s;
        timer.removeCallbacks(hide);
        if (fade != null) fade.cancel();
        shown = 0f;
        if (s) wake();
        invalidate();
    }

    /** Có chạm màn hình: hiện thanh và hẹn ẩn sau 3 giây. */
    void wake() {
        if (!showBar) return;
        timer.removeCallbacks(hide);
        timer.postDelayed(hide, IDLE_MS);
        if (shown < 1f) fadeTo(1f, 160);
    }

    private void fadeTo(float target, long ms) {
        if (fade != null) fade.cancel();
        fade = android.animation.ValueAnimator.ofFloat(shown, target);
        fade.setDuration(ms);
        fade.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                shown = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        fade.start();
    }

    /** Ảnh chụp đã có (luồng chính): hiện thẻ tại vị trí ngón tay hiện tại. */
    private void onShot() {
        AppCardOverlay.Shot s = shot;
        if (s == null || !s.ready()) return;
        shot = null;
        Bitmap b = s.take();
        if (b == null || host.panelOpen()) { if (b != null) b.recycle(); return; } // chụp lỗi → kiểu cũ
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        card = AppCardOverlay.show(getContext(), b, loc[0]);
        if (card != null) card.drag(Math.max(0, lastDy), lastDx);
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (shot != null) { shot.drop(); shot = null; }
        timer.removeCallbacks(hide);
        timer.removeCallbacks(hold);
        if (fade != null) fade.cancel();
        super.onDetachedFromWindow();
    }

    boolean showsBar() { return showBar; }

    @Override protected void onDraw(Canvas c) {
        if (!showBar || card != null || shown < 0.01f) return; // đang kéo thẻ thì thanh nằm trong ảnh chụp rồi
        float w = 200 * d, h = 6 * d, cx = getWidth() / 2f, cy = getHeight() - 9 * d;
        r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        p.setStyle(Paint.Style.FILL);
        p.setColor(((int) (0xE6 * shown) << 24) | 0xFFFFFF);
        c.drawRoundRect(r, h / 2, h / 2, p);
        p.setStyle(Paint.Style.STROKE); // viền tối mảnh để thấy được cả trên nền trắng
        p.setStrokeWidth(Math.max(1f, d));
        p.setColor((int) (0x59 * shown) << 24);
        c.drawRoundRect(r, h / 2, h / 2, p);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE: // chạm ở chỗ khác trên màn hình
                wake();
                return false;
            case MotionEvent.ACTION_DOWN:
                wake();
                x0 = e.getRawX();
                y0 = e.getRawY();
                fired = false;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                lastDy = lastDx = 0;
                if (shot != null) { shot.drop(); shot = null; }
                timer.removeCallbacks(hold);
                if (!BuildConfig.LITE) timer.postDelayed(hold, HOLD_MS); // bản chia sẻ: không có đa nhiệm
                if (showBar && !host.panelOpen()) {
                    // Chụp ở luồng phụ, không làm đứng hình; có ảnh (thường sau vài chục ms) mới hiện thẻ tại đúng chỗ
                    // ngón tay đang kéo. Chụp lỗi thì dùng kiểu vuốt cũ (không thẻ).
                    shot = AppCardOverlay.Shot.start(getContext(), this::onShot);
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (vt != null) vt.addMovement(e);
                float dy = y0 - e.getRawY(), dx = e.getRawX() - x0;
                lastDy = dy;
                lastDx = dx;
                if (Math.abs(dy) > 14 * d || Math.abs(dx) > 14 * d) timer.removeCallbacks(hold); // đã vuốt: không phải giữ
                if (fired && card == null && shot == null) return true;
                if (card != null) { card.drag(Math.max(0, dy), dx); return true; }
                if (shot != null) return true; // đang chụp: chờ ảnh để hiện thẻ
                if (!fired && dy >= trigger && dy > Math.abs(dx) * 1.5f) {
                    fired = true;
                    if (!host.panelOpen()) host.goHome(false);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                timer.removeCallbacks(hold);
                if (card != null || shot != null) {
                    float dy = y0 - e.getRawY(), vy = 0;
                    if (vt != null) {
                        vt.addMovement(e);
                        vt.computeCurrentVelocity(1000);
                        vy = -vt.getYVelocity(); // dương = vuốt lên
                    }
                    boolean commit = e.getActionMasked() == MotionEvent.ACTION_UP
                            && (dy >= trigger || (vy > 900 * d && dy > 16 * d));
                    if (card != null) {
                        if (commit) host.goHome(true);
                        card.release(commit, vy);
                        card = null;
                    } else { // thả trước khi ảnh kịp có: về Car Home kiểu cũ (hiệu ứng cửa sổ của hệ thống)
                        shot.drop();
                        if (commit && !host.panelOpen()) host.goHome(false);
                    }
                    shot = null;
                    invalidate();
                }
                if (vt != null) { vt.recycle(); vt = null; }
                return true;
            }
            default:
                return true;
        }
    }
}
