// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Tín hiệu khi gọi MinAI (người dùng yêu cầu 2026-11-22): biết đã gọi được mà không cần nhìn màn hình.
 *
 * - begin(): tạm dừng mọi phiên phát đang chạy (SmartTube, nhạc của hãng...) qua MediaSession (Car Home có quyền
 *   MEDIA_CONTENT_CONTROL), xin tạm quyền âm thanh, rồi phát tiếng "ting" hai nốt ngắn (~0,3 giây).
 * - end(): trả quyền âm thanh và cho phát tiếp ĐÚNG những phiên mình đã dừng (phiên người dùng tự dừng trước đó thì
 *   không đụng tới).
 *
 * Tiếng báo: "hợp âm lướt" (người dùng chọn tiếng số 3, 2026-11-22) — file res/raw/minai_ting.wav, tạo bằng
 * car-ui-designs/minai-compact/make_ting2.py; phát bằng SoundPool qua luồng nhạc (USAGE_MEDIA) vì trên xe luồng này chắc
 * chắn ra loa. File chưa nạp xong thì dùng tạm tiếng hai nốt tạo bằng code. Nguồn không có MediaSession (ví dụ radio FM
 * của hãng) thì không dừng được.
 */
final class MinAiCue {
    private static final String TAG = "CarHomeMinAiCue";
    static final int CHIME_MS = 300;
    /** Micro mở sau ngần này: tiếng báo còn vang, tới ~0,55 giây mới nhỏ hơn đỉnh ~30 dB (đo từ file). */
    static final int MIC_DELAY_MS = 550;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final int RATE = 44100;

    private final Context ctx;
    private final AudioManager am;
    private final List<MediaController> paused = new ArrayList<>();
    private AudioFocusRequest focus;
    private AudioTrack chime;
    private final android.media.SoundPool pool;
    private final int soundId;
    private volatile boolean loaded;

    MinAiCue(Context c) {
        ctx = c.getApplicationContext();
        am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        pool = new android.media.SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        pool.setOnLoadCompleteListener(new android.media.SoundPool.OnLoadCompleteListener() {
            @Override public void onLoadComplete(android.media.SoundPool sp, int id, int status) { loaded = status == 0; }
        });
        soundId = pool.load(ctx, R.raw.minai_ting, 1);
    }

    /** Dừng nhạc / video đang phát và kêu "ting". */
    void begin() {
        BackGestureService.holdCarAudio(true); // hãng mở kênh media (không ai giữ nguồn thì hãng tắt tiếng media)
        pauseMedia();
        if (am != null && focus == null) {
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(aa).setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                        @Override public void onAudioFocusChange(int change) { }
                    }).build();
            try { am.requestAudioFocus(focus); } catch (RuntimeException ignored) { }
        }
        // Đợi hãng mở lại kênh media (hãng tăng âm lượng dần ~50 ms) rồi mới kêu, kẻo mất tiếng đầu.
        main.postDelayed(this::playChime, 150);
    }

    /** MinAI xong việc: trả quyền âm thanh, phát tiếp những gì mình đã dừng. */
    void end() {
        BackGestureService.holdCarAudio(false);
        if (am != null && focus != null) {
            try { am.abandonAudioFocusRequest(focus); } catch (RuntimeException ignored) { }
        }
        focus = null;
        for (MediaController mc : paused) {
            try {
                PlaybackState st = mc.getPlaybackState();
                if (st == null || st.getState() != PlaybackState.STATE_PLAYING) mc.getTransportControls().play();
                Log.i(TAG, "phát tiếp " + mc.getPackageName());
            } catch (RuntimeException ignored) { }
        }
        paused.clear();
    }

    /** MinAI vừa mở nhạc / video mới: đừng phát tiếp nguồn cũ khi xong. */
    void forgetPaused() { paused.clear(); }

    boolean hasPaused() { return !paused.isEmpty(); }

    void release() {
        end();
        if (chime != null) { chime.release(); chime = null; }
        pool.release();
    }

    private void pauseMedia() {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            for (MediaController mc : msm.getActiveSessions(null)) {
                if (ctx.getPackageName().equals(mc.getPackageName())) continue;
                PlaybackState st = mc.getPlaybackState();
                if (st == null || st.getState() != PlaybackState.STATE_PLAYING) continue;
                mc.getTransportControls().pause();
                boolean known = false;
                for (MediaController p : paused) if (p.getSessionToken().equals(mc.getSessionToken())) known = true;
                if (!known) paused.add(mc);
                Log.i(TAG, "tạm dừng " + mc.getPackageName());
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "không dừng được nhạc: " + e);
        }
    }

    private void playChime() {
        if (loaded && pool.play(soundId, 1f, 1f, 1, 0, 1f) != 0) return;
        Log.w(TAG, "tiếng báo chưa nạp xong, dùng tiếng tạm");
        try {
            if (chime == null) {
                short[] pcm = tone();
                chime = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
                chime.write(pcm, 0, pcm.length);
            }
            chime.stop();
            chime.reloadStaticData();
            chime.play();
        } catch (RuntimeException e) {
            Log.w(TAG, "không phát được tiếng ting: " + e);
            if (chime != null) { chime.release(); chime = null; }
        }
    }

    /** Hai nốt sáng (Mi6 rồi La6), mỗi nốt tắt dần, có chút hoạ âm cho giống tiếng chuông nhỏ. */
    private static short[] tone() {
        int n = RATE * CHIME_MS / 1000;
        short[] out = new short[n];
        double[][] notes = {{1318.5, 0.000, 0.30}, {1760.0, 0.095, 0.30}}; // tần số, bắt đầu (giây), độ to
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE, v = 0;
            for (double[] nt : notes) {
                double dt = t - nt[1];
                if (dt < 0) continue;
                double env = Math.min(1, dt / 0.004) * Math.exp(-dt * 16);
                v += nt[2] * env * (Math.sin(2 * Math.PI * nt[0] * dt) + 0.25 * Math.sin(4 * Math.PI * nt[0] * dt));
            }
            double fadeOut = Math.min(1, (n - i) / (RATE * 0.02));
            out[i] = (short) Math.max(-32767, Math.min(32767, v * fadeOut * 32767 * 0.8));
        }
        return out;
    }
}
