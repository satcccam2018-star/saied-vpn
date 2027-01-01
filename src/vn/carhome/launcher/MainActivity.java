package vn.carhome.launcher;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

/**
 * Main Launcher Activity for BEIJING BAIC U5 Plus OEM Cockpit.
 */
public final class MainActivity extends Activity implements CockpitView.Listener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private CockpitView cockpit;
    private boolean doorsLocked = false;
    private boolean acOn = false;
    private boolean playing = false;
    private float acTemp = 22.0f;
    private String lastGear = "P";

    private final Runnable telemetryTick = new Runnable() {
        @Override
        public void run() {
            int spd = VehicleBridge.readSpeedKmh();
            String gear = VehicleBridge.readGearLabel(MainActivity.this);
            if (!"P".equals(lastGear) && "P".equals(gear) && Lang.autoCloseWindow(MainActivity.this)) {
                VehicleBridge.closeDriverWindow();
            }
            lastGear = gear;
            if (cockpit != null) {
                cockpit.updateTelemetry(spd, gear);
            }
            ui.postDelayed(this, 450);
        }
    };

    public static void applyFullScreen(Activity a) {
        try {
            a.getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyFullScreen(this);
        VehicleBridge.init(this);
        cockpit = new CockpitView(this, this);
        setContentView(cockpit);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyFullScreen(this);
        ui.removeCallbacks(telemetryTick);
        ui.post(telemetryTick);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(telemetryTick);
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event != null) {
            int code = event.getKeyCode();
            if (code == VehicleBridge.KEYCODE_VOICE_C40D
                    || code == KeyEvent.KEYCODE_VOICE_ASSIST
                    || code == KeyEvent.KEYCODE_ASSIST
                    || code == KeyEvent.KEYCODE_HEADSETHOOK) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    BackGestureService.triggerVoice(this, "main_key_" + code);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onAction(String id) {
        switch (id) {
            case "neshan":
                VehicleBridge.openNeshan(this);
                break;
            case "telewebion":
                VehicleBridge.openTelewebion(this);
                break;
            case "dvr":
                startActivity(new Intent(this, DvrActivity.class));
                break;
            case "voice":
                BackGestureService.triggerVoice(this, "home_btn");
                break;
            case "phone":
                VehicleBridge.launchPkg(this, VehicleBridge.PKG_BT, VehicleBridge.PKG_DIALER);
                break;
            case "apps":
                startActivity(new Intent(this, AppsActivity.class));
                break;
            case "media_app":
                VehicleBridge.launchPkg(this, VehicleBridge.PKG_MEDIA, "com.android.car.media");
                break;
            case "radio":
                VehicleBridge.launchPkg(this, VehicleBridge.PKG_RADIO);
                break;
            case "gallery":
                VehicleBridge.launchPkg(this, VehicleBridge.PKG_GALLERY);
                break;
            case "carplay":
                VehicleBridge.launchPkg(this, VehicleBridge.PKG_CARPLAY);
                break;
            case "settings":
                startActivity(new Intent(this, SettingsActivity.class));
                break;
            case "wifi":
                VehicleBridge.openWifiSettings(this);
                break;
            case "ac_panel":
                VehicleBridge.openAir(this);
                break;
            case "ac_toggle":
                acOn = !acOn;
                VehicleBridge.setAcPower(acOn);
                cockpit.setAcState(acOn, acTemp);
                Toast.makeText(this, acOn ? "AC Turned ON" : "AC Turned OFF", Toast.LENGTH_SHORT).show();
                break;
            case "temp_down":
                acTemp = Math.max(16.0f, acTemp - 1.0f);
                VehicleBridge.setAcTemp(Math.round(acTemp));
                cockpit.setAcState(acOn, acTemp);
                break;
            case "temp_up":
                acTemp = Math.min(32.0f, acTemp + 1.0f);
                VehicleBridge.setAcTemp(Math.round(acTemp));
                cockpit.setAcState(acOn, acTemp);
                break;
            case "vol_mute":
                VehicleBridge.adjustVolume(this, AudioManager.ADJUST_TOGGLE_MUTE);
                break;
            case "media_play":
                playing = !playing;
                cockpit.setPlaying(playing);
                VehicleBridge.sendMediaKey(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                break;
            case "media_prev":
                VehicleBridge.sendMediaKey(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                break;
            case "media_next":
                VehicleBridge.sendMediaKey(this, KeyEvent.KEYCODE_MEDIA_NEXT);
                break;
            case "door_lock":
                doorsLocked = !doorsLocked;
                VehicleBridge.setDoorLock(doorsLocked);
                if (doorsLocked && Lang.autoCloseWindow(this)) {
                    VehicleBridge.closeDriverWindow();
                }
                cockpit.setDoorsLocked(doorsLocked);
                Toast.makeText(this, doorsLocked ? "Doors Locked" : "Doors Unlocked", Toast.LENGTH_SHORT).show();
                break;
            case "close_window":
                boolean okWin = VehicleBridge.closeDriverWindow();
                Toast.makeText(this, okWin ? "Closing Driver Window" : "Canbus Service Unavailable", Toast.LENGTH_SHORT).show();
                break;
            case "home":
            case "back":
            default:
                break;
        }
    }

    @Override
    public void onBackPressed() {
        // Launcher stays on home screen
    }
}
