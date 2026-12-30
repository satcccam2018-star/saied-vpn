// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Kéo đổi cỡ CarPlay (2026-11-25) và ô YouTube (2026-11-26), chủ xe yêu cầu: lớp phủ trong suốt nằm TRÊN cả hai khung.
 *  - Tay nắm: thanh dọc bo tròn ở mép phải khung CarPlay (chạm vùng quanh mép phải ±30 px). Chỗ khác: lớp phủ không nhận
 *    chạm (CarPlay / màn hình chính bên dưới nhận như thường).
 *  - Đang kéo: hiện KHUNG MỜ đúng chỗ của nấc gần ngón tay nhất (nhỏ / vừa / toàn màn hình), khung trượt mượt giữa các nấc.
 *  - Thả tay: khung CarPlay vào đúng chỗ khung mờ; màn hình mờ đi + vòng loading cho tới khi CarPlay hiện lại đúng cỡ.
 * Vòng loading chạy 60 khung/giây: hai cung vẽ SẴN một lần (lớp phần cứng), chuyển động chỉ là xoay View (ObjectAnimator
 * "rotation") → mỗi khung hình chỉ ghép lớp trên GPU, không vẽ lại gì trên luồng chính.
 */
final class CarPlayResizer extends FrameLayout {
    interface Host {
        /** Khung CarPlay hiện tại (điểm ảnh) hoặc null nếu không cho kéo (khung đóng / kiểu "Hai nửa"). */
        Rect currentFrame();
        /** Khung CarPlay đang mở ở bất kỳ kiểu nào (để đặt nút ✕), null nếu đóng. */
        Rect currentFrameAny();
        Rect frameFor(int snap);
        /** Điểm ngón tay phải tới để chọn nấc này (mặc định: mép phải khung nấc đó). */
        default float anchorFor(int snap, Rect frame) { return frame.right; }
        int currentSnap();
        void onSnap(int snap);
        /** Khung bản đồ đang hiện (điểm ảnh) hoặc null. */
        Rect mapFrame();
        void closeCarPlay();
        void closeMap();
        /** Khung thứ hai kéo bằng tay nắm ở mép TRÁI (ô YouTube cột phải khi CarPlay mở bên trái), null nếu không có. */
        default Rect currentFrame2() { return null; }
        default Rect frameFor2(int snap) { return null; }
        default int currentSnap2() { return 0; }
        default void onSnap2(int snap) { }
    }

    /** Đang kéo tay nắm mép trái (khung thứ hai). */
    private boolean drag2;

    private Rect frameOf(int snap) { return drag2 ? host.frameFor2(snap) : host.frameFor(snap); }

    // ---------- nút ✕ (2026-11-25, chủ xe yêu cầu): chạm đâu trên màn hình thì hiện ✕ ở góc khung CarPlay (góc trên phải)
    // và khung bản đồ (góc trên TRÁI — góc phải là nút "Tối/Sáng" của bản đồ); 3,5 giây không chạm thì mờ đi. ----------
    private static final long X_SHOW_MS = 3500, X_FADE_MS = 250;
    private long pokeAt = -1;
    private boolean xTapping;

    private float xAlpha() {
        if (pokeAt < 0) return 0;
        long t = SystemClock.uptimeMillis() - pokeAt;
        if (t < X_FADE_MS) return t / (float) X_FADE_MS;
        if (t < X_SHOW_MS) return 1;
        if (t < X_SHOW_MS + X_FADE_MS) return 1 - (t - X_SHOW_MS) / (float) X_FADE_MS;
        return 0;
    }

    private void poke() {
        boolean wasShown = xAlpha() > 0.5f;
        pokeAt = wasShown ? SystemClock.uptimeMillis() - X_FADE_MS : SystemClock.uptimeMillis(); // đang hiện: giữ nguyên, chỉ gia hạn
        removeCallbacks(fadeOut);
        postDelayed(fadeOut, X_SHOW_MS);
        postInvalidateOnAnimation();
    }

    private final Runnable fadeOut = this::postInvalidateOnAnimation;

    /** Tâm nút ✕ của CarPlay / bản đồ, null nếu khung không hiện. */
    private float[] cpX() {
        Rect f = host.currentFrameAny();
        return f == null ? null : new float[]{f.right - 34 * d, f.top + 34 * d};
    }

    private float[] mapX() {
        Rect f = host.mapFrame();
        return f == null ? null : new float[]{f.left + 34 * d, f.top + 34 * d};
    }

    private static boolean near(float[] c, MotionEvent e, float r) {
        return c != null && Math.hypot(e.getX() - c[0], e.getY() - c[1]) <= r;
    }

    private void drawX(Canvas c, float[] at, float a) {
        if (at == null) return;
        float r = 24 * d;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Math.round(0xD9 * a) << 24); // nền tối
        c.drawCircle(at[0], at[1], r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * d);
        p.setColor((Math.round(0x66 * a) << 24) | 0xFFFFFF);
        c.drawCircle(at[0], at[1], r, p);
        p.setStrokeWidth(3.2f * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor((Math.round(0xFF * a) << 24) | 0xFFFFFF);
        float q = 8.5f * d;
        c.drawLine(at[0] - q, at[1] - q, at[0] + q, at[1] + q, p);
        c.drawLine(at[0] + q, at[1] - q, at[0] - q, at[1] + q, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    private static final String[] NAMES = {"Nhỏ", "Vừa", "Toàn màn hình"};
    private final Host host;
    private final float d; // điểm ảnh / dp thiết kế (theo HomeView.designScale)
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean dragging, loading;
    private float fingerX;
    private int target = -1;
    private final RectF ghost = new RectF(), ghostFrom = new RectF(), ghostTo = new RectF();
    private long ghostAt;
    private int accent = 0xFF7FD8C4;

    // màn chờ
    private final View dim;
    private final View ringA, ringB;
    private final TextView label;
    private ObjectAnimator spinA, spinB;
    private long loadingSince;

    CarPlayResizer(Context c, Host h, float scale) {
        super(c);
        host = h;
        d = scale;
        setWillNotDraw(false);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Theme.regular());

        dim = new Dim(c);
        dim.setAlpha(0f);
        dim.setVisibility(GONE);
        addView(dim, new LayoutParams(-1, -1));
        ringA = new Ring(c, 1f, 0.30f);
        ringB = new Ring(c, 0.70f, 0.18f);
        for (View v : new View[]{ringA, ringB}) {
            v.setLayerType(LAYER_TYPE_HARDWARE, null); // vẽ một lần, sau đó chỉ xoay lớp
            v.setVisibility(GONE);
            addView(v, new LayoutParams(Math.round(120 * d), Math.round(120 * d)));
        }
        label = new TextView(c);
        label.setTextColor(0xE6FFFFFF);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24 * d);
        label.setTypeface(Theme.regular());
        label.setGravity(Gravity.CENTER);
        label.setVisibility(GONE);
        addView(label, new LayoutParams(-2, -2));
    }

    void setAccent(int a) { accent = a; ((Ring) ringA).color = a; ((Ring) ringB).color = a; ringA.invalidate(); ringB.invalidate(); }

    boolean loading() { return loading; }

    // ---------- tay nắm + kéo ----------
    private RectF handleRect(Rect f) {
        float cy = f.exactCenterY(), hw = 5 * d, hh = 54 * d;
        // tay nắm nằm đè lên khe giữa khung và mép (nấc toàn màn hình: sát trong mép khung)
        float cx = Math.min(f.right + 1 * d, getWidth() - 8 * d);
        return new RectF(cx - hw, cy - hh, cx + hw, cy + hh);
    }

    private boolean onHandle(MotionEvent e) {
        Rect f = host.currentFrame();
        if (f == null) return false;
        float cy = f.exactCenterY();
        return Math.abs(e.getX() - f.right) <= 34 * d && Math.abs(e.getY() - cy) <= 120 * d;
    }

    private static final float EDGE2 = 44;

    private RectF handleRect2(Rect f) {
        float cy = f.exactCenterY(), hw = 5 * d, hh = 54 * d;
        float cx = Math.max(f.left - 1 * d, EDGE2 * d); // toàn màn hình: tránh dải vuốt "Quay lại" 24 dp ở mép trái
        return new RectF(cx - hw, cy - hh, cx + hw, cy + hh);
    }

    private boolean onHandle2(MotionEvent e) {
        Rect f = host.currentFrame2();
        if (f == null) return false;
        return Math.abs(e.getX() - Math.max(f.left, EDGE2 * d)) <= 30 * d && Math.abs(e.getY() - f.exactCenterY()) <= 120 * d;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (loading) return true; // đang chờ CarPlay hiện lại: chặn chạm
        int a = e.getActionMasked();
        if (xTapping) { // đang chạm nút ✕: nuốt tới lúc nhấc tay
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) xTapping = false;
            return true;
        }
        if (a == MotionEvent.ACTION_DOWN) {
            if (xAlpha() > 0.4f) {
                float hr = 40 * d; // vùng chạm rộng hơn nút
                if (near(cpX(), e, hr)) { xTapping = true; pokeAt = -1; invalidate(); host.closeCarPlay(); return true; }
                if (near(mapX(), e, hr)) { xTapping = true; pokeAt = -1; invalidate(); host.closeMap(); return true; }
            }
            boolean h1 = onHandle(e), h2 = onHandle2(e);
            if (!h1 && !h2) { poke(); return false; } // không phải tay nắm: hiện nút ✕, chạm vẫn đi xuống lớp dưới
            if (h1 && h2) { // hai tay nắm sát nhau (CarPlay nhỏ + YouTube vừa): lấy cái gần ngón tay hơn
                Rect f1 = host.currentFrame(), f2 = host.currentFrame2();
                h2 = Math.abs(e.getX() - f2.left) < Math.abs(e.getX() - f1.right);
            }
            drag2 = h2;
            dragging = true;
            fingerX = e.getX();
            target = drag2 ? host.currentSnap2() : host.currentSnap();
            Rect r = frameOf(target);
            if (r == null) { dragging = false; return false; }
            ghost.set(r); ghostFrom.set(r); ghostTo.set(r);
            ghostAt = 0;
            getParent().requestDisallowInterceptTouchEvent(true);
            invalidate();
            return true;
        }
        if (!dragging) return false;
        switch (a) {
            case MotionEvent.ACTION_MOVE:
                fingerX = e.getX();
                int t = nearest(fingerX);
                Rect tr = frameOf(t);
                if (t != target && tr != null) { // trượt khung mờ sang nấc mới
                    target = t;
                    ghostFrom.set(ghost);
                    ghostTo.set(tr);
                    ghostAt = SystemClock.uptimeMillis();
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                invalidate();
                if (drag2) { if (target >= 0 && target != host.currentSnap2()) host.onSnap2(target); }
                else if (target >= 0 && target != host.currentSnap()) host.onSnap(target);
                return true;
            default:
                dragging = false;
                invalidate();
                return true;
        }
    }

    /** Nấc có mép phải gần ngón tay nhất. */
    private int nearest(float x) {
        int best = 0;
        float bd = Float.MAX_VALUE;
        for (int s = 0; s < 3; s++) {
            Rect fr = frameOf(s);
            if (fr == null) continue; // nấc không dùng được lúc này (vd ô YouTube "vừa" khi CarPlay ở nấc vừa)
            float dd = Math.abs((drag2 ? fr.left : host.anchorFor(s, fr)) - x); // tay nắm mép trái: so mép trái
            if (dd < bd) { bd = dd; best = s; }
        }
        return best;
    }

    @Override protected void onDraw(Canvas c) {
        if (loading) return;
        float xa = dragging ? 0 : xAlpha();
        if (xa > 0) {
            drawX(c, cpX(), xa);
            drawX(c, mapX(), xa);
            if (xa < 1) postInvalidateOnAnimation(); // đang hiện dần / mờ dần
        }
        Rect f = host.currentFrame(), f2 = host.currentFrame2();
        if (f == null && f2 == null) return;
        if (!dragging) {
            if (f != null) drawHandle(c, handleRect(f), false);
            if (f2 != null) drawHandle(c, handleRect2(f2), false);
            return;
        }
        if (drag2 ? f2 == null : f == null) return;
        {
            // khung mờ: trượt mượt (150 ms) giữa các nấc
            float k = ghostAt == 0 ? 1 : Math.min(1, (SystemClock.uptimeMillis() - ghostAt) / 150f);
            k = 1 - (1 - k) * (1 - k);
            ghost.set(lerp(ghostFrom.left, ghostTo.left, k), lerp(ghostFrom.top, ghostTo.top, k),
                    lerp(ghostFrom.right, ghostTo.right, k), lerp(ghostFrom.bottom, ghostTo.bottom, k));
            float rad = 30 * d;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor((accent & 0xFFFFFF) | 0x2E000000);
            c.drawRoundRect(ghost, rad, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * d);
            p.setColor((accent & 0xFFFFFF) | 0xE6000000);
            c.drawRoundRect(ghost, rad, rad, p);
            // tên nấc ở giữa khung mờ
            tp.setTextSize(30 * d);
            tp.setColor(0xF2FFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x99000000);
            float tw = tp.measureText(NAMES[target]) + 48 * d;
            RectF chip = new RectF(ghost.centerX() - tw / 2, ghost.centerY() - 30 * d, ghost.centerX() + tw / 2, ghost.centerY() + 30 * d);
            c.drawRoundRect(chip, 30 * d, 30 * d, p);
            c.drawText(NAMES[target], ghost.centerX(), ghost.centerY() + 10 * d, tp);
            // tay nắm đi theo ngón tay
            RectF h = drag2 ? handleRect2(f2) : handleRect(f);
            h.offset(fingerX - h.centerX(), 0);
            drawHandle(c, h, true);
            if (k < 1) postInvalidateOnAnimation();
        }
    }

    private void drawHandle(Canvas c, RectF h, boolean active) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x80000000); // viền tối cho nổi trên cả hình CarPlay sáng
        RectF o = new RectF(h);
        o.inset(-2.5f * d, -2.5f * d);
        c.drawRoundRect(o, o.width() / 2, o.width() / 2, p);
        p.setColor(active ? accent : 0xE6FFFFFF);
        c.drawRoundRect(h, h.width() / 2, h.width() / 2, p);
    }

    private static float lerp(float a, float b, float k) { return a + (b - a) * k; }

    // ---------- màn chờ ----------
    /** Thả tay: màn mờ đi + vòng loading ở giữa khung mới. */
    void startLoading(Rect frame) {
        loading = true;
        loadingSince = SystemClock.uptimeMillis();
        invalidate();
        ((Dim) dim).frame.set(frame);
        dim.invalidate();
        dim.setVisibility(VISIBLE);
        dim.animate().cancel();
        dim.animate().alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
        int s = Math.round(120 * d);
        for (View v : new View[]{ringA, ringB}) {
            v.setTranslationX(frame.exactCenterX() - s / 2f);
            v.setTranslationY(frame.exactCenterY() - s / 2f - 20 * d);
            v.setAlpha(0f);
            v.setScaleX(0.8f);
            v.setScaleY(0.8f);
            v.setVisibility(VISIBLE);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
        }
        if (spinA != null) spinA.cancel(); // bật lại ngay sau khi tắt: không để vòng xoay cũ chạy mồ côi mãi
        if (spinB != null) spinB.cancel();
        spinA = spin(ringA, 0, 360, 1100);
        spinB = spin(ringB, 360, 0, 1600); // vòng trong quay ngược, chậm hơn
        label.setText("Đang đổi cỡ CarPlay…");
        label.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        label.setTranslationX(frame.exactCenterX() - label.getMeasuredWidth() / 2f);
        label.setTranslationY(frame.exactCenterY() + s / 2f + 4 * d);
        label.setAlpha(0f);
        label.setVisibility(VISIBLE);
        label.animate().alpha(1f).setDuration(260).start();
    }

    void setLoadingText(String t) { if (loading) label.setText(t); }

    long loadingMs() { return loading ? SystemClock.uptimeMillis() - loadingSince : 0; }

    /** CarPlay đã hiện lại (hoặc hết giờ chờ): màn sáng lại. */
    void stopLoading() {
        if (!loading) return;
        loading = false;
        dim.animate().cancel();
        dim.animate().alpha(0f).setDuration(260).withEndAction(() -> dim.setVisibility(GONE)).start();
        for (View v : new View[]{ringA, ringB, label}) {
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(200).withEndAction(() -> v.setVisibility(GONE)).start();
        }
        postDelayed(() -> { if (!loading) { if (spinA != null) spinA.cancel(); if (spinB != null) spinB.cancel(); } }, 260);
        invalidate();
    }

    private static ObjectAnimator spin(View v, float from, float to, long ms) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ROTATION, from, to);
        a.setDuration(ms);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setInterpolator(new LinearInterpolator());
        a.start();
        return a;
    }

    /** Màn mờ cả màn hình + khung CarPlay mới tô kín (che chữ của khung cũ bên dưới) có viền màu nhấn nhạt. */
    private final class Dim extends View {
        final RectF frame = new RectF();
        private final Paint dp = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dim(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(0xB8000000);
            if (frame.isEmpty()) return;
            float rad = 30 * d;
            dp.setStyle(Paint.Style.FILL);
            dp.setColor(0xFF0B0E12);
            c.drawRoundRect(frame, rad, rad, dp);
            dp.setStyle(Paint.Style.STROKE);
            dp.setStrokeWidth(2 * d);
            dp.setColor((accent & 0xFFFFFF) | 0x55000000);
            c.drawRoundRect(frame, rad, rad, dp);
        }
    }

    /** Một cung chuyển màu (đuôi mờ → đầu sáng), vẽ một lần vào lớp phần cứng. */
    private static final class Ring extends View {
        private final float size, sweepFrac;
        private final Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
        int color = 0xFF7FD8C4;

        Ring(Context c, float size, float sweepFrac) {
            super(c);
            this.size = size;
            this.sweepFrac = sweepFrac;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2 * size, stroke = Math.max(5, r * 0.15f);
            float cx = w / 2, cy = h / 2;
            RectF o = new RectF(cx - r + stroke, cy - r + stroke, cx + r - stroke, cy + r - stroke);
            // rãnh mờ
            rp.setShader(null);
            rp.setStyle(Paint.Style.STROKE);
            rp.setStrokeWidth(stroke);
            rp.setColor(0x33FFFFFF);
            if (size == 1f) c.drawOval(o, rp);
            // cung: đuôi mờ dần → đầu màu nhấn (vẽ thành nhiều đoạn, alpha tăng dần)
            float sweep = 360 * (sweepFrac + (size == 1f ? 0.45f : 0.35f));
            int n = 36;
            rp.setStrokeCap(Paint.Cap.BUTT);
            for (int i = 0; i < n; i++) {
                float f = (i + 1) / (float) n;
                rp.setColor((color & 0x00FFFFFF) | (Math.round(255 * f * f) << 24));
                c.drawArc(o, -sweep + sweep * i / n, sweep / n + 0.6f, false, rp);
            }
            rp.setStrokeCap(Paint.Cap.ROUND);
            rp.setColor(color);
            c.drawArc(o, -2, 1.5f, false, rp); // đầu cung tròn
            // chấm sáng ở đầu cung
            rp.setShader(null);
            rp.setStyle(Paint.Style.FILL);
            rp.setColor(0xFFFFFFFF);
            float rr = (o.width()) / 2;
            c.drawCircle(cx + rr, cy, stroke * 0.42f, rp);
        }
    }
}
