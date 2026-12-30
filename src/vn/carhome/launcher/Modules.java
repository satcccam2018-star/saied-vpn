// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Module rời của Car Home (2026-11-25, chủ xe yêu cầu): CarPlay (sau này cả Bản đồ) là app riêng, KHÔNG cài kèm Car Home.
 * Chạm vào mà chưa có → hỏi "… chưa tải. Có muốn tải về không?" → tải từ máy chủ, kiểm tra rồi tự cài.
 *
 * Nơi tải: tệp danh mục JSON trên máy chủ (CATALOG), dạng
 *   {"apps": {"carplay": {"package": "vn.carhome.carplay", "version": 2, "url": "https://…/CarPlay.apk",
 *                          "sha256": "…64 ký tự hex…"}}}
 * Cửa hàng riêng sau này dùng lại đúng danh mục + hàm install() này.
 *
 * An toàn: chỉ cài khi (1) mã băm SHA-256 khớp danh mục, (2) tên gói khớp, (3) app được ký CÙNG khoá với Car Home —
 * máy chủ có bị sửa tệp cũng không cài được app lạ. Cài bằng PackageInstaller (Car Home ký khoá hệ thống nên có quyền
 * INSTALL_PACKAGES, cài thẳng không hỏi); không có quyền thì Android tự hiện màn xác nhận.
 */
final class Modules {
    private static final String TAG = "CarHomeModules";

    static final class Module {
        final String id, pkg, label;
        Module(String id, String pkg, String label) { this.id = id; this.pkg = pkg; this.label = label; }
    }

    static final Module CARPLAY = new Module("carplay", CarPlayPanel.PKG, "CarPlay");
    static final Module MAP = new Module("map", MapPanel.PKG, "Bản đồ");
    static final Module YOUTUBE = new Module("youtube", YtPanel.PKG, "YouTube");

    /** Danh mục mặc định trên máy chủ của chủ xe; bản chia sẻ không có máy chủ. Đổi được bằng prefs "apps_catalog". */
    private static final String CATALOG = BuildConfig.LITE ? "" : "https://minai.shoptq.vn/carhome/apps/catalog.json";
    private static final String ACTION_DONE = "vn.carhome.launcher.MODULE_INSTALLED";

    private Modules() {}

    static boolean installed(Context c, Module m) {
        try { c.getPackageManager().getPackageInfo(m.pkg, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    static String catalogUrl(Context c) {
        String u = c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getString("apps_catalog", "");
        return u.isEmpty() ? CATALOG : u;
    }

    static final String STORE_PKG = "vn.carhome.store";

    /**
     * 0.65 (02/12, chủ xe: "chưa tải CarPlay mà chạm vào CarPlay vẫn báo đang chờ hộp"): app CarPlay chưa cài → báo rõ phải vào
     * Cửa hàng tải CarPlay, nút mở thẳng Cửa hàng (không có Cửa hàng thì tải thẳng như cũ). Trả true nếu ĐÃ cài (gọi tiếp được).
     */
    static boolean requireCarPlay(Activity a, Runnable afterInstall) {
        if (installed(a, CARPLAY)) return true;
        Intent store = a.getPackageManager().getLaunchIntentForPackage(STORE_PKG);
        AlertDialog.Builder b = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Chưa cài CarPlay")
                .setMessage("Xe chưa có app CarPlay nên chưa dùng được hộp CarPlay.\n\nVào Cửa hàng → thẻ CarPlay → bấm Cài, "
                        + "cài xong chạm lại ô CarPlay.")
                .setNegativeButton("Để sau", null);
        if (store != null) b.setPositiveButton("Mở Cửa hàng", (d, w) -> {
            try { a.startActivity(store.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (RuntimeException e) { Toast.makeText(a, "Không mở được Cửa hàng", Toast.LENGTH_LONG).show(); }
        });
        else b.setPositiveButton("Tải CarPlay", (d, w) -> download(a, CARPLAY, afterInstall));
        b.show();
        return false;
    }

    /** 0.66: app Android Auto (vn.carhome.aa) chưa cài → báo vào Cửa hàng tải. Trả true nếu đã cài. */
    static boolean requireAndroidAuto(Activity a) {
        if (CarPlayPanel.aaInstalled(a)) return true;
        Intent store = a.getPackageManager().getLaunchIntentForPackage(STORE_PKG);
        AlertDialog.Builder b = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Chưa cài Android Auto")
                .setMessage("Xe chưa có app Android Auto của Car Home.\n\nVào Cửa hàng → thẻ Android Auto → bấm Cài, cài xong chạm lại ô CarPlay → Android Auto.")
                .setNegativeButton("Để sau", null);
        if (store != null) b.setPositiveButton("Mở Cửa hàng", (d, w) -> {
            try { a.startActivity(store.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (RuntimeException e) { Toast.makeText(a, "Không mở được Cửa hàng", Toast.LENGTH_LONG).show(); }
        });
        b.show();
        return false;
    }

    /** Hỏi tải module; tải + cài xong gọi done (luồng chính). */
    static void askDownload(Activity a, Module m, Runnable done) {
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(m.label + " chưa tải")
                .setMessage(m.label + " chưa được cài trên xe. Có muốn tải về không?")
                .setPositiveButton("Tải về", (d, w) -> download(a, m, done))
                .setNegativeButton("Để sau", null)
                .show();
    }

    private static void download(Activity a, Module m, Runnable done) {
        String cat = catalogUrl(a);
        if (cat.isEmpty()) { Toast.makeText(a, "Chưa có nơi tải " + m.label, Toast.LENGTH_LONG).show(); return; }
        final AlertDialog prog = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Đang tải " + m.label).setMessage("Đang nối máy chủ…").setCancelable(false).show();
        final Handler ui = new Handler(Looper.getMainLooper());
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            String err;
            File f = new File(app.getCacheDir(), m.id + ".apk");
            try {
                Log.i(TAG, "danh mục: " + cat);
                JSONObject e = new JSONObject(new String(get(cat, null, null), "UTF-8")).getJSONObject("apps").getJSONObject(m.id);
                String url = e.getString("url"), sha = e.getString("sha256").toLowerCase(java.util.Locale.US);
                Log.i(TAG, "tải " + m.id + " từ " + url);
                if (!m.pkg.equals(e.optString("package", m.pkg))) throw new Exception("danh mục sai tên gói");
                try (OutputStream out = new FileOutputStream(f)) {
                    get(url, out, pct -> ui.post(() -> prog.setMessage("Đã tải " + pct + "%")));
                }
                ui.post(() -> prog.setMessage("Đang kiểm tra…"));
                if (!sha.equals(sha256(f))) throw new Exception("tệp tải về bị lỗi (mã băm không khớp)");
                checkPackage(app, f, m);
                ui.post(() -> prog.setMessage("Đang cài…"));
                install(app, f, m, ok -> ui.post(() -> {
                    prog.dismiss();
                    f.delete();
                    if (ok) {
                        Toast.makeText(app, "Đã cài " + m.label, Toast.LENGTH_SHORT).show();
                        if (done != null) done.run();
                    } else Toast.makeText(app, "Cài " + m.label + " không thành công", Toast.LENGTH_LONG).show();
                }));
                return;
            } catch (Exception e) {
                Log.w(TAG, "tải " + m.id + " lỗi", e);
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            f.delete();
            final String msg = err;
            ui.post(() -> {
                prog.dismiss();
                Toast.makeText(app, "Không tải được " + m.label + ": " + msg, Toast.LENGTH_LONG).show();
            });
        }, "CarHomeModuleDl").start();
    }

    interface Progress { void at(int pct); }

    /** Tải về (out == null: trả byte[]; có out: ghi vào out, trả null). */
    private static byte[] get(String url, OutputStream out, Progress p) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", "CarHome");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("máy chủ trả mã " + code);
            long total = c.getContentLengthLong(), got = 0;
            int lastPct = -1;
            OutputStream o = out != null ? out : new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[64 * 1024];
                for (int n; (n = in.read(b)) > 0; ) {
                    o.write(b, 0, n);
                    got += n;
                    if (p != null && total > 0) {
                        int pct = (int) (got * 100 / total);
                        if (pct != lastPct) { lastPct = pct; p.at(pct); }
                    }
                }
            }
            return out == null ? ((ByteArrayOutputStream) o).toByteArray() : null;
        } finally {
            c.disconnect();
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[64 * 1024];
            for (int n; (n = in.read(b)) > 0; ) md.update(b, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** Tệp phải đúng tên gói và ký cùng khoá với Car Home. */
    @SuppressWarnings("deprecation")
    private static void checkPackage(Context c, File f, Module m) throws Exception {
        PackageManager pm = c.getPackageManager();
        PackageInfo apk = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (apk == null) throw new Exception("tệp không phải app Android");
        if (!m.pkg.equals(apk.packageName)) throw new Exception("tệp là app khác (" + apk.packageName + ")");
        Signature[] mine = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
        if (apk.signatures == null || !Arrays.equals(mine, apk.signatures)) throw new Exception("app không cùng khoá ký với Car Home");
    }

    interface Result { void done(boolean ok); }

    private static void install(Context c, File f, Module m, Result r) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(m.pkg);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite(m.id, 0, f.length())) {
                byte[] b = new byte[64 * 1024];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                s.fsync(out);
            }
            String action = ACTION_DONE + "." + id;
            c.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) { // không có quyền cài thẳng: Android hỏi người dùng
                        Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                        if (confirm != null) ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    }
                    ctx.unregisterReceiver(this);
                    Log.i(TAG, "cài " + m.id + ": " + st + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                    r.done(st == PackageInstaller.STATUS_SUCCESS);
                }
            }, new IntentFilter(action));
            PendingIntent pend = PendingIntent.getBroadcast(c, id, new Intent(action).setPackage(c.getPackageName()), 0);
            s.commit(pend.getIntentSender());
        }
    }
}
