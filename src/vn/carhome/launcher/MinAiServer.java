// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Gọi máy chủ MinAI (phiên "MinAI server" làm, hợp đồng API trong minai-server/PROMPT-may-chu-minai.md mục 5).
 *
 * POST {gốc}/voice  multipart: audio (WAV PCM 16-bit 16 kHz mono) + context (JSON)
 * POST {gốc}/text   JSON {text, context}
 * GET  {gốc}/health không cần mã → {"ok":true,"name":"minai-api"}
 * Mọi lệnh khác cần header "Authorization: Bearer <mã xe>". Mã xe do CHỦ XE tự nhập trong lưới Ứng dụng → "Máy chủ MinAI"
 * (lấy ở trang quản trị máy chủ); lưu trong bộ nhớ riêng của Car Home, không ghi ra nhật ký.
 * Chạy trên luồng phụ.
 */
final class MinAiServer {
    static final String DEFAULT_BASE = "http://82.115.8.167:8787/minai/v1"; // bản chia sẻ: không lộ máy chủ
    private static final String PREFS = "carhome", KEY_TOKEN = "minai_token", KEY_BASE = "minai_base";

    /** Kết quả máy chủ trả về (đã đọc từ JSON). */
    static final class Reply {
        boolean ok;
        String error = "", you = "", answer = "", ttsUrl;
        final List<Action> actions = new ArrayList<>();
        int httpCode;
        long date; // header Date của máy chủ (ms), đọc trước khi đóng kết nối
    }

    static final class Action {
        String type, op, app, query, confirm, at, text;
        int value = Integer.MIN_VALUE;
        /** play_youtube: phát SAU bài đang phát ("sau bài này / hết bài này mở bài A"), không mở ngay. */
        boolean afterCurrent;
        /** Nguyên khối JSON của hành động (navigate cần nhiều trường: name, polyline, distance_m…). */
        org.json.JSONObject raw;
    }

    private MinAiServer() {}

    // ---------- Giờ chuẩn ----------
    // Xe để múi giờ Asia/Shanghai (+8) và đồng hồ hệ thống có lúc bị lùi/tiến 1 giờ (thấy trên xe 2026-11-22: 23:12 → 22:13).
    // Mỗi câu trả lời của máy chủ có header Date (giờ chuẩn) → lưu độ lệch; MinAI dùng "giờ thật" = giờ xe + độ lệch.
    private static final String KEY_SKEW = "clock_skew_ms";
    static final java.util.TimeZone VN = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

    /** Giờ thật (ms) theo máy chủ; chưa gọi máy chủ lần nào thì dùng giờ xe. */
    static long realNow(Context c) { return System.currentTimeMillis() + prefs(c).getLong(KEY_SKEW, 0); }

    private static void noteServerTime(Context c, HttpURLConnection h, long sentAt) { noteServerTime(c, h.getDate(), sentAt); }

    private static void noteServerTime(Context c, long server, long sentAt) {
        if (server <= 0 || c == null) return;
        long mid = (sentAt + System.currentTimeMillis()) / 2;
        long skew = server - mid;
        if (Math.abs(skew) < 2000) skew = 0; // Date chỉ chính xác tới giây
        prefs(c).edit().putLong(KEY_SKEW, skew).apply();
        if (skew != 0) android.util.Log.i("CarHomeMinAiServer", "đồng hồ xe lệch " + skew / 1000 + " giây so với máy chủ");
    }

    /** Giờ thật theo giờ Việt Nam, dạng ISO có múi (+07:00) để gửi máy chủ. */
    static String isoNow(Context c) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US);
        f.setTimeZone(VN);
        return f.format(new java.util.Date(realNow(c)));
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static String token(Context c) { return prefs(c).getString(KEY_TOKEN, ""); }

    /** Mã xe 8 ký tự (A-Z, 2-9) từ 2026-11-22; mã dài cũ vẫn dùng được. */
    static boolean configured(Context c) { return true; }

    /** Chuẩn hoá mã chủ xe gõ: bỏ dấu cách / gạch ngang, viết hoa (máy chủ cũng tự làm vậy). Mã dài cũ giữ nguyên. */
    static String normalize(String t) {
        if (t == null) return "";
        String s = t.trim();
        if (s.length() > 16) return s; // mã dài kiểu base64url: phân biệt hoa thường
        return s.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.US);
    }

    static void saveToken(Context c, String t) { prefs(c).edit().putString(KEY_TOKEN, normalize(t)).apply(); }

    static String base(Context c) {
        String b = prefs(c).getString(KEY_BASE, "");
        return b.isEmpty() ? DEFAULT_BASE : b;
    }

    /** Chỉ để thử (máy ảo trỏ tới máy chủ giả lập trên Mac); rỗng = quay về gốc thật. */
    static void saveBase(Context c, String b) { prefs(c).edit().putString(KEY_BASE, b == null ? "" : b.trim()).apply(); }

    /** Kiểm tra mạng tới máy chủ (không cần mã). */
    static boolean health(Context c) {
        try {
            long t0 = System.currentTimeMillis();
            HttpURLConnection h = open(c, "/health", "GET", false);
            int code = h.getResponseCode();
            noteServerTime(c, h, t0);
            String body = read(code < 400 ? h.getInputStream() : h.getErrorStream());
            h.disconnect();
            return code == 200 && new JSONObject(body).optBoolean("ok");
        } catch (Exception e) {
            return false;
        }
    }

    static Reply text(Context c, String text, JSONObject context) throws IOException {
        HttpURLConnection h = open(c, "/text", "POST", true);
        h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try {
            JSONObject body = new JSONObject().put("text", text).put("context", context);
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
            h.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = h.getOutputStream()) { o.write(b); }
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
        long t0 = System.currentTimeMillis();
        Reply r = reply(h);
        noteServerTime(c, r.date, t0);
        return r;
    }

    /** Giọng đọc cho một câu (lời nhắc tới giờ): POST /speak {text} → tts_url; null nếu lỗi. */
    static String speak(Context c, String text) {
        try {
            HttpURLConnection h = open(c, "/speak", "POST", true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            String t = text.length() > 200 ? text.substring(0, 200) : text;
            byte[] b = new JSONObject().put("text", t).toString().getBytes(StandardCharsets.UTF_8);
            h.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = h.getOutputStream()) { o.write(b); }
            Reply r = reply(h);
            return r.ok ? r.ttsUrl : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** pcm: 16-bit mono 16 kHz (từ VoiceCapture). Máy chủ cắt bớt nếu dài hơn ~9,8 giây. */
    static Reply voice(Context c, byte[] pcm, JSONObject context) throws IOException {
        String boundary = "----MinAI" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream(pcm.length + 2048);
        String head1 = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"context\"\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n\r\n" + context + "\r\n";
        String head2 = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"minai.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n";
        body.write(head1.getBytes(StandardCharsets.UTF_8));
        body.write(head2.getBytes(StandardCharsets.UTF_8));
        body.write(wavHeader(pcm.length, VoiceCapture.RATE));
        body.write(pcm);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] b = body.toByteArray();
        HttpURLConnection h = open(c, "/voice", "POST", true);
        h.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        h.setFixedLengthStreamingMode(b.length);
        long t0 = System.currentTimeMillis();
        try (OutputStream o = h.getOutputStream()) { o.write(b); }
        Reply r = reply(h);
        noteServerTime(c, r.date, t0);
        return r;
    }

    private static HttpURLConnection open(Context c, String path, String method, boolean auth) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(base(c) + path).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(6000);
        h.setReadTimeout(15000);
        h.setRequestProperty("Accept", "application/json");
        if (auth) h.setRequestProperty("Authorization", "Bearer " + token(c));
        if ("POST".equals(method)) h.setDoOutput(true);
        return h;
    }

    private static Reply reply(HttpURLConnection h) throws IOException {
        Reply r = new Reply();
        try {
            r.httpCode = h.getResponseCode();
            r.date = h.getDate();
            String body = read(r.httpCode < 400 ? h.getInputStream() : h.getErrorStream());
            JSONObject j = body.isEmpty() ? new JSONObject() : new JSONObject(body);
            r.ok = j.optBoolean("ok") && r.httpCode == 200;
            r.error = j.optString("error", r.ok ? "" : "http_" + r.httpCode);
            r.you = j.optString("you", "");
            r.answer = j.optString("answer", "");
            String tts = j.optString("tts_url", "");
            r.ttsUrl = tts.startsWith("https://") || tts.startsWith("http://") ? tts : null;
            JSONArray a = j.optJSONArray("actions");
            for (int i = 0; a != null && i < a.length() && i < 6; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Action x = new Action();
                x.type = o.optString("type", "");
                x.op = o.optString("op", "");
                x.app = o.optString("app", "");
                x.query = o.optString("query", "");
                x.afterCurrent = o.optBoolean("after_current", false) || "after_current".equals(o.optString("when", ""));
                x.at = o.optString("at", "");
                x.text = o.optString("text", "");
                String cf = o.optString("confirm", "");
                x.confirm = cf.isEmpty() ? null : cf;
                if (o.has("value")) x.value = o.optInt("value", Integer.MIN_VALUE);
                x.raw = o;
                r.actions.add(x);
            }
        } catch (org.json.JSONException e) {
            r.ok = false;
            r.error = "bad_json";
        } finally {
            h.disconnect();
        }
        if (r.httpCode == 401) r.error = "unauthorized";
        return r;
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = in.read(buf)) > 0 && o.size() < 256 * 1024) o.write(buf, 0, n);
        } finally {
            in.close();
        }
        return o.toString("UTF-8");
    }

    /** Đầu file WAV 44 byte cho PCM 16-bit mono. */
    static byte[] wavHeader(int dataLen, int rate) {
        byte[] h = new byte[44];
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + dataLen).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        b.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(dataLen);
        return h;
    }

    /** Câu báo lỗi ngắn cho người dùng theo mã lỗi (khi máy chủ không kèm answer). */
    static String errorText(Reply r) {
        if (r != null && !r.answer.isEmpty()) return r.answer;
        String e = r == null ? "network" : r.error;
        switch (e) {
            case "unauthorized": return "Mã xe chưa đúng. Vào Ứng dụng → Máy chủ MinAI để nhập lại.";
            case "rate_limited": return "Hỏi nhanh quá hoặc nhập sai mã nhiều lần, chờ một lúc rồi thử lại nhé.";
            case "stt_failed": return "Tôi chưa nghe rõ, bạn nói lại nhé.";
            case "timeout": return "Máy chủ trả lời chậm quá, bạn thử lại nhé.";
            default: return "Chưa kết nối được máy chủ MinAI.";
        }
    }
}
