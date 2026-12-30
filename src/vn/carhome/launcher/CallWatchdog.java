// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Gỡ cuộc gọi bị treo trên app gọi điện của hãng (2026-11-23, chủ xe yêu cầu, không hiện thông báo).
 *
 * Lỗi đọc được trên xe: cuộc gọi qua app (không có số) kết thúc, điện thoại báo TERMINATED, lõi Bluetooth của Android
 * đã xoá cuộc gọi, nhưng com.qinggan.bluetoothphone vẫn để màn "đang gọi" và đếm giờ mãi. Khởi động lại riêng app đó
 * (buộc dừng rồi gọi dậy bằng chính tín hiệu khởi động của nó) thì hết — đã thử bằng tay trên xe, app chạy lại bình thường.
 *
 * Cách nhận ra kẹt: lõi Bluetooth (HeadsetClient — nguồn đúng) KHÔNG còn cuộc gọi nào, mà app hãng vẫn có cửa sổ hệ
 * thống (lớp phủ cuộc gọi) trên màn hình; phải thấy như vậy ở cả lần xem sau 5 giây và sau 12 giây. Màn hình danh bạ /
 * bàn phím của app (cửa sổ ứng dụng thường) không tính. Tối đa một lần mỗi phút. Không đụng /system, không đổi cài đặt.
 */
final class CallWatchdog {
    private static final String TAG = "CallWatchdog";
    static final String PHONE_PKG = "com.qinggan.bluetoothphone";
    private static final ComponentName PHONE_START =
            new ComponentName(PHONE_PKG, PHONE_PKG + ".logic.component.BootBroadCastReceiver");
    private static final String PHONE_START_ACTION = "com.qinggan.notify.action.START_UP_PHONE_SERVICE";
    // BluetoothHeadsetClient (ẩn trong SDK).
    private static final int HEADSET_CLIENT = 16;
    private static final String ACTION_CALL_CHANGED = "android.bluetooth.headsetclient.profile.action.AG_CALL_CHANGED";
    private static final String EXTRA_CALL = "android.bluetooth.headsetclient.extra.CALL";
    private static final int CALL_STATE_TERMINATED = 7;
    private static final long FIRST_MS = 5000, SECOND_MS = 12000, MIN_GAP_MS = 60_000;

    private final BackGestureService service;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BluetoothProfile hfp;
    private boolean scheduled, stuckOnce, destroyed;
    private long lastRestart = -MIN_GAP_MS;
    private int restarts;

    private final BroadcastReceiver calls = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Object call = i.getParcelableExtra(EXTRA_CALL);
            int state = intCall(call, "getState");
            restarts = 0; // có cuộc gọi thật
            if (state == CALL_STATE_TERMINATED) schedule("cuộc gọi kết thúc");
            // 2026-11-27: biết đang có cuộc gọi để Car Home nhả phím vô lăng (nút Từ chối phải gác máy được ngay, lăn bi
            // chỉnh được âm cuộc gọi) và phím giọng nói không mở MinAI chen vào cuộc gọi.
            int n = activeCalls();
            boolean now = n > 0 || (n < 0 && state >= 0 && state != CALL_STATE_TERMINATED);
            if (now && !inCall) { service.onCallStarted(); CallDriverAudio.onCall(service, true); }
            if (!now && inCall) CallDriverAudio.onCall(service, false);
            inCall = now;
            handler.removeCallbacks(recheckCall);
            if (now) handler.postDelayed(recheckCall, 20_000);
        }
    };

    /** Đang có cuộc gọi Bluetooth (đổ chuông / đang nói). Đọc từ mọi luồng. */
    static volatile boolean inCall;
    /** Lỡ tín hiệu "kết thúc" thì cờ không được kẹt: 20 giây xem lại một lần cho tới khi hết cuộc gọi. */
    private final Runnable recheckCall = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (activeCalls() > 0) handler.postDelayed(this, 20_000); // còn gọi thật
            else { if (inCall) CallDriverAudio.onCall(service, false); inCall = false; } // hết gọi, hoặc không đọc được: coi như hết
        }
    };

    CallWatchdog(BackGestureService s) {
        service = s;
        try {
            s.registerReceiver(calls, new IntentFilter(ACTION_CALL_CHANGED));
            CallDriverAudio.recover(s); // Car Home chết giữa cuộc gọi lần trước: trả cân bằng về như cũ
            CarAudio.reapply(s);        // xe không nhớ giá trị từng dải: đặt lại bộ EQ của Car Home
        } catch (RuntimeException e) { Log.w(TAG, "không nghe được cuộc gọi: " + e); }
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a != null) {
            try {
                a.getProfileProxy(s, new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        if (destroyed) { closeProxy(proxy); return; }
                        hfp = proxy;
                    }
                    @Override public void onServiceDisconnected(int profile) { hfp = null; }
                }, HEADSET_CLIENT);
            } catch (RuntimeException e) { Log.w(TAG, "không mở được HeadsetClient: " + e); }
        }
    }

    /** Có sự kiện cửa sổ từ app gọi điện của hãng (gọi từ onAccessibilityEvent). */
    void onPhoneWindowEvent() { schedule("cửa sổ app gọi điện"); }

    private void schedule(String why) {
        if (destroyed || scheduled) return;
        scheduled = true;
        stuckOnce = false;
        handler.postDelayed(firstCheck, FIRST_MS);
    }

    private final Runnable firstCheck = new Runnable() {
        @Override public void run() {
            stuckOnce = looksStuck();
            if (!stuckOnce) { scheduled = false; return; }
            handler.postDelayed(secondCheck, SECOND_MS - FIRST_MS);
        }
    };

    private final Runnable secondCheck = new Runnable() {
        @Override public void run() {
            scheduled = false;
            if (stuckOnce && looksStuck()) restartPhoneApp();
        }
    };

    /** Lõi Bluetooth không còn cuộc gọi nào, mà app hãng vẫn có lớp phủ cuộc gọi trên màn hình. */
    boolean looksStuck() {
        int calls = activeCalls();
        if (calls != 0) return false; // còn cuộc gọi thật, hoặc không đọc được (-1): không làm gì
        return phoneOverlayShown();
    }

    /** Số cuộc gọi chưa kết thúc theo lõi Bluetooth; -1 nếu không đọc được. */
    private int activeCalls() {
        BluetoothProfile p = hfp;
        if (p == null) return -1;
        try {
            int n = 0;
            for (BluetoothDevice d : p.getConnectedDevices()) {
                Object list = p.getClass().getMethod("getCurrentCalls", BluetoothDevice.class).invoke(p, d);
                if (list == null) return -1;
                for (Object call : (List<?>) list) if (intCall(call, "getState") != CALL_STATE_TERMINATED) n++;
            }
            return n;
        } catch (Exception e) {
            Log.w(TAG, "không đọc được cuộc gọi: " + e);
            return -1;
        }
    }

    boolean phoneOverlayShown() {
        try {
            for (AccessibilityWindowInfo w : service.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                boolean mine = PHONE_PKG.contentEquals(String.valueOf(root.getPackageName()));
                root.recycle();
                if (mine) return true;
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    private void restartPhoneApp() {
        long now = SystemClock.elapsedRealtime();
        // 2026-11-27: khởi động lại 3 lần liền mà vẫn "kẹt" thì thôi (không phải kẹt thật) cho tới khi có cuộc gọi mới
        if (now - lastRestart < MIN_GAP_MS || restarts >= 3) return;
        restarts++;
        lastRestart = now;
        Log.i(TAG, "app gọi điện kẹt cuộc gọi đã kết thúc → khởi động lại");
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) service.getSystemService(Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.class.getMethod("forceStopPackage", String.class).invoke(am, PHONE_PKG);
        } catch (Exception e) {
            Log.w(TAG, "không dừng được app gọi điện: " + e);
            return;
        }
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    service.sendBroadcast(new Intent(PHONE_START_ACTION).setComponent(PHONE_START)
                            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND));
                } catch (RuntimeException e) { Log.w(TAG, "không gọi dậy được app gọi điện: " + e); }
            }
        }, 1500);
    }

    private static int intCall(Object call, String m) {
        if (call == null) return -1;
        try {
            return (Integer) call.getClass().getMethod(m).invoke(call);
        } catch (Exception e) {
            return -1;
        }
    }

    private static void closeProxy(BluetoothProfile p) {
        try { BluetoothAdapter.getDefaultAdapter().closeProfileProxy(HEADSET_CLIENT, p); } catch (RuntimeException ignored) { }
    }

    void destroy() {
        destroyed = true;
        inCall = false;
        handler.removeCallbacksAndMessages(null);
        try { service.unregisterReceiver(calls); } catch (RuntimeException ignored) { }
        if (hfp != null) closeProxy(hfp);
        hfp = null;
    }
}
