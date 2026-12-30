// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

/**
 * Điểm (kinh độ, vĩ độ) — thay org.maplibre.geojson.Point từ khi bản đồ thành app riêng (2026-11-25): Car Home không còn
 * kèm thư viện MapLibre. Giữ đúng tên hàm cũ để mã dẫn đường không phải đổi.
 */
final class Point {
    private final double lon, lat;

    private Point(double lon, double lat) { this.lon = lon; this.lat = lat; }

    static Point fromLngLat(double lon, double lat) { return new Point(lon, lat); }

    double longitude() { return lon; }

    double latitude() { return lat; }
}
