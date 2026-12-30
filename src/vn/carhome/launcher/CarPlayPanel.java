// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Matrix;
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
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/**
 * Khung CarPlay trong Car Home (2026-11-24, chủ xe yêu cầu): app riêng "CarPlay" (vn.carhome.carplay) nhận CarPlay từ
 * hộp Carlinkit CPC200 cắm USB; hình CarPlay hiện ĐÚNG CHỖ lưới ô bên phải, chạm điều khiển được.
 * 2026-11-25: KHÔNG tự hiện khi cắm hộp — chỉ hiện khi chủ xe chạm biểu tượng CarPlay (menu Ứng dụng → open()).
 * Đóng: bấm biểu tượng "về xe" trong CarPlay (app CarPlay gửi HOST_UI), rút hộp, hoặc chạm khung lúc chưa có hình.
 *
 * Car Home không giải mã gì: chỉ đưa Surface của TextureView sang app CarPlay (qua Messenger) và chuyển chạm. Không
 * cài app CarPlay thì lớp này không làm gì. Hằng số giao tiếp: bản sao của vn.carhome.carplay.Link.
 */
final class CarPlayPanel {
    interface Host { void onCarPlay(boolean open, String msg); }

    private static final String TAG = "CarHomeCarPlay";
    // Gần như trong suốt nhưng KHÁC 0: view trong suốt hẳn thì Android không vẽ → không báo có khung hình mới
    private static final float HIDDEN = 0.01f;
    static final String PKG = "vn.carhome.carplay";
    // = vn.carhome.carplay.Link
    private static final String ACTION_BIND = "vn.carhome.carplay.LINK";
    /** 0.66 (02/12, chủ xe: "Android Auto cũng có 3 dạng cửa sổ như CarPlay"): app Android Auto riêng, cùng hợp đồng nối. */
    static final String AA_PKG = "vn.carhome.aa";
    private static final String AA_ACTION = "vn.carhome.aa.LINK";
    /** Đang nối tới app nào (CarPlay hay Android Auto). */
    private String pkg = PKG, action = ACTION_BIND, label = "CarPlay";
    /** Android Auto: cỡ khung hình đầy đủ (giao diện ở góc trên trái, phần thừa bên phải / dưới phải cắt bỏ). */
    private int cw, ch;

    boolean isAndroidAuto() { return AA_PKG.equals(pkg); }

    /** Chọn nguồn cho khung: false = CarPlay (hộp CPC200), true = Android Auto. Đổi nguồn thì tắt nguồn cũ và nối nguồn mới. */
    void setAndroidAuto(boolean aa) {
        if (aa == isAndroidAuto()) return;
        if (svc != null) send(Message.obtain(null, POWER, 0, 0));
        boolean wasOpen = userOpen;
        userOpen = false;
        unbind();
        pkg = aa ? AA_PKG : PKG;
        action = aa ? AA_ACTION : ACTION_BIND;
        label = aa ? "Android Auto" : "CarPlay";
        cw = ch = 0; vw = vh = 0; streaming = false; state = -1; gotFrame = false;
        msg = "Đang nối " + label + "…";
        Log.i(TAG, "nguồn khung: " + label + (wasOpen ? " (đang mở)" : ""));
        update();
    }

    static boolean aaInstalled(Context c) {
        try { c.getPackageManager().getPackageInfo(AA_PKG, 0); return true; } catch (Exception e) { return false; }
    }
    private static final int REGISTER = 1, SURFACE = 2, SURFACE_GONE = 3, TOUCH = 4, KEY = 5, PANEL = 6, NIGHT = 7, UNREGISTER = 8, POWER = 9, ZOOM = 10,
            MODE = 11; // app CarPlay 0.11: arg1 0 = CarPlay, 1 = phản chiếu màn hình iPhone

    /** Phản chiếu iPhone qua hộp (27/11, chủ xe: "lần trước dùng phần mềm của hộp thì chiếu được"): true = khung hiện màn hình iPhone. */
    private boolean mirror;

    /** Chọn CarPlay hay phản chiếu (gọi trước open()). Đổi chế độ thì app CarPlay mở lại hộp. */
    void setMirror(boolean m) {
        mirror = m;
        send(Message.obtain(null, MODE, m ? 1 : 0, 0));
    }

    boolean mirror() { return mirror; }
    private static final int STATE = 101, HOST_UI = 102, NAV = 103, ST_NO_BOX = 0, ST_STREAMING = 2;
    private static final int T_DOWN = 0, T_MOVE = 1, T_UP = 2;

    private final Context ctx;
    private final Host host;
    private final FrameLayout frame;
    private final TextureView tv;
    private Messenger svc;
    private boolean bound, streaming, attached, wantSurface, userOpen, gotFrame;
    private int state = -1;
    private String msg = "Đang nối CarPlay…";
    private Surface surface;
    private int vw, vh, panelW, panelH;
    private float radius;
    private int night = -1;

    private final Messenger me = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message m) {
            if (m.what == HOST_UI) { Log.i(TAG, "bấm \"về xe\" trong CarPlay"); close(); return; }
            if (m.what == NAV) { CarPlayNav.onJson(m.getData().getString("json")); return; } // chỉ dẫn rẽ bản đồ iPhone → đồng hồ
            if (m.what != STATE) return;
            Bundle b = m.getData();
            int w = b.getInt("w"), h = b.getInt("h"), fw = b.getInt("cw"), fh = b.getInt("ch");
            if (w > 0 && h > 0 && (w != vw || h != vh || fw != cw || fh != ch)) { vw = w; vh = h; cw = fw; ch = fh; fit(); }
            int old = state;
            state = m.arg1;
            String t = b.getString("msg", "");
            msg = t;
            boolean s = state == ST_STREAMING;
            if (s != streaming) {
                streaming = s;
                Log.i(TAG, s ? "CarPlay bắt đầu chiếu" : "CarPlay ngừng chiếu");
            }
            if (userOpen && old == ST_STREAMING && state == ST_NO_BOX) userOpen = false; // rút hộp: đóng khung
            update();
        }
    });

    // ---------- Lấy mẫu hình chỉ dẫn rẽ CarPlay (27/11, "để sau" mục 2 — bước đầu) ----------
    /**
     * Hộp CPC200 (fw 2024.09.03) không gửi chỉ dẫn rẽ dạng chữ → định đọc mũi tên + số mét TỪ HÌNH CarPlay rồi đưa lên đồng hồ.
     * Bước đầu: khi bật (lệnh thử "cpsnap"), mỗi 2 giây lưu một ảnh nhỏ (480 px, JPEG) của khung CarPlay đang chiếu vào
     * Android/data/vn.carhome.launcher/files/cp-mau/ (tối đa 400 ảnh ≈ 10 MB, đầy thì xoá ảnh cũ nhất) để lấy mẫu mũi tên.
     * Mặc định TẮT; tự tắt sau 30 phút. Chạy trên luồng chính nhưng getBitmap nhỏ (~5 ms), nén JPEG ở luồng phụ.
     */
    static volatile long sampleUntil;
    private final Handler sampleH = new Handler(Looper.getMainLooper());
    private final Runnable sampleTick = new Runnable() {
        @Override public void run() {
            sampleH.postDelayed(this, 2000);
            if (android.os.SystemClock.uptimeMillis() > sampleUntil || !streaming || !tv.isAvailable() || tv.getWidth() <= 0) return;
            final android.graphics.Bitmap bm;
            try { bm = tv.getBitmap(480, Math.max(1, 480 * tv.getHeight() / tv.getWidth())); } catch (RuntimeException e) { return; }
            if (bm == null) return;
            new Thread(() -> {
                try {
                    java.io.File dir = new java.io.File(ctx.getExternalFilesDir(null), "cp-mau");
                    if (!dir.isDirectory() && !dir.mkdirs()) return;
                    java.io.File[] old = dir.listFiles();
                    if (old != null && old.length >= 400) {
                        java.util.Arrays.sort(old, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
                        for (int i = 0; i <= old.length - 400; i++) old[i].delete();
                    }
                    String name = new java.text.SimpleDateFormat("MMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".jpg";
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, name))) {
                        bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, o);
                    }
                } catch (Exception e) {
                    android.util.Log.w("CarHomeCpMau", "lưu ảnh mẫu lỗi: " + e);
                } finally { bm.recycle(); }
            }, "CarHomeCpMau").start();
        }
    };

    void stopSampling() { sampleH.removeCallbacks(sampleTick); }

    CarPlayPanel(Context c, FrameLayout frame, Host h) {
        ctx = c;
        sampleH.postDelayed(sampleTick, 2000);
        host = h;
        this.frame = frame;
        frame.setVisibility(View.GONE);
        tv = new TextureView(c);
        tv.setAlpha(HIDDEN);
        tv.setOpaque(false);
        frame.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); } // bo đủ 4 góc (mục H)
        });
        frame.setClipToOutline(true);
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                surface = new Surface(st);
                fit();
                syncSurface();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { fit(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                send(Message.obtain(null, SURFACE_GONE));
                if (surface != null) surface.release();
                surface = null;
                attached = false;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
                if (!gotFrame && attached) { gotFrame = true; update(); } // khung hình đầu tiên đã tới: mới cho hiện
            }
        });
        tv.setOnTouchListener(this::touch);
    }

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** Gắn vào dịch vụ của app CarPlay (nếu đã cài). */
    void bind() {
        // app CarPlay vừa được cài lại (mối nối cũ đã chết): nối lại. Chỉ khi đã chờ > 5 giây — trước đây gọi bind() đúng lúc đang nối
        // (chưa có svc) cũng gỡ ra gắn lại → dịch vụ CarPlay bị huỷ, hộp đóng rồi mở lại (2026-11-27)
        if (bound && svc == null && android.os.SystemClock.uptimeMillis() - boundAt > 5000) unbind();
        if (bound || !(isAndroidAuto() ? aaInstalled(ctx) : installed(ctx))) return;
        try {
            boundAt = android.os.SystemClock.uptimeMillis();
            bound = ctx.bindService(new Intent(action).setPackage(pkg), conn, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) { Log.w(TAG, "không gắn được app " + label + ": " + e); }
    }

    private long boundAt;

    void unbind() {
        if (!bound) return;
        send(Message.obtain(null, UNREGISTER));
        try { ctx.unbindService(conn); } catch (RuntimeException ignored) {}
        bound = false;
        svc = null;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            svc = new Messenger(b);
            send(Message.obtain(null, REGISTER));
            sentW = sentH = 0;
            sendPanel();
            if (night >= 0) send(Message.obtain(null, NIGHT, night, 0));
            send(Message.obtain(null, MODE, mirror ? 1 : 0, 0));
            if (userOpen) send(Message.obtain(null, POWER, 1, 0));
            attached = false;
            syncSurface();
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            svc = null;
            attached = false;
            streaming = false;
            state = -1;
            msg = "App " + label + " vừa dừng, đang nối lại…";
            update();
        }
    };

    /** Car Home hiện (true) / bị che (false): bị che thì nhả chỗ vẽ để bộ giải mã nghỉ. */
    void setVisible(boolean v) {
        wantSurface = v;
        syncSurface();
    }

    /** Đặt khung theo HomeView.carPlayRect(). */
    void place(android.graphics.Rect r, float rad) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) frame.getLayoutParams();
        radius = rad;
        if (lp.leftMargin != r.left || lp.topMargin != r.top || lp.width != r.width() || lp.height != r.height()) {
            lp.leftMargin = r.left;
            lp.topMargin = r.top;
            lp.width = r.width();
            lp.height = r.height();
            frame.setLayoutParams(lp);
            frame.invalidateOutline();
        }
        panelW = r.width();
        panelH = r.height();
        sendPanel();
    }

    /**
     * Báo cỡ khung cho app CarPlay — CHỈ khi khung đang mở (26/11, lỗi trên xe): khung đóng thì Car Home tính khung theo
     * kiểu "CarPlay bên phải" (cao 634) còn mở thì "bên trái" (cao 606) → mỗi lần đóng / mở hộp phải khởi động lại 2 lần,
     * lần thứ hai iPhone không nối lại được (đứng "Đang mở CarPlay…").
     */
    private void sendPanel() {
        if (!userOpen || panelW <= 0 || (panelW == sentW && panelH == sentH) || svc == null) return;
        sentW = panelW;
        sentH = panelH;
        send(Message.obtain(null, PANEL, panelW, panelH));
    }

    private int sentW, sentH;

    /** Giao diện tối → CarPlay chế độ đêm. */
    void setNight(boolean n) {
        int v = n ? 1 : 0;
        if (v == night) return;
        night = v;
        send(Message.obtain(null, NIGHT, v, 0));
    }

    boolean streaming() { return streaming; }

    /**
     * Gửi một lệnh phím cho hộp CarPlay (Proto.CMD_* của app CarPlay: 200 Home, 5 Siri, 300 nghe máy, 301 từ chối, 100/101
     * xoay núm trái/phải, 104/105 nhấn/nhả núm, 106 quay lại). Trả false nếu chưa nối được app CarPlay.
     */
    boolean key(int cmd) {
        if (svc == null) { bind(); return false; }
        send(Message.obtain(null, KEY, cmd, 0));
        return true;
    }

    /** Thu phóng bản đồ CarPlay: dir +1 phóng to / -1 thu nhỏ; method 1 chạm đúp / chạm 2 ngón, 2 mở / chụm 2 ngón (cần CarPlay 0.6). */
    boolean zoom(int dir, int method) {
        if (!userOpen || !streaming()) return false;
        send(Message.obtain(null, ZOOM, dir, method));
        return true;
    }


    /** Đang hiện hình CarPlay ĐÚNG cỡ khung hiện tại (sau khi kéo đổi cỡ: hộp đã nối lại với cỡ mới). */
    boolean showingPanelSize() {
        return userOpen && streaming && gotFrame && Math.abs(vw - (panelW & ~1)) <= Math.max(2, panelW * 0.05f) && Math.abs(vh - (panelH & ~1)) <= Math.max(2, panelH * 0.05f); // CarPlay 0.4: lệch ≤ 5 % không mở lại hộp
    }

    /** Lời trạng thái mới nhất của app CarPlay (vd "Hộp đã sẵn sàng, chờ iPhone…"), null nếu đang có hình. */
    String message() { return userOpen && streaming && gotFrame ? null : streaming ? "Đang mở " + label + "…" : (msg == null || msg.isEmpty() ? null : msg); }

    boolean isOpen() { return userOpen; }

    /** Chủ xe chạm biểu tượng CarPlay: hiện khung (có hình thì hiện hình, chưa có thì hiện lời nhắc). */
    void open() {
        bind();
        send(Message.obtain(null, POWER, 1, 0)); // app CarPlay 0.5: bật lại hộp nếu chủ xe đã tắt
        if (userOpen) return;
        userOpen = true;
        Log.i(TAG, "mở khung CarPlay");
        update();
    }

    /**
     * Chủ xe TẮT CarPlay (nút ✕, "tắt CarPlay", chạm khung chưa có hình) — 26/11: trước đây chỉ ẩn khung, iPhone vẫn báo đang
     * phát qua CarPlay. Giờ báo app CarPlay đóng hộp: iPhone thôi CarPlay, nhạc về iPhone. Mở lại khung: iPhone nối lại vài giây.
     * (Bấm "về xe" trong CarPlay thì chỉ ẩn khung — close().)
     */
    void turnOff() {
        close();
        send(Message.obtain(null, POWER, 0, 0));
    }

    void close() {
        if (!userOpen) return;
        userOpen = false;
        Log.i(TAG, "đóng khung CarPlay");
        update();
    }

    private void update() {
        frame.setVisibility(userOpen ? View.VISIBLE : View.GONE);
        syncSurface();
        boolean show = userOpen && streaming && gotFrame;
        tv.setAlpha(show ? 1f : HIDDEN); // chưa có hình: để lộ nền + lời nhắc của HomeView (không lóe khung trống)
        host.onCarPlay(userOpen, show ? null : streaming ? "Đang mở " + label + "…" : msg);
    }

    private void syncSurface() {
        boolean want = wantSurface && userOpen && streaming && surface != null && svc != null;
        if (want == attached) return;
        attached = want;
        gotFrame = false;
        if (want) {
            Message m = Message.obtain(null, SURFACE);
            Bundle b = new Bundle();
            b.putParcelable("surface", surface);
            m.setData(b);
            send(m);
        } else {
            send(Message.obtain(null, SURFACE_GONE));
        }
    }

    private void send(Message m) {
        if (svc == null) return;
        m.replyTo = me;
        try { svc.send(m); } catch (RemoteException e) { svc = null; }
    }

    /** Hình khác tỉ lệ khung: co vào giữa (không méo). Android Auto: chỉ lấy phần giao diện vw x vh ở góc trên trái khung hình cw x ch. */
    private void fit() {
        int w = tv.getWidth(), h = tv.getHeight();
        if (w == 0 || h == 0 || vw <= 0 || vh <= 0) return;
        if (cw > 0 && ch > 0) { // TextureView kéo cả khung hình cw x ch vào w x h → phóng thêm cw/vw, ch/vh từ góc trên trái
            Matrix mx = new Matrix();
            mx.setScale(cw / (float) vw, ch / (float) vh, 0, 0);
            tv.setTransform(mx);
            return;
        }
        float k = Math.min(w / (float) vw, h / (float) vh);
        Matrix mx = new Matrix();
        mx.setScale(vw * k / w, vh * k / h, w / 2f, h / 2f);
        tv.setTransform(mx);
    }

    private boolean touch(View v, MotionEvent e) {
        if (!streaming) { // chưa có hình: chạm để đóng khung
            if (e.getActionMasked() == MotionEvent.ACTION_UP) turnOff();
            return true;
        }
        int w = v.getWidth(), h = v.getHeight();
        if (w == 0 || h == 0) return true;
        float dw = w, dh = h, ox = 0, oy = 0;
        if (vw > 0 && vh > 0 && !(cw > 0 && ch > 0)) { // Android Auto: giao diện phủ kín khung, toạ độ theo cả khung
            float k = Math.min(w / (float) vw, h / (float) vh);
            dw = vw * k; dh = vh * k; ox = (w - dw) / 2; oy = (h - dh) / 2;
        }
        int a;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: a = T_DOWN; break;
            case MotionEvent.ACTION_MOVE: a = T_MOVE; break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: a = T_UP; break;
            default: return true; // ngón thứ hai: bỏ qua (chạm một ngón)
        }
        int x = Math.max(0, Math.min(10000, Math.round((e.getX() - ox) / dw * 10000)));
        int y = Math.max(0, Math.min(10000, Math.round((e.getY() - oy) / dh * 10000)));
        send(Message.obtain(null, TOUCH, a, (x << 16) | y));
        return true;
    }
}
