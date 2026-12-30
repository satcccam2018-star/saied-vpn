// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/**
 * MinAI → Siri → Google Maps trên CarPlay (27/11, chủ xe chọn "cách 2", duyệt "làm hết").
 *
 * Chủ xe nói với MinAI "chỉ đường đến X bằng Google Maps" (hoặc "trên CarPlay / iPhone / Apple Maps"). Máy chủ MinAI trả hành động
 * navigate như thường; câu nói có nhắc Google Maps / CarPlay / iPhone thì thay vì bản đồ của Car Home:
 *   1. soạn câu "Chỉ đường đến X bằng Google Maps", lấy giọng đọc từ máy chủ MinAI (/speak);
 *   2. giải mã giọng đọc → PCM 16 kHz mono 16 bit (định dạng micro của hộp CPC200);
 *   3. gửi app CarPlay (SIRI_SAY): app gọi Siri qua hộp, khi hộp xin micro thì phát câu này THAY micro xe;
 *   4. app CarPlay báo lại (SIRI_RESULT). Không được (CarPlay qua hộp chưa chạy — vd đang dùng DiPlay —, Siri không mở micro,
 *      lỗi mạng) → dùng bản đồ của Car Home như cũ, MinAI báo lý do.
 * Cần trên iPhone: Siri tiếng Việt, cho phép Siri khi khoá máy, Google Maps cho phép dùng với Siri. CHƯA thử trên xe.
 */
final class SiriBridge {
    private static final String TAG = "CarHomeSiri";
    private static final String CP_PKG = "vn.carhome.carplay", CP_SVC = "vn.carhome.carplay.CarPlayService";
    private static final String ACTION_SAY = "vn.carhome.carplay.SIRI_SAY", ACTION_RESULT = "vn.carhome.carplay.SIRI_RESULT";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SiriBridge() {}

    /** Câu chủ xe nói có muốn dẫn đường bằng bản đồ trên iPhone không. */
    static boolean wanted(String you) {
        if (you == null) return false;
        String s = you.toLowerCase(new Locale("vi"));
        return s.contains("google") || s.contains("gu gồ") || s.contains("gu-gồ") || s.contains("gúc gồ") || s.contains("car play")
                || s.contains("carplay") || s.contains("iphone") || s.contains("ai phôn") || s.contains("apple map") || s.contains("siri")
                || s.contains("bản đồ điện thoại") || s.contains("bản đồ trên điện thoại");
    }

    /** Câu nói hộ vào Siri. */
    static String sentence(String you, String dest) {
        String s = you == null ? "" : you.toLowerCase(new Locale("vi"));
        String app = s.contains("apple") ? " bằng Apple Maps" : " bằng Google Maps"; // mặc định Google Maps (chủ xe dùng)
        return "Chỉ đường đến " + dest.trim() + app;
    }

    /**
     * Thử nhờ Siri. ok/fail gọi trên luồng chính; fail(lý do) → nơi gọi tự dùng bản đồ Car Home.
     */
    static void go(final Context c, final String you, final String dest, final Runnable ok, final java.util.function.Consumer<String> fail) {
        final Context app = c.getApplicationContext();
        final String text = sentence(you, dest);
        Log.i(TAG, "nhờ Siri: \"" + text + "\"");
        new Thread(() -> {
            String err = null;
            byte[] pcm = null;
            try {
                String url = MinAiServer.speak(app, text);
                if (url == null) err = "không lấy được giọng đọc";
                else {
                    pcm = decode16kMono(url);
                    if (pcm == null || pcm.length < 3200) err = "giọng đọc lỗi";
                }
            } catch (Throwable e) {
                err = "giọng đọc lỗi";
                Log.w(TAG, "giải mã giọng đọc lỗi: " + e);
            }
            final String fe = err;
            final byte[] fp = pcm;
            MAIN.post(() -> {
                if (fe != null) { fail.accept(fe); return; }
                send(app, fp, ok, fail);
            });
        }, "CarHomeSiri").start();
    }

    private static void send(Context app, byte[] pcm, Runnable ok, java.util.function.Consumer<String> fail) {
        final boolean[] done = {false};
        final BroadcastReceiver[] rx = new BroadcastReceiver[1];
        final Runnable timeout = () -> {
            if (done[0]) return;
            done[0] = true;
            try { app.unregisterReceiver(rx[0]); } catch (RuntimeException ignored) { }
            fail.accept("app CarPlay không trả lời");
        };
        rx[0] = new BroadcastReceiver() {
            @Override public void onReceive(Context cx, Intent i) {
                if (done[0]) return;
                done[0] = true;
                MAIN.removeCallbacks(timeout);
                try { app.unregisterReceiver(this); } catch (RuntimeException ignored) { }
                boolean good = i.getBooleanExtra("ok", false);
                Log.i(TAG, "Siri: " + (good ? "đã nói" : "không được — " + i.getStringExtra("why")));
                if (good) ok.run(); else fail.accept(String.valueOf(i.getStringExtra("why")));
            }
        };
        app.registerReceiver(rx[0], new IntentFilter(ACTION_RESULT));
        MAIN.postDelayed(timeout, 15_000);
        try {
            app.startService(new Intent(ACTION_SAY).setComponent(new ComponentName(CP_PKG, CP_SVC)).putExtra("pcm", pcm));
        } catch (RuntimeException e) {
            MAIN.removeCallbacks(timeout);
            done[0] = true;
            try { app.unregisterReceiver(rx[0]); } catch (RuntimeException ignored) { }
            fail.accept("chưa cài app CarPlay bản mới");
        }
    }

    /** Giải mã tệp giọng đọc (mp3 / ogg / wav…) → PCM 16 kHz mono 16 bit (trộn kênh + nội suy tuyến tính). Tối đa 12 giây. */
    static byte[] decode16kMono(String src) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(src);
            int track = -1;
            MediaFormat f = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat tf = ex.getTrackFormat(i);
                String mime = tf.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; f = tf; break; }
            }
            if (track < 0) return null;
            ex.selectTrack(track);
            int rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
            ByteArrayOutputStream mono = new ByteArrayOutputStream();
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean inEnd = false;
            long maxSamples = (long) rate * 12;
            while (true) {
                if (!inEnd) {
                    int ii = codec.dequeueInputBuffer(10_000);
                    if (ii >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(ii);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                        else { codec.queueInputBuffer(ii, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int oi = codec.dequeueOutputBuffer(bi, 10_000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (oi >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    ob.position(bi.offset).limit(bi.offset + bi.size);
                    java.nio.ShortBuffer sb = ob.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                    int frames = sb.remaining() / Math.max(1, ch);
                    for (int k = 0; k < frames && mono.size() / 2 < maxSamples; k++) {
                        int sum = 0;
                        for (int c = 0; c < ch; c++) sum += sb.get(k * ch + c);
                        int v = sum / Math.max(1, ch);
                        mono.write(v & 0xFF);
                        mono.write((v >> 8) & 0xFF);
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            return resample(mono.toByteArray(), rate, 16000);
        } finally {
            if (codec != null) try { codec.stop(); codec.release(); } catch (RuntimeException ignored) { }
            ex.release();
        }
    }

    private static byte[] resample(byte[] in, int from, int to) {
        if (from == to) return in;
        ShortArr s = new ShortArr(in);
        int n = s.n, m = (int) ((long) n * to / from);
        byte[] out = new byte[m * 2];
        for (int i = 0; i < m; i++) {
            double p = (double) i * from / to;
            int a = (int) p;
            double t = p - a;
            int v = (int) Math.round(s.at(a) * (1 - t) + s.at(Math.min(n - 1, a + 1)) * t);
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    private static final class ShortArr {
        final byte[] b;
        final int n;
        ShortArr(byte[] b) { this.b = b; n = b.length / 2; }
        int at(int i) { return (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8)); }
    }
}
