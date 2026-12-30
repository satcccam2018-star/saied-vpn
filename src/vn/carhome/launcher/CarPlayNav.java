// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;

/**
 * Chỉ dẫn rẽ của BẢN ĐỒ IPHONE (Apple Maps / Google Maps qua CarPlay) lên ĐỒNG HỒ taplo (2026-11-27, chủ xe yêu cầu).
 * App CarPlay chuyển nguyên gói chữ (JSON) mà hộp CPC200 gửi; ở đây đọc ra thao tác rẽ, khoảng cách, tên đường rồi đưa qua
 * ClusterNav (đường đã chạy thật trên xe 24/11). Bản đồ riêng của Car Home (NavGuide) đang dẫn đường thì nó được ưu tiên.
 *
 * CHƯA BIẾT ĐÚNG tên khoá hộp dùng (chưa đọc được gói thật trên xe) → tìm theo tên gần đúng: khoá có "maneuver"/"turn" (kiểu rẽ),
 * "distance"+"maneuver|turn|next" (mét tới chỗ rẽ), "remain|destination"+"distance" (mét còn lại), "time" (giây còn lại),
 * "road|street" (tên đường). Kiểu rẽ là số theo bảng thao tác của CarPlay (iAP2 RouteGuidanceManeuverType) — sẽ chỉnh lại khi có
 * gói thật. 15 giây không có gói mới → coi như iPhone thôi dẫn đường, xoá chỉ dẫn trên đồng hồ.
 */
final class CarPlayNav {
    private static final String TAG = "CarHomeCarPlayNav";
    private static final long STALE_MS = 15_000;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean showing;

    private CarPlayNav() {}

    private static final Runnable stale = () -> {
        if (showing && !NavGuide.active()) { Log.i(TAG, "iPhone thôi gửi chỉ dẫn → xoá trên đồng hồ"); ClusterNav.end(false); }
        showing = false;
    };

    static void onJson(String json) {
        if (json == null) return;
        JSONObject j;
        try { j = new JSONObject(json); } catch (Exception e) { Log.w(TAG, "gói chỉ dẫn không đọc được: " + json); return; }
        int man = Integer.MIN_VALUE;
        double next = -1, remain = -1;
        int remainSec = -1;
        String road = "", turnRoad = "", dest = "";
        boolean ended = false;
        for (Iterator<String> it = j.keys(); it.hasNext(); ) {
            String k = it.next(), l = k.toLowerCase(Locale.US);
            Object v = j.opt(k);
            if ((l.contains("maneuver") || l.contains("turn")) && l.contains("type") && v instanceof Number) man = ((Number) v).intValue();
            else if (l.contains("distance") && (l.contains("maneuver") || l.contains("turn") || l.contains("next"))) next = num(v);
            else if (l.contains("distance") && (l.contains("remain") || l.contains("dest"))) remain = num(v);
            else if (l.contains("time") && (l.contains("remain") || l.contains("dest") || l.contains("arriv"))) remainSec = (int) num(v);
            else if ((l.contains("road") || l.contains("street")) && v instanceof String) {
                if (l.contains("after") || l.contains("next") || l.contains("turn")) turnRoad = (String) v; else road = (String) v;
            } else if (l.contains("dest") && l.contains("name") && v instanceof String) dest = (String) v;
            else if (l.contains("status") || l.contains("state")) { double s = num(v); if (s == 0) ended = true; }
        }
        Log.i(TAG, "chỉ dẫn iPhone: rẽ=" + man + " còn " + next + " m, tới đích " + remain + " m / " + remainSec + " s, đường " + road + " → " + turnRoad);
        if (NavGuide.active()) return; // bản đồ của Car Home đang dẫn: không ghi đè
        main.removeCallbacks(stale);
        if (ended || (man == Integer.MIN_VALUE && next < 0)) { stale.run(); return; }
        showing = true;
        ClusterNav.guide(ClusterNav.GS_GUIDING, sign(man), (int) Math.max(0, next), (int) Math.max(0, remain), remainSec,
                road, turnRoad.isEmpty() ? road : turnRoad, dest);
        main.postDelayed(stale, STALE_MS);
    }

    private static double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return Double.parseDouble(String.valueOf(v).replaceAll("[^0-9.\\-]", "")); } catch (Exception e) { return -1; }
    }

    /** Thao tác CarPlay (iAP2) → mã rẽ kiểu GraphHopper mà ClusterNav dùng (−3 ngoặt trái … 3 ngoặt phải, 4 đích, 6 vòng xuyến, ±7 đi lệch, ±8 quay đầu). */
    static int sign(int m) {
        switch (m) {
            case 1: case 20: return -2;            // rẽ trái
            case 2: case 21: return 2;             // rẽ phải
            case 3: case 5: case 11: return 0;     // đi thẳng / theo đường / bắt đầu
            case 4: case 18: case 19: case 26: return -8; // quay đầu
            case 6: case 7: return 6;              // vòng xuyến
            case 8: case 22: case 52: case 13: return -7; // ra lối / giữ bên trái
            case 9: case 23: case 53: case 14: return 7;  // vào lối / giữ bên phải
            case 10: case 12: case 24: case 25: case 27: return 4; // tới đích
            case 47: return -3;                    // ngoặt gắt trái
            case 48: return 3;                     // ngoặt gắt phải
            case 49: return -1;                    // chếch trái
            case 50: return 1;                     // chếch phải
            default: return m >= 28 && m <= 46 ? 6 : 0; // ra vòng xuyến lối 1..19
        }
    }
}
