// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Lưới tất cả ứng dụng, mở bằng nút "Ứng dụng" ở màn hình chính (hoặc giữ lâu một ô).
 *
 * Danh sách đọc lại từ hệ thống mỗi lần mở nên app mới cài tự xuất hiện. Ô đầu là Wi-Fi (hãng đã bỏ mục này
 * khỏi app Cài đặt của xe), ô cuối là cài đặt Trợ năng (bật cử chỉ vuốt). Icon app chỉ được nạp khi ô
 * hiện trên màn hình; ô dạng kính vẽ bằng Canvas như màn hình chính.
 * 2026-11-25 (chủ xe yêu cầu): chia 2 trang — "Car Home" (CarPlay, app vn.carhome.*, âm lượng app, máy chủ MinAI, rồi app
 * cài thêm như TikTok / Kiwi) và "Hệ thống xe" (Wi-Fi, Ngày & giờ, app của hãng có cờ SYSTEM, Trợ năng). Đổi trang bằng nút
 * trên cùng hoặc vuốt ngang; nhớ trang đang xem.
 */
public final class AppListActivity extends Activity {
    private static final class Item {
        String label;
        final int glyph;          // icon vẽ sẵn (Icons.*), -1 nếu dùng icon của app
        final ResolveInfo ri;     // app thật, null với ô Wi-Fi / Trợ năng
        final Intent[] intents;   // thử lần lượt, mở được cái đầu tiên là thôi
        Drawable icon;

        Item(String label, int glyph, ResolveInfo ri, Intent... intents) {
            this.label = label;
            this.glyph = glyph;
            this.ri = ri;
            this.intents = intents;
        }
    }

    private static final int COLS = 8;
    private static final float GAP = 20, CELL_H = 184, GRID_TOP = 104;

    private final List<Item> homeItems = new ArrayList<>(), sysItems = new ArrayList<>();
    private List<Item> items = homeItems;
    private static final int PAGE_HOME = 0, PAGE_SYS = 1;
    private static final String KEY_PAGE = "applist_page";
    private int page = PAGE_HOME;
    private Theme t;
    private float k;              // hệ số từ toạ độ thiết kế 1776x720 sang điểm ảnh thật
    private Shader cellSheen, cellRim;
    private int cellW;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        t = Theme.current(this);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        k = Math.min(dm.widthPixels / HomeView.DW, dm.heightPixels / HomeView.DH);

        sysItems.add(new Item("Wi-Fi", Icons.WIFI, null,
                new Intent().setComponent(new ComponentName("com.android.settings", "com.android.settings.wifi.WifiSettings")),
                new Intent(Settings.ACTION_WIFI_SETTINGS)));
        // Ngày & giờ gốc của Android (cài đặt hãng không có): xe để múi giờ Trung Quốc +8, chủ xe tự chọn GMT+7 ở đây.
        sysItems.add(new Item("Ngày & giờ", Icons.CLOCK, null,
                new Intent().setComponent(new ComponentName("com.android.settings", "com.android.settings.Settings$DateTimeSettingsActivity")),
                new Intent(Settings.ACTION_DATE_SETTINGS)));

        final PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(q, 0);
        final List<String> labels = new ArrayList<>();
        for (ResolveInfo ri : apps) labels.add(String.valueOf(ri.loadLabel(pm)));
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < apps.size(); i++) order.add(i);
        Collections.sort(order, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer c) { return labels.get(a).compareToIgnoreCase(labels.get(c)); }
        });
        // CarPlay (module rời, 2026-11-25): luôn có ô riêng; chạm → hiện khung CarPlay trong Car Home, chưa cài thì hỏi tải
        carplay = new Item(Modules.CARPLAY.label, Icons.CARPLAY, null);
        homeItems.add(carplay);
        List<Item> extra = new ArrayList<>(); // app cài thêm (không phải của Car Home, không phải của hãng)
        for (int i : order) {
            ResolveInfo ri = apps.get(i);
            String pkg = ri.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            if (Modules.CARPLAY.pkg.equals(pkg)) continue; // màn xem riêng của app CarPlay: dùng ô trên
            Item it = new Item(labels.get(i), -1, ri, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(pkg, ri.activityInfo.name));
            int f = ri.activityInfo.applicationInfo.flags;
            if ((f & (android.content.pm.ApplicationInfo.FLAG_SYSTEM | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) sysItems.add(it);
            else if (pkg.startsWith("vn.carhome.")) homeItems.add(it);
            else extra.add(it);
        }

        sysItems.add(new Item("Trợ năng", Icons.ACCESS, null, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        bridge = new Item(bridgeLabel(), Icons.MUSIC, null);
        homeItems.add(bridge);
        if (!BuildConfig.LITE) { // bản chia sẻ: không có MinAI
            server = new Item("Máy chủ MinAI", Icons.MINAI, null);
            homeItems.add(server);
        }
        homeItems.addAll(extra);
        page = getSharedPreferences("carhome", MODE_PRIVATE).getInt(KEY_PAGE, PAGE_HOME) == PAGE_SYS ? PAGE_SYS : PAGE_HOME;
        items = page == PAGE_SYS ? sysItems : homeItems;

        Root root = new Root(this);
        rootView = root;
        final GridView grid = new GridView(this);
        this.grid = grid;
        grid.setNumColumns(COLS);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(Math.round(GAP * k));
        grid.setVerticalSpacing(Math.round(GAP * k));
        grid.setSelector(new ColorDrawable(0));
        grid.setCacheColorHint(0);
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, Math.round(6 * k), 0, Math.round(28 * k));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                Cell cell = v instanceof Cell ? (Cell) v : new Cell(AppListActivity.this);
                Item it = items.get(i);
                if (it.icon == null && it.ri != null) it.icon = it.ri.loadIcon(pm); // nạp khi ô hiện ra
                cell.bind(it);
                return cell;
            }
        });
        final android.view.GestureDetector swipe = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vx) < 900 || Math.abs(vx) < Math.abs(vy) * 1.5f) return false;
                showPage(vx < 0 ? PAGE_SYS : PAGE_HOME); // vuốt sang trái: trang sau
                return true;
            }
        });
        grid.setOnTouchListener((v, e) -> { swipe.onTouchEvent(e); return false; });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) { open(items.get(i), v); }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.leftMargin = lp.rightMargin = Math.round(HomeView.MX * k);
        lp.topMargin = Math.round(GRID_TOP * k);
        root.addView(grid, lp);
        setContentView(root);
        expand = new LaunchExpand(this);
        addContentView(expand, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LaunchExpand expand;

    @Override protected void onResume() {
        super.onResume();
        if (expand != null) expand.reset();
        MainActivity.fullScreen(this);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.fullScreen(this);
    }

    // Ô bật/tắt cầu nối âm thanh (AudioBridge): để núm âm lượng xe chỉnh được tiếng app cài thêm như SmartTube.
    private Item bridge, server, carplay;
    private GridView grid;

    private String bridgeLabel() {
        return AudioBridge.isEnabled(this) ? "Âm lượng app: Bật" : "Âm lượng app: Tắt";
    }

    private void open(Item it, View from) {
        if (it == server) { serverDialog(); return; }
        if (it == carplay) { openCarPlay(); return; }
        if (it == bridge) {
            boolean on = !AudioBridge.isEnabled(this);
            getSharedPreferences("carhome", MODE_PRIVATE).edit().putBoolean(AudioBridge.KEY_ENABLED, on).apply();
            bridge.label = bridgeLabel();
            grid.invalidateViews();
            Toast.makeText(this, on ? "Núm âm lượng của xe sẽ chỉnh cả tiếng app cài thêm (SmartTube...)"
                    : "Đã tắt: núm âm lượng chỉ chỉnh nguồn của hãng", Toast.LENGTH_SHORT).show();
            return;
        }
        // Ô bung kín màn hình trước, bung xong mới mở app (LaunchExpand, 2026-11-23). Chọn trước cách mở được.
        for (Intent in : it.intents) {
            final Intent launch = new Intent(in).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (launch.resolveActivity(getPackageManager()) == null) continue;
            final String label = it.label;
            Runnable go = () -> {
                try {
                    startActivity(launch, android.app.ActivityOptions.makeCustomAnimation(this,
                            R.anim.carhome_launch_in, R.anim.carhome_hold).toBundle());
                    finish(); // mở lại lần sau sẽ đọc lại danh sách app
                } catch (RuntimeException e) {
                    expand.reset();
                    Toast.makeText(this, "Không mở được " + label, Toast.LENGTH_SHORT).show();
                }
            };
            if (from == null || expand.getWidth() == 0) { go.run(); return; }
            int[] loc = new int[2];
            from.getLocationOnScreen(loc);
            android.graphics.Rect rr = new android.graphics.Rect(loc[0], loc[1], loc[0] + from.getWidth(), loc[1] + from.getHeight());
            from.setPressed(false);
            expand.start(rr, 26 * k, t.base, it.glyph >= 0 ? null : it.icon, 88 * k, go);
            return;
        }
        Toast.makeText(this, "Không mở được " + it.label, Toast.LENGTH_SHORT).show();
    }

    /** Đổi trang (trượt nhẹ theo hướng đổi), nhớ lại cho lần mở sau. */
    private void showPage(int p) {
        if (p == page || grid == null) return;
        final int dir = p > page ? 1 : -1;
        page = p;
        getSharedPreferences("carhome", MODE_PRIVATE).edit().putInt(KEY_PAGE, p).apply();
        grid.animate().cancel();
        grid.animate().translationX(-dir * 60 * k).alpha(0f).setDuration(110).withEndAction(() -> {
            items = page == PAGE_SYS ? sysItems : homeItems;
            ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
            grid.setSelection(0);
            grid.setTranslationX(dir * 60 * k);
            grid.animate().translationX(0).alpha(1f).setDuration(170).withEndAction(null).start();
        }).start();
        if (rootView != null) rootView.invalidate();
    }

    private Root rootView;

    private void openCarPlay() {
        if (!Modules.requireCarPlay(this, this::openCarPlay)) return;
        startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_OPEN_CARPLAY, true)
                .putExtra(MainActivity.EXTRA_NO_INTRO, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    /**
     * Nhập mã xe cho máy chủ MinAI. CHỦ XE tự dán / gõ mã (lấy ở trang quản trị máy chủ → "Hiện mã"); Car Home chỉ lưu
     * trong bộ nhớ riêng và không hiện lại mã đã lưu (chỉ báo "đã có mã"). Nút Kiểm tra: gọi /health rồi hỏi thử một câu.
     */
    private void serverDialog() {
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setHint(MinAiServer.configured(this) ? "Đã có mã — nhập mã mới để thay" : "Mã xe 8 ký tự, ví dụ K7PX4M2Q");
        in.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        int pad = Math.round(24 * k);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(in);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Máy chủ MinAI")
                .setMessage("Địa chỉ: " + MinAiServer.base(this) + "\nMã xe: "
                        + (MinAiServer.configured(this) ? "đã có" : "chưa có"))
                .setView(box)
                .setPositiveButton("Lưu", null)
                .setNeutralButton("Kiểm tra", null)
                .setNegativeButton("Đóng", null)
                .create();
        dlg.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String t = MinAiServer.normalize(in.getText().toString());
                        if (t.length() < 6) { Toast.makeText(AppListActivity.this, "Mã quá ngắn", Toast.LENGTH_SHORT).show(); return; }
                        MinAiServer.saveToken(AppListActivity.this, t);
                        Activation.checkAsync(AppListActivity.this, (ok, msg) -> Toast.makeText(AppListActivity.this, msg, Toast.LENGTH_LONG).show()); // mã mới: kích hoạt lại
                        BackGestureService bgs = BackGestureService.instance();
                        if (bgs != null) bgs.applyFeatures(); // có mã MinAI: nhường micro (tắt giọng nói tiếng Trung nếu công tắc bật)
                        in.setText("");
                        Toast.makeText(AppListActivity.this, "Đã lưu mã xe", Toast.LENGTH_SHORT).show();
                        dlg.setMessage("Địa chỉ: " + MinAiServer.base(AppListActivity.this) + "\nMã xe: đã có");
                    }
                });
                dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { testServer(dlg); }
                });
            }
        });
        dlg.show();
    }

    private void testServer(final android.app.AlertDialog dlg) {
        dlg.setMessage("Đang kiểm tra…");
        final android.os.Handler h = new android.os.Handler();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean up = MinAiServer.health(AppListActivity.this);
                String msg;
                if (!up) msg = "Không tới được máy chủ (kiểm tra mạng 4G / máy chủ).";
                else if (!MinAiServer.configured(AppListActivity.this)) msg = "Máy chủ chạy. Chưa có mã xe.";
                else {
                    try {
                        MinAiServer.Reply r = MinAiServer.text(AppListActivity.this, "xin chào", new org.json.JSONObject());
                        msg = r.ok ? "Máy chủ chạy, mã đúng.\nMinAI: " + r.answer
                                : "Máy chủ chạy nhưng: " + MinAiServer.errorText(r);
                    } catch (Exception e) {
                        msg = "Máy chủ chạy nhưng hỏi thử lỗi: " + e.getClass().getSimpleName();
                    }
                }
                final String m = msg;
                h.post(new Runnable() { @Override public void run() { if (dlg.isShowing()) dlg.setMessage(m); } });
            }
        }).start();
    }

    /** Nền cực quang, nút quay lại và tiêu đề; lưới ứng dụng nằm bên dưới. */
    private final class Root extends FrameLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Shader sh = t.sheen(HomeView.AX, HomeView.AY, HomeView.AW, HomeView.AH);
        private final Shader rm = t.rim(HomeView.AX, HomeView.AY, HomeView.AW, HomeView.AH);
        private boolean down;
        private final float[] tabX = new float[2], tabW = new float[2];

        private int onTab(MotionEvent e) {
            float x = e.getX() / k, y = e.getY() / k;
            if (y < HomeView.AY - 14 || y > HomeView.AY + HomeView.AH + 14) return -1;
            for (int i = 0; i < 2; i++) if (x >= tabX[i] - 6 && x < tabX[i] + tabW[i] + 6) return i;
            return -1;
        }

        Root(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            c.scale(getWidth() / HomeView.DW, getHeight() / HomeView.DH); // nền phủ kín cả khi tỉ lệ màn hình khác
            t.drawBackdrop(c, HomeView.DW);
            c.restore();
            c.save();
            c.scale(k, k);
            // Nút quay lại đặt đúng chỗ nút "Ứng dụng" ở màn hình chính.
            float ax = HomeView.AX, ay = HomeView.AY, aw = HomeView.AW, ah = HomeView.AH;
            r.set(ax, ay, ax + aw, ay + ah);
            t.glass(c, p, r, ah / 2, down, sh, rm, 1.6f);
            Icons.draw(c, k, Icons.BACK, ax + 38, ay + ah / 2, 32, t.icon, 2f, p);
            text(c, "Quay lại", ax + 68, ay + ah / 2 + 9, 25, t.label);
            float x = ax + aw + 28;
            for (int i = 0; i < 2; i++) { // 2 nút trang: Car Home | Hệ thống xe
                String name = i == PAGE_HOME ? "Car Home" : "Hệ thống xe";
                String cnt = String.valueOf((i == PAGE_HOME ? homeItems : sysItems).size());
                tp.setTypeface(Theme.regular());
                tp.setTextSize(27);
                float nw = tp.measureText(name);
                tp.setTextSize(22);
                float cw = tp.measureText(cnt);
                float pw = 30 + nw + 12 + cw + 30;
                tabX[i] = x; tabW[i] = pw;
                r.set(x, ay, x + pw, ay + ah);
                boolean on = page == i;
                if (on) {
                    p.setShader(null);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor((t.accent & 0x00FFFFFF) | 0x30000000);
                    c.drawRoundRect(r, ah / 2, ah / 2, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.6f);
                    p.setColor((t.accent & 0x00FFFFFF) | 0xAA000000);
                    c.drawRoundRect(r, ah / 2, ah / 2, p);
                    p.setStyle(Paint.Style.FILL);
                }
                text(c, name, x + 30, ay + ah / 2 + 10, 27, on ? t.accent : t.label);
                text(c, cnt, x + 30 + nw + 12, ay + ah / 2 + 9, 22, on ? t.accent : t.sub);
                x += pw + 14;
            }
            c.restore();
        }

        private void text(Canvas c, String s, float x, float y, float size, int color) {
            tp.setTypeface(Theme.regular());
            tp.setTextSize(size);
            tp.setColor(color);
            c.drawText(s, x, y, tp);
        }

        private boolean onBack(MotionEvent e) {
            float x = e.getX() / k, y = e.getY() / k;
            return x >= HomeView.AX - 10 && x < HomeView.AX + HomeView.AW + 10 && y >= HomeView.AY - 14 && y < HomeView.AY + HomeView.AH + 14;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down = onBack(e);
                    invalidate();
                    return down || onTab(e) >= 0;
                case MotionEvent.ACTION_MOVE:
                    if (down && !onBack(e)) { down = false; invalidate(); }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (down) finish();
                    else { int tb = onTab(e); if (tb >= 0) showPage(tb); }
                    down = false;
                    invalidate();
                    return true;
                default:
                    down = false;
                    invalidate();
                    return true;
            }
        }
    }

    /** Một ô kính: icon ở giữa, tên app bên dưới. */
    private final class Cell extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private Item item;

        Cell(Context c) {
            super(c);
            setLayoutParams(new android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(CELL_H * k)));
            tp.setTypeface(Theme.regular());
            tp.setTextAlign(Paint.Align.CENTER);
        }

        void bind(Item it) {
            item = it;
            invalidate();
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate(); // đổi màu khi đang chạm
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (cellSheen == null || cellW != w) { // mọi ô cùng kích thước nên dùng chung shader
                cellW = w;
                cellSheen = t.sheen(0, 0, w, h);
                cellRim = t.rim(0, 0, w, h);
            }
            r.set(0, 0, w, h);
            t.glass(c, p, r, 26 * k, isPressed(), cellSheen, cellRim, 1.6f * k);
            float cx = w / 2f, cy = h * 0.42f, half = 44 * k;
            if (item.glyph >= 0) {
                Icons.draw(c, 1, item.glyph, cx, cy, 2 * half, t.accent, 1.5f, p);
            } else if (item.icon != null) {
                item.icon.setBounds(Math.round(cx - half), Math.round(cy - half), Math.round(cx + half), Math.round(cy + half));
                item.icon.draw(c);
            }
            tp.setTextSize(22 * k);
            tp.setColor(t.label);
            CharSequence s = TextUtils.ellipsize(item.label, tp, w - 20 * k, TextUtils.TruncateAt.END);
            c.drawText(s, 0, s.length(), cx, h - 26 * k, tp);
        }
    }
}
