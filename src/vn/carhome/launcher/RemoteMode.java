// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Chế độ "điều khiển SmartTube" bằng phím vô lăng, như remote TV (2026-11-23, chủ xe yêu cầu: vuốt chạm màn hình khi lái
 * làm mất tập trung).
 *
 * Bật: bấm nút TỪ CHỐI CUỘC GỌI 3 lần liên tiếp (ngoài cuộc gọi nút này không làm gì). Ngoài chế độ nút OK giữa vô
 * lăng vẫn bật/tắt tiếng; TRONG chế độ OK = CHỌN, không tắt tiếng (chủ xe chốt). Chỉ bật khi SmartTube ở trước màn hình. Tự tắt sau 10 giây không bấm hoặc khi
 * rời SmartTube.
 *
 * Trong chế độ (Car Home giữ phím, hãng không nhận): Tăng âm = LÊN, Giảm âm = XUỐNG, Next = PHẢI, Lùi bài = TRÁI,
 * OK = CHỌN, Từ chối cuộc gọi = QUAY LẠI. Nút giọng nói vẫn là MinAI. Phím mũi tên gửi vào SmartTube bằng
 * InputManager.injectInputEvent (quyền INJECT_EVENTS, có vì Car Home ký khoá hệ thống của xe). Không đụng /system.
 *
 * Mã phím của dịch vụ phím hãng (QGKeyEvent): VOLUME_DOWN 1, VOLUME_UP 2, NEXT 3, PREV 4, MUTE 5, ENTER 48,
 * HANGUP 176, OPERATE_OK 256. Nút OK / từ chối thật trên vô lăng gửi mã nào CHƯA đọc được trên xe → nhận cả các mã
 * có thể; đọc nhật ký CarHomeVoiceKey khi nối xe để chốt.
 */
final class RemoteMode {
    private static final String TAG = "CarHomeRemote";
    static final int K_VOL_DOWN = 1, K_VOL_UP = 2, K_NEXT = 3, K_PREV = 4, K_MUTE = 5, K_ENTER = 48, K_HANGUP = 176,
            K_OK = 256;
    private static final long TRIPLE_MS = 1500, IDLE_MS = 10_000;

    /** Đọc từ luồng binder của dịch vụ phím (quyết định giữ phím) → volatile. */
    private static volatile boolean active;
    /** Đang điều khiển gì: SmartTube (remote TV) hay bản đồ trong Car Home (chỉ phóng to / thu nhỏ). */
    private static volatile boolean mapTarget;
    /**
     * Ô YouTube của Car Home (2026-11-26, chủ xe yêu cầu): khi ô đang ở nấc VỪA / TOÀN MÀN HÌNH trên màn hình chính
     * (MainActivity đặt ytEligible), bấm nút TỪ CHỐI CUỘC GỌI 3 lần liên tiếp = vào menu điều khiển bằng viên bi (cột nút
     * dọc, khung xanh). 2026-11-28 (chủ xe đổi): TRƯỚC ĐÓ là đẩy bi sang trái — dễ vào nhầm khi đang xem; nay đẩy bi trái
     * NGOÀI chế độ trả về hãng (lùi bài như cũ). Trong chế độ: lăn bi = lên / xuống, trái / phải = cột nút / danh sách,
     * OK = bấm, Từ chối = thoát. 10 giây không bấm: thoát (bi lại chỉnh âm).
     * Không phụ thuộc công tắc "Vô lăng điều khiển SmartTube" (tubeEnabled chỉ cho SmartTube / bản đồ).
     */
    static volatile boolean ytEligible;
    private static volatile boolean ytTarget;
    /**
     * CarPlay (2026-11-26, chủ xe yêu cầu): CarPlay đang chiếu trên màn hình chính ở nấc VỪA / TOÀN MÀN HÌNH (MainActivity
     * đặt cpEligible) → bấm nút TỪ CHỐI CUỘC GỌI 3 lần liên tiếp = vào chế độ "núm xoay" của CarPlay (như núm trên xe có
     * CarPlay thật). 2026-11-28 (chủ xe đổi, cùng lúc với ô YouTube): TRƯỚC ĐÓ là đẩy bi sang trái. Trong chế độ: lăn bi =
     * xoay núm (chọn mục trước / sau), OK = nhấn núm, đẩy trái = quay lại, đẩy phải = thu phóng bản đồ,
     * Từ chối = thoát. 10 giây không bấm: thoát (bi lại chỉnh âm, đẩy trái lại là lùi bài).
     */
    static volatile boolean cpEligible;
    private static volatile boolean cpTarget;
    /** Đang ở chế độ con "thu phóng bản đồ" của CarPlay (lăn bi = phóng to / thu nhỏ). */
    private static volatile boolean cpZoom;
    /**
     * Chọn trong DANH SÁCH (2026-11-26, chủ xe yêu cầu): MinAI hiện danh sách kết quả tìm (Zing / ô YouTube / SmartTube) thì
     * TỰ BẬT chế độ viên bi; bấm bi (chọn xong bài) / 10 giây không bấm / chạm hay vuốt màn hình / Từ chối = TẮT.
     */
    private static volatile boolean listPick;
    /** Màn hình Zing (vn.carhome.zing) đang hiện danh sách: phím chuyển qua ZingLink. */
    private static volatile boolean zingTarget;
    static final int LIST_ZING = 1, LIST_YT = 2, LIST_TUBE = 3;
    private static RemoteMode inst;

    /**
     * App phim kiểu TV (2026-11-26, chủ xe yêu cầu: Cho Phim TV bản mod). Khi app này ở trước màn hình: nghiêng bi TRÁI = vào
     * chế độ remote TV (không cần công tắc REMOTE); trong chế độ: lăn = lên / xuống, nghiêng = trái / phải, bấm bi = chọn,
     * Từ chối = quay lại; 10 giây không bấm thì thoát (bi lại như cũ).
     */
    static final String PHIM_PKG = "com.chophim.tv";
    private static volatile boolean phimFront;

    /** Công tắc Features.REMOTE: bật 3 lần Từ chối cho SmartTube / bản đồ. */
    volatile boolean tubeEnabled;

    /** Chỉ để thử trên máy ảo (không có SmartTube): chế độ dùng với app bất kỳ. */
    static volatile boolean testAnyApp;

    private final BackGestureService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final long[] hangTimes = new long[3];
    private int hangN;
    private TextView pill;
    private long activeSince;

    RemoteMode(BackGestureService s) { service = s; inst = this; }

    /** Hiện danh sách xong: bật chế độ chọn bằng viên bi cho đúng nơi (LIST_ZING / LIST_YT / LIST_TUBE). */
    void startList(int where) {
        if (active) setActive(false);
        zingTarget = where == LIST_ZING;
        ytTarget = where == LIST_YT;
        cpTarget = false;
        mapTarget = false;
        listPick = true;
        setActive(true);
    }

    /** Chủ xe chạm / vuốt màn hình (ô YouTube, màn hình Zing): đang chọn danh sách thì tắt chế độ. */
    static void userTouched() {
        final RemoteMode r = inst;
        if (r == null || !active || !listPick) return;
        r.main.post(() -> r.setActive(false));
    }

    static boolean isActive() { return active; }

    /** Phím này có bị Car Home giữ lại không (gọi từ luồng binder, cho MỌI hành động xuống / ngắn / lên). */
    static boolean consumes(int code) {
        if (CallWatchdog.inCall) return false; // có cuộc gọi: mọi phím về hãng (Từ chối = gác máy, lăn bi = âm cuộc gọi)
        // App phim: đẩy trái = vào chế độ. Ô YouTube / CarPlay to KHÔNG giữ phím trái nữa (28/11): vào bằng 3 lần Từ chối
        // (nút Từ chối ngoài cuộc gọi hãng không dùng nên không cần giữ).
        if (!active) return phimFront && !ytEligible && !cpEligible && code == K_PREV;
        if (ytTarget || cpTarget || zingTarget) return code == K_VOL_UP || code == K_VOL_DOWN || code == K_NEXT || code == K_PREV || code == K_HANGUP || isOk(code);
        if (mapTarget) return code == K_VOL_UP || code == K_VOL_DOWN || code == K_HANGUP;
        return code == K_VOL_UP || code == K_VOL_DOWN || code == K_NEXT || code == K_PREV || code == K_HANGUP || isOk(code);
    }

    /** Một lần bấm đã bỏ trùng (luồng chính). Trả true nếu chế độ này đã dùng phím (không làm việc khác với nó). */
    boolean onPress(int code) {
        if (CallWatchdog.inCall) { if (active) setActive(false); return false; }
        if (!active && phimFront && !ytEligible && !cpEligible && code == K_PREV) { // app phim kiểu TV: vào chế độ remote
            ytTarget = false;
            cpTarget = false;
            mapTarget = false;
            zingTarget = false;
            setActive(true);
            return true;
        }
        // Ô YouTube to / CarPlay to: 3 lần Từ chối liên tiếp = vào chế độ viên bi (28/11, thay cho đẩy bi trái).
        // Ô YouTube được ưu tiên (MainActivity không đặt cpEligible khi ytEligible).
        if (!active && (ytEligible || cpEligible) && code == K_HANGUP) {
            if (!count(hangTimes, ++hangN)) return false;
            hangN = 0;
            boolean yt = ytEligible;
            ytTarget = yt;
            cpTarget = !yt;
            cpZoom = false;
            mapTarget = false;
            zingTarget = false;
            setActive(true);
            if (yt) YtPanel.key(KeyEvent.KEYCODE_DPAD_LEFT); // menu nhanh của ô YouTube
            return true;
        }
        if (active && zingTarget) { // màn hình Zing: lăn = chọn bài, nghiêng = đổi thẻ, bấm = phát rồi thoát
            // 2026-11-27: Zing không còn ở trước màn hình (đã vuốt về Car Home / màn hình Zing không lên) thì tắt chế độ,
            // không chọn / phát bài trong danh sách không nhìn thấy. 3 giây đầu chưa xét (Zing có thể đang mở chậm).
            if (android.os.SystemClock.uptimeMillis() - activeSince > 3000 && !ZingLink.PKG.equals(service.currentAppPackage())) {
                setActive(false);
                return false;
            }
            int k;
            switch (code) {
                case K_VOL_UP: k = ZingLink.KEY_UP; break;
                case K_VOL_DOWN: k = ZingLink.KEY_DOWN; break;
                case K_PREV: k = ZingLink.KEY_LEFT; break;
                case K_NEXT: k = ZingLink.KEY_RIGHT; break;
                case K_HANGUP: setActive(false); return true;
                default: k = isOk(code) ? ZingLink.KEY_OK : 0;
            }
            if (k == 0) return false;
            ZingLink.command(service, k);
            if (k == ZingLink.KEY_OK) { Log.i(TAG, "Zing: đã chọn bài → tắt chế độ"); zingTarget = false; setActive(false); return true; }
            touch();
            return true;
        }
        if (active && cpTarget) {
            if (!cpEligible) { setActive(false); return false; }
            // Thu phóng bản đồ CarPlay (26/11, chủ xe yêu cầu): nghiêng PHẢI = vào / ra chế độ thu phóng; trong đó lăn lên =
            // phóng to, lăn xuống = thu nhỏ (giả thao tác 2 ngón ở giữa khung). "Màn hình chính CarPlay" chuyển sang nói với MinAI.
            if (code == K_NEXT) {
                cpZoom = !cpZoom;
                Log.i(TAG, "CarPlay: " + (cpZoom ? "vào" : "ra") + " chế độ thu phóng bản đồ");
                refreshPill();
                touch();
                return true;
            }
            if (cpZoom && (code == K_VOL_UP || code == K_VOL_DOWN)) {
                MainActivity.carPlayZoom(code == K_VOL_UP ? 1 : -1);
                touch();
                return true;
            }
            int cmd;
            switch (code) {
                case K_VOL_UP: cmd = MainActivity.CP_LEFT; break;    // lăn lên: mục trước
                case K_VOL_DOWN: cmd = MainActivity.CP_RIGHT; break; // lăn xuống: mục sau
                case K_PREV: cmd = MainActivity.CP_BACK; break;
                case K_HANGUP:
                    // vừa vào bằng 3 lần Từ chối mà tay bấm dư lần thứ 4: bỏ qua, không thoát ngay
                    if (android.os.SystemClock.uptimeMillis() - activeSince < 800) { touch(); return true; }
                    setActive(false);
                    return true;
                default: cmd = isOk(code) ? MainActivity.CP_SELECT_DOWN : 0;
            }
            if (cmd == 0) return false;
            MainActivity.carPlayKey(cmd);
            if (cmd == MainActivity.CP_SELECT_DOWN) main.postDelayed(() -> MainActivity.carPlayKey(MainActivity.CP_SELECT_UP), 90);
            Log.i(TAG, "CarPlay núm: phím " + code + " → lệnh " + cmd);
            touch();
            return true;
        }
        if (active && ytTarget) {
            if (!ytEligible) MainActivity.refreshRemote();
            if (!ytEligible) { Log.i(TAG, "ô YouTube không còn to / không hiện: thoát"); setActive(false); return false; }
            int dpad = map(code);
            if (dpad == 0) return false;
            if (dpad == KeyEvent.KEYCODE_BACK) { // Từ chối: thôi chọn (setActive gửi BACK)
                // vừa vào bằng 3 lần Từ chối mà tay bấm dư lần thứ 4: bỏ qua, không thoát ngay
                if (!listPick && android.os.SystemClock.uptimeMillis() - activeSince < 800) { touch(); return true; }
                setActive(false);
                return true;
            }
            YtPanel.key(dpad);
            if (listPick && dpad == KeyEvent.KEYCODE_DPAD_CENTER) { main.postDelayed(() -> setActive(false), 400); return true; } // chọn xong video
            touch();
            return true;
        }
        if (active && mapTarget) { // bản đồ: lăn bi lên = phóng to, xuống = thu nhỏ; từ chối = về vị trí xe và thoát
            if (!onMap()) { setActive(false); return false; }
            if (code == K_VOL_UP) MapPanel.zoom(1);
            else if (code == K_VOL_DOWN) MapPanel.zoom(-1);
            else if (code == K_HANGUP) { MapPanel.recenter(); setActive(false); return true; }
            else return false;
            touch();
            return true;
        }
        if (active) {
            int dpad = map(code);
            if (dpad == 0) return false;
            if (!onTube()) { setActive(false); return false; }
            inject(dpad);
            if (listPick && dpad == KeyEvent.KEYCODE_DPAD_CENTER) { main.postDelayed(() -> setActive(false), 400); return true; } // chọn xong video
            touch();
            return true;
        }
        if (tubeEnabled && code == K_HANGUP && count(hangTimes, ++hangN)) {
            boolean tube = onTube(), mp = !tube && onMap();
            if (tube || mp) {
                hangN = 0;
                mapTarget = mp;
                setActive(true);
                return true;
            }
        }
        return false;
    }

    /** Màn hình chính Car Home đang hiện và đang bật bản đồ. */
    private boolean onMap() { return !BuildConfig.LITE && MapPanel.active() && service.getPackageName().equals(service.currentAppPackage()); }

    private boolean onTube() {
        String fg = service.currentAppPackage();
        return testAnyApp || SmartTubeRescue.PKG.equals(fg) || PHIM_PKG.equals(fg);
    }

    /** Nút OK giữa vô lăng (đang bật/tắt tiếng): chưa đọc mã thật trên xe → nhận các mã có thể. */
    private static boolean isOk(int c) { return c == K_MUTE || c == K_ENTER || c == K_OK; }

    private static boolean count(long[] t, int n) {
        long now = SystemClock.uptimeMillis();
        t[(n - 1) % 3] = now;
        if (n < 3) return false;
        long first = t[n % 3]; // lần cũ nhất trong 3 lần gần nhất
        return now - first <= TRIPLE_MS;
    }

    private static int map(int code) {
        switch (code) {
            case K_VOL_UP: return KeyEvent.KEYCODE_DPAD_UP;
            case K_VOL_DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case K_NEXT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case K_PREV: return KeyEvent.KEYCODE_DPAD_LEFT;
            case K_HANGUP: return KeyEvent.KEYCODE_BACK;
            default: return isOk(code) ? KeyEvent.KEYCODE_DPAD_CENTER : 0;
        }
    }

    /** Rời SmartTube (cửa sổ đổi) thì tắt chế độ. */
    void onWindowsChanged() {
        phimFront = PHIM_PKG.equals(service.currentAppPackage());
        if (active && ytTarget && !ytEligible) MainActivity.refreshRemote();
        if (active && !(zingTarget ? ZingLink.PKG.equals(service.currentAppPackage()) : cpTarget ? cpEligible
                : ytTarget ? ytEligible : mapTarget ? onMap() : onTube())) setActive(false);
    }

    void setActive(boolean on) {
        if (active == on) return;
        active = on;
        if (on) activeSince = android.os.SystemClock.uptimeMillis();
        if (!on && ytTarget) { ytTarget = false; YtPanel.key(KeyEvent.KEYCODE_BACK); } // ô YouTube: bỏ khung xanh
        if (!on && zingTarget) { zingTarget = false; ZingLink.command(service, ZingLink.KEY_OFF); } // màn hình Zing: bỏ khung
        if (!on) listPick = false;
        Log.i(TAG, on ? "BẬT điều khiển bằng phím vô lăng" + (zingTarget ? " (Zing)" : ytTarget ? " (YouTube)" : cpTarget ? " (CarPlay)" : "")
                + (listPick ? " — chọn trong danh sách" : "") : "TẮT điều khiển bằng phím vô lăng");
        if (on) { showPill(); touch(); } else { cpTarget = false; cpZoom = false; main.removeCallbacks(idle); hidePill(); }
    }

    private void touch() {
        main.removeCallbacks(idle);
        main.postDelayed(idle, IDLE_MS);
    }

    private final Runnable idle = new Runnable() { @Override public void run() { setActive(false); } };

    /** Gửi một phím (xuống + lên) vào app đang ở trước màn hình. */
    static void inject(final int keyCode) {
        new Thread(new Runnable() {
            @Override public void run() {
                long t = SystemClock.uptimeMillis();
                send(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                        KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_DPAD));
                send(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0, 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_DPAD));
            }
        }, "CarHomeRemote").start();
    }

    private static void send(KeyEvent e) {
        try {
            Class<?> im = Class.forName("android.hardware.input.InputManager");
            Object inst = im.getMethod("getInstance").invoke(null);
            im.getMethod("injectInputEvent", android.view.InputEvent.class, int.class).invoke(inst, e, 0);
        } catch (Exception ex) {
            Log.w(TAG, "không gửi được phím: " + ex);
        }
    }

    private void showPill() {
        if (pill != null) return;
        float d = service.getResources().getDisplayMetrics().density;
        TextView v = new TextView(service);
        v.setTypeface(Theme.regular());
        v.setText(zingTarget ? "Zing MP3   lăn bi: chọn bài · ◀ ▶ đổi thẻ · OK: phát · Từ chối: thoát"
                : cpTarget && cpZoom ? "Bản đồ CarPlay   lăn lên: phóng to · lăn xuống: thu nhỏ · ▶ về chọn mục · Từ chối: thoát"
                : cpTarget ? "CarPlay   lăn bi: chọn · OK: bấm · ◀ quay lại · ▶ thu phóng bản đồ · Từ chối: thoát"
                : ytTarget && listPick ? "YouTube   lăn bi: chọn video · OK: phát · Từ chối: thoát"
                : ytTarget ? "YouTube   lăn bi: chọn · ◀ nút · ▶ danh sách · OK: bấm · Từ chối: thoát"
                : listPick ? "SmartTube   lăn bi: chọn video · OK: phát · Từ chối: thoát"
                : mapTarget ? "Điều khiển bản đồ   lăn lên: phóng to · lăn xuống: thu nhỏ · Từ chối: về vị trí xe"
                : PHIM_PKG.equals(service.currentAppPackage()) ? "Cho Phim   lăn bi: lên / xuống · ◀ ▶ trái / phải · OK: chọn · Từ chối: quay lại"
                : "Điều khiển SmartTube   lăn bi: lên / xuống · ◀ ▶ trái / phải · OK: chọn · Từ chối: quay lại");
        v.setSingleLine(true);
        v.setTextColor(Color.WHITE);
        v.setTextSize(15);
        int ph = Math.round(14 * d), pv = Math.round(7 * d);
        v.setPadding(ph, pv, ph, pv);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD9C62828);
        bg.setCornerRadius(40 * d);
        v.setBackground(bg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Math.round(18 * d);
        lp.setTitle("CarHomeRemotePill");
        try {
            ((WindowManager) service.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
            pill = v;
        } catch (RuntimeException e) {
            Log.w(TAG, "không hiện được viên chế độ: " + e);
        }
    }

    /** Đổi chữ trên viên đỏ khi đổi chế độ con (thu phóng bản đồ). */
    private void refreshPill() { hidePill(); if (active) showPill(); }

    private void hidePill() {
        if (pill == null) return;
        try { ((WindowManager) service.getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(pill); }
        catch (RuntimeException ignored) { }
        pill = null;
    }

    void destroy() { setActive(false); main.removeCallbacksAndMessages(null); }
}
