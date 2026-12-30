// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

/**
 * Ô lớn đặt chỗ bản đồ (ô 0 của lưới): app Bản đồ (MapPanel) hoặc, từ 2026-11-25 (chủ xe yêu cầu, đã có CarPlay để xem
 * bản đồ), app YouTube (YtPanel). Cả hai đều là app riêng vẽ vào khung của Car Home qua màn hình ảo.
 */
interface SidePanel {
    void place(android.graphics.Rect r, float radiusPx);
    boolean isShown();
    void show(boolean dark);
    /** Thôi vẽ (Car Home bị che / khung bị CarPlay phủ / đổi cỡ). YouTube: tiếng vẫn phát. */
    void destroy();
    /** Chủ xe tắt ô (chạm ô hoặc nút ✕). YouTube: dừng phát hẳn. */
    default void stop() { destroy(); }
    void pause(boolean on);
    void onLowMemory();
}
