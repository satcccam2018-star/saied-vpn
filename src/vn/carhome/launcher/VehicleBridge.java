package vn.carhome.launcher;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * پل سخت‌افزاری دقیق خودروی BAIC U5 Plus (پلتفرم Adayo / AutoChips / C40D).
 *
 * تمام شناسه‌های فریمور از لاگ‌های زنده خودرو:
 * - CanbusService: com.adayo.service.CanbusService (com.adayo.project.aidl.ICanbusService)
 * - HVAC (mode 501): func 2 (AC on/off), func 6 (temp), func 1 (wind 0..7), func 16 (loop 1/2), func 15/25 (off)
 * - Body (mode 502): func 69 (شیشه راننده: 0=بسته، 200=باز), func 5 (قفل در: 0=قفل، 1=باز), func 224 (دنده), func 502 (پاور)
 * - AVM 360 (mode 503): func 402 (1=باز، 0=بسته), func 417 (زاویه 0..5)
 * - VHAL: PERF_VEHICLE_SPEED = 0x11600207, PERF_ODOMETER = 0x11600204, HVAC_FAN_SPEED = 0x15400500 (areaId=75)
 * - Steering Voice Key: C40DMcu mcuKey=9, keyCode=2016, keyAction=2 (short) / 4 (long)
 */
public final class VehicleBridge {
    private static final String TAG = "U5VehicleBridge";

    public static final int KEYCODE_VOICE_C40D = 2016;
    public static final String SVC_CANBUS = "com.adayo.service.CanbusService";
    public static final String DESC_CANBUS = "com.adayo.project.aidl.ICanbusService";
    public static final String ACTION_AIR = "com.hk.ACTION_AIR";
    public static final String ACTION_REVERSE_SVC = "action.adayo.REVERSESERVICE";

    // پکیج‌های تاییدشده مانیتور BAIC U5 Plus
    public static final String PKG_CANBUS = "com.adayo.canbus";
    public static final String CLS_AIR_ACTIVITY = "com.adayo.canbus.air.AirActivity";
    public static final String PKG_MEDIA = "com.adayo.media";
    public static final String PKG_RADIO = "com.adayo.radio";
    public static final String PKG_BT = "com.adayo.bt";
    public static final String PKG_DIALER = "com.android.car.dialer";
    public static final String PKG_SETTINGS = "com.hk.settings";
    public static final String CLS_SETTINGS = "com.hk.settings.ui_c62x.activity.SysSettingsActivity";
    public static final String PKG_GALLERY = "com.autochips.gallery.op01";
    public static final String PKG_REVERSE = "com.adayo.reverse";
    public static final String PKG_CARPLAY = "com.autochips.carplay";

    // مدها و کدهای CAN تاییدشده
    public static final int MODE_HVAC = 501;
    public static final int MODE_CARSET = 502;
    public static final int MODE_AVM = 503;

    public static final int FUNC_AC_WIND = 1;
    public static final int FUNC_AC_POWER = 2;
    public static final int FUNC_AC_TEMP = 6;
    public static final int FUNC_AC_OFF_1 = 15;
    public static final int FUNC_AC_LOOP = 16;
    public static final int FUNC_AC_OFF_2 = 25;

    public static final int FUNC_DOOR_LOCK = 5;    // 0=قفل، 1=باز
    public static final int FUNC_DRIVER_WIN = 69;  // 0=بسته، 200=باز
    public static final int FUNC_GEAR = 224;       // 1=P, 2=R, 3=N, 4=D, 13=S
    public static final int FUNC_POWER = 502;      // 1=OFF, 2=ON, 3=CRANK

    public static final int FUNC_AVM_DISP = 402;   // 1=باز، 0=بسته
    public static final int FUNC_AVM_ANGLE = 417;  // 0=جلو، 1=عقب، 2=چپ جلو، 3=راست جلو، 4=چپ عقب، 5=راست عقب

    public static final int PROP_VEHICLE_SPEED = 0x11600207;
    public static final int PROP_ODOMETER = 0x11600204;
    public static final int PROP_HVAC_FAN = 0x15400500;
    public static final int HVAC_AREA_ID = 75;

    private static volatile Object sCanbusProxy = null;
    private static volatile Method sSendIntArrMethod = null;
    private static volatile Method sSendIntMethod = null;
    private static volatile Method sSendBundleMethod = null;
    private static volatile String sCanbusDiag = "در حال شناسایی سرویس Canbus...";

    private static volatile Object sCarObj = null;
    private static volatile Object sPropMgr = null;
    private static volatile boolean sVhalReady = false;
    private static volatile int sVhalSpeedKmh = -1;
    private static volatile int sGpsSpeedKmh = 0;
    private static volatile float sOdometerKm = -1f;
    private static volatile String sSpeedSource = "انتظار";
    private static volatile boolean sGpsStarted = false;

    private VehicleBridge() {}

    /** راه‌اندازی یک‌باره تمام پل‌های سخت‌افزاری (Canbus AIDL + VHAL + GPS) */
    public static void init(Context ctx) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            discoverCanbusAidl(app);
            connectVhal(app);
        }, "U5BridgeInit").start();
        startGpsSpeed(app);
    }

    /**
     * لود مستقیم کلاس واقعی ICanbusService$Stub از خود پکیج فابریک com.adayo.canbus
     * بدون حدس زدن شماره تراکنش Binder!
     */
    private static void discoverCanbusAidl(Context app) {
        try {
            IBinder binder = getService(SVC_CANBUS);
            if (binder == null) {
                sCanbusDiag = "سرویس " + SVC_CANBUS + " پیدا نشد";
                return;
            }
            Context canCtx = app.createPackageContext(PKG_CANBUS,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            ClassLoader cl = canCtx.getClassLoader();
            Class<?> stubCls = cl.loadClass(DESC_CANBUS + "$Stub");
            Method asIf = stubCls.getMethod("asInterface", IBinder.class);
            Object proxy = asIf.invoke(null, binder);
            if (proxy == null) {
                sCanbusDiag = "asInterface روی CanbusService خالی برگشت";
                return;
            }
            sCanbusProxy = proxy;
            List<String> names = new ArrayList<>();
            for (Method m : proxy.getClass().getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                names.add(m.getName() + "(" + p.length + ")");
                String nm = m.getName().toLowerCase();
                boolean looksSend = nm.contains("send") || nm.contains("set") || nm.contains("write") || nm.contains("cmd") || nm.contains("ctrl");
                if (p.length == 3 && p[0] == int.class && p[1] == int.class) {
                    if (p[2] == int[].class && (sSendIntArrMethod == null || looksSend)) {
                        sSendIntArrMethod = m;
                    } else if (p[2] == int.class && (sSendIntMethod == null || looksSend)) {
                        sSendIntMethod = m;
                    } else if (p[2] == Bundle.class && (sSendBundleMethod == null || looksSend)) {
                        sSendBundleMethod = m;
                    }
                }
            }
            sCanbusDiag = "متصل به ICanbusService واقعی | متدها: " + names.toString();
            Log.i(TAG, sCanbusDiag);
        } catch (Throwable t) {
            sCanbusDiag = "فالبک Binder مستقیم (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
            Log.w(TAG, sCanbusDiag);
        }
    }

    /** اتصال پایدار به Android Automotive VHAL (پشتیبانی همزمان API 28 و API 29+) */
    private static void connectVhal(Context app) {
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            // روش ۱: Android 10+ (createCar(Context))
            try {
                Method m1 = carCls.getMethod("createCar", Context.class);
                Object car = m1.invoke(null, app);
                if (car != null) {
                    sCarObj = car;
                    sPropMgr = carCls.getMethod("getCarManager", String.class).invoke(car, "property");
                    sVhalReady = (sPropMgr != null);
                    if (sVhalReady) {
                        sSpeedSource = "VHAL";
                        Log.i(TAG, "VHAL connected via createCar(Context)");
                        return;
                    }
                }
            } catch (Throwable ignored) {}

            // روش ۲: Android 9 / API 28 (createCar(Context, ServiceConnection))
            Method m2 = carCls.getMethod("createCar", Context.class, ServiceConnection.class);
            ServiceConnection conn = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder service) {
                    try {
                        if (sCarObj != null) {
                            sPropMgr = carCls.getMethod("getCarManager", String.class).invoke(sCarObj, "property");
                            sVhalReady = (sPropMgr != null);
                            if (sVhalReady) sSpeedSource = "VHAL";
                            Log.i(TAG, "VHAL connected via ServiceConnection");
                        }
                    } catch (Throwable e) {
                        Log.w(TAG, "VHAL manager error", e);
                    }
                }
                @Override public void onServiceDisconnected(ComponentName name) {
                    sVhalReady = false;
                    sPropMgr = null;
                }
            };
            Object car = m2.invoke(null, app, conn);
            if (car != null) {
                sCarObj = car;
                carCls.getMethod("connect").invoke(car);
            }
        } catch (Throwable t) {
            Log.w(TAG, "VHAL unavailable, using GPS fallback: " + t.getMessage());
        }
    }

    /** فالبک خودکار سرعت از GPS مانیتور تا سرعت‌سنج همیشه واقعی کار کند */
    @SuppressLint("MissingPermission")
    private static void startGpsSpeed(Context app) {
        if (sGpsStarted) return;
        sGpsStarted = true;
        try {
            LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            LocationListener ll = new LocationListener() {
                @Override public void onLocationChanged(Location loc) {
                    if (loc != null && loc.hasSpeed()) {
                        int kmh = Math.round(loc.getSpeed() * 3.6f);
                        sGpsSpeedKmh = kmh < 2 ? 0 : kmh;
                        if (!sVhalReady) sSpeedSource = "GPS";
                    }
                }
                @Override public void onStatusChanged(String p, int s, Bundle e) {}
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
            };
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 400, 0f, ll, Looper.getMainLooper());
            }
        } catch (Throwable t) {
            Log.w(TAG, "GPS speed listener skipped: " + t.getMessage());
        }
    }

    /** خواندن سرعت زنده (اول VHAL 0x11600207، سپس GPS) */
    public static int readSpeedKmh() {
        if (sVhalReady && sPropMgr != null) {
            try {
                Float mps = (Float) sPropMgr.getClass()
                        .getMethod("getFloatProperty", int.class, int.class)
                        .invoke(sPropMgr, PROP_VEHICLE_SPEED, 0);
                if (mps != null && mps >= 0f) {
                    sVhalSpeedKmh = Math.round(mps * 3.6f);
                    sSpeedSource = "VHAL";
                }
                Float odo = (Float) sPropMgr.getClass()
                        .getMethod("getFloatProperty", int.class, int.class)
                        .invoke(sPropMgr, PROP_ODOMETER, 0);
                if (odo != null && odo >= 0f) {
                    sOdometerKm = odo;
                }
            } catch (Throwable ignored) {}
        }
        if (sVhalSpeedKmh >= 0) return sVhalSpeedKmh;
        return Math.max(0, sGpsSpeedKmh);
    }

    public static float odometerKm() { return sOdometerKm; }
    public static String speedSource() { return sSpeedSource; }
    public static String canbusDiag() { return sCanbusDiag; }

    public static IBinder getService(String name) {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, name);
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * ارسال فرمان به CanbusService با اولویت متد واقعی کشف‌شده از ICanbusService$Stub
     * و فالبک دقیق Binder در صورت نبود کلاس.
     */
    public static boolean sendCan(int mode, int func, int value) {
        // ۱) فراخوانی مستقیم متد واقعی ICanbusService$Stub از پکیج فابریک com.adayo.canbus
        if (sCanbusProxy != null) {
            try {
                if (sSendIntArrMethod != null) {
                    sSendIntArrMethod.setAccessible(true);
                    sSendIntArrMethod.invoke(sCanbusProxy, mode, func, new int[]{value});
                    Log.i(TAG, "AIDL int[] ok: mode=" + mode + " func=" + func + " val=" + value);
                    return true;
                }
                if (sSendIntMethod != null) {
                    sSendIntMethod.setAccessible(true);
                    sSendIntMethod.invoke(sCanbusProxy, mode, func, value);
                    Log.i(TAG, "AIDL int ok: mode=" + mode + " func=" + func + " val=" + value);
                    return true;
                }
                if (sSendBundleMethod != null) {
                    Bundle b = new Bundle();
                    b.putInt("value", value);
                    b.putInt("func", func);
                    b.putInt("mode", mode);
                    sSendBundleMethod.setAccessible(true);
                    sSendBundleMethod.invoke(sCanbusProxy, mode, func, b);
                    Log.i(TAG, "AIDL Bundle ok: mode=" + mode + " func=" + func + " val=" + value);
                    return true;
                }
            } catch (Throwable t) {
                Log.w(TAG, "AIDL invoke failed, falling back to raw Binder", t);
            }
        }

        // ۲) فالبک Binder خام روی CanbusService (تلاش با int[] و int)
        IBinder s = getService(SVC_CANBUS);
        if (s == null) return false;
        for (int tx = 1; tx <= 6; tx++) {
            if (tryTransactIntArr(s, tx, mode, func, value)) return true;
        }
        for (int tx = 1; tx <= 6; tx++) {
            if (tryTransactInt(s, tx, mode, func, value)) return true;
        }
        return false;
    }

    private static boolean tryTransactIntArr(IBinder s, int tx, int mode, int func, int val) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC_CANBUS);
            d.writeInt(mode);
            d.writeInt(func);
            d.writeIntArray(new int[]{val});
            if (s.transact(tx, d, r, 0)) {
                r.readException();
                return true;
            }
        } catch (Throwable ignored) {
        } finally {
            d.recycle();
            r.recycle();
        }
        return false;
    }

    private static boolean tryTransactInt(IBinder s, int tx, int mode, int func, int val) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC_CANBUS);
            d.writeInt(mode);
            d.writeInt(func);
            d.writeInt(val);
            if (s.transact(tx, d, r, 0)) {
                r.readException();
                return true;
            }
        } catch (Throwable ignored) {
        } finally {
            d.recycle();
            r.recycle();
        }
        return false;
    }

    // ---------- فرمان‌های اختصاصی خودرو ----------

    public static boolean closeDriverWindow() {
        return sendCan(MODE_CARSET, FUNC_DRIVER_WIN, 0);
    }

    public static boolean setDoorLock(boolean lock) {
        return sendCan(MODE_CARSET, FUNC_DOOR_LOCK, lock ? 0 : 1);
    }

    public static boolean setAcPower(boolean on) {
        if (on) {
            boolean ok = sendCan(MODE_HVAC, FUNC_AC_POWER, 1);
            setVhalFan(3);
            return ok;
        } else {
            boolean ok = sendCan(MODE_HVAC, FUNC_AC_POWER, 0);
            sendCan(MODE_HVAC, FUNC_AC_OFF_1, 0);
            sendCan(MODE_HVAC, FUNC_AC_OFF_2, 0);
            setVhalFan(0);
            return ok;
        }
    }

    public static boolean setAcTemp(int celsius) {
        int t = Math.max(16, Math.min(32, celsius));
        return sendCan(MODE_HVAC, FUNC_AC_TEMP, t);
    }

    public static boolean setAcWind(int level) {
        int lv = Math.max(0, Math.min(7, level));
        boolean ok = sendCan(MODE_HVAC, FUNC_AC_WIND, lv);
        setVhalFan(lv);
        return ok;
    }

    public static boolean setAcLoop(boolean inner) {
        return sendCan(MODE_HVAC, FUNC_AC_LOOP, inner ? 2 : 1);
    }

    private static void setVhalFan(int lv) {
        if (!sVhalReady || sPropMgr == null) return;
        try {
            sPropMgr.getClass()
                    .getMethod("setIntProperty", int.class, int.class, int.class)
                    .invoke(sPropMgr, PROP_HVAC_FAN, HVAC_AREA_ID, lv);
        } catch (Throwable ignored) {}
    }

    public static boolean setAvmOpen(Context c, boolean open) {
        boolean ok = sendCan(MODE_AVM, FUNC_AVM_DISP, open ? 1 : 0);
        if (open) {
            try {
                Intent svc = new Intent(ACTION_REVERSE_SVC).setPackage(PKG_REVERSE);
                c.startService(svc);
                ok = true;
            } catch (Throwable ignored) {}
        }
        return ok;
    }

    public static boolean setAvmAngle(int angle) {
        int a = Math.max(0, Math.min(5, angle));
        sendCan(MODE_AVM, FUNC_AVM_DISP, 1);
        return sendCan(MODE_AVM, FUNC_AVM_ANGLE, a);
    }

    public static String readGearLabel(Context c) {
        try {
            int g = Settings.System.getInt(c.getContentResolver(), "hk_car_gear", 1);
            switch (g) {
                case 1: return "P";
                case 2: return "R";
                case 3: return "N";
                case 4: return "D";
                case 13: return "S";
                default: return "P";
            }
        } catch (Throwable e) {
            return "P";
        }
    }

    // ---------- باز کردن اپ‌های فابریک و کنترل رسانه ----------

    public static boolean openAir(Context c) {
        try {
            Intent in = new Intent(ACTION_AIR);
            in.setClassName(PKG_CANBUS, CLS_AIR_ACTIVITY);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(in);
            return true;
        } catch (Throwable e) {
            return launchPkg(c, PKG_CANBUS, "com.android.car.hvac");
        }
    }

    public static boolean openSystemSettings(Context c) {
        try {
            Intent in = new Intent();
            in.setClassName(PKG_SETTINGS, CLS_SETTINGS);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(in);
            return true;
        } catch (Throwable e) {
            return launchPkg(c, PKG_SETTINGS, "com.android.car.settings", "com.android.settings");
        }
    }

    public static boolean openWifiSettings(Context c) {
        try {
            Intent in = new Intent(Settings.ACTION_WIFI_SETTINGS);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(in);
            return true;
        } catch (Throwable e) {
            return openSystemSettings(c);
        }
    }

    public static void openNeshan(Context c) {
        if (!launchPkg(c, "org.rajman.neshan.traffic.tehran.navigator", "ir.neshan.map")) {
            WebPanelActivity.open(c, Lang.t(c, "مسیریاب نشان", "Neshan Map"), "https://neshan.org/");
        }
    }

    public static void openTelewebion(Context c) {
        if (!launchPkg(c, "com.telewebion", "ir.telewebion.tv")) {
            WebPanelActivity.open(c, Lang.t(c, "تلوبیون", "Telewebion"), "https://telewebion.ir");
        }
    }

    public static boolean launchPkg(Context c, String... pkgs) {
        for (String p : pkgs) {
            try {
                Intent in = c.getPackageManager().getLaunchIntentForPackage(p);
                if (in != null) {
                    in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(in);
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    public static void sendMediaKey(Context c, int keyCode) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        } catch (Throwable ignored) {}
    }

    public static void adjustVolume(Context c, int dir) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {}
    }
}
