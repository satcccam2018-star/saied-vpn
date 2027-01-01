package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;

/**
 * Settings & clean OEM typography helper for BEIJING BAIC U5 Plus Cockpit.
 * Default UI language: English (clean OEM BEIJING style) with optional Persian switch.
 */
public final class Lang {
    public static final String PREFS = "u5plus_cockpit";
    public static final String KEY_EN = "lang_en";
    public static final String KEY_CAR_COLOR = "car_color";
    public static final String KEY_AUTO_WIN = "auto_close_window";
    public static final String KEY_SERVER_URL = "server_url";
    public static final String KEY_TOKEN = "server_token";
    public static final String DEFAULT_SERVER = "http://82.115.8.167:8787/minai/v1";

    private static Typeface sRegular;
    private static Typeface sBold;
    private static Typeface sDigital;

    private Lang() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEn(Context c) {
        return prefs(c).getBoolean(KEY_EN, true);
    }

    public static void toggleLang(Context c) {
        prefs(c).edit().putBoolean(KEY_EN, !isEn(c)).apply();
    }

    public static String t(Context c, String fa, String en) {
        return isEn(c) ? en : fa;
    }

    public static int carColor(Context c) {
        return prefs(c).getInt(KEY_CAR_COLOR, 0);
    }

    public static void setCarColor(Context c, int idx) {
        prefs(c).edit().putInt(KEY_CAR_COLOR, idx).apply();
    }

    public static boolean autoCloseWindow(Context c) {
        return prefs(c).getBoolean(KEY_AUTO_WIN, true);
    }

    public static void setAutoCloseWindow(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_AUTO_WIN, on).apply();
    }

    public static String serverUrl(Context c) {
        String u = prefs(c).getString(KEY_SERVER_URL, DEFAULT_SERVER);
        if (u == null || u.trim().isEmpty()) return DEFAULT_SERVER;
        return u.trim().replaceAll("/+$", "");
    }

    public static void setServerUrl(Context c, String u) {
        if (u == null || u.trim().isEmpty()) u = DEFAULT_SERVER;
        prefs(c).edit().putString(KEY_SERVER_URL, u.trim().replaceAll("/+$", "")).apply();
    }

    public static String token(Context c) {
        String t = prefs(c).getString(KEY_TOKEN, "");
        return t == null ? "" : t.trim();
    }

    public static Typeface fontRegular(Context c) {
        if (sRegular == null) {
            sRegular = Typeface.create("sans-serif-light", Typeface.NORMAL);
        }
        return sRegular;
    }

    public static Typeface fontBold(Context c) {
        if (sBold == null) {
            sBold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
        return sBold;
    }

    public static Typeface fontDigital(Context c) {
        if (sDigital == null) {
            sDigital = Typeface.create("sans-serif-medium", Typeface.BOLD);
        }
        return sDigital;
    }

    public static String num(Context c, int n) {
        return String.valueOf(n);
    }
}
