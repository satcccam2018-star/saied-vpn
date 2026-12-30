// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tự cứu SmartTube khi video kẹt "đang tải" (2026-11-23, chủ xe yêu cầu).
 *
 * Lỗi đọc trên xe (SmartTube 32.80, bản mới nhất lúc đó): máy chủ YouTube trả "SABR server requested a player response
 * reload"; SmartTube chưa xử lý được (issue yuliskov/SmartTube#6293) nên đứng mãi ở trạng thái BUFFERING dù mạng tốt.
 * Thoát ra mở lại video thì chạy (SmartTube lấy lại thông tin video mới).
 *
 * Cách làm: theo dõi phiên phát của SmartTube; BUFFERING quá 15 giây mà vị trí không nhích và mạng có internet → mở lại
 * đúng video đó (liên kết youtube.com/watch, kèm giây đang xem). Mã video lấy từ thông tin bài của SmartTube (ảnh bìa
 * i.ytimg.com/vi/<mã>/...), không có thì dùng mã Car Home vừa mở nếu tên bài khớp. Nếu SmartTube đang phát nền (không ở
 * trước màn hình) thì video chạy lại xong Car Home tự về màn hình chính. Mỗi video tối đa 2 lần trong 3 phút.
 * Không sửa SmartTube, không đụng /system.
 */
final class SmartTubeRescue {
    private static final String TAG = "SmartTubeRescue";
    static final String PKG = "org.smarttube.stable";
    private static final long STALL_MS = 15_000, WINDOW_MS = 180_000, BACK_HOME_TIMEOUT_MS = 20_000;
    private static final int MAX_PER_VIDEO = 2;
    private static final Pattern ID = Pattern.compile("(?:/vi(?:_webp)?/|[?&]v=|youtu\\.be/)([A-Za-z0-9_-]{11})");

    // Video Car Home vừa mở (MinAI / hàng chờ) và tên bài SmartTube hiện ngay sau đó — để biết mã khi thông tin bài không có.
    private static volatile String openedId;
    private static volatile long openedAt;
    private static String openedTitle;

    static void noteOpened(String videoId) {
        openedId = videoId;
        openedAt = SystemClock.elapsedRealtime();
        openedTitle = null;
    }

    private final BackGestureService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager msm;
    private MediaController tube;
    private long stallPos = -1;
    private String lastRescueId;
    private final List<Long> rescues = new ArrayList<>();
    private boolean homeAfter;
    private long homeDeadline;
    private boolean destroyed;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) { watch(list); }
            };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { onState(s); }
        @Override public void onMetadataChanged(MediaMetadata m) { learnTitle(m); }
        @Override public void onSessionDestroyed() { watch(null); }
    };

    SmartTubeRescue(BackGestureService s) {
        service = s;
        try {
            msm = (MediaSessionManager) s.getSystemService(Context.MEDIA_SESSION_SERVICE);
            msm.addOnActiveSessionsChangedListener(sessions, null, main); // cần MEDIA_CONTENT_CONTROL
            watch(msm.getActiveSessions(null));
        } catch (RuntimeException e) {
            Log.w(TAG, "không theo dõi được phiên phát: " + e);
            msm = null;
        }
    }

    private void watch(List<MediaController> list) {
        MediaController found = null;
        if (list != null) for (MediaController mc : list) if (PKG.equals(mc.getPackageName())) { found = mc; break; }
        if (tube != null && found != null && tube.getSessionToken().equals(found.getSessionToken())) return;
        if (tube != null) tube.unregisterCallback(cb);
        tube = found;
        main.removeCallbacks(check);
        stallPos = -1;
        if (tube != null) {
            tube.registerCallback(cb, main);
            learnTitle(tube.getMetadata());
            onState(tube.getPlaybackState());
        }
    }

    private void learnTitle(MediaMetadata m) {
        String t = title(m);
        if (t != null && openedId != null && openedTitle == null && SystemClock.elapsedRealtime() - openedAt < 60_000) {
            openedTitle = t;
        }
    }

    private void onState(PlaybackState s) {
        if (s == null) return;
        if (s.getState() == PlaybackState.STATE_BUFFERING) {
            if (stallPos < 0) { // bắt đầu đang tải: hẹn xem lại sau 15 giây
                stallPos = s.getPosition();
                main.removeCallbacks(check);
                main.postDelayed(check, STALL_MS);
            }
            return;
        }
        stallPos = -1;
        main.removeCallbacks(check);
        if (s.getState() == PlaybackState.STATE_PLAYING && homeAfter) {
            homeAfter = false;
            if (SystemClock.elapsedRealtime() < homeDeadline && PKG.equals(service.currentAppPackage())) {
                Log.i(TAG, "video chạy lại → về màn hình chính (SmartTube phát nền như trước)");
                service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            }
        }
    }

    private final Runnable check = new Runnable() {
        @Override public void run() {
            MediaController mc = tube;
            if (destroyed || mc == null) return;
            PlaybackState s = mc.getPlaybackState();
            if (s == null || s.getState() != PlaybackState.STATE_BUFFERING) { stallPos = -1; return; }
            if (Math.abs(s.getPosition() - stallPos) > 1500) { // có nhích: chỉ là mạng chậm, xem tiếp
                stallPos = s.getPosition();
                main.postDelayed(this, STALL_MS);
                return;
            }
            if (!internet()) { main.postDelayed(this, STALL_MS); return; } // mất mạng thật: không phải lỗi này
            rescue(mc, s.getPosition());
        }
    };

    private void rescue(MediaController mc, long posMs) {
        String id = videoId(mc.getMetadata());
        if (id == null) { Log.i(TAG, "SmartTube kẹt nhưng không biết mã video → bỏ qua"); stallPos = -1; return; }
        long now = SystemClock.elapsedRealtime();
        if (!id.equals(lastRescueId)) { rescues.clear(); lastRescueId = id; }
        while (!rescues.isEmpty() && now - rescues.get(0) > WINDOW_MS) rescues.remove(0);
        if (rescues.size() >= MAX_PER_VIDEO) { Log.i(TAG, "đã mở lại " + id + " " + MAX_PER_VIDEO + " lần, thôi"); stallPos = -1; return; }
        rescues.add(now);
        boolean background = !PKG.equals(service.currentAppPackage());
        Log.i(TAG, "SmartTube kẹt đang tải ở " + posMs / 1000 + " giây → mở lại " + id + (background ? " (đang phát nền)" : ""));
        stallPos = -1;
        homeAfter = background;
        homeDeadline = now + BACK_HOME_TIMEOUT_MS;
        if (MinAiCommands.openVideo(service, id, posMs / 1000) != null) homeAfter = false;
    }

    /** Mã video đang phát: từ thông tin bài của SmartTube, hoặc mã Car Home vừa mở nếu tên bài khớp. */
    private static String videoId(MediaMetadata m) {
        if (m != null) {
            for (String k : m.keySet()) {
                CharSequence v = m.getText(k);
                if (v == null) continue;
                Matcher x = ID.matcher(v);
                if (x.find()) return x.group(1);
                if (MediaMetadata.METADATA_KEY_MEDIA_ID.equals(k) && v.toString().matches("[A-Za-z0-9_-]{11}")) return v.toString();
            }
        }
        String t = title(m);
        return t != null && t.equals(openedTitle) ? openedId : null;
    }

    private static String title(MediaMetadata m) {
        if (m == null) return null;
        String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t;
    }

    private boolean internet() {
        try {
            ConnectivityManager cm = (ConnectivityManager) service.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Thử trên máy ảo: coi như SmartTube vừa kẹt (chạy bước kiểm tra ngay). */
    String debugCheck() {
        MediaController mc = tube;
        if (mc == null) return "không thấy phiên SmartTube";
        PlaybackState s = mc.getPlaybackState();
        return "trạng thái=" + (s == null ? "?" : s.getState()) + " mã=" + videoId(mc.getMetadata()) + " mạng=" + internet();
    }

    void destroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        if (msm != null) try { msm.removeOnActiveSessionsChangedListener(sessions); } catch (RuntimeException ignored) { }
        if (tube != null) tube.unregisterCallback(cb);
        tube = null;
    }
}
