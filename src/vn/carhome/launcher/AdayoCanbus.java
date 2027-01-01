package vn.carhome.launcher;

import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Parcel;
import android.provider.Settings;
import android.util.Log;

/**
 * پل سخت‌افزاری اختصاصی مانیتور BAIC U5 Plus (پلتفرم Adayo / C40D / AutoChips).
 * تمام کدهای mode/func و کلیدها از خروجی زنده adb logcat خودروی کاربر استخراج و تایید شده‌اند.
 */
final class AdayoCanbus {
    private static final String TAG = "CarHomeAdayo";

    // دکمه فرمان صوتی روی فرمان (C40DMcu)
    static final int KEYCODE_VOICE_C40D = 2016;
    static final int MCU_KEY_VOICE = 9;
    static final int MCU_ACTION_SHORT = 2;
    static final int MCU_ACTION_LONG = 4;

    // سرویس‌های سیستمی تاییدشده
    static final String SVC_CANBUS = "com.adayo.service.CanbusService";
    static final String DESC_CANBUS = "com.adayo.project.aidl.ICanbusService";
    static final String SVC_CAR_MANAGER = "carmanager";
    static final String ACTION_AIR = "com.hk.ACTION_AIR";
    static final String ACTION_REVERSE_SVC = "action.adayo.REVERSESERVICE";

    // پکیج‌های فابریک تاییدشده روی مانیتور
    static final String PKG_CANBUS = "com.adayo.canbus";
    static final String CLS_AIR_ACTIVITY = "com.adayo.canbus.air.AirActivity";
    static final String PKG_MEDIA = "com.adayo.media";
    static final String PKG_RADIO = "com.adayo.radio";
    static final String PKG_BT = "com.adayo.bt";
    static final String PKG_DIALER = "com.android.car.dialer";
    static final String PKG_SETTINGS = "com.hk.settings";
    static final String CLS_SETTINGS = "com.hk.settings.ui_c62x.activity.SysSettingsActivity";
    static final String PKG_GALLERY = "com.autochips.gallery.op01";
    static final String PKG_REVERSE = "com.adayo.reverse";
    static final String PKG_CARPLAY = "com.autochips.carplay";

    // مدهای Canbus
    static final int MODE_HVAC = 501;
    static final int MODE_CARSET = 502;
    static final int MODE_RADAR_AVM = 503;

    // کدهای کولر (mode 501)
    static final int FUNC_AC_WIND = 1;       // 0 = خاموش، 1..8 = سطح باد
    static final int FUNC_AC_POWER = 2;      // 1 = روشن، 0 = خاموش
    static final int FUNC_AC_TEMP = 6;       // دمای سانتی‌گراد مستقیم (مثلاً 21، 22، 23)
    static final int FUNC_AC_OFF_1 = 15;     // 0 = خاموش کامل
    static final int FUNC_AC_LOOP = 16;      // 2 = گردش هوای داخلی، 1 = هوای بیرون
    static final int FUNC_AC_POPUP = 18;     // 1/0 = نمایش پنجره کولر
    static final int FUNC_AC_OFF_2 = 25;     // 0 = خاموش کامل

    // کدهای بدنه، شیشه، قفل در و دنده (mode 502)
    static final int FUNC_DOOR_LOCK = 5;     // 0 = قفل، 1 = باز
    static final int FUNC_DRIVER_WIN = 69;   // 0 = بسته، 200 = باز
    static final int FUNC_GEAR = 224;        // 1=P, 2=R, 3=N, 4=D, 13=Sport
    static final int FUNC_SPORT = 226;       // 1 = اسپرت فعال، 0 = عادی

    // مقادیر دنده
    static final int GEAR_P = 1, GEAR_R = 2, GEAR_N = 3, GEAR_D = 4, GEAR_SPORT = 13;

    // کدهای دوربین ۳۶۰ درجه (mode 503)
    static final int FUNC_AVM_DISP_REQ = 402; // 1 = باز کردن ۳۶۰، 0 = بستن ۳۶۰
    static final int FUNC_AVM_ANGLE = 417;    // 0=جلو، 1=عقب، 2=چپ جلو، 3=راست جلو، 4=چپ عقب، 5=راست عقب
    static final int ANGLE_FRONT = 0, ANGLE_REAR = 1, ANGLE_FRONT_LEFT = 2,
            ANGLE_FRONT_RIGHT = 3, ANGLE_REAR_LEFT = 4, ANGLE_REAR_RIGHT = 5;

    // دوربین‌های Camera2 شناسایی‌شده روی مانیتور
    static final String CAM_AVM_LIVE = "5";
    static final String[] CAM_IDS = {"5", "0", "10"};

    // پراپرتی‌های استاندارد Android Automotive VHAL تاییدشده از dumpsys car_service
    static final int PROP_VEHICLE_SPEED = 0x11600207; // PERF_VEHICLE_SPEED (m/s -> * 3.6 = km/h)
    static final int PROP_ODOMETER = 0x11600204;      // PERF_ODOMETER (km)
    static final int PROP_HVAC_FAN_SPEED = 0x15400500;// HVAC_FAN_SPEED (1..7, areaId=75)
    static final int HVAC_AREA_ID = 75;

    private static volatile int sLastSpeedKmh = -1;
    private static volatile float sLastOdometerKm = -1f;

    /** خواندن سرعت واقعی خودرو (km/h) از VHAL (0x11600207) با فالبک ایمن */
    static int readSpeedKmh(Context c) {
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            Object car = carCls.getMethod("createCar", Context.class).invoke(null, c);
            if (car != null) {
                Object pm = carCls.getMethod("getCarManager", String.class).invoke(car, "property");
                if (pm != null) {
                    Float mps = (Float) pm.getClass().getMethod("getFloatProperty", int.class, int.class)
                            .invoke(pm, PROP_VEHICLE_SPEED, 0);
                    if (mps != null && mps >= 0f) {
                        sLastSpeedKmh = Math.round(mps * 3.6f);
                    }
                    Float odo = (Float) pm.getClass().getMethod("getFloatProperty", int.class, int.class)
                            .invoke(pm, PROP_ODOMETER, 0);
                    if (odo != null && odo >= 0f) {
                        sLastOdometerKm = odo;
                    }
                }
                carCls.getMethod("disconnect").invoke(car);
            }
        } catch (Exception ignored) { }
        return sLastSpeedKmh;
    }

    static float lastOdometerKm() { return sLastOdometerKm; }

    private AdayoCanbus() {}

    static IBinder canbusService() {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, SVC_CANBUS);
        } catch (Exception e) {
            return null;
        }
    }

    /** ارسال فرمان به سرویس CanbusService از طریق Binder */
    static boolean sendCommand(int mode, int func, int value) {
        IBinder s = canbusService();
        if (s == null) return false;
        // ارسال استاندارد Adayo: (int mode, int func, int[] data)
        for (int tx : new int[]{1, 2, 3}) {
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(DESC_CANBUS);
                d.writeInt(mode);
                d.writeInt(func);
                d.writeIntArray(new int[]{value});
                if (s.transact(tx, d, r, 0)) {
                    r.readException();
                    Log.i(TAG, "sendCommand ok tx=" + tx + " mode=" + mode + " func=" + func + " val=" + value);
                    return true;
                }
            } catch (Exception ignored) {
            } finally {
                d.recycle();
                r.recycle();
            }
        }
        return false;
    }

    /** باز کردن صفحه کولر فابریک Adayo */
    static boolean openAirActivity(Context c) {
        try {
            Intent in = new Intent(ACTION_AIR);
            in.setClassName(PKG_CANBUS, CLS_AIR_ACTIVITY);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(in);
            return true;
        } catch (RuntimeException e) {
            return MainActivity.launchFirst(c, new String[]{PKG_CANBUS, "com.android.car.hvac", "com.qinggan.app.vehicle"});
        }
    }

    /** باز یا بسته کردن دوربین ۳۶۰ فابریک */
    static boolean setAvmOpen(Context c, boolean open) {
        boolean sent = sendCommand(MODE_RADAR_AVM, FUNC_AVM_DISP_REQ, open ? 1 : 0);
        if (!sent && open) {
            try {
                Intent svc = new Intent(ACTION_REVERSE_SVC).setPackage(PKG_REVERSE);
                c.startService(svc);
                sent = true;
            } catch (RuntimeException ignored) { }
        }
        return sent;
    }

    /** تغییر زاویه دوربین ۳۶۰ (0=جلو، 1=عقب، 2=چپ جلو، 3=راست جلو، 4=چپ عقب، 5=راست عقب) */
    static boolean setAvmAngle(int angle) {
        return sendCommand(MODE_RADAR_AVM, FUNC_AVM_ANGLE, angle);
    }

    /** بستن شیشه راننده (mode 502, func 69 -> 0) */
    static boolean closeDriverWindow() {
        return sendCommand(MODE_CARSET, FUNC_DRIVER_WIN, 0);
    }

    /** قفل یا باز کردن درها (mode 502, func 5 -> 0=قفل، 1=باز) */
    static boolean setDoorLock(boolean lock) {
        return sendCommand(MODE_CARSET, FUNC_DOOR_LOCK, lock ? 0 : 1);
    }

    /** خواندن دنده فعلی از Settings.System (hk_car_gear) */
    static int readSystemGear(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), "hk_car_gear", -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
