// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
// Modified under GNU GPL-3.0: server-side 8-digit activation lock disabled so the launcher runs without a server code.
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.nio.charset.StandardCharsets;

/**
 * Activation stub (GPL-3.0 modification): keeps the exact public API expected by MainActivity,
 * ActivationActivity, AppListActivity, and BackGestureService, while disabling the remote
 * activation lock and periodic server checks.
 */
final class Activation {
    static final int NONE = 0, OK = 1, DENIED = 2;
    private static final String K_STATE = "act_state", K_LAST = "act_last_ok", K_ERR = "act_error", K_SINCE = "act_since",
            K_UNSUP = "act_unsupported", K_TRIED = "act_last_try", K_LEGACY = "act_legacy";
    private static final String ACT_BASE = "";

    static String base(Context c) {
        String b = MinAiServer.base(c);
        return b == null || b.isEmpty() ? ACT_BASE : b;
    }

    interface Done { void done(boolean allowed, String message); }

    private Activation() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    static int state(Context c) { return OK; }

    /** Dấu riêng của xe (SHA-256 của ANDROID_ID, 32 ký tự hex đầu). */
    static String device(Context c) {
        try {
            String id = android.provider.Settings.Secure.getString(c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(("carhome:" + id).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) { return "unknown"; }
    }

    /** Luôn cho phép màn hình chính Car Home chạy (đã tắt kiểm tra mã xe). */
    static boolean allowed(Context c) { return true; }

    static String describe(Context c) {
        return "Đã bỏ khoá kích hoạt (không cần mã 8 ký tự).";
    }

    static String errorText(String e) {
        return describe(null);
    }

    /** Không cần hỏi lại máy chủ định kỳ. */
    static boolean due(Context c) { return false; }

    static void checkAsync(Context ctx, Done done) {
        if (done == null) return;
        final String msg = describe(ctx);
        new Handler(Looper.getMainLooper()).post(() -> done.done(true, msg));
    }

    static synchronized String check(Context c) {
        return describe(c);
    }

    static void reset(Context c) {
        p(c).edit().remove(K_STATE).remove(K_LAST).remove(K_ERR).remove(K_SINCE).remove(K_UNSUP).remove(K_TRIED).remove(K_LEGACY).apply();
    }
}
