// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;

/**
 * Thu âm một câu nói từ micro (16 kHz, mono, PCM 16 bit) và báo độ to theo thời gian thực để MinAI rung theo giọng.
 *
 * Tự dừng khi: đã nói rồi im khoảng 1,2 giây; hoặc 5 giây không nghe thấy gì; hoặc quá 10 giây. Âm thanh chỉ nằm trong
 * bộ nhớ (để sau này gửi máy chủ), không ghi ra file. Cần quyền RECORD_AUDIO; micro đang bị app khác giữ thì báo lỗi.
 */
final class VoiceCapture {
    interface Callback {
        void onLevel(float level);                 // 0..1, khoảng 30 lần/giây
        void onDone(byte[] pcm, boolean heardSpeech);
        void onError(String message);
    }

    static final int RATE = 16000;
    private static final float SPEAK = 0.38f, QUIET = 0.2f;
    private static final long END_SILENCE = 1200, NO_SPEECH = 5000, MAX = 10000;

    private final Handler main = new Handler(Looper.getMainLooper());
    // Mỗi phiên mic một thẻ riêng (2026-11-27): trước đây cờ "running" dùng chung → luồng mic CŨ kết thúc muộn đặt running = false
    // sau khi phiên MỚI đã bắt đầu → phiên mới tắt ngay ("không nghe thấy").
    private volatile Object token;
    private Thread thread;

    boolean isRunning() { return token != null; }

    void start(Context c, final Callback cb) {
        if (token != null) return;
        final Context app = c.getApplicationContext();
        final Object my = new Object();
        token = my;
        thread = new Thread(new Runnable() {
            @Override public void run() { loop(app, cb, my); }
        }, "MinAI-mic");
        thread.start();
    }

    /** Dừng sớm (người dùng chạm lại quả cầu hoặc đóng MinAI); phần đã thu vẫn được báo qua onDone. */
    void stop() { token = null; }

    /** Mở micro; null nếu bận / lỗi (đã giải phóng). */
    private static AudioRecord open() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
        if (ar.getState() == AudioRecord.STATE_INITIALIZED) {
            ar.startRecording();
            if (ar.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return ar;
            try { ar.stop(); } catch (RuntimeException ignored) { }
        }
        ar.release();
        return null;
    }

    private void loop(final Context ctx, final Callback cb, final Object my) {
        AudioRecord ar = null;
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream(RATE * 2 * 6);
        boolean heard = false;
        try {
            ar = open();
            // 0.63: micro bận → có mã MinAI + công tắc bật thì tắt trợ lý tiếng Trung của hãng rồi thử lại (nó cần chút thời gian nhả micro)
            if (ar == null && VendorVoice.freeMic(ctx)) {
                for (int i = 0; i < 4 && ar == null && token == my; i++) {
                    SystemClock.sleep(500);
                    ar = open();
                }
            }
            if (ar == null) { fail(cb, VendorVoice.busyMessage(ctx)); return; }
            short[] buf = new short[512]; // 32 ms
            byte[] bytes = new byte[1024];
            long t0 = SystemClock.uptimeMillis(), lastVoice = 0;
            float smooth = 0;
            while (token == my) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) break;
                double sum = 0;
                for (int i = 0; i < n; i++) {
                    sum += (double) buf[i] * buf[i];
                    bytes[2 * i] = (byte) buf[i];
                    bytes[2 * i + 1] = (byte) (buf[i] >> 8);
                }
                if (pcm.size() < RATE * 2 * 12) pcm.write(bytes, 0, n * 2);
                double rms = Math.sqrt(sum / n) / 32768.0;
                // đổi sang thang 0..1 theo dB: -55 dB (im) → 0, -10 dB (rất to) → 1
                float lvl = (float) ((20 * Math.log10(Math.max(rms, 1e-6)) + 55) / 45);
                lvl = Math.max(0f, Math.min(1f, lvl));
                smooth = lvl > smooth ? lvl : smooth * 0.8f + lvl * 0.2f;
                final float out = smooth;
                main.post(new Runnable() { @Override public void run() { cb.onLevel(out); } });
                long now = SystemClock.uptimeMillis();
                if (lvl > SPEAK) { heard = true; lastVoice = now; }
                else if (lvl > QUIET && heard) lastVoice = now;
                if (heard && now - lastVoice > END_SILENCE) break;      // nói xong
                if (!heard && now - t0 > NO_SPEECH) break;               // không ai nói
                if (now - t0 > MAX) break;
            }
        } catch (SecurityException e) {
            fail(cb, "Car Home chưa có quyền dùng micro");
            return;
        } catch (RuntimeException e) {
            fail(cb, "Micro lỗi: " + e.getMessage());
            return;
        } finally {
            if (ar != null) {
                try { ar.stop(); } catch (RuntimeException ignored) { }
                ar.release();
            }
            if (token == my) token = null;
        }
        final boolean h = heard;
        main.post(new Runnable() { @Override public void run() { cb.onLevel(0); cb.onDone(pcm.toByteArray(), h); } });
    }

    private void fail(final Callback cb, final String msg) { // thẻ phiên được trả trong finally của loop
        main.post(new Runnable() { @Override public void run() { cb.onError(msg); } });
    }
}
