// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.location.Location;

/**
 * Hướng xe ổn định (mục B, 2026-11-26). GPS chỉ tính được hướng đi khi xe chạy đủ nhanh: dưới ~8 km/h hướng gần như ngẫu
 * nhiên (xe nhích vài chục cm) → bản đồ xoay loạn khi dừng / bò chậm; lúc rẽ hướng báo trễ rồi nhảy.
 *  - Dưới 8 km/h: giữ hướng cũ (chưa có hướng nào thì không gửi hướng).
 *  - Một lần đo nhảy > 100° so với hướng đang giữ khi xe dưới 25 km/h: chưa tin, chờ lần đo sau xác nhận.
 *  - Làm mượt: hướng mới = hướng cũ + 60% độ lệch (theo vòng tròn 0–360°), đủ nhanh để bám khúc cua.
 * Dùng cho: vị trí gửi sang app Bản đồ (bản đồ xoay theo hướng này), hướng gửi máy chủ khi tính lại đường (mục C).
 */
final class Heading {
    private static final float MIN_KMH = 8, JUMP_DEG = 100, JUMP_SLOW_KMH = 25, SMOOTH = 0.6f;
    private static float stable = Float.NaN, pendingJump = Float.NaN;
    private static long lastTime = Long.MIN_VALUE;

    private Heading() {}

    private static float diff(float to, float from) { // -180..180
        float d = (to - from) % 360;
        if (d > 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /** Cập nhật bằng một lần đo GPS (gọi trên luồng chính). kmh < 0: lấy tốc độ trong Location. */
    static synchronized void update(Location l, int kmh) {
        if (l == null || l.getTime() == lastTime) return; // cùng một lần đo (nhiều nơi cùng gọi)
        lastTime = l.getTime();
        float v = kmh >= 0 ? kmh : l.hasSpeed() ? l.getSpeed() * 3.6f : 0;
        if (!l.hasBearing() || v < MIN_KMH) return; // chạy chậm / đứng: giữ hướng cũ
        float b = l.getBearing();
        if (Float.isNaN(stable)) { stable = b; return; }
        float d = diff(b, stable);
        if (Math.abs(d) > JUMP_DEG && v < JUMP_SLOW_KMH) {
            if (Float.isNaN(pendingJump) || Math.abs(diff(b, pendingJump)) > 45) { pendingJump = b; return; } // chờ xác nhận
            d = diff(b, stable); // lần đo thứ hai cùng hướng: tin là xe đã quay thật
        }
        pendingJump = Float.NaN;
        stable = (stable + SMOOTH * d + 360) % 360;
    }

    /** Hướng ổn định hiện tại (độ), hoặc NaN nếu chưa có. */
    static synchronized float get() { return stable; }

    /** Bản sao vị trí với hướng đã làm mượt (bỏ hướng nếu chưa có hướng ổn định). */
    static Location apply(Location l) {
        Location c = new Location(l);
        float h = get();
        if (Float.isNaN(h)) c.removeBearing(); else c.setBearing(h);
        return c;
    }
}
