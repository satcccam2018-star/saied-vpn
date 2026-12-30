// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;

/**
 * KHUNG XANH chọn mục (2026-11-26, chủ xe chốt theo viền ô YouTube đang bật trên màn hình chính) — dùng chung mọi chỗ cần
 * "con trỏ đang ở đây" khi điều khiển bằng viên bi vô lăng: ô YouTube, menu, danh sách… Bản sao y hệt ở app YouTube
 * (vn.carhome.youtube.FocusRing) — đổi thông số ở đây thì đổi cả bên đó.
 *
 * Thông số: viền STROKE_DP = 3 dp màu nhấn của theme (Theme.accent; mặc định xanh ngọc DEFAULT), quầng sáng GLOW_DP = 6 dp
 * cùng màu độ mờ 25 %, khung nằm NGOÀI mục OUTSET_DP = 3 dp, bo góc = bo góc của mục + OUTSET_DP.
 */
final class FocusRing {
    static final int DEFAULT = 0xFF5ED2F2;
    static final float STROKE_DP = 3f, GLOW_DP = 6f, OUTSET_DP = 3f;

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF R = new RectF();

    private FocusRing() {}

    /** Vẽ khung quanh vùng r (điểm ảnh), bo góc radius (của mục), d = mật độ điểm ảnh, color = màu nhấn (0 = mặc định). */
    static void draw(Canvas c, RectF r, float radius, float d, int color) {
        int col = color == 0 ? DEFAULT : color;
        float o = OUTSET_DP * d;
        R.set(r.left - o, r.top - o, r.right + o, r.bottom + o);
        float rr = radius + o;
        P.setStyle(Paint.Style.STROKE);
        P.setColor((col & 0x00FFFFFF) | 0x40000000); // quầng sáng
        P.setStrokeWidth(GLOW_DP * d);
        c.drawRoundRect(R, rr, rr, P);
        P.setColor(col | 0xFF000000);
        P.setStrokeWidth(STROKE_DP * d);
        c.drawRoundRect(R, rr, rr, P);
    }

    /** Nền có khung (cho View dùng GradientDrawable): fill + viền màu nhấn STROKE_DP. */
    static GradientDrawable background(int fill, float radiusPx, float d, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(STROKE_DP * d), color == 0 ? DEFAULT : color);
        return g;
    }
}
