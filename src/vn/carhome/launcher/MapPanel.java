// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/**
 * Khung Bản đồ trong màn hình chính. Từ 2026-11-25 (chủ xe yêu cầu, module rời) bản đồ là APP RIÊNG "vn.carhome.map"
 * (MapLibre ~8 MB không còn nằm trong Car Home). Lớp này giữ nguyên các hàm cũ cho phần còn lại của Car Home, nhưng chỉ:
 *  - đưa Surface của một TextureView (đúng chỗ thẻ nhạc) sang app Bản đồ — app đó vẽ bản đồ vào Surface qua màn hình ảo;
 *  - chuyển chạm, vị trí xe (GPS USB), tốc độ, trạng thái dẫn đường, tuyến MinAI sang app Bản đồ;
 *  - nhận lại: bản đồ sẵn sàng, chủ xe chạm thẻ tuyến (dừng dẫn đường), bật/tắt âm báo trên bảng âm thanh.
 * Dẫn đường (NavGuide), thẻ chỉ dẫn (NavBanner), đồng hồ táp-lô (ClusterNav), GPS (UsbGps) vẫn ở Car Home: chưa cài app
 * Bản đồ thì dẫn đường bằng thẻ + đồng hồ vẫn chạy.
 */
final class MapPanel implements SidePanel {
    private static final String TAG = "CarHomeMap";
    static final String PKG = "vn.carhome.map";
    // = vn.carhome.map.Link
    private static final String ACTION = "vn.carhome.map.LINK";
    private static final int REGISTER = 1, SURFACE = 2, SURFACE_GONE = 3, TOUCH = 4, SHOW = 5, HIDE = 6, LOC = 7, NAV = 8,
            ROUTE = 9, CLEAR_ROUTE = 10, ZOOM = 11, RECENTER = 12, DEMO = 13, PAUSE = 14, LOW_MEM = 15, PREFS = 16,
            UNREGISTER = 17;
    private static final int STATE = 101, STOP_NAV = 102, SET_PREF = 103;

    /** Chỉ để thử trên máy ảo: kiểu bản đồ ẢNH giống trên xe. */
    static volatile boolean rasterTest;

    private static MapPanel current;
    /** Tuyến đang có (gửi lại mỗi lần bản đồ dựng lại); overview: lần gửi đầu là tuyến mới → xem toàn tuyến. */
    private static org.json.JSONObject currentRoute;
    private static boolean routeOverview, routeSent;

    private final Context ctx;
    private final FrameLayout host;
    private final TextureView tv;
    private Surface surface;
    private Messenger svc;
    private boolean bound, wantShown, ready, dark, paused;
    private float radius = 30;

    MapPanel(Context c, FrameLayout host) {
        ctx = c;
        this.host = host;
        host.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
        host.setClipToOutline(true);
        host.setVisibility(View.GONE);
        host.setBackgroundColor(0xFF1B1E23); // nền trong lúc app Bản đồ dựng
        tv = new TextureView(c);
        host.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { surface = new Surface(st); sendSurface(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { sendSurface(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                send(Message.obtain(null, SURFACE_GONE));
                if (surface != null) surface.release();
                surface = null;
                ready = false;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        tv.setOnTouchListener((v, e) -> {
            Message m = Message.obtain(null, TOUCH);
            Bundle b = new Bundle();
            b.putParcelable("ev", MotionEvent.obtain(e)); // toạ độ trong khung = toạ độ màn hình ảo của app Bản đồ
            m.setData(b);
            send(m);
            return true;
        });
    }

    /** App Bản đồ đã cài chưa. */
    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** Đặt vị trí / bo góc (điểm ảnh, so với vùng nội dung của cửa sổ). */
    public void place(android.graphics.Rect r, float radiusPx) {
        radius = radiusPx;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) host.getLayoutParams();
        if (lp.leftMargin == r.left && lp.topMargin == r.top && lp.width == r.width() && lp.height == r.height()) return;
        lp.leftMargin = r.left;
        lp.topMargin = r.top;
        lp.width = r.width();
        lp.height = r.height();
        host.setLayoutParams(lp);
        host.invalidateOutline();
    }

    public boolean isShown() { return wantShown; }

    /** Hiện bản đồ. dark: giao diện tối. */
    public void show(boolean dark) {
        if (!installed(ctx)) return;
        boolean changed = this.dark != dark;
        this.dark = dark;
        current = this;
        host.setVisibility(View.VISIBLE);
        if (!wantShown) {
            wantShown = true;
            UsbGps.addListener(gpsListener);
            NavGuide.addListener(navListener);
        } else if (!changed) return;
        if (!bound) bind(); else sendShow();
    }

    /** Huỷ bản đồ, trả bộ nhớ (app Bản đồ huỷ MapView; thôi nối thì Android dọn được cả tiến trình). */
    public void destroy() {
        if (!wantShown && !bound) return;
        wantShown = false;
        ready = false;
        UsbGps.removeListener(gpsListener);
        NavGuide.removeListener(navListener);
        send(Message.obtain(null, HIDE));
        host.setVisibility(View.GONE);
        unbind();
    }

    /** Màn chào Sport đang phủ: app Bản đồ ngừng vẽ để nhường chip cho video. */
    public void pause(boolean on) {
        paused = on;
        send(Message.obtain(null, PAUSE, on ? 1 : 0, 0));
    }

    public void onLowMemory() { send(Message.obtain(null, LOW_MEM)); }

    // ---------- nối app Bản đồ ----------
    private void bind() {
        try {
            bound = ctx.bindService(new Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) { Log.w(TAG, "không nối được app Bản đồ: " + e); }
    }

    private void unbind() {
        if (!bound) return;
        send(Message.obtain(null, UNREGISTER));
        try { ctx.unbindService(conn); } catch (RuntimeException ignored) { }
        bound = false;
        svc = null;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            svc = new Messenger(b);
            send(Message.obtain(null, REGISTER));
            sendPrefs();
            if (paused) send(Message.obtain(null, PAUSE, 1, 0));
            sendSurface();
            if (wantShown) sendShow();
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            svc = null;
            ready = false;
            Log.w(TAG, "app Bản đồ dừng đột ngột"); // Android tự dựng lại dịch vụ và gọi onServiceConnected
        }
        @Override public void onBindingDied(ComponentName n) { // app Bản đồ vừa được cài lại / cập nhật: nối lại
            Log.w(TAG, "app Bản đồ vừa cài lại: nối lại");
            unbind();
            ready = false;
            if (wantShown) new Handler(Looper.getMainLooper()).postDelayed(() -> { if (wantShown && !bound) bind(); }, 800);
        }
    };

    private final Messenger me = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message m) {
            switch (m.what) {
                case STATE:
                    ready = m.arg1 == 1;
                    if (ready) { sendRoute(); sendNav(LOC); } // tuyến trước, rồi vị trí (để cắt ngay phần tuyến đã đi)
                    break;
                case STOP_NAV: // chạm thẻ tuyến trên bản đồ
                    currentRoute = null;
                    NavGuide.stop();
                    break;
                case SET_PREF: {
                    Bundle b = m.getData();
                    String k = b.getString("key");
                    if ("speed_voice".equals(k) || "nav_voice".equals(k))
                        ctx.getSharedPreferences("carhome", Context.MODE_PRIVATE).edit().putBoolean(k, b.getBoolean("on")).apply();
                    break;
                }
                default:
                    break;
            }
        }
    });

    private void send(Message m) {
        if (svc == null) return;
        m.replyTo = me;
        try { svc.send(m); } catch (RemoteException e) { svc = null; }
    }

    private void sendSurface() {
        if (surface == null || svc == null || tv.getWidth() == 0) return;
        Message m = Message.obtain(null, SURFACE);
        Bundle b = new Bundle();
        b.putParcelable("surface", surface);
        b.putInt("w", tv.getWidth());
        b.putInt("h", tv.getHeight());
        b.putInt("dpi", ctx.getResources().getDisplayMetrics().densityDpi);
        m.setData(b);
        send(m);
    }

    private void sendShow() {
        Message m = Message.obtain(null, SHOW);
        Bundle b = new Bundle();
        b.putBoolean("dark", dark);
        b.putString("base", MinAiServer.base(ctx));
        b.putString("token", MinAiServer.token(ctx)); // chỉ app cùng khoá ký nối được (quyền signature)
        b.putBoolean("raster", rasterTest);
        m.setData(b);
        send(m);
    }

    private void sendPrefs() {
        android.content.SharedPreferences sp = ctx.getSharedPreferences("carhome", Context.MODE_PRIVATE);
        Message m = Message.obtain(null, PREFS);
        Bundle b = new Bundle();
        b.putBoolean("speed_voice", sp.getBoolean("speed_voice", true));
        b.putBoolean("nav_voice", sp.getBoolean("nav_voice", true));
        m.setData(b);
        send(m);
    }

    /** Trạng thái dẫn đường (+ vị trí xe nếu what = LOC). */
    private void sendNav(int what) {
        if (!ready) return;
        Message m = Message.obtain(null, what);
        Bundle b = new Bundle();
        b.putBoolean("active", NavGuide.active());
        b.putBoolean("started", NavGuide.started());
        b.putBoolean("offRoute", NavGuide.offRoute);
        b.putInt("nextSign", NavGuide.nextSign);
        b.putDouble("nextDist", NavGuide.nextDist);
        b.putDouble("offMeters", NavGuide.offMeters);
        b.putDouble("snapLat", NavGuide.snapLat);
        b.putDouble("snapLon", NavGuide.snapLon);
        b.putDouble("prog", NavGuide.progress); // mét đã đi trên tuyến: app Bản đồ xoá phần tuyến đã qua (mục D)
        if (what == LOC) {
            Location l = UsbGps.last;
            if (l == null) what = NAV;
            else {
                Heading.update(l, -1);
                b.putParcelable("loc", Heading.apply(l)); // hướng đã làm mượt (mục B): bản đồ không xoay loạn khi chậm / rẽ
                int can = CarInfo.speedKmh();
                b.putInt("kmh", CarInfo.testSpeed >= 0 ? CarInfo.testSpeed
                        : can != CarInfo.UNKNOWN && can >= 0 && can < 250 ? can : -1);
            }
            m.what = what;
        }
        m.setData(b);
        send(m);
    }

    private void sendRoute() {
        org.json.JSONObject r = currentRoute;
        if (!ready || r == null) return;
        Message m = Message.obtain(null, ROUTE);
        Bundle b = new Bundle();
        b.putString("json", r.toString());
        b.putBoolean("overview", routeOverview && !routeSent);
        m.setData(b);
        send(m);
        routeSent = true;
    }

    private final UsbGps.Listener gpsListener = l -> sendNav(LOC);
    private final NavGuide.Listener navListener = () -> sendNav(NAV);

    // ---------- hàm cũ dùng ở nơi khác trong Car Home ----------
    /** Vẽ tuyến MinAI trả về. overview: tuyến mới → xem toàn tuyến 8 giây. */
    static void showRoute(org.json.JSONObject r, boolean overview) {
        currentRoute = r;
        routeOverview = overview;
        routeSent = false;
        MapPanel p = current;
        if (p != null) p.sendRoute();
    }

    /** Có tuyến chờ và bản đồ đã sẵn sàng: vẽ ngay. */
    static void drawIfReady() {
        MapPanel p = current;
        if (p != null && !routeSent) p.sendRoute();
    }

    /** Phóng to (+1) / thu nhỏ (-1) — phím vô lăng. */
    static boolean zoom(int dir) {
        MapPanel p = current;
        if (p == null || !p.ready) return false;
        p.send(Message.obtain(null, ZOOM, dir, 0));
        return true;
    }

    static void recenter() { MapPanel p = current; if (p != null) p.send(Message.obtain(null, RECENTER)); }

    static boolean active() { MapPanel p = current; return p != null && p.wantShown && p.svc != null; }

    static void demoRoute() { MapPanel p = current; if (p != null) p.send(Message.obtain(null, DEMO)); }

    /** Chạm ✕ trên thẻ dẫn đường: dừng dẫn đường, bỏ tuyến. */
    static void stopNavigation() {
        currentRoute = null;
        NavGuide.stop();
        MapPanel p = current;
        if (p != null) p.send(Message.obtain(null, CLEAR_ROUTE));
    }

    /** NavGuide báo đã đến nơi: bỏ tuyến trên bản đồ. */
    static void onArrived(org.json.JSONObject r) {
        if (currentRoute != r) return;
        currentRoute = null;
        MapPanel p = current;
        if (p != null) p.send(Message.obtain(null, CLEAR_ROUTE));
    }
}
