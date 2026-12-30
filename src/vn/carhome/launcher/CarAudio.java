// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Âm thanh của xe cho trang "Âm thanh" (29/11, chủ xe: "làm phần cài đặt âm thanh gồm 10 mẫu EQ sẵn, mục EQ của xe và tuỳ chỉnh").
 *
 * Dịch vụ hãng "qg.audio_policy" (com.qinggan.audiopolicy.IAudioPolicyService, đọc từ bản sao AudioPolicy-release):
 *   getBalanceFaderLevel 0x20 → int[2] · getBandValue(dải) 0x1d · getEQModeIndex 0x18 · getLoudnessState 0x22 ·
 *   getMaxBalanceFaderLevel 0x1f · getMaxBandIndex 0x1b · getMaxBandValue 0x1c · setBalanceFaderLevel(cb, ts) 0x1e ·
 *   setBandValue(dải, giá trị) 0x1a · setEQMode(chỉ số mẫu) 0x19 · setLoudness(int) 0x21.
 * Chip âm thanh có đúng 5 dải (libqg_hal: Asp_Tone_Band1..5_gain_Volume). Cài đặt gốc chỉ chọn 6 mẫu (audio_eqmode.xml).
 *
 * Xe KHÔNG nhớ giá trị từng dải (chỉ nhớ chỉ số mẫu của hãng, khởi động lại thì áp lại mẫu đó) → Car Home tự lưu bộ đang
 * dùng và đặt lại khi chạy. Luật "chỉnh sau cùng thắng": nếu chỉ số mẫu của hãng ĐỔI so với lúc Car Home đặt (chủ xe vừa chọn
 * mẫu trong Cài đặt gốc) thì Car Home chuyển sang "EQ của xe", không đè.
 *
 * CHƯA kiểm trên xe: dải đánh số từ 0 hay 1 (đoán theo getMaxBandIndex), thang giá trị (đoán −max…+max). Lệnh thử
 * "soundprobe" ghi mọi số thô ra nhật ký CarHomeAudio.
 */
final class CarAudio {
    static final String TAG = "CarHomeAudio";
    private static final String SERVICE = "qg.audio_policy";
    private static final String DESC = "com.qinggan.audiopolicy.IAudioPolicyService";
    private static final int TX_GET_EQ_INDEX = 0x18, TX_SET_EQ = 0x19, TX_SET_BAND = 0x1a, TX_MAX_BAND_INDEX = 0x1b,
            TX_MAX_BAND_VALUE = 0x1c, TX_GET_BAND = 0x1d, TX_SET_BF = 0x1e, TX_MAX_BF = 0x1f, TX_GET_BF = 0x20,
            TX_SET_LOUD = 0x21, TX_GET_LOUD = 0x22;
    static final int BANDS = 5;
    static final String[] BAND_NAMES = {"Trầm sâu", "Trầm", "Trung", "Trung cao", "Cao"};

    /** 6 mẫu của hãng (audio_eqmode.xml, theo thứ tự chỉ số) — giá trị chỉ để vẽ đường cong minh hoạ. */
    static final String[] CAR_NAMES = {"Mặc định", "Cổ điển", "Pop", "Jazz", "Giọng hát", "Rock"};
    static final int[][] CAR_VALUES = {{0, 0, 0, 0, 0}, {2, 0, 0, 0, 2}, {2, 0, 0, 0, 3}, {4, -2, 2, 2, 0}, {6, 3, 0, -1, 5}, {6, -1, 0, -1, 5}};

    /** 10 mẫu của Car Home (thang −6…+6, cùng đơn vị với mẫu của hãng). Cabin xe vốn dày trầm nên không đẩy trầm quá tay. */
    static final String[] PRESET_NAMES = {"EDM / Remix", "Nhạc vàng / Bolero", "Xem phim", "Nhạc trẻ / Pop", "Rap / Hip-hop",
            "Acoustic", "Tin tức / Podcast", "Lái đêm", "Bù ồn cao tốc", "Phẳng"};
    static final String[] PRESET_NOTES = {"Bass đập, hi-hat sáng", "Giọng ấm, dày, không chói", "Tiếng nổ có lực, thoại rõ",
            "Sáng, sôi động", "Bass sâu, lời rõ", "Tự nhiên, tách tiếng đàn", "Giọng nói rõ, bớt ù", "Êm, bớt chói khi mệt",
            "Bù tiếng lốp và gió", "Đúng bản thu"};
    static final int[][] PRESETS = {
            {6, 3, -2, 2, 5}, {2, 3, 3, 1, -1}, {4, 1, 3, 2, 1}, {3, 1, 0, 2, 3}, {6, 2, 0, 3, 1},
            {1, 2, 1, 2, 3}, {-3, 0, 4, 3, 0}, {1, 0, 1, -1, -2}, {4, 1, 0, 3, 2}, {0, 0, 0, 0, 0}};

    // ---------- trạng thái đã lưu ----------
    static final int MODE_CAR = 0, MODE_PRESET = 1, MODE_CUSTOM = 2;
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("carhome_audio", Context.MODE_PRIVATE); }
    static int mode(Context c) { return p(c).getInt("mode", MODE_CAR); }
    static int preset(Context c) { return p(c).getInt("preset", 9); }
    static int[] custom(Context c) { return parse(p(c).getString("custom", "0,0,0,0,0")); }
    static int[] point(Context c) { return parse2(p(c).getString("point", null)); }

    private static int[] parse(String s) {
        int[] v = new int[BANDS];
        try { String[] a = s.split(","); for (int i = 0; i < BANDS && i < a.length; i++) v[i] = Integer.parseInt(a[i].trim()); } catch (RuntimeException ignored) { }
        return v;
    }
    private static int[] parse2(String s) {
        if (s == null) return null;
        try { String[] a = s.split(","); return new int[]{Integer.parseInt(a[0]), Integer.parseInt(a[1])}; } catch (RuntimeException e) { return null; }
    }
    static String join(int[] v) { StringBuilder b = new StringBuilder(); for (int i = 0; i < v.length; i++) b.append(i == 0 ? "" : ",").append(v[i]); return b.toString(); }

    // ---------- luồng riêng cho binder ----------
    private static Handler h;
    static synchronized Handler bg() {
        if (h == null) { HandlerThread t = new HandlerThread("CarHomeAudio"); t.start(); h = new Handler(t.getLooper()); }
        return h;
    }

    // ---------- đọc khả năng của xe (gọi ở luồng bg) ----------
    static volatile boolean available;
    static volatile int maxBand = 6, bandBase = 0, maxBf = 14;

    static void probe(Context c) {
        int mi = call(TX_MAX_BAND_INDEX), mv = call(TX_MAX_BAND_VALUE), mb = call(TX_MAX_BF);
        available = mi != Integer.MIN_VALUE;
        if (mv > 0 && mv < 100) maxBand = mv;
        if (mb > 0 && mb < 200) maxBf = mb;
        // Đoán chỉ số dải: hãng có 5 dải. getMaxBandIndex = 4 → 0..4; = 5 → 1..5. Lệnh thử "soundbase" sửa tay nếu sai.
        int forced = p(c).getInt("band_base", -1);
        bandBase = forced >= 0 ? forced : mi >= BANDS ? 1 : 0;
        Log.i(TAG, "xe: maxBandIndex=" + mi + " maxBandValue=" + mv + " maxBalanceFader=" + mb + " → dải " + bandBase + ".." + (bandBase + BANDS - 1));
    }

    static void log(Context c) {
        probe(c);
        StringBuilder b = new StringBuilder("DÒ: mẫu hãng=" + call(TX_GET_EQ_INDEX) + " · dải:");
        for (int i = 0; i <= 6; i++) b.append(' ').append(i).append('=').append(callI(TX_GET_BAND, i));
        int[] bf = getBf();
        b.append(" · cân bằng=").append(bf == null ? "?" : bf[0] + "," + bf[1]).append(" · loudness=").append(call(TX_GET_LOUD));
        b.append(" · Car Home: chế độ=").append(mode(c)).append(" mẫu=").append(preset(c)).append(" tuỳ chỉnh=").append(join(custom(c)));
        Log.i(TAG, b.toString());
    }

    /** Đổi thang −6…+6 của mẫu sang thang của xe. Thang xe ≥ 6: giữ nguyên đơn vị (giống mẫu hãng); nhỏ hơn: thu theo tỉ lệ. */
    static int toCar(int v) {
        int m = maxBand;
        int r = m >= 6 ? v : Math.round(v * m / 6f);
        return Math.max(-m, Math.min(m, r));
    }

    // ---------- ra lệnh (luồng bg) ----------
    static void applyBands(Context c, int[] vals) {
        for (int i = 0; i < BANDS; i++) callII(TX_SET_BAND, bandBase + i, toCar(vals[i]));
        p(c).edit().putInt("vendor_idx", call(TX_GET_EQ_INDEX)).apply();
    }

    static void selectPreset(Context c, int k) {
        bg().post(() -> { p(c).edit().putInt("mode", MODE_PRESET).putInt("preset", k).commit(); applyBands(c, PRESETS[k]); Log.i(TAG, "mẫu Car Home: " + PRESET_NAMES[k]); });
    }

    static void selectCar(Context c, int idx) {
        bg().post(() -> { p(c).edit().putInt("mode", MODE_CAR).putInt("car_idx", idx).commit(); int r = callI(TX_SET_EQ, idx); Log.i(TAG, "mẫu của xe: " + CAR_NAMES[idx] + " → " + r); });
    }

    static void setCustom(Context c, int[] vals, boolean apply) {
        final int[] v = vals.clone();
        bg().post(() -> { p(c).edit().putInt("mode", MODE_CUSTOM).putString("custom", join(v)).commit(); if (apply) applyBands(c, v); });
    }

    /** Điểm nghe: cân bằng 0 = hết trái, trước-sau 0 = hết trước (theo màn cân bằng gốc). */
    static void setPoint(Context c, int balance, int fader) {
        bg().removeCallbacksAndMessages("bf");
        android.os.Message m = android.os.Message.obtain(bg(), () -> {
            p(c).edit().putString("point", balance + "," + fader).apply();
            callII(TX_SET_BF, balance, fader);
        });
        m.obj = "bf";
        bg().sendMessage(m);
    }

    /** Lệnh thử "soundbase --ei b 0|1": sửa tay chỉ số dải đầu tiên nếu đoán sai (−1 = tự đoán). */
    static void setBandBase(Context c, int b) { p(c).edit().putInt("band_base", b).commit(); bg().post(() -> probe(c)); }

    static void setLoudness(Context c, boolean on) { bg().post(() -> callI(TX_SET_LOUD, on ? 1 : 0)); }
    static boolean loudness() { return call(TX_GET_LOUD) > 0; }
    static int carIndex() { return call(TX_GET_EQ_INDEX); }
    static int[] getBf() {
        IBinder s = service();
        if (s == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try { d.writeInterfaceToken(DESC); s.transact(TX_GET_BF, d, r, 0); r.readException(); int[] a = r.createIntArray(); return a != null && a.length >= 2 ? a : null; }
        catch (Exception e) { return null; } finally { d.recycle(); r.recycle(); }
    }

    /** Car Home vừa chạy / xe vừa thức: đặt lại bộ EQ của mình nếu chủ xe không đổi mẫu ở Cài đặt gốc từ lúc đó. */
    static void reapply(Context ctx) {
        final Context c = ctx.getApplicationContext();
        bg().postDelayed(() -> {
            probe(c);
            if (!available) return;
            int m = mode(c);
            if (m == MODE_CAR) return;
            int saved = p(c).getInt("vendor_idx", Integer.MIN_VALUE), now = call(TX_GET_EQ_INDEX);
            if (saved != Integer.MIN_VALUE && now != saved) {
                Log.i(TAG, "mẫu của hãng đã đổi (" + saved + " → " + now + "): theo cài đặt gốc, không đè");
                p(c).edit().putInt("mode", MODE_CAR).putInt("car_idx", now).commit();
                return;
            }
            applyBands(c, m == MODE_PRESET ? PRESETS[preset(c)] : custom(c));
            Log.i(TAG, "đặt lại EQ của Car Home (" + (m == MODE_PRESET ? PRESET_NAMES[preset(c)] : "tuỳ chỉnh " + join(custom(c))) + ")");
        }, 6000);
    }

    // ---------- binder ----------
    private static IBinder service() {
        try { return (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE); }
        catch (Exception e) { return null; }
    }

    /** Lệnh không tham số trả int; lỗi / không có dịch vụ → Integer.MIN_VALUE. */
    static int call(int tx) { return tx(tx, false, 0, false, 0); }
    static int callI(int tx, int a) { return tx(tx, true, a, false, 0); }
    static int callII(int tx, int a, int b) { return tx(tx, true, a, true, b); }

    private static int tx(int code, boolean hasA, int a, boolean hasB, int b) {
        IBinder s = service();
        if (s == null) return Integer.MIN_VALUE;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            if (hasA) d.writeInt(a);
            if (hasB) d.writeInt(b);
            s.transact(code, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Exception e) {
            Log.w(TAG, "lệnh 0x" + Integer.toHexString(code) + " lỗi: " + e);
            return Integer.MIN_VALUE;
        } finally { d.recycle(); r.recycle(); }
    }
}
