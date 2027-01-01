package vn.carhome.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * سرویس دریافت دکمه فرمان صوتی روی فرمان BAIC U5 Plus (C40DMcu: mcuKey=9, keyCode=2016).
 * از دو کانال همزمان گوش می‌دهد تا در هر صفحه‌ای (حتی داخل نشان یا رادیو) دکمه فرمان عمل کند:
 * ۱) AccessibilityService.onKeyEvent برای keyCode=2016 / VOICE_ASSIST / ASSIST / HEADSETHOOK
 * ۲) پایش زنده C40DMcu در logcat (با مجوز پلتفرم READ_LOGS) برای مواقعی که CarManager کلید را می‌بلعد.
 */
public final class BackGestureService extends AccessibilityService {
    private static final String TAG = "U5SteeringKey";
    private static volatile long sLastTriggerMs = 0L;
    private volatile boolean running = false;
    private Process logcatProc;
    private Thread watcherThread;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Log.i(TAG, "SteeringKey AccessibilityService connected");
        startMcuLogWatcher();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int code = event.getKeyCode();
        boolean isVoiceKey = (code == VehicleBridge.KEYCODE_VOICE_C40D
                || code == KeyEvent.KEYCODE_VOICE_ASSIST
                || code == KeyEvent.KEYCODE_ASSIST
                || code == KeyEvent.KEYCODE_HEADSETHOOK);
        if (isVoiceKey) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                triggerVoice(this, "a11y_key_" + code);
            }
            return true;
        }
        return false;
    }

    private void startMcuLogWatcher() {
        if (running) return;
        running = true;
        watcherThread = new Thread(() -> {
            while (running) {
                try {
                    // پاک کردن بافر قبلی و گوش دادن زنده فقط به تگ C40DMcu
                    try { Runtime.getRuntime().exec(new String[]{"logcat", "-c"}).waitFor(); } catch (Throwable ignored) {}
                    logcatProc = Runtime.getRuntime().exec(new String[]{"logcat", "-v", "raw", "-s", "C40DMcu:V"});
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(logcatProc.getInputStream()))) {
                        String line;
                        while (running && (line = br.readLine()) != null) {
                            if ((line.contains("keyCode: 2016") || line.contains("keyCode=2016") || line.contains("mcuKey: 9"))
                                    && (line.contains("keyAction: 2") || line.contains("keyAction=2")
                                    || line.contains("keyAction: 4") || line.contains("keyAction=4"))) {
                                triggerVoice(BackGestureService.this, "mcu_2016");
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "MCU watcher retry: " + t.getMessage());
                }
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { break; }
            }
        }, "U5McuKeyWatcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
    }

    @Override
    public void onDestroy() {
        running = false;
        if (logcatProc != null) {
            try { logcatProc.destroy(); } catch (Throwable ignored) {}
            logcatProc = null;
        }
        super.onDestroy();
    }

    public static void triggerVoice(Context c, String source) {
        long now = System.currentTimeMillis();
        if (now - sLastTriggerMs < 900L) return;
        sLastTriggerMs = now;
        Log.i(TAG, "Launching VoiceOverlayActivity from " + source);
        try {
            Intent in = new Intent(c, VoiceOverlayActivity.class);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            in.putExtra("source", source);
            c.startActivity(in);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to launch voice overlay", t);
        }
    }
}
