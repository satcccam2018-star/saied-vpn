// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

/**
 * Trợ lý giọng nói tiếng Trung của hãng (com.qinggan.speechservice) giữ micro liên tục → MinAI nghe kém. Trên xe chủ xe đã
 * tắt bằng `pm disable-user` (root, 2026-11-22). Từ 2026-11-26 (chủ xe duyệt) Car Home tự làm việc này — KHÔNG cần root,
 * nhờ ký cùng khoá hệ thống (quyền CHANGE_COMPONENT_ENABLED_STATE) — để xe bạn bè (không root) cũng dùng được MinAI.
 *
 * Công tắc "Tắt giọng nói tiếng Trung" trong Cài đặt → Điều khiển:
 *  - Bật (mặc định) + MinAI đã có mã xe: tắt app đó. App của hãng "persistent" nên tiến trình đang chạy KHÔNG dừng được
 *    (0.64 kiểm: còn chạy thì báo khởi động lại màn hình một lần); đã tắt thì lần bật xe sau Android không chạy nó nữa.
 *  - Tắt công tắc: bật lại app của hãng; nó chạy lại hẳn sau khi khởi động lại màn hình.
 * Chưa có mã MinAI thì không đụng (để xe vẫn có trợ lý giọng nói của hãng). Không sửa /system: chỉ đổi trạng thái bật/tắt
 * của app (giống bấm "Tắt" trong Cài đặt ứng dụng), đảo lại được bất cứ lúc nào.
 */
final class VendorVoice {
    static final String PKG = "com.qinggan.speechservice";
    private static final String TAG = "CarHomeVendorVoice";

    private VendorVoice() {}

    static void apply(Context c) {
        PackageManager pm = c.getPackageManager();
        int state;
        try {
            pm.getPackageInfo(PKG, 0);
            state = pm.getApplicationEnabledSetting(PKG);
        } catch (Exception e) {
            return; // xe không có app này
        }
        boolean disabled = state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        boolean want = Features.on(c, Features.VENDOR_VOICE_OFF) && MinAiServer.configured(c);
        try {
            if (want && !disabled) {
                pm.setApplicationEnabledSetting(PKG, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
                try { // dừng tiến trình đang chạy (đã tắt thì Android không khởi động lại)
                    ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                    ActivityManager.class.getMethod("forceStopPackage", String.class).invoke(am, PKG);
                } catch (Exception e) { Log.w(TAG, "không dừng được: " + e); }
                Log.i(TAG, "đã tắt giọng nói tiếng Trung của hãng (nhường micro cho MinAI)");
                // 0.64: app của hãng là "persistent" + tài khoản hệ thống → Android không cho dừng; tiến trình chạy từ lúc
                // bật xe còn giữ micro tới khi khởi động lại màn hình. Báo một lần để người dùng biết.
                if (running(c)) toast(c, "Đã tắt trợ lý tiếng Trung. Khởi động lại màn hình xe một lần để MinAI dùng được micro");
            } else if (!want && disabled && !Features.on(c, Features.VENDOR_VOICE_OFF)) {
                pm.setApplicationEnabledSetting(PKG, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0);
                Log.i(TAG, "đã bật lại giọng nói tiếng Trung của hãng (chạy lại hẳn sau khi khởi động lại màn hình)");
            }
        } catch (SecurityException e) {
            Log.w(TAG, "không đổi được (Car Home không cùng khoá hệ thống?): " + e);
        }
    }

    // ===== 0.63 (2026-12-01): MinAI mở micro mà micro bận =====

    private static boolean vendorEnabled(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            pm.getPackageInfo(PKG, 0);
            int st = pm.getApplicationEnabledSetting(PKG);
            return st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    && st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        } catch (Exception e) {
            return false; // xe không có app này
        }
    }

    /**
     * Micro bận lúc MinAI cần nghe: nếu công tắc "Tắt giọng nói tiếng Trung" đang bật VÀ đã có mã MinAI (chủ xe chốt
     * 2026-12-01: chỉ tắt khi có mã) mà trợ lý của hãng còn chạy → tắt ngay (như apply) và trả true để thử nghe lại.
     * Chạy được trên luồng phụ.
     */
    static boolean freeMic(Context c) {
        if (BuildConfig.LITE) return false;
        if (!Features.on(c, Features.VENDOR_VOICE_OFF) || !MinAiServer.configured(c) || !vendorEnabled(c)) return false;
        // (đã tắt mà vẫn chạy thì không làm gì được ở đây: busyMessage báo khởi động lại màn hình)
        Log.i(TAG, "micro bận → tắt trợ lý tiếng Trung ngay");
        apply(c);
        return !vendorEnabled(c);
    }

    /** Câu báo khi vẫn không mở được micro: nói rõ vì sao (không có dấu chấm cuối, nơi gọi tự thêm). */
    static String busyMessage(Context c) {
        boolean vendor = !BuildConfig.LITE && vendorEnabled(c);
        if (vendor && !MinAiServer.configured(c))
            return "Chưa nhập mã MinAI nên trợ lý tiếng Trung của xe vẫn giữ micro. Nhập mã ở lưới Ứng dụng → Máy chủ MinAI";
        if (vendor && !Features.on(c, Features.VENDOR_VOICE_OFF))
            return "Trợ lý tiếng Trung đang giữ micro. Bật “Tắt giọng nói tiếng Trung” ở Cài đặt → Điều khiển";
        // 0.64 (xe bạn chủ xe 2026-12-02): đã tắt nhưng tiến trình cũ vẫn chạy → chỉ khởi động lại màn hình mới hết
        if (!BuildConfig.LITE && !vendor && installed(c) && running(c))
            return "Trợ lý tiếng Trung đã tắt nhưng vẫn còn chạy từ lúc bật xe và giữ micro. Khởi động lại màn hình xe một lần là hết";
        String who = micHolder(c);
        if (who != null) return "Micro đang bị " + who + " dùng";
        return "Micro đang bị app khác dùng";
    }

    private static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** Tiến trình trợ lý của hãng còn chạy không (Car Home có REAL_GET_TASKS nên thấy cả tiến trình hệ thống). */
    static boolean running(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            java.util.List<ActivityManager.RunningAppProcessInfo> ps = am.getRunningAppProcesses();
            if (ps != null && ps.size() > 1) {
                for (ActivityManager.RunningAppProcessInfo p : ps)
                    if (PKG.equals(p.processName) || p.processName.startsWith(PKG + ":")) return true;
                return false;
            }
        } catch (Exception ignored) { }
        java.io.File[] fs = new java.io.File("/proc").listFiles(); // dự phòng: đọc tên tiến trình
        if (fs != null) for (java.io.File f : fs) {
            if (!f.getName().matches("\\d+")) continue;
            try (java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(f, "cmdline"))) {
                byte[] b = new byte[128]; int n = in.read(b);
                if (n > 0 && new String(b, 0, n).split("\u0000")[0].equals(PKG)) return true;
            } catch (Exception ignored) { }
        }
        return false;
    }

    private static void toast(Context c, String msg) {
        final Context app = c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show());
    }

    /** Tên app đang thu âm (Android 8.1: getClientPackageName ẩn, Car Home có MODIFY_AUDIO_ROUTING nên được thấy tên). */
    static String micHolder(Context c) {
        try {
            android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            for (android.media.AudioRecordingConfiguration rc : am.getActiveRecordingConfigurations()) {
                String pkg;
                try { pkg = (String) rc.getClass().getMethod("getClientPackageName").invoke(rc); }
                catch (Exception e) { continue; }
                if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) continue;
                Log.i(TAG, "app đang giữ micro: " + pkg);
                try {
                    PackageManager pm = c.getPackageManager();
                    android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    // ~40 app của hãng dùng chung tài khoản hệ thống: Android chỉ báo tên app đầu tiên → dễ nhầm
                    if (ai.uid == android.os.Process.SYSTEM_UID) return "app hệ thống của xe";
                    return "“" + pm.getApplicationLabel(ai) + "” (" + pkg + ")";
                } catch (Exception e) { return pkg; }
            }
        } catch (Exception e) {
            Log.w(TAG, "không đọc được app giữ micro: " + e);
        }
        return null;
    }
}
