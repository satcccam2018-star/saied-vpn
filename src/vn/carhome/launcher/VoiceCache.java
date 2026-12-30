// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Giọng đọc soạn sẵn (2026-11-26, chủ xe duyệt): câu chỉ dẫn / cảnh báo được nhờ máy chủ MinAI đọc TRƯỚC rồi cất thành tệp
 * mp3 nhỏ trong bộ nhớ tạm của Car Home. Tới lúc cần (GPS báo tới mốc) thì phát ngay tệp có sẵn — trước đây mỗi câu phải chờ
 * máy chủ đọc 1,5–2,5 giây (mạng yếu 15–20 giây).
 *
 *  - Câu CỐ ĐỊNH ("Quá tốc độ, giới hạn 50", "Rẽ trái", "Đã tính lại đường"…): thư mục voice/fixed, giữ mãi, mất mạng vẫn đọc.
 *  - Câu của TUYẾN ("300 mét nữa, rẽ trái vào Bùi Viện"…): thư mục voice/route, xoá khi tới nơi / dừng / tính lại tuyến /
 *    đã qua chỗ rẽ, và tự xoá nếu nằm quá 24 giờ.
 * Tải lần lượt trên một luồng phụ; câu đang tải / đã có thì bỏ qua.
 */
final class VoiceCache {
    private static final String TAG = "CarHomeVoice";
    private static final long ROUTE_MAX_AGE_MS = 24L * 3600 * 1000;
    private static final ExecutorService io = Executors.newSingleThreadExecutor(r -> new Thread(r, "CarHomeVoiceCache"));
    private static final Set<String> pending = new HashSet<>();

    /** Câu cố định: tải một lần khi có máy chủ. */
    static final String[] FIXED = {
            "Đã tính lại đường", "Bạn đã đi lệch tuyến, đang tính lại đường",
            "Không tìm được đường mới, hãy quay lại tuyến cũ",
            "Rẽ trái", "Rẽ phải", "Chếch sang trái", "Chếch sang phải", "Ngoặt gấp sang trái", "Ngoặt gấp sang phải",
            "Quay đầu", "Đi thẳng", "Đi vào vòng xuyến", "Ra khỏi vòng xuyến", "Đi về bên trái", "Đi về bên phải",
            "Quá tốc độ, giới hạn 30", "Quá tốc độ, giới hạn 40", "Quá tốc độ, giới hạn 50", "Quá tốc độ, giới hạn 60",
            "Quá tốc độ, giới hạn 70", "Quá tốc độ, giới hạn 80", "Quá tốc độ, giới hạn 90", "Quá tốc độ, giới hạn 100",
            "Quá tốc độ, giới hạn 110", "Quá tốc độ, giới hạn 120",
            ZingLink.ASK, ZingLink.ASK_FIND, // MinAI hỏi nơi phát / nơi tìm bài (2026-11-26)
    };

    private VoiceCache() {}

    private static File dir(Context c, boolean fixed) {
        File d = new File(c.getCacheDir(), fixed ? "voice/fixed" : "voice/route");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static String key(String text) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(text.trim().getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.trim().hashCode());
        }
    }

    private static boolean isFixed(String text) {
        String t = text.trim();
        for (String f : FIXED) if (f.equals(t)) return true;
        return false;
    }

    /** Tệp tiếng đã có của câu này, hoặc null. */
    static File get(Context c, String text) {
        String k = key(text) + ".mp3";
        File f = new File(dir(c, true), k);
        if (f.length() > 0) return f;
        f = new File(dir(c, false), k);
        return f.length() > 0 ? f : null;
    }

    /** Nhờ máy chủ đọc sẵn câu này (luồng phụ). */
    static void prefetch(Context c, String text) {
        if (text == null || text.trim().isEmpty() || !MinAiServer.configured(c)) return;
        final Context app = c.getApplicationContext();
        final String t = text.trim(), k = key(t);
        synchronized (pending) { if (!pending.add(k)) return; }
        io.execute(() -> {
            try {
                if (get(app, t) != null) return;
                String url = MinAiServer.speak(app, t);
                if (url == null) { Log.w(TAG, "máy chủ không đọc được: " + t); return; }
                File out = new File(dir(app, isFixed(t)), k + ".mp3"), tmp = new File(out.getPath() + ".tmp");
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(10_000);
                h.setReadTimeout(15_000);
                try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(tmp)) {
                    byte[] b = new byte[16 * 1024];
                    for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                } finally { h.disconnect(); }
                if (tmp.length() > 0 && tmp.renameTo(out)) Log.i(TAG, "đã soạn sẵn (" + out.length() / 1024 + " KB): " + t);
                else tmp.delete();
            } catch (Exception e) {
                Log.w(TAG, "soạn sẵn lỗi: " + t + " — " + e);
            } finally {
                synchronized (pending) { pending.remove(k); }
            }
        });
    }

    /** Tải các câu cố định còn thiếu (gọi khi dịch vụ Car Home chạy). */
    static void prefetchFixed(Context c) {
        for (String f : FIXED) prefetch(c, f);
    }

    /** Bỏ tiếng của một câu tuyến (đã qua chỗ rẽ). */
    static void forget(Context c, String text) {
        if (text == null || isFixed(text)) return;
        new File(dir(c, false), key(text) + ".mp3").delete();
    }

    /** Xoá hết tiếng của tuyến (tới nơi, dừng, tính lại tuyến). */
    static void clearRoute(Context c) {
        File[] fs = dir(c, false).listFiles();
        int n = 0;
        if (fs != null) for (File f : fs) if (f.delete()) n++;
        if (n > 0) Log.i(TAG, "xoá " + n + " tệp tiếng của tuyến");
    }

    /** Tiếng tuyến nằm quá 24 giờ (tắt máy giữa chừng chưa kịp dọn): xoá. */
    static void cleanupOld(Context c) {
        File[] fs = dir(c, false).listFiles();
        long now = System.currentTimeMillis();
        if (fs != null) for (File f : fs) if (now - f.lastModified() > ROUTE_MAX_AGE_MS) f.delete();
    }
}
