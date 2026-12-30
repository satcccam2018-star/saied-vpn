// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Bảng nhiệt độ / gió khi xoay núm điều hoà (30/11, chủ xe chọn mẫu 3E: kính sáng, nhiệt cam, gió xanh, quạt 4 cánh cong).
 *
 * Hiện đè lên mọi app (cửa sổ Trợ năng, chạm xuyên qua) — kể cả CarPlay / riutube toàn màn hình; bảng gốc của hãng bị AirGuard
 * chặn. Số đổi thì cuộn: TĂNG → số cũ trượt lên, số mới lên từ dưới; GIẢM → ngược lại. Đổi mức gió → cánh quạt xoay một nhịp
 * (90°, 4 cánh nên dừng lại đúng dáng cũ). Hiện 2 giây sau lần đổi cuối (chủ xe chốt 30/11) rồi mờ dần.
 *
 * Đọc điều hoà trên luồng phụ (MainActivity.carBg) 0,4 giây / lần khi màn hình bật; vẽ chỉ khi đang hiện.
 * Thiết kế theo khung 1920x720 (bảng 600x170 ở giữa), co giãn theo màn hình.
 */
final class AirHud extends View {
    private static final String TAG = "CarHomeAirHud";
    private static final long POLL_MS = 400, ROLL_MS = 260, IN_MS = 160, HOLD_MS = 2000, OUT_MS = 300;
    private static final float REF_W = 1920, PW = 600, PH = 170, M = 36, RAD = 40, HALF = 300, NUM_H = 100;
    private static final int T_LABEL = 0xFFC0581A, T_NUM = 0xFFE2661C, W_LABEL = 0xFF1F7FBF, W_NUM = 0xFF2A93D8;

    static volatile boolean active; // đang chạy (AirGuard chỉ chặn bảng hãng khi có bảng này thay)
    private static AirHud current;

    private final float k;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG),
            num = new Paint(Paint.ANTI_ALIAS_FLAG), blade = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path bladePath = new Path();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final PowerManager pm;

    // Giá trị đang hiện / trước đó (cuộn từ cũ sang mới)
    private String tOld = "", tNew = "", wOld = "", wNew = "";
    private int tDir, wDir; // +1 tăng, -1 giảm, 0 không đổi (lần này)
    private long tRoll = -1, wRoll = -1, shownAt = -1, lastChange;
    private float fanAngle; // góc dừng của quạt (cộng 90° mỗi nhịp)

    // Số đọc lần trước (luồng chính)
    private boolean known, lastPower;
    private float lastT;
    private int lastW;
    private volatile boolean polling;

    private AirHud(Context c, float k) {
        super(c);
        this.k = k;
        pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        label.setTypeface(Theme.medium());
        label.setTextSize(18);
        label.setLetterSpacing(0.16f);
        label.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Theme.light());
        num.setTextSize(92);
        num.setTextAlign(Paint.Align.CENTER);
        line.setStyle(Paint.Style.STROKE);
        // Một cánh quạt trong ô 24x24 (tâm 12,12) — cùng đường cong với ảnh mẫu
        bladePath.moveTo(12, 12);
        bladePath.cubicTo(11.2f, 8.6f, 11.9f, 5.2f, 14.6f, 3.6f);
        bladePath.cubicTo(17.1f, 2.2f, 19.6f, 3.9f, 18.9f, 6.6f);
        bladePath.cubicTo(18.3f, 8.9f, 15.6f, 10.6f, 12, 12);
        bladePath.close();
        blade.setShader(new LinearGradient(0, 0, 24, 24, 0xFF5CC6FF, 0xFF1F7FBF, Shader.TileMode.CLAMP));
        setVisibility(GONE);
    }

    /** BackGestureService.startUi: thêm cửa sổ (ẩn) và bắt đầu đọc điều hoà. */
    static AirHud start(Context c) {
        if (current != null) return current;
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float k = Math.max(dm.widthPixels, dm.heightPixels) / REF_W;
        AirHud v = new AirHud(c, k);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.round((PW + 2 * M) * k), Math.round((PH + 2 * M) * k),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        lp.y = Math.round(17 * k); // như ảnh mẫu: hơi thấp hơn giữa, không đè đồng hồ lớn
        try {
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
        } catch (RuntimeException e) {
            Log.w(TAG, "không thêm được bảng điều hoà: " + e);
            return null;
        }
        current = v;
        active = true;
        v.h.post(v.poll);
        return v;
    }

    void remove() {
        active = false;
        current = null;
        h.removeCallbacksAndMessages(null);
        try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(this); }
        catch (RuntimeException ignored) { }
    }

    // ---- Đọc điều hoà (rà vòng lặp 30/11) ----
    // Có AirGuard (bình thường): launcher hãng gọi mở bảng điều hoà = CHỈ khi người xoay núm / bấm nút điều hoà (cờ displaypop
    // của xe). AirGuard chặn và báo armed() → đọc nhanh 0,15 s trong 2,5 s rồi thôi; ngoài lúc đó chỉ đọc chậm 2 s để nhớ số
    // cũ (biết tăng hay giảm). Nhờ vậy điều hoà TỰ ĐỘNG đổi gió, MinAI / riutube đổi nhiệt KHÔNG bật bảng (không hiện liên tục),
    // và ít đọc dịch vụ xe hơn. Không có AirGuard: đọc 0,4 s, hiện mọi thay đổi (cách cũ).
    private static final long SLOW_MS = 2000, FAST_MS = 150, ARM_MS = 2500;
    private volatile long armedAt = -1;

    /** AirGuard vừa chặn bảng hãng (luồng binder): đọc ngay và đọc nhanh trong ít giây. Chỉ đặt cờ + gửi việc, không chờ gì. */
    static void armed() {
        AirHud v = current;
        if (v == null) return;
        v.armedAt = SystemClock.uptimeMillis();
        v.h.removeCallbacks(v.poll);
        v.h.post(v.poll);
    }

    private boolean isArmed() { return armedAt >= 0 && SystemClock.uptimeMillis() - armedAt < ARM_MS; }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (current != AirHud.this) return;
            h.removeCallbacks(this); // chỉ một vòng chờ (armed() có thể gọi chen)
            h.postDelayed(this, !AirGuard.active ? POLL_MS : isArmed() ? FAST_MS : SLOW_MS);
            if (polling || !pm.isInteractive() || !Features.on(getContext(), Features.AIR_NO_POPUP)) return;
            polling = true;
            final boolean show = !AirGuard.active || isArmed();
            MainActivity.carBg().post(() -> {
                try {
                    CarInfo.Air a = CarInfo.air();
                    h.post(() -> onAir(a, show));
                } catch (Throwable e) {
                    Log.w(TAG, "đọc điều hoà lỗi: " + e); // không để lỗi làm sập luồng phụ / Car Home khởi động lại liên tục
                } finally { polling = false; }
            });
        }
    };

    /** Số mới từ xe (luồng chính). */
    private void onAir(CarInfo.Air a, boolean show) {
        if (a == null || current != this) return;
        if (!a.power) { lastPower = false; return; }
        float t = a.temperature;
        int w = a.windSpeed;
        if (!known || !lastPower) { // lần đọc đầu: chỉ ghi nhớ; vừa bật điều hoà: hiện số hiện tại
            boolean turnedOn = known && !lastPower;
            known = true;
            lastPower = true;
            lastT = t;
            lastW = w;
            if (turnedOn && show) change(t, t, w, w);
            return;
        }
        if (Math.abs(t - lastT) < 0.05f && w == lastW) return;
        if (show) change(lastT, t, lastW, w); // không phải do núm (điều hoà tự động, MinAI…): chỉ cập nhật số cũ, không bật bảng
        lastT = t;
        lastW = w;
    }

    /** Lệnh thử "airhud" (máy ảo không có dịch vụ xe): giả số mới. */
    static void test(float t, int w) {
        AirHud v = current;
        if (v == null) return;
        v.h.post(() -> {
            if (!v.known) { v.known = true; v.lastPower = true; v.lastT = t; v.lastW = w; v.change(t, t, w, w); return; }
            v.change(v.lastT, t, v.lastW, w);
            v.lastT = t;
            v.lastW = w;
        });
    }

    private void change(float t0, float t1, int w0, int w1) {
        long now = SystemClock.uptimeMillis();
        String ts = temp(t1), ws = String.valueOf(w1);
        tDir = Float.compare(t1, t0) > 0 && Math.abs(t1 - t0) >= 0.05f ? 1 : t0 - t1 >= 0.05f ? -1 : 0;
        wDir = Integer.compare(w1, w0);
        if (tDir != 0) { tOld = tNew.isEmpty() ? temp(t0) : tNew; tRoll = now; }
        if (wDir != 0) { wOld = wNew.isEmpty() ? String.valueOf(w0) : wNew; wRoll = now; fanAngle += 90 * wDir; }
        tNew = ts;
        wNew = ws;
        if (getVisibility() != VISIBLE || shownAt < 0) { shownAt = now; setVisibility(VISIBLE); }
        // đang mờ dần: lastChange mới → hết mờ, đậm lại ngay (không đặt lại shownAt, tránh nháy trong suốt rồi hiện lại)
        lastChange = now;
        Log.i(TAG, "điều hoà " + ts + " · gió " + ws);
        invalidate();
    }

    private static String temp(float t) {
        if (t <= 16) return "LO";
        if (t >= 32) return "HI";
        int i = Math.round(t);
        if (Math.abs(t - i) < 0.05f) return i + "°";
        return String.format(java.util.Locale.US, "%.1f°", t).replace('.', ',');
    }

    private static float ease(float p) { p = Math.max(0, Math.min(1, p)); return 1 - (1 - p) * (1 - p); }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float alpha;
        long out = lastChange + HOLD_MS;
        if (now < shownAt + IN_MS) alpha = ease((now - shownAt) / (float) IN_MS);
        else if (now > out) alpha = 1 - (now - out) / (float) OUT_MS;
        else alpha = 1;
        if (alpha <= 0) { setVisibility(GONE); shownAt = -1; return; }
        float pop = now < shownAt + IN_MS ? 0.94f + 0.06f * alpha : 1f;
        c.save();
        c.scale(k, k);
        c.scale(pop, pop, M + PW / 2, M + PH / 2);
        int A = Math.round(255 * alpha);

        // bóng đổ (vẽ tay vài lớp mờ — Android 8.1 không có bóng mềm cho hình khi vẽ bằng GPU)
        fill.setStyle(Paint.Style.FILL);
        for (int i = 4; i >= 1; i--) {
            fill.setColor(0x000000);
            fill.setAlpha(Math.round(A * 0.06f));
            r.set(M - i * 4, M + 10 - i * 2, M + PW + i * 4, M + PH + 10 + i * 5);
            c.drawRoundRect(r, RAD + i * 4, RAD + i * 4, fill);
        }
        // kính sáng
        r.set(M, M, M + PW, M + PH);
        fill.setColor(0xF5F7FA);
        fill.setAlpha(Math.round(A * 0.97f));
        c.drawRoundRect(r, RAD, RAD, fill);
        line.setColor(0xFFFFFF);
        line.setAlpha(Math.round(A * 0.9f));
        line.setStrokeWidth(1.5f);
        c.drawRoundRect(r, RAD, RAD, line);
        // vạch chia
        line.setColor(0x000000);
        line.setAlpha(Math.round(A * 0.12f));
        c.drawLine(M + HALF, M + 30, M + HALF, M + PH - 30, line);

        float cyNum = M + 100;
        // ---- nhiệt độ ----
        float lx = M + HALF / 2;
        label.setColor(T_LABEL);
        label.setAlpha(A);
        c.drawText((tDir > 0 ? "▲ " : tDir < 0 ? "▼ " : "") + "NHIỆT ĐỘ", lx, M + 42, label);
        rolling(c, lx, cyNum, 240, tOld, tNew, tDir, tRoll, now, T_NUM, A);
        // ---- gió ----
        float rx = M + HALF + HALF / 2;
        label.setColor(W_LABEL);
        label.setAlpha(A);
        c.drawText((wDir > 0 ? "▲ " : wDir < 0 ? "▼ " : "") + "GIÓ", rx, M + 42, label);
        float fanS = 64, numW = 60, gap = 18, x0 = rx - (fanS + gap + numW) / 2;
        float wp = wRoll < 0 ? 1 : ease((now - wRoll) / (float) ROLL_MS);
        drawFan(c, x0 + fanS / 2, cyNum, fanS, fanAngle - (1 - wp) * 90 * wDir, A);
        rolling(c, x0 + fanS + gap + numW / 2, cyNum, numW, wOld, wNew, wDir, wRoll, now, W_NUM, A);
        c.restore();

        boolean anim = now < shownAt + IN_MS || now > out || (tRoll >= 0 && now - tRoll < ROLL_MS) || (wRoll >= 0 && now - wRoll < ROLL_MS);
        if (anim) postInvalidateOnAnimation();
        else postInvalidateDelayed(Math.max(16, out - now)); // đứng yên tới lúc mờ: không vẽ lại
    }

    /** Một ô số cuộn: tăng → cũ lên trên, mới từ dưới lên; giảm → ngược lại. */
    private void rolling(Canvas c, float cx, float cy, float w, String old, String nw, int dir, long start, long now, int color, int A) {
        float p = start < 0 || dir == 0 ? 1 : ease((now - start) / (float) ROLL_MS);
        c.save();
        c.clipRect(cx - w / 2 - 20, cy - NUM_H / 2, cx + w / 2 + 20, cy + NUM_H / 2);
        Paint.FontMetrics fm = num.getFontMetrics();
        float base = cy - (fm.ascent + fm.descent) / 2;
        num.setColor(color);
        if (p < 1) {
            num.setAlpha(Math.round(A * (1 - p)));
            c.drawText(old, cx, base - dir * p * NUM_H, num);
        }
        num.setAlpha(Math.round(A * p));
        c.drawText(nw, cx, base + dir * (1 - p) * NUM_H, num);
        c.restore();
    }

    private void drawFan(Canvas c, float cx, float cy, float size, float angle, int A) {
        float s = size / 24f;
        c.save();
        c.translate(cx - 12 * s, cy - 12 * s);
        c.scale(s, s);
        line.setColor(W_LABEL);
        line.setAlpha(Math.round(A * 0.28f));
        line.setStrokeWidth(1.1f);
        c.drawCircle(12, 12, 11, line);
        c.rotate(angle, 12, 12);
        blade.setAlpha(A);
        for (int i = 0; i < 4; i++) { c.drawPath(bladePath, blade); c.rotate(90, 12, 12); }
        fill.setColor(0xF5F7FA);
        fill.setAlpha(A);
        c.drawCircle(12, 12, 2.6f, fill);
        line.setColor(W_LABEL);
        line.setAlpha(A);
        line.setStrokeWidth(1.2f);
        c.drawCircle(12, 12, 2.6f, line);
        fill.setColor(W_LABEL);
        fill.setAlpha(A);
        c.drawCircle(12, 12, 0.9f, fill);
        c.restore();
    }
}
