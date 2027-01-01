// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.io.InputStream;
import java.util.List;

/** Màn hình chính của launcher. Không có trang con nên nút Back không làm gì. */
public final class MainActivity extends Activity implements HomeView.Listener {
    /** Mỗi ô thử lần lượt các gói; gói đầu tiên có trên máy sẽ được mở. Gói com.qinggan.* là app gốc của xe. */
    static final String[][] TARGETS = {
            {AdayoCanbus.PKG_CANBUS, "com.android.car.hvac", "com.qinggan.app.vehicle"}, // کولر Adayo
            {AdayoCanbus.PKG_BT, AdayoCanbus.PKG_DIALER, "com.android.dialer"},          // تماس / بلوتوث
            {AdayoCanbus.PKG_MEDIA, "com.android.car.media", AdayoCanbus.PKG_RADIO, "com.android.music"}, // پلیر فلش و موسیقی
            {},                                                                          // دستیار صوتی جیمی
            {"org.smarttube.stable", "org.schabi.newpipe", "com.google.android.youtube"},// ویدیو / یوتیوب
            {},                                                                          // تنظیمات
    };
    /** Ô 0 là "Bản đồ" từ 2026-11-23 (TARGETS[0] vẫn là app xe để MinAI "mở điều hoà"). */
    static final int TILE_MAP = 0;
    static final int TILE_AC = 0, TILE_MUSIC = 2, TILE_MINAI = 3, TILE_VIDEO = 4, TILE_SETTINGS = 5;
    /**
     * Cài đặt của xe. Từ 2026-11-23 ô "Cài đặt" mở Cài đặt Car Home (chủ xe yêu cầu; cài đặt xe vẫn vào được từ
     * bảng kéo xuống của hãng); MinAI "mở cài đặt" vẫn mở cài đặt của xe.
     */
    static final String[] VENDOR_SETTINGS = {AdayoCanbus.PKG_SETTINGS, "com.android.car.settings", "com.android.settings"};

    /** Mở Car Home không chạy hiệu ứng các ô hiện dần (về bằng thẻ app: thẻ đã đủ chuyển động, đỡ tranh luồng vẽ). */
    static final String EXTRA_NO_INTRO = "vn.carhome.launcher.NO_INTRO";
    // Lúc Car Home hiện lại và lúc nó vẽ xong khung đầu (uptime ms, -1 = chưa): thẻ app chờ Car Home thật vẽ xong
    // bên dưới rồi mới mờ nền giả đi. Thẻ và Car Home cùng tiến trình, cùng luồng chính nên không cần khoá.
    private static long sResumedAt = -1, sDrawnAt = -1;
    private boolean noIntro;

    /** Car Home đã hiện và vẽ xong khung đầu được bao lâu (ms); -1 nếu chưa. */
    static long homeShownMs() { return sDrawnAt < 0 ? -1 : SystemClock.uptimeMillis() - sDrawnAt; }

    /** HomeView gọi sau mỗi lần vẽ. */
    /** Màn hình chính Car Home đang ở trước (đã onResume, chưa onPause). */
    static boolean homeResumed() { return sResumedAt >= 0; }

    static void onHomeDrawn() { if (sResumedAt >= 0 && sDrawnAt < 0) sDrawnAt = SystemClock.uptimeMillis(); }

    private HomeView view;
    private LaunchExpand expand;
    private final Handler handler = new Handler();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshMedia();
            refreshCarInfo();
            autoTheme();
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (forwardIfPaused()) return; // Car Home đang tạm dừng: chuyển ngay sang launcher gốc, không dựng gì
        view = new HomeView(this, Theme.current(this));
        view.setStyle(HomeStyle.saved(this), Theme.current(this));
        view.setListener(this);
        setContentView(view);
        // Cửa sổ Car Home đổi cỡ (chia đôi màn hình với DiPlay, kéo thanh chia): đặt lại khung YouTube / CarPlay / thẻ dẫn đường
        view.addOnLayoutChangeListener((v, l1, t1, r1, b1, l0, t0, r0, b0) -> {
            if (r1 - l1 == r0 - l0 && b1 - t1 == b0 - t0) return;
            android.util.Log.i("CarHomeDiPlay", "cửa sổ Car Home đổi cỡ " + (r1 - l1) + "x" + (b1 - t1));
            // chạy sau khi Android bố trí xong cửa sổ (gọi ngay trong lúc đang bố trí thì yêu cầu đổi cỡ khung con bị bỏ qua)
            v.postDelayed(() -> { placeMap(); placeCarPlay(); placeNav(); if (resizer != null) resizer.invalidate(); }, 120);
        });
        // Chỗ bản đồ (MapPanel): nằm trên HomeView, dưới hiệu ứng bung ô và màn chào Sport. Rỗng khi tắt bản đồ.
        mapHost = new android.widget.FrameLayout(this);
        mapHost.setVisibility(View.GONE);
        addContentView(mapHost, new android.widget.FrameLayout.LayoutParams(1, 1));
        // Ô 0: YouTube (mặc định từ 2026-11-25, chủ xe yêu cầu — bản đồ xem trên CarPlay) hoặc Bản đồ (cài đặt "side_panel").
        if (!BuildConfig.LITE) {
            youtube = !"map".equals(getSharedPreferences("carhome", MODE_PRIVATE).getString("side_panel", "youtube"));
            mapPanel = youtube ? new YtPanel(this, mapHost, () -> setMap(false)) : new MapPanel(this, mapHost); // bản chia sẻ: không có ô này
            if (youtube) {
                ((YtPanel) mapPanel).onFullRequest = want -> applyYtSnap(want ? HomeView.SNAP_FULL : ytLastSnap);
                ytLastSnap = getSharedPreferences("carhome", MODE_PRIVATE).getInt(KEY_YT_SNAP, HomeView.SNAP_SMALL);
                view.setYtSnap(ytLastSnap); // toàn màn hình không nhớ: mở lại thì về nấc thường
            }
            HomeView.LABELS[TILE_MAP] = youtube ? "یوتیوب" : "نشان";
            HomeView.ICON[TILE_MAP] = youtube ? Icons.YOUTUBE : Icons.MAP;
        }
        // Thẻ dẫn đường: ngoài khung bản đồ, dải trên cùng cột giữa (trên đồng hồ lớn) — chủ xe chốt 2026-11-24.
        if (!BuildConfig.LITE) {
            navBanner = new NavBanner(this);
            addContentView(navBanner, new android.widget.FrameLayout.LayoutParams(1, 1));
        }
        // Khung CarPlay (app riêng vn.carhome.carplay + hộp CPC200): thay chỗ lưới ô khi iPhone đã nối.
        cpFrame = new android.widget.FrameLayout(this);
        addContentView(cpFrame, new android.widget.FrameLayout.LayoutParams(1, 1));
        view.setCarPlaySnap(getSharedPreferences("carhome", MODE_PRIVATE).getInt(KEY_CP_SNAP, HomeView.SNAP_SMALL));
        carPlay = new CarPlayPanel(this, cpFrame, (on, msg) -> {
            view.setCarPlayMsg(msg);
            view.setCarPlayMode(on);
            placeCarPlay();
            syncMap();
            placeNav();
            if (resizer != null) { resizer.invalidate(); checkResized(); }
            updateYtRemote();
        });
        carPlay.bind();
        // Tay nắm đổi cỡ CarPlay (3 nấc) + khung mờ + màn chờ: nằm TRÊN khung CarPlay, chỉ nhận chạm ở tay nắm.
        android.util.DisplayMetrics dmx = getResources().getDisplayMetrics();
        resizer = new CarPlayResizer(this, new CarPlayResizer.Host() {
            @Override public android.graphics.Rect currentFrame() {
                int t = resizeTarget();
                return t == T_YT ? view.mapRect() : t == T_CP ? view.carPlayRect() : null;
            }
            @Override public android.graphics.Rect currentFrameAny() {
                return carPlay != null && carPlay.isOpen() ? view.carPlayRect() : null;
            }
            @Override public android.graphics.Rect mapFrame() {
                // ô YouTube có nút ✕ riêng (góc trên phải, cạnh ô tìm kiếm): lớp phủ không vẽ ✕ đè lên
                return mapPanel != null && !youtube && view.mapVisible() && mapPanel.isShown() ? view.mapRect() : null;
            }
            @Override public void closeCarPlay() { if (carPlay != null) carPlay.turnOff(); } // ✕: tắt hẳn (iPhone thôi CarPlay)
            @Override public void closeMap() { setMap(false); }
            @Override public android.graphics.Rect frameFor(int snap) {
                return resizeTarget() == T_YT ? view.ytRectPx(snap) : view.carPlayRectPx(snap);
            }
            @Override public int currentSnap() { return resizeTarget() == T_YT ? view.ytSnap() : view.carPlaySnap(); }
            // Bố cục mới (27/11): nấc vừa và toàn màn hình cùng sát mép phải → kéo tới GIỮA (nhỏ ↔ mép màn hình) = vừa, sát mép = toàn màn hình
            @Override public float anchorFor(int snap, android.graphics.Rect fr) {
                if (view.layoutId() == 0 || snap != HomeView.SNAP_MID) return fr.right;
                android.graphics.Rect sm = frameFor(HomeView.SNAP_SMALL);
                return sm == null ? fr.right : (sm.right + view.getWidth()) / 2f;
            }
            @Override public void onSnap(int snap) { if (resizeTarget() == T_YT) applyYtSnap(snap); else applySnap(snap); }
            // ô YouTube cột phải (CarPlay mở bên trái): tay nắm thứ hai ở mép TRÁI ô
            @Override public android.graphics.Rect currentFrame2() { return ytRightOn() ? view.mapRect() : null; }
            @Override public android.graphics.Rect frameFor2(int snap) { return view.ytRectPx(snap); }
            @Override public int currentSnap2() { return view.ytSnapNow(); }
            @Override public void onSnap2(int snap) { applyYtRightSnap(snap); }
        }, Math.min(dmx.widthPixels / HomeView.DW, dmx.heightPixels / HomeView.DH));
        resizer.setAccent(Theme.current(this).accent);
        addContentView(resizer, new android.widget.FrameLayout.LayoutParams(-1, -1));
        handleCarPlayIntent(getIntent());
        view.addOnLayoutChangeListener((v1, l1, t1, r1, b1, l0, t0, r0, b0) -> { placeMap(); placeNav(); placeCarPlay(); });
        // Danh sách phát riutube trên thanh trên (26/11): lớp phủ trong suốt, chỉ các bài / nút nhận chạm
        dock = new DockStrip(this, new DockStrip.Host() {
            @Override public android.graphics.Rect stripRect() { return view.dockStripRect(); }
            @Override public android.graphics.Rect tileRect() { return view.mapRect(); }
            @Override public void raise() {
                dock.bringToFront();
                if (resizer != null) resizer.bringToFront();
                if (expand != null) expand.bringToFront();
            }
        }, Math.min(dmx.widthPixels / HomeView.DW, dmx.heightPixels / HomeView.DH));
        addContentView(dock, new android.widget.FrameLayout.LayoutParams(-1, -1));
        YtPanel.dockListener = db -> { if (resumed && dock != null) { dock.set(db); view.invalidate(); } };
        YtPanel.dockHideListener = () -> { if (dock != null) dock.hide(); view.invalidate(); };
        view.topBusy = () -> dock != null && dock.shown(); // dải danh sách phát đang ở thanh trên: ẩn dải số liệu xe trên thanh trên
        expand = new LaunchExpand(this);
        addContentView(expand, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        noIntro = getIntent() != null && getIntent().getBooleanExtra(EXTRA_NO_INTRO, false);
    }

    // ---------- Bản đồ (2026-11-23) ----------
    /** MinAI tìm đường: mở Car Home với bản đồ bật (tuyến đã nằm chờ trong MapPanel.pendingRoute). */
    static final String EXTRA_SHOW_MAP = "vn.carhome.SHOW_MAP";
    /** MinAI "mở video / mở YouTube" (26/11): lên Car Home và bật ô riutube. */
    static final String EXTRA_SHOW_YOUTUBE = "vn.carhome.SHOW_YOUTUBE";
    private android.widget.FrameLayout mapHost;
    private SidePanel mapPanel;
    /** Ô 0 là YouTube (true) hay Bản đồ. */
    private boolean youtube;

    private boolean panelInstalled() { return youtube ? YtPanel.installed(this) : MapPanel.installed(this); }
    static MainActivity sInstance;

    private NavBanner navBanner;
    private boolean resumed;
    private CarPlayPanel carPlay;
    private android.widget.FrameLayout cpFrame;

    private void placeCarPlay() {
        if (carPlay == null || view == null || view.getWidth() == 0) return;
        carPlay.place(view.carPlayRect(), view.carPlayRadiusPx());
        carPlay.setNight(!Theme.current(this).light);
    }

    private void placeNav() {
        if (navBanner == null || view == null) return;
        android.graphics.Rect r = view.navBannerRect();
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) navBanner.getLayoutParams();
        if (lp.leftMargin == r.left && lp.topMargin == r.top && lp.width == r.width() && lp.height == r.height()) return;
        lp.leftMargin = r.left;
        lp.topMargin = r.top;
        lp.width = r.width();
        lp.height = r.height();
        navBanner.setLayoutParams(lp);
    }

    /** Điểm ngay trước số giờ lớn trên màn hình chính (để đặt biển tốc độ), null khi màn hình chính không hiện. */
    static android.graphics.Point clockAnchor() {
        MainActivity a = sInstance;
        return a != null && a.resumed && a.view != null ? a.view.clockAnchorOnScreen() : null;
    }

    private void placeMap() {
        if (mapPanel == null || view == null || !view.mapMode()) return;
        if (diSplit && youtube && view.ytFull()) { ((YtPanel) mapPanel).placeFill(); return; } // chia đôi: YouTube phủ kín nửa Car Home
        android.graphics.Rect r = view.mapRect();
        boolean resized = mapPanel.isShown() && mapW > 0 && (r.width() != mapW || r.height() != mapH);
        mapW = r.width();
        mapH = r.height();
        mapPanel.place(r, view.mapRadiusPx());
        // Bản đồ đang hiện mà khung đổi cỡ (kéo CarPlay sang nấc vừa): app Bản đồ không tự vẽ lại theo màn hình ảo mới
        // → dựng lại (~0,7 giây, nằm dưới màn chờ đổi cỡ nên không thấy).
        if (resized && view.mapVisible() && !youtube) { mapPanel.destroy(); if (resumed) mapPanel.show(!Theme.current(this).light); } // YouTube tự dựng lại theo cỡ mới
    }

    /** Bản đồ đang bật: còn chỗ thì đặt lại + dựng (nếu bị huỷ); CarPlay toàn màn hình che hết thì huỷ cho nhẹ. */
    private void syncMap() {
        if (mapPanel == null || view == null || !view.mapMode()) return;
        if (view.mapVisible()) {
            placeMap();
            if (resumed && !mapPanel.isShown()) mapPanel.show(!Theme.current(this).light);
        } else {
            mapPanel.destroy();
        }
    }

    private int mapW, mapH; // cỡ khung bản đồ lần đặt trước (phát hiện đổi cỡ)

    /** Viên bi vô lăng điều khiển ô YouTube khi: Car Home đang hiện + ô YouTube mở ở nấc vừa / toàn màn hình. */
    private void updateYtRemote() {
        RemoteMode.ytEligible = resumed && youtube && view != null && mapPanel != null && mapPanel.isShown()
                && view.mapVisible() && view.ytBig();
        // Viên bi điều khiển CarPlay (2026-11-26): CarPlay đang chiếu trên màn hình chính ở nấc VỪA / TOÀN MÀN HÌNH
        // (nấc nhỏ: không có chế độ này). Ô YouTube to được ưu tiên. Cả hai vào chế độ bằng 3 lần Từ chối (28/11), không còn đẩy bi trái.
        RemoteMode.cpEligible = resumed && view != null && carPlay != null && carPlay.isOpen() && carPlay.streaming()
                && view.carPlaySnap() != HomeView.SNAP_SMALL && !RemoteMode.ytEligible;
    }

    // ---------- MinAI / phím vô lăng điều khiển CarPlay (2026-11-26, chủ xe yêu cầu) ----------
    /** Mã lệnh hộp CarPlay (= vn.carhome.carplay.Proto). */
    static final int CP_SIRI = 5, CP_LEFT = 100, CP_RIGHT = 101, CP_SELECT_DOWN = 104, CP_SELECT_UP = 105, CP_BACK = 106,
            CP_HOME = 200, CP_ACCEPT = 300, CP_REJECT = 301;

    /** Gửi một lệnh phím cho CarPlay (false nếu Car Home chưa chạy / chưa nối app CarPlay). */
    static boolean carPlayKey(int cmd) {
        MainActivity a = sInstance;
        return a != null && a.carPlay != null && a.carPlay.key(cmd);
    }

    /** Thu phóng bản đồ CarPlay bằng viên bi (26/11). Cách giả thao tác chọn bằng prefs "cp_zoom_method" (mặc định 2: mở / chụm 2 ngón). */
    static boolean carPlayZoom(int dir) {
        MainActivity a = sInstance;
        if (a == null || a.carPlay == null) return false;
        return a.carPlay.zoom(dir, a.getSharedPreferences("carhome", MODE_PRIVATE).getInt("cp_zoom_method", 2));
    }

    /** Thử trên xe: gửi thẳng một cách thu phóng (broadcast MINAI state cpzoom --ei dir ±1 --ei method 1|2). */
    static boolean carPlayZoomTest(int dir, int method) {
        MainActivity a = sInstance;
        return a != null && a.carPlay != null && a.carPlay.zoom(dir, method);
    }

    /** Trạng thái CarPlay gửi kèm câu hỏi MinAI (để máy chủ biết có điều khiển được không). */
    static org.json.JSONObject carPlayContext(Context c) {
        MainActivity a = sInstance;
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("installed", CarPlayPanel.installed(c));
            o.put("open", a != null && a.carPlay != null && a.carPlay.isOpen());
            o.put("streaming", a != null && a.carPlay != null && a.carPlay.streaming());
        } catch (org.json.JSONException ignored) { }
        return o;
    }

    /**
     * Lệnh MinAI "carplay": op open | close | home | siri | answer | reject. Trả câu báo lại cho chủ xe.
     * Chỉ gửi phím cho hộp CarPlay — không đụng gì của xe.
     */
    static String carPlayCommand(Context c, String op) {
        if (!CarPlayPanel.installed(c)) return "Xe chưa cài app CarPlay. Vào Cửa hàng, chọn CarPlay rồi bấm Cài nhé.";
        MainActivity a = sInstance;
        CarPlayPanel p = a == null ? null : a.carPlay;
        switch (op == null ? "" : op) {
            case "open":
                try {
                    c.startActivity(new Intent(c, MainActivity.class).putExtra(EXTRA_OPEN_CARPLAY, true)
                            .putExtra(EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException e) { return "Không mở được CarPlay."; }
                return p != null && p.streaming() ? "Đã mở CarPlay." : "Đang mở CarPlay, chờ iPhone nối nhé.";
            case "close":
                if (p == null) return "CarPlay đang đóng rồi.";
                boolean was = p.isOpen();
                p.turnOff(); // tắt hẳn: iPhone thôi CarPlay
                if (!was) return "Đã tắt CarPlay.";
                return "Đã đóng CarPlay.";
            case "home": case "siri": case "answer": case "reject": {
                if (p == null || !p.streaming()) return "CarPlay chưa nối iPhone.";
                int cmd = "home".equals(op) ? CP_HOME : "siri".equals(op) ? CP_SIRI : "answer".equals(op) ? CP_ACCEPT : CP_REJECT;
                if ("home".equals(op) || "siri".equals(op)) { // cần nhìn thấy: Car Home đang hiện thì mở khung CarPlay
                    if (a.resumed) p.open();
                    else try {
                        c.startActivity(new Intent(c, MainActivity.class).putExtra(EXTRA_OPEN_CARPLAY, true)
                                .putExtra(EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (RuntimeException ignored) { }
                }
                if (!p.key(cmd)) return "Chưa nối được app CarPlay, thử lại nhé.";
                android.util.Log.i("CarHomeCarPlay", "MinAI → CarPlay: " + op);
                return "home".equals(op) ? "Đã về màn hình chính CarPlay." : "siri".equals(op) ? "Đang gọi Siri."
                        : "answer".equals(op) ? "Đã nghe máy." : "Đã từ chối cuộc gọi.";
            }
            default:
                return "Lệnh CarPlay này tôi chưa làm được.";
        }
    }

    /** MinAI vừa xếp bài cho YouTube: Car Home đang hiện thì mở ô YouTube (đang ở app khác thì thôi — nhạc phát nền). */
    static void showYouTubePanel() {
        MainActivity a = sInstance;
        if (a == null || !a.resumed || !a.youtube || a.view == null || a.view.mapMode()) return;
        a.setMap(true);
    }

    /**
     * MinAI "xem danh sách video …" (2026-11-26): mở ô YouTube; ô đang nhỏ thì phóng toàn màn hình cho thấy danh sách và
     * viên bi điều khiển được (chỉ khi ô vừa / toàn màn hình). false nếu Car Home chưa ở trước màn hình.
     */
    static boolean youTubeForList() {
        MainActivity a = sInstance;
        if (a == null || !a.resumed || !a.youtube || a.view == null) return false;
        if (!a.view.mapMode()) a.setMap(true);
        if (!a.view.ytBig()) a.applyYtSnap(HomeView.SNAP_FULL);
        a.updateYtRemote();
        a.handler.postDelayed(a::updateYtRemote, 400); // ô vừa hiện: isShown() có thể chưa đúng ngay
        return true;
    }

    /** Tính lại "viên bi điều khiển được ô YouTube / CarPlay không" (RemoteMode gọi trước khi bỏ chế độ). */
    static void refreshRemote() {
        MainActivity a = sInstance;
        if (a != null) a.updateYtRemote();
    }

    // ---------- Đổi cỡ ô YouTube (2026-11-26): 3 nấc như CarPlay + nút toàn màn hình trên video ----------
    static final String KEY_YT_SNAP = "yt_snap";
    private static final int T_NONE = -1, T_CP = 0, T_YT = 1;
    private int ytLastSnap = HomeView.SNAP_SMALL;

    /** Tay nắm đang kéo cái gì: YouTube toàn màn hình > CarPlay bên trái > YouTube bên trái. */
    private int resizeTarget() {
        boolean ytOn = youtube && mapPanel != null && mapPanel.isShown() && view.mapVisible();
        if (ytOn && view.ytFull()) return view.ytRight() ? T_NONE : T_YT; // YouTube cột phải toàn màn hình: tay nắm mép TRÁI (frame2)
        if (carPlay != null && carPlay.isOpen() && (view.carPlayLeft() || view.layoutId() != 0)) return T_CP; // bố cục mới: kéo được 3 nấc
        if (ytOn && view.ytLeft()) return T_YT;
        return T_NONE;
    }

    /** Đổi nấc ô YouTube: tức thì (app YouTube tự dựng lại theo cỡ mới, video chạy tiếp). Toàn màn hình: nằm TRÊN CarPlay. */
    private void applyYtSnap(int snap) {
        if (!youtube || view == null) return;
        if (snap != HomeView.SNAP_FULL) {
            ytLastSnap = snap;
            getSharedPreferences("carhome", MODE_PRIVATE).edit().putInt(KEY_YT_SNAP, snap).apply();
        }
        view.setYtSnap(snap);
        boolean full = snap == HomeView.SNAP_FULL;
        if (full) mapHost.bringToFront();
        else { if (navBanner != null) navBanner.bringToFront(); cpFrame.bringToFront(); } // thứ tự cũ: bản đồ < thẻ dẫn đường < CarPlay
        resizer.bringToFront();
        expand.bringToFront();
        placeMap();
        placeNav();
        placeCarPlay();
        ((YtPanel) mapPanel).setFull(full);
        resizer.invalidate();
        updateYtRemote();
    }

    /** Ô YouTube đang hiện ở cột phải (CarPlay mở bên trái). */
    private boolean ytRightOn() {
        return youtube && mapPanel != null && mapPanel.isShown() && view != null && view.mapVisible() && view.ytRight();
    }

    /** Đổi nấc ô YouTube cột phải: nhỏ / vừa (tới sát CarPlay) / toàn màn hình. Tức thì như bên trái. */
    private void applyYtRightSnap(int snap) {
        if (snap == HomeView.SNAP_FULL) { applyYtSnap(HomeView.SNAP_FULL); return; }
        view.setYtRightSnap(snap);
        if (view.ytFull()) { applyYtSnap(ytLastSnap); return; } // thu từ toàn màn hình về
        placeMap();
        placeNav();
        placeCarPlay();
        resizer.invalidate();
        updateYtRemote();
    }

    // ---------- Đổi cỡ CarPlay bằng tay nắm (2026-11-25) ----------
    static final String KEY_CP_SNAP = "cp_snap";
    private CarPlayResizer resizer;
    private DockStrip dock;
    private boolean resizeWasStreaming;

    /** Thả tay ở nấc mới: màn mờ + loading, rồi (dưới màn mờ) đổi bố cục và báo app CarPlay nối lại với cỡ mới. */
    private void applySnap(int snap) {
        getSharedPreferences("carhome", MODE_PRIVATE).edit().putInt(KEY_CP_SNAP, snap).apply();
        resizeWasStreaming = carPlay != null && carPlay.streaming();
        resizer.startLoading(view.carPlayRectPx(snap));
        handler.postDelayed(() -> { // đợi màn mờ phủ xong (220 ms) rồi mới nhảy khung
            view.setCarPlaySnap(snap);
            placeCarPlay();
            syncMap();
            placeNav();
            updateYtRemote();
            handler.removeCallbacks(resizeTick);
            handler.postDelayed(resizeTick, resizeWasStreaming ? 300 : 700);
        }, 230);
    }

    private final Runnable resizeTick = new Runnable() {
        @Override public void run() { checkResized(); if (resizer != null && resizer.loading()) handler.postDelayed(this, 150); }
    };

    /** CarPlay đã hiện lại đúng cỡ mới (hoặc không có hình để chờ / hết giờ) → tắt màn chờ. */
    private void checkResized() {
        if (resizer == null || !resizer.loading() || resizer.loadingMs() < 450) return;
        String why = null;
        boolean done = carPlay == null || !carPlay.isOpen() || !resizeWasStreaming || carPlay.showingPanelSize();
        if (!done && resizer.loadingMs() > 25_000) { done = true; why = "CarPlay chưa hiện lại — chờ thêm hoặc rút cắm hộp"; }
        if (done) {
            handler.removeCallbacks(resizeTick);
            resizer.stopLoading();
            if (why != null) android.widget.Toast.makeText(this, why, android.widget.Toast.LENGTH_LONG).show();
        } else if (carPlay.message() != null) {
            resizer.setLoadingText(carPlay.message());
        }
    }

    /** Chạm ô Bản đồ: bật / tắt bản đồ thay khung nhạc. */
    void toggleMap() { setMap(!view.mapMode()); }

    void setMap(boolean on) {
        if (view == null || BuildConfig.LITE) return; // bản chia sẻ: không có bản đồ
        if (!on && diSplit) { splitPrevMap = false; diSplit = false; exitDiPlaySplit(); } // nửa Car Home bắt buộc là YouTube
        if (on && !panelInstalled()) { // bản đồ / YouTube là app riêng (module rời): chưa cài thì hỏi tải
            Modules.askDownload(this, youtube ? Modules.YOUTUBE : Modules.MAP, () -> setMap(true));
            return;
        }
        view.setMapMode(on);
        if (on) {
            if (!youtube && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 41);
            }
            placeMap();
            placeNav(); // CarPlay bên trái: cột giữa hẹp lại khi bản đồ hiện bên phải
            if (view.mapVisible()) mapPanel.show(!Theme.current(this).light);
            updateYtRemote();
        } else {
            if (youtube && view.ytSnap() == HomeView.SNAP_FULL) applyYtSnap(ytLastSnap); // tắt ô lúc toàn màn hình: về thứ tự cũ
            mapPanel.stop(); // chủ xe tắt ô (YouTube: dừng phát hẳn)
            if (dock != null) dock.hide();
            updateYtRemote();
            placeNav();
            Theme.trimGpu();
            handler.postDelayed(MainActivity::gcOffMain, 600);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 41 && mapPanel != null && view != null && view.mapMode()) { mapPanel.destroy(); mapPanel.show(!Theme.current(this).light); }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (mapPanel != null) mapPanel.onLowMemory();
    }

    /** Menu Ứng dụng → CarPlay: mở Car Home kèm cờ này để hiện khung CarPlay. */
    static final String EXTRA_OPEN_CARPLAY = "vn.carhome.OPEN_CARPLAY";

    private void handleCarPlayIntent(Intent i) {
        if (i == null || !i.getBooleanExtra(EXTRA_OPEN_CARPLAY, false) || carPlay == null) return;
        i.removeExtra(EXTRA_OPEN_CARPLAY);
        if (!Modules.requireCarPlay(this, carPlay::open)) return;
        carPlay.open();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleCarPlayIntent(i);
        noIntro = i != null && i.getBooleanExtra(EXTRA_NO_INTRO, false);
    }

    /**
     * Ẩn cột trái của hãng (thanh điều hướng Android) khi màn hình Car Home đang hiện, để Car Home dùng cả 1920 px.
     * Chỉ áp dụng cho cửa sổ của Car Home; sang app khác thì cột hiện lại. Không đổi cài đặt nào của hệ thống.
     * Đã thử trên xe ngày 2026-11-21 (bằng policy_control): cột ẩn được, bảng kéo xuống của hãng vẫn dùng bình thường.
     */
    static void fullScreen(Activity a) {
        a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && view != null) view.clearTouch();
        if (hasFocus) fullScreen(this); // ẩn lại nếu cột vừa được vuốt cho hiện tạm
    }

    /** Thu hồi bộ nhớ ở luồng phụ: gọi trên luồng chính làm khựng hiệu ứng / lớp phủ đang chạy (2026-11-27). */
    private static void gcOffMain() { new Thread(System::gc, "CarHomeGc").start(); }

    /** Car Home đang tạm dừng (nút nghe 5 lần): mở launcher gốc của hãng và đóng ngay. */
    private boolean forwardIfPaused() {
        if (!CarHomePause.isPaused(this)) return false;
        // 2026-11-27: không mở được màn hình chính nào khác (launcher gốc bị tắt / lỗi) thì Ở LẠI Car Home. Trước đây vẫn
        // đóng → Android mở lại Car Home → lại đóng: màn hình nháy đen liên tục không thoát được.
        if (!CarHomePause.openVendorHome(this)) { android.util.Log.w("CarHomePause", "không có màn hình chính khác: ở lại Car Home"); return false; }
        overridePendingTransition(0, 0);
        finish();
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (view == null || forwardIfPaused()) return;
        if (!Activation.allowed(this)) { // chưa kích hoạt theo mã xe: hiện màn Kích hoạt thay màn hình chính
            startActivity(new Intent(this, ActivationActivity.class));
            overridePendingTransition(0, 0);
            return;
        }
        if (Activation.due(this)) Activation.checkAsync(this, null); // 24 giờ hỏi lại máy chủ một lần
        A11y.ensure(this); // Trợ năng Car Home bị tắt (buộc dừng) → bật lại
        fullScreen(this);
        expand.reset();
        int gNow = CarInfo.gear();
        if (gNow == CarInfo.UNKNOWN) gNow = debugGear;
        if (gNow != CarInfo.UNKNOWN) Theme.sport = gNow == CarInfo.GEAR_SPORT;
        int st = HomeStyle.saved(this);
        int lay = Layouts.saved(this);
        if (st != view.style() || lay != view.layoutId()) // vừa đổi trong Cài đặt Car Home: nền quét trái → phải, các khối bay sang chỗ mới
            view.switchTo(st, Theme.current(this), lay, () -> { placeNav(); syncMap(); placeCarPlay(); });
        else view.setTheme(Theme.current(this)); // có thể đã đổi Sport ↔ thường trong lúc ở app khác
        placeNav(); // kiểu màn hình có thể vừa đổi: thẻ dẫn đường theo cột giữa mới
        if (carPlay != null) { carPlay.bind(); placeCarPlay(); carPlay.setVisible(true); } // app CarPlay có thể vừa được cài
        carInfoAt = 0;
        refreshCarInfo();
        if (isInMultiWindowMode() && !diSplit) onMultiWindowModeChanged(true); // Car Home được dựng lại khi đang chia đôi
        if (!noIntro && !isInMultiWindowMode()) view.playIntro(); // (chia đôi: không) các ô hiện dần lần lượt mỗi khi quay về Car Home (trừ khi về bằng thẻ app)
        noIntro = false;
        sResumedAt = SystemClock.uptimeMillis();
        sDrawnAt = -1;
        BackGestureService.homeShown(); // vừa rời app loại "tắt khi về Car Home" (Cho Phim): tắt hẳn nó
        view.invalidate();
        view.setRunning(true);
        handler.post(tick);
        handler.post(gearTick);
        sInstance = this;
        if (!BuildConfig.LITE && getIntent() != null && getIntent().getBooleanExtra(EXTRA_SHOW_MAP, false)) {
            getIntent().removeExtra(EXTRA_SHOW_MAP);
            if (!view.mapMode()) { if (!youtube && MapPanel.installed(this)) setMap(true); } // ô YouTube / chưa có app Bản đồ: dẫn đường bằng thẻ + đồng hồ
            else syncMap();
            MapPanel.drawIfReady(); // bản đồ đang sẵn thì vẽ ngay tuyến đang chờ
        } else if (view.mapMode()) syncMap(); // dựng lại (bị huỷ lúc bị che); CarPlay toàn màn hình thì thôi
        if (!BuildConfig.LITE && getIntent() != null && getIntent().getBooleanExtra(EXTRA_SHOW_YOUTUBE, false)) {
            getIntent().removeExtra(EXTRA_SHOW_YOUTUBE);
            if (youtube && !view.mapMode()) setMap(true); // bật ô riutube
        }
        updateYtRemote();
    }

    @Override protected void onStop() {
        CarPlayChoice.dismiss();
        super.onStop();
        if (dock != null) dock.hide(); // bị che: app riutube gửi lại dải khi Car Home hiện lại
        if (expand != null) expand.reset(); // app đã che kín Car Home: thu ô bung lại cho lần sau
        if (carPlay != null) carPlay.setVisible(false); // bị che: bộ giải mã CarPlay nghỉ (tiếng vẫn phát)
        // Giảm RAM khi Car Home bị che (2026-11-23): bỏ ảnh xe, bóng phản chiếu, ảnh nền; dọn bộ đệm GPU.
        if (mapPanel != null) mapPanel.destroy(); // bị che: huỷ bản đồ (vẫn nhớ đang bật, quay lại dựng lại)
        HomeView.releaseCar();
        Theme.releaseBackdrops(null);
        Theme.trimGpu();
        handler.postDelayed(MainActivity::gcOffMain, 800); // cửa sổ đã ẩn, khung hình cũ đã bỏ → thu hồi ảnh vừa thả
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        RemoteMode.ytEligible = false;
        RemoteMode.cpEligible = false;
        if (splash != null) { splash.finish(true); splash = null; } // rời Car Home: tắt màn chào ngay
        sResumedAt = sDrawnAt = -1;
        if (view == null) return; // tạm dừng: chưa dựng gì
        view.setRunning(false); // dừng chữ chạy
        handler.removeCallbacks(tick); // không chạy nền khi launcher bị che
        handler.removeCallbacks(gearTick);
    }

    @Override protected void onDestroy() {
        if (mediaCur != null) try { mediaCur.unregisterCallback(mediaCb); } catch (RuntimeException ignored) { }
        if (carPlay != null) { carPlay.unbind(); carPlay.stopSampling(); }
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e != null && e.getAction() == KeyEvent.ACTION_UP) {
            int kc = e.getKeyCode();
            if (kc == AdayoCanbus.KEYCODE_VOICE_C40D || kc == VoiceKey.KEYCODE_IVOKA
                    || kc == KeyEvent.KEYCODE_VOICE_ASSIST || kc == KeyEvent.KEYCODE_ASSIST) {
                onTile(3);
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() { CarPlayChoice.dismiss(); /* đang ở màn hình chính: chỉ đóng bảng chọn CarPlay nếu đang mở */ }

    @Override public void onTile(int i) {
        if (BuildConfig.LITE && i == TILE_MINAI) { startActivity(new Intent(this, AppListActivity.class)); return; } // ô "Ứng dụng"
        if (!BuildConfig.LITE && i == TILE_MAP) { toggleMap(); return; }
        if (i == TILE_MINAI) {
            // Ưu tiên lớp phủ MinAI của dịch vụ Trợ năng (đè lên mọi app); dịch vụ chưa bật thì mở màn hình riêng.
            if (!BackGestureService.showMinAi()) startActivity(new Intent(this, MinAiActivity.class));
            return;
        }
        if (i == TILE_SETTINGS) {
            startActivity(new Intent(this, SettingsActivity.class), fromRect(i));
            return;
        }
        if (!BuildConfig.LITE && i == TILE_VIDEO) { // ô "CarPlay" (trước là Video): hỏi mở bằng hộp CPC200 hay DiPlay
            boolean hasDiPlay = getPackageManager().getLaunchIntentForPackage(CarPlayChoice.DIPLAY) != null;
            // 0.66: luôn hiện bảng chọn (Hộp CPC200 / DiPlay / Android Auto); thiếu app nào thì báo khi chọn
            CarPlayChoice.show(this, hasDiPlay, this::openCarPlay);
            return;
        }
        if (i == 1) {
            if (!launchExpanded(TARGETS[i], i)) {
                try {
                    startActivity(new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException e) {
                    Toast.makeText(this, "برنامه تماس پیدا نشد", Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }
        if (!launchExpanded(TARGETS[i], i)) {
            Toast.makeText(this, "Chưa có ứng dụng cho ô " + HomeView.LABELS[i] + ". Giữ lâu để xem tất cả ứng dụng.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** Chọn xong trong bảng CarPlay: bật cái được chọn, tắt cái kia (hai bên không chạy cùng lúc). */
    private void openCarPlay(int which) {
        if (which == CarPlayChoice.ANDROID_AUTO) { // 0.66: Android Auto trong cùng khung 3 cỡ
            if (!Modules.requireAndroidAuto(this)) return;
            MinAiCommands.closeApps(this, new String[]{CarPlayChoice.DIPLAY});
            if (carPlay != null) { carPlay.setAndroidAuto(true); carPlay.open(); }
            return;
        }
        if (which == CarPlayChoice.CPC200 || which == CarPlayChoice.MIRROR) {
            if (!Modules.requireCarPlay(this, () -> openCarPlay(which))) return;   // 0.65: chưa cài app CarPlay → báo vào Cửa hàng tải
            if (carPlay != null) carPlay.setAndroidAuto(false);
            MinAiCommands.closeApps(this, new String[]{CarPlayChoice.DIPLAY}); // DiPlay đang chạy nền thì đóng
            if (carPlay != null) { carPlay.setMirror(false); carPlay.open(); } // 0.65: bỏ phản chiếu iPhone — luôn CarPlay (xe từng chọn phản chiếu thì trả về CarPlay)
            return;
        }
        if (carPlay != null && carPlay.isOpen()) carPlay.turnOff(); // tắt hẳn hộp CPC200 trước khi sang DiPlay
        openDiPlaySplit();
    }

    // ---------- DiPlay chia đôi màn hình (2026-11-27, chủ xe chọn): DiPlay nửa trái | YouTube của Car Home nửa phải ----------
    // Android 8.1 không cho bơm chạm vào màn hình ảo, nên không nhúng DiPlay (app ngoài) như riutube được; cửa sổ nổi thì Android
    // giấu Car Home (Car Home không phải màn hình chính của hệ thống). Dùng CHIA ĐÔI có sẵn của Android: thanh chia ở giữa kéo
    // qua lại được, không có thanh tiêu đề. Bên Car Home BẮT BUỘC là YouTube (chủ xe yêu cầu): vào chia đôi → ô YouTube phủ hết
    // nửa của Car Home; thoát chia đôi (kéo thanh chia ra mép, hoặc tắt YouTube) → trả lại như trước.
    private static final int DOCKED_STACK_ID = 3;
    private boolean diSplit, splitPrevMap;

    private void openDiPlaySplit() {
        PackageManager pm = getPackageManager();
        Intent it = pm.getLaunchIntentForPackage(CarPlayChoice.DIPLAY);
        if (it == null) { Toast.makeText(this, "Chưa cài app DiPlay", Toast.LENGTH_SHORT).show(); return; }
        if (!youtube || !YtPanel.installed(this)) { Toast.makeText(this, "Cần YouTube của Car Home để mở DiPlay chia đôi", Toast.LENGTH_LONG).show(); return; }
        // DiPlay có thể đang chạy lẫn trong tác vụ của Car Home (mở kiểu cũ) → đóng hẳn rồi mở lại trong tác vụ riêng ở nửa trái
        MinAiCommands.closeApps(this, new String[]{CarPlayChoice.DIPLAY});
        handler.postDelayed(() -> {
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            boolean docked = false;
            try {
                android.app.ActivityOptions.class.getMethod("setLaunchStackId", int.class).invoke(o, DOCKED_STACK_ID);
                docked = true;
            } catch (Exception e) { android.util.Log.w("CarHomeDiPlay", "không xin được nửa màn hình: " + e); }
            try {
                startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), docked ? o.toBundle() : null);
                android.util.Log.i("CarHomeDiPlay", docked ? "mở DiPlay nửa trái" : "mở DiPlay toàn màn hình (xe không cho chia đôi)");
            } catch (RuntimeException e) {
                android.util.Log.w("CarHomeDiPlay", "chia đôi lỗi, mở toàn màn hình: " + e);
                launchFirst(this, new String[]{CarPlayChoice.DIPLAY});
            }
        }, 400);
    }

    /** Vào / ra chia đôi: bên Car Home chỉ còn YouTube phủ kín; ra thì trả lại như cũ. */
    @Override public void onMultiWindowModeChanged(boolean inMultiWindow) {
        super.onMultiWindowModeChanged(inMultiWindow);
        if (view == null || !youtube) return;
        if (inMultiWindow && !diSplit) {
            diSplit = true;
            splitPrevMap = view.mapMode();
            android.util.Log.i("CarHomeDiPlay", "chia đôi: nửa Car Home hiện YouTube");
            if (!view.mapMode()) setMap(true);
            handler.postDelayed(() -> { if (diSplit && view.mapMode()) applyYtSnap(HomeView.SNAP_FULL); }, 150);
        } else if (!inMultiWindow && diSplit) {
            diSplit = false;
            android.util.Log.i("CarHomeDiPlay", "thoát chia đôi: trả màn hình chính");
            if (view.mapMode()) applyYtSnap(ytLastSnap);
            if (!splitPrevMap && view.mapMode()) setMap(false);
        }
    }

    /** Tắt YouTube lúc đang chia đôi = thoát chia đôi (đóng DiPlay), vì nửa này bắt buộc là YouTube. */
    private void exitDiPlaySplit() {
        try {
            Object am = android.app.ActivityManager.class.getMethod("getService").invoke(null);
            am.getClass().getMethod("removeStack", int.class).invoke(am, DOCKED_STACK_ID);
            android.util.Log.i("CarHomeDiPlay", "đã đóng DiPlay, thoát chia đôi");
        } catch (Exception e) {
            android.util.Log.w("CarHomeDiPlay", "không thoát được chia đôi: " + e);
            MinAiCommands.closeApps(this, new String[]{CarPlayChoice.DIPLAY});
        }
    }

    @Override public void onTileLongPress(int i) {
        startActivity(new Intent(this, AppListActivity.class), fromRect(i));
    }

    @Override public void onMediaCard() {
        // Zing đang phát (2026-11-26): mở màn hình đang phát của Zing thay vì app nhạc của xe
        if (mediaCur != null && ZingLink.PKG.equals(mediaCur.getPackageName()) && ZingLink.openPlayer(this)) return;
        if (!launchExpanded(TARGETS[TILE_MUSIC], 10)) onTile(TILE_MUSIC);
    }

    @Override public void onNeshan() { openNeshan(); }
    @Override public void onTelewebion() { openTelewebion(); }
    @Override public void onCam360() { openCam360(); }
    @Override public void onDvr() { openDvr(); }
    @Override public void onBluetooth() { openBluetooth(); }
    @Override public void onWifiQuick() { MinAiCommands.run(this, MinAiView.CMD_WIFI); }
    @Override public void onGallery() { openGallery(); }

    @Override public void onAllApps() {
        startActivity(new Intent(this, AppListActivity.class), fromRect(15));
    }

    /**
     * Mở app đầu tiên có trên máy trong danh sách gói: ô vừa chạm (which: 0..5 ô, 10 thẻ nhạc) bung kín màn hình trước
     * (LaunchExpand), bung xong mới mở app (2026-11-23). False nếu không có gói nào.
     */
    private boolean launchExpanded(String[] packages, int which) {
        PackageManager pm = getPackageManager();
        for (String p : packages) {
            Intent it = pm.getLaunchIntentForPackage(p);
            if (it == null) continue;
            final Intent launch = it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            android.graphics.Rect rr = view.screenRect(which);
            if (rr == null || expand.getWidth() == 0) {
                try { startActivity(launch); return true; } catch (RuntimeException ignored) { continue; }
            }
            android.graphics.drawable.Drawable icon = null;
            try { icon = pm.getApplicationIcon(p); } catch (Exception ignored) { }
            float sc = view.designScale();
            view.settle(); // màn hình chính đứng yên, luồng vẽ chỉ lo ô bung
            expand.start(rr, (which == 10 ? 32 : 30) * sc, Theme.current(this).base, icon,
                    (which == 10 ? 96 : 76) * sc, () -> {
                        try {
                            startActivity(launch, android.app.ActivityOptions.makeCustomAnimation(this,
                                    R.anim.carhome_launch_in, R.anim.carhome_hold).toBundle());
                        } catch (RuntimeException e) {
                            expand.reset();
                            view.setRunning(true);
                            Toast.makeText(this, "Không mở được ứng dụng", Toast.LENGTH_SHORT).show();
                        }
                    });
            return true;
        }
        return false;
    }

    /** Hiệu ứng mở màn hình Ứng dụng: cửa sổ mới phóng to từ đúng ô vừa bấm (hệ thống vẽ, gần như không tốn thêm RAM). */
    private Bundle fromRect(int which) {
        android.graphics.Rect rr = view.screenRect(which);
        if (rr == null) return null;
        return android.app.ActivityOptions.makeScaleUpAnimation(view, rr.left, rr.top, rr.width(), rr.height()).toBundle();
    }

    @Override public void onThemeToggle() {
        boolean light = !Theme.savedLight(this);
        Theme.saveLight(this, light);
        view.setTheme(Theme.current(this));
    }

    @Override public void onMediaKey(int which) {
        // Điều khiển thẳng phiên phát nhạc đang hoạt động (cần MEDIA_CONTENT_CONTROL). Phím media qua
        // AudioManager không tới được nhạc Bluetooth trên xe này.
        MediaController mc = activeController(this);
        if (mc != null) {
            MediaController.TransportControls tc = mc.getTransportControls();
            PlaybackState st = mc.getPlaybackState();
            if (which < 0) tc.skipToPrevious();
            else if (which > 0) tc.skipToNext();
            else if (st != null && st.getState() == PlaybackState.STATE_PLAYING) tc.pause();
            else tc.play();
            handler.postDelayed(new Runnable() { @Override public void run() { pickController(true); refreshMediaView(); } }, 400);
            return;
        }
        int code = which < 0 ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : which > 0 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        handler.postDelayed(new Runnable() { @Override public void run() { pickController(true); refreshMediaView(); } }, 300);
    }

    static boolean launchFirst(Context c, String[] packages) { return launchFirst(c, packages, null); }

    static boolean launchFirst(Context c, String[] packages, Bundle options) {
        PackageManager pm = c.getPackageManager();
        for (String p : packages) {
            Intent it = pm.getLaunchIntentForPackage(p);
            if (it == null) continue;
            try {
                c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options);
                return true;
            } catch (RuntimeException ignored) { /* thử gói kế tiếp */ }
        }
        return false;
    }

    /** Đọc bài đang phát từ phiên phát nhạc đang hoạt động, nếu hệ thống cho phép. */
    // ---------- Giờ, nhiệt độ ngoài trời, điều hoà cho các kiểu có xe ở giữa ----------
    // Đọc số 4 lần mỗi giây khi màn hình chính hiện (trước là 1 lần/giây → màn chào Sport trễ tới 1 giây, chủ xe thấy
    // "hơi trễ" 2026-11-23). Mỗi lần chỉ là một lệnh đọc nhỏ tới dịch vụ CAN.
    private static final long GEAR_MS = 250;
    // 30/11 (chủ xe thấy chạm có độ trễ): đọc dịch vụ xe trên LUỒNG PHỤ, luồng chính (luồng nhận chạm, vẽ) chỉ nhận kết quả.
    // Trước đây luồng chính tự hỏi 4 lần / giây — dịch vụ của hãng trả lời chậm là chạm phải xếp hàng chờ.
    private static android.os.Handler carBg;
    static synchronized android.os.Handler carBg() {
        if (carBg == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("CarHomeCan");
            t.start();
            carBg = new android.os.Handler(t.getLooper());
        }
        return carBg;
    }
    // Điều hoà: 0,5 giây / lần (30/11, chủ xe muốn số theo kịp lúc xoay núm; trước 3 giây). Xăng 30 giây.
    private static final long AIR_MS = 500;
    private volatile boolean carReading;
    private final Runnable gearTick = new Runnable() {
        @Override public void run() {
            handler.postDelayed(this, GEAR_MS);
            if (carReading) return; // lần đọc trước chưa xong (dịch vụ xe chậm): không chồng thêm
            long now = SystemClock.uptimeMillis();
            final boolean wantAir = view != null && view.hasCenter() && (carInfoAt == 0 || now - carInfoAt >= AIR_MS);
            if (wantAir) carInfoAt = now;
            final boolean wantFuel = wantAir && (fuelAt == 0 || now - fuelAt > 30_000);
            if (wantFuel) fuelAt = now;
            carReading = true;
            carBg().post(() -> {
                try {
                    int g = CarInfo.gear();
                    CarInfo.Air a = null;
                    int out = CarInfo.UNKNOWN;
                    if (wantAir) {
                        // Ưu tiên nhiệt độ ngoài trời trong gói điều hoà: trên xe (2026-11-23) lệnh "nhiệt độ môi trường"
                        // (TX_AMBIENT) luôn trả 0 trong khi gói điều hoà có số đúng. Chỉ dùng lệnh kia khi không đọc được điều hoà.
                        a = CarInfo.air();
                        if (a != null && a.outsideTemp > -40 && a.outsideTemp < 70) out = Math.round(a.outsideTemp);
                        else {
                            out = CarInfo.outsideTemperature();
                            if (out == 0) out = CarInfo.UNKNOWN; // 0 từ lệnh này coi như chưa có số
                        }
                    }
                    final CarInfo.Air fa = a;
                    final int o = out;
                    final float[] f = wantFuel ? CarInfo.fuel() : null;
                    handler.post(() -> {
                        if (view == null) return;
                        if (wantAir) applyCarInfo(fa, o, wantFuel, f);
                        refreshDriveMode(g);
                    });
                } catch (Throwable e) {
                    android.util.Log.w("CarHomeCan", "đọc xe lỗi: " + e); // lỗi trên luồng phụ không được làm sập Car Home
                } finally { carReading = false; }
            });
        }
    };

    /**
     * Tự đổi giao diện (AutoTheme): chỉ chạy trong tick (tick dừng khi Car Home bị app khác che). Bỏ qua khi YouTube / CarPlay
     * toàn màn hình, khi cửa sổ không có tiêu điểm (bảng MinAI…), và 1,5 giây đầu sau khi quay về (đang hiện dần).
     */
    private void autoTheme() {
        if (view == null || !hasWindowFocus() || view.ytFull() || view.carPlaySnap() == HomeView.SNAP_FULL && view.carPlayMode()) return;
        if (SystemClock.uptimeMillis() - sResumedAt < 1500 || view.morphing() || view.touching() || !AutoTheme.due(this)) return;
        int n = AutoTheme.next(this, view.style());
        // Đang mở YouTube / CarPlay: bỏ qua kiểu làm đổi chỗ khung app ("Hai nửa" ↔ kiểu có xe) — khung CarPlay đổi cỡ thì hộp phải
        // mở lại (iPhone mất kết nối vài giây), YouTube phải dựng lại màn hình ảo (nhánh rà soát CarPlay chỉ ra 27/11)
        if (view.mapMode() || view.carPlayMode())
            for (int k = 0; k < HomeStyle.COUNT && HomeStyle.hasCar(n) != HomeStyle.hasCar(view.style()); k++) n = AutoTheme.next(this, n);
        // Đổi cả bố cục (nếu bật): chỉ khi KHÔNG mở YouTube / bản đồ / CarPlay (khung app dời chỗ phải dựng lại) — lúc đó chỉ đổi kiểu
        int l = view.layoutId();
        if (AutoTheme.layouts(this) && !view.mapMode() && !view.carPlayMode()) l = (l + 1) % Layouts.COUNT;
        AutoTheme.done(this);
        HomeStyle.save(this, n);
        if (l != view.layoutId()) Layouts.save(this, l);
        android.util.Log.i("CarHomeAutoTheme", "tự đổi giao diện → " + HomeStyle.NAMES[n] + " · bố cục " + l);
        view.switchTo(n, Theme.current(this), l, () -> { placeNav(); syncMap(); placeCarPlay(); });
    }

    /** Chỉ để thử trên máy ảo: số giả (CarInfo.GEAR_*), đặt qua lệnh thử "fakegear". */
    static int debugGear = CarInfo.UNKNOWN;

    /**
     * Mỗi giây khi màn hình chính hiện: đọc số đang vào; Sport (gạt cần sang ngang khi ở D) → giao diện tông đỏ, rời Sport
     * → trở lại. Đọc được mới đổi (không đọc được thì giữ nguyên).
     */
    private void refreshDriveMode(int g) {
        if (g == CarInfo.UNKNOWN) g = debugGear;
        lastGear = g;
        pushDrive();
        if (g == CarInfo.UNKNOWN) return;
        boolean sp = g == CarInfo.GEAR_SPORT;
        if (sp == Theme.sport) return;
        Theme.sport = sp;
        view.setThemeAnimated(Theme.current(this));
        // Vừa gạt sang Sport trong lúc đang ở màn hình Car Home → màn chào Sport 5 giây. Rời Sport thì tắt sớm.
        if (!BuildConfig.LITE && sp && splash == null && hasWindowFocus() && Features.on(this, Features.SPORT)) { // bản chia sẻ: không có video Sport
            if (mapPanel != null) mapPanel.pause(true); // nhường chip cho video màn chào
            splash = SportSplash.show((android.view.ViewGroup) findViewById(android.R.id.content), () -> {
                splash = null;
                Theme.trimGpu(); // xong màn chào: dọn bộ đệm video / lớp tạm
                if (mapPanel != null) mapPanel.pause(false);
            });
        } else if (!sp && splash != null) {
            splash.finish(false);
        }
    }

    private SportSplash splash;

    private long carInfoAt;
    /** Chỉ để thử trên máy ảo (không có dịch vụ xe): đặt qua lệnh thử "fakecar" của BackGestureService. */
    static int debugOutside = CarInfo.UNKNOWN;
    static String debugAc;
    private int lastOutside = CarInfo.UNKNOWN;
    private String lastAc;
    private static final String[] DAYS = {"یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه", "شنبه"};

    // Dải số P R N D / nhiệt độ đặt điều hoà / mức gió (2026-11-27). Không đọc được thì để trống (HomeView ẩn phần đó).
    static float debugCabin = Float.NaN;
    static int debugFan = -1;
    private int lastGear = CarInfo.UNKNOWN, lastFan = -1, lastPower = -1;
    private float lastCabin = Float.NaN;
    private long fuelAt;

    private void pushDrive() {
        if (view == null) return;
        boolean dbg = lastPower < 0 && debugFan >= 0;
        view.setDrive(lastGear, !Float.isNaN(lastCabin) ? lastCabin : debugCabin, dbg ? debugFan : lastFan, dbg ? 1 : lastPower);
    }

    /** Mỗi giây: giờ theo máy chủ (đồng hồ xe lệch 1 giờ). Điều hoà / nhiệt độ ngoài trời: gearTick. */
    private void refreshCarInfo() {
        if (!view.hasCenter()) return;
        java.util.Calendar cal = java.util.Calendar.getInstance(MinAiServer.VN);
        cal.setTimeInMillis(MinAiServer.realNow(this));
        String clock = String.format(java.util.Locale.US, "%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY),
                cal.get(java.util.Calendar.MINUTE));
        String date = DAYS[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1] + ", " + cal.get(java.util.Calendar.DAY_OF_MONTH)
                + " tháng " + (cal.get(java.util.Calendar.MONTH) + 1);
        lastClock = clock;
        lastDate = date;
        // điều hoà / nhiệt độ ngoài trời / xăng: đọc ở gearTick (luồng phụ, 0,5 giây)
        view.setCarInfo(clock, date, lastOutside != CarInfo.UNKNOWN ? lastOutside : debugOutside,
                lastAc != null ? lastAc : debugAc);
    }

    private String lastClock = "--:--", lastDate = "";

    /** Kết quả đọc điều hoà / nhiệt độ / xăng từ luồng phụ → cập nhật màn hình (luồng chính). */
    private void applyCarInfo(CarInfo.Air a, int out, boolean gotFuel, float[] f) {
        lastOutside = out < -40 || out > 70 ? CarInfo.UNKNOWN : out;
        if (gotFuel) view.setFuel(f == null ? Float.NaN : f[0], f == null ? Float.NaN : f[1]);
        // dải số: NHIỆT ĐỘ ĐẶT CỦA ĐIỀU HOÀ (chủ xe chỉnh 27/11; không phải nhiệt độ trong xe — xe trả -1 cho số đó)
        lastCabin = a != null ? a.temperature : Float.NaN;
        lastFan = a != null && a.windSpeed >= 0 && a.windSpeed <= 8 ? a.windSpeed : -1;
        lastPower = a == null ? -1 : a.power ? 1 : 0;
        pushDrive();
        if (a == null) lastAc = null;
        else if (!a.power) lastAc = "Điều hoà tắt";
        else {
            String temp = a.temperature <= 16 ? "LO" : a.temperature >= 32 ? "HI" : Math.round(a.temperature) + "°";
            lastAc = "Điều hoà " + temp + " · gió " + a.windSpeed;
        }
        view.setCarInfo(lastClock, lastDate, lastOutside != CarInfo.UNKNOWN ? lastOutside : debugOutside,
                lastAc != null ? lastAc : debugAc);
    }

    // ---------- Nhạc đang phát (tối ưu 2, 2026-11-26): KHÔNG hỏi app nhạc mỗi giây nữa ----------
    // Trước: mỗi giây gọi getActiveSessions + getMetadata (kéo cả ảnh bìa qua binder) + thu nhỏ ảnh lại. Giờ: nhớ phiên đang
    // dùng và nghe app nhạc báo đổi bài / đổi trạng thái (MediaController.Callback); mỗi giây chỉ tự tính thời gian bài từ
    // trạng thái đã có. Chọn lại phiên mỗi 5 giây (để thấy app khác vừa bắt đầu phát) hoặc ngay khi phiên cũ bị đóng.
    private MediaController mediaCur;
    private MediaMetadata mediaMd;
    private PlaybackState mediaSt;
    private boolean artDirty = true;
    private long lastPick;

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { mediaMd = m; artDirty = true; if (resumed) refreshMediaView(); }
        @Override public void onPlaybackStateChanged(PlaybackState st) { mediaSt = st; if (resumed) refreshMediaView(); }
        @Override public void onSessionDestroyed() { pickController(true); if (resumed) refreshMediaView(); }
    };

    private void pickController(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastPick < 5000) return;
        lastPick = now;
        MediaController mc = activeController(this);
        boolean same = mc == null ? mediaCur == null
                : mediaCur != null && mediaCur.getSessionToken().equals(mc.getSessionToken());
        if (same) return;
        if (mediaCur != null) try { mediaCur.unregisterCallback(mediaCb); } catch (RuntimeException ignored) { }
        mediaCur = mc;
        mediaMd = mc == null ? null : mc.getMetadata();
        mediaSt = mc == null ? null : mc.getPlaybackState();
        artDirty = true;
        if (mc != null) try { mc.registerCallback(mediaCb, handler); } catch (RuntimeException ignored) { }
    }

    private void refreshMedia() {
        pickController(false);
        refreshMediaView();
    }

    private void refreshMediaView() {
        MediaController mc = mediaCur;
        if (mc == null) {
            view.setMedia(false, UiLang.isEnglish(this) ? "Music" : "پخش‌کننده موسیقی", UiLang.isEnglish(this) ? "Tap to open music" : "برای باز کردن موسیقی لمس کنید", UiLang.isEnglish(this) ? "MUSIC" : "موسیقی", 0, 0, false);
            if (artDirty) { view.setArt(null); artDirty = false; }
            return;
        }
        MediaMetadata md = mediaMd;
        if (artDirty) { view.setArt(art(md)); artDirty = false; } // ảnh bìa chỉ xử lý khi đổi bài / đổi phiên
        PlaybackState st = mediaSt;
        String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        long pos = 0;
        if (st != null) {
            pos = st.getPosition();
            if (playing) pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        // Bluetooth / nhạc hãng có lúc tên bài rỗng → hiện "Nhạc" (thanh nhạc nhỏ dưới xe trống chữ, thấy trên xe 2026-11-23)
        view.setMedia(true, android.text.TextUtils.isEmpty(title) ? "Nhạc" : title, artist == null ? "" : artist,
                playing ? "ĐANG PHÁT" : "TẠM DỪNG", Math.max(0, pos), Math.max(0, dur), playing);
    }

    // Ảnh bìa: giữ một bản thu nhỏ duy nhất (tối đa 256 px, khoảng 256 KB), chỉ tạo lại khi bài đổi ảnh.
    private Object artKey;
    private Bitmap artSmall;

    private Bitmap art(MediaMetadata md) {
        if (md == null) return remember(null, null);
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (b != null) return b == artKey ? artSmall : remember(b, shrink(b));
        String uri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
        if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        if (uri == null) return remember(null, null);
        if (uri.equals(artKey)) return artSmall;
        return remember(uri, load(Uri.parse(uri)));
    }

    private Bitmap remember(Object key, Bitmap small) {
        artKey = key;
        artSmall = small;
        return small;
    }

    private static Bitmap shrink(Bitmap b) {
        int max = Math.max(b.getWidth(), b.getHeight());
        if (max <= 256) return b;
        float k = 256f / max;
        return Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
    }

    private Bitmap load(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 256) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Bitmap b = BitmapFactory.decodeStream(in, null, o);
                return b == null ? null : shrink(b);
            }
        } catch (Exception e) {
            return null; // không đọc được ảnh: dùng biểu tượng nốt nhạc
        }
    }

    static MediaController activeController(Context c) {
        try {
            MediaSessionManager msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list;
            try {
                list = msm.getActiveSessions(null); // cần quyền MEDIA_CONTENT_CONTROL
            } catch (SecurityException e) {
                list = msm.getActiveSessions(new ComponentName(c, MediaListener.class)); // cần quyền truy cập thông báo
            }
            // Ưu tiên phiên đang phát; nếu không có thì lấy phiên mới nhất.
            for (MediaController mc : list) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
            return list.isEmpty() ? null : list.get(0);
        } catch (RuntimeException e) {
            return null; // chưa được cấp quyền đọc phiên phát nhạc
        }
    }

    /** باز کردن مسیریاب نشان (اپ اصلی یا نسخه تمام‌صفحه وب https://neshan.org/) */
    void openNeshan() {
        if (!launchFirst(this, new String[]{"org.rajman.neshan.traffic.tehran.navigator"})) {
            WebPanelActivity.open(this, "مسیریاب نشان", "https://neshan.org/");
        }
    }

    /** باز کردن تلوبیون (اپ اصلی یا نسخه تمام‌صفحه وب https://telewebion.ir) */
    void openTelewebion() {
        if (!launchFirst(this, new String[]{"ir.telewebion"})) {
            WebPanelActivity.open(this, "تلوبیون", "https://telewebion.ir");
        }
    }

    /** باز کردن دوربین ۳۶۰ درجه فابریک (mode 503, func 402=1) یا نمایش زنده Camera 5 */
    void openCam360() {
        if (!AdayoCanbus.setAvmOpen(this, true)) {
            openDvr();
        }
    }

    /** باز کردن بلوتوث و تماس فابریک */
    void openBluetooth() {
        if (!launchFirst(this, new String[]{AdayoCanbus.PKG_BT})) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Toast.makeText(this, "تنظیمات بلوتوث باز نشد", Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** باز کردن آلبوم و گالری فابریک */
    void openGallery() {
        if (!launchFirst(this, new String[]{AdayoCanbus.PKG_GALLERY, AdayoCanbus.PKG_MEDIA})) {
            Toast.makeText(this, "برنامه آلبوم یافت نشد", Toast.LENGTH_SHORT).show();
        }
    }

    /** باز کردن یوتیوب با فالبک هوشمند (riutube / SmartTube / YouTube / وب) */
    void openYouTubeSmart() {
        String[] pkgs = {"vn.carhome.youtube", "org.smarttube.stable", "com.google.android.youtube", "org.schabi.newpipe"};
        if (!launchFirst(this, pkgs)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Toast.makeText(this, "اپلیکیشن یوتیوب پیدا نشد", Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** باز کردن دوربین ثبت وقایع / مدیریت دوربین‌ها و فلش USB */
    void openDvr() {
        startActivity(new Intent(this, DvrActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
