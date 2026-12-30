// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Icon nét mảnh vẽ trực tiếp bằng Canvas, thiết kế trên lưới 24x24 (không dùng ảnh, không tốn bộ nhớ).
 *
 * Toạ độ lưới được đổi sang toạ độ điểm ảnh trước khi vẽ, không dùng canvas.scale(). Lý do: khi vẽ bằng GPU,
 * Android 8 vẽ Path thành ảnh ở kích thước gốc (24 px) rồi mới phóng to, làm nét đường cong bị nhoè/vỡ.
 * Nếu nơi gọi đang scale canvas thì truyền hệ số đó vào tham số k.
 */
final class Icons {
    static final int FAN = 0, PHONE = 1, MUSIC = 2, MINAI = 3, VIDEO = 4, SETTINGS = 5, SUN = 6, MOON = 7,
            APPS = 8, WIFI = 9, BACK = 10, ACCESS = 11, MIC = 12, CLOSE = 13, CLOCK = 14, MAP = 15, CARPLAY = 16, YOUTUBE = 17;

    private static final Path P = new Path();
    private static final Path OUT = new Path();
    private static final Path CUT = new Path();
    private static final RectF R = new RectF();
    private static final Matrix M = new Matrix();
    private static final Matrix ROT = new Matrix();
    private static final float[] PT = new float[4];
    private static float s;

    private Icons() {}

    /**
     * Vẽ icon có tâm (cx, cy), cạnh size, nét stroke (đơn vị lưới 24).
     * k là hệ số canvas.scale() mà nơi gọi đang dùng (1 nếu không scale): icon tạm bỏ scale đó và tự nhân toạ độ.
     */
    static void draw(Canvas c, float k, int id, float cx, float cy, float size, int color, float stroke, Paint p) {
        c.save();
        c.scale(1 / k, 1 / k);
        s = size * k / 24f;
        M.setScale(s, s);
        M.postTranslate((cx - size / 2f) * k, (cy - size / 2f) * k);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        curId = id;
        curIdx = 0;
        switch (id) {
            case FAN: fan(c, p); break;
            case PHONE: phone(c, p); break;
            case MUSIC: music(c, p); break;
            case MINAI: minai(c, p); break;
            case VIDEO: video(c, p); break;
            case YOUTUBE: youtube(c, p); break;
            case SUN: sun(c, p); break;
            case MOON: moon(c, p); break;
            case APPS: apps(c, p); break;
            case WIFI: wifi(c, p); break;
            case BACK: back(c, p); break;
            case ACCESS: access(c, p); break;
            case MIC: mic(c, p); break;
            case MAP: line(c, p, 3, 6.5f, 9, 4); line(c, p, 9, 4, 15, 6.5f); line(c, p, 15, 6.5f, 21, 4); line(c, p, 21, 4, 21, 17.5f);
                line(c, p, 21, 17.5f, 15, 20); line(c, p, 15, 20, 9, 17.5f); line(c, p, 9, 17.5f, 3, 20); line(c, p, 3, 20, 3, 6.5f);
                line(c, p, 9, 4, 9, 17.5f); line(c, p, 15, 6.5f, 15, 20); break;
            case CLOCK: circle(c, p, 12, 12, 9.5f); line(c, p, 12, 12, 12, 6.5f); line(c, p, 12, 12, 15.5f, 14); break;
            case CLOSE: line(c, p, 6, 6, 18, 18); line(c, p, 18, 6, 6, 18); break;
            case CARPLAY: // ô vuông bo góc + vòng chữ C hở bên phải + nút phát (khác hẳn ô Video; 26/11 thành ô màn hình chính)
                P.reset(); R.set(3, 3, 21, 21); P.addRoundRect(R, 5.5f, 5.5f, Path.Direction.CW); path(c, p, M);
                P.reset(); R.set(7, 7, 17, 17); P.addArc(R, 50, 260); path(c, p, M);
                line(c, p, 10.8f, 10, 10.8f, 14); line(c, p, 10.8f, 10, 14.2f, 12); line(c, p, 14.2f, 12, 10.8f, 14); break;
            default: settings(c, p); break;
        }
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    // ---- Nhớ Path đã đổi sang điểm ảnh (2026-11-27, tối ưu hiệu ứng — hình vẽ ra KHÔNG đổi) ----
    // Android 8 vẽ Path bằng GPU qua một ảnh mặt nạ, nhớ theo "đời" của Path. Trước đây mỗi khung hình dùng lại MỘT Path
    // (OUT) rồi ghi đè → đời mới → mỗi icon bị CPU tô lại và nạp lên GPU ở mọi khung hình. Giờ icon đứng yên (cùng hình,
    // cùng vị trí, cùng cỡ) dùng lại đúng Path cũ nên GPU dùng lại ảnh đã có. Icon đang chuyển động (ma trận đổi từng
    // khung) vẫn vẽ như cũ, không cấp phát thêm: chỉ ma trận nào gặp 2 lần mới được nhớ.
    private static final int CACHE = 64, SEEN = 32;
    private static final Path[] cPath = new Path[CACHE];
    private static final int[] cKey = new int[CACHE], sKey = new int[SEEN];
    private static final float[][] cM = new float[CACHE][6], sM = new float[SEEN][6];
    private static final float[] MV = new float[9];
    private static int cNext, sNext, curId, curIdx;

    private static boolean same(float[] a) {
        return a[0] == MV[0] && a[1] == MV[1] && a[2] == MV[2] && a[3] == MV[3] && a[4] == MV[4] && a[5] == MV[5];
    }

    private static void path(Canvas c, Paint p, Matrix m) {
        m.getValues(MV);
        int key = curId * 16 + curIdx++ + 1; // +1: 0 là ô trống
        for (int i = 0; i < CACHE; i++) if (cKey[i] == key && same(cM[i])) { c.drawPath(cPath[i], p); return; }
        for (int i = 0; i < SEEN; i++) {
            if (sKey[i] != key || !same(sM[i])) continue;
            Path out = new Path(); // gặp lần hai: icon đang đứng yên → nhớ
            P.transform(m, out);
            cPath[cNext] = out;
            cKey[cNext] = key;
            System.arraycopy(MV, 0, cM[cNext], 0, 6);
            cNext = (cNext + 1) % CACHE;
            sKey[i] = 0;
            c.drawPath(out, p);
            return;
        }
        sKey[sNext] = key;
        System.arraycopy(MV, 0, sM[sNext], 0, 6);
        sNext = (sNext + 1) % SEEN;
        P.transform(m, OUT);
        c.drawPath(OUT, p);
    }

    private static void circle(Canvas c, Paint p, float x, float y, float r) {
        PT[0] = x;
        PT[1] = y;
        M.mapPoints(PT, 0, PT, 0, 1);
        c.drawCircle(PT[0], PT[1], r * s, p);
    }

    private static void line(Canvas c, Paint p, float x1, float y1, float x2, float y2) {
        PT[0] = x1;
        PT[1] = y1;
        PT[2] = x2;
        PT[3] = y2;
        M.mapPoints(PT);
        c.drawLine(PT[0], PT[1], PT[2], PT[3], p);
    }

    private static void fan(Canvas c, Paint p) {
        circle(c, p, 12, 12, 1.8f);
        P.rewind();
        P.moveTo(12, 10.2f);
        P.cubicTo(11.4f, 7, 12.6f, 3.6f, 15.4f, 3.6f);
        P.cubicTo(18.2f, 3.6f, 19.2f, 7.6f, 13.7f, 11);
        for (int i = 0; i < 4; i++) {
            ROT.setRotate(90 * i, 12, 12);
            ROT.postConcat(M);
            path(c, p, ROT);
        }
    }

    private static void phone(Canvas c, Paint p) {
        P.rewind();
        P.moveTo(6.6f, 3.5f);
        P.lineTo(9.6f, 3.5f);
        P.lineTo(11.1f, 7.5f);
        P.lineTo(9.1f, 9f);
        P.quadTo(10.6f, 13.4f, 15f, 14.9f);
        P.lineTo(16.5f, 12.9f);
        P.lineTo(20.5f, 14.4f);
        P.lineTo(20.5f, 17.4f);
        P.quadTo(20.5f, 19.5f, 18.3f, 19.4f);
        P.quadTo(5.6f, 18.4f, 4.6f, 5.7f);
        P.quadTo(4.5f, 3.6f, 6.6f, 3.5f);
        P.close();
        path(c, p, M);
    }

    private static void music(Canvas c, Paint p) {
        P.rewind();
        P.moveTo(9, 17.5f);
        P.lineTo(9, 5.5f);
        P.lineTo(19.5f, 3.5f);
        P.lineTo(19.5f, 15.5f);
        path(c, p, M);
        circle(c, p, 6.6f, 17.5f, 2.4f);
        circle(c, p, 17.1f, 15.5f, 2.4f);
    }

    /** Trợ lí ảo: ngôi sao bốn cánh lớn và một ngôi sao nhỏ. */
    private static void minai(Canvas c, Paint p) {
        star(c, p, 10.5f, 13f, 8f);
        star(c, p, 18.5f, 5.5f, 3.2f);
    }

    private static void star(Canvas c, Paint p, float x, float y, float r) {
        float k = r * 0.22f;
        P.rewind();
        P.moveTo(x, y - r);
        P.quadTo(x + k, y - k, x + r, y);
        P.quadTo(x + k, y + k, x, y + r);
        P.quadTo(x - k, y + k, x - r, y);
        P.quadTo(x - k, y - k, x, y - r);
        P.close();
        path(c, p, M);
    }

    /** YouTube: khung bo tròn dẹt + tam giác phát đặc. */
    private static void youtube(Canvas c, Paint p) {
        R.set(2, 5.5f, 22, 18.5f);
        M.mapRect(R);
        c.drawRoundRect(R, 4.5f * s, 4.5f * s, p);
        P.rewind();
        P.moveTo(10, 9);
        P.lineTo(10, 15);
        P.lineTo(15.2f, 12);
        P.close();
        path(c, p, M);
    }

    private static void video(Canvas c, Paint p) {
        R.set(3, 5, 21, 19);
        M.mapRect(R);
        c.drawRoundRect(R, 3 * s, 3 * s, p);
        P.rewind();
        P.moveTo(10.2f, 9.3f);
        P.lineTo(10.2f, 14.7f);
        P.lineTo(14.8f, 12f);
        P.close();
        path(c, p, M);
    }

    private static void settings(Canvas c, Paint p) {
        line(c, p, 4, 7, 13, 7);
        line(c, p, 19, 7, 20, 7);
        circle(c, p, 16, 7, 2.2f);
        line(c, p, 4, 12, 5, 12);
        line(c, p, 11, 12, 20, 12);
        circle(c, p, 8, 12, 2.2f);
        line(c, p, 4, 17, 11, 17);
        line(c, p, 17, 17, 20, 17);
        circle(c, p, 14, 17, 2.2f);
    }

    private static void sun(Canvas c, Paint p) {
        circle(c, p, 12, 12, 4);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            line(c, p, 12 + dx * 7, 12 + dy * 7, 12 + dx * 9.5f, 12 + dy * 9.5f);
        }
    }

    /** Tất cả ứng dụng: lưới 3x3 chấm tròn. */
    private static void apps(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 9; i++) circle(c, p, 5.5f + (i % 3) * 6.5f, 5.5f + (i / 3) * 6.5f, 1.9f);
        p.setStyle(Paint.Style.STROKE);
    }

    /** Wi-Fi: ba cung tròn và một chấm. */
    private static void wifi(Canvas c, Paint p) {
        for (int i = 0; i < 3; i++) {
            float rr = 4.2f + i * 4.3f;
            R.set(12 - rr, 19 - rr, 12 + rr, 19 + rr);
            M.mapRect(R);
            c.drawArc(R, 225, 90, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        circle(c, p, 12, 19, 1.6f);
        p.setStyle(Paint.Style.STROKE);
    }

    private static void back(Canvas c, Paint p) {
        P.rewind();
        P.moveTo(14.5f, 5.5f);
        P.lineTo(8, 12);
        P.lineTo(14.5f, 18.5f);
        path(c, p, M);
    }

    /** Micro: thân bo tròn, quai và chân đế. */
    private static void mic(Canvas c, Paint p) {
        R.set(9, 3, 15, 15);
        M.mapRect(R);
        c.drawRoundRect(R, 3 * s, 3 * s, p);
        P.rewind();
        P.moveTo(5.5f, 11.5f);
        P.cubicTo(5.5f, 19.5f, 18.5f, 19.5f, 18.5f, 11.5f);
        path(c, p, M);
        line(c, p, 12, 18, 12, 21);
        line(c, p, 9, 21, 15, 21);
    }

    /** Trợ năng: hình người dang tay trong vòng tròn. */
    private static void access(Canvas c, Paint p) {
        circle(c, p, 12, 12, 9.5f);
        circle(c, p, 12, 7.3f, 1.2f);
        line(c, p, 7.5f, 10, 16.5f, 10);
        line(c, p, 12, 10, 12, 14);
        line(c, p, 12, 14, 9.5f, 18);
        line(c, p, 12, 14, 14.5f, 18);
    }

    /** Trăng khuyết: hình tròn trừ đi một hình tròn lệch. */
    private static void moon(Canvas c, Paint p) {
        P.rewind();
        P.addCircle(12, 12, 8, Path.Direction.CW);
        CUT.rewind();
        CUT.addCircle(16.5f, 8, 6.5f, Path.Direction.CW);
        P.op(CUT, Path.Op.DIFFERENCE);
        path(c, p, M);
    }
}
