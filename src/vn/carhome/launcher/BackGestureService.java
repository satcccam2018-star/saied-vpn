// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * Cử chỉ trên mọi ứng dụng:
 * - Vuốt từ cạnh trái sang phải = nút Back.
 * - Vuốt từ mép dưới lên = mở Car Home. Khi bảng điều khiển kéo xuống của hãng đang mở (bảng đó đóng bằng cách
 *   vuốt lên), dải mép dưới cho chạm đi xuyên qua xuống bảng.
 *
 * Dịch vụ đặt hai dải trong suốt hẹp ở mép trái và mép dưới (dải không vẽ gì), viên RAM (StatsOverlay) và MinAI gọn ở
 * giữa phía trên (MinAiBar, ẩn lúc chờ).
 * Dịch vụ chỉ xem danh sách cửa sổ (vị trí, kích thước) khi có cửa sổ mở/đóng và lúc vuốt lên, để biết bảng
 * của hãng có đang mở không; không đọc chữ trên màn hình.
 */
public final class BackGestureService extends AccessibilityService {
    /** Bề rộng dải bắt cử chỉ ở mép trái (dp). Chạm trong dải này sẽ không tới app bên dưới. */
    private static final int EDGE_DP = 24;
    /**
     * Chừa trống góc trên-trái (28/11, chủ xe yêu cầu sau khi không bấm được nút ✕ của quảng cáo WYN): nút ✕ / mũi tên quay lại
     * của nhiều app nằm sát góc này, bị dải vuốt Back (24 điểm sát mép trái) che mất nửa. Dải chỉ bắt đầu từ dưới 88 điểm.
     */
    private static final int EDGE_TOP_FREE_DP = 88;
    /** Quãng kéo ngang tối thiểu để tính là vuốt (dp). */
    private static final int SWIPE_DP = 56;

    /** Bề cao dải bắt cử chỉ ở mép dưới (dp) và quãng kéo lên tối thiểu (dp). */
    private static final int BOTTOM_DP = 24, SWIPE_UP_DP = 80;

    private View edge, bottom;
    private WindowManager.LayoutParams edgeLp;
    private BackSwipeFx backFx;
    private WindowManager.LayoutParams bottomLp;
    private AirHud airHud;
    private StatsOverlay stats;
    /** Gỡ cuộc gọi treo trên app gọi điện của hãng (CallWatchdog). */
    private CallWatchdog callWatch;
    /** Tự mở lại video khi SmartTube kẹt "đang tải" (SmartTubeRescue). */
    private SmartTubeRescue tubeRescue;
    /** Điều khiển SmartTube bằng phím vô lăng như remote TV (RemoteMode). */
    private RemoteMode remote;
    private TireWatch tireWatch;
    /** Cầu GPS: GPS USB → nguồn "gps" của Android cho app khác (GpsBridge). Chỉ khi chủ xe bật công tắc. */
    private GpsBridge gpsBridge;
    /** Giữ màn hình xe luôn ngang (OrientationLock). */
    private OrientationLock orientLock;
    /** Ghi lại cảnh báo của app WYN khi xe chạy (WynLog). */
    private WynLog wynLog;
    private AudioBridge audio;
    private boolean panelOpen;
    private MinAiBar minAi;
    private VoiceKey voiceKey;
    private static BackGestureService instance;

    static BackGestureService instance() { return instance; }

    /**
     * Dựng mọi thứ Car Home vẽ trên màn hình: dải vuốt mép trái (Back), mép dưới (thanh home), viên RAM + Wi-Fi, MinAI,
     * cầu nối âm lượng. Tạm dừng Car Home (CarHomePause) thì gỡ hết bằng stopUi().
     */
    void startUi() {
        if (edge != null) return;
        Features.load(this);
        final float d = getResources().getDisplayMetrics().density;
        final float trigger = SWIPE_DP * d;
        edge = new View(this);
        final BackSwipeFx fx = new BackSwipeFx(this);
        backFx = fx;
        // Vuốt từ mép trái = Back, có hiệu ứng kiểu điện thoại đời mới (BackSwipeFx, 2026-11-23): mũi tên theo ngón tay,
        // thả tay đủ xa mới Back (kéo ngón về mép để huỷ), màn hình cũ thu nhỏ trượt sang phải.
        edge.setOnTouchListener(new View.OnTouchListener() {
            private float x0, y0;
            private boolean vertical;

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        x0 = e.getRawX();
                        y0 = e.getRawY();
                        vertical = false;
                        int[] loc = new int[2];
                        v.getLocationOnScreen(loc);
                        fx.begin(loc[0], y0);
                        break;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - x0, dy = Math.abs(e.getRawY() - y0);
                        if (dy > 60 * d && dy > dx * 1.5f) vertical = true; // vuốt dọc: không phải Back
                        fx.move(vertical ? 0 : Math.max(0, dx) / trigger, e.getRawY());
                        break;
                    }
                    case MotionEvent.ACTION_UP: {
                        float dx = e.getRawX() - x0, dy = Math.abs(e.getRawY() - y0);
                        boolean back = !vertical && dx >= trigger && dx > dy * 1.5f;
                        fx.end(back, new Runnable() {
                            @Override public void run() { performGlobalAction(GLOBAL_ACTION_BACK); }
                        });
                        break;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        fx.end(false, null);
                        break;
                    default:
                        break;
                }
                return true;
            }
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Math.round(EDGE_DP * d), WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.START | Gravity.TOP;
        lp.y = Math.round(EDGE_TOP_FREE_DP * d); // chừa góc trên-trái cho nút ✕ / quay lại của app
        lp.setTitle("CarHomeBackEdge");
        edgeLp = lp;
        if (!Features.on(this, Features.BACK)) { // tắt trong Cài đặt: dải mép trái không nhận chạm, chạm xuyên xuống app
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            edge.setVisibility(View.GONE);
        }
        try {
            ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).addView(edge, lp);
        } catch (RuntimeException e) {
            edge = null;
        }
        addBottomEdge(d);
        stats = StatsOverlay.show(this);
        if (!BuildConfig.LITE) airHud = AirHud.start(this); // bảng nhiệt độ / gió khi xoay núm điều hoà (mẫu 3E)
        if (Features.on(this, Features.LANDSCAPE)) orientLock = OrientationLock.show(this);
        audio = new AudioBridge(this); // núm âm lượng của xe chỉnh được tiếng app cài thêm
        showMinAiOverlay(); // viên MinAI nhỏ luôn hiện ở giữa phía trên (bản chia sẻ: không có)
        callWatch = new CallWatchdog(this);
        if (!BuildConfig.LITE) UsbGps.startShared(this); // vị trí xe cho bản đồ và MinAI tìm đường
        tubeRescue = new SmartTubeRescue(this);
        remote = new RemoteMode(this); // luôn có: viên bi điều khiển ô YouTube; SmartTube / bản đồ theo công tắc REMOTE
        remote.tubeEnabled = Features.on(this, Features.REMOTE);
        if (!BuildConfig.LITE) VendorVoice.apply(this); // nhường micro cho MinAI (xe không root cũng làm được)
        if (Features.on(this, Features.TIRE)) tireWatch = new TireWatch(this); // nghe tin lốp của xe (chỉ đọc)
        CarStats.start(this); // ghi vòng tua / xăng / ắc quy cho mục Thông số xe (chỉ đọc; công tắc Features.STATS xét trong vòng ghi)
        if (!BuildConfig.LITE && Features.on(this, Features.GPS_BRIDGE)) gpsBridge = new GpsBridge(this); // chủ xe đã bật công tắc
        if (!BuildConfig.LITE && Features.on(this, Features.WYN_LOG)) wynLog = new WynLog(this);
    }

    /** Công tắc trong Cài đặt Car Home vừa đổi: bật / tắt ngay các phần đang chạy. */
    void applyFeatures() {
        main.post(() -> {
            boolean paused = CarHomePause.isPaused(this);
            if (edge != null && edgeLp != null) {
                boolean on = Features.on(this, Features.BACK);
                if (on) edgeLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                else edgeLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                edge.setVisibility(on ? View.VISIBLE : View.GONE);
                try { ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).updateViewLayout(edge, edgeLp); }
                catch (RuntimeException e) { android.util.Log.w("CarHomeFeatures", "không đổi được dải Back: " + e); }
            }
            if (stats != null) stats.invalidate();
            YtPanel.sendFill();
            if (!Features.on(this, Features.RECENTS)) RecentsPanel.hide();
            if (!paused) {
                boolean rm = Features.on(this, Features.REMOTE);
                if (remote == null) remote = new RemoteMode(this);
                remote.tubeEnabled = rm;
                boolean tw = Features.on(this, Features.TIRE);
                if (tw && tireWatch == null) tireWatch = new TireWatch(this);
                else if (!tw && tireWatch != null) { tireWatch.destroy(); tireWatch = null; }
            }
            boolean ol = Features.on(this, Features.LANDSCAPE);
            if (ol && orientLock == null) orientLock = OrientationLock.show(this);
            else if (!ol && orientLock != null) { orientLock.remove(); orientLock = null; }
            boolean wl = !BuildConfig.LITE && Features.on(this, Features.WYN_LOG);
            if (wl && wynLog == null) wynLog = new WynLog(this);
            else if (!wl && wynLog != null) { wynLog.destroy(); wynLog = null; }
            boolean gb = !BuildConfig.LITE && Features.on(this, Features.GPS_BRIDGE);
            if (gb && gpsBridge == null) gpsBridge = new GpsBridge(this);
            else if (!gb && gpsBridge != null) { gpsBridge.destroy(); gpsBridge = null; }
            boolean aw = !BuildConfig.LITE && Features.on(this, Features.AUTO_WINDOW);
            if (aw && autoWindow == null) autoWindow = new AutoWindow(this);
            else if (!aw && autoWindow != null) { autoWindow.destroy(); autoWindow = null; }
            if (!Features.on(Features.CLUSTER)) ClusterNav.end(false);
            if (!BuildConfig.LITE) VendorVoice.apply(this);
            android.util.Log.i("CarHomeFeatures", "đã áp dụng công tắc");
        });
    }

    /** Gỡ mọi thứ Car Home vẽ trên màn hình (tạm dừng Car Home). Dịch vụ vẫn chạy để nghe phím bật lại. */
    void stopUi() {
        RecentsPanel.hide();
        stopVoice();
        followUp = null;
        askSongs = null;
        NavGuide.stop(); // tạm dừng Car Home: bỏ luôn tuyến đang dẫn, đồng hồ táp-lô không giữ mũi tên cũ
        if (backFx != null) backFx.cancel();
        for (View v : new View[]{edge, bottom}) {
            if (v == null) continue;
            try {
                ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(v);
            } catch (RuntimeException e) { android.util.Log.w("CarHomePause", "không gỡ được cửa sổ: " + e); }
        }
        edge = bottom = null;
        bottomLp = null;
        if (stats != null) stats.remove();
        if (airHud != null) { airHud.remove(); airHud = null; }
        if (orientLock != null) { orientLock.remove(); orientLock = null; }
        stats = null;
        if (audio != null) audio.destroy();
        audio = null;
        hideMinAiOverlay();
        if (callWatch != null) callWatch.destroy();
        callWatch = null;
        if (gpsBridge != null) { gpsBridge.destroy(); gpsBridge = null; }
        if (wynLog != null) { wynLog.destroy(); wynLog = null; }
        UsbGps.stopShared();
        if (tubeRescue != null) tubeRescue.destroy();
        tubeRescue = null;
        if (remote != null) remote.destroy();
        remote = null;
        if (tireWatch != null) tireWatch.destroy();
        tireWatch = null;
    }

    @Override protected void onServiceConnected() {
        DiPlayNav.start(); // chỉ dẫn rẽ của DiPlay (nhật ký) → đồng hồ taplo
        android.util.Log.i("CarHomePause", "dịch vụ nối, edge=" + (edge != null));
        instance = this;
        Features.load(this);
        AirGuard.install(); // chặn bảng điều hoà của hãng khi đang xem riutube (trước khi nó hiện)
        CarLog.apply(this); // ghi nhật ký xe (nếu chủ xe bật trong Cài đặt → Nhật ký), chạy cả khi Car Home tạm dừng
        SendInbox.start(this); // "Gửi lên xe": link YouTube từ điện thoại qua máy chủ MinAI
        if (autoWindow == null && !BuildConfig.LITE && Features.on(this, Features.AUTO_WINDOW)) autoWindow = new AutoWindow(this); // khoá xe → đóng kính lái (chạy cả khi Car Home tạm dừng)
        if (!CarHomePause.isPaused(this)) startUi(); // đang tạm dừng (kể cả sau khi khởi động lại): không vẽ gì
        // Phím giọng nói trên vô lăng: MinAI nghe ngay; bấm lại khi đang nghe thì dừng.
        voiceKey = new VoiceKey(this, new VoiceKey.Listener() {
            @Override public void onVoiceKey() {
                if (CarHomePause.isPaused(BackGestureService.this)) return;
                if (!Features.on(BackGestureService.this, Features.MINAI_KEY)) return; // tắt trong Cài đặt (bấm 5 lần tạm dừng vẫn chạy)
                if (CallWatchdog.inCall) return; // đang có cuộc gọi: không mở mic MinAI chen vào cuộc gọi
                // Bấm liên tiếp (để tạm dừng Car Home): lần thứ hai trở đi không bật / tắt MinAI nữa, lần thứ hai đóng
                // lặng lẽ MinAI vừa mở (và cho nhạc chạy tiếp).
                if (lastVoicePress - prevVoicePress < RAPID_MS) {
                    if (minAi != null && minAi.isListening()) minAi.collapse();
                    return;
                }
                showMinAiOverlay();
                if (minAi != null) minAi.listen(); // đang nghe thì listen() dừng, chưa nghe thì bắt đầu
            }

            @Override public void onKeyPress(int keyCode) {
                if (keyCode == VoiceKey.KEYCODE_IVOKA || keyCode == VoiceKey.KEYCODE_C40D) {
                    prevVoicePress = lastVoicePress;
                    lastVoicePress = android.os.SystemClock.uptimeMillis();
                }
                // Chế độ điều khiển SmartTube: phím đã dùng làm remote thì không làm gì khác.
                if (!CarHomePause.isPaused(BackGestureService.this) && remote != null && remote.onPress(keyCode)) return;
                // Phím nhạc trên vô lăng khi Car Home giữ nguồn cho app cài thêm (SmartTube): chuyển sang app đó. Next mà
                // MinAI đang có hàng chờ bài thì sang bài chờ kế.
                if (!CarHomePause.isPaused(BackGestureService.this) && audio != null && audio.isHolding()) {
                    if (keyCode == AudioBridge.VKEY_NEXT && queue.active()) queue.skip();
                    else audio.mediaKey(keyCode);
                }
                // Nút nghe bấm 5 lần liên tiếp: tạm dừng / bật lại Car Home
                if (keyCode == CarHomePause.pauseKey(BackGestureService.this)) CarHomePause.onPress(BackGestureService.this);
            }
        });
        // Lệnh thử từ ADB (chỉ shell/hệ thống có quyền DUMP mới gửi được):
        // am broadcast -a vn.carhome.launcher.MINAI --es state listening(giả lập)|mic(nghe thật)|thinking|answer|offline|idle|close --es you ... --es answer ...
        registerReceiver(debug, new IntentFilter(ACTION_MINAI), "android.permission.DUMP", null);
        // Màn hình Zing báo "chủ xe chạm / vuốt màn hình": tắt chế độ chọn bằng viên bi (chỉ app cùng khoá gửi được)
        registerReceiver(remoteOff, new IntentFilter("vn.carhome.launcher.REMOTE_OFF"), "vn.carhome.zing.permission.LINK", null);
        // Nhắc việc: hẹn giờ lại sau khi dịch vụ lên; lời nhắc tới giờ lúc màn hình tắt thì nhắc khi màn hình bật.
        AutoTheme.markBoot(this); // máy vừa khởi động (nổ máy) — KHÔNG tính lần dịch vụ chạy lại sau khi Car Home sập
        IntentFilter on = new IntentFilter(Intent.ACTION_SCREEN_ON);
        on.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenOn, on);
        // Hỏi giờ máy chủ trước (biết độ lệch đồng hồ xe) rồi mới hẹn lại lời nhắc; không có mạng thì dùng độ lệch cũ.
        new Thread(new Runnable() {
            @Override public void run() {
                MinAiServer.health(BackGestureService.this);
                main.post(new Runnable() {
                    @Override public void run() {
                        Reminders.rescheduleAll(BackGestureService.this);
                        main.postDelayed(new Runnable() { @Override public void run() { fireReminders(); } }, 3000);
                    }
                });
            }
        }, "CarHomeClock").start();
    }

    static final String ACTION_MINAI = "vn.carhome.launcher.MINAI";
    private final BroadcastReceiver remoteOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { RemoteMode.userTouched(); }
    };
    private final BroadcastReceiver debug = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String st = i.getStringExtra("state");
            // Bản chia sẻ: chỉ nhận vài lệnh thử giao diện; lệnh bản đồ / MinAI / xe bỏ qua (mã bản đồ không có thư viện).
            if (BuildConfig.LITE && !java.util.Arrays.asList("recents", "homestyle", "fakegear", "remotemode", "remotepress",
                    "callcheck", "tuberescue").contains(st)) return;
            if ("close".equals(st)) { if (minAi != null) minAi.collapse(); return; }
            showMinAiOverlay();
            if ("listening".equals(st) && minAi != null) { minAi.demoListening(); return; }
            if ("mic".equals(st) && minAi != null) { minAi.listen(); return; }
            if ("voicekey".equals(st)) { // giả lập bấm phím giọng nói (máy ảo không có dịch vụ phím)
                if (minAi != null) minAi.listen();
                return;
            }
            if ("weather".equals(st) && minAi != null) {
                coolByWeather(minAi, i.hasExtra("out") ? i.getIntExtra("out", 0) : null);
                return;
            }
            if ("temp".equals(st) && minAi != null) { setTemperatureFromMinAi(minAi, i.getIntExtra("value", 24)); return; }
            if ("wind".equals(st) && minAi != null) {
                final MinAiBar v = minAi;
                v.show(MinAiView.THINKING, "", "Đang đặt gió mức " + i.getIntExtra("value", 2) + "…");
                climate().setWind(i.getIntExtra("value", 2), new ClimateControl.Result() {
                    @Override public void done(boolean ok, String m) { if (minAi == v) v.show(ok ? MinAiView.ANSWER : MinAiView.OFFLINE, "", m); }
                });
                return;
            }
            if ("play".equals(st) && minAi != null) {
                // thử: --es state play --es q "tên bài"  hoặc  --es say "mở bài hát …" (tách tên bài như câu nói)
                String q = i.hasExtra("say") ? MinAiCommands.songQuery(i.getStringExtra("say")) : i.getStringExtra("q");
                playOnYouTube(q, i.getStringExtra("mode"));
                return;
            }
            if ("actstatus".equals(st)) { // kích hoạt: ghi trạng thái ra nhật ký; --ez check true: hỏi máy chủ ngay; --ez reset true: xoá trạng thái (để thử)
                if (i.getBooleanExtra("reset", false)) Activation.reset(BackGestureService.this);
                if (i.hasExtra("code")) MinAiServer.saveToken(BackGestureService.this, i.getStringExtra("code")); // chỉ để thử trên máy ảo
                Runnable log = () -> android.util.Log.i("CarHomeKichHoat", "trạng thái=" + Activation.state(BackGestureService.this) + " được chạy=" + Activation.allowed(BackGestureService.this) + " · " + Activation.describe(BackGestureService.this));
                if (i.getBooleanExtra("check", false)) Activation.checkAsync(BackGestureService.this, (ok, msg) -> log.run()); else log.run();
                return;
            }
            if ("server".equals(st)) { // thử: --es state server --es base http://10.0.2.2:8787/minai/v1 (rỗng = gốc thật)
                MinAiServer.saveBase(BackGestureService.this, i.getStringExtra("base"));
                return;
            }
            if ("lights".equals(st)) { HomeView.debugLights = i.getIntExtra("on", -1); return; } // thử đèn pha trên hình: --ei on 1|0|-1
            if ("fakereply".equals(st) && minAi != null) { // thử Zing / YouTube không cần máy chủ (máy ảo chưa có mã xe):
                // --es state fakereply --es you "mở bài lạc trôi" [--es query "lạc trôi"] (query rỗng = máy chủ chỉ trả lời chữ)
                MinAiServer.Reply r = new MinAiServer.Reply();
                r.ok = true;
                r.you = String.valueOf(i.getStringExtra("you"));
                String q = i.getStringExtra("query");
                if (q != null && !q.isEmpty()) {
                    MinAiServer.Action a = new MinAiServer.Action();
                    a.type = "play_youtube";
                    a.query = q;
                    r.actions.add(a);
                    r.answer = "Đang mở " + q + ".";
                } else r.answer = "Tôi chưa hiểu.";
                if (i.hasExtra("action")) { // thử một lệnh máy chủ bất kỳ: --es action video
                    MinAiServer.Action a = new MinAiServer.Action();
                    a.type = i.getStringExtra("action");
                    a.app = i.getStringExtra("app"); // vd --es action open_app --es app video
                    a.query = "";
                    r.actions.add(a);
                    r.answer = "Xong.";
                }
                handleReply(minAi, r);
                return;
            }
            if ("ask".equals(st) && minAi != null) { // thử: --es state ask --es text "đặt điều hoà 23 độ"
                minAi.show(MinAiView.THINKING, "", MinAiBar.THINKING_TEXT);
                if (!askServer(minAi, null, i.getStringExtra("text"))) minAi.show(MinAiView.OFFLINE, "", "Chưa nhập mã xe cho máy chủ MinAI.");
                return;
            }
            if ("askvoice".equals(st) && minAi != null) { // thử đường /voice: gửi 1,5 giây tiếng 440 Hz thay giọng nói
                byte[] pcm = new byte[VoiceCapture.RATE * 3];
                for (int k = 0; k < pcm.length / 2; k++) {
                    short v = (short) (8000 * Math.sin(2 * Math.PI * 440 * k / VoiceCapture.RATE));
                    pcm[2 * k] = (byte) v;
                    pcm[2 * k + 1] = (byte) (v >> 8);
                }
                minAi.show(MinAiView.THINKING, "", MinAiBar.THINKING_TEXT);
                if (!askServer(minAi, pcm, null)) minAi.show(MinAiView.OFFLINE, "", "Chưa nhập mã xe cho máy chủ MinAI.");
                return;
            }
            if ("backfx".equals(st) && backFx != null && edge != null) { // thử: giả lập một lần vuốt Back mượt (1,2 giây)
                final int[] loc = new int[2];
                edge.getLocationOnScreen(loc);
                final float y = getResources().getDisplayMetrics().heightPixels / 2f;
                final long t0 = android.os.SystemClock.uptimeMillis();
                final float dur = i.getIntExtra("ms", 1200);
                backFx.begin(loc[0], y);
                main.post(new Runnable() {
                    @Override public void run() {
                        float t = (android.os.SystemClock.uptimeMillis() - t0) / dur;
                        if (t < 1f) { backFx.move(t * 1.3f, y + 20 * t); main.postDelayed(this, 16); return; }
                        backFx.end(true, new Runnable() { @Override public void run() { performGlobalAction(GLOBAL_ACTION_BACK); } });
                    }
                });
                return;
            }
            if ("pausekey".equals(st)) { // đặt mã nút nghe: --ei code N (đọc mã trong nhật ký CarHomeVoiceKey)
                CarHomePause.setPauseKey(BackGestureService.this, i.getIntExtra("code", CarHomePause.DEFAULT_KEY));
                return;
            }
            if ("remotepress".equals(st)) { // thử: giả một lần bấm phím vô lăng --ei code N (mã của hãng)
                final int code = i.getIntExtra("code", 0), times = i.getIntExtra("times", 1);
                for (int n = 1; n < times; n++) { // bấm liên tiếp cách 150 ms (giống tay người)
                    new android.os.Handler().postDelayed(new Runnable() { @Override public void run() {
                        if (remote != null) remote.onPress(code); } }, 150L * n);
                }
                if (remote != null && remote.onPress(code)) return;
                android.util.Log.i("CarHomeRemote", "phím " + code + " không dùng (chế độ " + RemoteMode.isActive() + ")");
                return;
            }
            if ("mapmode".equals(st)) { // thử: bật/tắt bản đồ trong Car Home --ez on true|false
                MainActivity a = MainActivity.sInstance;
                if (a != null) a.setMap(i.getBooleanExtra("on", true));
                return;
            }
            if ("fakegps".equals(st)) { // thử: --ef lat 21.02 --ef lon 105.85 --ef kmh 60 --ef bearing 90
                android.location.Location l = new android.location.Location("test");
                l.setLatitude(i.getFloatExtra("lat", 21.0285f));
                l.setLongitude(i.getFloatExtra("lon", 105.8542f));
                l.setSpeed(i.getFloatExtra("kmh", 0f) / 3.6f);
                l.setBearing(i.getFloatExtra("bearing", 0f));
                l.setAccuracy(5f);
                l.setTime(System.currentTimeMillis());
                UsbGps.injectTest(l);
                return;
            }
            if ("cpcmd".equals(st)) { // thử MinAI điều khiển CarPlay: --es op open|close|home|siri|answer|reject
                android.util.Log.i("CarHomeCarPlay", "thử lệnh " + i.getStringExtra("op") + ": "
                        + MainActivity.carPlayCommand(BackGestureService.this, i.getStringExtra("op")));
                return;
            }
            if ("cpsays".equals(st)) { // thử nhận câu nói: --es text "mở siri"
                android.util.Log.i("CarHomeCarPlay", "câu \"" + i.getStringExtra("text") + "\" → "
                        + MinAiCommands.carPlayOp(i.getStringExtra("text"), true));
                return;
            }
            if ("ytopen".equals(st)) { // thử "Gửi lên xe": --es url "<link YouTube>"
                SendInbox.handle(BackGestureService.this, "youtube", String.valueOf(i.getStringExtra("url")));
                return;
            }
            if ("ytvoice".equals(st)) { // thử: --es q "bài A|bài B" [--ez after true] = MinAI nghe "phát bài A xong phát bài B"
                java.util.ArrayList<String> qs = new java.util.ArrayList<>(java.util.Arrays.asList(String.valueOf(i.getStringExtra("q")).split("\\|")));
                MainActivity.showYouTubePanel();
                YtPanel.voice(BackGestureService.this, qs, i.getBooleanExtra("after", false), t -> android.util.Log.i("CarHomeYT", "MinAI nói: " + t));
                return;
            }
            if ("speedtest".equals(st)) { // thử tốc độ giả (vd. riutube > 60 km/h chỉ phát tiếng): --ei speed 63 (-1 = tắt thử)
                CarInfo.testSpeed = i.getIntExtra("speed", -1);
                return;
            }
            if ("gpsstatus".equals(st)) { android.util.Log.i("CarHomeGps", "trạng thái: " + UsbGps.status + " · cầu GPS: " + GpsBridge.status); return; }
            if ("mapnav".equals(st)) { // thử: giả MinAI trả hành động navigate (tuyến mẫu Nhà hát Lớn → Hồ Gươm)
                try {
                    org.json.JSONObject r = new org.json.JSONObject().put("type", "navigate").put("name", "Hồ Hoàn Kiếm")
                            .put("address", "Hàng Trống, Hoàn Kiếm, Hà Nội").put("distance_m", 1200).put("duration_s", 300).put("dest_lat", 21.03120).put("dest_lon", 105.85120)
                            .put("polyline", "cji_C_ibeS?`QsU??`Q}O?")
                            .put("steps", new org.json.JSONArray()
                                    .put(new org.json.JSONObject().put("sign", 0).put("text", "Đi về phía tây").put("distance_m", 300))
                                    .put(new org.json.JSONObject().put("sign", 2).put("street", "Lý Thái Tổ").put("distance_m", 400))
                                    .put(new org.json.JSONObject().put("sign", -2).put("street", "Tràng Thi").put("distance_m", 300))
                                    .put(new org.json.JSONObject().put("sign", 2).put("street", "Hàng Trống").put("distance_m", 300))
                                    .put(new org.json.JSONObject().put("sign", 4).put("text", "Đến nơi").put("distance_m", 0)));
                    NavGuide.start(r, false);
                    MapPanel.showRoute(r, true);
                    startActivity(new Intent(BackGestureService.this, MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_MAP, true)
                            .putExtra(MainActivity.EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (org.json.JSONException ignored) { }
                return;
            }
            if ("recents".equals(st)) { if (!BuildConfig.LITE) RecentsPanel.show(BackGestureService.this); return; } // thử: mở đa nhiệm
            if ("ytcar".equals(st)) { // máy ảo: điều hoà / xăng giả cho cột trái riutube: --ef temp 24 (0 = tắt) --ei wind 3 --ef pct 52
                YtPanel.testTemp = i.getFloatExtra("temp", Float.NaN); YtPanel.testWind = i.getIntExtra("wind", 3); YtPanel.testPct = i.getFloatExtra("pct", Float.NaN);
                return;
            }
            if ("ytnav".equals(st)) { // thử cột trái riutube: chỉ dẫn rẽ cố định (--ez off true = hết dẫn đường)
                if (i.getBooleanExtra("off", false)) ClusterNav.end(false);
                else ClusterNav.guide(ClusterNav.GS_GUIDING, i.getIntExtra("sign", 2), i.getIntExtra("next", 350), i.getIntExtra("dest", 6200), i.getIntExtra("sec", 840),
                        "Lạch Tray", String.valueOf(i.getStringExtra("road") == null ? "Lạch Tray" : i.getStringExtra("road")), "Nhà");
                return;
            }
            if ("clusterdemo".equals(st)) { clusterDemo(); return; } // thử đồng hồ + giọng đọc khi xe đỗ (chủ xe duyệt)
            if ("rastertest".equals(st)) { MapPanel.rasterTest = i.getBooleanExtra("on", true); return; } // thử: bản đồ ảnh như trên xe
            if ("navsim".equals(st)) { // thử: xe giả chạy dọc tuyến đang dẫn --ei kmh 30 (0 = dừng), --ef off 0 (mét lệch sang phải)
                navSim(i.getIntExtra("kmh", 30), i.getFloatExtra("off", 0f));
                return;
            }
            if ("maproute".equals(st)) { MapPanel.demoRoute(); return; } // thử: vẽ một tuyến mẫu
            if ("mapzoom".equals(st)) { MapPanel.zoom(i.getIntExtra("dir", 1)); return; }
            if ("cpzoom".equals(st)) { // thử thu phóng bản đồ CarPlay trên xe: --ei dir 1|-1 --ei method 1|2
                boolean ok = MainActivity.carPlayZoomTest(i.getIntExtra("dir", 1), i.getIntExtra("method", 2));
                android.util.Log.i("CarHomeRemote", "cpzoom dir=" + i.getIntExtra("dir", 1) + " method=" + i.getIntExtra("method", 2) + " → " + ok);
                return;
            }
            if ("remotemode".equals(st)) { // thử: bật/tắt thẳng --ez on true|false (bỏ qua điều kiện SmartTube)
                RemoteMode.testAnyApp = i.getBooleanExtra("any", false);
                if (remote != null) remote.setActive(i.getBooleanExtra("on", false));
                return;
            }
            if ("tuberescue".equals(st)) { // thử: SmartTubeRescue đọc được gì (chỉ ghi nhật ký)
                android.util.Log.i("SmartTubeRescue", "tuberescue: " + (tubeRescue == null ? "tắt" : tubeRescue.debugCheck()));
                return;
            }
            if ("airhud".equals(st)) { AirHud.test(i.getFloatExtra("t", 24), i.getIntExtra("w", 3)); return; } // thử bảng điều hoà: --ef t 24 --ei w 3
            if ("lagwatch".equals(st)) { LagWatch.start(i.getIntExtra("min", 5)); return; } // đo trễ chạm (CarHomeLag)
            if ("adtest".equals(st)) { AdClose.onWindows(BackGestureService.this); return; } // quét lại màn quảng cáo
            if ("permask".equals(st)) { PermPrompt.check(BackGestureService.this, i.getStringExtra("pkg"), true); return; } // thử hộp xin quyền: --es pkg <gói>
            if ("perms".equals(st)) { startActivity(new Intent(BackGestureService.this, PermsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; }
            if ("soundprobe".equals(st)) { CarAudio.bg().post(() -> CarAudio.log(BackGestureService.this)); return; } // ghi mọi số âm thanh của xe ra CarHomeAudio
            if ("soundbase".equals(st)) { CarAudio.setBandBase(BackGestureService.this, i.getIntExtra("b", -1)); return; }   // sửa tay chỉ số dải đầu (0/1; −1 tự đoán)
            if ("sound".equals(st)) { startActivity(new Intent(BackGestureService.this, SoundActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; }
            if ("callaudio".equals(st)) { CallDriverAudio.onCall(BackGestureService.this, i.getBooleanExtra("on", true)); return; } // thử khi xe đỗ: --ez on true/false
            if ("callcheck".equals(st)) { // thử: xem CallWatchdog có coi là cuộc gọi treo không (chỉ ghi nhật ký)
                android.util.Log.i("CallWatchdog", "callcheck: " + (callWatch == null ? "tắt" : "treo=" + callWatch.looksStuck()));
                return;
            }
            if ("pausepress".equals(st)) { // giả một lần bấm nút nghe (thử trên máy ảo)
                CarHomePause.onPress(BackGestureService.this);
                return;
            }
            if ("homestyle".equals(st)) { // thử: --es state homestyle --ei s 0..5 (đổi kiểu màn hình chính rồi về Car Home)
                HomeStyle.save(BackGestureService.this, i.getIntExtra("s", 0));
                openHome(false);
                return;
            }
            if ("fakegear".equals(st)) { // chỉ để thử trên máy ảo: --ei g 3 (D) / 5 (Sport)
                MainActivity.debugGear = i.getIntExtra("g", CarInfo.UNKNOWN);
                return;
            }
            if ("fakecar".equals(st)) { // chỉ để thử trên máy ảo (không có dịch vụ xe): --ei out 27 --es ac "Điều hoà 24° · gió 3"
                MainActivity.debugOutside = i.getIntExtra("out", CarInfo.UNKNOWN);
                MainActivity.debugAc = i.getStringExtra("ac");
                MainActivity.debugCabin = i.hasExtra("cabin") ? i.getIntExtra("cabin", 0) : Float.NaN; // --ei cabin 24
                MainActivity.debugFan = i.getIntExtra("fan", -1);                                        // --ei fan 3
                return;
            }
            if ("siritest".equals(st)) { // thử MinAI → Siri không cần máy chủ: --es f /sdcard/x.m4a (tệp giọng đọc có sẵn)
                final String f = i.getStringExtra("f");
                new Thread(() -> {
                    try {
                        byte[] pcm = SiriBridge.decode16kMono(f);
                        android.util.Log.i("CarHomeSiri", "thử: giải mã " + (pcm == null ? 0 : pcm.length / 32) + " ms PCM 16 kHz");
                        if (pcm != null) startService(new Intent("vn.carhome.carplay.SIRI_SAY")
                                .setComponent(new android.content.ComponentName("vn.carhome.carplay", "vn.carhome.carplay.CarPlayService")).putExtra("pcm", pcm));
                    } catch (Exception e) { android.util.Log.w("CarHomeSiri", "thử lỗi: " + e); }
                }).start();
                return;
            }
            if ("ytkey".equals(st)) { // thử viên bi trong ô riutube: --ei k 20 (xuống) / 19 (lên) / 23 (chọn) [--ei n 5: bấm 5 lần]
                int k = i.getIntExtra("k", android.view.KeyEvent.KEYCODE_DPAD_DOWN), n = Math.max(1, i.getIntExtra("n", 1));
                for (int j = 0; j < n; j++) { final int kk = k; main.postDelayed(() -> YtPanel.key(kk), j * 350L); }
                return;
            }
            if ("wynlogtest".equals(st)) { // thử bộ ghi WYN với cửa sổ nổi của gói khác: --es pkg vn.carhome.launcher (rỗng = về WYN)
                WynLog.testPkg = i.getStringExtra("pkg");
                android.util.Log.i("CarHomeWynLog", "thử với gói " + WynLog.testPkg);
                return;
            }
            if ("wynprobe".equals(st)) { // dò: Trợ năng có đọc được chữ trên cửa sổ của một app không (--es pkg com.wynauto.wyn)
                dumpWindowsOf(i.getStringExtra("pkg") == null ? "com.wynauto.wyn" : i.getStringExtra("pkg"));
                return;
            }
            if ("closetest".equals(st)) { // thử "về Car Home thì tắt hẳn app": --es pkg com.android.music (rỗng = thôi)
                closeTestPkg = i.getStringExtra("pkg");
                android.util.Log.i("CarHomeRemote", "thử tắt khi về Car Home: " + closeTestPkg);
                return;
            }
            if ("cpsnap".equals(st)) { // lấy mẫu hình chỉ dẫn rẽ CarPlay: --ez on true|false (tự tắt sau 30 phút)
                CarPlayPanel.sampleUntil = i.getBooleanExtra("on", true) ? android.os.SystemClock.uptimeMillis() + 30 * 60_000 : 0;
                android.util.Log.i("CarHomeCpMau", "lấy mẫu hình CarPlay: " + (CarPlayPanel.sampleUntil > 0 ? "BẬT 30 phút" : "tắt"));
                return;
            }
            if ("faketire".equals(st)) { // thử cảnh báo lốp: --es v "0,1,0,0,0" (hệ thống, TT, TP, ST, SP)
                if (tireWatch == null) return;
                String[] a = String.valueOf(i.getStringExtra("v")).split(",");
                int[] v = new int[5];
                for (int k = 0; k < 5 && k < a.length; k++) try { v[k] = Integer.parseInt(a[k].trim()); } catch (NumberFormatException ignored) { }
                tireWatch.onInfo(v);
                return;
            }
            if ("autotheme".equals(st)) { // thử: --ei m 0..6 (chế độ tự đổi) [--ez now true: coi như đã tới giờ]
                AutoTheme.setMode(BackGestureService.this, i.getIntExtra("m", 0));
                if (i.hasExtra("lay")) AutoTheme.setLayouts(BackGestureService.this, i.getBooleanExtra("lay", false)); // --ez lay true
                if (i.hasExtra("all")) AutoTheme.setAll(BackGestureService.this, i.getBooleanExtra("all", false));
                if (i.getBooleanExtra("now", false)) AutoTheme.forceDue(BackGestureService.this);
                return;
            }
            if ("stats".equals(st)) { // mở màn Thông số xe
                startActivity(new Intent(BackGestureService.this, StatsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            if ("statsprobe".equals(st)) { CarStats.probe(BackGestureService.this); return; } // ghi mọi số đang đọc ra nhật ký CarHomeStats
            if ("statsfake".equals(st)) { CarStats.fake(BackGestureService.this); return; }   // CHỈ MÁY ẢO: sinh số liệu mẫu 12 tháng (xoá số cũ)
            if ("statsclear".equals(st)) { CarStats.clear(BackGestureService.this); return; }
            if ("statslive".equals(st)) { // thử ghi thật: --ei rpm 1800 --ef volt 14.2 --ef fuel 60 (rpm -1 = thôi thử)
                CarStats.testRpm = i.getIntExtra("rpm", -1);
                CarStats.testVolt = i.getFloatExtra("volt", Float.NaN);
                CarStats.testFuel = i.getFloatExtra("fuel", Float.NaN);
                return;
            }
            if ("lumatest".equals(st)) { // đo độ sáng trung bình từng kiểu (bảng AutoTheme.LUMA) → nhật ký CarHomeLuma
                int keep = Theme.carColor;
                StringBuilder sb = new StringBuilder();
                for (int s = 0; s < HomeStyle.COUNT; s++) {
                    if (HomeStyle.removed(s)) { sb.append("{}, "); continue; }
                    if (s == HomeStyle.HALVES) sb.append("{").append(SettingsActivity.measureLuma(BackGestureService.this, s, false)).append(", ")
                            .append(SettingsActivity.measureLuma(BackGestureService.this, s, true)).append("}, ");
                    else if (HomeStyle.followsCarColor(s)) {
                        sb.append("{");
                        for (int cc = 0; cc < 3; cc++) {
                            Theme.carColor = cc;
                            HomeView.debugCarColor(cc);
                            sb.append(SettingsActivity.measureLuma(BackGestureService.this, s, false)).append(cc < 2 ? ", " : "}, ");
                        }
                    } else sb.append("{").append(SettingsActivity.measureLuma(BackGestureService.this, s, false)).append("}, ");
                    android.util.Log.i("CarHomeLuma", s + " " + HomeStyle.NAMES[s] + " → " + sb.substring(sb.lastIndexOf("{")));
                }
                Theme.carColor = keep;
                HomeView.debugCarColor(-1);
                android.util.Log.i("CarHomeLuma", "BẢNG: " + sb);
                return;
            }
            if ("nighttest".equals(st)) { // thử: --ei n -1 (tự xét) / 0 (coi như trời sáng) / 1 (coi như trời tối)
                AutoTheme.debugNight = i.getIntExtra("n", -1);
                android.util.Log.i("CarHomeAutoTheme", "trời tối? " + AutoTheme.nightNow() + " (" + AutoTheme.nightWhy + ") · kế tiếp sau kiểu đang dùng: "
                        + HomeStyle.NAMES[AutoTheme.next(BackGestureService.this, HomeStyle.saved(BackGestureService.this))]);
                return;
            }
            if ("homelayout".equals(st)) { // thử: --ei l 0..10
                Layouts.save(BackGestureService.this, i.getIntExtra("l", 0));
                return;
            }
            if ("homebartest".equals(st)) { homeBarTest = i.getBooleanExtra("on", false); updateHomeBar(); return; }
            if ("closeapps".equals(st)) { // thử: --es state closeapps --es pkgs a.b,c.d
                String p = i.getStringExtra("pkgs");
                android.util.Log.i("CarHomeYouTube", "thử đóng " + p + " → "
                        + MinAiCommands.closeApps(BackGestureService.this, p == null ? new String[0] : p.split(",")));
                return;
            }
            if ("carinfo".equals(st)) { // chỉ đọc, ghi ra log để kiểm tra trên xe
                android.util.Log.i("CarHomeClimate", "ngoài trời=" + CarInfo.outsideTemperature() + " số=" + CarInfo.gear() + " acc=" + CarInfo.accOn()
                        + " điều hoà: " + CarInfo.air());
                return;
            }
            int s = "listening".equals(st) ? MinAiView.LISTENING : "thinking".equals(st) ? MinAiView.THINKING
                    : "answer".equals(st) ? MinAiView.ANSWER : "offline".equals(st) ? MinAiView.OFFLINE : MinAiView.IDLE;
            if (minAi != null) minAi.show(s, i.getStringExtra("you"), i.getStringExtra("answer"));
        }
    };

    /**
     * "Mở bài …": tìm video đầu tiên trên YouTube rồi mở thẳng trên SmartTube (phát luôn). Tìm không được thì nhờ
     * SmartTube tự tìm (MEDIA_PLAY_FROM_SEARCH). mode "search" = chỉ mở trang kết quả. Sau này máy chủ trả về lệnh
     * này kèm tên bài.
     */
    /** Câu báo khi chưa dùng được riutube (chưa cài, hoặc ô bên phải đang đặt là Bản đồ). */
    static final String NO_RIUTUBE = "Chưa mở được riutube: chưa cài app, hoặc ô bên phải đang đặt là Bản đồ.";

    /**
     * Câu báo của riutube. Đã bắt đầu phát ("Đang phát …") thì nguồn cũ (bị tạm dừng lúc gọi MinAI) KHÔNG phát lại nữa —
     * trước đây MinAI thu lại là bấm phát nguồn cũ, hai tiếng giành nhau (2026-11-27). "Hết bài này sẽ phát…" / "Không
     * tìm thấy…" thì nguồn cũ phát tiếp như thường.
     */
    private void ytReply(MinAiBar v, String text) {
        if (minAi != v) return;
        if (text != null && text.startsWith("Đang phát")) v.mediaReplaced();
        v.show(MinAiView.ANSWER, null, text);
    }

    void playOnYouTube(final String q, final String mode) { playOnYouTube(q, mode, null); }

    void playOnYouTube(final String q, final String mode, final java.util.List<String> rest) {
        queue.cancel(); // lệnh phát mới thay hàng chờ cũ
        final MinAiBar v = minAi;
        if (v == null) return;
        if (q == null || q.trim().isEmpty()) { v.show(MinAiView.ANSWER, "", "Bạn muốn nghe bài gì?"); return; }
        // 2026-11-26 (chủ xe chốt): lệnh video của MinAI CHỈ mở riutube. SmartTube giờ điều khiển bằng phím vô lăng,
        // MinAI không mở / không tìm trên SmartTube nữa (phần mã SmartTube bên dưới không còn được gọi tới).
        if (true) {
            if (!YtPanel.usable(this)) { v.show(MinAiView.OFFLINE, "", NO_RIUTUBE); return; }
            java.util.ArrayList<String> all = new java.util.ArrayList<>();
            all.add(q.trim());
            if (rest != null) all.addAll(rest);
            v.show(MinAiView.THINKING, "", "Đang tìm “" + q + "”…");
            MainActivity.showYouTubePanel();
            YtPanel.voice(this, all, false, text -> ytReply(v, text));
            return;
        }
        v.show(MinAiView.THINKING, "", "Đang tìm “" + q + "”…");
        if ("search".equals(mode)) { finishPlay(v, q, null, MinAiCommands.playOnYouTube(this, q, mode)); return; }
        final android.os.Handler main = new android.os.Handler();
        new Thread(new Runnable() {
            @Override public void run() {
                YouTubeSearch.Result r = null;
                try { r = YouTubeSearch.first(q); } catch (Exception e) {
                    android.util.Log.w("CarHomeYouTube", "tìm lỗi: " + e);
                }
                final YouTubeSearch.Result res = r;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (minAi != v) return;
                        android.util.Log.i("CarHomeYouTube", "“" + q + "” → " + (res == null ? "không có" : res.id + " " + res.title));
                        String err = res != null ? MinAiCommands.openVideo(BackGestureService.this, res.id)
                                : MinAiCommands.playOnYouTube(BackGestureService.this, q, "play");
                        finishPlay(v, q, res, err);
                        if (err == null && rest != null && !rest.isEmpty()) queue.start(rest);
                    }
                });
            }
        }, "CarHomeYouTube").start();
    }

    /** Hàng chờ bài: bài kế mở lặng lẽ (không hiện MinAI), dùng mã video đã tìm trước nếu có. */
    private final SongQueue queue = new SongQueue(this, new SongQueue.Player() {
        @Override public void playQueued(final String q, String videoId) {
            if (videoId != null) { MinAiCommands.openVideo(BackGestureService.this, videoId); return; }
            new Thread(new Runnable() {
                @Override public void run() {
                    YouTubeSearch.Result r = null;
                    try { r = YouTubeSearch.first(q); } catch (Exception ignored) { }
                    final YouTubeSearch.Result res = r;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (res != null) MinAiCommands.openVideo(BackGestureService.this, res.id);
                            else MinAiCommands.playOnYouTube(BackGestureService.this, q, "play");
                        }
                    });
                }
            }, "CarHomeQueuePlay").start();
        }
    });

    // ---------------- Nhắc việc (Reminders) ----------------
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            AutoTheme.markIgnition(c); // màn hình xe bật lại = vừa nổ máy (đổi giao diện khi màn hình chính hiện)
            main.postDelayed(new Runnable() { @Override public void run() { fireReminders(); } }, 1500);
        }
    };

    /** Nhắc các lời nhắc đã tới giờ. Màn hình đang tắt thì để dành tới lúc bật. */
    void fireReminders() {
        if (CarHomePause.isPaused(this)) return; // tạm dừng: lời nhắc giữ lại, nhắc khi bật lại
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;
        java.util.List<Reminders.Item> due = Reminders.takeDue(this);
        // Báo thức có thể tới sớm hơn giờ "thật" khi đồng hồ xe vừa nhảy giờ: lời nhắc chưa tới được giữ lại → hẹn lại ngay,
        // không thì nó im tới lần bật màn hình sau (cùng mã hẹn → thay thế, không nhân đôi)
        Reminders.rescheduleAll(this);
        if (due.isEmpty()) return;
        showMinAiOverlay();
        final MinAiBar v = minAi;
        if (v == null) return;
        long now = MinAiServer.realNow(this);
        StringBuilder shown = new StringBuilder(), spoken = new StringBuilder();
        for (Reminders.Item it : due) {
            boolean late = now - it.at > 120_000; // trễ quá 2 phút (màn hình tắt, xe tắt...) thì nói rõ giờ hẹn
            if (shown.length() > 0) { shown.append(" · "); spoken.append(". "); }
            shown.append(late ? "Lời nhắc lúc " + Reminders.hhmm(it.at) + ": " : "").append(it.text);
            spoken.append(late ? "Lời nhắc lúc " + Reminders.hhmm(it.at) + ": " : "Nhắc bạn: ").append(it.text);
        }
        android.util.Log.i("CarHomeRemind", "nhắc: " + shown);
        v.showReminder("⏰ " + shown);
        final String say = spoken.toString();
        // Không đọc được lời nhắc (chưa có máy chủ / mất mạng): nhả nhạc sau tiếng báo, không để nhạc im tới 2 phút (2026-11-27)
        final Runnable noVoice = () -> { if (minAi == v && voice == null) v.holdMedia(false); };
        if (!MinAiServer.configured(this)) { main.postDelayed(noVoice, 1500); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                final String url = MinAiServer.speak(BackGestureService.this, say);
                if (url != null) main.post(new Runnable() { @Override public void run() { if (minAi == v) speak(v, url); } });
                else main.postDelayed(noVoice, 1500);
            }
        }, "CarHomeRemindSpeak").start();
    }

    private void finishPlay(MinAiBar v, String q, YouTubeSearch.Result r, String err) {
        if (err != null) { v.show(MinAiView.OFFLINE, "", err); return; }
        v.mediaReplaced(); // đừng phát tiếp bài cũ khi MinAI thu lại
        // Đóng Firefox sau khi SmartTube đã lên màn hình (Android chỉ cho đóng app đang chạy nền).
        new android.os.Handler().postDelayed(new Runnable() {
            @Override public void run() { MinAiCommands.closeApps(BackGestureService.this, MinAiCommands.CLOSE_ON_VIDEO); }
        }, 2500);
        String name = r != null && !r.title.isEmpty() ? r.title : q;
        v.show(MinAiView.ANSWER, "", "Đang phát: " + name);
    }

    // ---------------- Máy chủ MinAI (Vbee + DeepSeek, xem MinAiServer) ----------------
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.media.MediaPlayer voice;

    /** Gửi câu nói (pcm) hoặc câu chữ (text) lên máy chủ; false nếu chưa nhập mã xe. */
    boolean askServer(final MinAiBar v, final byte[] pcm, final String text) {
        if (!MinAiServer.configured(this)) return false;
        final org.json.JSONObject ctx = carContext();
        final int sess = v.session(); // chủ xe bấm nói câu khác trong lúc chờ: trả lời của câu cũ bị bỏ (2026-11-27)
        new Thread(new Runnable() {
            @Override public void run() {
                MinAiServer.Reply r = null;
                long t0 = android.os.SystemClock.uptimeMillis();
                try {
                    r = pcm != null ? MinAiServer.voice(BackGestureService.this, pcm, ctx)
                            : MinAiServer.text(BackGestureService.this, text, ctx);
                } catch (Exception e) {
                    android.util.Log.w("CarHomeMinAiServer", "lỗi gọi máy chủ: " + e.getClass().getSimpleName());
                }
                final MinAiServer.Reply res = r;
                android.util.Log.i("CarHomeMinAiServer", "trả lời sau " + (android.os.SystemClock.uptimeMillis() - t0) + " ms, ok="
                        + (res != null && res.ok) + (res == null ? "" : " lệnh=" + res.actions.size()));
                main.post(new Runnable() {
                    @Override public void run() {
                        if (v.session() != sess) { android.util.Log.i("CarHomeMinAiServer", "bỏ trả lời của câu cũ"); return; }
                        handleReply(v, res);
                    }
                });
            }
        }, "CarHomeMinAiServer").start();
        return true;
    }

    /** Ngữ cảnh xe gửi kèm (hợp đồng mục 5.3). Chỉ đọc. */
    org.json.JSONObject carContext() {
        org.json.JSONObject c = new org.json.JSONObject();
        try {
            c.put("time", MinAiServer.isoNow(this)); // giờ thật theo máy chủ, múi Việt Nam (đồng hồ xe có thể lệch 1 giờ)
            CarInfo.Air a = CarInfo.air();
            if (a != null && a.outsideTemp > -40 && a.outsideTemp < 70) c.put("outside_temp", Math.round(a.outsideTemp));
            else c.put("outside_temp", org.json.JSONObject.NULL);
            if (a != null) c.put("ac", new org.json.JSONObject().put("power", a.power).put("temp", Math.round(a.temperature))
                    .put("wind", a.windSpeed).put("circulation", a.circulation == CarInfo.CIRC_INNER ? "inner"
                            : a.circulation == CarInfo.CIRC_OUTER ? "outer" : a.circulation == CarInfo.CIRC_AUTO ? "auto" : "unknown"));
            else c.put("ac", org.json.JSONObject.NULL);
            String fg = foregroundPackage();
            c.put("foreground", fg == null ? org.json.JSONObject.NULL : fg);
            c.put("carplay", MainActivity.carPlayContext(this)); // {installed, open, streaming} cho lệnh "carplay"
            Boolean acc = CarInfo.accOn();
            c.put("car_on", acc == null ? org.json.JSONObject.NULL : acc);
            c.put("lang", "vi");
            // Câu trả lời cho câu Car Home TỰ HỎI (Zing / YouTube): máy chủ chỉ nhận dạng giọng, không gọi DeepSeek, không
            // tính hạn mức (Windows thêm 26/11, trường tuỳ chọn). Car Home tự hiểu "you".
            askQuiet = askSongs != null && android.os.SystemClock.uptimeMillis() - askAt < 30_000;
            if (askQuiet) c.put("carhome_ask", askKind == 2 ? "open_youtube" : askKind == 3 ? "find_zing_or_youtube" : "zing_or_youtube");
            // Vị trí xe (GPS USB) cho tìm đường — chỉ gửi máy chủ MinAI của chủ xe; chỉ khi có vị trí mới (≤ 2 phút).
            android.location.Location loc = UsbGps.recent(120_000);
            if (loc != null) {
                c.put("location", new org.json.JSONObject().put("lat", loc.getLatitude()).put("lon", loc.getLongitude())
                        .put("accuracy_m", Math.round(loc.getAccuracy())).put("speed_kmh", Math.round(loc.getSpeed() * 3.6f))
                        .put("heading", loc.hasBearing() ? Math.round(loc.getBearing()) : org.json.JSONObject.NULL));
            } else c.put("location", org.json.JSONObject.NULL);
            // Hội thoại tiếp (2026-11-23): câu vừa hỏi / vừa trả lời trong 90 giây gần nhất, để máy chủ hiểu "có", "mức 5"…
            if (lastAt > 0 && android.os.SystemClock.uptimeMillis() - lastAt < 90_000)
                c.put("previous", new org.json.JSONObject().put("you", lastYou == null ? "" : lastYou)
                        .put("answer", lastAnswer == null ? "" : lastAnswer));
        } catch (org.json.JSONException ignored) { }
        return c;
    }

    private String lastYou, lastAnswer;
    private long lastAt;
    private Runnable followUp; // nghe tiếp sau khi đọc xong câu hỏi lại
    private int autoFollow;        // số lượt MinAI tự mở mic hỏi lại liền nhau (chủ xe tự gọi thì về 0)
    private boolean autoListening; // đang trong lượt tự mở mic (không tính là chủ xe gọi)

    /** Câu trả lời là câu hỏi lại ("… không?", "… nhé?"): đọc xong thì tự mở mic nghe câu trả lời (chủ xe yêu cầu 2026-11-23). */
    private void runFollowUp() {
        Runnable f = followUp;
        followUp = null;
        if (f != null) main.post(f);
    }

    private void handleReply(MinAiBar v, MinAiServer.Reply r) {
        if (minAi != v) return;
        if (r != null && r.ok) { lastYou = r.you; lastAnswer = r.answer; lastAt = android.os.SystemClock.uptimeMillis(); }
        followUp = null;
        boolean asks = r != null && r.ok && r.answer != null && r.answer.trim().endsWith("?");
        for (MinAiServer.Action a : r == null ? new java.util.ArrayList<MinAiServer.Action>() : r.actions)
            if (!"say".equals(a.type)) asks = false; // đã làm lệnh thì không hỏi tiếp
        // 2026-11-27: tự mở mic hỏi lại tối đa 2 lượt liền nhau. Trước đây trong xe có tiếng ồn / radio thì MinAI cứ
        // nghe → hỏi lại → nghe mãi (nhạc dừng, tốn lượt máy chủ) tới khi chủ xe chạm tắt.
        if (!asks) autoFollow = 0;
        else if (autoFollow >= 2) { asks = false; android.util.Log.i("CarHomeMinAiServer", "đã tự hỏi lại 2 lượt, không mở mic nữa"); }
        if (asks) {
            final MinAiBar bar = v;
            followUp = new Runnable() {
                @Override public void run() {
                    if (minAi != bar || !bar.showingAnswer() || bar.isListening()) return;
                    autoFollow++;
                    autoListening = true;
                    try { bar.listen(); } finally { autoListening = false; }
                }
            };
            if (r.ttsUrl == null) main.postDelayed(new Runnable() { @Override public void run() { runFollowUp(); } }, 1500);
        }
        if (r == null || !r.ok) { v.show(MinAiView.OFFLINE, "", MinAiServer.errorText(r)); return; }
        if (zingRoute(v, r)) return; // mở bài: hỏi Zing MP3 hay YouTube (2026-11-26)
        if (r.ttsUrl != null) speak(v, r.ttsUrl);
        // "Sau bài này / hết bài này mở bài A": máy chủ chưa đánh dấu thì Car Home tự nhận ra từ câu nói (2026-11-23).
        if (MinAiCommands.saysAfterCurrent(r.you))
            for (MinAiServer.Action a : r.actions) if ("play_youtube".equals(a.type)) { a.afterCurrent = true; break; }
        // "Mở Siri / về màn hình chính CarPlay / nghe máy…": máy chủ chưa trả lệnh "carplay" thì Car Home tự nhận ra (2026-11-26).
        boolean acts = false;
        for (MinAiServer.Action a : r.actions) if (!"say".equals(a.type)) { acts = true; break; }
        String cpOp = acts ? null : MinAiCommands.carPlayOp(r.you, MainActivity.carPlayContext(this).optBoolean("streaming"));
        if (cpOp != null) {
            MinAiServer.Action a = new MinAiServer.Action();
            a.type = "carplay";
            a.op = cpOp;
            r.actions.clear();
            r.actions.add(a);
            asks = false;
            followUp = null;
        }
        v.show(MinAiView.ANSWER, r.you, r.answer.isEmpty() ? "Xong." : r.answer);
        runActions(v, r.actions, 0);
    }

    // ---------------- Zing MP3 hay YouTube (2026-11-26, chủ xe yêu cầu) ----------------
    // "MinAI mở bài anh nhớ em của Tuấn Hưng" → hỏi "Bạn muốn mở trên Zing MP3 hay YouTube?" (đọc + 2 nút, đọc xong mở mic).
    // "… trên YouTube" → mở YouTube như cũ; "… trên Zing" → mở Zing luôn. Zing không có bài → hỏi mở trên YouTube nhé.
    // Máy chủ chưa cần đổi: vẫn trả play_youtube; Car Home tự đọc câu nói để biết nơi phát.
    private java.util.List<MinAiServer.Action> askSongs; // các bài đang chờ chủ xe chọn nơi phát
    /** Lần gửi máy chủ vừa rồi có "carhome_ask" (máy chủ chỉ nhận dạng giọng, không hiểu câu, answer rỗng). */
    private volatile boolean askQuiet;
    private int askKind; // 1: chọn Zing / YouTube · 2: Zing không có, hỏi mở YouTube
    private long askAt;

    /** true nếu câu này đã được xử lý ở đây (không làm tiếp như thường). */
    private boolean zingRoute(final MinAiBar v, MinAiServer.Reply r) {
        long now = android.os.SystemClock.uptimeMillis();
        if (askSongs != null) { // câu trả lời cho câu hỏi vừa rồi?
            final java.util.List<MinAiServer.Action> songs = askSongs;
            int kind = askKind;
            askSongs = null;
            boolean newCommand = false; // "phát bài lạc trôi trên youtube" là LỆNH MỚI, không phải câu trả lời "có / YouTube"
            for (MinAiServer.Action x : r.actions) if (!"say".equals(x.type)) newCommand = true;
            if (r.you.trim().split("\\s+").length > 4 && !MinAiCommands.songQuery(r.you).equalsIgnoreCase(r.you.trim())) newCommand = true;
            if (now - askAt < 30_000 && !newCommand) {
                int a = kind == 2 ? ZingLink.yesNo(r.you) : ZingLink.answer(r.you);
                if (a != ZingLink.NONE) {
                    followUp = null;
                    android.util.Log.i("CarHomeZing", "trả lời “" + r.you + "” → " + (a == ZingLink.ZING ? "Zing" : a == ZingLink.YOUTUBE ? "YouTube" : "thôi"));
                    if (kind == 3 && a != ZingLink.CANCEL) showList(v, a == ZingLink.ZING ? RemoteMode.LIST_ZING : RemoteMode.LIST_YT, songs.get(0).query);
                    else if (a == ZingLink.ZING) playOnZing(v, songs);
                    else if (a == ZingLink.YOUTUBE) playSongsOnYouTube(v, songs);
                    else v.show(MinAiView.ANSWER, r.you, "Được, tôi không mở.");
                    return true;
                }
            }
            // Không phải câu trả lời, mà máy chủ chỉ nhận dạng giọng (carhome_ask): gửi lại chữ đó như câu hỏi thường
            if (askQuiet && r.answer.isEmpty() && !r.you.trim().isEmpty()) {
                askQuiet = false;
                v.show(MinAiView.THINKING, "", MinAiBar.THINKING_TEXT);
                if (!askServer(v, null, r.you)) v.show(MinAiView.OFFLINE, "", "Chưa nhập mã xe cho máy chủ MinAI.");
                return true;
            }
        }
        if (!ZingLink.installed(this)) return false;
        boolean onlyMusic = true; // máy chủ chỉ trả lời chữ / lệnh phát (không điều hoà, đường đi…)
        for (MinAiServer.Action a : r.actions) if (!"say".equals(a.type) && !"play_youtube".equals(a.type)) onlyMusic = false;
        // Lời bài hát karaoke trên Zing (2026-11-26): "hiện lời bài hát" / "tắt lời"
        int ly = onlyMusic && r.actions.stream().noneMatch(x -> "play_youtube".equals(x.type)) ? ZingLink.lyricIntent(r.you) : 0;
        if (ly != 0) {
            followUp = null;
            boolean ok = ZingLink.openLyrics(this, ly == 1);
            v.show(ok ? MinAiView.ANSWER : MinAiView.OFFLINE, r.you, !ok ? "Chưa có app Zing MP3."
                    : ly == 1 ? "Đã bật lời bài hát trên Zing MP3." : "Đã tắt lời bài hát.");
            return true;
        }
        // Nhạc lưu offline (Zing, 2026-11-26): "lưu bài này" / "mở nhạc đã lưu", "phát nhạc offline" / "xem nhạc đã lưu"
        int sv = onlyMusic ? ZingLink.savedIntent(r.you) : 0;
        if (sv != 0) {
            followUp = null;
            if (sv == 3) {
                v.show(MinAiView.ANSWER, r.you, "Nhạc đã lưu trên Zing MP3 — lăn bi để chọn.");
                if (ZingLink.openSaved(this)) main.postDelayed(() -> { if (remote != null) remote.startList(RemoteMode.LIST_ZING); }, 900);
                return true;
            }
            v.show(MinAiView.THINKING, "", sv == 1 ? "Đang lưu bài để nghe offline…" : "Đang mở nhạc đã lưu…");
            ZingLink.Done d = (played, text, nf) -> {
                if (minAi != v) return;
                if (sv == 2 && played > 0) v.mediaReplaced();
                v.show(played > 0 ? MinAiView.ANSWER : MinAiView.OFFLINE, "", text);
            };
            if (sv == 1) ZingLink.saveCurrent(this, d); else ZingLink.playSaved(this, d);
            return true;
        }
        // "Mở nhạc gần đây" / "mở lại bài vừa nghe" / "xem danh sách gần đây" (Zing, 2026-11-26)
        int rec = onlyMusic ? ZingLink.recentIntent(r.you) : 0;
        if (rec != 0) {
            followUp = null;
            if (rec == 3) {
                v.show(MinAiView.ANSWER, r.you, "Bài nghe gần đây trên Zing MP3 — lăn bi để chọn.");
                if (ZingLink.openRecent(this)) main.postDelayed(() -> { if (remote != null) remote.startList(RemoteMode.LIST_ZING); }, 900);
                return true;
            }
            v.show(MinAiView.THINKING, "", "Đang mở nhạc gần đây trên Zing MP3…");
            ZingLink.playRecent(this, rec == 2, (played, text, nf) -> {
                if (minAi != v) return;
                if (played > 0) v.mediaReplaced();
                v.show(played > 0 ? MinAiView.ANSWER : MinAiView.OFFLINE, "", text);
            });
            return true;
        }
        // "Cho tôi xem danh sách video / bài hát …": hỏi tìm ở đâu rồi HIỆN danh sách, chưa phát (2026-11-26)
        final String lq = onlyMusic ? ZingLink.listQuery(r.you) : null;
        if (lq != null) {
            followUp = null;
            int where = ZingLink.platformInCommand(r.you);
            if (where == ZingLink.ZING) { showList(v, RemoteMode.LIST_ZING, lq); return true; }
            if (where == ZingLink.YOUTUBE) { showList(v, RemoteMode.LIST_YT, lq); return true; }
            MinAiServer.Action a = new MinAiServer.Action();
            a.type = "find";
            a.query = lq;
            java.util.List<MinAiServer.Action> one = new java.util.ArrayList<>();
            one.add(a);
            android.util.Log.i("CarHomeZing", "hỏi nơi tìm “" + lq + "”");
            askSongs = one;
            askKind = 3;
            askAt = android.os.SystemClock.uptimeMillis();
            ask(v, ZingLink.ASK_FIND, "Zing MP3", "YouTube",
                    () -> { askSongs = null; showList(v, RemoteMode.LIST_ZING, lq); },
                    () -> { askSongs = null; showList(v, RemoteMode.LIST_YT, lq); });
            return true;
        }
        java.util.List<MinAiServer.Action> songs = new java.util.ArrayList<>();
        for (MinAiServer.Action a : r.actions) {
            if ("play_youtube".equals(a.type) && !a.query.isEmpty()) songs.add(a);
            else if (!"say".equals(a.type)) return false; // câu có lệnh khác (điều hoà, đường đi…): làm như cũ
        }
        int where = ZingLink.platformInCommand(r.you);
        if (songs.isEmpty()) { // máy chủ chưa biết Zing (có thể trả lời "chỉ mở được YouTube"): Car Home tự hiểu
            if (where != ZingLink.ZING) return false;
            String q = MinAiCommands.songQuery(r.you);
            if (q.isEmpty() || q.equalsIgnoreCase(r.you.trim())) return false; // không phải câu "mở / phát / bật bài …"
            MinAiServer.Action a = new MinAiServer.Action();
            a.type = "play_youtube";
            a.query = q;
            songs.add(a);
        }
        if (where == ZingLink.YOUTUBE) return false; // "… trên YouTube": mở YouTube như cũ
        if (MinAiCommands.saysAfterCurrent(r.you)) songs.get(0).afterCurrent = true;
        followUp = null;
        if (where == ZingLink.ZING) { playOnZing(v, songs); return true; }
        final java.util.List<MinAiServer.Action> list = songs;
        android.util.Log.i("CarHomeZing", "hỏi nơi phát cho " + list.size() + " bài");
        askSongs = list;
        askKind = 1;
        askAt = now;
        ask(v, ZingLink.ASK, "Zing MP3", "YouTube",
                () -> { askSongs = null; playOnZing(v, list); },
                () -> { askSongs = null; playSongsOnYouTube(v, list); });
        return true;
    }

    /**
     * HIỆN danh sách kết quả tìm (chưa phát) rồi tự bật chế độ viên bi để chọn (2026-11-26, chủ xe yêu cầu): Zing → màn hình
     * Zing thẻ "Kết quả tìm"; YouTube → ô YouTube của Car Home (nhỏ thì phóng toàn màn hình), không có ô thì trang tìm SmartTube.
     */
    private void showList(final MinAiBar v, int where, final String q) {
        if (where == RemoteMode.LIST_ZING) {
            v.show(MinAiView.ANSWER, "", "Kết quả “" + q + "” trên Zing MP3 — lăn bi để chọn, bấm bi để phát.");
            if (!ZingLink.openFind(this, q)) { v.show(MinAiView.OFFLINE, "", "Chưa có app Zing MP3."); return; }
            main.postDelayed(() -> { if (remote != null) remote.startList(RemoteMode.LIST_ZING); }, 900);
            return;
        }
        if (YtPanel.usable(this)) {
            v.show(MinAiView.ANSWER, "", "Kết quả “" + q + "” trên YouTube — lăn bi để chọn, bấm bi để phát.");
            try { // Car Home lên trước màn hình (đang ở app khác thì ô YouTube không hiện được)
                startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_NO_INTRO, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) { }
            final int[] tries = {0};
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!MainActivity.youTubeForList() || !YtPanel.search(q, true)) { // ô chưa sẵn sàng: thử lại (tối đa ~3 giây)
                        if (++tries[0] < 10) main.postDelayed(this, 300);
                        else v.show(MinAiView.OFFLINE, "", "Không mở được ô YouTube.");
                        return;
                    }
                    main.postDelayed(() -> { if (remote != null) remote.startList(RemoteMode.LIST_YT); }, 300);
                }
            }, 500);
            return;
        }
        v.show(MinAiView.OFFLINE, "", NO_RIUTUBE); // không còn mở trang tìm của SmartTube (chủ xe chốt 26/11)
    }

    /** Hỏi bằng tiếng (câu có sẵn thì phát ngay) + 2 nút; đọc xong tự mở mic nghe câu trả lời. */
    private void ask(final MinAiBar v, final String text, String yes, String no, Runnable onYes, Runnable onNo) {
        v.holdMedia(true); // trước khi hiện câu hỏi: không thì nhạc phát lại đè lên câu hỏi đang đọc (2026-11-27)
        v.confirm(text, yes, no, onYes, onNo);
        followUp = () -> {
            if (minAi != v || askSongs == null || v.isListening()) return;
            // 2026-11-27: câu hỏi "Zing hay YouTube?" cũng tính vào giới hạn 2 lượt tự mở mic (trước đây không đếm → mic
            // nghe nhầm thành "mở bài X" mới → hỏi lại → tự mở mic … có thể lặp mãi)
            if (autoFollow >= 2) { android.util.Log.i("CarHomeMinAiServer", "đã tự hỏi lại 2 lượt, không mở mic nữa"); return; }
            autoFollow++;
            autoListening = true;
            try { v.listen(); } finally { autoListening = false; }
        };
        java.io.File f = VoiceCache.get(this, text);
        if (f != null) { speak(v, f.getPath()); return; }
        new Thread(() -> {
            final String url = MinAiServer.speak(BackGestureService.this, text);
            main.post(() -> {
                if (minAi != v) return;
                if (url != null) speak(v, url);
                else { v.holdMedia(false); followUp = null; } // không đọc được câu hỏi: GIỮ câu hỏi + 2 nút trên màn hình (không mở mic che mất)
            });
        }, "CarHomeZingAsk").start();
    }

    private static String cleanSong(String q) {
        return q.replaceFirst(ZingLink.PLACE_TAIL, "").trim();
    }

    private void playOnZing(final MinAiBar v, final java.util.List<MinAiServer.Action> songs) {
        java.util.ArrayList<String> qs = new java.util.ArrayList<>();
        for (MinAiServer.Action a : songs) qs.add(cleanSong(a.query));
        v.show(MinAiView.THINKING, "", "Đang tìm trên Zing MP3…");
        queue.cancel(); // hàng chờ YouTube cũ không phát chen vào
        ZingLink.play(this, qs, songs.get(0).afterCurrent, (played, text, notFound) -> {
            if (minAi != v) return;
            android.util.Log.i("CarHomeZing", "Zing: phát " + played + " bài, không có " + notFound + " — " + text);
            if (played > 0) {
                v.mediaReplaced(); // MinAI thu lại thì KHÔNG phát tiếp nguồn cũ (tránh hai tiếng chồng nhau)
                v.show(MinAiView.ANSWER, "", text);
                return;
            }
            if (notFound.isEmpty()) { v.show(MinAiView.OFFLINE, "", text.isEmpty() ? "Zing MP3 không phát được." : text); return; }
            final java.util.List<MinAiServer.Action> rest = new java.util.ArrayList<>();
            for (MinAiServer.Action a : songs) if (notFound.contains(cleanSong(a.query))) rest.add(a);
            if (rest.isEmpty()) rest.addAll(songs);
            askSongs = rest;
            askKind = 2;
            askAt = android.os.SystemClock.uptimeMillis();
            ask(v, text + " Mở trên YouTube nhé?", "Mở YouTube", "Thôi",
                    () -> { askSongs = null; playSongsOnYouTube(v, rest); },
                    () -> { askSongs = null; v.show(MinAiView.ANSWER, "", "Được, tôi không mở."); });
        });
    }

    /** Mở trên YouTube đúng như lệnh play_youtube cũ (ô riutube hoặc SmartTube, hàng chờ các bài sau). */
    private void playSongsOnYouTube(MinAiBar v, java.util.List<MinAiServer.Action> songs) {
        for (MinAiServer.Action a : songs) a.query = cleanSong(a.query);
        runActions(v, new java.util.ArrayList<>(songs), 0);
    }

    /** Làm lần lượt các lệnh máy chủ trả về (chỉ các lệnh trong danh sách cho phép). Lệnh có "confirm" thì hỏi trước. */
    /** Dẫn đường bằng bản đồ của Car Home (như hành động navigate thường). */
    private void startOwnNav(org.json.JSONObject raw) {
        NavGuide.start(raw, false);
        MapPanel.showRoute(raw, true);
        try {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_MAP, true)
                    .putExtra(MainActivity.EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    private void runActions(final MinAiBar v, final java.util.List<MinAiServer.Action> list, final int i) {
        if (i >= list.size() || minAi != v) return;
        final MinAiServer.Action a = list.get(i);
        final Runnable next = new Runnable() { @Override public void run() { runActions(v, list, i + 1); } };
        switch (a.type) {
            case "ac_set_temp":
            case "ac_set_wind": {
                // Gộp các lệnh điều hoà liền nhau thành MỘT câu hỏi ("27 độ, gió mức 6 nhé?"); xong thì làm tiếp lệnh sau
                // (trước 2026-11-22 xe dừng ở đây nên "27 độ gió 6 rồi bật bài…" chỉ làm lệnh đầu).
                Integer temp = null, wind = null;
                String ask = null;
                int j = i;
                for (; j < list.size(); j++) {
                    MinAiServer.Action b = list.get(j);
                    if (b.value == Integer.MIN_VALUE) { if ("ac_set_temp".equals(b.type) || "ac_set_wind".equals(b.type)) continue; else break; }
                    if ("ac_set_temp".equals(b.type) && temp == null) temp = b.value;
                    else if ("ac_set_wind".equals(b.type) && wind == null) wind = b.value;
                    else break;
                    if (ask == null) ask = b.confirm;
                }
                final int after = j;
                final Integer t = temp, w = wind;
                if (t == null && w == null) { runActions(v, list, after); return; }
                // Chủ xe yêu cầu 2026-11-23: chỉnh nhiệt độ / gió NGAY, không hỏi lại (trước đây luôn hỏi "… nhé?").
                final Runnable rest = new Runnable() { @Override public void run() { runActions(v, list, after); } };
                applyClimate(v, t, w, rest);
                return;
            }
            case "media":
                if ("next".equals(a.op) && queue.active()) { v.mediaReplaced(); queue.skip(); break; } // bỏ qua → bài chờ kế
                if ("play_pause".equals(a.op) && v.pausedSomething()) v.mediaReplaced(); // MinAI đã dừng sẵn: giữ dừng
                else MinAiCommands.run(this, "next".equals(a.op) ? MinAiView.CMD_NEXT
                        : "previous".equals(a.op) ? MinAiView.CMD_PREV : MinAiView.CMD_PLAY_PAUSE);
                break;
            case "play_youtube": {
                if (a.query.isEmpty()) break;
                java.util.List<String> rest = new java.util.ArrayList<>(); // các bài sau → hàng chờ
                for (int j = i + 1; j < list.size(); j++)
                    if ("play_youtube".equals(list.get(j).type) && !list.get(j).query.isEmpty()) rest.add(list.get(j).query);
                if (YtPanel.usable(this)) { // ô YouTube của Car Home (2026-11-26): danh sách phát MinAI ngay trong ô
                    java.util.ArrayList<String> all = new java.util.ArrayList<>();
                    all.add(a.query);
                    all.addAll(rest);
                    queue.cancel();
                    v.show(MinAiView.THINKING, "", "در حال جستجوی «" + a.query + "»…");
                    MainActivity.showYouTubePanel(); // Car Home đang hiện: mở ô YouTube; đang ở app khác: phát nền
                    YtPanel.voice(this, all, a.afterCurrent, text -> ytReply(v, text));
                    return;
                }
                v.show(MinAiView.OFFLINE, "", NO_RIUTUBE); // không còn mở SmartTube thay (chủ xe chốt 26/11)
                return;
            }
            case "navigate": { // tìm đường (2026-11-23): máy chủ đã tìm điểm đến + tuyến; Car Home mở bản đồ và vẽ
                if (a.raw == null) break;
                final String dest = a.raw.optString("name", "");
                if (!BuildConfig.LITE && !dest.isEmpty() && SiriBridge.wanted(lastYou)) { // 27/11: "… bằng Google Maps" → nhờ Siri trên CarPlay
                    final org.json.JSONObject raw = a.raw;
                    v.show(MinAiView.THINKING, "", "Đang nhờ Siri chỉ đường tới “" + dest + "”…");
                    SiriBridge.go(this, lastYou, dest,
                            () -> { if (minAi == v) v.show(MinAiView.ANSWER, "", "Đã nhờ Siri mở Google Maps tới “" + dest + "”"); next.run(); },
                            why -> {
                                if (minAi == v) v.show(MinAiView.ANSWER, "", "Siri không nhận (" + why + ") — dẫn đường bằng bản đồ Car Home");
                                startOwnNav(raw);
                                next.run();
                            });
                    return;
                }
                NavGuide.start(a.raw, false); // dẫn đường: xem toàn tuyến 8 giây rồi tự bắt đầu (chủ xe chốt 2026-11-24)
                MapPanel.showRoute(a.raw, true);
                try {
                    startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_MAP, true)
                            .putExtra(MainActivity.EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException ignored) { }
                break;
            }
            case "ac_circulation": { // lấy gió trong / ngoài: op "inner" | "outer" (hoặc value 2 / 1)
                boolean inner = "inner".equals(a.op) || a.value == CarInfo.CIRC_INNER;
                boolean outer = "outer".equals(a.op) || a.value == CarInfo.CIRC_OUTER;
                if (!inner && !outer) break;
                v.show(MinAiView.THINKING, "", inner ? "در حال تغییر به گردش هوای داخلی…" : "در حال تغییر به هوای بیرون…");
                climate().setCirculation(inner, new ClimateControl.Result() {
                    @Override public void done(boolean ok, String m) {
                        if (minAi != v) return;
                        v.show(ok ? MinAiView.ANSWER : MinAiView.OFFLINE, "", m);
                        main.postDelayed(next, ok ? 1200 : 2500);
                    }
                });
                return;
            }
            case "carplay": { // op open | close | home | siri | answer | reject (2026-11-26)
                final String op = a.op;
                if ("siri".equals(op)) { // Siri dùng micro của xe: đóng MinAI trước cho trả micro, rồi mới gọi
                    stopVoice(); // MinAI thôi đọc, Siri mới nghe được
                    followUp = null;
                    v.holdMedia(false);
                    v.collapse();
                    main.postDelayed(() -> MainActivity.carPlayCommand(this, op), 400);
                    return;
                }
                v.show(MinAiView.ANSWER, null, MainActivity.carPlayCommand(this, op));
                break;
            }
            case "remind": {
                long at = Reminders.parseIso(a.at);
                if (!Reminders.add(this, at, a.text)) v.show(MinAiView.OFFLINE, "", "زمان یادآور نامعتبر بود، دوباره بگو.");
                break;
            }
            case "remind_cancel":
                Reminders.cancelAll(this);
                break;
            case "ac_power": {
                boolean on = "on".equals(a.op) || a.value == 1;
                if (on) {
                    AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_POWER, 1);
                    v.show(MinAiView.ANSWER, "", "کولر روشن شد.");
                } else {
                    AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_POWER, 0);
                    AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_WIND, 0);
                    AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_OFF_1, 0);
                    AdayoCanbus.sendCommand(AdayoCanbus.MODE_HVAC, AdayoCanbus.FUNC_AC_OFF_2, 0);
                    v.show(MinAiView.ANSWER, "", "کولر خاموش شد.");
                }
                break;
            }
            case "close_window": {
                AdayoCanbus.closeDriverWindow();
                v.show(MinAiView.ANSWER, "", "فرمان بستن شیشه راننده ارسال شد.");
                break;
            }
            case "door_lock": {
                boolean lock = "lock".equals(a.op) || a.value == 0;
                AdayoCanbus.setDoorLock(lock);
                v.show(MinAiView.ANSWER, "", lock ? "درها قفل شدند." : "قفل درها باز شد.");
                break;
            }
            case "cam360_close": {
                AdayoCanbus.setAvmOpen(this, false);
                v.show(MinAiView.ANSWER, "", "دوربین ۳۶۰ بسته شد.");
                break;
            }
            case "cam360_angle": {
                int ang = (a.value >= 0 && a.value <= 5) ? a.value : 0;
                AdayoCanbus.setAvmOpen(this, true);
                AdayoCanbus.setAvmAngle(ang);
                v.show(MinAiView.ANSWER, "", "زاویه دوربین ۳۶۰ تغییر کرد.");
                break;
            }
            case "open_app":
                openApp(a.app);
                break;
            case "close":
                v.collapse();
                return;
            default: // "say" và lệnh lạ: chỉ hiện câu trả lời
                break;
        }
        next.run();
    }

    /** Đặt nhiệt độ rồi mức gió (bấm hộ trong app Điều hoà), hiện kết quả, rồi chạy then (các lệnh còn lại). */
    private void applyClimate(final MinAiBar v, final Integer temp, final Integer wind, final Runnable then) {
        if (temp == null && wind == null) { then.run(); return; }
        final boolean isTemp = temp != null;
        final int val = isTemp ? temp : wind;
        v.show(MinAiView.THINKING, "", isTemp ? "در حال تنظیم دما روی " + val + " درجه…" : "در حال تنظیم باد روی سطح " + val + "…");
        ClimateControl.Result done = new ClimateControl.Result() {
            @Override public void done(boolean ok, String m) {
                if (minAi != v) return;
                if (ok && isTemp && wind != null) { applyClimate(v, null, wind, then); return; }
                v.show(ok ? MinAiView.ANSWER : MinAiView.OFFLINE, "", m);
                main.postDelayed(then, ok ? 1200 : 2500); // để kịp đọc kết quả rồi làm tiếp
            }
        };
        if (isTemp) climate().setTemperature(val, done); else climate().setWind(val, done);
    }

    private void openApp(String app) {
        switch (app) {
            case "ac": MinAiCommands.run(this, MinAiView.CMD_AC); break;
            case "music": MinAiCommands.run(this, MinAiView.CMD_MUSIC); break;
            case "video": MinAiCommands.run(this, MinAiView.CMD_YOUTUBE); break;
            case "apps": MinAiCommands.run(this, MinAiView.CMD_APPS); break;
            case "wifi": MinAiCommands.run(this, MinAiView.CMD_WIFI); break;
            case "phone": MainActivity.launchFirst(this, MainActivity.TARGETS[1]); break;
            case "settings": MainActivity.launchFirst(this, MainActivity.VENDOR_SETTINGS); break;
            case "neshan":
                if (!MainActivity.launchFirst(this, new String[]{"org.rajman.neshan.traffic.tehran.navigator"}))
                    WebPanelActivity.open(this, "مسیریاب نشان", "https://neshan.org/");
                break;
            case "telewebion":
                if (!MainActivity.launchFirst(this, new String[]{"ir.telewebion"}))
                    WebPanelActivity.open(this, "تلوبیون", "https://telewebion.ir");
                break;
            case "cam360":
                if (!AdayoCanbus.setAvmOpen(this, true))
                    startActivity(new Intent(this, DvrActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            case "dvr":
                startActivity(new Intent(this, DvrActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            case "bluetooth":
                MainActivity.launchFirst(this, new String[]{AdayoCanbus.PKG_BT});
                break;
            case "gallery":
                MainActivity.launchFirst(this, new String[]{AdayoCanbus.PKG_GALLERY});
                break;
            case "radio":
                MainActivity.launchFirst(this, new String[]{AdayoCanbus.PKG_RADIO});
                break;
            default: break;
        }
    }

    /** Phát giọng đọc câu trả lời (mp3 của Vbee). Nhạc được giữ dừng tới khi đọc xong. Lỗi thì chỉ hiện chữ. */
    /**
     * Nói một câu ngắn không mở MinAI (cảnh báo tốc độ): tiếng "ting" rồi giọng máy chủ MinAI; giữ nguồn âm thanh của hãng
     * trong lúc nói (không có thì hãng tắt tiếng kênh media). Không cấu hình máy chủ / lỗi thì chỉ có tiếng "ting".
     */
    // ---------- Thử đồng hồ + giọng đọc (xe đỗ): 300 m → 100 m → kết thúc, mỗi bước 8 giây ----------
    private void clusterDemo() {
        android.util.Log.i("CarHomeCluster", "bài thử đồng hồ + giọng đọc");
        // Bước 1: giới hạn 50 bình thường; bước 2: đang vượt → "QUA TOC DO 50" (ghi vào dòng tên đường)
        ClusterNav.guide(ClusterNav.GS_GUIDING, 2, 300, 1200, 120, "50 km/h · Khúc Hạo", "Lý Thái Tổ", "An Trường");
        sayShort("300 mét nữa, rẽ phải vào Lý Thái Tổ");
        main.postDelayed(() -> {
            ClusterNav.guide(ClusterNav.GS_GUIDING, 2, 100, 1000, 100, "QUA TOC DO 50 · Khúc Hạo", "Lý Thái Tổ", "An Trường");
            sayShort("Quá tốc độ, giới hạn 50");
        }, 8000);
        main.postDelayed(() -> ClusterNav.end(false), 16000);
    }

    // ---------- Thử dẫn đường trên máy ảo: xe giả chạy dọc tuyến ----------
    private Runnable navSimStep;

    private void navSim(final int kmh, final float off) {
        if (navSimStep != null) main.removeCallbacks(navSimStep);
        navSimStep = null;
        final java.util.List<Point> pts = NavGuide.routePoints();
        if (kmh <= 0 || pts == null) return;
        final double[] pos = {0};
        navSimStep = new Runnable() {
            @Override public void run() {
                if (navSimStep != this) return;
                double want = pos[0], acc = 0;
                for (int k = 0; k + 1 < pts.size(); k++) {
                    Point a = pts.get(k), b = pts.get(k + 1);
                    double seg = NavGuide.meters(a, b);
                    if (acc + seg >= want || k + 2 == pts.size()) {
                        double f = seg == 0 ? 0 : Math.min(1, (want - acc) / seg);
                        double lat = a.latitude() + f * (b.latitude() - a.latitude()), lon = a.longitude() + f * (b.longitude() - a.longitude());
                        double brg = Math.toDegrees(Math.atan2((b.longitude() - a.longitude()) * Math.cos(Math.toRadians(lat)), b.latitude() - a.latitude()));
                        double rb = Math.toRadians(brg + 90); // lệch sang phải `off` mét
                        lat += off * Math.cos(rb) / 110540; lon += off * Math.sin(rb) / (111320 * Math.cos(Math.toRadians(lat)));
                        android.location.Location l = new android.location.Location("navsim");
                        l.setLatitude(lat); l.setLongitude(lon); l.setSpeed(kmh / 3.6f); l.setBearing((float) ((brg + 360) % 360));
                        l.setAccuracy(5); l.setTime(System.currentTimeMillis());
                        CarInfo.testSpeed = kmh;
                        UsbGps.injectTest(l);
                        break;
                    }
                    acc += seg;
                }
                pos[0] += kmh / 3.6;
                if (NavGuide.active()) main.postDelayed(this, 1000); else { CarInfo.testSpeed = -1; navSimStep = null; }
            }
        };
        main.post(navSimStep);
    }

    // Câu ngắn (cảnh báo tốc độ, chỉ dẫn rẽ) đọc LẦN LƯỢT: đang đọc thì xếp hàng, đọc xong câu trước mới tới câu sau
    // (2026-11-24, dẫn đường: "Bắt đầu dẫn đường…" và "250 mét nữa rẽ phải…" có thể tới cùng lúc). Hàng tối đa 3 câu,
    // câu chờ quá 20 giây bỏ (chỉ dẫn cũ không còn đúng).
    private final java.util.ArrayDeque<Object[]> sayQueue = new java.util.ArrayDeque<>();
    private boolean saying;

    void sayShort(final String text) {
        main.post(() -> {
            while (sayQueue.size() >= 3) sayQueue.pollFirst();
            sayQueue.addLast(new Object[]{text, android.os.SystemClock.uptimeMillis()});
            if (!saying) sayNext();
        });
    }

    private android.media.MediaPlayer sayMp;
    private Runnable sayDone;

    /**
     * MinAI vừa mở mic: dừng ngay câu chỉ đường / cảnh báo đang đọc (2026-11-27). Trước đây câu đang đọc (tới 15 giây) vẫn phát
     * ra loa trong lúc mic thu → MinAI nghe "250 mét nữa rẽ phải…" thành câu hỏi. Câu bị dừng bỏ luôn (chỉ dẫn cũ).
     */
    private void stopSay() {
        android.media.MediaPlayer m = sayMp;
        sayMp = null;
        if (m != null) { try { m.release(); } catch (RuntimeException ignored) { } }
        Runnable d = sayDone;
        sayDone = null;
        if (d != null) d.run(); // trả kênh âm thanh; câu kế tiếp tự chờ tới khi mic đóng
    }

    private void sayNext() {
        Object[] q;
        do { q = sayQueue.pollFirst(); }
        while (q != null && android.os.SystemClock.uptimeMillis() - (Long) q[1] > 20_000);
        if (q == null) { saying = false; return; }
        saying = true;
        // 2026-11-27: MinAI đang mở mic thì chờ (câu chỉ dẫn phát ra loa sẽ lọt vào mic); quá 20 giây câu tự bị bỏ ở trên.
        if (minAi != null && minAi.isListening()) { sayQueue.addFirst(q); main.postDelayed(this::sayNext, 500); return; }
        final String text = (String) q[0];
        // 2026-11-26 (chủ xe duyệt): BỎ tiếng "tít tít" trước câu đọc. Câu đã soạn sẵn (VoiceCache) thì phát ngay tệp có sẵn.
        // Âm thanh: nhạc đang phát (Bluetooth / radio / app) → KHÔNG giành nguồn media (làm nhạc Bluetooth dừng 14–22 giây);
        // xin kênh chỉ dẫn đường của hãng + "hạ nhỏ" của Android để nhạc nhỏ xuống rồi to lại. Không có gì phát → giữ nguồn
        // media như cũ (không thì hãng tắt tiếng kênh media, giọng bị câm).
        final java.io.File ready = VoiceCache.get(this, text);
        if (ready == null && !MinAiServer.configured(this)) { main.postDelayed(this::sayNext, 300); return; }
        final android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        final boolean mix = am.isMusicActive() && !(audio != null && audio.isHolding());
        final android.media.AudioAttributes attrs = new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build();
        final android.media.AudioFocusRequest duck = new android.media.AudioFocusRequest.Builder(
                android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build();
        final boolean[] held = {false};
        final Runnable done = new Runnable() { // một lần duy nhất: hết câu / lỗi / quá 15 giây
            boolean ran;
            @Override public void run() {
                if (ran) return;
                ran = true;
                main.removeCallbacks(this);
                if (held[0]) {
                    if (mix) { am.abandonAudioFocusRequest(duck); if (audio != null) audio.naviVoice(false); }
                    else holdCarAudio("say", false);
                }
                sayNext();
            }
        };
        main.postDelayed(done, 15_000);
        final java.util.function.Consumer<String> play = src -> {
            try {
                if (mix) { if (audio != null) audio.naviVoice(true); am.requestAudioFocus(duck); }
                else holdCarAudio("say", true);
                held[0] = true;
                android.media.MediaPlayer mp = new android.media.MediaPlayer();
                sayMp = mp;
                sayDone = done;
                mp.setAudioAttributes(attrs);
                mp.setDataSource(src);
                mp.setOnPreparedListener(android.media.MediaPlayer::start);
                mp.setOnCompletionListener(m -> { if (sayMp == m) sayMp = null; m.release(); done.run(); });
                mp.setOnErrorListener((m, w, e) -> { if (sayMp == m) sayMp = null; m.release(); done.run(); return true; });
                mp.prepareAsync();
            } catch (Exception e) { done.run(); }
        };
        android.util.Log.i("CarHomeVoice", (ready != null ? "phát sẵn" : "đọc qua mạng") + (mix ? ", hạ nhỏ nhạc" : "") + ": " + text);
        if (ready != null) { play.accept(ready.getPath()); return; }
        new Thread(() -> {
            final String url = MinAiServer.speak(BackGestureService.this, text);
            main.post(() -> { if (url == null) done.run(); else play.accept(url); });
        }, "CarHomeSayShort").start();
    }

    private void speak(final MinAiBar v, String url) {
        stopVoice();
        v.holdMedia(true);
        try {
            final android.media.MediaPlayer mp = new android.media.MediaPlayer();
            voice = mp;
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(url);
            // Máy chủ có thể trả tts_url lỗi (404 khi Vbee quá tải — Windows báo 2026-11-23): coi như không có giọng,
            // vẫn hiện chữ. Không bắt đầu đọc được trong 8 giây thì cũng bỏ qua để không giữ nhạc im.
            final Runnable giveUp = new Runnable() {
                @Override public void run() {
                    if (voice != mp) return;
                    android.util.Log.w("CarHomeMinAiServer", "giọng đọc không tới trong 8 giây, bỏ qua");
                    stopVoice();
                    v.holdMedia(false); runFollowUp();
                }
            };
            main.postDelayed(giveUp, 8000);
            mp.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(android.media.MediaPlayer m) {
                    main.removeCallbacks(giveUp);
                    m.start();
                    // mạng đứt giữa câu: không có "xong" lẫn "lỗi" → nhạc bị giữ tắt mãi. Quá thời lượng + 5 giây thì coi như xong.
                    int d = m.getDuration();
                    main.postDelayed(() -> {
                        if (voice != mp) return;
                        android.util.Log.w("CarHomeMinAiServer", "giọng đọc đứng giữa chừng, bỏ qua");
                        stopVoice();
                        v.holdMedia(false); runFollowUp();
                    }, (d > 0 ? d : 30_000) + 5_000);
                }
            });
            android.media.MediaPlayer.OnCompletionListener done = new android.media.MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(android.media.MediaPlayer m) { stopVoice(); v.holdMedia(false); runFollowUp(); }
            };
            mp.setOnCompletionListener(done);
            mp.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                @Override public boolean onError(android.media.MediaPlayer m, int what, int extra) {
                    android.util.Log.w("CarHomeMinAiServer", "không phát được giọng đọc: " + what + "/" + extra);
                    stopVoice();
                    v.holdMedia(false); runFollowUp();
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            stopVoice();
            v.holdMedia(false); runFollowUp();
        }
    }

    private void stopVoice() {
        if (voice == null) return;
        try { voice.release(); } catch (RuntimeException ignored) { }
        voice = null;
    }

    /** Ô MinAI trong Car Home: MinAI nghe ngay. Trả về false nếu dịch vụ chưa chạy (khi đó mở MinAiActivity). */
    static boolean showMinAi() {
        BackGestureService s = instance;
        if (s == null) return false;
        s.showMinAiOverlay();
        if (s.minAi == null) return false;
        if (!s.minAi.isListening()) s.minAi.listen();
        return true;
    }

    /** Thêm viên MinAI nhỏ ở giữa phía trên. Cửa sổ chỉ to bằng nội dung, phần màn hình còn lại chạm bình thường. */
    private void showMinAiOverlay() {
        if (BuildConfig.LITE) return; // bản chia sẻ: không có MinAI
        if (CarHomePause.isPaused(this)) return;
        if (minAi != null) return;
        final MinAiBar v = new MinAiBar(this);
        v.setListener(new MinAiBar.Listener() {
            @Override public void onCommand(int cmd) {
                if (cmd == MinAiView.CMD_COOL_WEATHER) { coolByWeather(v); return; }
                MinAiCommands.run(BackGestureService.this, cmd);
            }
            @Override public boolean onSpeech(byte[] pcm) { return askServer(v, pcm, null); }
            @Override public void onInterrupt(int why) {
                if (why == MinAiBar.INT_TIMEOUT) { askSongs = null; return; } // câu hỏi hết giờ: câu nói sau không bị coi là câu trả lời
                stopVoice();
                followUp = null;
                if (why == MinAiBar.INT_TAP) askSongs = null;
                if (why == MinAiBar.INT_LISTEN && !autoListening) autoFollow = 0;
                if (why == MinAiBar.INT_LISTEN) stopSay();
            }
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        // Vẽ sóng bằng GPU: trên xe (2026-11-22) vẽ bằng phần mềm tốn ~0,5 nhân CPU khi đang nghe.
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = Math.round(14 * getResources().getDisplayMetrics().widthPixels / 1920f);
        lp.setTitle("CarHomeMinAI");
        try {
            ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
            minAi = v; // lúc chờ MinAiBar tự ẩn
        } catch (RuntimeException e) {
            minAi = null;
        }
    }

    // ---------- Điều hoà (bấm hộ nút trong app Điều hoà của hãng; xem ClimateControl) ----------
    private ClimateControl climate;

    private ClimateControl climate() {
        if (climate == null) climate = new ClimateControl(this);
        return climate;
    }

    /** Ngoài trời ≥ 30 °C → đề xuất 23 °C; 25–29 °C → 25 °C; mát hơn thì không đổi. Luôn hỏi lại trước khi đặt. */
    static int comfortTarget(int outside) {
        if (outside >= 30) return 23;
        if (outside >= 25) return 25;
        return -1;
    }

    private void coolByWeather(final MinAiBar v) { coolByWeather(v, null); }

    /** forcedOut: chỉ dùng khi thử bằng ADB trên máy ảo (không có dịch vụ xe). */
    private void coolByWeather(final MinAiBar v, Integer forcedOut) {
        // Trên xe (2026-11-22): lệnh 7 (getAmbientTemperature) trả 0, còn nhiệt độ ngoài trong trạng thái điều hoà
        // (airTempOutCar) khớp dòng "Outside 21℃" của hãng. Nên lấy từ trạng thái điều hoà trước.
        int out = CarInfo.UNKNOWN;
        if (forcedOut != null) out = forcedOut;
        else {
            CarInfo.Air a = CarInfo.air();
            if (a != null && a.outsideTemp > -40 && a.outsideTemp < 70) out = Math.round(a.outsideTemp);
        }
        if (out == CarInfo.UNKNOWN || out < -40 || out > 70) {
            v.show(MinAiView.OFFLINE, "", "Tôi không đọc được nhiệt độ ngoài trời của xe.");
            return;
        }
        final int target = comfortTarget(out);
        if (target < 0) {
            v.show(MinAiView.ANSWER, "", "Ngoài trời đang " + out + " độ, khá dễ chịu. Tôi không đổi điều hoà.");
            return;
        }
        v.confirm("Ngoài trời đang " + out + " độ, khá nóng. Tôi đặt điều hoà " + target + " độ nhé?", new Runnable() {
            @Override public void run() { setTemperatureFromMinAi(v, target); }
        });
    }

    /** Đặt nhiệt độ điều hoà không qua MinAI (nút − / + trên cột trái riutube toàn màn hình). */
    void setTemperature(int target) {
        climate().setTemperature(target, (ok, msg) -> android.util.Log.i("CarHomeClimate", "riutube đặt " + target + "° → " + ok + " " + msg));
    }

    private void setTemperatureFromMinAi(final MinAiBar v, int target) {
        v.show(MinAiView.THINKING, "", "Đang đặt điều hoà " + target + " độ…");
        climate().setTemperature(target, new ClimateControl.Result() {
            @Override public void done(boolean ok, String message) {
                if (minAi == v) v.show(ok ? MinAiView.ANSWER : MinAiView.OFFLINE, "", message);
            }
        });
    }

    private void hideMinAiOverlay() {
        if (minAi == null) return;
        try {
            ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).removeView(minAi);
        } catch (RuntimeException ignored) { }
        minAi = null;
    }

    /** Dải mép dưới: vuốt lên để mở Car Home. */
    private void addBottomEdge(float d) {
        // Dải mép dưới kiêm thanh home (HomeBar): vuốt lên về Car Home; trong app cài thêm thì có thanh và hiệu ứng thẻ.
        bottom = new HomeBar(this, new HomeBar.Host() {
            @Override public boolean panelOpen() { return panelOpen || vendorPanelOpen(); }
            @Override public void goHome(boolean withCard) { openHome(withCard); }
            @Override public void openRecents() { if (!BuildConfig.LITE) RecentsPanel.show(BackGestureService.this); } // bản chia sẻ: không đa nhiệm
        }, d, SWIPE_UP_DP * d);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, Math.round(BOTTOM_DP * d),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, // biết có chạm để hiện thanh home
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.START | Gravity.BOTTOM;
        lp.setTitle("CarHomeBottomEdge");
        try {
            ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).addView(bottom, lp);
            bottomLp = lp;
        } catch (RuntimeException e) {
            bottom = null;
        }
    }

    /**
     * Bảng kéo xuống của hãng vừa mở hoặc đóng. Khi bảng mở: dải mép dưới cho chạm đi xuyên qua (để vuốt ở đâu
     * trên bảng cũng đóng được bảng) và viên RAM ẩn đi. Khi bảng đóng thì trở lại như cũ.
     * Trên xe, bảng là cửa sổ hệ thống toàn màn hình của launcher gốc và biến mất hẳn khi đóng (kiểm tra 2026-11-21).
     */
    private boolean splashHide;

    /** MinAI bắt đầu / xong: xin / trả nguồn media với dịch vụ âm thanh của hãng (để tiếng báo, giọng đọc không bị câm). */
    static void holdCarAudio(boolean on) { holdCarAudio("minai", on); }

    /** who: bên đang cần kênh media ("minai" = viên MinAI, "say" = câu đọc ngắn) — mỗi bên tự trả phần của mình. */
    static void holdCarAudio(String who, boolean on) {
        BackGestureService s = instance;
        if (s != null && s.audio != null) s.audio.holdForAssistant(who, on);
    }
    // Thời điểm 2 lần bấm phím giọng nói gần nhất (để biết đang bấm liên tiếp)
    private long lastVoicePress = -10_000, prevVoicePress = -20_000;
    private static final long RAPID_MS = 1200;

    /** Màn chào Sport của Car Home đang hiện: tạm ẩn viên RAM để màn hình chỉ còn ảnh xe. */
    static void hideOverlaysForSplash(boolean hide) {
        BackGestureService s = instance;
        if (s == null) return;
        s.splashHide = hide;
        if (s.stats != null) s.stats.setVisibility(hide || s.panelOpen ? View.INVISIBLE : View.VISIBLE);
    }

    private void setPanelOpen(boolean open) {
        if (open == panelOpen) return;
        panelOpen = open;
        if (stats != null) stats.setVisibility(open || splashHide ? View.INVISIBLE : View.VISIBLE);
        if (open && minAi != null) minAi.collapse(); // bảng của hãng mở thì MinAI thu lại và ẩn
        updateHomeBar();
        if (bottom != null && bottomLp != null) {
            if (open) bottomLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            else bottomLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            try {
                ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).updateViewLayout(bottom, bottomLp);
            } catch (RuntimeException ignored) { }
        }
    }

    /** withCard: đang có hiệu ứng thẻ (AppCardOverlay) che màn hình nên tắt hiệu ứng cửa sổ của hệ thống. */
    /**
     * App tắt hẳn khi về màn hình chính Car Home (2026-11-26, chủ xe yêu cầu: Cho Phim vẫn chạy ẩn, tốn RAM + phát tiếng).
     * Đóng như nút "Buộc dừng" (MinAiCommands.closeApps), sau khi Car Home đã lên màn hình.
     *
     * 2026-11-28 (chủ xe báo: đang xem toàn màn hình, thoát ra Car Home vẫn còn tiếng): bản cũ CHỈ đóng khi về bằng vuốt
     * từ dưới lên, và bỏ qua nếu 1,2 giây sau Car Home chưa kịp lên (xe chậm) → sót. Nay: ghi nhớ app loại này mỗi khi nó ở
     * trước màn hình (closable); hễ màn hình chính Car Home HIỆN (MainActivity.onResume → homeShown) và còn hiện sau 0,7 giây
     * thì đóng — bất kể về bằng cách nào (vuốt lên, phím HOME của xe, Back tới khi thoát, MinAI). Lớp phủ MinAI / bảng chọn
     * không làm MainActivity hiện lại nên không đóng oan khi đang xem.
     */
    static final String[] CLOSE_ON_HOME = {RemoteMode.PHIM_PKG};
    /** Chỉ để thử trên máy ảo: thêm một gói vào danh sách (--es state closetest --es pkg com.android.music). */
    private static volatile String closeTestPkg;
    private String closable;

    private static boolean closesOnHome(String p) {
        return p != null && (p.equals(closeTestPkg) || java.util.Arrays.asList(CLOSE_ON_HOME).contains(p));
    }

    /** Lệnh dò (28/11): ghi nhật ký thẻ CarHomeDo mọi chữ Trợ năng đọc được trong các cửa sổ của gói pkg (cả cửa sổ nổi). */
    private void dumpWindowsOf(String pkg) {
        int wins = 0, nodes = 0;
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                String p = String.valueOf(root.getPackageName());
                if (!pkg.equals(p)) { root.recycle(); continue; }
                android.graphics.Rect b = new android.graphics.Rect();
                w.getBoundsInScreen(b);
                android.util.Log.i("CarHomeDo", "cửa sổ loại " + w.getType() + " lớp " + w.getLayer() + " khung " + b.toShortString());
                wins++;
                java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                q.add(root);
                while (!q.isEmpty() && nodes < 400) {
                    AccessibilityNodeInfo n = q.poll();
                    nodes++;
                    CharSequence t = n.getText(), d = n.getContentDescription();
                    if ((t != null && t.length() > 0) || (d != null && d.length() > 0)) {
                        n.getBoundsInScreen(b);
                        android.util.Log.i("CarHomeDo", "  chữ=\"" + t + "\" mô tả=\"" + d + "\" lớp=" + n.getClassName() + " khung " + b.toShortString());
                    }
                    for (int k = 0; k < n.getChildCount(); k++) { AccessibilityNodeInfo c = n.getChild(k); if (c != null) q.add(c); }
                }
            }
        } catch (RuntimeException e) { android.util.Log.w("CarHomeDo", "dò lỗi: " + e); }
        android.util.Log.i("CarHomeDo", "xong: " + wins + " cửa sổ của " + pkg + ", " + nodes + " nút đã duyệt");
    }

    /** Màn hình chính Car Home vừa hiện (MainActivity.onResume). */
    static void homeShown() {
        final BackGestureService s = instance;
        if (s == null || s.closable == null) return;
        s.main.removeCallbacks(s.closeLeft);
        s.main.postDelayed(s.closeLeft, 700);
    }

    private final Runnable closeLeft = this::closeLeftNow;

    private void closeLeftNow() {
        String p = closable;
        if (p == null || !MainActivity.homeResumed()) return; // Car Home không còn ở trước (vd. vừa mở lại app đó): không đóng
        closable = null;
        MinAiCommands.closeApps(this, new String[]{p});
        android.util.Log.i("CarHomeRemote", "về Car Home: đã tắt hẳn " + p);
    }

    private void openHome(boolean withCard) {
        final String from = foregroundPackage();
        if (closesOnHome(from)) closable = from;
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    .putExtra(MainActivity.EXTRA_NO_INTRO, withCard), // thẻ đã đủ chuyển động, ô không hiện dần nữa
                    android.app.ActivityOptions.makeCustomAnimation(this,
                            withCard ? R.anim.carhome_none : R.anim.carhome_enter,
                            withCard ? R.anim.carhome_none : R.anim.carhome_app_exit)
                            .toBundle()); // không thẻ: app đang mở thu nhỏ và mờ đi, Car Home hiện dần
        } catch (RuntimeException ignored) { }
    }

    /**
     * Thanh home chỉ hiện trong app cài thêm. Ẩn ở Car Home và app gốc của xe (com.qinggan.*, com.pateo.*, com.android.*)
     * để không lẫn với cách vuốt quen thuộc ở đó (vuốt lên vẫn về Car Home, chỉ không có thanh và thẻ).
     */
    private void updateHomeBar() {
        if (!(bottom instanceof HomeBar)) return;
        String pkg = foregroundPackage();
        boolean third = pkg != null && !pkg.equals(getPackageName()) && !pkg.equals("android")
                && !pkg.startsWith("com.qinggan.") && !pkg.startsWith("com.pateo.") && !pkg.startsWith("pateo.")
                && (homeBarTest || !pkg.startsWith("com.android."));
        ((HomeBar) bottom).setShowBar(third && !panelOpen);
    }

    /** Chỉ để thử trên máy ảo (mọi app ở đó là com.android.*): --es state homebartest --ez on true. */
    private boolean homeBarTest;

    /** Gói app đang ở trước màn hình (cho SmartTubeRescue). */
    String currentAppPackage() { return foregroundPackage(); }

    /** Gói của cửa sổ app đang dùng (cửa sổ ứng dụng đang hoạt động), hoặc null. Dùng kết quả quét gần nhất (< 1 giây). */
    private String foregroundPackage() {
        if (fgAt >= 0 && android.os.SystemClock.uptimeMillis() - fgAt < 1000) return fgPkg;
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !(w.isActive() || w.isFocused())) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                String p = String.valueOf(root.getPackageName());
                root.recycle();
                fgPkg = p; // 2026-11-27: nhớ luôn — trước đây ở yên một app thì mỗi giây biển tốc độ lại đọc giao diện app đó
                fgAt = android.os.SystemClock.uptimeMillis();
                return p;
            }
        } catch (RuntimeException ignored) { }
        fgPkg = null;
        fgAt = android.os.SystemClock.uptimeMillis();
        return null;
    }

    /** Có cuộc gọi tới / đang gọi: nhả phím vô lăng (Từ chối phải gác máy được ngay) và đóng bảng đa nhiệm. */
    void onCallStarted() {
        if (remote != null) remote.setActive(false);
        RecentsPanel.hide();
    }

    /**
     * Bảng kéo xuống (của hãng, hoặc ngăn thông báo trên máy ảo) là cửa sổ hệ thống lớn. Coi là đang mở khi giao
     * diện bên trong một cửa sổ hệ thống rộng và cao quá nửa màn hình. Dùng kích thước giao diện bên trong
     * (getRoot) vì kích thước cửa sổ mà Trợ năng báo có thể chưa cập nhật sau khi bảng đóng. Thanh trái
     * (144 px) và thanh trạng thái (74 px) quá nhỏ nên không bị tính.
     */
    private boolean vendorPanelOpen() {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            Rect b = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                root.getBoundsInScreen(b);
                boolean visible = root.isVisibleToUser();
                root.recycle();
                if (!visible) continue;
                if (b.width() > dm.widthPixels / 2 && b.height() > dm.heightPixels / 2) return true;
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    private AutoWindow autoWindow;

    @Override public void onDestroy() {
        AirGuard.uninstall();
        DiPlayNav.stop();
        SendInbox.stop();
        ClusterNav.end(false);
        if (autoWindow != null) { autoWindow.destroy(); autoWindow = null; } // đồng hồ không giữ chỉ dẫn cũ khi Car Home dừng
        stopVoice();
        // 2026-11-27: dịch vụ bị tắt / dựng lại mà tiến trình còn sống thì không để lại gì chạy ngầm trên dịch vụ đã huỷ
        RecentsPanel.hide();
        main.removeCallbacksAndMessages(null);
        if (backFx != null) backFx.cancel();
        if (tireWatch != null) { tireWatch.destroy(); tireWatch = null; }
        if (gpsBridge != null) { gpsBridge.destroy(); gpsBridge = null; }
        if (wynLog != null) { wynLog.destroy(); wynLog = null; }
        UsbGps.stopShared();
        for (View v : new View[]{edge, bottom}) {
            if (v == null) continue;
            try {
                ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).removeView(v);
            } catch (RuntimeException ignored) { }
        }
        edge = bottom = null;
        if (stats != null) stats.remove();
        if (airHud != null) { airHud.remove(); airHud = null; }
        if (orientLock != null) { orientLock.remove(); orientLock = null; }
        stats = null;
        if (audio != null) audio.destroy(); // trả nguồn âm thanh nếu đang giữ
        audio = null;
        hideMinAiOverlay();
        if (callWatch != null) callWatch.destroy();
        callWatch = null;
        if (tubeRescue != null) tubeRescue.destroy();
        tubeRescue = null;
        if (remote != null) remote.destroy();
        remote = null;
        if (voiceKey != null) voiceKey.destroy();
        voiceKey = null;
        try { unregisterReceiver(debug); } catch (RuntimeException ignored) { }
        try { unregisterReceiver(remoteOff); } catch (RuntimeException ignored) { }
        try { unregisterReceiver(screenOn); } catch (RuntimeException ignored) { }
        queue.cancel();
        instance = null;
        super.onDestroy();
    }

    /** Mỗi khi có cửa sổ mở/đóng, xem bảng kéo xuống của hãng có đang mở không. */
    // Tối ưu 3 (2026-11-26): trước đây MỖI sự kiện đổi cửa sổ hỏi danh sách cửa sổ 3–4 lần (bảng hãng, app trước mặt, cửa sổ
    // điện thoại, thanh home), mỗi lần còn đọc giao diện app kia; hiệu ứng của chính Car Home sinh hàng chục sự kiện / giây.
    // Giờ: gom sự kiện lại tối đa 1 lần / 150 ms và quét cửa sổ ĐÚNG MỘT LƯỢT; app trước mặt được nhớ cho các phần khác dùng.
    private static final long WIN_GATHER_MS = 150;
    private boolean winScanQueued;
    private String fgPkg;
    private long fgAt = -1;

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOWS_CHANGED || winScanQueued) return;
        winScanQueued = true;
        main.postDelayed(winScan, WIN_GATHER_MS);
    }

    private final Runnable winScan = () -> {
        winScanQueued = false;
        boolean panel = false, phone = false;
        String fg = null;
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            Rect b = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                int type = w.getType();
                boolean app = type == AccessibilityWindowInfo.TYPE_APPLICATION && (w.isActive() || w.isFocused());
                if (!(app && fg == null) && type != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                String pkg = String.valueOf(root.getPackageName());
                if (type == AccessibilityWindowInfo.TYPE_APPLICATION) fg = pkg;
                else {
                    if (CallWatchdog.PHONE_PKG.contentEquals(pkg)) phone = true;
                    root.getBoundsInScreen(b);
                    if (root.isVisibleToUser() && b.width() > dm.widthPixels / 2 && b.height() > dm.heightPixels / 2) panel = true;
                }
                root.recycle();
            }
        } catch (RuntimeException ignored) { }
        if (panel || (fg != null && fgPkg != null && !fg.equals(fgPkg))) RecentsPanel.hide(); // bảng đa nhiệm không tự đóng → che app mới
        if (audio != null && fg != null && !fg.equals(fgPkg)) audio.onForeground(fg);
        if (fg != null && fg.equals(fgPkg)) AirBounce.note(this, fg);
        if (fg != null && !fg.equals(fgPkg)) AirBounce.onForeground(this, fgPkg, fg); // núm điều hoà bật bảng hãng khi xem riutube → đưa riutube lại
        if (fg != null && !fg.equals(fgPkg)) PermPrompt.onForeground(this, fg); // app cài thêm còn thiếu quyền → hộp xin quyền của Car Home
        AdClose.onWindows(this); // quảng cáo toàn màn hình → nút to "Đóng quảng cáo" (nút thật nằm dưới dải chạm của hãng)
        if (closesOnHome(fg)) closable = fg; // về màn hình chính Car Home thì tắt hẳn app này (homeShown)
        fgPkg = fg;
        fgAt = android.os.SystemClock.uptimeMillis();
        setPanelOpen(panel);
        updateHomeBar();
        if (callWatch != null && phone) callWatch.onPhoneWindowEvent();
        if (remote != null) remote.onWindowsChanged();
    };

    @Override public void onInterrupt() { }
}
