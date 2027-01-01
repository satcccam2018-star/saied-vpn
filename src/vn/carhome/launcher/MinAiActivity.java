// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.app.Activity;
import android.os.Bundle;

/**
 * MinAI dạng màn hình thường, chỉ dùng khi dịch vụ Trợ năng của Car Home chưa bật (bình thường MinAI là lớp phủ
 * đè lên mọi app, do BackGestureService hiện). Giao diện giống hệt (MinAiView).
 */
public final class MinAiActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final MinAiView v = new MinAiView(this, Theme.current(this));
        v.setListener(new MinAiView.Listener() {
            @Override public void onClose() { finish(); }
            @Override public void onCommand(int cmd) {
                if (cmd == MinAiView.CMD_COOL_WEATHER) {
                    v.show(MinAiView.OFFLINE, "", "برای تنظیم کولر با صدا، سرویس دسترس‌پذیری (Accessibility) برنامه را فعال کنید.");
                    return;
                }
                if (MinAiCommands.run(MinAiActivity.this, cmd)) finish();
            }
        });
        setContentView(v);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.fullScreen(this);
    }
}
