// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Nhắc việc của MinAI (2026-11-22): "15 phút nữa nhắc tôi mua sữa cho con".
 *
 * Máy chủ trả {"type":"remind","at":"…+07:00","text":"Mua sữa cho con"}. Lời nhắc lưu trong bộ nhớ riêng của Car Home
 * (SharedPreferences "carhome" → "reminders") nên còn sau khi Android khởi động lại; hẹn giờ bằng AlarmManager
 * (setExactAndAllowWhileIdle, không cần quyền trên Android 8.1). "at" là GIỜ THẬT (theo máy chủ); hẹn theo đồng hồ đếm từ
 * lúc bật máy (ELAPSED_REALTIME) = at − giờ thật hiện tại, nên đồng hồ xe nhảy 1 giờ (xe để múi +8, thấy 2026-11-22)
 * không làm lời nhắc trễ / sớm. Tới giờ → Receiver → BackGestureService.fireReminders().
 * Màn hình xe đang tắt thì để dành, nhắc ngay khi màn hình bật lại. Dịch vụ khởi động lại thì hẹn giờ lại tất cả.
 */
final class Reminders {
    static final class Item {
        long id, at;
        String text;
    }

    private static final String KEY = "reminders", TAG = "CarHomeRemind";
    static final long MAX_AHEAD_MS = 7L * 24 * 3600 * 1000;

    private Reminders() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE); }

    static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.id = o.getLong("id");
                it.at = o.getLong("at");
                it.text = o.getString("text");
                out.add(it);
            }
        } catch (Exception e) {
            Log.w(TAG, "đọc lời nhắc lỗi: " + e);
        }
        return out;
    }

    private static synchronized void save(Context c, List<Item> list) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : list) a.put(new JSONObject().put("id", it.id).put("at", it.at).put("text", it.text));
        } catch (Exception ignored) { }
        prefs(c).edit().putString(KEY, a.toString()).apply();
    }

    /** Thêm và hẹn giờ; trả về false nếu giờ không hợp lệ (đã qua hoặc quá 7 ngày). */
    static boolean add(Context c, long at, String text) {
        long now = MinAiServer.realNow(c);
        if (text == null || text.trim().isEmpty() || at < now + 30_000 || at > now + MAX_AHEAD_MS) return false;
        List<Item> list = all(c);
        Item it = new Item();
        it.id = now;
        it.at = at;
        it.text = text.trim();
        list.add(it);
        save(c, list);
        schedule(c, it);
        Log.i(TAG, "hẹn nhắc lúc " + hhmm(at) + " (sau " + (at - now) / 1000 + " giây): " + it.text);
        return true;
    }

    static void cancelAll(Context c) {
        for (Item it : all(c)) unschedule(c, it);
        save(c, new ArrayList<Item>());
    }

    /** Lấy ra (và xoá) các lời nhắc đã tới giờ. */
    static List<Item> takeDue(Context c) {
        long now = MinAiServer.realNow(c);
        List<Item> due = new ArrayList<>(), keep = new ArrayList<>();
        for (Item it : all(c)) (it.at <= now + 1000 ? due : keep).add(it);
        if (!due.isEmpty()) save(c, keep);
        return due;
    }

    /** Hẹn giờ lại mọi lời nhắc chưa tới (gọi khi dịch vụ khởi động). */
    static void rescheduleAll(Context c) {
        long now = MinAiServer.realNow(c);
        for (Item it : all(c)) if (it.at > now) schedule(c, it);
    }

    private static PendingIntent pi(Context c, Item it) {
        Intent in = new Intent(c, Receiver.class).setAction("vn.carhome.launcher.REMIND").putExtra("id", it.id);
        return PendingIntent.getBroadcast(c, (int) (it.id & 0x7fffffff), in, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void schedule(Context c, Item it) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long delay = Math.max(0, it.at - MinAiServer.realNow(c));
        if (am != null) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                android.os.SystemClock.elapsedRealtime() + delay, pi(c, it));
    }

    private static void unschedule(Context c, Item it) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pi(c, it));
    }

    /** Đọc giờ ISO 8601 có múi (2026-11-22T21:55:00+07:00); -1 nếu sai. */
    static long parseIso(String s) {
        if (s == null) return -1;
        for (String f : new String[]{"yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mmXXX"}) {
            try {
                java.text.SimpleDateFormat df = new java.text.SimpleDateFormat(f, java.util.Locale.US);
                df.setLenient(false);
                return df.parse(s).getTime();
            } catch (Exception ignored) { }
        }
        return -1;
    }

    /** Giờ:phút theo giờ Việt Nam (xe để múi +8). */
    static String hhmm(long at) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
        f.setTimeZone(MinAiServer.VN);
        return f.format(new java.util.Date(at));
    }

    /** Tới giờ: báo dịch vụ; dịch vụ chưa chạy thì lời nhắc vẫn nằm trong danh sách, sẽ nhắc khi dịch vụ lên. */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            BackGestureService s = BackGestureService.instance();
            if (s != null) s.fireReminders();
        }
    }
}
