// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * DANH SÁCH PHÁT TRÊN THANH TRÊN (2026-11-26, chủ xe yêu cầu): trong ô riutube nấc vừa, bấm ✕ ở cột "Tiếp theo" → các bài
 * "bay" lên nằm thành hàng ngang trên thanh trên, cạnh nút "Ứng dụng" (tới trước viên Wi-Fi / RAM); video trong ô to ra.
 * Chạm một bài = phát bài đó; nút mũi tên xuống ở cuối dải = đưa danh sách về lại cột "Tiếp theo" (bay xuống).
 *
 * Lớp phủ trong suốt phủ cả màn hình (chạm xuyên qua chỗ trống). Hiệu ứng bay: mỗi bài là một "bóng" nằm thẳng trong lớp phủ
 * (không bị dải cắt), chỉ đổi translation / scale (thuộc tính RenderThread, lớp phần cứng) → 60 khung/giây, không vẽ lại
 * màn hình chính. Bài sau xuất phát trễ 45 ms, đường bay cong (ngang đi êm, dọc đi nhanh trước).
 */
final class DockStrip extends FrameLayout {
    interface Host {
        /** Chỗ của dải (điểm ảnh): bên phải nút Ứng dụng, cao bằng nút. */
        Rect stripRect();
        /** Ô riutube hiện tại (điểm ảnh) — gốc toạ độ của các dòng app riutube gửi. */
        Rect tileRect();
        /** Đặt lớp phủ lên trên ô riutube (nhưng dưới tay nắm / hiệu ứng mở app). */
        void raise();
    }

    private static final long FLY_MS = 480, STAGGER_MS = 45, FADE_MS = 160;
    private static final PathInterpolator EASE = new PathInterpolator(0.3f, 0f, 0.1f, 1f);
    private static final PathInterpolator RISE = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f); // dọc đi nhanh trước: đường cong

    private final Host host;
    private final float k; // hệ số cỡ (thiết kế 1920×720 → điểm ảnh)
    private final HorizontalScrollView scroll;
    private final LinearLayout row;
    private final View back;
    private final ArrayList<View> chips = new ArrayList<>();
    private final ArrayList<View> ghosts = new ArrayList<>();
    private ArrayList<String> titles = new ArrayList<>();
    private ArrayList<Bitmap> thumbs = new ArrayList<>();
    private long[] secs = new long[0];
    /** Vị trí các dòng lúc bay lên (toạ độ trong ô) — để bay xuống đúng chỗ. */
    private int[] lastRects;
    private boolean shown;
    private Theme theme;

    DockStrip(Context c, Host h, float scale) {
        super(c);
        host = h;
        k = scale;
        setVisibility(GONE); // giữ cắt theo khung con: dải không tràn qua viên Wi-Fi / RAM (bóng bay vẫn hiện đủ)
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, -1));
        addView(scroll, new LayoutParams(1, 1));
        back = new BackButton(c);
        back.setOnClickListener(v -> flyDown());
        addView(back, new LayoutParams(1, 1));
    }

    private int px(float design) { return Math.round(design * k); }

    private int chipW() { return px(290); }

    private int chipH() { return px(60); }

    private int gap() { return px(10); }

    boolean shown() { return shown; }

    /** App riutube gửi danh sách (Link DOCK). */
    void set(Bundle b) {
        ArrayList<String> t = b.getStringArrayList("titles");
        if (t == null || t.isEmpty()) { hide(); return; }
        titles = t;
        ArrayList<Bitmap> th = b.getParcelableArrayList("thumbs");
        thumbs = th != null ? th : new ArrayList<>();
        long[] s = b.getLongArray("secs");
        secs = s != null ? s : new long[0];
        theme = Theme.current(getContext());
        place();
        host.raise();
        boolean animate = b.getBoolean("animate");
        int[] rects = b.getIntArray("rects");
        if (animate && rects != null && rects.length >= 4) { lastRects = rects; flyUp(rects, b.getInt("first")); return; }
        rebuild(1f);
        if (!shown) { // hiện lại (Car Home quay về, đổi nấc…): mờ dần vào
            shown = true;
            setVisibility(VISIBLE);
            scroll.setAlpha(0f);
            back.setAlpha(0f);
            scroll.animate().alpha(1f).setDuration(FADE_MS).start();
            back.animate().alpha(1f).setDuration(FADE_MS).start();
        }
    }

    /** Thôi hiện dải (rời màn phát, ô nhỏ / toàn màn hình, tắt ô, Car Home bị che). */
    void hide() {
        if (!shown && ghosts.isEmpty()) return;
        shown = false;
        clearGhosts();
        scroll.animate().cancel();
        back.animate().cancel();
        setVisibility(GONE);
        row.removeAllViews();
        chips.clear();
    }

    private void place() {
        Rect r = host.stripRect();
        int bw = chipH();
        LayoutParams sl = (LayoutParams) scroll.getLayoutParams();
        sl.width = Math.max(0, r.width() - bw - gap());
        sl.height = r.height();
        sl.leftMargin = r.left;
        sl.topMargin = r.top;
        scroll.setLayoutParams(sl);
        LayoutParams bl = (LayoutParams) back.getLayoutParams();
        bl.width = bw;
        bl.height = r.height();
        bl.leftMargin = r.right - bw;
        bl.topMargin = r.top;
        back.setLayoutParams(bl);
    }

    private void rebuild(float alpha) {
        row.removeAllViews();
        chips.clear();
        for (int i = 0; i < titles.size(); i++) {
            View v = chip(i);
            v.setAlpha(alpha);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(chipW(), chipH());
            if (i > 0) lp.leftMargin = gap();
            row.addView(v, lp);
            chips.add(v);
        }
    }

    /** Một bài: ảnh bìa nhỏ + tên (2 dòng), nền kính như nút "Ứng dụng". */
    private View chip(int i) {
        Context c = getContext();
        boolean light = theme != null && theme.light;
        LinearLayout v = new LinearLayout(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(5), px(4), px(12), px(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(light ? 0xE6FFFFFF : 0x24FFFFFF);
        bg.setCornerRadius(px(16));
        bg.setStroke(Math.max(1, px(1)), light ? 0x1F000000 : 0x2EFFFFFF);
        v.setBackground(bg);
        ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap b = i < thumbs.size() ? thumbs.get(i) : null;
        if (b != null) img.setImageBitmap(b);
        else img.setBackgroundColor(light ? 0xFFDADDE1 : 0xFF2A2E35);
        final float rr = px(10);
        img.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rr); }
        });
        img.setClipToOutline(true);
        v.addView(img, new LinearLayout.LayoutParams(px(92), px(52)));
        TextView t = new TextView(c);
        t.setText(titles.get(i));
        t.setTextColor(theme != null ? theme.label : 0xFFFFFFFF);
        t.setTypeface(Theme.medium());
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(15));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.05f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = px(10);
        v.addView(t, tl);
        final int idx = i;
        v.setOnClickListener(x -> YtPanel.playAt(idx));
        return v;
    }

    /** Toạ độ (trong lớp phủ) của bài i trên dải, tính cả đang cuộn. */
    private float[] slot(int i) {
        Rect r = host.stripRect();
        return new float[]{r.left + i * (chipW() + gap()) - scroll.getScrollX(), r.top};
    }

    /** Số bài thấy được trên dải. */
    private int visibleCount() {
        int w = ((LayoutParams) scroll.getLayoutParams()).width;
        return Math.max(1, (w + chipW() + gap() - 1) / (chipW() + gap()));
    }

    // ---------- bay lên ----------
    private void flyUp(int[] rects, int first) {
        clearGhosts();
        shown = true;
        setVisibility(VISIBLE);
        scroll.scrollTo(0, 0);
        rebuild(0f);
        scroll.setAlpha(1f);
        back.setAlpha(0f);
        back.animate().alpha(1f).setStartDelay(FLY_MS - 120).setDuration(FADE_MS).start();
        Rect tile = host.tileRect();
        int vis = visibleCount();
        int rows = rects.length / 4;
        long lastEnd = 0;
        for (int i = 0; i < titles.size(); i++) {
            int r = i - first; // dòng thứ r đang thấy trong cột "Tiếp theo"
            if (i >= vis) { chips.get(i).setAlpha(1f); continue; } // ngoài dải: chỉ hiện sẵn (cuộn mới thấy)
            if (r < 0 || r >= rows) { // dòng không thấy trong cột: hiện dần tại chỗ
                chips.get(i).animate().alpha(1f).setStartDelay(FLY_MS / 2).setDuration(FADE_MS * 2).start();
                continue;
            }
            float sx = tile.left + rects[r * 4], sy = tile.top + rects[r * 4 + 1], sh = rects[r * 4 + 3];
            float[] to = slot(i);
            long delay = (long) r * STAGGER_MS;
            fly(i, sx, sy, sh / chipH(), to[0], to[1], 1f, delay, true);
            lastEnd = Math.max(lastEnd, delay + FLY_MS);
        }
    }

    // ---------- bay xuống ----------
    private void flyDown() {
        if (!shown) return;
        YtPanel.undock(); // app riutube hiện lại cột "Tiếp theo" (mờ dần, trễ ~0,36 s) — bóng hạ xuống đúng lúc
        Rect tile = host.tileRect();
        int vis = visibleCount();
        int firstChip = Math.max(0, (scroll.getScrollX() + gap()) / (chipW() + gap()));
        clearGhosts();
        back.animate().cancel();
        back.animate().alpha(0f).setDuration(FADE_MS).start();
        int n = 0;
        for (int i = firstChip; i < Math.min(titles.size(), firstChip + vis); i++, n++) {
            float[] from = slot(i);
            float tx, ty, th;
            if (lastRects != null && n * 4 + 3 < lastRects.length) {
                tx = tile.left + lastRects[n * 4];
                ty = tile.top + lastRects[n * 4 + 1];
                th = lastRects[n * 4 + 3];
            } else { // chưa có vị trí dòng: ước theo cột phải của ô
                th = px(88);
                tx = tile.left + tile.width() * 0.715f;
                ty = tile.top + px(120) + n * (th + px(6));
            }
            if (ty > tile.bottom) { chips.get(i).setAlpha(0f); continue; }
            chips.get(i).setAlpha(0f);
            fly(i, from[0], from[1], 1f, tx, ty, th / chipH(), (long) n * STAGGER_MS, false);
        }
        for (View c : chips) c.setAlpha(0f);
        shown = false;
        postDelayed(() -> { if (!shown) { setVisibility(GONE); row.removeAllViews(); chips.clear(); } },
                FLY_MS + (long) vis * STAGGER_MS + FADE_MS + 40);
    }

    /** Một bóng bay từ (fx, fy, cỡ fs) tới (tx, ty, cỡ ts). up: tới nơi thì hiện bài thật trên dải; xuống: mờ đi. */
    private void fly(int i, float fx, float fy, float fs, float tx, float ty, float ts, long delay, boolean up) {
        View g = chip(i);
        g.setClickable(false);
        LayoutParams lp = new LayoutParams(chipW(), chipH());
        lp.leftMargin = Math.round(tx);
        lp.topMargin = Math.round(ty);
        addView(g, lp);
        ghosts.add(g);
        g.setPivotX(0);
        g.setPivotY(0);
        final float dx = fx - tx, dy = fy - ty;
        g.setTranslationX(dx);
        g.setTranslationY(dy);
        g.setScaleX(fs);
        g.setScaleY(fs);
        g.setLayerType(LAYER_TYPE_HARDWARE, null);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(FLY_MS);
        a.setStartDelay(delay);
        a.addUpdateListener(an -> {
            float t = an.getAnimatedFraction(), e = EASE.getInterpolation(t);
            float ey = up ? RISE.getInterpolation(t) : e * e * (3 - 2 * e); // lên: vọt lên trước rồi lướt ngang
            g.setTranslationX(dx * (1 - e));
            g.setTranslationY(dy * (1 - ey));
            float s = fs + (ts - fs) * e;
            g.setScaleX(s);
            g.setScaleY(s);
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) {
                if (up) {
                    if (i < chips.size()) chips.get(i).setAlpha(1f);
                    g.setLayerType(LAYER_TYPE_NONE, null);
                    removeGhost(g);
                } else {
                    g.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> removeGhost(g)).start();
                }
            }
        });
        g.setTag(a);
        a.start();
    }

    private void removeGhost(View g) {
        ghosts.remove(g);
        removeView(g);
    }

    private void clearGhosts() {
        for (View g : new ArrayList<>(ghosts)) {
            Object a = g.getTag();
            if (a instanceof ValueAnimator) ((ValueAnimator) a).cancel();
            g.animate().cancel();
            removeView(g);
        }
        ghosts.clear();
    }

    /** Nút tròn mũi tên xuống: đưa danh sách về cột "Tiếp theo". */
    private final class BackButton extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        BackButton(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            boolean light = theme != null && theme.light;
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(light ? 0xE6FFFFFF : 0x24FFFFFF);
            c.drawCircle(w / 2, h / 2, r - 1, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, px(1)));
            p.setColor(light ? 0x1F000000 : 0x2EFFFFFF);
            c.drawCircle(w / 2, h / 2, r - 1, p);
            p.setColor(theme != null ? theme.label : 0xFFFFFFFF);
            p.setStrokeWidth(px(3.5f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = r * 0.36f, cx = w / 2, cy = h / 2 + s * 0.25f;
            path.reset();
            path.moveTo(cx - s, cy - s * 0.5f);
            path.lineTo(cx, cy + s * 0.5f);
            path.lineTo(cx + s, cy - s * 0.5f);
            c.drawPath(path, p);
        }
    }
}
