package vn.carhome.launcher;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.util.List;

/**
 * اجرای تمام ۲۷ فرمان صوتی فارسی برگشتی از سرور ابونتو روی خودروی BAIC U5 Plus.
 */
public final class VoiceCommandExecutor {
    private VoiceCommandExecutor() {}

    public static void executeAll(Context c, List<VoiceServerClient.Action> actions) {
        if (actions == null || actions.isEmpty()) return;
        for (VoiceServerClient.Action a : actions) {
            executeOne(c, a);
        }
    }

    private static void executeOne(Context c, VoiceServerClient.Action a) {
        if (a == null || a.type == null) return;
        JSONObject j = a.raw != null ? a.raw : new JSONObject();
        String type = a.type.trim().toLowerCase();

        switch (type) {
            case "ac_power":
                VehicleBridge.setAcPower(j.optBoolean("on", true));
                break;
            case "ac_temp":
                if (j.has("value")) VehicleBridge.setAcTemp(j.optInt("value", 22));
                else if (j.has("temp")) VehicleBridge.setAcTemp(j.optInt("temp", 22));
                break;
            case "ac_wind":
            case "ac_fan":
                VehicleBridge.setAcWind(j.optInt("value", j.optInt("level", 3)));
                break;
            case "ac_loop":
                VehicleBridge.setAcLoop(j.optBoolean("inner", true));
                break;
            case "close_window":
            case "window_close":
                VehicleBridge.closeDriverWindow();
                break;
            case "door_lock":
                VehicleBridge.setDoorLock(j.optBoolean("lock", true));
                break;
            case "cam360_open":
                VehicleBridge.setAvmOpen(c, true);
                break;
            case "cam360_close":
                VehicleBridge.setAvmOpen(c, false);
                break;
            case "cam360_angle":
                VehicleBridge.setAvmAngle(j.optInt("angle", 0));
                break;
            case "open_app":
                openNamedApp(c, j.optString("app", "").toLowerCase());
                break;
            case "media":
                handleMedia(c, j.optString("op", "").toLowerCase());
                break;
            case "volume":
                handleVolume(c, j.optString("op", "").toLowerCase());
                break;
            case "home": {
                Intent in = new Intent(c, MainActivity.class);
                in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                c.startActivity(in);
                break;
            }
            default:
                break;
        }
    }

    private static void openNamedApp(Context c, String app) {
        switch (app) {
            case "dvr":
            case "camera":
            case "dashcam": {
                Intent in = new Intent(c, DvrActivity.class);
                in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(in);
                break;
            }
            case "neshan":
            case "map":
            case "nav":
                VehicleBridge.openNeshan(c);
                break;
            case "telewebion":
            case "tv":
                VehicleBridge.openTelewebion(c);
                break;
            case "bluetooth":
            case "bt":
                VehicleBridge.launchPkg(c, VehicleBridge.PKG_BT, VehicleBridge.PKG_DIALER);
                break;
            case "gallery":
            case "album":
                VehicleBridge.launchPkg(c, VehicleBridge.PKG_GALLERY);
                break;
            case "radio":
                VehicleBridge.launchPkg(c, VehicleBridge.PKG_RADIO);
                break;
            case "media":
            case "music":
                VehicleBridge.launchPkg(c, VehicleBridge.PKG_MEDIA, "com.android.car.media");
                break;
            case "carplay":
                VehicleBridge.launchPkg(c, VehicleBridge.PKG_CARPLAY);
                break;
            case "ac":
            case "hvac":
                VehicleBridge.openAir(c);
                break;
            case "wifi":
                VehicleBridge.openWifiSettings(c);
                break;
            case "settings":
                VehicleBridge.openSystemSettings(c);
                break;
            default:
                break;
        }
    }

    private static void handleMedia(Context c, String op) {
        switch (op) {
            case "play":
            case "pause":
            case "toggle":
                VehicleBridge.sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                break;
            case "next":
                VehicleBridge.sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_NEXT);
                break;
            case "prev":
            case "previous":
                VehicleBridge.sendMediaKey(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                break;
            default:
                break;
        }
    }

    private static void handleVolume(Context c, String op) {
        if ("up".equals(op)) VehicleBridge.adjustVolume(c, AudioManager.ADJUST_RAISE);
        else if ("down".equals(op)) VehicleBridge.adjustVolume(c, AudioManager.ADJUST_LOWER);
        else if ("mute".equals(op)) VehicleBridge.adjustVolume(c, AudioManager.ADJUST_TOGGLE_MUTE);
    }
}
