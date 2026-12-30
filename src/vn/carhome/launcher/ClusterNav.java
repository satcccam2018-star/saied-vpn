// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

/**
 * Đưa chỉ dẫn rẽ lên ĐỒNG HỒ (ICM 12,3") — 2026-11-24, chủ xe thử thật và duyệt: đồng hồ hiện mũi tên + khoảng cách + tên
 * đường; phông đồng hồ thiếu chữ có dấu tiếng Việt nên tên đường gửi KHÔNG DẤU.
 *
 * Không tự ghi khung CAN: gọi dịch vụ của hãng `qg.canbus` (ICanBusService), lệnh 50 updateNaviInfo(NaviSrcInfo) — dịch vụ
 * tự chia khung, gửi sang đồng hồ, chờ đồng hồ trả lời và gửi lại. Chỉ là thông tin hiển thị. Không đụng /system.
 * Gói NaviSrcInfo (thứ tự đọc trong VehicleService): GuideState (Parcelable: tên lớp + thứ tự), tbtInfoID, directionId,
 * heading, destDistance, nextDistance, remainTime, param, currentRoadName, turnRoadName, roundAboutAngle, roundAboutNum,
 * roundAboutOut, destName, bStraight.
 *
 * Chỉ gửi khi có thay đổi, tối đa 1 lần / giây, trên luồng phụ. Máy ảo không có dịch vụ → bỏ qua lặng lẽ.
 */
final class ClusterNav {
    private static final String TAG = "CarHomeCluster";
    private static final int TX_UPDATE_NAVI = 50;
    private static final String IFACE = "com.qinggan.canbus.ICanBusService";
    // GuideState (thứ tự enum của hãng)
    static final int GS_AUTO_STOP = 1, GS_MAN_STOP = 2, GS_YAW = 3, GS_GUIDING = 5;

    private static HandlerThread thread;
    private static Handler work;
    private static String lastKey;
    private static long lastSent;
    private static boolean shown;

    private ClusterNav() {}

    private static synchronized Handler work() {
        if (work == null) {
            thread = new HandlerThread("CarHomeCluster");
            thread.start();
            work = new Handler(thread.getLooper());
        }
        return work;
    }

    /** Loại rẽ (sign kiểu GraphHopper từ máy chủ) → mã mũi tên của đồng hồ (tbtInfoID, đọc từ getTBTIconInfo của hãng). */
    static int tbtFor(int sign) {
        switch (sign) {
            case -2: return 7;          // rẽ trái
            case 2: return 3;           // rẽ phải
            case -1: case -7: return 8; // chếch / đi về bên trái
            case 1: case 7: return 2;   // chếch / đi về bên phải
            case -3: return 6;          // ngoặt gấp trái
            case 3: return 4;           // ngoặt gấp phải
            case -98: case -8: case 8: return 5; // quay đầu
            case 6: return 9;           // vào vòng xuyến
            case -6: return 10;         // ra vòng xuyến
            case 4: return 24;          // đích
            case 5: return 25;          // điểm dừng
            default: return 1;          // đi thẳng
        }
    }

    /**
     * Dòng tên đường hiện tại kèm giới hạn tốc độ (chủ xe chốt 2026-11-24: gói chỉ dẫn của đồng hồ không có ô giới hạn
     * → ghi vào dòng tên đường): "50 km/h · Khuc Hao"; đang vượt: "QUA TOC DO 50 · Khuc Hao".
     */
    static String withLimit(String street) {
        return street; // 28/11: đã gỡ cảnh báo tốc độ của Car Home (chủ xe yêu cầu) → chỉ còn tên đường
    }

    /** Bỏ dấu tiếng Việt (phông đồng hồ không có chữ có dấu). */
    static String plain(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.replace('đ', 'd').replace('Đ', 'D').trim();
        return n.length() > 40 ? n.substring(0, 40) : n;
    }

    /** Gửi trạng thái dẫn đường hiện tại (gọi mỗi lần NavGuide đổi; tự bỏ trùng và giới hạn 1 lần / giây). */
    static void guide(int state, int sign, int nextDist, int destDist, int remainSec, String curRoad, String turnRoad, String dest) {
        // 30/11: cùng chỉ dẫn này cho cột trái riutube toàn màn hình (chữ có dấu, không phụ thuộc công tắc đồng hồ)
        if (state == GS_GUIDING || state == GS_YAW) YtPanel.nav(state == GS_YAW ? 99 : sign, nextDist, destDist, remainSec, turnRoad, dest);
        if (!Features.on(Features.CLUSTER)) { end(false); return; } // tắt trong Cài đặt Car Home: xoá chỉ dẫn đang hiện
        final int tbt = tbtFor(sign);
        final int nd = Math.max(0, Math.round(nextDist / 10f) * 10), dd = Math.max(0, Math.round(destDist / 10f) * 10);
        final String cr = plain(curRoad), tr = plain(turnRoad), dn = plain(dest);
        String key = state + "|" + tbt + "|" + nd + "|" + dd / 100 + "|" + cr + "|" + tr + "|" + dn;
        long now = SystemClock.uptimeMillis();
        if (key.equals(lastKey) || (state == GS_GUIDING && shown && now - lastSent < 1000)) return;
        lastKey = key;
        lastSent = now;
        shown = state == GS_GUIDING || state == GS_YAW;
        final int rs = Math.max(0, remainSec);
        work().post(() -> send(state, tbt, dd, nd, rs, cr.isEmpty() ? " " : cr, tr.isEmpty() ? " " : tr, dn, sign == 0));
    }

    /** Kết thúc dẫn đường: đồng hồ xoá chỉ dẫn. */
    static void end(boolean arrived) {
        YtPanel.navEnd();
        if (!shown && lastKey == null) return;
        shown = false;
        lastKey = null;
        final int st = arrived ? GS_AUTO_STOP : GS_MAN_STOP;
        work().post(() -> send(st, 1, 0, 0, 0, " ", " ", "", false));
    }

    private static void send(int state, int tbt, int destDist, int nextDist, int remainSec, String cur, String turn, String dest,
                             boolean straight) {
        IBinder b;
        try {
            b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "qg.canbus");
        } catch (Exception e) { return; }
        if (b == null) return; // máy ảo / xe khác: không có dịch vụ
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(1); // khác null
            d.writeString("com.qinggan.canbus.GuideState"); // writeParcelable: tên lớp …
            d.writeInt(state);                                // … rồi thứ tự enum
            d.writeInt(tbt);
            d.writeInt(0);          // directionId
            d.writeInt(0);          // heading
            d.writeInt(destDist);
            d.writeInt(nextDist);
            d.writeInt(remainSec);
            d.writeInt(0);          // param
            d.writeString(cur);
            d.writeString(turn);
            d.writeString("0");     // roundAboutAngle
            d.writeInt(0);          // roundAboutNum
            d.writeInt(0);          // roundAboutOut
            d.writeString(dest);
            d.writeInt(straight ? 1 : 0);
            b.transact(TX_UPDATE_NAVI, d, r, 0);
            r.readException();
            Log.i(TAG, "đồng hồ ← " + state + " mũi tên " + tbt + " còn " + nextDist + " m · " + turn);
        } catch (Exception e) {
            Log.w(TAG, "không gửi được sang đồng hồ: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
