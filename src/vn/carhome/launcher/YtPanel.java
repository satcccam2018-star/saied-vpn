// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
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
 * Khung YouTube trong màn hình chính (2026-11-25, chủ xe yêu cầu thay ô Bản đồ — đã có CarPlay để xem bản đồ). App riêng
 * "vn.carhome.youtube" (module rời, tải qua Cửa hàng) vẽ giao diện + video vào Surface của TextureView này (màn hình ảo);
 * Car Home chuyển chạm và tốc độ xe (chạy > 60 km/h → chỉ phát tiếng, phủ ảnh mờ chữ Car Home). Car Home bị che: thôi vẽ, tiếng vẫn phát.
 * Hằng số giao tiếp: bản sao của vn.carhome.youtube.Link.
 */
final class YtPanel implements SidePanel {
    private static final String TAG = "CarHomeYT";
    static final String PKG = "vn.carhome.youtube";
    private static final String ACTION = "vn.carhome.youtube.LINK";
    private static final int REGISTER = 1, SURFACE = 2, SURFACE_GONE = 3, TOUCH = 4, SHOW = 5, HIDE = 6, PAUSE = 14,
            LOW_MEM = 15, UNREGISTER = 17, SPEED = 20, MEDIA = 21, FULL = 22, VOICE = 23, KEY = 24, OPEN = 25, UNDOCK = 26, FILL = 30,
            PLAY_AT = 27, NAV = 31, GEAR = 32,
            AIR = 33,     // → riutube: data power, temp (độ đặt), wind (0..8), out (ngoài trời)
            FUEL = 34,    // → riutube: data pct (% xăng), km (còn đi được, có thể NaN), est (true = Car Home tự ước)
            AIR_ADJ = 35, // ← riutube: arg1 = +1 / −1 độ (nút trên cột trái toàn màn hình)
            QUALITY = 36, // → riutube: arg1 = chất lượng mặc định (0 = tự động, hoặc 1080 / 720 / 480 / 360)
            LISTEN_MUSIC = 37; // → riutube: arg1 1 = mục Nhạc mặc định chỉ nghe
    /** 30/11: chất lượng YouTube mặc định (Cài đặt → Hiển thị). */
    static final int[] QUALITIES = {0, 1080, 720, 480, 360};
    static final String[] QUALITY_NAMES = {"Tự động", "1080p", "720p", "480p", "360p"};
    static int quality(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getInt("yt_quality", 0); }
    static void setQuality(Context c, int q) { c.getSharedPreferences("carhome", Context.MODE_PRIVATE).edit().putInt("yt_quality", q).apply(); sendQuality(c); }
    static void sendQuality(Context c) { YtPanel p = current; if (p != null) p.send(Message.obtain(null, QUALITY, quality(c), 0)); } // 30/11: chỉ dẫn rẽ + số đang vào cho 2 cột của riutube toàn màn hình
    private static final int STATE = 101, NOW = 104, CLOSE = 105, SAY = 106, DOCK = 107, DOCK_HIDE = 108;

    /** Danh sách phát lên thanh trên (DockStrip, MainActivity gán). */
    static java.util.function.Consumer<Bundle> dockListener;
    static Runnable dockHideListener;

    /** Dải trên: chủ xe bấm "đưa về" → app riutube hiện lại cột "Tiếp theo". */
    /** Công tắc "riutube: video lấp đầy khung" vừa đổi (hoặc ô vừa nối): báo app riutube. Bản riutube cũ bỏ qua tin này. */
    static void sendFill() {
        YtPanel p = current;
        if (p == null) return;
        p.send(Message.obtain(null, FILL, Features.on(Features.YT_FILL) ? 1 : 0, 0));
        p.send(Message.obtain(null, LISTEN_MUSIC, Features.on(Features.YT_MUSIC_LISTEN) ? 1 : 0, 0));
    }

    static void undock() { YtPanel p = current; if (p != null) p.send(Message.obtain(null, UNDOCK)); }

    /** Dải trên: chủ xe chạm bài thứ i của "Tiếp theo". */
    static void playAt(int i) { YtPanel p = current; if (p != null) p.send(Message.obtain(null, PLAY_AT, i, 0)); }

    private static volatile YtPanel current; // volatile: AirGuard đọc từ luồng binder
    // ---- chỉ dẫn rẽ cho riutube (ClusterNav.guide / end gọi) ----
    private static volatile android.os.Bundle navData; // null = không dẫn đường
    private static volatile int navVer;
    private int sentNavVer = -1, lastGear = -9;
    private String lastAirSig = "", lastFuelSig = "";
    /** Chỉ để thử trên máy ảo (lệnh "ytcar"): điều hoà / % xăng giả; NaN = không thử. */
    static volatile float testTemp = Float.NaN, testPct = Float.NaN;
    static volatile int testWind = 3;
    private long carAt;

    /** Xăng cho cột trái riutube (đọc ở speedTick, 10 giây / lần), đổi mới gửi. */
    private void sendFuel(float[] f) {
        if (f == null && !Float.isNaN(testPct)) f = new float[]{testPct, Float.NaN};
        float pct = f == null ? Float.NaN : f[0], km = f == null ? Float.NaN : f[1];
        boolean est = false;
        if (Float.isNaN(km) && !Float.isNaN(pct)) { // xe không báo quãng đường: ước theo bình 48 L và mức tiêu hao đo được (mặc định 8 L/100 km)
            float cons = !Float.isNaN(CarStats.avgCons) && CarStats.avgCons > 3 ? CarStats.avgCons : 8f;
            km = pct / 100f * CarStats.tankL / cons * 100f;
            est = true;
        }
        String fs = Math.round(pct) + "|" + Math.round(km / 5);
        if (!fs.equals(lastFuelSig)) {
            lastFuelSig = fs;
            Bundle fb = new Bundle(); fb.putFloat("pct", pct); fb.putFloat("km", km); fb.putBoolean("est", est);
            Message m = Message.obtain(null, FUEL); m.setData(fb); send(m);
        }
    }

    /** Nút − / + trên cột trái riutube: đặt nhiệt độ điều hoà (qua app Điều hoà của hãng, như MinAI). */
    private void adjustAir(int step) {
        BackGestureService s = BackGestureService.instance();
        CarInfo.Air a = CarInfo.air();
        if (s == null || a == null || !a.power) return;
        int target = Math.round(a.temperature) + (step > 0 ? 1 : -1);
        s.setTemperature(target);
        lastAirSig = ""; carAt = 0; // gửi lại ngay khi đọc được số mới
    }
    static void nav(int sign, int next, int dest, int remainSec, String road, String destName) {
        android.os.Bundle b = new android.os.Bundle();
        b.putInt("sign", sign); b.putInt("next", next); b.putInt("dest", dest); b.putInt("remain", remainSec);
        b.putString("road", road == null ? "" : road); b.putString("destName", destName == null ? "" : destName);
        navData = b; navVer++;
    }
    static void navEnd() { if (navData != null) { navData = null; navVer++; } }
    /** Bài đang phát (app YouTube báo), null nếu không phát. */
    static volatile String nowTitle;
    static volatile boolean nowPlaying;

    private final Context ctx;
    private final FrameLayout host;
    private final TextureView tv;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Surface surface;
    private Messenger svc;
    private boolean bound, wantShown, dark;
    private float radius = 30;
    private int lastKmh = -2;
    /** Chủ xe chạm ✕ trong ô YouTube. */
    private final Runnable onClose;
    /** Nút toàn màn hình trên video: xin vào (true) / ra (false). */
    java.util.function.Consumer<Boolean> onFullRequest;
    private volatile boolean full;
    /** 30/11 (AirBounce): khung riutube đang toàn màn hình hoặc đang phát trên màn hình chính. */
    static boolean watching() { YtPanel p = current; return p != null && (p.full || nowPlaying); }

    YtPanel(Context c, FrameLayout host, Runnable onClose) {
        ctx = c;
        this.onClose = onClose;
        this.host = host;
        host.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
        host.setClipToOutline(true);
        host.setVisibility(View.GONE);
        host.setBackgroundColor(0xFF0F1114);
        tv = new TextureView(c);
        host.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { surface = new Surface(st); sendSurface(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { sendSurface(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                send(Message.obtain(null, SURFACE_GONE));
                if (surface != null) surface.release();
                surface = null;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        tv.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) RemoteMode.userTouched(); // chạm ô: thôi chọn bằng viên bi
            Message m = Message.obtain(null, TOUCH);
            Bundle b = new Bundle();
            b.putParcelable("ev", MotionEvent.obtain(e));
            m.setData(b);
            send(m);
            return true;
        });
    }

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    @Override public void place(android.graphics.Rect r, float radiusPx) {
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

    /** Phủ kín cửa sổ Car Home, tự co giãn theo cửa sổ (chia đôi màn hình với DiPlay: kéo thanh chia tới đâu cũng khít). */
    void placeFill() {
        radius = 0;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) host.getLayoutParams();
        if (lp.leftMargin == 0 && lp.topMargin == 0 && lp.width == ViewGroup.LayoutParams.MATCH_PARENT && lp.height == ViewGroup.LayoutParams.MATCH_PARENT) return;
        lp.leftMargin = 0;
        lp.topMargin = 0;
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        host.setLayoutParams(lp);
        host.invalidateOutline();
    }

    @Override public boolean isShown() { return wantShown; }

    @Override public void show(boolean dark) {
        if (!installed(ctx)) return;
        boolean changed = this.dark != dark;
        this.dark = dark;
        current = this;
        host.setVisibility(View.VISIBLE);
        if (!wantShown) {
            wantShown = true;
            lastKmh = -2; sentNavVer = -1; lastGear = -9; lastAirSig = ""; lastFuelSig = ""; carAt = 0;
            main.post(speedTick);
        } else if (!changed) return;
        if (!bound) bind(); else sendShow();
    }

    @Override public void destroy() { hide(false); }

    @Override public void stop() { hide(true); }

    private void hide(boolean stop) {
        if (!wantShown && !bound) return;
        wantShown = false;
        main.removeCallbacks(speedTick);
        send(Message.obtain(null, HIDE, stop ? 1 : 0, 0));
        host.setVisibility(View.GONE);
        unbind();
    }

    // ---------- MinAI "phát bài A xong phát bài B" + "Gửi lên xe" từ điện thoại (2026-11-26) ----------
    private java.util.function.Consumer<String> pendingReply;
    private Message pendingMsg;

    /** Ô YouTube dùng được cho lệnh MinAI (đang để ô YouTube, app đã cài). */
    static boolean usable(Context c) {
        return !BuildConfig.LITE && installed(c)
                && !"map".equals(c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getString("side_panel", "youtube"));
    }

    /** Danh sách bài MinAI nghe được: phát bài đầu (hoặc chèn sau bài đang phát nếu after), các bài sau nối vào danh sách phát. */
    static void voice(Context c, java.util.ArrayList<String> queries, boolean after, java.util.function.Consumer<String> reply) {
        Message m = Message.obtain(null, VOICE, after ? 1 : 0, 0);
        Bundle d = new Bundle();
        d.putStringArrayList("queries", queries);
        m.setData(d);
        deliver(c, m, reply);
    }

    private static final int SEARCH = 28;
    /** riutube → Car Home: nhờ nghe ra chữ (data "pcm", arg1 = số lượt); Car Home → riutube: kết quả (data "text" / "err"). */
    private static final int STT_REQ = 109, STT = 29;

    /**
     * MinAI "cho tôi xem danh sách video …" (2026-11-26): ô YouTube CHỈ hiện kết quả tìm, chưa phát; focus = đặt khung xanh
     * vào video đầu khi tải xong (Car Home bật chế độ viên bi). false nếu ô chưa mở.
     */
    static boolean search(String q, boolean focus) {
        YtPanel p = current;
        if (p == null || !p.wantShown) return false;
        Message m = Message.obtain(null, SEARCH, focus ? 1 : 0, 0);
        Bundle d = new Bundle();
        d.putString("q", q);
        m.setData(d);
        p.pendingMsg = m;
        p.flushPending();
        return true;
    }

    /** "Gửi lên xe": link YouTube (video / danh sách phát) từ điện thoại → app YouTube phát ngay. */
    static void open(Context c, String url, java.util.function.Consumer<String> reply) {
        Message m = Message.obtain(null, OPEN);
        Bundle d = new Bundle();
        d.putString("url", url);
        m.setData(d);
        deliver(c, m, reply);
    }

    /**
     * Gửi lệnh cho app YouTube và chờ câu báo lại (SAY). Ô YouTube đang mở thì gửi qua ô; không thì nối riêng (phát nền,
     * không kéo màn hình về Car Home).
     */
    private static void deliver(Context c, Message msg, java.util.function.Consumer<String> reply) {
        YtPanel p = current;
        if (p != null && p.wantShown) { // ô đang mở (hoặc đang nối): gửi qua ô
            p.pendingReply = reply;
            p.pendingMsg = msg;
            p.flushPending();
            return;
        }
        final Context app = c.getApplicationContext();
        final Handler h = new Handler(Looper.getMainLooper());
        final ServiceConnection[] conn = new ServiceConnection[1];
        final Runnable unbind = () -> { if (conn[0] != null) { try { app.unbindService(conn[0]); } catch (RuntimeException ignored) { } conn[0] = null; } };
        final Messenger replyTo = new Messenger(new Handler(Looper.getMainLooper(), m -> {
            if (m.what == SAY) { reply.accept(m.getData().getString("text", "")); h.post(unbind); }
            return true;
        }));
        conn[0] = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder b) {
                msg.replyTo = replyTo;
                try { new Messenger(b).send(msg); } catch (RemoteException e) { reply.accept("App YouTube không trả lời."); unbind.run(); }
            }
            @Override public void onServiceDisconnected(ComponentName n) { }
        };
        try {
            if (!app.bindService(new Intent(ACTION).setPackage(PKG), conn[0], Context.BIND_AUTO_CREATE)) reply.accept("Không nối được app YouTube.");
        } catch (RuntimeException e) { reply.accept("Không nối được app YouTube."); }
        h.postDelayed(unbind, 60_000); // app YouTube tự giữ mình chạy khi đang phát
    }

    private void flushPending() {
        if (pendingMsg == null || svc == null) return;
        Message m = pendingMsg;
        pendingMsg = null;
        send(m);
    }

    /** Báo app YouTube ô đang toàn màn hình (đổi biểu tượng nút). */
    void setFull(boolean f) {
        full = f;
        send(Message.obtain(null, FULL, f ? 1 : 0, 0));
    }

    @Override public void pause(boolean on) { send(Message.obtain(null, PAUSE, on ? 1 : 0, 0)); }

    @Override public void onLowMemory() { send(Message.obtain(null, LOW_MEM)); }

    /** Phím vô lăng khi YouTube đang phát: 1 phát/dừng, 2 bài sau, 3 bài trước. */
    static boolean media(int what) {
        YtPanel p = current;
        if (p == null || p.svc == null || nowTitle == null) return false;
        p.send(Message.obtain(null, MEDIA, what, 0));
        return true;
    }

    /**
     * Tốc độ, số xe, điều hoà, xăng cho riutube (đổi mới gửi). 30/11 (chủ xe muốn số điều hoà theo kịp lúc xoay núm): đọc dịch vụ xe
     * trên LUỒNG PHỤ (MainActivity.carBg) mỗi 0,5 giây — trước đây 1 giây và đọc ngay trên luồng chính (luồng nhận chạm). Xăng 10 giây.
     */
    private volatile boolean carReading;
    private final Runnable speedTick = new Runnable() {
        @Override public void run() {
            if (!wantShown) return;
            main.postDelayed(this, 500);
            if (carReading) return; // lần đọc trước chưa xong (dịch vụ xe chậm): không chồng thêm
            long now = android.os.SystemClock.uptimeMillis();
            final boolean wantFuel = carAt == 0 || now - carAt >= 10_000;
            if (wantFuel) carAt = now;
            carReading = true;
            MainActivity.carBg().post(() -> {
                try {
                    int k = CarInfo.testSpeed >= 0 ? CarInfo.testSpeed : CarInfo.speedKmh(); // testSpeed: thử trên máy ảo
                    int g = CarInfo.gear();
                    CarInfo.Air a = CarInfo.air();
                    float[] f = wantFuel ? CarInfo.fuel() : null;
                    main.post(() -> applyCar(k, g, a, wantFuel, f));
                } catch (Throwable e) {
                    android.util.Log.w("CarHomeCan", "đọc xe cho riutube lỗi: " + e);
                } finally { carReading = false; }
            });
        }
    };

    /** Kết quả đọc xe (luồng chính): gửi riutube phần nào đổi. */
    private void applyCar(int k, int g, CarInfo.Air a0, boolean gotFuel, float[] f) {
        if (!wantShown) return;
        int kmh = k != CarInfo.UNKNOWN && k >= 0 && k < 250 ? k : -1;
        if (kmh != lastKmh && svc != null) { lastKmh = kmh; send(Message.obtain(null, SPEED, kmh, 0)); }
        if (g == CarInfo.UNKNOWN) g = MainActivity.debugGear; // máy ảo: lệnh thử fakegear
        if (g != lastGear && svc != null) { lastGear = g; send(Message.obtain(null, GEAR, g, 0)); }
        if (watching()) AirBounce.mark();
        if (a0 == null && !Float.isNaN(testTemp)) { a0 = new CarInfo.Air(); a0.power = testTemp > 0; a0.temperature = testTemp; a0.windSpeed = testWind; } // máy ảo: lệnh ytcar
        final CarInfo.Air a = a0;
        String as = a == null ? "-" : a.power + "|" + a.temperature + "|" + a.windSpeed + "|" + Math.round(a.outsideTemp);
        if (!as.equals(lastAirSig)) {
            lastAirSig = as;
            Bundle ab = new Bundle();
            if (a != null) { ab.putBoolean("power", a.power); ab.putFloat("temp", a.temperature); ab.putInt("wind", a.windSpeed); ab.putFloat("out", a.outsideTemp); }
            Message m = Message.obtain(null, AIR, a != null ? 1 : 0, 0); m.setData(ab); send(m);
        }
        if (gotFuel) sendFuel(f);
        int v = navVer;
        if (v != sentNavVer && svc != null) {
            sentNavVer = v;
            android.os.Bundle nb = navData;
            Message m = Message.obtain(null, NAV, nb != null ? 1 : 0, 0);
            if (nb != null) m.setData(nb);
            send(m);
        }
    }

    // ---------- nối app YouTube ----------
    private void bind() {
        try {
            bound = ctx.bindService(new Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) { Log.w(TAG, "không nối được app YouTube: " + e); }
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
            send(Message.obtain(null, QUALITY, quality(ctx), 0));
            send(Message.obtain(null, LISTEN_MUSIC, Features.on(ctx, Features.YT_MUSIC_LISTEN) ? 1 : 0, 0));
            lastKmh = -2; sentNavVer = -1; lastGear = -9; lastAirSig = ""; lastFuelSig = ""; carAt = 0;
            sendSurface();
            if (wantShown) sendShow();
            send(Message.obtain(null, FULL, full ? 1 : 0, 0));
            flushPending(); // lệnh MinAI / gửi lên xe đến lúc ô đang nối
        }
        @Override public void onServiceDisconnected(ComponentName n) { svc = null; Log.w(TAG, "app YouTube dừng đột ngột"); }
        @Override public void onBindingDied(ComponentName n) {
            Log.w(TAG, "app YouTube vừa cài lại: nối lại");
            unbind();
            if (wantShown) main.postDelayed(() -> { if (wantShown && !bound) bind(); }, 800);
        }
    };

    private final Messenger me = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message m) {
            if (m.what == CLOSE) { if (onClose != null) onClose.run(); return; }
            if (m.what == STT_REQ) { sttForYoutube(m.arg1, m.getData().getByteArray("pcm")); return; }
            if (m.what == SAY) { java.util.function.Consumer<String> r = pendingReply; pendingReply = null; if (r != null) r.accept(m.getData().getString("text", "")); return; }
            if (m.what == FULL) { if (onFullRequest != null) onFullRequest.accept(m.arg1 == 1); return; }
            if (m.what == AIR_ADJ) { adjustAir(m.arg1); return; }
            if (m.what == DOCK) { if (dockListener != null) dockListener.accept(m.getData()); return; }
            if (m.what == DOCK_HIDE) { if (dockHideListener != null) dockHideListener.run(); return; }
            if (m.what == NOW) {
                Bundle b = m.getData();
                nowTitle = b.getString("title");
                nowPlaying = b.getBoolean("playing");
            }
        }
    });

    /**
     * Nút micro trong ô tìm của riutube (2026-11-27, chủ xe duyệt): riutube tự thu âm, nhờ Car Home gửi máy chủ MinAI nghe ra
     * chữ (mã xe chỉ Car Home giữ). CHỈ lấy câu chữ "you" — không chạy lệnh nào máy chủ trả về, không mở MinAI, không đọc trả
     * lời. Máy chủ lỗi / chưa nhập mã xe: báo "err" ngay để riutube chuyển sang bộ nghe offline (Vosk) của nó.
     */
    private void sttForYoutube(final int id, final byte[] pcm) {
        if (pcm == null || pcm.length == 0 || !MinAiServer.configured(ctx)) { sendStt(id, null, "no_server"); return; }
        new Thread(() -> {
            String text = null, err = null;
            try {
                org.json.JSONObject c = new org.json.JSONObject().put("mode", "stt_only").put("source", "riutube_search");
                MinAiServer.Reply r = MinAiServer.voice(ctx, pcm, c);
                if (r.ok && !r.you.trim().isEmpty()) text = r.you.trim();
                else err = r.error == null || r.error.isEmpty() ? "empty" : r.error;
            } catch (Exception e) {
                err = e.getClass().getSimpleName();
            }
            Log.i(TAG, "nghe hộ riutube: " + (text != null ? "được " + text.length() + " chữ" : "lỗi " + err));
            final String ft = text, fe = err;
            main.post(() -> sendStt(id, ft, fe));
        }, "CarHomeYtStt").start();
    }

    private void sendStt(int id, String text, String err) {
        Message m = Message.obtain(null, STT, id, 0);
        Bundle b = new Bundle();
        b.putString("text", text);
        b.putString("err", err);
        m.setData(b);
        send(m);
    }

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

    /** Phím viên bi vô lăng (KeyEvent.KEYCODE_DPAD_* / BACK) → ô YouTube chọn mục, vẽ khung xanh. */
    static void key(int keyCode) {
        YtPanel p = current;
        if (p != null) p.send(Message.obtain(null, KEY, keyCode, 0));
    }

    private void sendShow() {
        Message m = Message.obtain(null, SHOW);
        Bundle b = new Bundle();
        b.putBoolean("dark", dark);
        b.putInt("accent", Theme.current(ctx).accent); // khung xanh FocusRing cùng màu nhấn theme
        b.putBoolean("fill", Features.on(ctx, Features.YT_FILL)); // video lấp đầy khung (công tắc Cài đặt → Hiển thị)
        m.setData(b);
        send(m);
    }
}
