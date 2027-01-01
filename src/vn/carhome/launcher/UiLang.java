package vn.carhome.launcher;

import android.content.Context;

/**
 * مدیریت زبان رابط کاربری (فارسی پیش‌فرض / انگلیسی).
 */
final class UiLang {
    private static final String PREF = "carhome";
    private static final String KEY = "ui_lang";

    private UiLang() {}

    static boolean isEnglish(Context c) {
        if (c == null) return false;
        return "en".equals(c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "fa"));
    }

    static void toggle(Context c) {
        if (c == null) return;
        String next = isEnglish(c) ? "fa" : "en";
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, next).apply();
    }

    static String pick(Context c, String fa, String en) {
        return isEnglish(c) ? en : fa;
    }
}
