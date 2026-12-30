// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Hàng chờ bài trên SmartTube (2026-11-22): "bật bài A xong thì bật bài B".
 *
 * Bài đầu phát ngay; các bài sau chờ. Trong lúc bài đang phát, tìm TRƯỚC mã video bài kế (đỡ ~1–2 giây lúc chuyển).
 * Biết "hết bài" qua phiên phát (MediaSession) của SmartTube — Android tự gọi báo, không hỏi liên tục:
 *  - trạng thái STOPPED, hoặc dừng / tạm dừng khi vị trí đã tới cuối video (còn ≤ 2 giây);
 *  - tên video đổi sang bài khác (SmartTube tự phát video đề xuất) → chen vào phát bài kế.
 * Không coi là hết bài: bạn tạm dừng giữa chừng. Huỷ hàng chờ: ra lệnh phát / bài khác, hoặc SmartTube đóng phiên phát.
 * CHƯA thử trên xe: cách SmartTube báo trạng thái lúc hết video cần đọc thực tế rồi chỉnh (xem README).
 */
final class SongQueue {
    interface Player {
        /** Mở video theo mã (đã tìm trước) hoặc theo tên bài (tự tìm). */
        void playQueued(String query, String videoId);
    }

    private static final String TAG = "CarHomeQueue";
    private static final long ATTACH_RETRY_MS = 2000, ATTACH_TIMEOUT_MS = 25000, SETTLE_MS = 6000;

    private final Context base;
    private final Player player;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> pending = new ArrayList<>();
    private String nextId, nextIdFor;          // mã video bài kế đã tìm trước
    private MediaController watched;
    private String currentTitle;
    private long ignoreUntil;                  // bỏ qua đổi tên video ngay sau khi chính mình mở bài
    private long attachStart;
    private int generation;

    // ---- Theo dõi trình phát âm thanh của SmartTube (2026-11-23): trên xe SmartTube KHÔNG có MediaSession nên cách cũ không
    // biết lúc hết bài. Android vẫn báo từng trình phát âm thanh (AudioPlaybackConfiguration); Car Home ký khoá platform nên
    // có quyền MODIFY_AUDIO_ROUTING, đọc được uid / trạng thái. Đọc trên xe: SmartTube tạo một AudioTrack (phim) cho mỗi video,
    // hết / đổi video thì dừng rồi bỏ. Tạm dừng = PAUSED (không tính là hết).
    private static final int ST_RELEASED = 0, ST_STARTED = 2, ST_STOPPED = 4;
    private static final int PH_IDLE = 0, PH_WAIT_START = 1, PH_WATCH = 2;
    private int phase = PH_IDLE;
    private final java.util.Set<Integer> tracked = new java.util.HashSet<>();
    private long lastAdvance;
    private android.media.AudioManager.AudioPlaybackCallback audioCb;

    // Lấy context khi dùng: SongQueue được tạo cùng lúc với dịch vụ, khi đó dịch vụ chưa có context (máy ảo 2026-11-22:
    // gọi getApplicationContext() trong hàm tạo làm dịch vụ Trợ năng không khởi động được).
    SongQueue(Context c, Player p) { base = c; player = p; }

    private Context ctx() { return base.getApplicationContext(); }

    boolean active() { return !pending.isEmpty(); }

    /** Bài đầu vừa được mở; các bài còn lại vào hàng chờ. */
    void start(List<String> rest) {
        cancel();
        if (rest == null || rest.isEmpty()) return;
        pending.addAll(rest);
        generation++;
        Log.i(TAG, "hàng chờ: " + pending);
        watchAudio(true);
        afterOpen();
    }

    /** SmartTube đang phát video: có phiên phát PLAYING, hoặc có trình phát âm thanh phim đang chạy. */
    boolean videoPlaying() {
        MediaController mc = find();
        PlaybackState st = mc == null ? null : mc.getPlaybackState();
        if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return true;
        for (int[] p : smartTubePlayers(null)) if (p[1] == ST_STARTED) return true;
        return false;
    }

    private android.media.AudioManager audio() {
        return (android.media.AudioManager) ctx().getSystemService(Context.AUDIO_SERVICE);
    }

    private int smartTubeUid() {
        for (String p : MainActivity.TARGETS[MainActivity.TILE_VIDEO]) {
            try { return ctx().getPackageManager().getPackageUid(p, 0); } catch (Exception ignored) { }
        }
        return -1;
    }

    /** Các trình phát âm thanh phim / nhạc của SmartTube: {piid, trạng thái}. configs null = hỏi Android. */
    private List<int[]> smartTubePlayers(List<android.media.AudioPlaybackConfiguration> configs) {
        List<int[]> out = new ArrayList<>();
        try {
            if (configs == null) configs = audio().getActivePlaybackConfigurations();
            int uid = smartTubeUid();
            if (uid < 0) return out;
            Class<?> k = android.media.AudioPlaybackConfiguration.class;
            java.lang.reflect.Method mUid = k.getMethod("getClientUid"), mSt = k.getMethod("getPlayerState"),
                    mId = k.getMethod("getPlayerInterfaceId");
            for (android.media.AudioPlaybackConfiguration c : configs) {
                if ((Integer) mUid.invoke(c) != uid) continue;
                android.media.AudioAttributes aa = c.getAudioAttributes();
                if (aa != null && aa.getContentType() == android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION) continue;
                out.add(new int[]{(Integer) mId.invoke(c), (Integer) mSt.invoke(c)});
            }
        } catch (Throwable e) {
            Log.w(TAG, "không đọc được trình phát âm thanh: " + e);
        }
        return out;
    }

    private void watchAudio(boolean on) {
        android.media.AudioManager am = audio();
        if (on && audioCb == null) {
            audioCb = new android.media.AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(List<android.media.AudioPlaybackConfiguration> configs) {
                    onAudio(smartTubePlayers(configs));
                }
            };
            am.registerAudioPlaybackCallback(audioCb, main);
        } else if (!on && audioCb != null) {
            am.unregisterAudioPlaybackCallback(audioCb);
            audioCb = null;
        }
    }

    /** Có thay đổi trình phát của SmartTube. */
    private void onAudio(List<int[]> players) {
        if (pending.isEmpty()) return;
        if (phase == PH_WAIT_START) { // vừa mở video của mình (hoặc chờ video đang phát): đợi trình phát mới chạy
            if (android.os.SystemClock.uptimeMillis() < ignoreUntil - SETTLE_MS + 1500) return;
            tracked.clear();
            for (int[] p : players) if (p[1] == ST_STARTED) tracked.add(p[0]);
            if (!tracked.isEmpty()) { phase = PH_WATCH; Log.i(TAG, "theo dõi trình phát SmartTube " + tracked); }
            return;
        }
        if (phase != PH_WATCH) return;
        boolean ended = false;
        java.util.Set<Integer> now = new java.util.HashSet<>();
        for (int[] p : players) {
            now.add(p[0]);
            if (tracked.contains(p[0]) && (p[1] == ST_STOPPED || p[1] == ST_RELEASED)) ended = true;
            if (!tracked.contains(p[0]) && p[1] == ST_STARTED) ended = true; // SmartTube tự sang video khác
        }
        for (Integer id : tracked) if (!now.contains(id)) ended = true;      // trình phát bị bỏ
        if (ended) { Log.i(TAG, "hết bài (trình phát âm thanh SmartTube)"); playNext(); }
    }

    /**
     * "Sau bài này mở bài A" (2026-11-23): KHÔNG mở ngay; theo dõi bài ĐANG phát, hết bài (hoặc SmartTube tự sang video
     * khác) thì phát A rồi tới các bài sau. Đang có hàng chờ thì chen A lên đầu hàng chờ.
     */
    void enqueueAfterCurrent(List<String> songs) {
        if (songs == null || songs.isEmpty()) return;
        if (!pending.isEmpty()) {
            pending.addAll(0, songs);
            nextId = nextIdFor = null;
            Log.i(TAG, "chen lên đầu hàng chờ: " + pending);
            prefetch();
            return;
        }
        cancel();
        pending.addAll(songs);
        generation++;
        Log.i(TAG, "đợi hết bài đang phát rồi phát: " + pending);
        watchAudio(true);
        tracked.clear();
        for (int[] p : smartTubePlayers(null)) if (p[1] == ST_STARTED) tracked.add(p[0]);
        phase = tracked.isEmpty() ? PH_WAIT_START : PH_WATCH;
        Log.i(TAG, "trình phát đang phát: " + tracked);
        currentTitle = null;
        ignoreUntil = 0; // bài đang phát không phải do mình vừa mở
        attachStart = android.os.SystemClock.uptimeMillis();
        detach();
        tryAttach(generation);
        prefetch();
    }

    /** "Bài tiếp theo" khi đang có hàng chờ: phát ngay bài chờ kế. */
    void skip() { if (!pending.isEmpty()) playNext(); }

    void cancel() {
        pending.clear();
        phase = PH_IDLE;
        tracked.clear();
        watchAudio(false);
        nextId = nextIdFor = null;
        detach();
        generation++;
    }

    /** Vừa mở một bài: chờ SmartTube lên phiên phát rồi theo dõi; tìm trước bài kế. */
    private void afterOpen() {
        phase = PH_WAIT_START; // bỏ qua trình phát cũ dừng; đợi trình phát của video mới chạy
        tracked.clear();
        currentTitle = null;
        ignoreUntil = android.os.SystemClock.uptimeMillis() + SETTLE_MS;
        attachStart = android.os.SystemClock.uptimeMillis();
        detach();
        tryAttach(generation);
        prefetch();
    }

    private void prefetch() {
        if (pending.isEmpty()) return;
        final String q = pending.get(0);
        if (q.equals(nextIdFor)) return;
        final int gen = generation;
        new Thread(new Runnable() {
            @Override public void run() {
                YouTubeSearch.Result r = null;
                try { r = YouTubeSearch.first(q); } catch (Exception ignored) { }
                final YouTubeSearch.Result res = r;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation || res == null) return;
                        nextId = res.id;
                        nextIdFor = q;
                        Log.i(TAG, "tìm trước “" + q + "” → " + res.id);
                    }
                });
            }
        }, "CarHomeQueuePrefetch").start();
    }

    private void tryAttach(final int gen) {
        if (gen != generation || pending.isEmpty()) return;
        MediaController mc = find();
        if (mc != null) {
            watched = mc;
            mc.registerCallback(cb, main);
            MediaMetadata md = mc.getMetadata();
            if (md != null) currentTitle = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            Log.i(TAG, "theo dõi " + mc.getPackageName() + " “" + currentTitle + "”");
            return;
        }
        if (android.os.SystemClock.uptimeMillis() - attachStart > ATTACH_TIMEOUT_MS) { Log.w(TAG, "không thấy phiên phát SmartTube"); return; }
        main.postDelayed(new Runnable() { @Override public void run() { tryAttach(gen); } }, ATTACH_RETRY_MS);
    }

    private MediaController find() {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx().getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            String[] pkgs = MainActivity.TARGETS[MainActivity.TILE_VIDEO];
            for (MediaController mc : msm.getActiveSessions(null))
                for (String p : pkgs) if (p.equals(mc.getPackageName())) return mc;
        } catch (RuntimeException ignored) { }
        return null;
    }

    private void detach() {
        if (watched != null) {
            try { watched.unregisterCallback(cb); } catch (RuntimeException ignored) { }
            watched = null;
        }
    }

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState st) {
            if (st == null || pending.isEmpty() || watched == null) return;
            int s = st.getState();
            if (s == PlaybackState.STATE_STOPPED) { Log.i(TAG, "hết bài (STOPPED)"); playNext(); return; }
            if (s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_NONE) {
                MediaMetadata md = watched.getMetadata();
                long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
                if (dur > 10000 && st.getPosition() >= dur - 2000) { Log.i(TAG, "hết bài (dừng ở cuối)"); playNext(); }
            }
        }

        @Override public void onMetadataChanged(MediaMetadata md) {
            if (md == null || pending.isEmpty()) return;
            String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (t == null || t.isEmpty()) return;
            if (currentTitle == null || android.os.SystemClock.uptimeMillis() < ignoreUntil) { currentTitle = t; return; }
            if (!t.equals(currentTitle)) { Log.i(TAG, "SmartTube tự sang video khác → phát bài kế"); playNext(); }
        }

        @Override public void onSessionDestroyed() {
            Log.i(TAG, "SmartTube đóng phiên phát → huỷ hàng chờ");
            cancel();
        }
    };

    private void playNext() {
        if (pending.isEmpty()) return;
        long t = android.os.SystemClock.uptimeMillis();
        if (t - lastAdvance < 3000) return; // hai cách báo hết bài cùng lúc: chỉ chuyển một lần
        lastAdvance = t;
        String q = pending.remove(0);
        String id = q.equals(nextIdFor) ? nextId : null;
        nextId = nextIdFor = null;
        detach();
        Log.i(TAG, "phát bài kế “" + q + "” " + (id != null ? "(đã tìm trước)" : "(tìm bây giờ)"));
        player.playQueued(q, id);
        if (pending.isEmpty()) { generation++; phase = PH_IDLE; watchAudio(false); return; }
        afterOpen();
    }
}
