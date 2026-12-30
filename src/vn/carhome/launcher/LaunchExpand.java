// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Ô bung ra toàn màn hình RỒI mới mở app (2026-11-23, người dùng yêu cầu).
 *
 * Trước đây chạm ô là mở app ngay với hiệu ứng phóng to của hệ thống: hệ thống vừa phóng cửa sổ vừa khởi động app (app
 * nặng như SmartTube) cùng lúc, hai việc giành CPU nên hiệu ứng khựng. Giờ: Car Home tự vẽ một tấm màu nền có biểu tượng
 * app bung từ đúng ô vừa chạm ra kín màn hình (~0,26 giây, chỉ một hình chữ nhật bo góc + một biểu tượng, vẽ bằng GPU),
 * trong lúc đó chưa mở gì cả; bung xong mới gọi mở app (app hiện dần nhẹ đè lên tấm này). App mở chậm hơn đúng thời
 * gian bung, nhưng hiệu ứng mượt. Tấm nằm trên cùng cửa sổ Car Home, chặn chạm khi đang hiện (không bấm đúp được),
 * và được thu lại khi Car Home bị che hẳn (onStop) hoặc hiện lại (onResume).
 */
final class LaunchExpand extends View {
    private static final long MS = 260;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF from = new RectF(), cur = new RectF();
    private float fromRad, t;
    private int color;
    private Drawable icon;
    private float iconFrom, iconTo;
    private ValueAnimator anim;

    LaunchExpand(Context c) {
        super(c);
        setVisibility(INVISIBLE); // INVISIBLE (không phải GONE) để vẫn được đo kích thước; không nhận chạm khi ẩn
    }

    /**
     * Bung từ khung screenRect (toạ độ màn hình) ra kín cửa sổ, xong thì chạy then (luồng chính).
     * radius: bo góc của ô lúc đầu (điểm ảnh); iconPx: cỡ biểu tượng lúc đầu.
     */
    void start(Rect screenRect, float radius, int color, Drawable icon, float iconPx, final Runnable then) {
        if (!Features.on(getContext(), Features.LAUNCH_FX)) { then.run(); return; } // tắt trong Cài đặt: mở app ngay
        reset();
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        from.set(screenRect.left - loc[0], screenRect.top - loc[1], screenRect.right - loc[0], screenRect.bottom - loc[1]);
        fromRad = radius;
        this.color = color;
        this.icon = icon == null ? null : icon.getConstantState() != null ? icon.getConstantState().newDrawable().mutate() : icon;
        iconFrom = iconPx;
        iconTo = Math.min(getWidth(), getHeight()) * 0.2f;
        t = 0f;
        setVisibility(VISIBLE);
        anim = ValueAnimator.ofFloat(0f, 1f).setDuration(MS);
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
        // CỐ Ý (chủ xe chốt, nhắc lại 30/11): ô bung chạy XONG rồi mới mở app — CPU xe yếu, chạy song song thì giật. Đừng đổi.
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (!cancelled) post(then); // khung cuối (kín màn hình) đã vẽ xong rồi mới mở app
            }
        });
        anim.start();
    }

    /** Thu tấm lại (ẩn), huỷ hiệu ứng đang chạy. */
    void reset() {
        if (anim != null) { anim.cancel(); anim = null; }
        icon = null;
        if (getVisibility() != INVISIBLE) setVisibility(INVISIBLE);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        cur.set(from.left * (1 - t), from.top * (1 - t),
                from.right + (w - from.right) * t, from.bottom + (h - from.bottom) * t);
        float rad = fromRad * (1 - t);
        fill.setColor(color);
        fill.setAlpha(Math.round(255 * Math.min(1f, 0.55f + t * 1.5f))); // ô kính trong → tấm đặc
        c.drawRoundRect(cur, rad, rad, fill);
        if (icon != null) {
            float s = iconFrom + (iconTo - iconFrom) * t, cx = cur.centerX(), cy = cur.centerY();
            icon.setBounds(Math.round(cx - s / 2), Math.round(cy - s / 2), Math.round(cx + s / 2), Math.round(cy + s / 2));
            icon.setAlpha(255);
            icon.draw(c);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return true; } // đang bung: nuốt chạm
}
