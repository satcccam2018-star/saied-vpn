package vn.carhome.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/**
 * گیرنده Broadcast برای رویدادهای دکمه فرمان صوتی Adayo / iFlyTek / AutoChips و Android.
 */
public final class VoiceBroadcastReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;

        if (Intent.ACTION_MEDIA_BUTTON.equals(action)) {
            KeyEvent ev = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (ev != null && ev.getAction() == KeyEvent.ACTION_UP) {
                int code = ev.getKeyCode();
                if (code == VehicleBridge.KEYCODE_VOICE_C40D
                        || code == KeyEvent.KEYCODE_VOICE_ASSIST
                        || code == KeyEvent.KEYCODE_ASSIST
                        || code == KeyEvent.KEYCODE_HEADSETHOOK) {
                    BackGestureService.triggerVoice(context, "media_btn_" + code);
                }
            }
            return;
        }

        if ("com.adayo.carmanager.KEY_EVENT".equals(action) || "com.hk.action.KEY_EVENT".equals(action)) {
            int code = intent.getIntExtra("keyCode", intent.getIntExtra("key_code", -1));
            int mcu = intent.getIntExtra("mcuKey", -1);
            if (code == VehicleBridge.KEYCODE_VOICE_C40D || mcu == 9) {
                BackGestureService.triggerVoice(context, "adayo_broadcast");
            }
            return;
        }

        BackGestureService.triggerVoice(context, action);
    }
}
