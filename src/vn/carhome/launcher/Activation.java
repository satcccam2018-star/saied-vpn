// © 2026 legiatien97 + AI — Car Home. GNU GPL-3.0.
package vn.carhome.launcher;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.nio.charset.StandardCharsets;
final class Activation {
    static final int NONE = 0, OK = 1, DENIED = 2;
    private static final String K_STATE = "act_state", K_LAST = "act_last_ok", K_ERR = "act_error", K_SINCE = "act_since", K_UNSUP = "act_unsupported", K_TRIED = "act_last_try", K_LEGACY = "act_legacy";
    static String base(Context c) { return MinAiServer.base(c); }
    interface Done { void done(boolean allowed, String message); }
    private Activation() {}
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }
    static int state(Context c) { return OK; }
    static String device(Context c) {
        try {
            String id = android.provider.Settings.Secure.getString(c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(("carhome:" + id).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) { return "unknown"; }
    }
    static boolean allowed(Context c) { return true; }
    static String describe(Context c) { return "OK"; }
    static String errorText(String e) { return "OK"; }
    static boolean due(Context c) { return false; }
    static void checkAsync(Context ctx, Done done) {
        if (done == null) return;
        new Handler(Looper.getMainLooper()).post(() -> done.done(true, "OK"));
    }
    static synchronized String check(Context c) { return "OK"; }
    static void reset(Context c) { p(c).edit().remove(K_STATE).remove(K_LAST).remove(K_ERR).remove(K_SINCE).remove(K_UNSUP).remove(K_TRIED).remove(K_LEGACY).apply(); }
}
