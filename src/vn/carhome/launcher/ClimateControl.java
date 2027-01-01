// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Chỉnh nhiệt độ và mức gió bằng cách BẤM HỘ nút ▲▼ trong app Điều hoà của hãng (com.qinggan.app.vehicle), qua dịch
 * vụ Trợ năng, giống ngón tay bấm. Car Home không tự gửi lệnh nào xuống xe: app của hãng tự kiểm tra giới hạn và
 * tự gửi. Giá trị hiện tại đọc bằng CarInfo (chỉ đọc).
 *
 * Chỉ bấm 4 nút: air_temper_up/down, air_wind_up/down. Không bao giờ bấm OFF, A/C, AUTO, sấy kính, hướng gió.
 * Đã thử trên xe 2026-11-22 (đang nổ máy): 25 → 23 °C bằng 2 lần ▼, đọc lại đúng.
 * App Điều hoà bỏ qua lần bấm cách nhau dưới 200 ms, nên mỗi lần bấm cách 400 ms.
 */
final class ClimateControl {
    interface Result { void done(boolean ok, String message); }

    static final int MIN_TEMP = 17, MAX_TEMP = 31, MIN_WIND = 1, MAX_WIND = 8;
    private static final String PKG = "com.qinggan.app.vehicle";
    private static final String TEMP_UP = PKG + ":id/air_temper_up", TEMP_DOWN = PKG + ":id/air_temper_down";
    private static final String WIND_UP = PKG + ":id/air_wind_up", WIND_DOWN = PKG + ":id/air_wind_down";
    /** Nút lấy gió trong / ngoài của app Điều hoà (bật qua lại; tìm trong tài nguyên app của hãng 2026-11-23). */
    private static final String LOOP = PKG + ":id/air_loop_btn";
    private static final long STEP_MS = 400, OPEN_TIMEOUT_MS = 4000;
    private static final String TAG = "CarHomeClimate";

    private final AccessibilityService svc;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean busy;

    ClimateControl(AccessibilityService s) { svc = s; }

    /** Đặt nhiệt độ (17–31 °C). Điều hoà phải đang bật. */
    void setTemperature(int target, Result cb) {
        target = Math.max(MIN_TEMP, Math.min(MAX_TEMP, target));
        if (AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_TEMP, target)) {
            cb.done(true, "دمای کولر روی " + target + " درجه تنظیم شد.");
            return;
        }
        run(true, target, cb);
    }

    /** Đặt mức gió (1–8). */
    void setWind(int target, Result cb) {
        target = Math.max(MIN_WIND, Math.min(MAX_WIND, target));
        if (AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_WIND, target)) {
            cb.done(true, "سرعت باد روی سطح " + target + " تنظیم شد.");
            return;
        }
        run(false, target, cb);
    }

    /**
     * Lấy gió trong (inner = true) / gió ngoài. Đọc trạng thái hiện tại trước; đúng rồi thì thôi, chưa thì bấm nút lấy gió
     * trong app Điều hoà (tối đa 3 lần — nút có thể đi qua cả chế độ tự động), mỗi lần đọc lại để kiểm.
     */
    void setCirculation(final boolean inner, final Result cb) {
        if (AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_LOOP, inner ? 2 : 1)) {
            cb.done(true, inner ? "گردش هوا روی حالت داخلی تنظیم شد." : "گردش هوا روی هوای بیرون تنظیم شد.");
            return;
        }
        if (busy) { cb.done(false, "در حال تنظیم کولر هستم، لحظه‌ای صبر کن."); return; }
        final int want = inner ? CarInfo.CIRC_INNER : CarInfo.CIRC_OUTER;
        final String name = inner ? "هوای داخلی" : "هوای بیرون";
        CarInfo.Air air = CarInfo.air();
        if (air == null) { cb.done(false, "وضعیت کولر خودرو خوانده نشد."); return; }
        if (air.circulation == want) { cb.done(true, "کولر از قبل روی " + name + " تنظیم است."); return; }
        busy = true;
        if (!MainActivity.launchFirst(svc, new String[]{PKG})) { finish(false, "صفحه کولر باز نشد.", cb); return; }
        waitForButtons(SystemClock_now(), new Runnable() {
            @Override public void run() { loopPress(want, name, 3, cb); }
        }, cb);
    }

    private void loopPress(final int want, final String name, final int left, final Result cb) {
        if (find(LOOP) == null) { finish(false, "دکمه گردش هوا در صفحه کولر پیدا نشد.", cb); return; }
        click(LOOP);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                CarInfo.Air b = CarInfo.air();
                int now = b == null ? -1 : b.circulation;
                Log.i(TAG, "lấy gió: " + now + " (muốn " + want + ")");
                if (now == want) finish(true, "گردش هوا تغییر کرد به " + name + ".", cb);
                else if (left > 1) loopPress(want, name, left - 1, cb);
                else finish(false, "تغییر گردش هوا انجام نشد: " + name + ".", cb);
            }
        }, 900);
    }

    private void run(final boolean temp, final int target, final Result cb) {
        if (busy) { cb.done(false, "در حال تنظیم کولر هستم، لحظه‌ای صبر کنید."); return; }
        Boolean acc = CarInfo.accOn();
        if (acc != null && !acc) { cb.done(false, "خودرو روشن نیست؛ ابتدا سوئیچ یا موتور را روشن کنید."); return; }
        CarInfo.Air air = CarInfo.air();
        if (air == null) { cb.done(false, "وضعیت کولر خودرو خوانده نشد."); return; }
        busy = true;
        if (!MainActivity.launchFirst(svc, new String[]{PKG})) { finish(false, "صفحه کولر باز نشد.", cb); return; }
        waitForButtons(SystemClock_now(), new Runnable() {
            @Override public void run() {
                CarInfo.Air a = CarInfo.air();
                if (a == null) { finish(false, "وضعیت کولر خوانده نشد.", cb); return; }
                if (!a.power) {
                    // Thử trên xe 2026-11-22: khi điều hoà tắt (hoặc mới bật màn hình, chưa nổ máy), app của hãng khoá
                    // các nút ▲▼, nên không bật được bằng ▲ gió. Chưa thử nút AUTO, nên chỉ báo cho người dùng.
                    finish(false, "کولر خاموش است؛ ابتدا کولر را روشن کنید.", cb);
                    return;
                }
                steps(temp, target, a, cb);
            }
        }, cb);
    }

    private void steps(final boolean temp, final int target, CarInfo.Air a, final Result cb) {
        int cur = temp ? Math.round(a.temperature) : a.windSpeed;
        if (temp && (cur < 16 || cur > 32)) { finish(false, "دمای خوانده‌شده نامعتبر است (" + cur + ").", cb); return; }
        final int n = Math.abs(target - cur);
        final String id = temp ? (target > cur ? TEMP_UP : TEMP_DOWN) : (target > cur ? WIND_UP : WIND_DOWN);
        Log.i(TAG, (temp ? "nhiệt độ " : "gió ") + cur + " → " + target + " (" + n + " lần bấm)");
        if (n > 16) { finish(false, "اختلاف دما بیش از حد مجاز است.", cb); return; }
        pressN(id, n, new Runnable() {
            @Override public void run() {
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        CarInfo.Air b = CarInfo.air();
                        int now = b == null ? -1 : temp ? Math.round(b.temperature) : b.windSpeed;
                        if (now == target) finish(true, temp ? "باشه، دما روی " + target + " درجه تنظیم شد." : "سرعت باد روی سطح " + target + ".", cb);
                        else finish(false, "وضعیت فعلی کولر روی " + (temp ? now + " درجه" : "سطح باد " + now) + " است (هدف: " + target + ".", cb);
                    }
                }, 800);
            }
        });
    }

    private void pressN(final String id, final int n, final Runnable after) {
        if (n <= 0) { after.run(); return; }
        click(id);
        h.postDelayed(new Runnable() { @Override public void run() { pressN(id, n - 1, after); } }, STEP_MS);
    }

    private void finish(boolean ok, String msg, Result cb) {
        busy = false;
        Log.i(TAG, msg);
        cb.done(ok, msg);
    }

    private static long SystemClock_now() { return android.os.SystemClock.uptimeMillis(); }

    /** Chờ app Điều hoà hiện ra (tìm thấy nút ▲ nhiệt độ). */
    private void waitForButtons(final long start, final Runnable ready, final Result cb) {
        if (find(TEMP_UP) != null) { h.postDelayed(ready, 300); return; }
        if (android.os.SystemClock.uptimeMillis() - start > OPEN_TIMEOUT_MS) {
            finish(false, "دکمه‌های تنظیم کولر نمایش داده نشدند.", cb);
            return;
        }
        h.postDelayed(new Runnable() { @Override public void run() { waitForButtons(start, ready, cb); } }, 200);
    }

    private boolean click(String id) {
        AccessibilityNodeInfo n = find(id);
        if (n == null) return false;
        boolean ok = n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        n.recycle();
        return ok;
    }

    /** Tìm nút theo mã trong cửa sổ của app Điều hoà (bỏ qua lớp phủ MinAI). */
    private AccessibilityNodeInfo find(String id) {
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                if (!PKG.contentEquals(String.valueOf(root.getPackageName()))) { root.recycle(); continue; }
                List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(id);
                root.recycle();
                for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser() && n.isEnabled()) return n;
            }
        } catch (RuntimeException ignored) { }
        return null;
    }
}
