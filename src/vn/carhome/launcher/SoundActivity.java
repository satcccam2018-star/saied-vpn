// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/**
 * Màn "Âm thanh" (29/11, theo mẫu 4 chủ xe duyệt: car-ui-designs/am-thanh-3d/4-dinh-huong-va-eq-cung-man.png — buồng xe có
 * khung thân xe + ghế ô tô bên trái, EQ bên phải). Gồm: định hướng (kéo điểm nghe = cân bằng trái/phải + trước/sau của xe),
 * 10 mẫu EQ của Car Home, 6 mẫu EQ của xe, tuỳ chỉnh 5 dải, loudness, "cuộc gọi chỉ ở loa ghế lái". Số liệu qua CarAudio.
 * Mở từ Cài đặt → Âm thanh.
 */
public final class SoundActivity extends Activity {
    private SoundView view;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        view = new SoundView(this);
        setContentView(view);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
        view.reload();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.fullScreen(this);
    }

    private static final class SoundView extends View {
        private static final int CARD = 0xEB131A24, INK = 0xFFF0EFEC, INK2 = 0xFFC3C2B7, MUTED = 0xFF8F96A3, GRID = 0xFF2A3444,
                GREEN = 0xFF34C759, BODY = 0xFF101A26, SEAT = 0xFF3B4D63, SEAT_D = 0xFF232F3E, SEAT_ON = 0xFF3AA6C8, SEAT_ON_D = 0xFF1F6C84;
        private static final String[] TABS = {"Mẫu sẵn", "EQ của xe", "Tuỳ chỉnh"};
        private static final String[] SEAT_NAMES = {"Ghế lái", "Ghế phụ", "Hàng sau", "Cả xe"};
        // điểm nghe theo ghế: (x, y) trong 0..1 của khoang (0 = trái / trước)
        private static final float[][] SEAT_PTS = {{0.21f, 0.22f}, {0.79f, 0.22f}, {0.5f, 0.72f}, {0.5f, 0.5f}};
        private static final int HIT_BACK = 1, HIT_TAB = 10, HIT_PRESET = 100, HIT_CAR = 200, HIT_SEAT = 300, HIT_LOUD = 400, HIT_CALL = 401,
                HIT_FLAT = 402, HIT_CABIN = 500, HIT_BAND = 600;

        private final Activity act;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();
        private Theme theme;
        private float scale = 1, dw = HomeView.DW;
        private int tab, pressed, mode, preset, carIdx = -1;
        private int[] custom = new int[CarAudio.BANDS];
        private float px = .5f, py = .5f;          // điểm nghe (0..1 trong khoang)
        private boolean loud, callDriver;
        private int drag;                           // đang kéo: 0 không, HIT_CABIN, HIT_BAND + i
        private String status = "";
        // khoang xe (toạ độ thiết kế), thanh EQ
        private float cabL, cabT, cabR, cabB;
        private final float[] barX = new float[CarAudio.BANDS];
        private float barT, barB;

        SoundView(Activity a) {
            super(a);
            act = a;
            theme = Theme.current(a);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { scale = h / HomeView.DH; dw = w / scale; }

        void reload() {
            Context c = getContext();
            mode = CarAudio.mode(c);
            preset = CarAudio.preset(c);
            custom = CarAudio.custom(c);
            callDriver = Features.on(c, Features.CALL_DRIVER);
            tab = mode == CarAudio.MODE_CAR ? 1 : mode == CarAudio.MODE_CUSTOM ? 2 : 0;
            int[] pt = CarAudio.point(c);
            CarAudio.bg().post(() -> {
                CarAudio.probe(c);
                final int idx = CarAudio.carIndex();
                final boolean ld = CarAudio.loudness();
                final int[] bf = CarAudio.getBf();
                post(() -> {
                    carIdx = idx;
                    loud = ld;
                    int mx = Math.max(1, CarAudio.maxBf);
                    int[] use = bf != null ? bf : pt;
                    if (use != null) { px = clamp(use[0] / (float) mx); py = clamp(use[1] / (float) mx); }
                    status = CarAudio.available ? "Đang chỉnh thẳng âm thanh của xe" : "Máy này không có dịch vụ âm thanh của xe — chỉ xem thử";
                    invalidate();
                });
            });
            invalidate();
        }

        private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

        // ---------- vẽ ----------
        private final float[] hx0 = new float[64], hy0 = new float[64], hx1 = new float[64], hy1 = new float[64];
        private final int[] hid = new int[64];
        private int hits;
        private void zone(int id, float x0, float y0, float x1, float y1) { if (hits < 64) { hid[hits] = id; hx0[hits] = x0; hy0[hits] = y0; hx1[hits] = x1; hy1[hits] = y1; hits++; } }

        private void label(Canvas c, String s, float x, float y, float size, int color, boolean bold, Paint.Align al, float maxW) {
            text.setTypeface(bold ? Theme.medium() : Theme.regular());
            text.setTextSize(size);
            text.setColor(color);
            text.setTextAlign(al);
            CharSequence o = maxW > 0 ? TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END) : s;
            c.drawText(o, 0, o.length(), x, y, text);
        }

        private void fill(Canvas c, float x, float y, float w, float h, float rad, int color) {
            r.set(x, y, x + w, y + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawRoundRect(r, rad, rad, paint);
        }

        private void stroke(Canvas c, float x, float y, float w, float h, float rad, int color, float sw) {
            r.set(x, y, x + w, y + h);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setColor(color);
            c.drawRoundRect(r, rad, rad, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private int acc() { return theme.accent; }
        private static int alpha(int col, int a) { return (col & 0x00FFFFFF) | (a << 24); }

        @Override protected void onDraw(Canvas c) {
            hits = 0;
            c.save();
            c.scale(scale, scale);
            theme.drawBackdrop(c, dw);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.light ? 0x8C0A1018 : 0x66000000);
            c.drawRect(0, 0, dw, HomeView.DH, paint);

            fill(c, 36, 30, 150, 48, 24, pressed == HIT_BACK ? 0x40FFFFFF : 0x24FFFFFF);
            label(c, "‹  Quay lại", 111, 62, 22, INK, false, Paint.Align.CENTER, 0);
            zone(HIT_BACK, 30, 22, 196, 88);
            label(c, "Âm thanh", 212, 68, 36, INK, true, Paint.Align.LEFT, 0);
            label(c, status, 1000, 63, 17, MUTED, false, Paint.Align.LEFT, 260);
            float tw = 170, tx = 470; // cạnh tiêu đề như Thông số xe (góc phải có viên RAM / Wi-Fi của Car Home)
            fill(c, tx, 30, tw * 3, 50, 15, 0x24FFFFFF);
            for (int i = 0; i < 3; i++) {
                if (i == tab) fill(c, tx + i * tw + 4, 34, tw - 8, 42, 11, acc());
                label(c, TABS[i], tx + i * tw + tw / 2, 63, 22, i == tab ? 0xFF0B1A16 : INK, true, Paint.Align.CENTER, 0);
                zone(HIT_TAB + i, tx + i * tw, 24, tx + (i + 1) * tw, 86);
            }

            drawCabinCard(c, 36, 122, 700, 576);
            float rx = 756, rw = dw - 36 - rx;
            fill(c, rx, 122, rw, 440, 24, CARD);
            if (tab == 0) drawPresets(c, rx, 122, rw, 440);
            else if (tab == 1) drawCarPresets(c, rx, 122, rw, 440);
            else drawCustom(c, rx, 122, rw, 440);
            float half = (rw - 20) / 2;
            toggleCard(c, rx, 578, half, 120, "Tăng trầm khi nhỏ tiếng", "Loudness của xe", loud, HIT_LOUD);
            toggleCard(c, rx + half + 20, 578, half, 120, "Cuộc gọi chỉ ở loa ghế lái", "Gọi điện: tiếng dồn về loa trước bên lái, xong trả lại", callDriver, HIT_CALL);
            c.restore();
        }

        private void toggleCard(Canvas c, float x, float y, float w, float h, String t, String s, boolean on, int id) {
            fill(c, x, y, w, h, 22, pressed == id ? 0xF0202A38 : CARD);
            label(c, t, x + 26, y + 50, 22, INK, true, Paint.Align.LEFT, w - 140);
            label(c, s, x + 26, y + 84, 16, MUTED, false, Paint.Align.LEFT, w - 140);
            float sx = x + w - 96, sy = y + h / 2 - 20;
            fill(c, sx, sy, 72, 40, 20, on ? GREEN : 0x40FFFFFF);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(on ? sx + 52 : sx + 20, sy + 20, 17, paint);
            zone(id, x, y, x + w, y + h);
        }

        // ---------- buồng xe ----------
        private void drawCabinCard(Canvas c, float x, float y, float w, float h) {
            fill(c, x, y, w, h, 24, CARD);
            label(c, "Định hướng âm thanh", x + 28, y + 44, 22, acc(), true, Paint.Align.LEFT, 0);
            label(c, "Kéo điểm nghe hoặc chọn ghế", x + 28, y + 72, 16, MUTED, false, Paint.Align.LEFT, 0);
            float cx = x + w / 2, top = y + 92, bot = y + h - 92;          // thân xe
            float bw = 250, half = bw / 2;
            // bánh xe
            paint.setColor(0xFF05080C);
            for (float wy : new float[]{top + 62, bot - 62}) for (int sd = -1; sd <= 1; sd += 2) { r.set(cx + sd * half - 18, wy - 38, cx + sd * half + 18, wy + 38); c.drawRoundRect(r, 10, 10, paint); }
            // thân xe: mũi tròn, đuôi vuông vức
            path.reset();
            path.moveTo(cx - half + 30, top + 40);
            path.quadTo(cx - half + 6, top + 4, cx, top);
            path.quadTo(cx + half - 6, top + 4, cx + half - 30, top + 40);
            path.lineTo(cx + half, top + 110);
            path.lineTo(cx + half, bot - 40);
            path.quadTo(cx + half, bot, cx + half - 40, bot);
            path.lineTo(cx - half + 40, bot);
            path.quadTo(cx - half, bot, cx - half, bot - 40);
            path.lineTo(cx - half, top + 110);
            path.close();
            paint.setColor(BODY);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(alpha(acc(), 0x99));
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            // gương
            paint.setColor(0xFF22324A);
            for (int sd = -1; sd <= 1; sd += 2) { r.set(cx + sd * (half + 4) - 16, top + 92, cx + sd * (half + 4) + 16, top + 110); c.drawRoundRect(r, 8, 8, paint); }
            // đèn pha, đèn hậu
            paint.setStrokeWidth(6);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xD9E8F6FF);
            c.drawLine(cx - half + 32, top + 34, cx - 50, top + 12, paint);
            c.drawLine(cx + half - 32, top + 34, cx + 50, top + 12, paint);
            paint.setColor(0xD9FF4B4B);
            c.drawLine(cx - half + 20, bot - 8, cx - 40, bot - 8, paint);
            c.drawLine(cx + half - 20, bot - 8, cx + 40, bot - 8, paint);
            paint.setStyle(Paint.Style.FILL);
            // kính lái / kính sau
            path.reset();
            path.moveTo(cx - half + 26, top + 66); path.lineTo(cx + half - 26, top + 66); path.lineTo(cx + half - 44, top + 106); path.lineTo(cx - half + 44, top + 106); path.close();
            paint.setColor(alpha(acc(), 0x22)); c.drawPath(path, paint);
            path.reset();
            path.moveTo(cx - half + 44, bot - 76); path.lineTo(cx + half - 44, bot - 76); path.lineTo(cx + half - 28, bot - 44); path.lineTo(cx - half + 28, bot - 44); path.close();
            c.drawPath(path, paint);
            // khoang
            cabL = cx - half + 24; cabR = cx + half - 24; cabT = top + 112; cabB = cabT + 200;
            // vòng sáng quanh điểm nghe
            float lx = cabL + px * (cabR - cabL), ly = cabT + py * (cabB - cabT);
            for (int i = 0; i < 3; i++) { paint.setColor(alpha(acc(), 0x10 + i * 0x0C)); c.drawCircle(lx, ly, 120 - i * 36, paint); }
            // ghế
            int sel = seatFor(px, py);
            drawSeat(c, cx - 58, cabT + 4, 92, sel == 0 || sel == 3);
            drawSeat(c, cx + 58, cabT + 4, 92, sel == 1 || sel == 3);
            drawSeat(c, cx - 58, cabT + 104, 92, sel == 2 || sel == 3);
            drawSeat(c, cx + 58, cabT + 104, 92, sel == 2 || sel == 3);
            // vô lăng (ghế lái bên trái)
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5);
            paint.setColor(0xFFC3C2B7);
            r.set(cx - 58 - 28, cabT - 6, cx - 58 + 28, cabT + 12);
            c.drawOval(r, paint);
            paint.setStyle(Paint.Style.FILL);
            // loa: 4 cửa + 2 treble
            float[][] spk = {{cx - half - 2, cabT + 50}, {cx + half + 2, cabT + 50}, {cx - half - 2, cabT + 150}, {cx + half + 2, cabT + 150},
                    {cx - half + 38, top + 112}, {cx + half - 38, top + 112}};
            for (float[] s : spk) {
                float d = (float) Math.hypot((s[0] - lx) / (cabR - cabL), (s[1] - ly) / (cabB - cabT));
                float lv = Math.max(.2f, Math.min(1, 1.25f - d));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f + lv * 2);
                paint.setColor(alpha(acc(), (int) (lv * 140)));
                c.drawLine(s[0], s[1], lx, ly, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(alpha(acc(), (int) (lv * 70)));
                c.drawCircle(s[0], s[1], 12 + lv * 12, paint);
                paint.setColor(0xFF0B1018);
                c.drawCircle(s[0], s[1], 10, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3);
                paint.setColor(alpha(acc(), 0x80 + (int) (lv * 0x7F)));
                c.drawCircle(s[0], s[1], 10, paint);
                paint.setStyle(Paint.Style.FILL);
                boolean left = s[0] < cx;
                label(c, Math.round(lv * 100) + "%", s[0] + (left ? -20 : 20), s[1] + 6, 15, INK, true, left ? Paint.Align.RIGHT : Paint.Align.LEFT, 0);
            }
            // điểm nghe
            paint.setColor(alpha(acc(), 0x40)); c.drawCircle(lx, ly, 32, paint);
            paint.setColor(acc()); c.drawCircle(lx, ly, 19, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(0xFFFFFFFF); c.drawCircle(lx, ly, 19, paint);
            paint.setColor(0xFF0B1A16); r.set(lx - 9, ly - 8, lx + 9, ly + 10); c.drawArc(r, 180, 180, false, paint);
            paint.setStyle(Paint.Style.FILL); c.drawCircle(lx - 9, ly + 3, 3.5f, paint); c.drawCircle(lx + 9, ly + 3, 3.5f, paint);
            label(c, "▲ TRƯỚC", cx, top - 10, 14, MUTED, true, Paint.Align.CENTER, 0);
            zone(HIT_CABIN, cabL - 40, cabT - 40, cabR + 40, cabB + 40);
            // chọn nhanh theo ghế
            float cw = (w - 56 - 36) / 4f;
            for (int i = 0; i < 4; i++) {
                float bx = x + 28 + i * (cw + 12), by = y + h - 70;
                boolean on = sel == i;
                fill(c, bx, by, cw, 48, 24, on ? acc() : (pressed == HIT_SEAT + i ? 0x40FFFFFF : 0x1FFFFFFF));
                label(c, SEAT_NAMES[i], bx + cw / 2, by + 32, 19, on ? 0xFF0B1A16 : INK, true, Paint.Align.CENTER, 0);
                zone(HIT_SEAT + i, bx, by - 6, bx + cw, by + 54);
            }
        }

        private static int seatFor(float x, float y) {
            for (int i = 0; i < 4; i++) if (Math.abs(x - SEAT_PTS[i][0]) < .06f && Math.abs(y - SEAT_PTS[i][1]) < .06f) return i;
            return -1;
        }

        /** Ghế ô tô nhìn từ trên (mũi xe hướng lên): đệm có gờ ôm hai bên, lưng ghế phía sau, tựa đầu bo tròn. */
        private void drawSeat(Canvas c, float cx, float y, float w, boolean on) {
            int base = on ? SEAT_ON : SEAT, dark = on ? SEAT_ON_D : SEAT_D;
            float hw = w / 2;
            // đệm
            path.reset();
            path.moveTo(cx - hw * .8f, y); path.lineTo(cx + hw * .8f, y);
            path.quadTo(cx + hw, y + 2, cx + hw, y + 24); path.lineTo(cx + hw, y + 62); path.lineTo(cx - hw, y + 62); path.lineTo(cx - hw, y + 24);
            path.quadTo(cx - hw, y + 2, cx - hw * .8f, y); path.close();
            paint.setColor(base); c.drawPath(path, paint);
            paint.setColor(dark);
            r.set(cx - hw, y + 10, cx - hw + 14, y + 62); c.drawRoundRect(r, 7, 7, paint);
            r.set(cx + hw - 14, y + 10, cx + hw, y + 62); c.drawRoundRect(r, 7, 7, paint);
            // lưng ghế (thấy từ trên: dải dày, vai rộng hơn đệm)
            path.reset();
            path.moveTo(cx - hw - 4, y + 64); path.lineTo(cx + hw + 4, y + 64); path.quadTo(cx + hw + 6, y + 86, cx + hw - 6, y + 94);
            path.lineTo(cx - hw + 6, y + 94); path.quadTo(cx - hw - 6, y + 86, cx - hw - 4, y + 64); path.close();
            paint.setColor(dark); c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f); paint.setColor(alpha(0xFFFFFFFF, 0x30)); c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL);
            // tựa đầu
            paint.setColor(base);
            r.set(cx - 22, y + 70, cx + 22, y + 88); c.drawRoundRect(r, 9, 9, paint);
            paint.setColor(alpha(0xFFFFFFFF, 0x25));
            r.set(cx - hw * .55f, y + 14, cx + hw * .55f, y + 16); c.drawRect(r, paint);
            r.set(cx - hw * .55f, y + 34, cx + hw * .55f, y + 36); c.drawRect(r, paint);
        }

        // ---------- EQ ----------
        private void curve(Canvas c, int[] v, float x, float y, float w, float h, int col) {
            path.reset();
            for (int i = 0; i < v.length; i++) {
                float qx = x + w * i / (v.length - 1f), qy = y + h / 2 - v[i] / 6f * (h / 2);
                if (i == 0) path.moveTo(qx, qy); else path.lineTo(qx, qy);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(GRID);
            c.drawLine(x, y + h / 2, x + w, y + h / 2, paint);
            paint.setStrokeWidth(3);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(col);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < v.length; i++) c.drawCircle(x + w * i / (v.length - 1f), y + h / 2 - v[i] / 6f * (h / 2), 4, paint);
        }

        private void tile(Canvas c, float x, float y, float w, float h, String name, String note, int[] v, boolean on, int id) {
            fill(c, x, y, w, h, 18, on ? alpha(acc(), 0x33) : (pressed == id ? 0x30FFFFFF : 0x14FFFFFF));
            if (on) stroke(c, x, y, w, h, 18, acc(), 3);
            label(c, name, x + 18, y + 36, 20, INK, true, Paint.Align.LEFT, w - 36);
            if (note != null) label(c, note, x + 18, y + 62, 15, MUTED, false, Paint.Align.LEFT, w - 36);
            curve(c, v, x + 18, y + h - 64, w - 36, 48, on ? acc() : INK2);
            zone(id, x, y, x + w, y + h);
        }

        private void drawPresets(Canvas c, float x, float y, float w, float h) {
            label(c, "10 mẫu của Car Home", x + 28, y + 44, 22, acc(), true, Paint.Align.LEFT, 0);
            label(c, "Chạm để dùng · áp cho mọi nguồn tiếng (radio, Bluetooth, riutube, CarPlay)", x + 28, y + 72, 16, MUTED, false, Paint.Align.LEFT, w - 56);
            float gx = x + 20, gy = y + 92, cw = (w - 40 - 4 * 14) / 5f, ch = (h - 92 - 20 - 14) / 2f;
            for (int k = 0; k < 10; k++) {
                float tx = gx + (k % 5) * (cw + 14), ty = gy + (k / 5) * (ch + 14);
                tile(c, tx, ty, cw, ch, CarAudio.PRESET_NAMES[k], CarAudio.PRESET_NOTES[k], CarAudio.PRESETS[k], mode == CarAudio.MODE_PRESET && preset == k, HIT_PRESET + k);
            }
        }

        private void drawCarPresets(Canvas c, float x, float y, float w, float h) {
            label(c, "Mẫu EQ của xe", x + 28, y + 44, 22, acc(), true, Paint.Align.LEFT, 0);
            label(c, "Giống Cài đặt gốc của xe · xe tự nhớ mẫu này khi khởi động lại", x + 28, y + 72, 16, MUTED, false, Paint.Align.LEFT, w - 56);
            float gx = x + 20, gy = y + 92, cw = (w - 40 - 2 * 14) / 3f, ch = (h - 92 - 20 - 14) / 2f;
            for (int k = 0; k < 6; k++) {
                float tx = gx + (k % 3) * (cw + 14), ty = gy + (k / 3) * (ch + 14);
                tile(c, tx, ty, cw, ch, CarAudio.CAR_NAMES[k], null, CarAudio.CAR_VALUES[k], mode == CarAudio.MODE_CAR && carIdx == k, HIT_CAR + k);
            }
        }

        private void drawCustom(Canvas c, float x, float y, float w, float h) {
            label(c, "Tuỳ chỉnh 5 dải", x + 28, y + 44, 22, acc(), true, Paint.Align.LEFT, 0);
            label(c, "Kéo từng thanh · Car Home tự lưu và đặt lại khi khởi động", x + 28, y + 72, 16, MUTED, false, Paint.Align.LEFT, w - 300);
            fill(c, x + w - 196, y + 26, 168, 48, 24, pressed == HIT_FLAT ? 0x40FFFFFF : 0x1FFFFFFF);
            label(c, "Về phẳng", x + w - 112, y + 58, 19, INK, true, Paint.Align.CENTER, 0);
            zone(HIT_FLAT, x + w - 196, y + 20, x + w - 28, y + 80);
            barT = y + 120; barB = y + h - 60;
            float span = w - 160;
            for (int i = 0; i < CarAudio.BANDS; i++) {
                float bx = x + 80 + span * i / (CarAudio.BANDS - 1f);
                barX[i] = bx;
                fill(c, bx - 4, barT, 8, barB - barT, 4, 0x33FFFFFF);
                float mid = (barT + barB) / 2, vy = mid - custom[i] / 6f * (barB - barT) / 2;
                fill(c, bx - 4, Math.min(mid, vy), 8, Math.abs(vy - mid), 4, acc());
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(bx, vy, 17, paint);
                label(c, (custom[i] > 0 ? "+" : "") + custom[i], bx, vy - 26, 19, INK, true, Paint.Align.CENTER, 0);
                label(c, CarAudio.BAND_NAMES[i], bx, barB + 38, 17, MUTED, false, Paint.Align.CENTER, 0);
                zone(HIT_BAND + i, bx - 60, barT - 30, bx + 60, barB + 30);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(GRID);
            c.drawLine(x + 40, (barT + barB) / 2, x + w - 40, (barT + barB) / 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        // ---------- chạm ----------
        private int hitAt(float x, float y) {
            for (int i = hits - 1; i >= 0; i--) if (x >= hx0[i] && x <= hx1[i] && y >= hy0[i] && y <= hy1[i]) return hid[i];
            return 0;
        }

        private void movePoint(float x, float y) {
            px = clamp((x - cabL) / (cabR - cabL));
            py = clamp((y - cabT) / (cabB - cabT));
            sendPoint();
        }

        private void sendPoint() {
            int mx = Math.max(1, CarAudio.maxBf);
            CarAudio.setPoint(getContext(), Math.round(px * mx), Math.round(py * mx));
            invalidate();
        }

        private void moveBand(int i, float y) {
            float mid = (barT + barB) / 2;
            int v = Math.round(-(y - mid) / ((barB - barT) / 2) * 6);
            v = Math.max(-6, Math.min(6, v));
            if (v != custom[i] || mode != CarAudio.MODE_CUSTOM) {
                custom[i] = v;
                mode = CarAudio.MODE_CUSTOM;
                CarAudio.setCustom(getContext(), custom, true);
            }
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX() / scale, y = e.getY() / scale;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    int hgt = hitAt(x, y);
                    pressed = hgt;
                    if (hgt == HIT_CABIN) { drag = HIT_CABIN; movePoint(x, y); }
                    else if (hgt >= HIT_BAND && hgt < HIT_BAND + CarAudio.BANDS) { drag = hgt; moveBand(hgt - HIT_BAND, y); }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (drag == HIT_CABIN) movePoint(x, y);
                    else if (drag >= HIT_BAND) moveBand(drag - HIT_BAND, y);
                    return true;
                case MotionEvent.ACTION_UP: {
                    int p = pressed;
                    pressed = 0;
                    if (drag != 0) { drag = 0; invalidate(); return true; }
                    if (p != 0 && p == hitAt(x, y)) click(p);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    pressed = 0; drag = 0; invalidate();
                    return true;
            }
            return true;
        }

        private void click(int p) {
            Context c = getContext();
            if (p == HIT_BACK) { act.finish(); act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit); }
            else if (p >= HIT_TAB && p < HIT_TAB + 3) tab = p - HIT_TAB;
            else if (p >= HIT_PRESET && p < HIT_PRESET + 10) { preset = p - HIT_PRESET; mode = CarAudio.MODE_PRESET; CarAudio.selectPreset(c, preset); }
            else if (p >= HIT_CAR && p < HIT_CAR + 6) { carIdx = p - HIT_CAR; mode = CarAudio.MODE_CAR; CarAudio.selectCar(c, carIdx); }
            else if (p >= HIT_SEAT && p < HIT_SEAT + 4) { px = SEAT_PTS[p - HIT_SEAT][0]; py = SEAT_PTS[p - HIT_SEAT][1]; sendPoint(); }
            else if (p == HIT_LOUD) { loud = !loud; CarAudio.setLoudness(c, loud); }
            else if (p == HIT_CALL) { callDriver = !callDriver; Features.set(c, Features.CALL_DRIVER, callDriver); }
            else if (p == HIT_FLAT) { java.util.Arrays.fill(custom, 0); mode = CarAudio.MODE_CUSTOM; CarAudio.setCustom(c, custom, true); }
            invalidate();
        }
    }
}
