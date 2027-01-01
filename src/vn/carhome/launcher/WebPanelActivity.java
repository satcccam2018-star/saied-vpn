package vn.carhome.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.GeolocationPermissions;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * نمایشگر تمام‌صفحه وب برای مسیریاب نشان و تلوبیون (با دسترسی موقعیت مکانی و پخش ویدیو).
 */
public final class WebPanelActivity extends Activity {
    private WebView webView;

    public static void open(Context c, String title, String url) {
        Intent in = new Intent(c, WebPanelActivity.class);
        in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        in.putExtra("title", title);
        in.putExtra("url", url);
        c.startActivity(in);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyFullScreen(this);

        String title = getIntent().getStringExtra("title");
        String url = getIntent().getStringExtra("url");
        if (title == null) title = "مرورگر";
        if (url == null) url = "https://neshan.org/";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF070B12);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(18, 10, 18, 10);
        bar.setBackgroundColor(0xFF0D1526);

        Button backBtn = makeBtn(Lang.t(this, "◀ برگشت", "◀ Back"), 0xFF1E293B, () -> {
            if (webView != null && webView.canGoBack()) webView.goBack();
            else finish();
        });
        bar.addView(backBtn);

        TextView titleTv = new TextView(this);
        titleTv.setText(title);
        titleTv.setTypeface(Lang.fontBold(this));
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(17);
        titleTv.setGravity(Gravity.CENTER);
        bar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button reloadBtn = makeBtn(Lang.t(this, "↻ تازه‌سازی", "↻ Reload"), 0xFF0284C7, () -> {
            if (webView != null) webView.reload();
        });
        LinearLayout.LayoutParams rlLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlLp.setMargins(0, 0, 10, 0);
        bar.addView(reloadBtn, rlLp);

        Button homeBtn = makeBtn(Lang.t(this, "🏠 خانه", "🏠 Home"), 0xFF334155, this::finish);
        bar.addView(homeBtn);
        root.addView(bar, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setGeolocationEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                cb.invoke(origin, true, false);
            }
        });
        webView.loadUrl(url);
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
    }

    private Button makeBtn(String text, int color, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTypeface(Lang.fontBold(this));
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setPadding(22, 10, 22, 10);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(18f);
        b.setBackground(gd);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            try { webView.destroy(); } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }
}
