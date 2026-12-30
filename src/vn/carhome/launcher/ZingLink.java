// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Nối sang app Zing MP3 của Car Home (vn.carhome.zing, cùng khoá ký; 2026-11-26 chủ xe yêu cầu: "MinAI mở bài … " thì hỏi
 * mở trên Zing MP3 hay YouTube; nói "… trên YouTube" thì mở YouTube luôn). Gửi tên bài, app Zing tự tìm + phát và trả câu báo.
 * Âm thanh không chồng: Zing xin quyền phát như riutube — nguồn đang phát (riutube, CarPlay, nhạc xe) nhận "mất quyền" và dừng.
 */
final class ZingLink {
    static final String PKG = "vn.carhome.zing";
    private static final String ACTION = "vn.carhome.zing.LINK";
    private static final int PLAY = 1, CMD = 2, RESULT = 101;
    /** Câu MinAI hỏi (có sẵn tiếng trong VoiceCache). */
    static final String ASK = "Bạn muốn mở trên Zing hay YouTube?"; // 27/11: chủ xe chỉ muốn nghe "Zing" (đổi câu → giọng lưu sẵn tải lại)
    /** Câu hỏi khi chủ xe muốn XEM danh sách (chưa phát). */
    static final String ASK_FIND = "Bạn muốn tìm trên Zing hay YouTube?";
    /** Phím viên bi gửi sang màn hình Zing (khớp ZingService.KEY_*). */
    static final int KEY_UP = 10, KEY_DOWN = 11, KEY_LEFT = 12, KEY_RIGHT = 13, KEY_OK = 14, KEY_OFF = 15;
    static final int NONE = 0, ZING = 1, YOUTUBE = 2, CANCEL = 3;

    interface Done { void done(int played, String text, ArrayList<String> notFound); }

    private ZingLink() {}

    static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Màn hình đang phát của Zing (chạm thẻ nhạc lúc Zing đang phát). */
    static boolean openPlayer(Context c) {
        try {
            c.startActivity(new Intent().setComponent(new ComponentName(PKG, PKG + ".ZingActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Gửi các bài (đã tách tên) sang Zing; done chạy trên luồng chính với số bài phát được, câu báo, các bài Zing không có
     * (hoặc cần VIP). Quá 25 giây không trả lời: coi như không phát được bài nào.
     */
    static void play(Context c, final List<String> queries, final boolean after, final Done done) { play(c, queries, after, 0, done); }

    /** recent: 0 tìm các bài queries · 1 phát Gần đây · 2 phát lại bài vừa nghe · 3 phát bài đã lưu · 4 lưu bài đang phát. */
    private static void play(Context c, final List<String> queries, final boolean after, final int recent, final Done done) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final ServiceConnection[] conn = new ServiceConnection[1];
        final boolean[] finished = {false};
        final Runnable unbind = () -> {
            if (conn[0] != null) { try { app.unbindService(conn[0]); } catch (RuntimeException ignored) { } conn[0] = null; }
        };
        final java.util.function.BiConsumer<Bundle, String> finish = (b, fallback) -> {
            if (finished[0]) return;
            finished[0] = true;
            int played = b == null ? 0 : b.getInt("played");
            ArrayList<String> nf = new ArrayList<>();
            if (b != null) {
                ArrayList<String> m = b.getStringArrayList("missing"), v = b.getStringArrayList("vip");
                if (m != null) nf.addAll(m);
                if (v != null) nf.addAll(v);
            } else if (queries != null) nf.addAll(queries);
            String text = b == null ? fallback : b.getString("text", "");
            done.done(played, text, nf);
            main.postDelayed(unbind, 3000); // giữ nối thêm chút để Zing kịp tự chạy nền
        };
        final Messenger reply = new Messenger(new Handler(Looper.getMainLooper()) {
            @Override public void handleMessage(Message m) {
                if (m.what == RESULT) finish.accept(m.getData(), null);
            }
        });
        conn[0] = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder s) {
                Bundle b = new Bundle();
                if (queries != null) b.putStringArrayList("queries", new ArrayList<>(queries));
                b.putBoolean("after", after);
                b.putBoolean("recent", recent == 1);
                b.putBoolean("last", recent == 2);
                b.putBoolean("offline", recent == 3);
                b.putBoolean("save", recent == 4);
                Message m = Message.obtain(null, PLAY);
                m.setData(b);
                m.replyTo = reply;
                try { new Messenger(s).send(m); } catch (RemoteException e) { finish.accept(null, "Không gửi được lệnh sang Zing MP3."); }
            }
            @Override public void onServiceDisconnected(ComponentName n) { finish.accept(null, "App Zing MP3 vừa bị tắt."); }
        };
        boolean ok;
        try { ok = app.bindService(new Intent(ACTION).setPackage(PKG), conn[0], Context.BIND_AUTO_CREATE); }
        catch (RuntimeException e) { ok = false; }
        if (!ok) { conn[0] = null; finish.accept(null, "Chưa có app Zing MP3."); return; }
        main.postDelayed(() -> finish.accept(null, "Zing MP3 không trả lời."), 25_000);
    }

    /** Mở màn hình Zing hiện KẾT QUẢ TÌM (chưa phát). */
    static boolean openFind(Context c, String q) {
        try {
            c.startActivity(new Intent().setComponent(new ComponentName(PKG, PKG + ".ZingActivity")).putExtra("find", q)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Mở màn hình Zing ở thẻ "Gần đây". */
    static boolean openRecent(Context c) {
        try {
            c.startActivity(new Intent().setComponent(new ComponentName(PKG, PKG + ".ZingActivity")).putExtra("tab", "recent")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** "Mở nhạc gần đây" (last = false) / "mở lại bài vừa nghe" (last = true): phát trên Zing, done như play(). */
    static void playRecent(Context c, boolean last, Done done) { play(c, null, false, last ? 2 : 1, done); }

    /** "Mở nhạc đã lưu / phát nhạc offline": phát các bài đã lưu trong xe (không cần mạng). */
    static void playSaved(Context c, Done done) { play(c, null, false, 3, done); }

    /** "Lưu bài này": lưu bài Zing đang phát để nghe offline (tối đa 20 bài). */
    static void saveCurrent(Context c, Done done) { play(c, null, false, 4, done); }

    /** Mở màn hình Zing ở thẻ "Đã lưu". */
    static boolean openSaved(Context c) {
        try {
            c.startActivity(new Intent().setComponent(new ComponentName(PKG, PKG + ".ZingActivity")).putExtra("tab", "saved")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Câu nói về nhạc lưu offline (2026-11-26): 0 không phải · 1 lưu bài đang phát · 2 phát các bài đã lưu · 3 xem danh sách đã lưu.
     */
    static int savedIntent(String said) {
        String lo = said == null ? "" : said.toLowerCase(Locale.ROOT);
        if (lo.matches(".*(lưu|tải|giữ) (lại )?(bài|bài hát|bài nhạc) (này|đang phát|đang nghe|hiện tại).*")
                || lo.matches(".*(lưu|tải) (bài )?(này )?(về|lại)? ?(để )?nghe (offline|ngoại tuyến|không cần mạng).*")) return 1;
        boolean saved = lo.matches(".*(nhạc|bài|bài hát|danh sách|mấy bài|các bài) (đã |được )?(lưu|tải về|tải xuống).*")
                || lo.matches(".*(nhạc|nghe|phát) (offline|ngoại tuyến).*");
        if (!saved) return 0;
        if (lo.matches(".*(xem|danh sách|liệt kê|hiện).*") && !lo.matches(".*(mở|phát|bật|nghe).*")) return 3;
        return 2;
    }

    /** Lệnh cho Zing: 1 dừng · 2 phát tiếp · 3 bài sau · 4 bài trước · 5 tắt hẳn. */
    static void command(Context c, final int cmd) {
        final Context app = c.getApplicationContext();
        final ServiceConnection[] conn = new ServiceConnection[1];
        conn[0] = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder s) {
                try { new Messenger(s).send(Message.obtain(null, CMD, cmd, 0)); } catch (RemoteException ignored) { }
                try { app.unbindService(this); } catch (RuntimeException ignored) { }
            }
            @Override public void onServiceDisconnected(ComponentName n) { }
        };
        try { app.bindService(new Intent(ACTION).setPackage(PKG), conn[0], Context.BIND_AUTO_CREATE); } catch (RuntimeException ignored) { }
    }

    // ---------------- hiểu câu nói ----------------

    private static String low(String s) { return s == null ? "" : " " + s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim() + " "; }

    /** Cách máy nghe giọng có thể viết "Zing" / "YouTube". */
    // Chủ xe hay đọc (Windows báo 26/11): Zing = "ring", "dinh", "zing mờ pê ba", "ring mờ pê ba", "zing em pi ba";
    // YouTube = "riu túp", "riu tút", "riu tu be". Máy chủ mới đã tự sửa chữ; Car Home vẫn nhận phòng bản máy chủ cũ.
    private static final String Z = "((zing|xing|zin|jing|dinh|din|zinh|ring|rinh)( mp3| mờ pê ba| em pi ba| em pê ba)?|mp3|em pi ba|em pê ba|mờ pê ba)";
    private static final String Y = "(youtube|you tube|(riu|diu|du|yu|yêu) (túp|tút|tu be|tube|tub)|du tu|riutube|ytb|youtub)";
    /** Đuôi "… trên Zing / YouTube" cần bỏ khỏi tên bài (cùng các cách đọc trên). */
    static final String PLACE_TAIL = "(?iu)\\s+(trên|bằng|ở|qua|vào) (app |ứng dụng )?(" + Z + "|" + Y + "|smarttube|smart tube)\\s*$";

    /**
     * Câu lệnh đầu có nói rõ nơi phát không: "… trên Zing" → ZING, "… trên YouTube" → YOUTUBE, không nói → NONE.
     * Chỉ tính khi có chữ "trên / bằng / ở / qua / vào" đứng trước (tránh nhầm chữ trong tên bài).
     */
    static int platformInCommand(String said) {
        String t = low(said);
        if (t.matches(".* (trên|bằng|ở|qua|vào|app|ứng dụng) " + Y + " .*")) return YOUTUBE;
        if (t.matches(".* (trên|bằng|ở|qua|vào|app|ứng dụng) " + Z + " .*")) return ZING;
        return NONE;
    }

    /**
     * Câu trả lời cho câu hỏi "Zing MP3 hay YouTube?" (câu ngắn, ≤ 8 chữ): ZING / YOUTUBE / CANCEL ("thôi", "không") /
     * NONE (không phải câu trả lời — gửi máy chủ như câu mới).
     */
    static int answer(String said) {
        String t = low(said);
        if (t.trim().split(" ").length > 8) return NONE;
        boolean y = t.matches(".* " + Y + " .*") || t.matches(".* (cái|bên|thứ) (sau|hai|2) .*");
        boolean z = t.matches(".* " + Z + " .*") || t.matches(".* (cái|bên|thứ) (đầu|trước|nhất|một|1) .*");
        if (y && !z) return YOUTUBE;
        if (z && !y) return ZING;
        if (t.matches(".* (thôi|không|khỏi|hủy|huỷ|bỏ qua|không cần) .*")) return CANCEL;
        return NONE;
    }

    /**
     * "Cho tôi xem danh sách video / bài hát …", "tìm bài …", "xem các bài của …" (2026-11-26): chủ xe muốn XEM kết quả, chưa
     * phát. Trả tên cần tìm (đã bỏ phần lệnh và "trên Zing / YouTube"), hoặc null nếu không phải câu xem danh sách.
     */
    static String listQuery(String said) {
        if (said == null) return null;
        String t = said.trim().replaceAll("\\s+", " ");
        String lo = t.toLowerCase(Locale.ROOT);
        boolean list = lo.contains("danh sách") || lo.matches("^(minai[, ]+)?(hãy |giúp (tôi|mình) )?(tìm|xem|liệt kê|hiện)( giúp| cho)?( tôi| mình)? .*")
                || lo.matches(".*(cho|để) (tôi|mình|tao|em|anh) (xem|tìm) .*");
        if (!list || lo.contains("gần đây") || lo.contains("vừa nghe")) return null;
        String q = t.replaceFirst("(?iu)^.*?(danh sách|xem|tìm|liệt kê|hiện)( giúp| cho)?( tôi| mình)?\\s+", "");
        q = q.replaceFirst("(?iu)^(danh sách\\s+)?(các |những |mấy )?(video|clip|bài hát|bài nhạc|bài|ca khúc|nhạc)(\\s+(của|do))?\\s+", "");
        q = q.replaceFirst(PLACE_TAIL, "").trim();
        return q.isEmpty() || q.equalsIgnoreCase(t) ? null : q;
    }

    /** Câu nói về nhạc gần đây: 0 không phải · 1 phát danh sách gần đây · 2 phát lại bài vừa nghe · 3 xem danh sách gần đây. */
    static int recentIntent(String said) {
        String lo = said == null ? "" : said.toLowerCase(Locale.ROOT);
        boolean recent = lo.matches(".*(nhạc|bài|bài hát|danh sách|mấy bài|các bài)( (đã |vừa )?nghe)? gần đây.*");
        boolean last = lo.matches(".*(bài|bài hát) (vừa nghe|vừa nãy|lúc nãy|vừa phát|nghe lúc nãy|nghe vừa nãy).*");
        if (!recent && !last) return 0;
        if (lo.matches(".*(xem|danh sách|liệt kê|hiện).*") && !lo.matches(".*(mở|phát|bật|nghe lại).*")) return 3;
        return last ? 2 : 1;
    }

    /**
     * Lời bài hát kiểu karaoke trên Zing (2026-11-26): "hiện / xem / mở / bật lời (bài hát)", "karaoke" → 1;
     * "tắt / ẩn / đóng lời" → 2; không phải → 0.
     */
    static int lyricIntent(String said) {
        String lo = said == null ? "" : said.toLowerCase(Locale.ROOT);
        if (!lo.matches(".*(hiện|xem|mở|bật|tắt|ẩn|đóng|thôi) (phần )?lời.*") && !lo.contains("karaoke")) return 0;
        return lo.matches(".*(tắt|ẩn|đóng|thôi).*") ? 2 : 1;
    }

    /** Mở màn hình Zing ở chế độ lời (on) hoặc về chế độ thường. */
    static boolean openLyrics(Context c, boolean on) {
        try {
            c.startActivity(new Intent().setComponent(new ComponentName(PKG, PKG + ".ZingActivity")).putExtra("lyric", on)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Trả lời "có / ừ / mở đi" cho câu hỏi "… mở trên YouTube nhé?". */
    static int yesNo(String said) {
        String t = low(said);
        if (t.trim().split(" ").length > 8) return NONE;
        if (t.matches(".* (không|thôi|khỏi|hủy|huỷ|đừng) .*")) return CANCEL;
        if (t.matches(".* (có|ừ|ừm|ok|okay|được|đồng ý|mở đi|mở luôn|phát đi|vâng|ờ) .*") || t.matches(".* " + Y + " .*")) return YOUTUBE;
        return NONE;
    }
}
