// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.content.Context;
import android.location.Location;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Dẫn đường từng chặng (2026-11-24, chủ xe chốt): MinAI vẽ tuyến → xem toàn tuyến 8 giây → TỰ bắt đầu dẫn đường; bản
 * đồ xoay theo hướng xe; đọc chỉ dẫn bằng giọng trước mỗi chỗ rẽ.
 *
 * Chạy độc lập với bản đồ (nghe GPS USB dùng chung): rời Car Home sang SmartTube / nhạc vẫn đọc chỉ dẫn; quay lại thì
 * bản đồ hiện đúng chặng. Mọi thứ chạy trên luồng chính, mỗi giây 1 lần tính (chiếu vị trí lên tuyến) — rất nhẹ.
 *
 * Tuyến của máy chủ: polyline (5 chữ số, lat,lng) + steps [{text, sign, distance_m, street}] kiểu GraphHopper: bước i bắt
 * đầu bằng thao tác `sign` (−3 ngoặt trái … 0 đi thẳng … 3 ngoặt phải, 4 đích, 6 vòng xuyến, ±7 đi lệch, ±8 quay đầu).
 *
 * Lệch tuyến (> 50 m, 3 lần liền, xe đang chạy): tính lại đường từ vị trí hiện tại — hỏi máy chủ GET /map/route (nếu máy
 * chủ có), không thì nhờ MinAI "chỉ đường đến …" kèm toạ độ đích. Tối đa 1 lần / 20 giây. Đến cách đích < 30 m: báo đã đến
 * và kết thúc.
 */
final class NavGuide {
    private static final String TAG = "CarHomeNav";
    static final long OVERVIEW_MS = 8000;
    private static final double OFF_ROUTE_M = 50, ARRIVE_M = 30;
    private static final long REROUTE_GAP_MS = 20_000;

    interface Listener { void onNavChanged(); }

    private static final List<Listener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final UsbGps.Listener gps = NavGuide::onGps;

    // ----- Tuyến -----
    private static JSONObject route;
    private static List<Point> pts;
    private static double[] cum;          // mét tích luỹ tại mỗi đỉnh
    private static double total;
    private static double[] stepStart;    // mét tích luỹ ở đầu mỗi bước
    private static int[] stepSign;
    private static String[] stepText, stepStreet;
    private static boolean[] saidFar, saidNear;
    private static long startAt;           // uptime: hết xem toàn tuyến → bắt đầu
    private static boolean started;
    private static int idx;                // đỉnh gần nhất (để chiếu nhanh)

    // ----- Trạng thái cho giao diện -----
    static volatile int nextSign = 0;
    static volatile String nextText = "";
    static volatile double nextDist = -1;  // mét tới thao tác kế tiếp
    static volatile double remaining = -1; // mét còn lại
    static volatile int remainingSec = -1;
    static volatile boolean offRoute;
    /** Điểm gần xe nhất trên tuyến và khoảng cách xe → tuyến (để vẽ đoạn chấm nối xe với vạch xanh). */
    static volatile double snapLat = Double.NaN, snapLon = Double.NaN, offMeters = -1;
    private static int offCount;
    /** Mét đã đi trên tuyến (cho app Bản đồ cắt phần tuyến đã qua, mục D). */
    static volatile double progress = 0;
    // Mục C (2026-11-26): sau khi tính lại tuyến, chờ 15 giây mới xét lệch tiếp (xe cần thời gian bắt vào tuyến mới);
    // lệch phải kéo dài ~5 lần đo liên tiếp mới tính là lệch (trước: 3).
    private static final long REROUTE_GRACE_MS = 15_000;
    private static final int OFF_FIXES = 5;
    private static long graceUntil;
    // Giọng soạn sẵn (VoiceCache): bước đã tải câu, và các câu đã tải theo bước (để bỏ khi đã qua chỗ rẽ).
    private static int prefetchedFor = -1, prefetchBand = -1;
    private static final java.util.Map<Integer, java.util.List<String>> stepVoices = new java.util.HashMap<>();
    private static long lastReroute;
    private static boolean rerouting;

    private NavGuide() {}

    static boolean active() { return route != null; }

    /** Tên điểm đến đang dẫn tới. */
    static String routeName() { JSONObject r = route; return r == null ? "" : r.optString("name", "Điểm đến"); }

    /** Đường vẽ của tuyến đang dẫn (để thử trên máy ảo). */
    static List<Point> routePoints() { return pts; }

    static boolean started() { return route != null && started; }

    /** Giây còn lại trước khi tự bắt đầu (0 = đã bắt đầu). */
    static int overviewLeft() {
        if (route == null || started) return 0;
        return (int) Math.max(0, (startAt - SystemClock.uptimeMillis() + 999) / 1000);
    }

    static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    static void removeListener(Listener l) { listeners.remove(l); }

    /** Tuyến mới từ MinAI. reroute: tuyến tính lại khi lệch đường → bắt đầu ngay, không xem toàn tuyến. */
    static void start(JSONObject r, boolean reroute) {
        List<Point> p = decodePolyline(r.optString("polyline", ""));
        if (p.size() < 2) { Log.i(TAG, "tuyến không có đường vẽ: không dẫn đường"); return; }
        if (!reroute) rerouteTries = 0;
        route = r;
        pts = p;
        cum = new double[p.size()];
        for (int i = 1; i < p.size(); i++) cum[i] = cum[i - 1] + meters(p.get(i - 1), p.get(i));
        total = cum[cum.length - 1];
        JSONArray st = r.optJSONArray("steps");
        int n = st == null ? 0 : st.length();
        stepStart = new double[n];
        stepSign = new int[n];
        stepText = new String[n];
        stepStreet = new String[n];
        saidFar = new boolean[n];
        saidNear = new boolean[n];
        double acc = 0;
        for (int i = 0; i < n; i++) {
            JSONObject s = st.optJSONObject(i);
            if (s == null) s = new JSONObject();
            stepStart[i] = acc;
            stepSign[i] = s.optInt("sign", 0);
            stepText[i] = s.optString("text", "").trim();
            stepStreet[i] = s.optString("street", "").trim();
            acc += Math.max(0, s.optDouble("distance_m", 0));
        }
        // Độ dài các bước có thể lệch chút với đường vẽ: co giãn cho khớp tổng chiều dài tuyến.
        if (acc > 0 && total > 0) for (int i = 0; i < n; i++) stepStart[i] *= total / acc;
        idx = 0;
        progress = 0;
        offCount = 0;
        graceUntil = reroute ? SystemClock.uptimeMillis() + REROUTE_GRACE_MS : 0;
        // Tiếng của tuyến cũ không còn đúng: xoá, rồi soạn sẵn câu của tuyến mới
        BackGestureService svc0 = BackGestureService.instance();
        ui.removeCallbacks(clearVoices);
        stepVoices.clear();
        prefetchedFor = prefetchBand = -1;
        if (svc0 != null) {
            VoiceCache.clearRoute(svc0);
            VoiceCache.prefetch(svc0, "Đã đến " + r.optString("name", "nơi"));
            if (!reroute) VoiceCache.prefetch(svc0, beginText(r, total));
        }
        offRoute = false;
        rerouting = false;
        started = reroute;
        startAt = SystemClock.uptimeMillis() + (reroute ? 0 : OVERVIEW_MS);
        nextDist = -1;
        nextText = "";
        offMeters = -1;
        snapLat = snapLon = Double.NaN;
        remaining = total;
        remainingSec = r.optInt("duration_s", -1);
        UsbGps.addListener(gps);
        snapNow();
        Log.i(TAG, (reroute ? "tính lại đường: " : "tuyến mới: ") + Math.round(total) + " m, " + n + " bước");
        if (reroute) say("Đã tính lại đường");
        tickLater();
        notifyUi();
    }

    /** Dừng dẫn đường (chủ xe bỏ tuyến, hoặc đã đến). */
    static void stop() { stop(false); }

    static void stop(boolean arrived) {
        if (route == null) return;
        ClusterNav.end(arrived);
        ui.removeCallbacks(clearVoices);
        ui.postDelayed(clearVoices, 20_000); // câu "Đã đến…" có thể còn đang đọc: dọn tiếng tuyến sau 20 giây
        route = null;
        pts = null;
        started = false;
        UsbGps.removeListener(gps);
        ui.removeCallbacks(tick);
        Log.i(TAG, "dừng dẫn đường");
        notifyUi();
    }

    private static final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Đếm ngược xem toàn tuyến (không chờ GPS mới bắt đầu). */
    private static final Runnable tick = () -> {
        if (route == null) return;
        if (!started && SystemClock.uptimeMillis() >= startAt) begin();
        else if (!started) { notifyUi(); tickLater(); }
    };

    private static void tickLater() { ui.removeCallbacks(tick); if (!started) ui.postDelayed(tick, 1000); }

    private static final Runnable clearVoices = () -> {
        BackGestureService s = BackGestureService.instance();
        if (route == null && s != null) VoiceCache.clearRoute(s);
    };

    private static String beginText(JSONObject r, double total) {
        StringBuilder s = new StringBuilder("Bắt đầu dẫn đường đến ").append(r.optString("name", "điểm đến"));
        if (total > 0) s.append(", ").append(distWords(total));
        int sec = r.optInt("duration_s", -1);
        if (sec > 0) s.append(", khoảng ").append(minutesWords(sec));
        return s.toString();
    }

    private static void begin() {
        started = true;
        say(beginText(route, total));
        Location l = UsbGps.recent(5000);
        if (l != null) onGps(l); else notifyUi();
    }

    /** Tuyến mới: tính ngay chỗ nối xe → tuyến (không chờ lần GPS kế). */
    private static void snapNow() {
        Location l = UsbGps.recent(10_000);
        if (l == null || pts == null) return;
        double[] pr = project(l);
        offMeters = pr[1]; snapLat = pr[3]; snapLon = pr[4];
    }

    private static void onGps(Location l) {
        if (route == null || pts == null) return;
        if (!started) {
            if (SystemClock.uptimeMillis() >= startAt) { begin(); return; }
            double[] pr = project(l); // lúc xem toàn tuyến cũng nối vạch xanh từ xe tới tuyến
            offMeters = pr[1]; snapLat = pr[3]; snapLon = pr[4];
            notifyUi();
            return;
        }
        double[] pr = project(l);
        double prog = pr[0], off = pr[1];
        int v0 = speedKmh(l);
        Heading.update(l, v0);
        offMeters = off;
        if (off <= 30 && prog > progress) progress = prog; // chỉ tiến lên, chỉ khi xe nằm trên tuyến (mục D)
        snapLat = pr[3];
        snapLon = pr[4];
        int v = speedKmh(l);
        // Lệch tuyến
        if (off > OFF_ROUTE_M && v >= 5 && SystemClock.uptimeMillis() >= graceUntil) {
            offCount++;
            if (offCount >= OFF_FIXES && !offRoute) { offRoute = true; Log.i(TAG, "lệch tuyến " + Math.round(off) + " m"); }
            if (offRoute) reroute(l);
        } else if (off <= OFF_ROUTE_M * 0.6) { offCount = 0; offRoute = false; rerouteTries = 0; }
        // Đến nơi
        Point end = pts.get(pts.size() - 1);
        double toEnd = meters(Point.fromLngLat(l.getLongitude(), l.getLatitude()), end);
        if (toEnd < ARRIVE_M || (!offRoute && total - prog < ARRIVE_M)) {
            say("Đã đến " + route.optString("name", "nơi"));
            JSONObject done = route;
            stop(true);
            MapPanel.onArrived(done);
            return;
        }
        remaining = Math.max(0, total - prog);
        int dur = route.optInt("duration_s", -1);
        remainingSec = dur > 0 && total > 0 ? (int) Math.round(dur * remaining / total) : -1;
        // Thao tác kế tiếp: bước đầu tiên (từ bước 1) bắt đầu sau vị trí hiện tại
        int j = -1;
        for (int i = 1; i < stepStart.length; i++) if (stepStart[i] > prog + 3) { j = i; break; }
        String curStreet, turnStreet;
        if (j < 0) { // không còn chỗ rẽ: đi thẳng tới đích
            nextSign = 4;
            nextText = "Đến " + route.optString("name", "điểm đến");
            nextDist = remaining;
            curStreet = stepStreet.length > 0 ? stepStreet[stepStreet.length - 1] : "";
            turnStreet = route.optString("name", "");
        } else {
            nextSign = stepSign[j];
            nextText = instruction(j);
            nextDist = stepStart[j] - prog;
            curStreet = stepStreet[j - 1];
            turnStreet = stepStreet[j].isEmpty() ? instruction(j) : stepStreet[j];
            prefetchAhead(j, v);
            if (!offRoute) announce(j, nextDist, v);
        }
        // Đồng hồ (ICM): mũi tên + khoảng cách + tên đường không dấu (chủ xe thử thật, duyệt 2026-11-24)
        ClusterNav.guide(offRoute ? ClusterNav.GS_YAW : ClusterNav.GS_GUIDING, offRoute ? 0 : nextSign, (int) nextDist,
                (int) remaining, remainingSec, ClusterNav.withLimit(curStreet), turnStreet, route.optString("name", ""));
        notifyUi();
    }

    private static double farFor(int v) { return v >= 70 ? 900 : v >= 45 ? 500 : 250; }

    /** Khoảng cách đọc ở mốc xa: vừa qua mốc thì đọc đúng số của mốc (để câu soạn sẵn khớp), còn lại đọc số thật. */
    private static String farWords(double far, double d) { return distWords(far - d < 60 ? far : d); }

    private static String farText(int j, String dist) {
        return stepSign[j] == 4 ? dist + " nữa là đến " + route.optString("name", "nơi") : dist + " nữa, " + lower(instruction(j));
    }

    private static String nearText(int j) { return capital(instruction(j)) + thenNextText(j); }

    /** Đọc chỉ dẫn: một lần khi còn xa (tuỳ tốc độ), một lần khi sắp tới. */
    private static void announce(int j, double d, int v) {
        double far = farFor(v), near = v >= 70 ? 200 : v >= 45 ? 120 : 60;
        if (stepSign[j] == 4) { // đích: chỉ báo một lần khi còn xa; tới nơi thì câu "Đã đến …" lo
            if (d <= far && !saidFar[j]) { saidFar[j] = true; saidNear[j] = true; say(farText(j, farWords(far, d))); }
            return;
        }
        if (d <= near) {
            if (!saidNear[j]) { saidNear[j] = true; saidFar[j] = true; say(nearText(j)); thenNext(j); }
        } else if (d <= far && !saidFar[j]) {
            saidFar[j] = true;
            say(farText(j, farWords(far, d)));
        }
    }

    /**
     * Soạn sẵn tiếng (VoiceCache) cho chỗ rẽ kế tiếp và chỗ sau nữa, theo mốc xa của tốc độ hiện tại. Qua chỗ rẽ thì bỏ tiếng
     * của các chỗ đã qua. Chỉ chạy lại khi đổi chỗ rẽ kế tiếp hoặc đổi bậc tốc độ.
     */
    private static void prefetchAhead(int j, int v) {
        BackGestureService svc = BackGestureService.instance();
        if (svc == null) return;
        int band = (int) farFor(v);
        if (j == prefetchedFor && band == prefetchBand) return;
        if (j != prefetchedFor) { // bỏ tiếng các chỗ rẽ đã qua
            for (java.util.Iterator<java.util.Map.Entry<Integer, java.util.List<String>>> it = stepVoices.entrySet().iterator(); it.hasNext(); ) {
                java.util.Map.Entry<Integer, java.util.List<String>> e = it.next();
                if (e.getKey() < j) { for (String t : e.getValue()) VoiceCache.forget(svc, t); it.remove(); }
            }
        }
        prefetchedFor = j;
        prefetchBand = band;
        for (int k = j; k <= j + 1 && k < stepSign.length; k++) {
            java.util.List<String> list = stepVoices.get(k);
            if (list == null) stepVoices.put(k, list = new java.util.ArrayList<>());
            String far = farText(k, distWords(band));
            String[] texts = stepSign[k] == 4 ? new String[]{far} : new String[]{far, nearText(k)};
            for (String t : texts) if (!list.contains(t)) { list.add(t); VoiceCache.prefetch(svc, t); }
        }
    }

    /** Hai chỗ rẽ sát nhau (< 120 m): đọc luôn "rồi …" — đánh dấu đã báo xa cho chỗ rẽ sau. */
    private static void thenNext(int j) {
        if (!thenNextText(j).isEmpty()) saidFar[j + 1] = true;
    }

    private static String thenNextText(int j) {
        if (j + 1 < stepStart.length && stepSign[j + 1] != 0 && stepSign[j + 1] != 4 && stepStart[j + 1] - stepStart[j] < 120)
            return ", rồi " + lower(instruction(j + 1));
        return "";
    }

    /** Câu chỉ dẫn cho bước j: chữ của máy chủ nếu có, không thì tự ghép theo loại rẽ + tên đường. */
    static String instruction(int j) {
        String t = stepText[j];
        if (!t.isEmpty()) return t;
        String street = stepStreet[j];
        String base = signName(stepSign[j]);
        return street.isEmpty() || stepSign[j] == 4 ? base : base + " vào " + street;
    }

    static String signName(int s) {
        switch (s) {
            case -98: case -8: case 8: return "Quay đầu";
            case -7: return "Đi về bên trái";
            case 7: return "Đi về bên phải";
            case -3: return "Ngoặt gấp sang trái";
            case -2: return "Rẽ trái";
            case -1: return "Chếch sang trái";
            case 1: return "Chếch sang phải";
            case 2: return "Rẽ phải";
            case 3: return "Ngoặt gấp sang phải";
            case 4: return "Đến nơi";
            case 6: return "Đi vào vòng xuyến";
            case -6: return "Ra khỏi vòng xuyến";
            default: return "Đi thẳng";
        }
    }

    // ---------- Tính lại đường ----------
    private static int rerouteTries; // số lần tính lại liền nhau kể từ lúc lệch (về 0 khi xe đã bám lại tuyến / tuyến do chủ xe đặt)
    private static void reroute(Location l) {
        long now = SystemClock.uptimeMillis();
        // 2026-11-27: tính lại không được / tuyến mới vẫn lệch (bãi xe, đường song song, mất mạng) thì GIÃN dần 20 → 40 →
        // 80 → 160 → 300 giây và chỉ đọc "đi lệch tuyến" ở lần đầu. Trước đây cứ 20 giây đọc lại + hỏi máy chủ mãi.
        long gap = Math.min(REROUTE_GAP_MS << Math.min(rerouteTries, 4), 300_000L);
        if (rerouting || now - lastReroute < gap) return;
        BackGestureService svc = BackGestureService.instance();
        if (svc == null || !MinAiServer.configured(svc)) return;
        lastReroute = now;
        rerouting = true;
        final JSONObject r = route;
        Point end = pts.get(pts.size() - 1);
        final double toLat = r.optDouble("dest_lat", end.latitude()), toLon = r.optDouble("dest_lon", end.longitude());
        final double fLat = l.getLatitude(), fLon = l.getLongitude();
        // Mục C: gửi hướng đã làm mượt (Heading), và chỉ khi xe đang chạy (hướng GPS thô lúc chậm gần như ngẫu nhiên → máy
        // chủ có thể cho tuyến mới chạy ngược chiều → vừa tính xong đã "lệch" tiếp, thấy trên xe 25/11 14:03).
        float hs = Heading.get();
        final int heading = !Float.isNaN(hs) && speedKmh(l) >= 10 ? Math.round(hs) : -1;
        if (rerouteTries++ == 0) say("Bạn đã đi lệch tuyến, đang tính lại đường");
        new Thread(() -> {
            JSONObject nr = routeFromServer(svc, fLat, fLon, heading, toLat, toLon, r);
            // Chỉ nhờ MinAI khi máy chủ CHƯA có /map/route (404). 422 không có đường, 429/502/503 quá tải: MinAI cũng không ra.
            if (nr == null && lastRouteCode == 404) nr = routeViaMinAi(svc, r, toLat, toLon);
            final JSONObject got = nr;
            ui.post(() -> {
                rerouting = false;
                if (route != r) return; // đã dừng / có tuyến khác trong lúc chờ
                if (got == null) { // để 20 giây sau thử lại nếu vẫn lệch
                    Log.w(TAG, "không tính lại được đường (" + lastRouteCode + ")");
                    if (lastRouteCode == 422 && rerouteTries <= 1) say("Không tìm được đường mới, hãy quay lại tuyến cũ");
                    return;
                }
                if (!got.has("name")) try { got.put("name", r.optString("name")); } catch (Exception ignored) { }
                start(got, true);
                MapPanel.showRoute(got, false);
            });
        }, "CarHomeReroute").start();
    }

    /** Mã trả lời lần hỏi /map/route gần nhất (-1 = lỗi mạng). */
    private static volatile int lastRouteCode = -1;

    /** GET <máy chủ>/map/route?from_lat&from_lon&to_lat&to_lon[&heading] → khối navigate. null nếu máy chủ chưa có. */
    private static JSONObject routeFromServer(BackGestureService c, double fLat, double fLon, int heading,
                                              double tLat, double tLon, JSONObject old) {
        java.net.HttpURLConnection h = null;
        try {
            String url = String.format(java.util.Locale.ROOT, "%s/map/route?from_lat=%.6f&from_lon=%.6f&to_lat=%.6f&to_lon=%.6f%s",
                    MinAiServer.base(c), fLat, fLon, tLat, tLon, heading >= 0 ? "&heading=" + heading : "");
            h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            h.setConnectTimeout(5000);
            h.setReadTimeout(12000);
            h.setRequestProperty("Authorization", "Bearer " + MinAiServer.token(c));
            h.setRequestProperty("Accept", "application/json");
            int code = h.getResponseCode();
            lastRouteCode = code;
            if (code != 200) { Log.i(TAG, "máy chủ /map/route trả " + code); return null; }
            StringBuilder b = new StringBuilder();
            try (java.io.BufferedReader rd = new java.io.BufferedReader(new java.io.InputStreamReader(h.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = rd.readLine()) != null) b.append(line);
            }
            JSONObject j = new JSONObject(b.toString());
            if (j.has("route")) j = j.getJSONObject("route");
            if (j.optString("polyline", "").isEmpty()) return null;
            for (String k : new String[]{"name", "address", "dest_lat", "dest_lon"}) if (!j.has(k) && old.has(k)) j.put(k, old.get(k));
            return j;
        } catch (Exception e) {
            lastRouteCode = -1;
            Log.w(TAG, "không hỏi được /map/route: " + e);
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /** Máy chủ chưa có /map/route: nhờ MinAI chỉ đường lại tới đúng toạ độ đích (vị trí xe đi kèm như mọi câu hỏi). */
    private static JSONObject routeViaMinAi(BackGestureService c, JSONObject old, double lat, double lon) {
        try {
            String text = String.format(java.util.Locale.ROOT, "Chỉ đường đến %s, toạ độ %.6f, %.6f",
                    old.optString("name", "điểm đến"), lat, lon);
            MinAiServer.Reply r = MinAiServer.text(c, text, c.carContext());
            if (r == null || !r.ok) return null;
            for (MinAiServer.Action a : r.actions) if ("navigate".equals(a.type) && a.raw != null) return a.raw;
        } catch (Exception e) { Log.w(TAG, "MinAI không tính lại được đường: " + e); }
        return null;
    }

    // ---------- Phụ ----------
    /** Chiếu vị trí lên tuyến → {mét đã đi, mét lệch khỏi tuyến}. Tìm quanh chỗ cũ, lệch xa thì tìm cả tuyến. */
    private static double[] project(Location l) {
        double[] r = projectRange(l, Math.max(0, idx - 5), Math.min(pts.size() - 1, idx + 120));
        if (r[1] > OFF_ROUTE_M) {
            double[] all = projectRange(l, 0, pts.size() - 1);
            if (all[1] < r[1]) r = all;
        }
        idx = (int) r[2];
        return r;
    }

    private static double[] projectRange(Location l, int from, int to) {
        double best = Double.MAX_VALUE, prog = 0, sLat = Double.NaN, sLon = Double.NaN;
        int bi = from;
        double lat0 = Math.toRadians(l.getLatitude()), kx = 111320 * Math.cos(lat0), ky = 110540;
        for (int i = from; i < to; i++) {
            Point a = pts.get(i), b = pts.get(i + 1);
            double ax = (a.longitude() - l.getLongitude()) * kx, ay = (a.latitude() - l.getLatitude()) * ky;
            double bx = (b.longitude() - l.getLongitude()) * kx, by = (b.latitude() - l.getLatitude()) * ky;
            double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
            double f = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
            double d = Math.hypot(ax + f * dx, ay + f * dy);
            if (d < best) {
                best = d; bi = i; prog = cum[i] + f * Math.sqrt(len2);
                sLat = a.latitude() + f * (b.latitude() - a.latitude());
                sLon = a.longitude() + f * (b.longitude() - a.longitude());
            }
        }
        return new double[]{prog, best, bi, sLat, sLon};
    }

    static double meters(Point a, Point b) {
        double lat = Math.toRadians((a.latitude() + b.latitude()) / 2);
        double dx = (b.longitude() - a.longitude()) * 111320 * Math.cos(lat), dy = (b.latitude() - a.latitude()) * 110540;
        return Math.hypot(dx, dy);
    }

    private static int speedKmh(Location l) {
        int can = CarInfo.speedKmh();
        if (CarInfo.testSpeed >= 0) return CarInfo.testSpeed;
        if (can != CarInfo.UNKNOWN && can >= 0 && can < 250) return can;
        return l.hasSpeed() ? Math.round(l.getSpeed() * 3.6f) : 0;
    }

    /** Khoảng cách đọc thành lời: "50 mét", "300 mét", "1 phẩy 5 ki lô mét". */
    static String distWords(double m) {
        if (m < 100) return Math.max(10, Math.round(m / 10) * 10) + " mét";
        if (m < 1000) return Math.round(m / 50) * 50 + " mét";
        double km = Math.round(m / 100) / 10.0;
        long w = (long) km;
        int frac = (int) Math.round((km - w) * 10);
        return frac == 0 ? w + " ki lô mét" : w + " phẩy " + frac + " ki lô mét";
    }

    /** Khoảng cách để hiện chữ: "300 m", "1,5 km". */
    static String distShort(double m) {
        if (m < 0) return "";
        if (m < 100) return Math.max(10, Math.round(m / 10) * 10) + " m";
        if (m < 1000) return Math.round(m / 50) * 50 + " m";
        return String.format(java.util.Locale.ROOT, m < 10000 ? "%.1f km" : "%.0f km", m / 1000).replace('.', ',');
    }

    private static String minutesWords(int sec) {
        int min = Math.max(1, Math.round(sec / 60f));
        if (min < 60) return min + " phút";
        return min / 60 + " giờ" + (min % 60 > 0 ? " " + min % 60 + " phút" : "");
    }

    private static String lower(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }

    private static String capital(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** Bật/tắt giọng dẫn đường (chủ xe chạm bản đồ → nút "Giọng dẫn đường"). Lưu trong prefs "carhome" / "nav_voice". */
    static boolean voiceOn(Context c) { return c.getSharedPreferences("carhome", Context.MODE_PRIVATE).getBoolean("nav_voice", true); }

    private static void say(String text) {
        BackGestureService s = BackGestureService.instance();
        if (s == null) return;
        if (!voiceOn(s)) { Log.i(TAG, "(giọng dẫn đường đang tắt) " + text); return; }
        Log.i(TAG, "đọc: " + text);
        s.sayShort(text);
    }

    private static void notifyUi() { for (Listener l : listeners) l.onNavChanged(); }

    /** Giải mã polyline (Google / Vietmap, 5 chữ số, thứ tự lat,lng). */
    static List<Point> decodePolyline(String enc) {
        List<Point> out = new java.util.ArrayList<>();
        int i = 0, lat = 0, lng = 0;
        try {
            while (i < enc.length()) {
                int b, shift = 0, res = 0;
                do { b = enc.charAt(i++) - 63; res |= (b & 0x1f) << shift; shift += 5; } while (b >= 0x20);
                lat += (res & 1) != 0 ? ~(res >> 1) : (res >> 1);
                shift = 0; res = 0;
                do { b = enc.charAt(i++) - 63; res |= (b & 0x1f) << shift; shift += 5; } while (b >= 0x20);
                lng += (res & 1) != 0 ? ~(res >> 1) : (res >> 1);
                out.add(Point.fromLngLat(lng / 1e5, lat / 1e5));
            }
        } catch (RuntimeException e) { android.util.Log.w("CarHomeNav", "polyline hỏng: " + e); }
        return out;
    }
}
