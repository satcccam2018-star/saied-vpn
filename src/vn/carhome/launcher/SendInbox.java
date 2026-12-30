// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * "GỬI LÊN XE" (2026-11-26, chủ xe yêu cầu): điện thoại gửi link YouTube (video / danh sách phát) lên máy chủ MinAI (Phím tắt
 * iPhone "Gửi lên xe" trong nút Chia sẻ), Car Home nhận ở đây rồi mở trong ô riutube.
 *
 * Máy chủ (Windows làm): GET {base}/inbox?after=<id cuối đã nhận>&wait=25, Bearer mã xe →
 *   200 {"ok":true,"items":[{"id":12,"type":"youtube","url":"https://…"}]}. Có thể giữ kết nối tới 25 giây chờ món mới
 *   (chờ dài: link tới gần như ngay, ~150 lần hỏi / giờ); trả ngay danh sách rỗng cũng được (xe tự hỏi lại sau 5 giây).
 *   after = id cuối xe đã nhận → máy chủ bỏ các món cũ hơn. Món quá 10 phút máy chủ tự bỏ (xe tắt lúc gửi).
 * Chỉ nhận "youtube" (link youtube.com / youtu.be); loại khác bỏ qua (để dành: điều hoà qua Siri…). Không gửi gì lên máy chủ
 * ngoài mã xe + id.
 */
final class SendInbox {
    private static final String TAG = "CarHomeInbox", P = "carhome", K_LAST = "inbox_last";
    private static volatile Thread thread;

    private SendInbox() {}

    static synchronized void start(Context ctx) {
        if (BuildConfig.LITE || thread != null) return;
        final Context c = ctx.getApplicationContext();
        Thread t = new Thread(() -> loop(c), "CarHomeInbox");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    static synchronized void stop() {
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
    }

    private static void loop(Context c) {
        SharedPreferences sp = c.getSharedPreferences(P, Context.MODE_PRIVATE);
        while (thread == Thread.currentThread()) {
            long wait;
            try {
                if (!MinAiServer.configured(c) || !YtPanel.usable(c)) { wait = 60_000; }
                else {
                    long t0 = SystemClock.uptimeMillis();
                    int code = poll(c, sp);
                    long took = SystemClock.uptimeMillis() - t0;
                    if (code == 200) wait = took > 15_000 ? 0 : 5_000; // máy chủ chờ dài → hỏi lại ngay
                    else if (code == 404 || code == 401 || code == 403) wait = 300_000; // máy chủ chưa có / sai mã: 5 phút
                    else wait = 30_000;
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                wait = 15_000; // mất mạng
            }
            try { if (wait > 0) Thread.sleep(wait); } catch (InterruptedException e) { return; }
        }
    }

    private static int poll(Context c, SharedPreferences sp) throws Exception {
        long last = sp.getLong(K_LAST, 0);
        URL u = new URL(MinAiServer.base(c) + "/inbox?after=" + last + "&wait=25");
        HttpURLConnection h = (HttpURLConnection) u.openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(40_000);
        h.setRequestProperty("Authorization", "Bearer " + MinAiServer.token(c));
        h.setRequestProperty("X-Carhome-Version", BuildConfig.VERSION_NAME);
        try {
            int code = h.getResponseCode();
            if (code != 200) return code;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0 && o.size() < 64_000; ) o.write(b, 0, n);
            }
            JSONArray items = new JSONObject(o.toString("UTF-8")).optJSONArray("items");
            if (items == null) return code;
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                long id = it.optLong("id", 0);
                if (id <= last) continue;
                last = id;
                sp.edit().putLong(K_LAST, last).apply();
                handle(c, it.optString("type", ""), it.optString("url", ""));
            }
            return code;
        } finally {
            h.disconnect();
        }
    }

    /** Một món gửi lên xe (cũng dùng cho lệnh thử trên máy ảo). */
    static void handle(Context ctx, String type, String url) {
        final Context c = ctx.getApplicationContext();
        boolean yt = ("youtube".equals(type) || type.isEmpty())
                && url.matches("(?i)^https?://([a-z0-9-]+\\.)?(youtube\\.com|youtu\\.be)/.*");
        if (!yt) { Log.w(TAG, "bỏ qua món loại '" + type + "'"); return; }
        Log.i(TAG, "nhận link từ điện thoại");
        new Handler(Looper.getMainLooper()).post(() -> {
            MainActivity.showYouTubePanel(); // Car Home đang hiện: mở ô riutube; đang ở app khác: phát nền
            YtPanel.open(c, url, text -> Toast.makeText(c, text, Toast.LENGTH_LONG).show());
        });
    }
}
