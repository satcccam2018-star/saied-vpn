// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/**
 * MinAI thu gọn: một cửa sổ nhỏ ở giữa phía trên màn hình, đè lên mọi app (mẫu 5 người dùng chọn 2026-11-22).
 *
 * - Chờ: ẨN HẲN (người dùng yêu cầu 2026-11-22), cửa sổ không vẽ, không nhận chạm. Phím giọng nói trên vô lăng hoặc ô
 *   MinAI trong Car Home làm MinAI hiện ra: trượt từ trên xuống; xong việc thì trượt lên và ẩn.
 *   (Viên "✦ MinAI" và lệnh nhanh khi giữ lâu vẫn còn trong mã nhưng không còn cách mở khi đang ẩn.)
 * - Khi gọi: tạm dừng nhạc / video đang phát và kêu "ting" (MinAiCue); micro mở sau tiếng ting. Xong thì phát tiếp.
 * - Đang nghe: dải sóng ~22 sợi mảnh xanh → tím, TRONG SUỐT không khung; im lặng thì lượn nhẹ, nói thì sóng cao lên và
 *   trôi nhanh hơn theo độ to micro. Chạm vào sóng để dừng sớm.
 * - Đang suy nghĩ (gửi máy chủ) / trả lời / lỗi: viên tối nhỏ có một hai dòng chữ; tự thu về sau vài giây. Câu hỏi lại (Đồng ý / Để sau)
 *   thì chờ bạn chạm.
 *
 * Cửa sổ chỉ lớn bằng nội dung (WRAP_CONTENT), nên phần màn hình còn lại vẫn chạm bình thường. Vẽ trên hệ 1920 px rồi
 * nhân hệ số k; không dùng canvas.scale (Android 8.1 vẽ Path ở cỡ gốc rồi phóng to sẽ mờ). Hiệu ứng chỉ chạy khi đang
 * nghe hoặc đang xử lý.
 */
final class MinAiBar extends View {
    interface Listener {
        void onCommand(int command);
        /** Nói xong (có tiếng nói): gửi máy chủ. Trả false nếu chưa cài máy chủ (khi đó MinAI báo như cũ). */
        boolean onSpeech(byte[] pcm);
        /**
         * Chủ xe chen ngang (2026-11-27): INT_LISTEN bắt đầu nghe câu mới, INT_TAP chạm tắt viên, INT_BUTTON chạm nút trả lời,
         * INT_TIMEOUT câu hỏi hết giờ không ai trả lời. Dịch vụ dừng giọng đang đọc / bỏ câu hỏi đang chờ cho khớp.
         */
        default void onInterrupt(int why) { }
    }
    static final int INT_LISTEN = 0, INT_TAP = 1, INT_BUTTON = 2, INT_TIMEOUT = 3;

    private void interrupt(int why) {
        if (why != INT_TIMEOUT) holdMedia = false; // giọng đọc bị cắt ngang thì không còn "đọc xong" để nhả, nhả luôn ở đây
        if (listener != null) listener.onInterrupt(why);
    }

    /** Số phiên hiện tại (đổi mỗi lần nghe / thu lại): trả lời của máy chủ cho phiên cũ thì bỏ. */
    int session() { return session; }

    private static final float REF_W = 1920;
    private static final float WAVE_W = 600, WAVE_H = 128, PILL_H = 52, BOX_H = 64, ORB_S = 40, ORB_B = 46;
    private static final float CHIP_H = 44, CHIP_GAP = 10, MENU_GAP = 10, TEXT_MAX = 640, ASK_MAX = 470;
    private static final long ANSWER_MS = 8000, CONFIRM_MS = 20000, LONG_PRESS_MS = 550, FRAME_MS = 40;

    private static final int[] CHIP_CMD = {MinAiView.CMD_COOL_WEATHER, MinAiView.CMD_YOUTUBE, MinAiView.CMD_PLAY_PAUSE,
            MinAiView.CMD_NEXT, MinAiView.CMD_AC, MinAiView.CMD_MUSIC, MinAiView.CMD_WIFI, MinAiView.CMD_APPS};
    private static final String[] CHIP_TEXT = {"Làm mát theo thời tiết", "Mở YouTube", "Phát / Tạm dừng", "Bài tiếp",
            "Điều hoà", "Nhạc", "Wi-Fi", "Tất cả ứng dụng"};
    private static final int CHIPS_PER_ROW = 4;

    // Màu: nền viên tối xanh đen, viền xanh nhạt (giống ảnh mẫu); dải sóng xanh dương → tím → xanh, mờ dần ở hai đầu.
    private static final int FILL = 0xED070C26, RIM = 0x618296FF, PRESSED = 0x332E4BFF, AMBER = 0xFFFFB74D;
    private static final int[] WAVE_COLORS = {0x004696FF, 0xB346A0FF, 0xFF50AFFF, 0xFF467DFF, 0xFF9664FF, 0xFF785FFF,
            0xB34678FF, 0x004678FF};
    private static final float[] WAVE_POS = {0f, 0.08f, 0.30f, 0.50f, 0.64f, 0.78f, 0.92f, 1f};

    private final float k;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), pill = new RectF(), yesBtn = new RectF(), noBtn = new RectF();
    private final RectF[] chips = new RectF[CHIP_TEXT.length];
    private final Path star = new Path();
    private Listener listener;

    private int state = MinAiView.IDLE, pressed = -1; // pressed: -2 viên, -4 Đồng ý, -5 Để sau, 0.. lệnh nhanh
    private boolean menu, longFired;
    private String text = "";
    private StaticLayout layout;
    private Runnable confirmYes;
    private float w, h; // kích thước nội dung, đơn vị 1920

    // Micro: target là độ to mới nhất (0..1), lv làm mượt theo khung hình. session đổi mỗi lần nghe để bỏ kết quả cũ.
    private final VoiceCapture mic = new VoiceCapture();
    private final MinAiCue cue;   // dừng nhạc + tiếng "ting" khi gọi, phát tiếp khi xong
    private boolean cueOn;
    private float target, lv, appear;
    private int session;
    private boolean demo;
    private double phase, time;
    private long lastFrame;
    private final long start = SystemClock.uptimeMillis();
    private Shader waveShader;
    private float[] seg = new float[0];

    private final Runnable collapse = new Runnable() {
        @Override public void run() {
            if (confirmYes != null) interrupt(INT_TIMEOUT); // câu hỏi có nút mà không ai trả lời: bỏ câu hỏi
            collapse();
        }
    };
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            longFired = true;
            pressed = -1;
            menu = !menu;
            removeCallbacks(collapse);
            if (menu) postDelayed(collapse, ANSWER_MS); // không chọn gì thì tự thu lại
            relayout();
        }
    };
    private final Runnable frame = new Runnable() { @Override public void run() { invalidate(); } };

    MinAiBar(Context c) {
        super(c);
        k = c.getResources().getDisplayMetrics().widthPixels / REF_W;
        cue = new MinAiCue(c);
        tp.setTypeface(Theme.regular());
        for (int i = 0; i < chips.length; i++) chips[i] = new RectF();
        compute();
        setVisibility(GONE); // lúc chờ thì ẩn
    }

    static final String THINKING_TEXT = "Đang suy nghĩ…";
    private static final android.view.animation.Interpolator IN = new android.view.animation.DecelerateInterpolator(1.6f),
            OUT = new android.view.animation.AccelerateInterpolator(1.4f);
    private boolean hiding;

    /** Đang ẩn thì trượt từ trên xuống; đang hiện thì giữ nguyên chỗ. */
    private void reveal() {
        if (getVisibility() == VISIBLE && !hiding) return;
        hiding = false;
        animate().cancel();
        setVisibility(VISIBLE);
        setAlpha(0f);
        setTranslationY(-d(h) - d(16));
        animate().translationY(0).alpha(1f).setDuration(340).setInterpolator(IN).start();
    }

    /** Trượt lên rồi ẩn hẳn (trả lại bộ nhớ hình, không nhận chạm). */
    private void hideAnimated() {
        if (getVisibility() != VISIBLE) { state = MinAiView.IDLE; compute(); return; }
        if (hiding) return;
        hiding = true;
        animate().cancel();
        animate().translationY(-getHeight() - d(16)).alpha(0f).setDuration(240).setInterpolator(OUT).withEndAction(new Runnable() {
            @Override public void run() {
                if (!hiding) return; // vừa có lệnh hiện lại
                hiding = false;
                state = MinAiView.IDLE;
                setVisibility(GONE);
                relayout();
            }
        }).start();
    }

    void setListener(Listener l) { listener = l; }

    boolean isListening() { return state == MinAiView.LISTENING; }

    /** Đang hiện câu trả lời (chưa bị tắt / thu lại). */
    boolean showingAnswer() { return state == MinAiView.ANSWER; }

    /** Lệnh vừa mở nhạc / video mới: khi MinAI xong thì không phát tiếp nguồn đã tạm dừng lúc gọi. */
    void mediaReplaced() { cue.forgetPaused(); }

    /** MinAI có dừng nhạc lúc gọi không (để lệnh "dừng nhạc" chỉ cần giữ nguyên trạng thái dừng). */
    boolean pausedSomething() { return cue.hasPaused(); }

    private boolean holdMedia;
    /** Lời nhắc: viên to, chữ to, viền vàng (người dùng thấy viên thường quá bé, 2026-11-22). */
    private boolean big;

    /** Đang đọc câu trả lời: giữ nhạc dừng; đọc xong (hold=false) thì phát tiếp nếu MinAI đã xong việc. */
    void holdMedia(boolean hold) {
        holdMedia = hold;
        if (!hold && cueOn && state != MinAiView.LISTENING && state != MinAiView.THINKING) { cue.end(); cueOn = false; }
    }

    /** Bắt đầu nghe; đang nghe thì dừng sớm (phần đã nói vẫn được xử lý). */
    void listen() {
        if (state == MinAiView.LISTENING) {
            if (mic.isRunning()) mic.stop();
            else collapse(); // đang giả lập
            return;
        }
        if (!AppPerms.micReady(getContext())) {
            show(MinAiView.OFFLINE, null, "Chưa có quyền micro. Chạm lần nữa để cho phép.");
            return;
        }
        demo = false;
        menu = false;
        interrupt(INT_LISTEN); // đang đọc câu trả lời thì dừng đọc, không để mic thu chính giọng MinAI
        show(MinAiView.LISTENING, null, "");
        startCue();
        final int my = ++session;
        // Micro mở sau tiếng báo (và phần vang của nó) để không thu lẫn tiếng báo và tiếng nhạc đang tắt dần.
        postDelayed(new Runnable() {
            @Override public void run() {
                if (my != session || state != MinAiView.LISTENING || hiding) return;
                startMic(my);
            }
        }, MinAiCue.MIC_DELAY_MS);
    }

    private void startCue() {
        cue.begin();
        cueOn = true;
    }

    private void startMic(final int my) {
        mic.start(getContext(), new VoiceCapture.Callback() {
            @Override public void onLevel(float level) { if (my == session) target = level; }
            @Override public void onDone(byte[] pcm, boolean heard) {
                if (my != session) return;
                if (!heard) { show(MinAiView.OFFLINE, null, "Không nghe thấy giọng nói."); return; }
                float sec = pcm.length / (2f * VoiceCapture.RATE);
                show(MinAiView.THINKING, null, THINKING_TEXT); // đang gửi máy chủ và chờ trả lời
                if (listener != null && listener.onSpeech(pcm)) return;
                // Chưa cài máy chủ: âm thanh không gửi đi đâu và bị bỏ.
                final String msg = String.format(java.util.Locale.US, "Đã nghe %.1f giây. Hiểu lệnh cần máy chủ MinAI.", sec);
                postDelayed(new Runnable() {
                    @Override public void run() { if (my == session && state == MinAiView.THINKING) show(MinAiView.OFFLINE, null, msg); }
                }, 900);
            }
            @Override public void onError(String message) { if (my == session) show(MinAiView.OFFLINE, null, message + "."); }
        });
    }

    /** Thử bằng ADB: trạng thái đang nghe với giọng nói giả lập, không dùng micro. */
    void demoListening() {
        session++;
        mic.stop();
        demo = true;
        menu = false;
        show(MinAiView.LISTENING, null, "");
        startCue(); // thử bằng ADB cũng dừng nhạc và kêu "ting"
    }

    /** Lời nhắc tới giờ: tạm dừng nhạc + tiếng báo, hiện lời nhắc 30 giây (chạm để tắt). */
    void showReminder(String text) {
        menu = false;
        show(MinAiView.ANSWER, null, text);
        big = true;
        relayout();
        startCue();
        removeCallbacks(collapse);
        postDelayed(collapse, 120000); // giữ tới khi bạn chạm tắt, tối đa 2 phút
    }

    /** MinAI hỏi lại; bạn chạm Đồng ý thì chạy yes. */
    void confirm(String question, Runnable yes) { confirm(question, yes, null); }

    private Runnable confirmNo;

    /** Như trên; no chạy khi bạn chạm "Để sau" (null = chỉ báo "không đổi gì"). Hết giờ chờ cũng coi như "Để sau". */
    void confirm(String question, Runnable yes, Runnable no) { confirm(question, "Đồng ý", "Để sau", yes, no); }

    private String yesLabel = "Đồng ý", noLabel = "Để sau";

    /**
     * Hỏi với hai nút tự đặt tên (2026-11-26: "Zing MP3" / "YouTube"). Nút trái chạy yes, nút phải chạy no (không hiện
     * "không đổi gì" như hỏi Đồng ý / Để sau). Mic MinAI mở để nghe câu trả lời thì hai nút ẩn.
     */
    void confirm(String question, String yesText, String noText, Runnable yes, Runnable no) {
        yesLabel = yesText;
        noLabel = noText;
        show(MinAiView.ANSWER, null, question);
        confirmYes = yes;
        confirmNo = no;
        removeCallbacks(collapse);
        postDelayed(collapse, CONFIRM_MS); // không trả lời thì coi như "Để sau"
        relayout();
    }

    /** Thu về viên nhỏ; tắt micro nếu đang nghe (bỏ phần đã thu). */
    void collapse() {
        session++;
        mic.stop();
        demo = false;
        menu = false;
        show(MinAiView.IDLE, null, "");
    }

    /** Đổi trạng thái. you bỏ qua (giao diện gọn chỉ hiện câu trả lời); reply null thì giữ chữ cũ. */
    void show(int st, String you, String reply) {
        if (st != MinAiView.THINKING) stopSpinner(); // vòng xoay chỉ quay lúc đang suy nghĩ
        big = false;
        if (cueOn && !holdMedia && st != MinAiView.LISTENING && st != MinAiView.THINKING) { cue.end(); cueOn = false; } // xong: phát tiếp
        confirmYes = null;
        removeCallbacks(collapse);
        if (st != MinAiView.LISTENING && state == MinAiView.LISTENING && mic.isRunning()) { session++; mic.stop(); }
        if (st == MinAiView.IDLE && !menu) { hideAnimated(); return; } // giữ hình cũ trong lúc trượt lên
        if (st == MinAiView.LISTENING && (state != MinAiView.LISTENING || hiding)) { appear = 0; lv = 0; target = 0; }
        state = st;
        if (reply != null) text = reply;
        if (st == MinAiView.THINKING && text.isEmpty()) text = THINKING_TEXT;
        if (st == MinAiView.ANSWER || st == MinAiView.OFFLINE) postDelayed(collapse, ANSWER_MS);
        // 2026-11-27: "Đang suy nghĩ…" không có hạn → một lệnh không bao giờ trả lời (Zing / YouTube / điều hoà) giữ MinAI và
        // nhạc tắt mãi. Quá 40 giây thì thu lại, nhạc phát tiếp.
        if (st == MinAiView.THINKING) postDelayed(collapse, 40_000);
        relayout();
        reveal();
    }

    @Override protected void onDetachedFromWindow() {
        session++;
        mic.stop();
        cue.release();
        cueOn = false;
        removeCallbacks(collapse);
        removeCallbacks(frame);
        stopSpinner();
        super.onDetachedFromWindow();
    }

    private float d(float v) { return v * k; }

    private void relayout() {
        compute();
        requestLayout(); // cửa sổ WRAP_CONTENT tự đổi cỡ theo nội dung
        invalidate();
    }

    private float textWidth(String s, float size, android.graphics.Typeface tf) {
        tp.setTypeface(tf);
        tp.setTextSize(size);
        return tp.measureText(s);
    }

    /** Tính kích thước và vị trí các phần (đơn vị 1920). */
    private void compute() {
        layout = null;
        switch (state) {
            case MinAiView.LISTENING:
                w = WAVE_W;
                h = WAVE_H;
                break;
            case MinAiView.THINKING:
                w = 10 + ORB_B + 14 + textWidth(text, 23, Theme.regular()) + 26;
                h = BOX_H;
                pill.set(0, 0, w, h);
                break;
            case MinAiView.ANSWER:
            case MinAiView.OFFLINE: {
                TextPaint ap = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                ap.setTypeface(Theme.regular());
                ap.setTextSize((big ? 34 : 23) * k);
                float tw = Math.min(ap.measureText(text) / k, confirmYes != null ? ASK_MAX : big ? 900 : TEXT_MAX); // không đè viên RAM
                layout = StaticLayout.Builder.obtain(text, 0, text.length(), ap, (int) Math.ceil(tw * k))
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(4 * k, 1)
                        .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
                float th = layout.getHeight() / k;
                float ob = big ? 72 : ORB_B;
                w = (big ? 16 : 10) + ob + (big ? 22 : 14) + tw + (big ? 36 : 26);
                h = Math.max(big ? 112 : BOX_H, th + (big ? 40 : 26));
                if (confirmYes != null) {
                    float bw1 = textWidth(yesLabel, 21, Theme.medium()) + 40, bw2 = textWidth(noLabel, 21, Theme.medium()) + 40;
                    float bx = w - 10;
                    yesBtn.set(bx, (h - 44) / 2, bx + bw1, (h + 44) / 2);
                    noBtn.set(yesBtn.right + 10, yesBtn.top, yesBtn.right + 10 + bw2, yesBtn.bottom);
                    w = noBtn.right + 12;
                }
                pill.set(0, 0, w, h);
                break;
            }
            default: {
                float pw = 6 + ORB_S + 10 + textWidth("MinAI", 20, Theme.regular()) + 18;
                w = pw;
                h = PILL_H;
                if (menu) {
                    float y = PILL_H + MENU_GAP, rowW = 0, maxW = 0;
                    float[] widths = new float[chips.length];
                    for (int i = 0; i < chips.length; i++) {
                        widths[i] = textWidth(CHIP_TEXT[i], 20, Theme.regular()) + 36;
                        rowW += widths[i] + (i % CHIPS_PER_ROW == 0 ? 0 : CHIP_GAP);
                        if (i % CHIPS_PER_ROW == CHIPS_PER_ROW - 1 || i == chips.length - 1) { maxW = Math.max(maxW, rowW); rowW = 0; }
                    }
                    w = Math.max(pw, maxW);
                    float x = 0;
                    for (int i = 0; i < chips.length; i++) {
                        if (i % CHIPS_PER_ROW == 0) {
                            if (i > 0) y += CHIP_H + 8;
                            // canh giữa từng hàng
                            float rw = 0;
                            for (int j = i; j < Math.min(chips.length, i + CHIPS_PER_ROW); j++) rw += widths[j] + (j == i ? 0 : CHIP_GAP);
                            x = (w - rw) / 2;
                        }
                        chips[i].set(x, y, x + widths[i], y + CHIP_H);
                        x += widths[i] + CHIP_GAP;
                    }
                    h = y + CHIP_H + 4;
                }
                pill.set((w - pw) / 2, 0, (w + pw) / 2, PILL_H);
                break;
            }
        }
    }

    @Override protected void onMeasure(int wm, int hm) {
        setMeasuredDimension((int) Math.ceil(d(w)), (int) Math.ceil(d(h)));
    }

    @Override protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        waveShader = null; // tạo lại theo bề ngang mới
        xs = new float[0];
    }

    // ---------------- vẽ ----------------

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        switch (state) {
            case MinAiView.LISTENING:
                drawWave(c, now, dt);
                schedule();
                break;
            case MinAiView.THINKING:
                box(c, pill, false);
                orb(c, pill.left + 10 + ORB_B / 2, h / 2, ORB_B / 2);
                float cx = pill.left + 10 + ORB_B / 2;
                // Vòng xoay là hình động vector (res/drawable/minai_spinner.xml) do luồng vẽ riêng của Android quay:
                // không hẹn giờ vẽ lại cả viên nữa → mượt cả khi luồng chính đang bận chờ máy chủ (2026-11-23).
                android.graphics.drawable.Animatable2 sp = spinner();
                if (sp != null) {
                    android.graphics.drawable.Drawable dr = (android.graphics.drawable.Drawable) sp;
                    float rr = ORB_B / 2 + 5 + 3.5f * 48f / 43f / 2f; // cung vẽ ở bán kính 21,5/24 của khung
                    dr.setBounds(Math.round(d(cx - rr * 48f / 43f)), Math.round(d(h / 2 - rr * 48f / 43f)),
                            Math.round(d(cx + rr * 48f / 43f)), Math.round(d(h / 2 + rr * 48f / 43f)));
                    dr.draw(c);
                    if (!sp.isRunning()) sp.start();
                }
                label(c, text, pill.left + 10 + ORB_B + 14, h / 2 + 8, 23, 0xFFFFFFFF, Theme.regular(), Paint.Align.LEFT);
                lastFrame = 0;
                break;
            case MinAiView.ANSWER:
            case MinAiView.OFFLINE:
                box(c, pill, pressed == -2);
                float ob = big ? 72 : ORB_B, op = big ? 16 : 10;
                if (big) { // viền vàng nổi cho lời nhắc
                    r.set(d(pill.left) + 1.5f, d(pill.top) + 1.5f, d(pill.right) - 1.5f, d(pill.bottom) - 1.5f);
                    float rad = d(Math.min(pill.height() / 2, 32));
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(d(3));
                    p.setColor(AMBER);
                    c.drawRoundRect(r, rad, rad, p);
                    p.setStyle(Paint.Style.FILL);
                }
                orb(c, pill.left + op + ob / 2, h / 2, ob / 2);
                if (layout != null) {
                    layout.getPaint().setColor(state == MinAiView.OFFLINE ? AMBER : 0xFFFFFFFF);
                    c.save();
                    c.translate(d(pill.left + op + ob + (big ? 22 : 14)), d(h / 2) - layout.getHeight() / 2f);
                    layout.draw(c);
                    c.restore();
                }
                if (confirmYes != null) {
                    button(c, yesBtn, yesLabel, true, pressed == -4);
                    button(c, noBtn, noLabel, false, pressed == -5);
                }
                lastFrame = 0;
                break;
            default:
                box(c, pill, pressed == -2);
                orb(c, pill.left + 6 + ORB_S / 2, PILL_H / 2, ORB_S / 2);
                label(c, "MinAI", pill.left + 6 + ORB_S + 10, PILL_H / 2 + 7, 20, 0xFFFFFFFF, Theme.regular(), Paint.Align.LEFT);
                if (menu) for (int i = 0; i < chips.length; i++) button(c, chips[i], CHIP_TEXT[i], false, pressed == i);
                lastFrame = 0;
                break;
        }
    }

    private android.graphics.drawable.AnimatedVectorDrawable spin;

    private android.graphics.drawable.Animatable2 spinner() {
        if (spin == null) {
            try {
                spin = (android.graphics.drawable.AnimatedVectorDrawable) getContext().getDrawable(R.drawable.minai_spinner);
                spin.setCallback(this);
            } catch (RuntimeException e) { return null; }
        }
        return spin;
    }

    @Override protected boolean verifyDrawable(android.graphics.drawable.Drawable who) { return who == spin || super.verifyDrawable(who); }

    private void stopSpinner() { if (spin != null && spin.isRunning()) spin.stop(); }

    private void schedule() {
        removeCallbacks(frame);
        if (isShown()) postDelayed(frame, FRAME_MS); // ~25 khung/giây, chỉ khi đang nghe / đang xử lý
    }

    /** Dải sóng nhiều sợi: hai mép là đường giữa ± nửa bề dày (đổi dấu nên dải xoắn), các sợi chia đều giữa hai mép. */
    private void drawWave(Canvas c, long now, float dt) {
        if (demo) { // giọng giả lập: âm tiết lên xuống, thỉnh thoảng ngắt hơi
            long ms = now - start;
            double s1 = Math.abs(Math.sin(ms / 150.0)) * (0.6 + 0.4 * Math.sin(ms / 900.0));
            target = (ms / 1700) % 4 == 3 ? 0f : (float) Math.max(0, Math.min(1, 0.35 + 0.65 * s1));
        }
        lv += (target - lv) * (target > lv ? 0.35f : 0.08f); // lên nhanh, xuống chậm
        appear = Math.min(1f, appear + dt * 4f);             // hiện dần trong ~0,25 giây
        float speed = 1.1f + 1.2f * lv;
        phase += dt * speed;
        time += dt;

        float W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        if (waveShader == null) waveShader = new LinearGradient(0, 0, W, 0, WAVE_COLORS, WAVE_POS, Shader.TileMode.CLAMP);
        int n = (int) (W / d(6)) + 1; // mỗi đoạn ~6 px: đủ mượt, ít việc cho luồng vẽ
        if (seg.length != (n - 1) * 4) seg = new float[(n - 1) * 4];
        float amp = H * 0.32f * (0.35f + 0.65f * lv);
        edges(n, W, H, amp);
        p.setShader(waveShader);
        p.setStyle(Paint.Style.STROKE);

        // lớp sáng mờ: các sợi nét to, rất nhạt, cộng sáng (thay cho làm nhoè, rẻ hơn nhiều)
        // Đo trên xe 2026-11-22: luồng vẽ (RenderThread) tốn nhiều nhất ở nét to đầu tròn có chống răng cưa, nên nét
        // sáng mờ dùng đầu bằng, không chống răng cưa (nhạt nên không thấy khác).
        p.setXfermode(ADD);
        p.setAntiAlias(false);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(d(9));
        ribbon(c, n, cMain, hMain, 0.06f + 0.05f * lv, 3);
        p.setStrokeWidth(d(4));
        ribbon(c, n, cMain, hMain, 0.10f + 0.08f * lv, 3);
        p.setAntiAlias(true);
        // dải phụ mờ phía sau, lệch pha (một nửa số sợi)
        p.setStrokeWidth(Math.max(1f, d(0.7f)));
        ribbon(c, n, cBack, hBack, 0.36f, 2);
        // dải chính: 22 sợi mảnh, cộng sáng nên chỗ sợi chồng nhau sáng lên như ảnh mẫu
        p.setStrokeWidth(Math.max(1f, d(1.1f)));
        ribbon(c, n, cMain, hMain, 1f, 1);
        p.setXfermode(null);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    private static final int LINES = 22;
    private static final android.graphics.PorterDuffXfermode ADD =
            new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD);
    private static final double TAU = Math.PI * 2;

    // Mép dải tính MỘT lần mỗi khung cho mỗi dải (chính / phụ); các sợi chỉ là center + half * f.
    // Trên xe (2026-11-22) tính sin/pow riêng cho từng sợi tốn ~0,6 nhân CPU; tính chung thì nhẹ hơn ~30 lần.
    private float[] xs = new float[0], env = new float[0], env2 = new float[0];
    private float[] cMain = new float[0], hMain = new float[0], cBack = new float[0], hBack = new float[0];

    private void edges(int n, float W, float H, float amp) {
        if (xs.length != n) {
            xs = new float[n]; env = new float[n]; env2 = new float[n];
            cMain = new float[n]; hMain = new float[n]; cBack = new float[n]; hBack = new float[n];
            for (int j = 0; j < n; j++) {
                xs[j] = j * W / (n - 1);
                double t = (double) j / (n - 1);
                env[j] = (float) (0.35 + 0.65 * Math.pow(Math.sin(Math.PI * t), 0.8));
                env2[j] = (float) (0.4 + 0.6 * Math.sin(Math.PI * t));
            }
        }
        float cy = H / 2, hw = H * (0.13f + 0.06f * lv);
        for (int j = 0; j < n; j++) {
            double t = (double) j / (n - 1);
            for (int b = 0; b < 2; b++) {
                double ph = b == 0 ? 0 : 2.4;
                float center = cy + amp * env[j] * (float) (0.78 * Math.sin(TAU * 1.55 * t - phase + ph)
                        + 0.22 * Math.sin(TAU * 2.7 * t + 0.7 * phase + ph * 1.6));
                float half = hw * env2[j] * (float) Math.sin(TAU * 0.95 * t + 0.45 * time + ph + 1.2) * (b == 0 ? 1f : 0.8f);
                if (b == 0) { cMain[j] = center; hMain[j] = half; } else { cBack[j] = center; hBack[j] = half; }
            }
        }
    }

    private void ribbon(Canvas c, int n, float[] cen, float[] half, float alpha, int every) {
        for (int i = 0; i < LINES; i += every) {
            float f = i / (LINES - 1f) * 2 - 1;
            boolean edge = i == 0 || i == LINES - 1;
            float a = (edge ? 1f : 0.45f + 0.3f * (1 - Math.abs(f))) * alpha * appear;
            p.setAlpha(Math.round(255 * Math.min(1f, a)));
            float px = xs[0], py = cen[0] + half[0] * f;
            for (int j = 1; j < n; j++) {
                float y = cen[j] + half[j] * f;
                int o = (j - 1) * 4;
                seg[o] = px; seg[o + 1] = py; seg[o + 2] = xs[j]; seg[o + 3] = y;
                px = xs[j];
                py = y;
            }
            c.drawLines(seg, 0, (n - 1) * 4, p);
        }
    }

    /** Viên tối xanh đen, viền xanh nhạt. */
    private void box(Canvas c, RectF b, boolean down) {
        r.set(d(b.left) + 0.5f, d(b.top) + 0.5f, d(b.right) - 0.5f, d(b.bottom) - 0.5f);
        float rad = d(Math.min(b.height() / 2, 32));
        p.setStyle(Paint.Style.FILL);
        p.setColor(FILL);
        c.drawRoundRect(r, rad, rad, p);
        if (down) { p.setColor(PRESSED); c.drawRoundRect(r, rad, rad, p); }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d(1.5f));
        p.setColor(RIM);
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void button(Canvas c, RectF b, String s, boolean primary, boolean down) {
        r.set(d(b.left), d(b.top), d(b.right), d(b.bottom));
        float rad = r.height() / 2;
        p.setStyle(Paint.Style.FILL);
        p.setColor(primary ? (down ? 0xFF3A62D9 : 0xFF4F7BFF) : (down ? 0xFF1C2550 : FILL));
        c.drawRoundRect(r, rad, rad, p);
        if (!primary) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d(1.5f));
            p.setColor(RIM);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        }
        label(c, s, b.centerX(), b.centerY() + 7, primary ? 21 : 20, 0xFFFFFFFF, primary ? Theme.medium() : Theme.regular(), Paint.Align.CENTER);
    }

    /** Quả cầu kính nhỏ có ngôi sao lấp lánh. */
    private void orb(Canvas c, float cx, float cy, float rad) {
        float x = d(cx), y = d(cy), R = d(rad);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF); // độ trong của nét vẽ trước sẽ làm quả cầu tối đi
        p.setShader(new RadialGradient(x - R * 0.36f, y - R * 0.44f, R * 1.6f,
                new int[]{0xF2C9F4FF, 0xD94FA8FF, 0xD95A3DE6}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, R, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d(1.5f));
        p.setColor(0x8CFFFFFF);
        c.drawCircle(x, y, R - d(0.75f), p);
        // ngôi sao 4 cánh (vẽ ở cỡ thật, không phóng to)
        float s = R * 0.5f;
        star.rewind();
        star.moveTo(x, y - s);
        star.quadTo(x + s * 0.1f, y - s * 0.1f, x + s, y);
        star.quadTo(x + s * 0.1f, y + s * 0.1f, x, y + s);
        star.quadTo(x - s * 0.1f, y + s * 0.1f, x - s, y);
        star.quadTo(x - s * 0.1f, y - s * 0.1f, x, y - s);
        star.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawPath(star, p);
    }

    private void label(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf, Paint.Align a) {
        tp.setTypeface(tf);
        tp.setTextSize(d(size));
        tp.setColor(color);
        tp.setTextAlign(a);
        c.drawText(s, d(x), d(y), tp);
    }

    // ---------------- chạm ----------------

    private int hit(float x, float y) {
        if (state == MinAiView.ANSWER && confirmYes != null) {
            if (yesBtn.contains(x, y)) return -4;
            if (noBtn.contains(x, y)) return -5;
        }
        if (state == MinAiView.IDLE && menu) {
            for (int i = 0; i < chips.length; i++) {
                RectF b = chips[i];
                if (x >= b.left - 4 && x <= b.right + 4 && y >= b.top - 4 && y <= b.bottom + 4) return i;
            }
        }
        if (state == MinAiView.LISTENING) return -2; // chạm đâu trên sóng cũng được
        return pill.contains(x, y) ? -2 : -1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / k, y = e.getY() / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit(x, y);
                longFired = false;
                if (pressed == -2 && state == MinAiView.IDLE) postDelayed(longPress, LONG_PRESS_MS);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed != -1 && hit(x, y) != pressed) { pressed = -1; removeCallbacks(longPress); invalidate(); }
                return true;
            case MotionEvent.ACTION_UP: {
                removeCallbacks(longPress);
                int pr = pressed;
                pressed = -1;
                invalidate();
                if (longFired || pr == -1) return true;
                if (pr >= 0) {
                    menu = false;
                    relayout();
                    if (listener != null) listener.onCommand(CHIP_CMD[pr]);
                } else if (pr == -4) {
                    Runnable yes = confirmYes;
                    confirmYes = null;
                    interrupt(INT_BUTTON);
                    if (yes != null) yes.run();
                } else if (pr == -5) {
                    Runnable no = confirmNo;
                    confirmNo = null;
                    interrupt(INT_BUTTON);
                    if (!"Để sau".equals(noLabel) && no != null) { no.run(); return true; } // nút tự đặt tên: chỉ làm việc của nút
                    show(MinAiView.ANSWER, null, "Được, tôi không đổi gì.");
                    if (no != null) no.run();
                } else if (state == MinAiView.IDLE) {
                    if (menu) { menu = false; relayout(); } else listen();
                } else if (state == MinAiView.LISTENING) {
                    listen(); // dừng sớm
                } else if (state != MinAiView.THINKING) {
                    interrupt(INT_TAP);
                    collapse();
                }
                return true;
            }
            default:
                removeCallbacks(longPress);
                pressed = -1;
                invalidate();
                return true;
        }
    }
}
