// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

/**
 * Màn "Thông số xe" (2026-11-28, chủ xe duyệt 5 ảnh mẫu car-ui-designs/theo-doi-may): vòng tua máy, nhiên liệu, điện áp ắc quy theo
 * Chuyến / Ngày / Tuần / Tháng / Năm. Số liệu do CarStats ghi. Mỗi biểu đồ một đại lượng, một trục (không trục kép); dải tua là
 * một sắc xanh đậm → nhạt; vạch vàng "yếu dưới 12,2 V" luôn kèm chữ. Mở từ Cài đặt → Thông số xe.
 */
public final class StatsActivity extends Activity {
    private StatsView view;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        view = new StatsView(this);
        setContentView(view);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
        view.reload();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.fullScreen(this);
    }

    private static final class StatsView extends View {
        private static final int CARD = 0xEB131A24, INK = 0xFFF0EFEC, INK2 = 0xFFC3C2B7, MUTED = 0xFF8F96A3, GRID = 0xFF232C3A, AXIS = 0xFF3A4556,
                BLUE = 0xFF3987E5, ORANGE = 0xFFD95926, AQUA = 0xFF199E70, WARN = 0xFFFAB219;
        private static final int[] BANDS = {0xFF184F95, 0xFF256ABF, 0xFF5598E7, 0xFFB7D3F6};
        private static final String[] BAND_NAMES = {"Không tải < 1 000", "1 000 – 2 000", "2 000 – 3 000", "Trên 3 000"};
        private static final String[] TABS = {"Chuyến", "Ngày", "Tuần", "Tháng", "Năm"};
        private static final float WEAK_V = 12.2f;
        private static final int TRIP = 0, DAY = 1, WEEK = 2, MONTH = 3, YEAR = 4;
        private static final int HIT_BACK = 1, HIT_TAB = 10, HIT_PREV = 20, HIT_NEXT = 21;

        private final Activity act;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();
        private Theme theme;
        private float scale = 1, dw = HomeView.DW;
        private int mode = DAY, pressed;
        private Calendar anchor = Calendar.getInstance();
        // dữ liệu của kỳ đang xem
        private CarStats.Agg[] cols = new CarStats.Agg[0];
        private String[] xl = new String[0];
        private CarStats.Agg total = new CarStats.Agg();
        private String title = "", sub = "";
        private String[] trips = new String[0];
        private int tripIdx;
        private CarStats.Trip trip;

        StatsView(Activity a) {
            super(a);
            act = a;
            theme = Theme.current(a);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            scale = h / HomeView.DH;
            dw = w / scale;
        }

        // ---------- Nạp số liệu ----------
        void reload() {
            Context c = getContext();
            CarStats.flushNow();
            trips = CarStats.trips(c);
            if (tripIdx >= trips.length || trip == null) tripIdx = trips.length - 1;
            load();
        }

        private static int ymd(Calendar c) { return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); }

        private void load() {
            Context c = getContext();
            total = new CarStats.Agg();
            if (mode == TRIP) {
                trip = tripIdx >= 0 && tripIdx < trips.length ? CarStats.readTrip(c, trips[tripIdx]) : null;
                if (trip == null || trip.n == 0) { title = "Chưa có chuyến nào"; sub = "nổ máy chạy là tự ghi"; trip = null; invalidate(); return; }
                Calendar s = Calendar.getInstance();
                s.setTimeInMillis(trip.start);
                Calendar e = (Calendar) s.clone();
                e.add(Calendar.SECOND, trip.duration());
                title = "Chuyến " + (tripIdx + 1) + " · " + dow(s) + " " + s.get(Calendar.DAY_OF_MONTH) + "/" + (s.get(Calendar.MONTH) + 1);
                sub = hm(s) + " – " + hm(e);
                invalidate();
                return;
            }
            Calendar a = (Calendar) anchor.clone();
            ArrayList<Integer> keys = new ArrayList<>();
            ArrayList<CarStats.Agg> rows = new ArrayList<>();
            int n;
            if (mode == DAY) {
                n = 24;
                CarStats.readMonth(c, a.get(Calendar.YEAR), a.get(Calendar.MONTH) + 1, keys, rows);
                cols = blank(n); xl = new String[n];
                for (int h = 0; h < 24; h += 3) xl[h] = h + "h";
                int d = ymd(a);
                for (int i = 0; i < keys.size(); i++) if (keys.get(i) / 100 == d) cols[keys.get(i) % 100].add(rows.get(i));
                title = dowLong(a) + " " + a.get(Calendar.DAY_OF_MONTH) + "/" + (a.get(Calendar.MONTH) + 1) + "/" + a.get(Calendar.YEAR);
            } else if (mode == WEEK) {
                n = 7;
                int back = (a.get(Calendar.DAY_OF_WEEK) + 5) % 7; // về thứ Hai
                a.add(Calendar.DAY_OF_YEAR, -back);
                Calendar end = (Calendar) a.clone();
                end.add(Calendar.DAY_OF_YEAR, 6);
                CarStats.readMonth(c, a.get(Calendar.YEAR), a.get(Calendar.MONTH) + 1, keys, rows);
                if (end.get(Calendar.MONTH) != a.get(Calendar.MONTH)) CarStats.readMonth(c, end.get(Calendar.YEAR), end.get(Calendar.MONTH) + 1, keys, rows);
                cols = blank(n); xl = new String[]{"T2", "T3", "T4", "T5", "T6", "T7", "CN"};
                Calendar d = (Calendar) a.clone();
                for (int k = 0; k < 7; k++) {
                    int v = ymd(d);
                    for (int i = 0; i < keys.size(); i++) if (keys.get(i) / 100 == v) cols[k].add(rows.get(i));
                    d.add(Calendar.DAY_OF_YEAR, 1);
                }
                title = "Tuần " + a.get(Calendar.DAY_OF_MONTH) + (end.get(Calendar.MONTH) != a.get(Calendar.MONTH) ? "/" + (a.get(Calendar.MONTH) + 1) : "") + " – " + end.get(Calendar.DAY_OF_MONTH) + "/" + (end.get(Calendar.MONTH) + 1) + "/" + end.get(Calendar.YEAR);
            } else if (mode == MONTH) {
                n = a.getActualMaximum(Calendar.DAY_OF_MONTH);
                CarStats.readMonth(c, a.get(Calendar.YEAR), a.get(Calendar.MONTH) + 1, keys, rows);
                cols = blank(n); xl = new String[n];
                for (int d = 1; d <= n; d++) if (d == 1 || d % 5 == 0) xl[d - 1] = String.valueOf(d);
                for (int i = 0; i < keys.size(); i++) { int d = keys.get(i) / 100 % 100; if (d >= 1 && d <= n) cols[d - 1].add(rows.get(i)); }
                title = "Tháng " + (a.get(Calendar.MONTH) + 1) + "/" + a.get(Calendar.YEAR);
            } else {
                n = 12;
                cols = blank(n); xl = new String[n];
                for (int m = 1; m <= 12; m++) {
                    xl[m - 1] = "T" + m;
                    keys.clear(); rows.clear();
                    CarStats.readMonth(c, a.get(Calendar.YEAR), m, keys, rows);
                    for (CarStats.Agg g : rows) cols[m - 1].add(g);
                }
                title = "Năm " + a.get(Calendar.YEAR);
            }
            for (CarStats.Agg g : cols) total.add(g);
            sub = total.trips > 0 ? total.trips + " chuyến" : "chưa có số liệu";
            invalidate();
        }

        private static CarStats.Agg[] blank(int n) { CarStats.Agg[] a = new CarStats.Agg[n]; for (int i = 0; i < n; i++) a[i] = new CarStats.Agg(); return a; }
        private static String hm(Calendar c) { return c.get(Calendar.HOUR_OF_DAY) + ":" + String.format(Locale.US, "%02d", c.get(Calendar.MINUTE)); }
        private static String dow(Calendar c) { int d = c.get(Calendar.DAY_OF_WEEK); return d == Calendar.SUNDAY ? "CN" : "T" + d; }
        private static String dowLong(Calendar c) {
            String[] n = {"Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"};
            return n[c.get(Calendar.DAY_OF_WEEK) - 1];
        }

        private void step(int dir) {
            if (mode == TRIP) { int i = tripIdx + dir; if (i < 0 || i >= trips.length) return; tripIdx = i; load(); return; }
            Calendar a = (Calendar) anchor.clone();
            a.add(mode == DAY ? Calendar.DAY_OF_YEAR : mode == WEEK ? Calendar.WEEK_OF_YEAR : mode == MONTH ? Calendar.MONTH : Calendar.YEAR, dir);
            if (dir > 0 && a.after(Calendar.getInstance())) return; // không xem tương lai
            anchor = a;
            load();
        }

        // ---------- Chữ số kiểu Việt ----------
        private static String num(double v, int dec) {
            String s = String.format(Locale.US, "%,." + dec + "f", v);
            return s.replace(',', ' ').replace('.', ',');
        }

        private static String[] dur(long sec) {
            long m = Math.round(sec / 60.0);
            if (m < 60) return new String[]{String.valueOf(m), "phút"};
            if (m < 100 * 60) return new String[]{(m / 60) + " g " + String.format(Locale.US, "%02d", m % 60), "phút"};
            return new String[]{num(m / 60.0, 0), "giờ"};
        }

        // ---------- Vẽ ----------
        private final int[] hid = new int[16];
        private final float[] hx0 = new float[16], hy0 = new float[16], hx1 = new float[16], hy1 = new float[16];
        private int hits;

        private void zone(int id, float x0, float y0, float x1, float y1) { hid[hits] = id; hx0[hits] = x0; hy0[hits] = y0; hx1[hits] = x1; hy1[hits] = y1; hits++; }

        private void label(Canvas c, String s, float x, float y, float size, int color, boolean bold, Paint.Align al, float maxW) {
            text.setTypeface(bold ? Theme.medium() : Theme.regular());
            text.setTextSize(size);
            text.setColor(color);
            text.setTextAlign(al);
            CharSequence o = maxW > 0 ? TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END) : s;
            c.drawText(o, 0, o.length(), x, y, text);
        }

        private void fill(Canvas c, float x, float y, float w, float h, float rad, int color) {
            r.set(x, y, x + w, y + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawRoundRect(r, rad, rad, paint);
        }

        @Override protected void onDraw(Canvas c) {
            hits = 0;
            c.save();
            c.scale(scale, scale);
            theme.drawBackdrop(c, dw);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.light ? 0x8C0A1018 : 0x66000000); // nền dịu để thẻ biểu đồ (luôn tối) nổi lên
            c.drawRect(0, 0, dw, HomeView.DH, paint);

            // hàng 1: quay lại, tiêu đề, 5 thẻ kỳ
            fill(c, 36, 30, 150, 48, 24, pressed == HIT_BACK ? 0x40FFFFFF : 0x24FFFFFF);
            label(c, "‹  Quay lại", 111, 62, 22, INK, false, Paint.Align.CENTER, 0);
            zone(HIT_BACK, 30, 22, 196, 88);
            label(c, "Thông số xe", 212, 68, 36, INK, true, Paint.Align.LEFT, 0);
            float sx = 470, sw = 132;
            fill(c, sx, 30, sw * 5, 50, 15, 0x24FFFFFF);
            for (int i = 0; i < 5; i++) {
                if (i == mode) fill(c, sx + i * sw + 4, 34, sw - 8, 42, 11, theme.accent);
                label(c, TABS[i], sx + i * sw + sw / 2, 63, 22, i == mode ? 0xFF0B1A16 : INK, true, Paint.Align.CENTER, 0);
                zone(HIT_TAB + i, sx + i * sw, 24, sx + (i + 1) * sw, 86);
            }
            // hàng 2: chọn kỳ + 6 ô số
            fill(c, 36, 100, 330, 84, 18, CARD);
            fill(c, 48, 122, 40, 40, 20, pressed == HIT_PREV ? 0x40FFFFFF : 0x1FFFFFFF);
            fill(c, 314, 122, 40, 40, 20, pressed == HIT_NEXT ? 0x40FFFFFF : 0x1FFFFFFF);
            label(c, "‹", 68, 151, 26, INK, false, Paint.Align.CENTER, 0);
            label(c, "›", 334, 151, 26, INK, false, Paint.Align.CENTER, 0);
            zone(HIT_PREV, 36, 100, 110, 184);
            zone(HIT_NEXT, 292, 100, 366, 184);
            label(c, title, 201, 136, 20, INK, true, Paint.Align.CENTER, 210);
            label(c, sub, 201, 162, 15, MUTED, false, Paint.Align.CENTER, 210);

            float cy = 200, ch = 496, tw = dw - 72, w1 = tw * 0.422f, w2 = (tw - w1 - 28) / 2;
            float x1 = 36, x2 = x1 + w1 + 14, x3 = x2 + w2 + 14;
            if (mode == TRIP) drawTrip(c, cy, ch, x1, w1, x2, w2, x3);
            else drawPeriod(c, cy, ch, x1, w1, x2, w2, x3);
            c.restore();
        }

        private void kpis(Canvas c, String[][] k) {
            float x0 = 378, gap = 12, kw = (dw - 36 - x0 - 5 * gap) / 6;
            for (int i = 0; i < 6; i++) {
                float x = x0 + i * (kw + gap);
                fill(c, x, 100, kw, 84, 18, CARD);
                label(c, k[i][0], x + 18, 127, 14, MUTED, true, Paint.Align.LEFT, kw - 30);
                label(c, k[i][1], x + 18, 166, 32, INK, true, Paint.Align.LEFT, 0);
                text.setTypeface(Theme.medium()); text.setTextSize(32);
                float vw = text.measureText(k[i][1]);
                label(c, k[i][2], x + 18 + vw + 6, 166, 16, INK2, false, Paint.Align.LEFT, 0);
                text.setTypeface(Theme.regular()); text.setTextSize(16);
                float used = 18 + vw + 6 + text.measureText(k[i][2]) + 10;
                if (k[i].length > 3 && k[i][3] != null && kw - used - 16 > 60) label(c, k[i][3], x + kw - 16, 166, 14, INK2, false, Paint.Align.RIGHT, kw - used - 16);
            }
        }

        private void card(Canvas c, float x, float y, float w, float h, String t, String s) {
            fill(c, x, y, w, h, 22, CARD);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor(0x1AFFFFFF);
            r.set(x + .5f, y + .5f, x + w - .5f, y + h - .5f);
            c.drawRoundRect(r, 22, 22, paint);
            paint.setStyle(Paint.Style.FILL);
            label(c, t, x + 24, y + 38, 23, INK, true, Paint.Align.LEFT, w - 48);
            label(c, s, x + 24, y + 62, 15, MUTED, false, Paint.Align.LEFT, w - 48);
        }

        private void empty(Canvas c, float x, float y, float w, float h, String a, String b) {
            label(c, a, x + w / 2, y + h / 2 + 10, 21, INK2, false, Paint.Align.CENTER, w - 40);
            if (b != null) label(c, b, x + w / 2, y + h / 2 + 40, 16, MUTED, false, Paint.Align.CENTER, w - 40);
        }

        // --- vùng vẽ ---
        private float px, py, pw, ph, vmin, vmax;

        private void plot(Canvas c, float x, float y, float w, float h, float min, float max, int ticks, int dec) {
            px = x; py = y; pw = w; ph = h; vmin = min; vmax = max;
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i <= ticks; i++) {
                float v = min + (max - min) * i / ticks, yy = Y(v);
                paint.setColor(i == 0 ? AXIS : GRID);
                c.drawRect(x, yy - .5f, x + w, yy + .5f, paint);
                label(c, num(v, dec), x - 10, yy + 5, 14, MUTED, false, Paint.Align.RIGHT, 0);
            }
        }

        private float Y(float v) { return py + ph - (v - vmin) / (vmax - vmin) * ph; }

        private void xlabels(Canvas c, String[] l) {
            float slot = pw / l.length;
            for (int i = 0; i < l.length; i++) if (l[i] != null) label(c, l[i], px + (i + .5f) * slot, py + ph + 22, 14, MUTED, false, Paint.Align.CENTER, 0);
        }

        /** Mốc tròn cho trục: {đỉnh trục, số vạch}. */
        private static float[] nice(float max) {
            if (max <= 0) return new float[]{4, 4};
            double p = Math.pow(10, Math.floor(Math.log10(max)));
            for (double m : new double[]{1, 1.2, 1.5, 2, 3, 4, 5, 6, 8, 10}) if (m * p >= max) return new float[]{(float) (m * p), m == 1.5 || m == 3 || m == 6 ? 3 : m == 5 || m == 10 || m == 1 ? 5 : 4};
            return new float[]{(float) (10 * p), 5};
        }

        private float barW(int n) { float slot = pw / n; return Math.max(4, Math.min(46, slot - (n > 20 ? 2 : 8))); }

        /** Cột bo 4px ở đỉnh, đáy vuông nằm trên trục. */
        private void bar(Canvas c, float x, float yTop, float w, float yBot, int color, boolean round) {
            if (yBot - yTop < 0.5f) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            float rr = round ? Math.min(4, Math.min(w / 2, yBot - yTop)) : 0;
            if (rr > 0) { r.set(x, yTop, x + w, yTop + rr * 2); c.drawRoundRect(r, rr, rr, paint); }
            c.drawRect(x, yTop + rr, x + w, yBot, paint);
        }

        private void legendBands(Canvas c, float x, float y, float maxX) {
            text.setTypeface(Theme.regular()); text.setTextSize(14);
            for (int k = 0; k < 4; k++) {
                float w = 20 + text.measureText(BAND_NAMES[k]) + 20;
                if (x + w > maxX) break;
                fill(c, x, y - 11, 14, 14, 3, BANDS[k]);
                label(c, BAND_NAMES[k], x + 20, y + 1, 14, INK2, false, Paint.Align.LEFT, 0);
                x += w;
            }
        }

        private void refLine(Canvas c, float v, String s, int color, boolean right) {
            float yy = Y(v);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            for (float x = px; x < px + pw; x += 10) c.drawRect(x, yy - .75f, Math.min(x + 5, px + pw), yy + .75f, paint);
            if (s != null) label(c, s, right ? px + pw - 4 : px + 6, yy - 7, 14, INK2, false, right ? Paint.Align.RIGHT : Paint.Align.LEFT, 0);
        }

        // ---------- Kỳ dài: ngày / tuần / tháng / năm ----------
        private void drawPeriod(Canvas c, float cy, float ch, float x1, float w1, float x2, float w2, float x3) {
            CarStats.Agg t = total;
            String[] d = dur(t.seconds());
            boolean hasV = !Float.isNaN(t.vRest) || !Float.isNaN(t.vMin);
            kpis(c, new String[][]{
                    {"THỜI GIAN CHẠY", d[0], d[1]}, {"QUÃNG ĐƯỜNG", num(t.km, t.km < 100 ? 1 : 0), "km"},
                    {"TUA TRUNG BÌNH", t.rpmN > 0 ? num(t.rpmAvg(), 0) : "—", "v/ph"}, {"TUA CAO NHẤT", t.rpmMax > 0 ? num(t.rpmMax, 0) : "—", "v/ph"},
                    {"XĂNG ĐÃ DÙNG", num(t.lit, t.lit < 100 ? 1 : 0), "lít", t.km > 5 && t.lit > 0 ? num(t.lit / t.km * 100, 1) + " l/100 km" : null},
                    {"ẮC QUY LÚC NGHỈ", Float.isNaN(t.vRest) ? "—" : num(t.vRest, 1), "V", Float.isNaN(t.vRest) ? null : "thấp nhất"}});
            boolean year = mode == YEAR;
            String per = mode == DAY ? "giờ trong ngày" : mode == YEAR ? "tháng" : "ngày";
            float pyy = cy + 116, phh = ch - 116 - 46;
            int n = cols.length;

            // 1. vòng tua: cột chồng theo dải
            card(c, x1, cy, w1, ch, "Vòng tua máy", (year ? "số giờ" : "số phút") + " máy chạy ở từng dải tua, theo " + per);
            if (t.seconds() == 0) empty(c, x1, cy, w1, ch, "Chưa có số liệu cho kỳ này", "Nổ máy chạy xe là Car Home tự ghi");
            else {
                legendBands(c, x1 + 24, cy + 92, x1 + w1 - 10);
                float div = year ? 3600f : 60f, max = 0;
                for (CarStats.Agg a : cols) max = Math.max(max, a.seconds() / div);
                float[] nt = nice(max);
                plot(c, x1 + 70, pyy, w1 - 96, phh, 0, nt[0], (int) nt[1], nt[0] < 5 ? 1 : 0);
                float slot = pw / n, bw = barW(n);
                for (int i = 0; i < n; i++) {
                    float x = px + i * slot + (slot - bw) / 2, base = 0;
                    int last = -1;
                    for (int k = 0; k < 4; k++) if (cols[i].band[k] > 0) last = k;
                    for (int k = 0; k <= last; k++) {
                        float v = cols[i].band[k] / div;
                        if (v <= 0) continue;
                        float y0 = Y(base), y1 = Y(base + v);
                        bar(c, x, y1, bw, y0 - (base > 0 ? 2 : 0), BANDS[k], k == last); // hở 2px giữa các đoạn
                        base += v;
                    }
                }
                xlabels(c, xl);
            }

            // 2. nhiên liệu
            card(c, x2, cy, w2, ch, "Nhiên liệu tiêu thụ", "lít theo " + per + " (tính từ mức xăng trong bình)");
            if (t.lit <= 0) empty(c, x2, cy, w2, ch, t.seconds() == 0 ? "Chưa có số liệu cho kỳ này" : "Mức xăng chưa tụt đủ 1 %", null);
            else {
                float max = 0; int best = 0;
                for (int i = 0; i < n; i++) if (cols[i].lit > max) { max = (float) cols[i].lit; best = i; }
                float[] nt = nice(max * 1.12f);
                plot(c, x2 + 60, pyy, w2 - 86, phh, 0, nt[0], (int) nt[1], nt[0] < 5 ? 1 : 0);
                float slot = pw / n, bw = barW(n);
                for (int i = 0; i < n; i++) {
                    if (cols[i].lit <= 0) continue;
                    float x = px + i * slot + (slot - bw) / 2, y = Y((float) cols[i].lit);
                    bar(c, x, y, bw, py + ph, ORANGE, true);
                    if (i == best) label(c, num(cols[i].lit, max < 20 ? 1 : 0), x + bw / 2, y - 8, 14, INK, true, Paint.Align.CENTER, 0);
                }
                xlabels(c, xl);
            }

            // 3. điện áp: cột nổi thấp nhất–cao nhất + chấm lúc nghỉ
            card(c, x3, cy, w2, ch, "Điện áp ắc quy", "vôn theo " + per);
            if (!hasV) empty(c, x3, cy, w2, ch, t.seconds() == 0 ? "Chưa có số liệu cho kỳ này" : "Xe chưa cho đọc điện áp", voltStateText());
            else {
                float lx = x3 + 24, ly = cy + 92;
                fill(c, lx, ly - 12, 10, 16, 4, 0x8C199E70);
                label(c, "Thấp nhất – cao nhất", lx + 18, ly + 1, 14, INK2, false, Paint.Align.LEFT, 0);
                paint.setColor(INK); c.drawCircle(lx + 184, ly - 4, 4.5f, paint);
                label(c, "Lúc nghỉ, trước khi nổ máy", lx + 196, ly + 1, 14, INK2, false, Paint.Align.LEFT, x3 + w2 - lx - 206);
                plot(c, x3 + 60, pyy, w2 - 86, phh, 11, 15, 4, 0);
                float slot = pw / n, bw = Math.max(4, Math.min(22, slot - (n > 20 ? 3 : 14)));
                for (int i = 0; i < n; i++) {
                    CarStats.Agg a = cols[i];
                    float x = px + i * slot + (slot - bw) / 2;
                    float lo = Float.isNaN(a.vMin) ? a.vRest : Float.isNaN(a.vRest) ? a.vMin : Math.min(a.vMin, a.vRest), hi = a.vMax;
                    if (!Float.isNaN(lo) && !Float.isNaN(hi)) fill(c, x, Y(clampV(hi)), bw, Math.max(3, Y(clampV(lo)) - Y(clampV(hi))), Math.min(4, bw / 2), 0x8C199E70);
                    if (!Float.isNaN(a.vRest)) {
                        float yy = Y(clampV(a.vRest));
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(0xFF131A24); c.drawCircle(x + bw / 2, yy, n <= 12 ? 6.5f : 5.5f, paint); // viền nền 2px
                        paint.setColor(INK); c.drawCircle(x + bw / 2, yy, n <= 12 ? 4.5f : 3.5f, paint);
                    }
                }
                refLine(c, WEAK_V, null, WARN, false);
                label(c, "⚠ Yếu dưới 12,2 V", px + 6, Y(WEAK_V) + 20, 14, INK2, false, Paint.Align.LEFT, 0); // chữ nằm DƯỚI vạch: phía trên là chấm lúc nghỉ
                xlabels(c, xl);
                if (!Float.isNaN(t.vRest) && t.vRest < WEAK_V)
                    label(c, "⚠ Có lúc nghỉ dưới 12,2 V: nên kiểm tra ắc quy", px + pw, Y(WEAK_V) + 20, 14, INK, true, Paint.Align.RIGHT, pw - 150);
            }
        }

        private static float clampV(float v) { return Math.max(11, Math.min(15, v)); }

        private static String voltStateText() {
            int s = CarStats.voltState;
            String[] n = {"bình thường", "thấp", "cao", "rất thấp", "rất cao"};
            return s >= 0 && s < n.length ? "Máy giải trí báo nguồn: " + n[s] : "Cần kiểm tra nguồn đọc trên xe";
        }

        // ---------- Một chuyến ----------
        private void drawTrip(Canvas c, float cy, float ch, float x1, float w1, float x2, float w2, float x3) {
            CarStats.Trip t = trip;
            if (t == null) {
                kpis(c, new String[][]{{"THỜI GIAN CHẠY", "—", ""}, {"QUÃNG ĐƯỜNG", "—", "km"}, {"TUA TRUNG BÌNH", "—", "v/ph"}, {"TUA CAO NHẤT", "—", "v/ph"},
                        {"XĂNG ĐÃ DÙNG", "—", "lít"}, {"ẮC QUY", "—", "V"}});
                card(c, x1, cy, w1, ch, "Vòng tua máy", "vòng/phút theo thời gian trong chuyến");
                empty(c, x1, cy, w1, ch, "Chưa có chuyến nào", "Nổ máy chạy xe là Car Home tự ghi");
                card(c, x2, cy, w2, ch, "Nhiên liệu tiêu thụ", "lít cộng dồn trong chuyến");
                card(c, x3, cy, w2, ch, "Điện áp ắc quy", "vôn theo thời gian trong chuyến");
                return;
            }
            int n = t.n, dur = Math.max(1, t.duration()), maxI = 0;
            long sum = 0;
            long[] band = new long[4];
            float vLo = Float.NaN, vHi = Float.NaN, vLast = Float.NaN;
            for (int i = 0; i < n; i++) {
                sum += t.rpm[i];
                if (t.rpmMax[i] > t.rpmMax[maxI]) maxI = i;
                band[t.rpm[i] < 1000 ? 0 : t.rpm[i] < 2000 ? 1 : t.rpm[i] < 3000 ? 2 : 3]++;
                if (!Float.isNaN(t.volt[i])) { vLo = Float.isNaN(vLo) ? t.volt[i] : Math.min(vLo, t.volt[i]); vHi = Float.isNaN(vHi) ? t.volt[i] : Math.max(vHi, t.volt[i]); vLast = t.volt[i]; }
            }
            double km = t.km();
            float lit = t.lit[n - 1];
            String[] d = dur(dur);
            kpis(c, new String[][]{
                    {"THỜI GIAN CHẠY", d[0], d[1]}, {"QUÃNG ĐƯỜNG", num(km, 1), "km"}, {"TUA TRUNG BÌNH", num(sum / n, 0), "v/ph"},
                    {"TUA CAO NHẤT", num(t.rpmMax[maxI], 0), "v/ph"},
                    {"XĂNG ĐÃ DÙNG", num(lit, 1), "lít", km > 5 && lit > 0 ? num(lit / km * 100, 1) + " l/100 km" : null},
                    {"ẮC QUY", Float.isNaN(vLast) ? "—" : num(vLast, 1), "V", Float.isNaN(t.rest) ? null : "nghỉ " + num(t.rest, 1) + " V"}});
            String[] tl = new String[5];
            Calendar s = Calendar.getInstance();
            float[] tf = new float[5];
            for (int i = 0; i < 5; i++) { tf[i] = i / 4f; s.setTimeInMillis(t.start + (long) (dur * 1000L * tf[i])); tl[i] = hm(s); }

            // 1. vòng tua theo thời gian + thanh tỉ lệ dải tua
            card(c, x1, cy, w1, ch, "Vòng tua máy", "vòng/phút theo thời gian trong chuyến");
            float top = Math.max(4000, (float) Math.ceil(t.rpmMax[maxI] / 1000.0) * 1000);
            plot(c, x1 + 70, cy + 90, w1 - 96, ch - 90 - 158, 0, top, (int) (top / 1000), 0);
            line(c, t, dur, 0, BLUE, true);
            float mx = px + pw * t.sec[maxI] / dur, my = Y(t.rpm[maxI]);
            paint.setColor(0xFF131A24); c.drawCircle(mx, my, 7, paint);
            paint.setColor(BLUE); c.drawCircle(mx, my, 5, paint);
            label(c, "Cao nhất " + num(t.rpmMax[maxI], 0), Math.max(px + 60, Math.min(px + pw - 60, mx)), my - 12, 14, INK, true, Paint.Align.CENTER, 0);
            for (int i = 0; i < 5; i++) label(c, tl[i], px + pw * tf[i], py + ph + 22, 14, MUTED, false, Paint.Align.CENTER, 0);
            float bx = px, by = cy + ch - 50;
            for (int k = 0; k < 4; k++) {
                float ww = pw * band[k] / n;
                if (ww < 1) continue;
                fill(c, bx, by, Math.max(2, ww - 2), 16, 4, BANDS[k]);
                if (ww > pw * 0.08f) label(c, Math.round(band[k] * 100f / n) + " %", bx + ww / 2, by - 6, 13, INK2, false, Paint.Align.CENTER, 0);
                bx += ww;
            }
            legendBands(c, px, by + 36, x1 + w1 - 10);

            // 2. xăng cộng dồn
            card(c, x2, cy, w2, ch, "Nhiên liệu tiêu thụ", "lít cộng dồn trong chuyến (theo mức xăng trong bình)");
            if (lit <= 0) empty(c, x2, cy, w2, ch, "Chuyến ngắn: mức xăng chưa tụt đủ 1 %", "Xe chỉ báo mức xăng theo từng 1 % (khoảng 0,5 lít)");
            else {
                float[] nt = nice(lit * 1.15f);
                plot(c, x2 + 60, cy + 90, w2 - 86, ch - 90 - 46, 0, nt[0], (int) nt[1], 1);
                line(c, t, dur, 1, ORANGE, true);
                label(c, num(lit, 1) + " lít", px + pw - 4, Y(lit) - 10, 14, INK, true, Paint.Align.RIGHT, 0);
                for (int i = 0; i < 5; i++) label(c, tl[i], px + pw * tf[i], py + ph + 22, 14, MUTED, false, Paint.Align.CENTER, 0);
            }

            // 3. điện áp
            card(c, x3, cy, w2, ch, "Điện áp ắc quy", "vôn theo thời gian trong chuyến");
            if (Float.isNaN(vLo)) empty(c, x3, cy, w2, ch, "Xe chưa cho đọc điện áp", voltStateText());
            else {
                plot(c, x3 + 60, cy + 90, w2 - 86, ch - 90 - 46, 10, 15, 5, 0);
                line(c, t, dur, 2, AQUA, false);
                refLine(c, WEAK_V, "⚠ Yếu dưới 12,2 V", WARN, true);
                label(c, "Thấp nhất " + num(vLo, 1) + " V · cao nhất " + num(vHi, 1) + " V", px + pw / 2, py + 18, 14, INK, true, Paint.Align.CENTER, pw);
                for (int i = 0; i < 5; i++) label(c, tl[i], px + pw * tf[i], py + ph + 22, 14, MUTED, false, Paint.Align.CENTER, 0);
            }
        }

        /** Đường 2px theo thời gian của chuyến: what 0 = tua, 1 = lít cộng dồn, 2 = vôn. */
        private void line(Canvas c, CarStats.Trip t, int dur, int what, int color, boolean area) {
            path.rewind();
            boolean started = false;
            float lastX = px, firstX = px;
            for (int i = 0; i < t.n; i++) {
                float v = what == 0 ? t.rpm[i] : what == 1 ? t.lit[i] : t.volt[i];
                if (Float.isNaN(v)) continue;
                float x = px + pw * t.sec[i] / dur, y = Y(Math.max(vmin, Math.min(vmax, v)));
                if (!started) { path.moveTo(x, y); firstX = x; started = true; } else path.lineTo(x, y);
                lastX = x;
            }
            if (!started) return;
            if (area) {
                Path a = new Path(path);
                a.lineTo(lastX, py + ph); a.lineTo(firstX, py + ph); a.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((color & 0xFFFFFF) | 0x24000000);
                c.drawPath(a, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        // ---------- Chạm ----------
        private int hit(float x, float y) {
            for (int i = hits - 1; i >= 0; i--) if (x >= hx0[i] && x <= hx1[i] && y >= hy0[i] && y <= hy1[i]) return hid[i];
            return 0;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX() / scale, y = e.getY() / scale;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: pressed = hit(x, y); invalidate(); return true;
                case MotionEvent.ACTION_MOVE: if (pressed != 0 && hit(x, y) != pressed) { pressed = 0; invalidate(); } return true;
                case MotionEvent.ACTION_UP: {
                    int p = pressed;
                    pressed = 0;
                    if (p == HIT_BACK) { act.finish(); act.overridePendingTransition(R.anim.carhome_enter, R.anim.carhome_app_exit); }
                    else if (p >= HIT_TAB && p < HIT_TAB + 5) { mode = p - HIT_TAB; if (mode == TRIP) tripIdx = trips.length - 1; load(); }
                    else if (p == HIT_PREV) step(-1);
                    else if (p == HIT_NEXT) step(1);
                    invalidate();
                    return true;
                }
                default: pressed = 0; invalidate(); return true;
            }
        }
    }
}
