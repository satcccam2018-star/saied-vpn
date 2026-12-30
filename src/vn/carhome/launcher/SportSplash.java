// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Màn chào chế độ Sport (2026-11-23, chủ xe duyệt mẫu C + video "tia ôm xe" bản 2).
 *
 * Khi gạt cần số sang Sport TRONG LÚC đang ở màn hình Car Home: phủ kín màn hình 5 giây ảnh U5 Plus trắng với các tia đỏ
 * ôm theo dáng xe trôi về phía đuôi, chữ SPORT trượt vào; mọi thứ khác ẩn (viên RAM cũng tạm ẩn). Hết 5 giây (hoặc chạm)
 * thì mờ đi, trở về Car Home (lúc này đã ở tông đỏ). Đang ở app khác thì không hiện (MainActivity chỉ gọi khi đang hiện).
 *
 * Nhẹ cho chip xe: phần tia chuyển động dựng sẵn trên Mac thành video 5 giây (res/raw/sport_splash.mp4, 1920x720 H.264,
 * 60 khung/giây 6 Mbps, 3,9 MB — bản "xe chạy từ phải vào", tia lướt gió; dựng bằng car-ui-designs: bản đồ hướng tia lấy từ ảnh, xe và bánh xe đứng yên). App chỉ phát lại bằng bộ giải
 * mã phần cứng trên TextureView; chữ SPORT, phóng nhẹ, hiện / mờ là app tự vẽ. Không giải mã ảnh lớn nào trong app.
 * Chỉ hiện khi khung hình đầu của video đã ra (không chớp đen); video lỗi thì bỏ qua, không làm gì.
 */
final class SportSplash extends FrameLayout implements TextureView.SurfaceTextureListener {
    interface Done { void onDone(); }

    private static final long IN_MS = 150, OUT_MS = 500, MAX_MS = 5600;

    private final TextureView video;
    private final Overlay overlay;
    private final Done done;
    private MediaPlayer player;
    private Surface surface;
    private long shownAt = -1;
    private boolean finished, closing;

    /** Phủ lên parent (cửa sổ Car Home). Video chưa ra khung đầu thì vẫn trong suốt. */
    static SportSplash show(ViewGroup parent, Done done) {
        SportSplash s = new SportSplash(parent.getContext(), done);
        parent.addView(s, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return s;
    }

    private SportSplash(Context c, Done done) {
        super(c);
        this.done = done;
        setAlpha(0f);
        video = new TextureView(c);
        video.setSurfaceTextureListener(this);
        video.setOpaque(true);
        addView(video, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        overlay = new Overlay(c);
        addView(overlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        postDelayed(this::fallbackTimeout, 1500); // video không lên được trong 1,5 giây → bỏ
    }

    private void fallbackTimeout() { if (shownAt < 0) finish(true); }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        if (finished) return;
        try {
            surface = new Surface(st);
            player = new MediaPlayer();
            player.setDataSource(getContext(), Uri.parse("android.resource://" + getContext().getPackageName() + "/" + R.raw.sport_splash));
            player.setSurface(surface);
            player.setVolume(0f, 0f);
            player.setOnInfoListener((mp, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame();
                return false;
            });
            player.setOnCompletionListener(mp -> finish(false));
            player.setOnErrorListener((mp, what, extra) -> { finish(true); return true; });
            player.setOnPreparedListener(MediaPlayer::start);
            player.prepareAsync();
        } catch (Exception e) {
            finish(true);
        }
    }

    private void onFirstFrame() {
        if (finished || shownAt >= 0) return;
        shownAt = SystemClock.uptimeMillis();
        BackGestureService.hideOverlaysForSplash(true);
        animate().alpha(1f).setDuration(IN_MS).start();
        overlay.invalidate();
        postDelayed(() -> finish(false), MAX_MS); // phòng khi không nhận được báo hết video
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { release(); return true; }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) finish(false);
        return true; // che Car Home: không bấm xuyên
    }

    /** Kết thúc: immediate = gỡ ngay (rời Car Home, lỗi), không thì mờ đi rồi gỡ. */
    void finish(boolean immediate) {
        if (finished) return;
        if (immediate || shownAt < 0) { cleanup(); return; }
        if (closing) return;
        closing = true;
        animate().alpha(0f).setDuration(OUT_MS).withEndAction(this::cleanup).start();
    }

    private void cleanup() {
        if (finished) return;
        finished = true;
        removeCallbacks(null);
        animate().cancel();
        release();
        BackGestureService.hideOverlaysForSplash(false);
        ViewGroup p = (ViewGroup) getParent();
        if (p != null) p.removeView(this);
        if (done != null) done.onDone();
    }

    private void release() {
        if (player != null) {
            try { player.release(); } catch (RuntimeException ignored) { }
            player = null;
        }
        if (surface != null) { surface.release(); surface = null; }
    }

    /** Chữ SPORT trượt vào từ trái + phóng nhẹ video lúc đầu (theo video mẫu đã duyệt). */
    private final class Overlay extends View {
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG),
                bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Overlay(Context c) {
            super(c);
            Typeface tf = Typeface.create(Theme.medium(), Typeface.BOLD);
            big.setTypeface(tf);
            big.setTextSkewX(-0.22f);
            big.setColor(0xFFFFFFFF);
            small.setTypeface(Theme.medium());
            small.setColor(0xFFFFD6CC);
            bar.setColor(0xFFFF2A2A);
            // 2026-11-26 (chủ xe duyệt): KHÔNG vẽ phần mềm nữa. Lớp này phủ kín màn hình → CPU phải vẽ lại cả tấm 1920×720
            // mỗi khung (5,5 MB) trong lúc giải mã video 60 khung/giây. Android 8.1 vẽ bóng CHỮ bằng GPU được (chỉ chữ SPORT
            // có bóng sáng; thanh đỏ không có bóng) → để GPU vẽ.
        }

        private float ease(float t) { float u = 1 - t; return 1 - u * u * u; }

        @Override protected void onDraw(Canvas c) {
            if (shownAt < 0) return;
            float k = getHeight() / 720f, t = SystemClock.uptimeMillis() - shownAt;
            // Khớp video bản "xe chạy từ phải vào" (chủ xe chọn 2026-11-23): xe tự chạy vào trong video, không phóng;
            // chữ SPORT 115 px trượt dài từ ngoài mép trái vào (bắt đầu 0,25 giây, dài 0,6 giây).
            float te = ease(Math.max(0f, Math.min(1f, (t - 250) / 600f)));
            float size = 115 * k, x = (40 - 700 * (1 - te)) * k, base = 150 * k; // đường chân chữ SPORT
            big.setTextSize(size);
            big.setLetterSpacing(0.12f);
            big.setShadowLayer(30 * k, 0, 0, 0xD9FF2626);
            big.setAlpha(Math.round(255 * te));
            c.drawText("SPORT", x, base, big);
            small.setTextSize(size * 0.19f);
            small.setLetterSpacing(0.33f);
            small.setAlpha(Math.round(230 * te));
            c.drawText("BEIJING U5 PLUS", x + 8 * k, base + size * 0.5f, small);
            bar.setAlpha(Math.round(255 * te));
            r.set(x + 8 * k, base + size * 0.66f, x + 8 * k + size * 1.7f * te, base + size * 0.66f + 5 * k);
            c.drawRect(r, bar);
            if (t < 1300) postInvalidateOnAnimation();
        }
    }
}
