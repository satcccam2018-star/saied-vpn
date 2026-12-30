// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * Thẻ dẫn đường (2026-11-24). Chủ xe chốt: nằm NGOÀI khung bản đồ, ở dải trên cùng cột giữa màn hình chính (phía trên
 * đồng hồ lớn). Gọn 94 px: ô mũi tên rẽ + khoảng cách + câu chỉ dẫn (1 dòng); dòng dưới "Còn … · … phút · đến HH:MM ·
 * tên" và nút ✕ (chạm = dừng dẫn đường). Vẽ thẳng bằng Canvas với phông Roboto Car Home tự nạp — không dùng chữ đậm
 * kiểu hệ thống (ROM xe trả phông rỗng → sập).
 */
final class NavBanner extends View implements NavGuide.Listener {
    private final float d;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint big = new TextPaint(Paint.ANTI_ALIAS_FLAG), small = new TextPaint(Paint.ANTI_ALIAS_FLAG),
            sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path p = new Path();
    private String dist = "", text = "", foot = "";
    private int sign;
    private boolean waiting;
    /** Vùng nút ✕. */
    private final RectF close = new RectF();

    NavBanner(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        big.setTypeface(Theme.medium());
        big.setColor(0xFFFFFFFF);
        big.setTextSize(27 * d);
        small.setTypeface(Theme.regular());
        small.setColor(0xFFE8EEF5);
        small.setTextSize(16 * d);
        sub.setTypeface(Theme.regular());
        sub.setColor(0xFFB8C4D2);
        sub.setTextSize(13.5f * d);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        icon.setColor(0xFFFFFFFF);
        setVisibility(GONE);
        setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP && close.contains(e.getX(), e.getY())) MapPanel.stopNavigation();
            return true;
        });
    }

    /** Chiều cao thiết kế (px ở màn 1920×720). */
    static final int H = 94;

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); NavGuide.addListener(this); onNavChanged(); }

    @Override protected void onDetachedFromWindow() { NavGuide.removeListener(this); super.onDetachedFromWindow(); }

    /** NavGuide đổi trạng thái: dựng lại chữ. */
    @Override public void onNavChanged() {
        if (!NavGuide.active()) { setVisibility(GONE); return; }
        setVisibility(VISIBLE);
        String name = NavGuide.routeName();
        StringBuilder f = new StringBuilder();
        double rem = NavGuide.remaining;
        if (rem >= 0) f.append("Còn ").append(NavGuide.distShort(rem));
        int sec = NavGuide.remainingSec;
        if (sec > 0) {
            int min = Math.max(1, Math.round(sec / 60f));
            f.append(" · ").append(min < 60 ? min + " phút" : min / 60 + " giờ " + min % 60 + " phút");
            java.util.Calendar cal = java.util.Calendar.getInstance(MinAiServer.VN);
            cal.setTimeInMillis(MinAiServer.realNow(getContext()) + sec * 1000L);
            f.append(String.format(java.util.Locale.ROOT, " · đến %02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY),
                    cal.get(java.util.Calendar.MINUTE)));
        }
        f.append(" · ").append(name);
        foot = f.toString();
        if (!NavGuide.started()) {
            waiting = true; sign = 0; dist = "";
            text = "Tự bắt đầu dẫn đường sau " + NavGuide.overviewLeft() + " giây";
        } else if (NavGuide.offRoute) {
            waiting = false; sign = 0; dist = "";
            text = "Lệch tuyến — đang tính lại đường…";
        } else {
            waiting = false;
            sign = NavGuide.nextSign;
            dist = NavGuide.distShort(NavGuide.nextDist);
            String t = NavGuide.nextText;
            t = t.isEmpty() ? "Đi theo tuyến xanh" : Character.toUpperCase(t.charAt(0)) + t.substring(1);
            double od = NavGuide.offMeters;
            if (od > 30) t = "Đi tới tuyến xanh (cách " + NavGuide.distShort(od) + ") · " + t;
            text = t;
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), k = h / (H * d), top = 64 * d * k, rad = 16 * d * k;
        // Khối trên: mũi tên + khoảng cách + chỉ dẫn (1 dòng)
        bg.setColor(0xF01565C0);
        r.set(0, 0, w, top);
        c.drawRoundRect(r, rad, rad, bg);
        float box = top;
        if (waiting) drawClock(c, box / 2, top / 2, box * 0.26f); else drawArrow(c, box / 2, top / 2, box * 0.32f);
        float x = box + 2 * d, avail = w - x - 12 * d;
        if (!dist.isEmpty()) {
            float dw = big.measureText(dist);
            c.drawText(dist, x, top / 2 - (big.descent() + big.ascent()) / 2, big);
            float tx = x + dw + 14 * d;
            c.drawText(TextUtils.ellipsize(text, small, Math.max(0, w - tx - 12 * d), TextUtils.TruncateAt.END).toString(),
                    tx, top / 2 - (small.descent() + small.ascent()) / 2, small);
        } else {
            c.drawText(TextUtils.ellipsize(text, small, avail, TextUtils.TruncateAt.END).toString(),
                    x, top / 2 - (small.descent() + small.ascent()) / 2, small);
        }
        // Khối dưới: còn lại + ✕
        bg.setColor(0xE60D1218);
        r.set(0, top + 4 * d * k, w, h);
        c.drawRoundRect(r, 12 * d * k, 12 * d * k, bg);
        float cy = r.centerY();
        String ft = TextUtils.ellipsize(foot, sub, w - 56 * d, TextUtils.TruncateAt.END).toString();
        c.drawText(ft, 12 * d, cy - (sub.descent() + sub.ascent()) / 2, sub);
        close.set(w - 48 * d, r.top - 6 * d, w, h);
        icon.setStrokeWidth(2.4f * d);
        float cx = w - 22 * d, s = 6 * d;
        c.drawLine(cx - s, cy - s, cx + s, cy + s, icon);
        c.drawLine(cx - s, cy + s, cx + s, cy - s, icon);
    }

    private void drawClock(Canvas c, float cx, float cy, float rr) {
        icon.setStrokeWidth(3.5f * d);
        c.drawCircle(cx, cy, rr, icon);
        c.drawLine(cx, cy, cx, cy - rr * 0.6f, icon);
        c.drawLine(cx, cy, cx + rr * 0.45f, cy, icon);
    }

    /** Mũi tên theo loại rẽ (sign kiểu GraphHopper). */
    private void drawArrow(Canvas c, float cx, float cy, float s) {
        icon.setStrokeWidth(5.5f * d);
        p.reset();
        float bottom = cy + s, mid = cy;
        switch (sign) {
            case 4: { // đích
                icon.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - s * 0.2f, s * 0.45f, icon);
                icon.setStyle(Paint.Style.STROKE);
                c.drawLine(cx, cy + s * 0.2f, cx, bottom, icon);
                return;
            }
            case 6: case -6: { // vòng xuyến
                float rr = s * 0.42f;
                c.drawCircle(cx, cy, rr, icon);
                c.drawLine(cx, bottom, cx, cy + rr, icon);
                float ex = cx + rr * 0.7f, ey = cy - rr * 0.7f, tx = cx + s * 0.95f, ty = cy - s * 0.95f;
                c.drawLine(ex, ey, tx, ty, icon);
                head(c, tx, ty, 45);
                return;
            }
            case -98: case -8: case 8: { // quay đầu: lên một bên, vòng qua đỉnh, xuống bên kia
                boolean right = sign == 8;
                float w = s * 0.55f, arcTop = cy - s * 0.75f;
                RectF arc = new RectF(cx - w / 2, arcTop, cx + w / 2, arcTop + w);
                float startX = right ? arc.left : arc.right, endX = right ? arc.right : arc.left;
                p.moveTo(startX, bottom);
                p.lineTo(startX, arc.centerY());
                p.arcTo(arc, right ? 180 : 0, right ? 180 : -180);
                p.lineTo(endX, cy + s * 0.35f);
                c.drawPath(p, icon);
                head(c, endX, cy + s * 0.35f, 180);
                return;
            }
            default: break;
        }
        float ang; // độ, 0 = thẳng lên, dương = sang phải
        switch (sign) {
            case -3: ang = -135; break;
            case -2: ang = -90; break;
            case -1: ang = -45; break;
            case 1: ang = 45; break;
            case 2: ang = 90; break;
            case 3: ang = 135; break;
            case -7: ang = -25; break;
            case 7: ang = 25; break;
            default: ang = 0;
        }
        if (ang == 0) { c.drawLine(cx, bottom, cx, cy - s * 0.9f, icon); head(c, cx, cy - s, 0); return; }
        float stemX = cx - (float) Math.sin(Math.toRadians(ang)) * s * 0.35f, len = s * 0.85f;
        float ex = stemX + (float) Math.sin(Math.toRadians(ang)) * len, ey = mid - (float) Math.cos(Math.toRadians(ang)) * len;
        p.moveTo(stemX, bottom);
        p.lineTo(stemX, mid);
        p.lineTo(ex, ey);
        c.drawPath(p, icon);
        head(c, ex, ey, ang);
    }

    /** Đầu mũi tên tại (x, y), hướng ang độ (0 = lên). */
    private void head(Canvas c, float x, float y, float ang) {
        float L = 12 * d;
        double a = Math.toRadians(ang);
        for (int sgn : new int[]{-1, 1}) {
            double b = a + Math.PI + sgn * Math.toRadians(35);
            c.drawLine(x, y, x + (float) Math.sin(b) * L, y - (float) Math.cos(b) * L, icon);
        }
    }
}
