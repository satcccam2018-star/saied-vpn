// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/**
 * Giao diện trợ lí MinAI, phủ kín màn hình (dùng làm lớp phủ đè lên mọi app, hoặc làm nội dung của MinAiActivity).
 *
 * Trái: quả cầu MinAI, đổi hiệu ứng theo trạng thái (chờ: thở nhẹ; nghe: sóng lan ra; nghĩ: vòng xoay). Phải: lời
 * chào hoặc hội thoại (câu bạn nói, câu MinAI trả lời) và các nút lệnh nhanh. Góc trên phải: nút đóng.
 * Vẽ bằng Canvas trên hệ 1920x720, không dùng ảnh; chỉ chạy hiệu ứng khi đang hiện.
 */
final class MinAiView extends View {
    interface Listener {
        void onClose();
        void onCommand(int command);
    }

    static final int IDLE = 0, LISTENING = 1, THINKING = 2, ANSWER = 3, OFFLINE = 4;

    // Lệnh nhanh (nút bên phải). Car Home tự làm được ngay, không cần máy chủ.
    static final int CMD_YOUTUBE = 1, CMD_PLAY_PAUSE = 2, CMD_NEXT = 3, CMD_AC = 4, CMD_MUSIC = 5, CMD_WIFI = 6, CMD_APPS = 7,
            CMD_COOL_WEATHER = 8, CMD_PREV = 9;
    private static final int[] CHIP_CMD = {CMD_COOL_WEATHER, CMD_YOUTUBE, CMD_PLAY_PAUSE, CMD_NEXT, CMD_AC, CMD_MUSIC, CMD_WIFI, CMD_APPS};
    private static final String[] CHIP_TEXT = {"Làm mát theo thời tiết", "Mở YouTube", "Phát / Tạm dừng", "Bài tiếp theo",
            "Mở Điều hoà", "Mở Nhạc", "Wi-Fi", "Tất cả ứng dụng"};

    private static final float DW = 1920, DH = 720;
    private static final float OX = 430, OY = 315, R = 118;            // quả cầu
    private static final float TX = 900, TW = 900;                     // vùng chữ bên phải
    private static final float CLOSE_X = 1792, CLOSE_Y = 126, CLOSE_R = 34;
    private static final float CHIP_Y = 432, CHIP_H = 58, CHIP_GAP = 16, CHIP_ROW = 72;
    // Hai tấm kính: trái (quả cầu), phải (hội thoại + lệnh nhanh). App bên dưới lộ qua nền và qua kính.
    private static final RectF LEFT = new RectF(60, 60, 800, 660), RIGHT = new RectF(840, 60, 1860, 660);
    private static final float PANEL_R = 40;

    private final Theme t;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final RectF[] chips = new RectF[CHIP_TEXT.length];
    private final Shader orbFill, orbGlow, orbShine, sheenL, rimL, sheenR, rimR;
    private final int panelFill, scrim;
    private Listener listener;
    private float k = 1, ox, oy;
    private int state = IDLE, pressed = -1; // pressed: -2 đóng, -3 quả cầu, 0.. nút lệnh
    private String you = "", answer = "";
    private StaticLayout answerLayout;
    private final long start = SystemClock.uptimeMillis();

    // Rung theo giọng nói: target là độ to mới nhất từ micro (0..1), lv là giá trị làm mượt theo từng khung hình.
    private final VoiceCapture mic = new VoiceCapture();
    private float target, lv;
    private final float[] bars = new float[5];
    private static final float[] BAR_SHAPE = {0.55f, 0.85f, 1f, 0.85f, 0.55f};
    private boolean demo; // chỉ để thử bằng ADB: giả lập giọng nói, không dùng micro

    // Hỏi lại trước khi ra lệnh cho xe: hiện 2 nút "Đồng ý" / "Để sau" thay cho các lệnh nhanh.
    private Runnable confirmYes;
    private final RectF yesBtn = new RectF(TX, 432, TX + 230, 432 + 58), noBtn = new RectF(TX + 250, 432, TX + 450, 432 + 58);

    /** MinAI hỏi; bạn chạm Đồng ý thì chạy yes. */
    void confirm(String question, Runnable yes) {
        confirmYes = yes;
        show(ANSWER, null, question);
    }

    MinAiView(Context c, Theme theme) {
        super(c);
        t = theme;
        // Quả cầu kính: màu trong suốt dần ra mép + vệt sáng phản chiếu ở góc trên trái.
        orbFill = new RadialGradient(OX - R * 0.35f, OY - R * 0.4f, R * 1.5f,
                new int[]{0xD9C9F4FF, 0xB34FA8FF, 0xA65A3DE6}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        orbShine = new RadialGradient(OX - R * 0.38f, OY - R * 0.48f, R * 0.62f,
                new int[]{0xB3FFFFFF, 0x33FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        sheenL = t.sheen(LEFT.left, LEFT.top, LEFT.width(), LEFT.height());
        rimL = t.rim(LEFT.left, LEFT.top, LEFT.width(), LEFT.height());
        sheenR = t.sheen(RIGHT.left, RIGHT.top, RIGHT.width(), RIGHT.height());
        rimR = t.rim(RIGHT.left, RIGHT.top, RIGHT.width(), RIGHT.height());
        panelFill = t.light ? 0xC7FFFFFF : 0xBA0E1624; // đủ đậm để chữ đọc được trên app sáng lẫn tối
        scrim = t.light ? 0x4DDDE4EE : 0x59050A12;
        orbGlow = new RadialGradient(OX, OY, R * 2.1f, new int[]{0x664FA8FF, 0x224FA8FF, 0x004FA8FF},
                new float[]{0.45f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        float x = TX, y = CHIP_Y;
        tp.setTypeface(Theme.regular());
        tp.setTextSize(24);
        for (int i = 0; i < CHIP_TEXT.length; i++) {
            float w = tp.measureText(CHIP_TEXT[i]) + 52;
            if (x + w > TX + TW) { x = TX; y += CHIP_ROW; }
            chips[i] = new RectF(x, y, x + w, y + CHIP_H);
            x += w + CHIP_GAP;
        }
    }

    void setListener(Listener l) { listener = l; }

    /** Chạm quả cầu: bắt đầu nghe; đang nghe thì chạm lại để dừng sớm. */
    void listen() {
        if (mic.isRunning()) { mic.stop(); return; }
        if (!AppPerms.micReady(getContext())) {
            show(OFFLINE, "", "Car Home chưa có quyền micro. Chạm quả cầu lần nữa để cho phép.");
            return;
        }
        demo = false;
        show(LISTENING, "", "");
        mic.start(getContext(), new VoiceCapture.Callback() {
            @Override public void onLevel(float level) { target = level; }
            @Override public void onDone(byte[] pcm, boolean heard) {
                if (!heard) {
                    show(OFFLINE, "", "Không nghe thấy giọng nói. Chạm quả cầu để thử lại.");
                    return;
                }
                float sec = pcm.length / (2f * VoiceCapture.RATE);
                show(THINKING, "", "");
                // Chưa có máy chủ: âm thanh không gửi đi đâu và bị bỏ.
                final String msg = String.format(java.util.Locale.US, "Đã nghe xong %.1f giây. Phần hiểu lệnh sẽ "
                        + "hoạt động khi máy chủ MinAI (Vbee + DeepSeek) sẵn sàng.", sec);
                postDelayed(new Runnable() { @Override public void run() { show(OFFLINE, "", msg); } }, 900);
            }
            @Override public void onError(String message) { show(OFFLINE, "", message + "."); }
        });
    }

    /** Thử bằng ADB: hiện trạng thái đang nghe với giọng nói giả lập. */
    void demoListening() {
        mic.stop();
        demo = true;
        show(LISTENING, "", "");
    }

    @Override protected void onDetachedFromWindow() {
        mic.stop(); // đóng MinAI thì tắt micro ngay
        super.onDetachedFromWindow();
    }

    /** Đổi trạng thái; you/answer có thể null để giữ nguyên. */
    void show(int st, String youSaid, String reply) {
        if (st != ANSWER || reply == null) confirmYes = null; // trạng thái mới thì bỏ câu hỏi đang chờ
        state = st;
        if (youSaid != null) you = youSaid;
        if (reply != null) {
            answer = reply;
            answerLayout = null;
        }
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        k = Math.min(w / DW, h / DH);
        ox = (w - DW * k) / 2f;
        oy = (h - DH * k) / 2f;
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(scrim);                        // phủ mờ nhẹ, app bên dưới vẫn thấy rõ
        c.save();
        c.scale(getWidth() / DW, getHeight() / DH);
        t.drawBackdrop(c, DW, 60);                 // pha chút màu cực quang
        c.restore();
        c.save();
        c.translate(ox, oy);
        c.scale(k, k);
        panel(c, LEFT, sheenL, rimL);
        panel(c, RIGHT, sheenR, rimR);
        long ms = SystemClock.uptimeMillis() - start;
        drawOrb(c, ms);
        drawStatus(c);
        drawRight(c);
        drawClose(c);
        c.restore();
        if (isShown()) postInvalidateOnAnimation(); // hiệu ứng chỉ chạy khi lớp phủ đang hiện
    }

    /** Tấm kính: lớp màu trong suốt, dải bóng chéo, viền sáng (giống thẻ của Car Home). */
    private void panel(Canvas c, RectF b, Shader sh, Shader rm) {
        r.set(b);
        p.setStyle(Paint.Style.FILL);
        p.setColor(panelFill);
        c.drawRoundRect(r, PANEL_R, PANEL_R, p);
        p.setShader(sh);
        c.drawRoundRect(r, PANEL_R, PANEL_R, p);
        p.setShader(rm);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        r.inset(1, 1);
        c.drawRoundRect(r, PANEL_R, PANEL_R, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawOrb(Canvas c, long ms) {
        if (state == LISTENING && demo) { // giọng giả lập: các âm tiết lên xuống, thỉnh thoảng ngắt
            double s1 = Math.abs(Math.sin(ms / 140.0)) * (0.55 + 0.45 * Math.sin(ms / 900.0));
            target = (ms / 1700) % 4 == 3 ? 0.05f : (float) Math.max(0, Math.min(1, 0.25 + s1));
        }
        float goal = state == LISTENING ? target : 0f;
        lv += (goal - lv) * (goal > lv ? 0.5f : 0.15f); // lên nhanh, xuống chậm cho mượt
        float breathe = 1f + 0.03f * (float) Math.sin(ms / 3000.0 * 2 * Math.PI);
        float rad = state == LISTENING ? R * (1f + 0.16f * lv) : R * breathe;
        p.setStyle(Paint.Style.FILL);
        p.setShader(orbGlow);
        c.save();
        float g = 1f + 0.3f * lv; // quầng sáng to theo giọng
        c.scale(g, g, OX, OY);
        c.drawCircle(OX, OY, R * 2.1f, p);
        c.restore();
        if (state == LISTENING) { // sóng lan ra: nhanh và sáng hơn khi nói to
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 + 3 * lv);
            float period = 1700f - 1000f * lv;
            for (int i = 0; i < 3; i++) {
                float ph = ((ms / period) + i / 3f) % 1f;
                int a = (int) ((1 - ph) * (70 + 150 * lv));
                p.setColor((a << 24) | 0x7FD4FF);
                c.drawCircle(OX, OY, rad + ph * (50 + 60 * lv), p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        p.setShader(orbFill);
        c.drawCircle(OX, OY, rad, p);
        p.setShader(orbShine);
        c.drawCircle(OX, OY, rad, p);
        p.setShader(null);
        // viền sáng
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(0x80FFFFFF);
        c.drawCircle(OX, OY, rad - 1, p);
        p.setStyle(Paint.Style.FILL);
        if (state == THINKING) { // vòng xoay
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(7);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(t.light ? 0xFF2B6FD6 : 0xFF9FE6FF);
            r.set(OX - R - 26, OY - R - 26, OX + R + 26, OY + R + 26);
            c.drawArc(r, (ms * 0.3f) % 360, 100, false, p);
            p.setStyle(Paint.Style.FILL);
        }
        if (state == LISTENING) { // 5 vạch sóng âm cao thấp theo giọng nói
            p.setColor(0xF2FFFFFF);
            for (int i = 0; i < 5; i++) {
                float wob = 0.65f + 0.35f * Math.abs((float) Math.sin(ms / 110.0 + i * 1.7));
                float goalH = 7 + 58 * lv * BAR_SHAPE[i] * wob;
                bars[i] += (goalH - bars[i]) * 0.45f;
                float x = OX - 52 + i * 26;
                r.set(x - 7, OY - bars[i], x + 7, OY + bars[i]);
                c.drawRoundRect(r, 7, 7, p);
            }
        } else {
            Icons.draw(c, k, Icons.MIC, OX, OY, 92, 0xF2FFFFFF, 1.7f, p);
        }
        if (pressed == -3) {
            p.setColor(0x33FFFFFF);
            c.drawCircle(OX, OY, rad, p);
        }
    }

    private void drawStatus(Canvas c) {
        String s, hint;
        switch (state) {
            case LISTENING: s = "Đang nghe…"; hint = "Nói lệnh của bạn"; break;
            case THINKING: s = "Đang xử lý…"; hint = ""; break;
            case ANSWER: s = "MinAI"; hint = "Chạm quả cầu để hỏi tiếp"; break;
            case OFFLINE: s = "Chưa kết nối máy chủ"; hint = "Các nút bên phải vẫn dùng được"; break;
            default: s = "Chạm để nói"; hint = "hoặc bấm nút giọng nói trên vô lăng"; break;
        }
        text(c, s, OX, 568, 34, state == OFFLINE ? 0xFFFFB74D : t.title, Theme.regular(), Paint.Align.CENTER);
        if (!hint.isEmpty()) text(c, hint, OX, 612, 23, t.sub, Theme.regular(), Paint.Align.CENTER);
    }

    private void drawRight(Canvas c) {
        if (you.isEmpty() && answer.isEmpty()) {
            text(c, "Xin chào, tôi là MinAI", TX, 210, 54, t.title, Theme.light(), Paint.Align.LEFT);
            text(c, "Bạn muốn làm gì?", TX, 268, 30, t.sub, Theme.regular(), Paint.Align.LEFT);
        } else {
            if (!you.isEmpty()) {
                text(c, "BẠN", TX, 150, 19, t.accent, Theme.medium(), Paint.Align.LEFT);
                tp.setTypeface(Theme.regular());
                tp.setTextSize(32);
                tp.setLetterSpacing(0);
                CharSequence y = TextUtils.ellipsize("“" + you + "”", tp, TW, TextUtils.TruncateAt.END);
                text(c, y.toString(), TX, 196, 32, t.sub, Theme.regular(), Paint.Align.LEFT);
            }
            if (!answer.isEmpty()) {
                text(c, "MINAI", TX, 258, 19, t.accent, Theme.medium(), Paint.Align.LEFT);
                if (answerLayout == null) {
                    TextPaint ap = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                    ap.setTypeface(Theme.regular());
                    ap.setTextSize(32);
                    ap.setColor(t.title);
                    answerLayout = StaticLayout.Builder.obtain(answer, 0, answer.length(), ap, (int) TW)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(6, 1)
                            .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build();
                }
                c.save();
                c.translate(TX, 272);
                answerLayout.draw(c);
                c.restore();
            }
        }
        if (confirmYes != null) {
            pill(c, yesBtn, pressed == -4 ? t.glassPressed : t.accent & 0xCCFFFFFF, "Đồng ý", t.light ? 0xFFFFFFFF : 0xFF0B1A26);
            pill(c, noBtn, pressed == -5 ? t.glassPressed : t.glass, "Để sau", t.label);
            return;
        }
        // Nút lệnh nhanh
        text(c, "LỆNH NHANH", TX, CHIP_Y - 20, 19, t.sub, Theme.medium(), Paint.Align.LEFT);
        for (int i = 0; i < chips.length; i++) {
            RectF b = chips[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(pressed == i ? t.glassPressed : t.glass);
            c.drawRoundRect(b, CHIP_H / 2, CHIP_H / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(t.rim);
            c.drawRoundRect(b, CHIP_H / 2, CHIP_H / 2, p);
            p.setStyle(Paint.Style.FILL);
            text(c, CHIP_TEXT[i], b.centerX(), b.centerY() + 8, 24, t.label, Theme.regular(), Paint.Align.CENTER);
        }
    }

    private void pill(Canvas c, RectF b, int fill, String label, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(b, CHIP_H / 2, CHIP_H / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(t.rim);
        c.drawRoundRect(b, CHIP_H / 2, CHIP_H / 2, p);
        p.setStyle(Paint.Style.FILL);
        text(c, label, b.centerX(), b.centerY() + 9, 26, color, Theme.medium(), Paint.Align.CENTER);
    }

    private void drawClose(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(pressed == -2 ? t.glassPressed : t.glass);
        c.drawCircle(CLOSE_X, CLOSE_Y, CLOSE_R, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(t.rim);
        c.drawCircle(CLOSE_X, CLOSE_Y, CLOSE_R, p);
        p.setStyle(Paint.Style.FILL);
        Icons.draw(c, k, Icons.CLOSE, CLOSE_X, CLOSE_Y, 34, t.icon, 2f, p);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf, Paint.Align a) {
        tp.setTypeface(tf);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(a);
        tp.setLetterSpacing(size < 21 ? 0.12f : 0);
        c.drawText(s, x, y, tp);
    }

    private int hit(float x, float y) {
        if (Math.hypot(x - CLOSE_X, y - CLOSE_Y) <= CLOSE_R + 20) return -2;
        if (Math.hypot(x - OX, y - OY) <= R + 30) return -3;
        if (confirmYes != null) {
            if (yesBtn.contains(x, y)) return -4;
            if (noBtn.contains(x, y)) return -5;
            return -1;
        }
        for (int i = 0; i < chips.length; i++) {
            RectF b = chips[i];
            if (x >= b.left - 6 && x <= b.right + 6 && y >= b.top - 8 && y <= b.bottom + 8) return i;
        }
        return -1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - ox) / k, y = (e.getY() - oy) / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit(x, y);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed != -1 && hit(x, y) != pressed) pressed = -1;
                return true;
            case MotionEvent.ACTION_UP: {
                int pr = pressed;
                pressed = -1;
                if (listener == null || pr == -1) return true;
                if (pr == -2) listener.onClose();
                else if (pr == -3) listen();
                else if (pr == -4) { Runnable yes = confirmYes; confirmYes = null; if (yes != null) yes.run(); }
                else if (pr == -5) show(ANSWER, null, "Được, tôi không đổi gì.");
                else listener.onCommand(CHIP_CMD[pr]);
                return true;
            }
            default:
                pressed = -1;
                return true;
        }
    }
}
