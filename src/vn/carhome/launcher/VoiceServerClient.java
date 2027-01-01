package vn.carhome.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * ارتباط مستقیم و تمیز با سرور صوتی ابونتو (http://82.115.8.167:8787/minai/v1)
 * پشتیبانی از:
 * - POST /voice (فایل WAV ۱۶ کیلوهرتز مونو + context)
 * - POST /text  (متن مستقیم برای رمز ۲۳۶۰ یا سوال از جیمی)
 * - GET  /health (تست اتصال زنده)
 * - پخش مستقیم فایل صوتی Leda TTS برگشتی از tts_url
 */
public final class VoiceServerClient {
    public static final class Action {
        public String type = "";
        public JSONObject raw = new JSONObject();
    }

    public static final class Reply {
        public boolean ok;
        public int httpCode;
        public String error = "";
        public String you = "";
        public String answer = "";
        public String ttsUrl = "";
        public final List<Action> actions = new ArrayList<>();
    }

    private static MediaPlayer sPlayer;

    private VoiceServerClient() {}

    public static String health(Context c) {
        HttpURLConnection h = null;
        try {
            URL u = new URL(Lang.serverUrl(c) + "/health");
            h = (HttpURLConnection) u.openConnection();
            h.setConnectTimeout(5000);
            h.setReadTimeout(5000);
            h.setRequestMethod("GET");
            int code = h.getResponseCode();
            String body = readStream(code < 400 ? h.getInputStream() : h.getErrorStream());
            return code == 200 ? "متصل (" + body.trim() + ")" : "خطای HTTP " + code;
        } catch (Throwable t) {
            return "عدم اتصال: " + t.getMessage();
        } finally {
            if (h != null) h.disconnect();
        }
    }

    public static Reply sendText(Context c, String text) {
        Reply rep = new Reply();
        HttpURLConnection h = null;
        try {
            URL u = new URL(Lang.serverUrl(c) + "/text");
            h = (HttpURLConnection) u.openConnection();
            h.setConnectTimeout(8000);
            h.setReadTimeout(25000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            applyAuth(c, h);

            JSONObject payload = new JSONObject();
            payload.put("text", text == null ? "" : text);
            payload.put("context", buildContext(c));
            byte[] outBytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = h.getOutputStream()) {
                os.write(outBytes);
            }
            rep.httpCode = h.getResponseCode();
            String body = readStream(rep.httpCode < 400 ? h.getInputStream() : h.getErrorStream());
            parseReply(rep, body);
        } catch (Throwable t) {
            rep.ok = false;
            rep.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (h != null) h.disconnect();
        }
        return rep;
    }

    public static Reply sendVoice(Context c, byte[] wavBytes) {
        Reply rep = new Reply();
        HttpURLConnection h = null;
        try {
            String boundary = "----U5PlusVoice" + System.currentTimeMillis();
            URL u = new URL(Lang.serverUrl(c) + "/voice");
            h = (HttpURLConnection) u.openConnection();
            h.setConnectTimeout(10000);
            h.setReadTimeout(35000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            applyAuth(c, h);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            String ctxJson = buildContext(c).toString();

            baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            baos.write("Content-Disposition: form-data; name=\"context\"\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            baos.write(ctxJson.getBytes(StandardCharsets.UTF_8));
            baos.write("\r\n".getBytes(StandardCharsets.UTF_8));

            baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            baos.write("Content-Disposition: form-data; name=\"audio\"; filename=\"car.wav\"\r\n".getBytes(StandardCharsets.UTF_8));
            baos.write("Content-Type: audio/wav\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            baos.write(wavBytes);
            baos.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            byte[] outBytes = baos.toByteArray();
            h.setFixedLengthStreamingMode(outBytes.length);
            try (OutputStream os = h.getOutputStream()) {
                os.write(outBytes);
            }
            rep.httpCode = h.getResponseCode();
            String body = readStream(rep.httpCode < 400 ? h.getInputStream() : h.getErrorStream());
            parseReply(rep, body);
        } catch (Throwable t) {
            rep.ok = false;
            rep.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (h != null) h.disconnect();
        }
        return rep;
    }

    public static void playTts(Context c, String ttsUrl, Runnable onDone) {
        if (ttsUrl == null || ttsUrl.trim().isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        new Thread(() -> {
            HttpURLConnection h = null;
            try {
                String fullUrl = ttsUrl.trim();
                if (fullUrl.startsWith("/")) {
                    String base = Lang.serverUrl(c);
                    int idx = base.indexOf("/minai");
                    String origin = idx > 0 ? base.substring(0, idx) : base;
                    fullUrl = origin + fullUrl;
                }
                URL u = new URL(fullUrl);
                h = (HttpURLConnection) u.openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(15000);
                applyAuth(c, h);
                if (h.getResponseCode() != 200) {
                    if (onDone != null) onDone.run();
                    return;
                }
                File tmp = new File(c.getCacheDir(), "leda_reply.mp3");
                try (InputStream is = h.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                }
                stopTts();
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                }
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                mp.setDataSource(tmp.getAbsolutePath());
                mp.setOnCompletionListener(p -> {
                    stopTts();
                    if (onDone != null) onDone.run();
                });
                mp.setOnErrorListener((p, w, e) -> {
                    stopTts();
                    if (onDone != null) onDone.run();
                    return true;
                });
                mp.prepare();
                sPlayer = mp;
                mp.start();
            } catch (Throwable t) {
                if (onDone != null) onDone.run();
            } finally {
                if (h != null) h.disconnect();
            }
        }, "U5TtsPlay").start();
    }

    public static void stopTts() {
        MediaPlayer mp = sPlayer;
        sPlayer = null;
        if (mp != null) {
            try { if (mp.isPlaying()) mp.stop(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
        }
    }

    private static void applyAuth(Context c, HttpURLConnection h) {
        String tok = Lang.token(c);
        if (!tok.isEmpty()) h.setRequestProperty("Authorization", "Bearer " + tok);
    }

    private static JSONObject buildContext(Context c) {
        JSONObject j = new JSONObject();
        try {
            String aid = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
            j.put("device_id", aid == null ? "u5plus" : aid);
            j.put("car", "BAIC U5 Plus");
            j.put("lang", Lang.isEn(c) ? "en" : "fa");
            j.put("speed_kmh", VehicleBridge.readSpeedKmh());
            j.put("gear", VehicleBridge.readGearLabel(c));
        } catch (Throwable ignored) {}
        return j;
    }

    private static void parseReply(Reply rep, String body) {
        try {
            JSONObject j = new JSONObject(body);
            rep.ok = j.optBoolean("ok", rep.httpCode == 200);
            rep.error = j.optString("error", "");
            rep.you = j.optString("you", "");
            rep.answer = j.optString("answer", "");
            rep.ttsUrl = j.optString("tts_url", "");
            JSONArray arr = j.optJSONArray("actions");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Action a = new Action();
                    a.type = o.optString("type", o.optString("action", ""));
                    a.raw = o;
                    rep.actions.add(a);
                }
            }
        } catch (Throwable t) {
            rep.ok = false;
            rep.error = "پاسخ نامعتبر از سرور (" + rep.httpCode + ")";
        }
    }

    private static String readStream(InputStream is) {
        if (is == null) return "";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }
}
