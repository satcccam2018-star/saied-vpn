// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Process;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Quyền ứng dụng (30/11, chủ xe: "phần xin quyền không hiển thị hộp thoại xin quyền, phải cấp quyền qua lệnh… làm cho Car Home đi").
 * Trên xe hộp xin quyền gốc của Android không hiện → app cài thêm (Waze, WYN…) không có quyền. Car Home ký khoá platform nên được
 * GRANT_RUNTIME_PERMISSIONS / REVOKE_RUNTIME_PERMISSIONS (mức signature) → tự cấp / thu quyền thay hộp thoại gốc, nhưng CHỈ khi
 * chủ xe bấm "Cho phép" trên hộp của Car Home hoặc bật trong Cài đặt → Quyền ứng dụng. Không cấp ngầm.
 *
 * Chỉ xét quyền "nguy hiểm" (runtime) mà app tự khai báo; gom theo nhóm dễ hiểu (Vị trí, Micro, Máy ảnh…). Bỏ qua app hệ thống
 * và app của Car Home (vn.carhome.*).
 */
final class AppPerms {
    static final String TAG = "CarHomePerms";

    /** Nhóm quyền → tên tiếng Việt (theo nhóm của Android 8.1). */
    static final LinkedHashMap<String, String> GROUP_NAMES = new LinkedHashMap<>();
    static {
        GROUP_NAMES.put("android.permission-group.LOCATION", "Vị trí");
        GROUP_NAMES.put("android.permission-group.MICROPHONE", "Micro");
        GROUP_NAMES.put("android.permission-group.CAMERA", "Máy ảnh");
        GROUP_NAMES.put("android.permission-group.CONTACTS", "Danh bạ");
        GROUP_NAMES.put("android.permission-group.PHONE", "Điện thoại");
        GROUP_NAMES.put("android.permission-group.STORAGE", "Bộ nhớ (ảnh, tệp)");
        GROUP_NAMES.put("android.permission-group.SMS", "Tin nhắn");
        GROUP_NAMES.put("android.permission-group.CALENDAR", "Lịch");
        GROUP_NAMES.put("android.permission-group.SENSORS", "Cảm biến cơ thể");
        GROUP_NAMES.put("", "Khác");
    }

    /** Một nhóm quyền của một app: các quyền trong nhóm, bao nhiêu đã cấp. */
    static final class Group {
        final String id, name;
        final ArrayList<String> perms = new ArrayList<>();
        int granted;
        Group(String id, String name) { this.id = id; this.name = name; }
        boolean allGranted() { return granted == perms.size(); }
    }

    /** App của Car Home (vn.carhome.*), cài thêm (không phải app hệ thống): chỉ để hiện trong trang Quyền, không tự hỏi khi mở. */
    static boolean ownApp(Context c, ApplicationInfo ai) {
        return ai.packageName.startsWith("vn.carhome.")
                && (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0;
    }

    private static long micAskAt;

    /**
     * MinAI cần micro. Đã có quyền → true. Chưa có: lần chạm đầu chỉ báo (trả false); chạm lần nữa trong 20 giây = chủ xe đồng ý
     * → Car Home tự cấp RECORD_AUDIO cho chính nó (GRANT_RUNTIME_PERMISSIONS, khoá platform) rồi trả kết quả. Không cấp ngầm.
     */
    static boolean micReady(Context c) {
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true;
        long now = android.os.SystemClock.uptimeMillis();
        if (micAskAt != 0 && now - micAskAt < 20_000) {
            micAskAt = 0;
            try {
                PackageManager.class.getMethod("grantRuntimePermission", String.class, String.class, android.os.UserHandle.class)
                        .invoke(c.getPackageManager(), c.getPackageName(), android.Manifest.permission.RECORD_AUDIO, Process.myUserHandle());
                Log.i(TAG, "chủ xe cho phép: Car Home tự cấp quyền micro");
            } catch (Throwable e) {
                Log.w(TAG, "tự cấp micro lỗi: " + (e.getCause() != null ? e.getCause() : e));
            }
            return c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        micAskAt = now;
        return false;
    }

    static boolean eligible(Context c, String pkg) {
        if (pkg == null || pkg.startsWith("vn.carhome.") || pkg.equals(c.getPackageName())) return false;
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
            return (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    /** Các nhóm quyền nguy hiểm app khai báo (đã gom), kèm trạng thái cấp. Rỗng nếu app không xin gì. */
    static List<Group> groups(Context c, String pkg) {
        ArrayList<Group> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        PackageInfo pi;
        try { pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS); } catch (PackageManager.NameNotFoundException e) { return out; }
        if (pi.requestedPermissions == null) return out;
        LinkedHashMap<String, Group> by = new LinkedHashMap<>();
        for (int i = 0; i < pi.requestedPermissions.length; i++) {
            String p = pi.requestedPermissions[i];
            PermissionInfo inf;
            try { inf = pm.getPermissionInfo(p, 0); } catch (PackageManager.NameNotFoundException e) { continue; }
            if ((inf.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS) continue;
            String gid = inf.group != null && GROUP_NAMES.containsKey(inf.group) ? inf.group : "";
            Group g = by.get(gid);
            if (g == null) { g = new Group(gid, GROUP_NAMES.get(gid)); by.put(gid, g); }
            g.perms.add(p);
            boolean ok = (pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
            if (ok) g.granted++;
        }
        for (String k : GROUP_NAMES.keySet()) if (by.containsKey(k)) out.add(by.get(k));
        return out;
    }

    static boolean missing(List<Group> gs) { for (Group g : gs) if (!g.allGranted()) return true; return false; }

    /** Cấp (on = true) hoặc thu cả nhóm. Trả số quyền đổi được. */
    static int set(Context c, String pkg, Group g, boolean on) {
        int n = 0;
        PackageManager pm = c.getPackageManager();
        for (String p : g.perms) {
            try {
                PackageManager.class.getMethod(on ? "grantRuntimePermission" : "revokeRuntimePermission",
                        String.class, String.class, android.os.UserHandle.class).invoke(pm, pkg, p, Process.myUserHandle());
                n++;
            } catch (Throwable e) {
                Log.w(TAG, (on ? "cấp " : "thu ") + p + " cho " + pkg + " lỗi: " + (e.getCause() != null ? e.getCause() : e));
            }
        }
        Log.i(TAG, (on ? "cấp " : "thu ") + g.name + " (" + n + "/" + g.perms.size() + ") cho " + pkg);
        return n;
    }

    // ---------- nhớ "Không, đừng hỏi lại" ----------
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("carhome_perms", Context.MODE_PRIVATE); }
    /** Đã bảo đừng hỏi: nhớ danh sách nhóm lúc đó; app xin thêm nhóm MỚI thì hỏi lại. */
    static boolean muted(Context c, String pkg, List<Group> gs) {
        String s = p(c).getString("mute:" + pkg, null);
        if (s == null) return false;
        for (Group g : gs) if (!g.allGranted() && !(("," + s + ",").contains("," + g.id + ","))) return false;
        return true;
    }
    static void mute(Context c, String pkg, List<Group> gs) {
        StringBuilder b = new StringBuilder();
        for (Group g : gs) b.append(g.id).append(',');
        p(c).edit().putString("mute:" + pkg, b.toString()).apply();
    }
    static void unmute(Context c, String pkg) { p(c).edit().remove("mute:" + pkg).apply(); }

    /** Tắt hẳn app rồi mở lại (sau khi cấp quyền, app đã bị từ chối lúc mở thường phải chạy lại mới dùng quyền). */
    static void restart(Context c, String pkg) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.class.getMethod("forceStopPackage", String.class).invoke(am, pkg);
        } catch (Throwable e) { Log.w(TAG, "tắt " + pkg + " lỗi: " + e); }
        android.content.Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) { i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); try { c.startActivity(i); } catch (RuntimeException ignored) { } }
    }

    static CharSequence label(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

    static android.graphics.drawable.Drawable icon(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationIcon(pkg); } catch (PackageManager.NameNotFoundException e) { return null; }
    }

    /** App cài thêm (không phải hệ thống, không phải Car Home) có xin quyền nguy hiểm — cho trang Quyền ứng dụng. */
    static List<String> apps(Context c) {
        ArrayList<String> out = new ArrayList<>();
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0))
            if ((eligible(c, ai.packageName) || ownApp(c, ai)) && !groups(c, ai.packageName).isEmpty()) out.add(ai.packageName);
        out.sort((a, b) -> String.valueOf(label(c, a)).compareToIgnoreCase(String.valueOf(label(c, b))));
        // 01/12: Car Home cài qua Cửa hàng (xe bạn chủ xe) không được cấp micro, mà trang này bỏ qua chính Car Home →
        // liệt kê cả Car Home (đứng đầu) và các app vn.carhome.* để bật tay.
        if (out.remove(c.getPackageName())) out.add(0, c.getPackageName());
        return out;
    }
}
