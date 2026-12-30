// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Các lệnh MinAI làm được ngay trên xe. Sau này máy chủ (Vbee + DeepSeek) cũng chỉ được trả về đúng các lệnh này:
 * xe không bao giờ chạy lệnh tuỳ ý từ máy chủ.
 */
final class MinAiCommands {
    private MinAiCommands() {}

    /** Thực hiện lệnh; trả về true nếu nên đóng MinAI (đã mở app khác). */
    static boolean run(Context c, int cmd) {
        switch (cmd) {
            case MinAiView.CMD_YOUTUBE: return openRiutube(c);
            case MinAiView.CMD_AC: return open(c, MainActivity.TARGETS[MainActivity.TILE_AC], "Điều hoà");
            case MinAiView.CMD_MUSIC: return open(c, MainActivity.TARGETS[MainActivity.TILE_MUSIC], "Nhạc");
            case MinAiView.CMD_APPS:
                c.startActivity(new Intent(c, AppListActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            case MinAiView.CMD_WIFI:
                for (Intent in : new Intent[]{
                        new Intent().setComponent(new ComponentName("com.android.settings", "com.android.settings.wifi.WifiSettings")),
                        new Intent(Settings.ACTION_WIFI_SETTINGS)}) {
                    try {
                        c.startActivity(in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return true;
                    } catch (RuntimeException ignored) { }
                }
                return false;
            case MinAiView.CMD_PLAY_PAUSE:
            case MinAiView.CMD_PREV:
            case MinAiView.CMD_NEXT: {
                MediaController mc = MainActivity.activeController(c);
                if (mc == null) {
                    Toast.makeText(c, "Không có nhạc hay video nào đang mở", Toast.LENGTH_SHORT).show();
                    return false;
                }
                MediaController.TransportControls tc = mc.getTransportControls();
                PlaybackState st = mc.getPlaybackState();
                if (cmd == MinAiView.CMD_NEXT) tc.skipToNext();
                else if (cmd == MinAiView.CMD_PREV) tc.skipToPrevious();
                else if (st != null && st.getState() == PlaybackState.STATE_PLAYING) tc.pause();
                else tc.play();
                return true;
            }
            default:
                return false;
        }
    }

    /**
     * "Mở video / mở YouTube" (2026-11-26, chủ xe chốt): CHỈ mở riutube — ô YouTube của Car Home (đưa Car Home lên trước và
     * bật ô). SmartTube không còn do MinAI mở: chủ xe điều khiển SmartTube bằng phím vô lăng.
     */
    static boolean openRiutube(Context c) {
        if (!YtPanel.usable(c)) {
            Toast.makeText(c, BackGestureService.NO_RIUTUBE, Toast.LENGTH_LONG).show();
            return false;
        }
        try {
            c.startActivity(new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_YOUTUBE, true)
                    .putExtra(MainActivity.EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            MainActivity.showYouTubePanel(); // Car Home đang ở trước sẵn: bật ô ngay
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Tìm và phát trên SmartTube (2026-11-22). TỪ 26/11 KHÔNG CÒN ĐƯỢC MinAI GỌI (giữ mã để tham khảo). SmartTube nhận lệnh chuẩn MEDIA_PLAY_FROM_SEARCH (kèm từ khoá) và liên
     * kết tìm kiếm youtube.com/results?search_query=… (đọc từ AndroidManifest của SmartTube 32.80).
     * mode: "play" = MEDIA_PLAY_FROM_SEARCH (mặc định), "search" = mở trang kết quả tìm kiếm.
     * Trả về null nếu đã gửi được, hoặc câu báo lỗi.
     */
    static String playOnYouTube(Context c, String query, String mode) {
        if (query == null || query.trim().isEmpty()) return "Bạn muốn nghe bài gì?";
        String pkg = installed(c, MainActivity.TARGETS[MainActivity.TILE_VIDEO]);
        if (pkg == null) return "Chưa có ứng dụng SmartTube.";
        Intent in;
        if ("search".equals(mode)) {
            in = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/results?search_query="
                    + android.net.Uri.encode(query.trim())));
        } else {
            in = new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .putExtra(android.app.SearchManager.QUERY, query.trim())
                    .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
        }
        in.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(in);
            return null;
        } catch (RuntimeException e) {
            return "SmartTube không nhận lệnh tìm kiếm.";
        }
    }

    /**
     * Trình duyệt Firefox (đủ các bản). Khi MinAI mở video trên SmartTube thì đóng chúng (người dùng yêu cầu
     * 2026-11-22): tránh hai video cùng phát và trả RAM cho SmartTube (xe chỉ 2 GB, low_ram).
     */
    static final String[] CLOSE_ON_VIDEO = {"org.mozilla.firefox", "org.mozilla.focus", "org.mozilla.klar",
            "org.mozilla.fenix", "org.mozilla.firefox_beta", "org.mozilla.fennec_fdroid", "org.mozilla.fennec_aurora"};

    /**
     * Đóng hẳn các app (giống nút "Buộc dừng" trong Cài đặt): ActivityManager.forceStopPackage, cần quyền
     * FORCE_STOP_PACKAGES (Car Home ký bằng khoá platform nên được cấp). Thử trên máy ảo 2026-11-22: killBackgroundProcesses
     * không đóng được app vừa xuống nền (mức 700, "app trước đó"), nên chỉ dùng nó khi không buộc dừng được.
     * Chỉ gọi sau khi SmartTube đã lên màn hình. Trả về tên các app đã đóng (app chưa cài thì bỏ qua).
     */
    static java.util.List<String> closeApps(Context c, String[] pkgs) {
        java.util.List<String> closed = new java.util.ArrayList<>();
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return closed;
        // Android 8 chỉ cho app thường thấy tiến trình của chính nó, nên không lọc theo "đang chạy": app đã cài thì gọi
        // đóng luôn (không chạy thì lệnh không làm gì).
        for (String p : pkgs) {
            if (installed(c, new String[]{p}) == null) continue;
            try {
                android.app.ActivityManager.class.getMethod("forceStopPackage", String.class).invoke(am, p);
                closed.add(p);
                continue;
            } catch (Exception e) {
                android.util.Log.w("CarHomeYouTube", "không buộc dừng được " + p + ": " + e);
            }
            try {
                am.killBackgroundProcesses(p);
                closed.add(p);
            } catch (RuntimeException ignored) { }
        }
        if (!closed.isEmpty()) android.util.Log.i("CarHomeYouTube", "đã đóng " + closed);
        return closed;
    }

    /** Mở thẳng một video trên SmartTube (SmartTube nhận liên kết youtube.com/watch). Trả về null nếu được. */
    static String openVideo(Context c, String videoId) { return openVideo(c, videoId, 0); }

    /** Như trên, mở từ giây startSec (> 0) — dùng khi SmartTubeRescue mở lại video bị kẹt. */
    static String openVideo(Context c, String videoId, long startSec) {
        String pkg = installed(c, MainActivity.TARGETS[MainActivity.TILE_VIDEO]);
        if (pkg == null) return "Chưa có ứng dụng SmartTube.";
        SmartTubeRescue.noteOpened(videoId);
        String url = "https://www.youtube.com/watch?v=" + videoId + (startSec > 0 ? "&t=" + startSec + "s" : "");
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return null;
        } catch (RuntimeException e) {
            return "SmartTube không mở được video.";
        }
    }

    /**
     * Lấy tên bài từ câu nói kiểu "mở bài hát …", "phát bài …", "bật nhạc … trên youtube". Chỉ dùng khi chưa có máy chủ
     * (sau này DeepSeek tách tên bài). Không khớp mẫu nào thì trả nguyên câu.
     */
    static String songQuery(String said) {
        if (said == null) return "";
        String q = said.trim().replaceAll("\\s+", " ");
        q = q.replaceFirst("(?iu)^(minai[, ]+)?(hãy |cho tôi |cho mình )?(mở|phát|bật|nghe|tìm)( giúp| cho)?( tôi| mình)?"
                + "( (bài hát|bài nhạc|bài|nhạc|video|clip|ca khúc))?\\s+", "");
        q = q.replaceFirst(ZingLink.PLACE_TAIL, "");
        return q.trim();
    }

    private static String installed(Context c, String[] pkgs) {
        for (String p : pkgs) {
            try {
                c.getPackageManager().getPackageInfo(p, 0);
                return p;
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        }
        return null;
    }

    private static boolean open(Context c, String[] pkgs, String name) {
        if (MainActivity.launchFirst(c, pkgs)) return true;
        Toast.makeText(c, "Chưa có ứng dụng " + name, Toast.LENGTH_SHORT).show();
        return false;
    }

    /** Câu nói có ý "phát SAU bài đang phát" (không mở ngay): "sau bài này", "hết bài này", "xong bài này"... */
    /**
     * Câu nói là lệnh CarPlay? (2026-11-26) Dùng khi máy chủ chưa trả lệnh "carplay": trả op open | close | home | siri |
     * answer | reject, hoặc null. Nghe máy / từ chối chỉ khi CarPlay đang chiếu (không thì để điện thoại của xe lo).
     */
    static String carPlayOp(String you, boolean streaming) {
        if (you == null) return null;
        String t = " " + java.text.Normalizer.normalize(you.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd').replaceAll("[^a-z0-9]+", " ").trim() + " ";
        boolean cp = t.matches(".* (car ?play|ca play|cac play|ka play) .*");
        if (t.matches(".* (siri|xi ri|si ri|xiri) .*") && !t.contains(" tat siri ")) return "siri";
        if (cp && t.matches(".* (man hinh chinh|trang chinh|home) .*")) return "home";
        if (cp && t.matches(".* (tat|dong|thoat) .*")) return "close";
        if (cp && t.matches(".* (mo|bat|hien|vao|chuyen sang) .*")) return "open";
        if (streaming && t.matches(".* (nghe may|nhan cuoc goi|tra loi cuoc goi) .*")) return "answer";
        if (streaming && t.matches(".* (tu choi cuoc goi|cup may|dap may|ngat may) .*")) return "reject";
        return null;
    }

    static boolean saysAfterCurrent(String you) {
        if (you == null) return false;
        String t = you.toLowerCase(java.util.Locale.ROOT);
        String[] keys = {"sau bài này", "hết bài này", "xong bài này", "bài này hết", "bài này xong", "sau khi hết bài",
                "hết bài hiện tại", "sau bài hiện tại", "xong bài hiện tại", "bài đang phát xong", "bài đang phát hết",
                "bài này kết thúc"}; // khớp quy tắc máy chủ (2026-11-23): chỉ khi nhắc tới "bài này / bài hiện tại"
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }
}
