// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Cầu nối âm thanh: cho núm/phím âm lượng của xe chỉnh được tiếng của app cài thêm (SmartTube...).
 *
 * Xe dùng dịch vụ âm thanh riêng của hãng ("qg.audio_policy", app com.qinggan.audiopolicy.service): núm âm lượng
 * chỉnh nguồn mà dịch vụ này đang chọn. App của hãng tự xin nguồn qua dịch vụ đó; app cài thêm thì không, nên núm
 * vẫn chỉnh nguồn cũ (thường là nhạc Bluetooth). Lớp này xin nguồn "media" thay cho app cài thêm khi app đó đang
 * phát, và chuyển các lệnh tạm dừng / tiếp tục / dừng của hãng (cuộc gọi, Radio, nhạc Bluetooth...) cho app đó.
 *
 * Gọi đúng các lệnh mà thư viện của hãng (AudioPolicyManager) dùng, qua Binder; không sửa gì của hãng.
 * Không có dịch vụ của hãng (máy ảo) thì lớp này không làm gì. Tắt được trong lưới Ứng dụng.
 */
final class AudioBridge implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String KEY_ENABLED = "audio_bridge";
    private static final String TAG = "CarHomeAudio";

    // Hằng số lấy từ AudioPolicyManager / IAudioPolicyService của hãng.
    private static final String SERVICE = "qg.audio_policy";
    private static final String SERVICE_DESC = "com.qinggan.audiopolicy.IAudioPolicyService";
    private static final String CALLBACK_DESC = "com.qinggan.audiopolicy.IAudioPolicyCallback";
    private static final int TX_ABANDON = 2, TX_REQUEST_EX = 46;
    private static final int STREAM_MEDIA = 3, REQUEST_MAY_PENDING = 1, EXTRA_NORMAL = 0;
    private static final int GRANTED = 1, PENDING = 2;
    private static final int MSG_PLAY = 1, MSG_PAUSE = 2, MSG_RESUME = 3, MSG_STOP = 4;
    private static final String CLIENT_ID = "vn.carhome.launcher.AudioBridge";

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IBinder token = new Binder();
    private final List<MediaController> watched = new ArrayList<>();
    private MediaSessionManager msm;
    private IBinder service;
    private boolean enabled, holding, pausedByCar;
    private MediaController target; // app cài thêm đang được cầu nối thay mặt
    /**
     * App cài thêm đang PHÁT TIẾNG nhưng không có phiên phát nhạc (2026-11-26: Cho Phim TV phát phim mà xe câm — app không
     * báo MediaSession, không xin quyền phát, nên trước đây cầu nối không biết để xin nguồn media). Đọc từ danh sách bộ phát
     * âm thanh của Android (AudioPlaybackConfiguration; Car Home có MODIFY_AUDIO_ROUTING nên thấy được uid).
     */
    private String rawPlayer;
    private boolean rawHold;
    private android.media.AudioManager am;
    private final android.media.AudioManager.AudioPlaybackCallback playback = new android.media.AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<android.media.AudioPlaybackConfiguration> configs) { onPlayers(configs); }
    };

    /** Nhận lệnh của dịch vụ âm thanh hãng (giống IAudioPolicyCallback.Stub). */
    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(CALLBACK_DESC);
            final int msg = data.readInt();
            data.readString(); // clientId
            data.readInt();    // tham số
            main.post(new Runnable() { @Override public void run() { onCarMessage(msg); } });
            if (reply != null) {
                reply.writeNoException();
                reply.writeInt(msg == MSG_PAUSE || msg == MSG_RESUME || msg == MSG_STOP || msg == MSG_PLAY ? 1 : 0);
            }
            return true;
        }
    };

    private final IBinder.DeathRecipient serviceDied = new IBinder.DeathRecipient() {
        @Override public void binderDied() {
            main.post(new Runnable() { @Override public void run() { service = null; holding = false; } });
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) { watch(list); }
            };

    private final MediaController.Callback stateChanged = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { evaluate(); }
        @Override public void onSessionDestroyed() { evaluate(); }
    };

    AudioBridge(Context c) {
        ctx = c;
        callback.attachInterface(null, CALLBACK_DESC);
        prefs = c.getSharedPreferences("carhome", Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(this);
        setEnabled(prefs.getBoolean(KEY_ENABLED, true));
    }

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (KEY_ENABLED.equals(key)) setEnabled(p.getBoolean(KEY_ENABLED, true));
    }

    private void setEnabled(boolean on) {
        if (on == enabled) return;
        enabled = on;
        if (am == null) am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try {
            if (on) { am.registerAudioPlaybackCallback(playback, main); onPlayers(am.getActivePlaybackConfigurations()); }
            else { am.unregisterAudioPlaybackCallback(playback); rawPlayer = null; rawHold = false; }
        } catch (RuntimeException e) {
            Log.w(TAG, "không theo dõi được bộ phát âm thanh: " + e);
        }
        if (on) {
            try {
                msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                msm.addOnActiveSessionsChangedListener(sessionsChanged, null, main); // cần MEDIA_CONTENT_CONTROL
                watch(msm.getActiveSessions(null));
            } catch (RuntimeException e) {
                Log.w(TAG, "không theo dõi được phiên phát nhạc: " + e);
                msm = null;
            }
        } else {
            if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsChanged);
            watch(new ArrayList<MediaController>());
            release();
        }
    }

    void destroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        main.removeCallbacks(rawRecheck);
        main.removeCallbacks(assistTimeout);
        naviVoice(false); // 2026-11-27: đang đọc chỉ dẫn mà Car Home dừng thì trả kênh chỉ dẫn, không để hãng hạ nhỏ nhạc mãi
        assistants.clear();
        setEnabled(false);
        release();        // công tắc cầu nối tắt sẵn thì setEnabled không trả nguồn MinAI đang giữ
    }

    /** App trước màn hình đổi: chủ xe quay lại app đã bị hãng lấy nguồn thì cho nó xin lại. */
    void onForeground(String pkg) {
        if (pkg != null && pkg.equals(rawYield)) { rawYield = null; evaluate(); }
    }

    private void watch(List<MediaController> list) {
        for (MediaController mc : watched) mc.unregisterCallback(stateChanged);
        watched.clear();
        if (enabled && list != null) {
            for (MediaController mc : list) {
                if (!isExternal(mc.getPackageName())) continue;
                mc.registerCallback(stateChanged, main);
                watched.add(mc);
            }
        }
        evaluate();
    }

    /** App cài thêm: không phải của hãng, không phải Bluetooth/hệ thống, không phải Car Home. */
    private boolean isExternal(String pkg) {
        return pkg != null && !pkg.startsWith("com.qinggan.") && !pkg.startsWith("com.pateo.")
                && !pkg.startsWith("com.android.") && !pkg.equals("android") && !pkg.equals(ctx.getPackageName());
    }

    /** Bộ phát âm thanh đổi: tìm app cài thêm đang phát tiếng media mà không có phiên phát nhạc. */
    // Rà vòng lặp 30/11: app không phiên phát mà chỉ kêu NGẮN (Wyn báo tốc độ, tiếng tít…) lúc nhạc Bluetooth / Radio của hãng
    // đang phát → trước đây giành nguồn media ngay → hãng dừng nhạc Bluetooth (iPhone 14–22 giây mới phát lại) và khi trả nguồn
    // thì Bluetooth KHÔNG tự phát lại; mỗi lần cảnh báo lại giành → nhạc ngắt liên tục. Giờ: hãng đang phát thì app đó phải phát
    // liền 4 giây (phim / video thật) mới giành; không có gì phát thì giành ngay như cũ (không thì hãng tắt tiếng, tiếng tít câm).
    private static final long RAW_MIN_MS = 4000;
    private String rawSeen;
    private long rawSeenAt;
    private final Runnable rawRecheck = new Runnable() {
        @Override public void run() {
            if (!enabled || am == null) return;
            try { onPlayers(am.getActivePlaybackConfigurations()); } catch (RuntimeException ignored) { }
        }
    };

    private void onPlayers(List<android.media.AudioPlaybackConfiguration> configs) {
        String found = null;
        boolean otherPlaying = false; // nguồn của hãng / Bluetooth đang phát
        if (configs != null) for (android.media.AudioPlaybackConfiguration c : configs) {
            try {
                int usage = c.getAudioAttributes().getUsage();
                if (usage != android.media.AudioAttributes.USAGE_MEDIA && usage != android.media.AudioAttributes.USAGE_UNKNOWN) continue;
                int state = (Integer) c.getClass().getMethod("getPlayerState").invoke(c);
                if (state != 2) continue; // PLAYER_STATE_STARTED
                int uid = (Integer) c.getClass().getMethod("getClientUid").invoke(c);
                if (uid < 10000) { otherPlaying = true; continue; } // hệ thống / Bluetooth
                String[] pkgs = ctx.getPackageManager().getPackagesForUid(uid);
                if (pkgs == null) continue;
                for (String p : pkgs) {
                    if (p.startsWith("com.qinggan.") || p.startsWith("com.pateo.")) otherPlaying = true;
                    if (found == null && isExternal(p) && !hasSession(p)) found = p;
                }
            } catch (Exception e) {
                // máy không cho đọc (thiếu quyền): bỏ qua
            }
        }
        if (found != null && !found.equals(rawPlayer) && !holding && otherPlaying) {
            long now = android.os.SystemClock.uptimeMillis();
            if (!found.equals(rawSeen)) { rawSeen = found; rawSeenAt = now; }
            if (now - rawSeenAt < RAW_MIN_MS) { // chưa đủ lâu: chờ rồi xét lại (một lần hẹn, không chồng)
                main.removeCallbacks(rawRecheck);
                main.postDelayed(rawRecheck, RAW_MIN_MS - (now - rawSeenAt) + 50);
                found = null;
            }
        } else if (found == null) {
            rawSeen = null;
            main.removeCallbacks(rawRecheck);
        }
        if (found == null || !found.equals(rawYield)) rawYield = null; // app đó đã thôi phát / đổi app: lần phát sau xin như thường
        if (found == null ? rawPlayer != null : !found.equals(rawPlayer))
            Log.i(TAG, found != null ? "app không có phiên phát đang phát tiếng: " + found : "app không có phiên phát đã thôi phát");
        rawPlayer = found;
        evaluate();
    }

    /** App này có phiên phát nhạc (đã được theo dõi theo cách cũ) không. */
    private boolean hasSession(String pkg) {
        for (MediaController mc : watched) if (pkg.equals(mc.getPackageName())) return true;
        return false;
    }

    private static boolean playing(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    private static boolean ended(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        return s == null || s.getState() == PlaybackState.STATE_STOPPED || s.getState() == PlaybackState.STATE_NONE
                || s.getState() == PlaybackState.STATE_ERROR;
    }

    /**
     * App cài thêm bắt đầu phát → xin nguồn "media". Tạm dừng thì vẫn giữ (như app nhạc của hãng, để núm vẫn chỉnh
     * đúng và Bluetooth không tự phát lại). Dừng hẳn / đóng phiên → trả nguồn.
     */
    private void evaluate() {
        if (!enabled) return;
        MediaController play = null;
        boolean yieldedStillPlaying = false;
        for (MediaController mc : watched) {
            if (!playing(mc)) continue;
            if (yieldToken != null && mc.getSessionToken().equals(yieldToken)) { yieldedStillPlaying = true; continue; }
            if (play == null) play = mc;
        }
        // app vừa bị hãng lấy nguồn đã thôi phát → lần phát sau xin như thường
        if (!yieldedStillPlaying) yieldToken = null;
        if (play != null) {
            main.removeCallbacks(delayedRelease);
            target = play;
            rawHold = false;
            pausedByCar = false;
            if (!holding) request();
            return;
        }
        if (rawPlayer != null) { // app không có phiên phát (Cho Phim…) đang phát tiếng → xin nguồn media thay nó
            main.removeCallbacks(delayedRelease);
            target = null;
            rawHold = true;
            // 2026-11-27: hãng vừa lấy nguồn (chủ xe chuyển Radio / nhạc Bluetooth) mà app này vẫn phát nền thì KHÔNG giành
            // lại — trước đây lần đổi bộ phát kế tiếp là xin lại, cắt ngang Radio / Bluetooth, có thể giành qua giành lại.
            if (!holding && !rawPlayer.equals(rawYield)) request();
            return;
        }
        if (holding && rawHold) { // app đó thôi phát: chờ như SmartTube rồi trả nguồn
            rawHold = false;
            main.removeCallbacks(delayedRelease);
            main.postDelayed(delayedRelease, RELEASE_DELAY_MS);
            return;
        }
        if (holding && target != null) {
            boolean alive = false;
            for (MediaController mc : watched) {
                if (mc.getSessionToken().equals(target.getSessionToken()) && !ended(mc)) alive = true;
            }
            // SmartTube báo "dừng" thoáng qua mỗi lần chuyển video; chờ một lúc rồi mới trả nguồn để không tắt/bật
            // tiếng liên tục. Phát lại trong lúc chờ thì huỷ.
            main.removeCallbacks(delayedRelease);
            if (!alive && !pausedByCar) main.postDelayed(delayedRelease, RELEASE_DELAY_MS);
            // 2026-11-28 (lỗi trên xe: nhạc Bluetooth của điện thoại không ra loa vì Car Home còn giữ nguồn "media" → hãng
            // thấy có nhạc Bluetooth mà không mở tiếng, kênh a2dp = 0): app còn đó nhưng chỉ TẠM DỪNG thì trước đây giữ nguồn
            // mãi. Nay tạm dừng quá 20 giây thì trả nguồn; phát lại thì evaluate() xin lại như thường.
            else if (alive && !pausedByCar) main.postDelayed(delayedRelease, PAUSED_RELEASE_MS);
            // hãng bảo tạm dừng (cuộc gọi, cảnh báo…) rồi không bao giờ cho phát lại: không giữ nguồn mãi
            else if (pausedByCar) main.postDelayed(delayedRelease, CAR_PAUSE_RELEASE_MS);
        } else if (holding && assistants.isEmpty()) {
            // Chốt an toàn (28/11): đang giữ nguồn mà không còn app nào của mình phát và không rõ giữ cho ai → trả sau 20 giây.
            // (Trên xe 28/11 Car Home giữ nguồn "media" nhiều giờ dù không app nào phát; dừng hẳn app CarPlay cũng không trả.)
            main.removeCallbacks(delayedRelease);
            main.postDelayed(delayedRelease, PAUSED_RELEASE_MS);
        }
    }

    // Mã phím của dịch vụ phím hãng (QGKeyEvent, đọc trong KeyManagerService của xe 2026-11-23).
    static final int VKEY_NEXT = 3, VKEY_PREV = 4, VKEY_PLAY_PAUSE = 6, VKEY_STOP = 7, VKEY_PLAY = 8, VKEY_PAUSE = 9;

    /**
     * Phím nhạc trên vô lăng (2026-11-23): khi Car Home đang giữ nguồn media cho app cài thêm (SmartTube...), hãng coi Car
     * Home là nguồn đang phát và gửi phím Next/Prev cho Car Home → chuyển sang đúng app đó. Không giữ nguồn (nhạc của hãng,
     * Bluetooth đang phát) thì không làm gì: hãng tự xử lý. Trả true nếu đã chuyển.
     */
    /** Đang giữ nguồn media thay mặt một app cài thêm (không tính lúc chỉ giữ cho MinAI). */
    boolean isHolding() { return holding && (target != null || rawHold); }

    boolean mediaKey(int vendorCode) {
        MediaController mc = holding ? target : null;
        if (mc == null) return false;
        MediaController.TransportControls tc = mc.getTransportControls();
        try {
            switch (vendorCode) {
                case VKEY_NEXT: tc.skipToNext(); break;
                case VKEY_PREV: tc.skipToPrevious(); break;
                case VKEY_PLAY_PAUSE: if (playing(mc)) tc.pause(); else tc.play(); break;
                case VKEY_PLAY: tc.play(); break;
                case VKEY_PAUSE: case VKEY_STOP: tc.pause(); break;
                default: return false;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "không chuyển được phím nhạc: " + e);
            return false;
        }
        Log.i(TAG, "phím nhạc " + vendorCode + " → " + mc.getPackageName());
        return true;
    }

    private static final long RELEASE_DELAY_MS = 8000, PAUSED_RELEASE_MS = 20_000, CAR_PAUSE_RELEASE_MS = 180_000;
    private final Runnable delayedRelease = new Runnable() {
        @Override public void run() {
            if (!assistants.isEmpty() || rawPlayer != null) return;
            for (MediaController mc : watched) if (playing(mc)) return;
            release();
        }
    };

    // MinAI giữ nguồn media (2026-11-23): khi không có app nào giữ nguồn, dịch vụ âm thanh của hãng hạ kênh media về 0 và
    // tắt tiếng (đọc trên xe) → tiếng "ting" và giọng đọc của MinAI câm. Lúc MinAI hoạt động thì xin nguồn như app Nhạc
    // của hãng, xong thì trả (trừ khi app cài thêm đang phát và cần giữ).
    // 2026-11-27: trước đây là MỘT cờ dùng chung cho MinAI và câu đọc ngắn (dẫn đường, quá tốc độ…): bên xong trước trả
    // luôn nguồn của bên kia (giọng bên kia câm). Giờ ghi theo từng bên giữ; còn ai giữ thì chưa trả.
    private final java.util.HashSet<String> assistants = new java.util.HashSet<>();
    private boolean assistantOnly; // nguồn đang giữ là do MinAI xin (trước đó không app nào giữ)
    private android.media.session.MediaSession.Token yieldToken; // phiên vừa bị hãng lấy nguồn: không giành lại khi nó còn "đang phát"
    private String rawYield;       // app không phiên phát vừa bị hãng lấy nguồn: không giành lại cho tới khi nó thôi phát / lên trước

    // Rà vòng lặp 30/11: bên nào xin mà không trả (MinAI lỗi giữa chừng…) thì nguồn media bị giữ mãi → nhạc Bluetooth không ra
    // loa (lỗi 28/11). Chốt an toàn: giữ cho MinAI / câu đọc quá 3 phút thì tự trả phần đó.
    private static final long ASSIST_MAX_MS = 180_000;
    private final Runnable assistTimeout = new Runnable() {
        @Override public void run() {
            if (assistants.isEmpty()) return;
            Log.w(TAG, "giữ nguồn cho " + assistants + " quá 3 phút: tự trả");
            for (String w : new ArrayList<>(assistants)) holdForAssistant(w, false);
        }
    };

    void holdForAssistant(String who, boolean on) {
        if (on) {
            if (assistants.isEmpty()) assistantOnly = !holding;
            assistants.add(who);
            main.removeCallbacks(delayedRelease);
            main.removeCallbacks(assistTimeout);
            main.postDelayed(assistTimeout, ASSIST_MAX_MS);
            if (!holding) request();
            return;
        }
        if (assistants.isEmpty() || assistants.size() == 1 && assistants.contains(who)) main.removeCallbacks(assistTimeout);
        if (!assistants.remove(who) || !assistants.isEmpty()) return; // bên này không giữ, hoặc còn bên khác đang đọc
        boolean other = rawPlayer != null;
        for (MediaController mc : watched) if (playing(mc)) other = true;
        if (other) return;
        if (assistantOnly) { release(); return; }
        // Nguồn đã được giữ thay một app từ trước khi MinAI gọi (app đó bị MinAI tạm dừng, sắp phát lại): KHÔNG trả rồi xin
        // lại (tiếng video hụt / tăng dần mỗi lần dùng MinAI). App còn phiên phát thì giữ như lúc tạm dừng; không thì trả sau.
        boolean alive = false;
        if (target != null) for (MediaController mc : watched)
            if (mc.getSessionToken().equals(target.getSessionToken()) && !ended(mc)) alive = true;
        main.removeCallbacks(delayedRelease);
        if (!alive && !pausedByCar) main.postDelayed(delayedRelease, RELEASE_DELAY_MS);
            // 2026-11-28 (lỗi trên xe: nhạc Bluetooth của điện thoại không ra loa vì Car Home còn giữ nguồn "media" → hãng
            // thấy có nhạc Bluetooth mà không mở tiếng, kênh a2dp = 0): app còn đó nhưng chỉ TẠM DỪNG thì trước đây giữ nguồn
            // mãi. Nay tạm dừng quá 20 giây thì trả nguồn; phát lại thì evaluate() xin lại như thường.
            else if (alive && !pausedByCar) main.postDelayed(delayedRelease, PAUSED_RELEASE_MS);
            // hãng bảo tạm dừng (cuộc gọi, cảnh báo…) rồi không bao giờ cho phát lại: không giữ nguồn mãi
            else if (pausedByCar) main.postDelayed(delayedRelease, CAR_PAUSE_RELEASE_MS);
    }

    private IBinder service() {
        if (service != null && service.isBinderAlive()) return service;
        try {
            service = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, SERVICE);
            if (service != null) service.linkToDeath(serviceDied, 0);
        } catch (Exception e) {
            service = null; // máy không có dịch vụ âm thanh của hãng
        }
        return service;
    }

    private void request() {
        IBinder s = service();
        if (s == null) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            d.writeInt(STREAM_MEDIA);
            d.writeInt(-1);
            d.writeStrongBinder(token);
            d.writeStrongBinder(callback);
            d.writeString(CLIENT_ID);
            d.writeString(ctx.getPackageName());
            d.writeInt(REQUEST_MAY_PENDING);
            d.writeInt(EXTRA_NORMAL);
            s.transact(TX_REQUEST_EX, d, r, 0);
            r.readException();
            int res = r.readInt();
            holding = res == GRANTED || res == PENDING;
            Log.i(TAG, "xin nguồn media cho " + (target != null ? target.getPackageName() : rawPlayer != null ? rawPlayer : "?") + " → " + res);
        } catch (Exception e) {
            Log.w(TAG, "xin nguồn lỗi: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Trả nguồn, không bảo hãng tự phát lại nguồn cũ (resume = false) để nhạc Bluetooth không tự bật. */
    // ---------- Kênh CHỈ DẪN ĐƯỜNG của hãng cho giọng đọc (mục A, 2026-11-26) ----------
    // Lúc nhạc (Bluetooth / radio / app) đang phát, giọng đọc chỉ dẫn KHÔNG giành nguồn media nữa (giành media làm app
    // Bluetooth của hãng dừng nhạc iPhone 14–22 giây). Xin nguồn STREAM_NAVI (1) — như app dẫn đường của hãng — để hãng tự
    // hạ nhỏ nhạc trong lúc đọc rồi trả lại. Mã client riêng, callback riêng (không đụng trạng thái giữ media ở trên).
    private static final int STREAM_NAVI = 1;
    private static final String NAVI_CLIENT_ID = "vn.carhome.launcher.NaviVoice";
    private final IBinder naviToken = new Binder();
    private final Binder naviCallback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
            return true; // giọng đọc ngắn: bỏ qua lệnh của hãng
        }
    };
    private boolean naviHeld;

    /** Xin / trả kênh chỉ dẫn đường của hãng (true = hãng cho). */
    boolean naviVoice(boolean on) {
        IBinder s = service();
        if (s == null || on == naviHeld) return naviHeld;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            if (on) {
                d.writeInt(STREAM_NAVI);
                d.writeInt(-1);
                d.writeStrongBinder(naviToken);
                d.writeStrongBinder(naviCallback);
                d.writeString(NAVI_CLIENT_ID);
                d.writeString(ctx.getPackageName());
                d.writeInt(REQUEST_MAY_PENDING);
                d.writeInt(EXTRA_NORMAL);
                s.transact(TX_REQUEST_EX, d, r, 0);
                r.readException();
                int res = r.readInt();
                naviHeld = res == GRANTED || res == PENDING;
                Log.i(TAG, "xin kênh chỉ dẫn đường → " + res);
            } else {
                d.writeStrongBinder(naviCallback);
                d.writeString(NAVI_CLIENT_ID);
                d.writeInt(0);
                s.transact(TX_ABANDON, d, r, 0);
                r.readException();
                naviHeld = false;
                Log.i(TAG, "trả kênh chỉ dẫn đường → " + r.readInt());
            }
        } catch (Exception e) {
            Log.w(TAG, "kênh chỉ dẫn đường lỗi: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
        return naviHeld;
    }

    private void release() {
        main.removeCallbacks(delayedRelease);
        if (!holding) return;
        holding = false;
        pausedByCar = false;
        IBinder s = service();
        if (s == null) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SERVICE_DESC);
            d.writeStrongBinder(callback);
            d.writeString(CLIENT_ID);
            d.writeInt(0);
            s.transact(TX_ABANDON, d, r, 0);
            r.readException();
            Log.i(TAG, "trả nguồn media → " + r.readInt());
        } catch (Exception e) {
            Log.w(TAG, "trả nguồn lỗi: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Lệnh từ hãng: tạm dừng khi có cuộc gọi/cảnh báo, tiếp tục sau đó, dừng khi nguồn khác (Bluetooth, Radio) giành. */
    private void onCarMessage(int msg) {
        Log.i(TAG, "lệnh của hãng: " + msg);
        // Hãng gửi "dừng" ngay sau khi mình tự trả nguồn; lúc đó không giữ nguồn nên bỏ qua, kẻo dừng nhầm video kế.
        if (!holding) return;
        MediaController t = target;
        switch (msg) {
            case MSG_PAUSE:
                if (t != null && playing(t)) { t.getTransportControls().pause(); pausedByCar = true; }
                break;
            case MSG_PLAY:
            case MSG_RESUME:
                if (t != null && pausedByCar) t.getTransportControls().play();
                pausedByCar = false;
                break;
            case MSG_STOP:
                if (rawHold && rawPlayer != null) rawYield = rawPlayer; // app không dừng được: nhường, không giành lại
                // 2026-11-27: app CÓ phiên phát (CarPlay, riutube, Zing…) cũng nhường cho tới khi nó thực sự thôi phát. Trước đây lệnh
                // dừng chưa kịp có tác dụng (CarPlay phải chờ iPhone) mà Radio / Bluetooth đã bắt đầu → Car Home thấy app vẫn "đang
                // phát" → xin nguồn lại → cắt Radio → hãng lại báo dừng… giành qua giành lại.
                if (t != null && playing(t)) yieldToken = t.getSessionToken();
                holding = false; // nguồn đã bị lấy, hãng không cần mình trả
                pausedByCar = false;
                if (t != null && playing(t)) t.getTransportControls().pause();
                break;
            default:
                break;
        }
    }
}
