// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Màn "Kích hoạt Car Home" (2026-11-28): hiện thay màn hình chính khi Car Home chưa được kích hoạt theo mã xe (xem Activation).
 * Nhập mã xe → hỏi máy chủ → được thì vào màn hình chính. Luôn có nút về màn hình gốc của hãng (không nhốt người dùng).
 */
public final class ActivationActivity extends Activity {
    private TextView status;
    private EditText code;
    private Button go;
    private boolean busy;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable box(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // Thẻ nằm SÁT TRÊN, ô nhập + nút Kích hoạt cùng một hàng: bàn phím bật lên (che nửa dưới màn 720) vẫn thấy cả hai và dòng báo.
        root.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        root.setPadding(0, dp(36), 0, 0);
        root.setBackgroundColor(0xFF070B12);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(40), dp(24), dp(40), dp(24));
        card.setBackground(box(0xFF131A24, 28));
        root.addView(card, new LinearLayout.LayoutParams(dp(1000), LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView title = text("Kích hoạt Car Home", 34, 0xFFF0EFEC, true);
        card.addView(title);
        card.addView(text("Mỗi xe dùng một mã xe riêng. Nhập mã do chủ Car Home cấp; xe cần có mạng để kích hoạt.", 18, 0xFFC3C2B7, false), top(8));

        code = new EditText(this);
        code.setSingleLine(true);
        code.setHint("Mã xe 8 ký tự, ví dụ K7PX4M2Q");
        code.setHintTextColor(0xFF6C7480);
        code.setTextColor(Color.WHITE);
        code.setTextSize(26);
        code.setTypeface(Theme.medium());
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        code.setPadding(dp(20), 0, dp(20), 0);
        code.setGravity(Gravity.CENTER_VERTICAL);
        code.setBackground(box(0xFF1E2835, 16));
        code.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        code.setOnEditorActionListener((v, id, ev) -> { activate(); return true; }); // phím Xong trên bàn phím = Kích hoạt

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(code, new LinearLayout.LayoutParams(0, dp(64), 1));
        go = button("Kích hoạt", 0xFF5ED2F2, 0xFF0B1A16);
        go.setOnClickListener(v -> activate());
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(220), dp(64));
        gl.leftMargin = dp(16);
        row.addView(go, gl);
        card.addView(row, top(16));

        status = text("", 18, 0xFFC3C2B7, false);
        card.addView(status, top(14));
        Button home = button("Về màn hình gốc của xe", 0xFF263242, 0xFFF0EFEC);
        home.setOnClickListener(v -> leave());
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(340), dp(56));
        hl.topMargin = dp(18);
        card.addView(home, hl);
        card.addView(text("Dấu xe: " + Activation.device(this).substring(0, 8) + "  ·  Car Home " + BuildConfig.VERSION_NAME + "  ·  © 2026 legiatien97 + AI", 14, 0xFF8F96A3, false), top(14));
        setContentView(root);
    }

    private LinearLayout.LayoutParams top(int m) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        l.topMargin = dp(m);
        return l;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Theme.medium() : Theme.regular());
        return t;
    }

    private Button button(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(20);
        b.setTextColor(fg);
        b.setTypeface(Theme.medium());
        b.setBackground(box(bg, 18));
        b.setStateListAnimator(null);
        return b;
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
        if (Activation.allowed(this)) { enter(); return; }
        status.setText(Activation.describe(this));
        if (!busy && Activation.due(this)) run(); // có mã sẵn / vừa có mạng: tự thử
    }

    private void activate() {
        String t = MinAiServer.normalize(code.getText().toString());
        if (t.length() >= 6) MinAiServer.saveToken(this, t);
        else if (!MinAiServer.configured(this)) { status.setText("Mã quá ngắn."); status.setTextColor(0xFFFAB219); return; }
        code.setText("");
        run();
    }

    private void run() {
        busy = true;
        go.setEnabled(false);
        status.setTextColor(0xFFC3C2B7);
        status.setText("Đang hỏi máy chủ…");
        Activation.checkAsync(this, (ok, msg) -> {
            busy = false;
            go.setEnabled(true);
            if (isFinishing()) return;
            if (ok) { enter(); return; }
            status.setText(msg);
            status.setTextColor(0xFFFAB219);
        });
    }

    private void enter() {
        BackGestureService s = BackGestureService.instance();
        if (s != null) s.applyFeatures(); // vừa có mã MinAI: áp dụng các phần phụ thuộc mã
        startActivity(new android.content.Intent(this, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        finish();
        overridePendingTransition(0, 0);
    }

    private void leave() {
        if (!CarHomePause.openVendorHome(this)) { status.setText("Xe này không có màn hình chính nào khác để về."); return; }
        finish();
    }

    @Override public void onBackPressed() { leave(); }
}
