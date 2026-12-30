# Cơ chế hiện hình CarPlay trong khung Car Home (cặp Car Home ↔ app CarPlay CPC200)

Tài liệu này mô tả ĐÚNG mã đang chạy của hai app trong dự án, để người đọc (hoặc mô hình AI) hiểu cách một app
vẽ hình thẳng vào khung của app khác trên Android 8.1.

- **Car Home** (bên có khung, bên GỬI chỗ vẽ): `/Users/ongtien/Music/car-home-launcher`
  - `src/vn/carhome/launcher/CarPlayPanel.java` — khung, gửi chỗ vẽ, gửi chạm
  - `AndroidManifest.xml` — khai quyền nối
- **App CarPlay** `vn.carhome.carplay` (bên có hình, bên NHẬN chỗ vẽ): `/Users/ongtien/Music/car-carplay`
  - `src/vn/carhome/carplay/Link.java` — bảng tin nhắn (hợp đồng)
  - `src/vn/carhome/carplay/CarPlayService.java` — dịch vụ nền, nhận chỗ vẽ / chạm
  - `src/vn/carhome/carplay/Video.java` — bộ giải mã H.264 vẽ vào chỗ vẽ
  - `AndroidManifest.xml` — khai dịch vụ + quyền

Phạm vi: chỉ mô tả cặp app trên. Môi trường: Android 8.1 (API 27), hai app ký CÙNG khoá.

---

## Ý chính trong 5 dòng

1. Car Home có một `TextureView` trong khung → tạo ra một `Surface` (chỗ vẽ).
2. Car Home `bindService` tới dịch vụ nền của app CarPlay; hai bên nói chuyện bằng `Messenger` (tin nhắn đánh số).
3. Car Home gửi `Surface` sang (Surface là `Parcelable`, gửi qua tiến trình khác được).
4. App CarPlay cấu hình bộ giải mã `MediaCodec` với `Surface` đó làm đầu ra → hình hiện thẳng trong khung Car Home.
   Car Home KHÔNG giải mã, không sao chép hình.
5. Chạm đi ngược lại: Car Home gửi toạ độ tương đối, dịch vụ chuyển cho nguồn hình.

---

## A. Chuẩn bị (làm một lần)

### Bước 1 — Hợp đồng tin nhắn (`Link.java`)

Hai app thống nhất một bảng số; Car Home giữ bản sao y hệt.

```java
final class Link {
    static final String ACTION_BIND = "vn.carhome.carplay.LINK";
    static final int REGISTER = 1, SURFACE = 2, SURFACE_GONE = 3, TOUCH = 4, KEY = 5, PANEL = 6, NIGHT = 7,
            UNREGISTER = 8, POWER = 9, ZOOM = 10, MODE = 11;
    static final int STATE = 101;    // dịch vụ → Car Home
    static final int HOST_UI = 102;  // người dùng bấm "về xe" trong CarPlay
    static final int NAV = 103;      // chỉ dẫn rẽ (data "json")
    static final int ST_NO_BOX = 0, ST_READY = 1, ST_STREAMING = 2;
    static final int T_DOWN = 0, T_MOVE = 1, T_UP = 2;
}
```

| Chiều | Tin | Nội dung |
|---|---|---|
| Car Home → dịch vụ | `REGISTER` (kèm `replyTo`) | đăng ký nhận trạng thái |
| | `UNREGISTER` | thôi nhận |
| | `SURFACE` data{surface} | chỗ vẽ (Surface của TextureView) |
| | `SURFACE_GONE` | chỗ vẽ không còn (bị che / ẩn khung) |
| | `PANEL` arg1 = rộng, arg2 = cao | cỡ khung (điểm ảnh) |
| | `TOUCH` arg1 = 0 xuống / 1 di / 2 nhấc, arg2 = `x << 16 \| y` | toạ độ 0..10000 theo khung hình |
| | `KEY` arg1 = mã lệnh | phím |
| | `NIGHT` arg1 = 1 tối / 0 sáng | giao diện sáng/tối |
| | `POWER` arg1 = 0 tắt hẳn / 1 bật | bật/tắt CarPlay |
| | `ZOOM`, `MODE` | phóng to bản đồ, chế độ phản chiếu |
| Dịch vụ → Car Home | `STATE` arg1 = trạng thái, data{msg, w, h} | trạng thái + cỡ hình thật + câu thông báo |
| | `HOST_UI`, `NAV` | bấm "về xe", chỉ dẫn rẽ |

### Bước 2 — App CarPlay khai dịch vụ + quyền (manifest của app CarPlay)

```xml
<permission android:name="vn.carhome.carplay.permission.LINK" android:protectionLevel="signature" />

<service
    android:name=".CarPlayService"
    android:exported="true"
    android:permission="vn.carhome.carplay.permission.LINK">
    <intent-filter>
        <action android:name="vn.carhome.carplay.LINK" />
    </intent-filter>
</service>
```

`exported="true"` cho app khác nối vào; quyền mức `signature` → chỉ app ký CÙNG khoá mới nối được.

### Bước 3 — Car Home khai dùng quyền (manifest của Car Home)

```xml
<permission android:name="vn.carhome.carplay.permission.LINK" android:protectionLevel="signature" />
<uses-permission android:name="vn.carhome.carplay.permission.LINK" />
```

### Bước 4 — Dịch vụ sống lâu, mở cửa cho bên ngoài

```java
@Override public int onStartCommand(Intent i, int flags, int startId) { ... return START_STICKY; }
@Override public IBinder onBind(Intent i) { return messenger.getBinder(); }
```

Mọi thứ nối với nguồn hình (USB, hình, tiếng, micro) nằm trong DỊCH VỤ, không nằm trong Activity nào → không
phụ thuộc màn hình nào đang hiện.

---

## B. Nối và làm quen

### Bước 5 — Car Home dựng khung (`CarPlayPanel.java`)

```java
tv = new TextureView(c);
tv.setOpaque(false);
frame.addView(tv, new FrameLayout.LayoutParams(-1, -1));
frame.setOutlineProvider(...);   // bo 4 góc
frame.setClipToOutline(true);
```

### Bước 6 — Car Home nối tới dịch vụ

```java
bound = ctx.bindService(new Intent(ACTION_BIND).setPackage(PKG), conn, Context.BIND_AUTO_CREATE);
```

### Bước 7 — Nối xong: bọc Messenger, gửi loạt tin mở đầu

```java
private final ServiceConnection conn = new ServiceConnection() {
    @Override public void onServiceConnected(ComponentName n, IBinder b) {
        svc = new Messenger(b);
        send(Message.obtain(null, REGISTER));
        sentW = sentH = 0;
        sendPanel();
        if (night >= 0) send(Message.obtain(null, NIGHT, night, 0));
        send(Message.obtain(null, MODE, mirror ? 1 : 0, 0));
        if (userOpen) send(Message.obtain(null, POWER, 1, 0));
        attached = false;
        syncSurface();
    }
    @Override public void onServiceDisconnected(ComponentName n) {
        svc = null;
        attached = false;
        streaming = false;
        state = -1;
        msg = "App CarPlay vừa dừng, đang nối lại…";
        update();
    }
};
```

Mọi tin gửi đi đều kèm địa chỉ trả lời (`replyTo`), nhờ đó dịch vụ biết tin của ai và gửi ngược được:

```java
private void send(Message m) {
    if (svc == null) return;
    m.replyTo = me;                       // me = Messenger của Car Home
    try { svc.send(m); } catch (RemoteException e) { svc = null; }
}
```

Dịch vụ ghi bên gọi vào danh sách và trả lời ngay trạng thái hiện tại:

```java
case Link.REGISTER:
    if (m.replyTo != null) {
        clients.put(m.replyTo.getBinder(), m.replyTo);
        sendState(m.replyTo);
    }
    break;
case Link.UNREGISTER:
    if (m.replyTo != null) dropClient(m.replyTo.getBinder());
    break;
```

### Bước 8 — Dịch vụ báo trạng thái về (mỗi khi đổi)

```java
private void sendState(Messenger m) {
    Message msg = Message.obtain(null, Link.STATE, state, 0);
    Bundle b = new Bundle();
    b.putString("msg", hint);                          // câu chữ hiện trong khung
    b.putInt("w", videoW > 0 ? videoW : openedW);      // cỡ hình THẬT
    b.putInt("h", videoH > 0 ? videoH : openedH);
    msg.setData(b);
    try { m.send(msg); } catch (RemoteException e) { /* client đã đi */ }
}
```

Car Home nhận:

```java
if (m.what != STATE) return;
Bundle b = m.getData();
int w = b.getInt("w"), h = b.getInt("h");
if (w > 0 && h > 0 && (w != vw || h != vh)) { vw = w; vh = h; fit(); }
state = m.arg1;
msg = b.getString("msg", "");
boolean s = state == ST_STREAMING;
if (s != streaming) streaming = s;
update();
```

---

## C. Thoả thuận cỡ hình

### Bước 9 — Car Home báo cỡ khung (chỉ khi thật sự đổi)

```java
private void sendPanel() {
    if (!userOpen || panelW <= 0 || (panelW == sentW && panelH == sentH) || svc == null) return;
    sentW = panelW;
    sentH = panelH;
    send(Message.obtain(null, PANEL, panelW, panelH));
}
```

Dịch vụ dùng số này để xin nguồn hình vẽ đúng tỉ lệ khung.

### Bước 10 — Car Home căn hình vào khung (co đều, căn giữa, không méo)

```java
private void fit() {
    int w = tv.getWidth(), h = tv.getHeight();
    if (w == 0 || h == 0 || vw <= 0 || vh <= 0) return;
    float k = Math.min(w / (float) vw, h / (float) vh);
    Matrix mx = new Matrix();
    mx.setScale(vw * k / w, vh * k / h, w / 2f, h / 2f);
    tv.setTransform(mx);
}
```

---

## D. Đưa hình lên

### Bước 11 — Tạo Surface và gửi

```java
tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        surface = new Surface(st);
        fit();
        syncSurface();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { fit(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        send(Message.obtain(null, SURFACE_GONE));   // báo bên kia ngừng vẽ TRƯỚC
        if (surface != null) surface.release();     // rồi mới huỷ
        surface = null;
        attached = false;
        return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        if (!gotFrame && attached) { gotFrame = true; update(); } // khung hình đầu tiên đã tới: mới cho hiện
    }
});
```

Một hàm duy nhất quyết định gửi hay rút chỗ vẽ — đủ 5 điều kiện mới gửi:

```java
private void syncSurface() {
    boolean want = wantSurface && userOpen && streaming && surface != null && svc != null;
    if (want == attached) return;
    attached = want;
    gotFrame = false;
    if (want) {
        Message m = Message.obtain(null, SURFACE);
        Bundle b = new Bundle();
        b.putParcelable("surface", surface);
        m.setData(b);
        send(m);
    } else {
        send(Message.obtain(null, SURFACE_GONE));
    }
}
```

### Bước 12 — Dịch vụ nhận, chọn chỗ vẽ còn sống

```java
case Link.SURFACE: {
    if (m.replyTo == null) break;
    Bundle b = m.getData();
    b.setClassLoader(Surface.class.getClassLoader());   // BẮT BUỘC: tin đến từ tiến trình khác
    Surface s = b.getParcelable("surface");
    IBinder k = m.replyTo.getBinder();
    if (s == null) break;
    surfaces.remove(k);
    surfaces.put(k, s);                                 // cuối danh sách = mới nhất
    pickSurface();
    break;
}
case Link.SURFACE_GONE:
    if (m.replyTo != null) { surfaces.remove(m.replyTo.getBinder()); pickSurface(); }
    break;
```

```java
/** Chọn chỗ vẽ mới nhất còn dùng được. */
private void pickSurface() {
    IBinder pick = null;
    Surface s = null;
    for (Map.Entry<IBinder, Surface> e : new ArrayList<>(surfaces.entrySet())) {
        if (!e.getKey().isBinderAlive() || !e.getValue().isValid()) { surfaces.remove(e.getKey()); continue; }
        pick = e.getKey();
        s = e.getValue();
    }
    if (pick == activeSurface && pick != null) return;
    activeSurface = pick;
    video.setSurface(s);      // null = không còn chỗ vẽ
}
```

### Bước 13 — Bộ giải mã đổi đầu ra (`Video.java`)

Tin nhắn đến ở luồng chính, giải mã chạy ở luồng riêng → `setSurface` chỉ ghi lại yêu cầu:

```java
void setSurface(Surface s) {
    synchronized (lock) { wantSurface = s; surfaceChanged = true; }
}
```

Luồng giải mã tự thấy cờ:

```java
private void loop() {
    while (running) {
        byte[] f = q.poll(10, TimeUnit.MILLISECONDS);      // một khung H.264
        boolean change;
        Surface s;
        synchronized (lock) { change = surfaceChanged; surfaceChanged = false; s = wantSurface; }
        if (change) {
            stopCodec();                                    // dừng bộ giải mã cũ
            surface = s != null && s.isValid() ? s : null;  // nhận chỗ vẽ mới
            waitKey = true;                                 // chờ khung hình đầy đủ
            if (surface != null) host.requestKeyFrame();    // xin nguồn gửi lại khung đầy đủ
        }
        if (f != null) feed(f);
        drain();
    }
    stopCodec();
}

private void feed(byte[] f) {
    if (surface == null) { dropped++; return; }             // không có chỗ vẽ: bỏ khung, GIỮ kết nối + tiếng
    if (waitKey) { if (!hasKey(f)) { dropped++; return; } waitKey = false; }
    if (codec == null && !startCodec()) { waitKey = true; return; }   // MediaCodec.configure(format, surface, …)
    ...
}
```

Phải xin khung đầy đủ vì H.264 chỉ gửi phần thay đổi giữa các khung; bộ giải mã mới mở mà nhận khung dở thì hình vỡ.

### Bước 14 — Car Home chỉ hiện khung khi khung hình đầu tiên đã tới

Xem `onSurfaceTextureUpdated` ở bước 11 (`gotFrame`) — tránh lộ ô đen.

---

## E. Chạm và lệnh đi ngược lại

### Bước 15 — Car Home đổi toạ độ sang thang 0..10000 theo vùng hình thật

```java
private boolean touch(View v, MotionEvent e) {
    int w = v.getWidth(), h = v.getHeight();
    if (w == 0 || h == 0) return true;
    float dw = w, dh = h, ox = 0, oy = 0;
    if (vw > 0 && vh > 0) {                       // trừ viền do căn giữa (bước 10)
        float k = Math.min(w / (float) vw, h / (float) vh);
        dw = vw * k; dh = vh * k; ox = (w - dw) / 2; oy = (h - dh) / 2;
    }
    int a;
    switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN: a = T_DOWN; break;
        case MotionEvent.ACTION_MOVE: a = T_MOVE; break;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: a = T_UP; break;
        default: return true;                     // ngón thứ hai: bỏ qua
    }
    int x = Math.max(0, Math.min(10000, Math.round((e.getX() - ox) / dw * 10000)));
    int y = Math.max(0, Math.min(10000, Math.round((e.getY() - oy) / dh * 10000)));
    send(Message.obtain(null, TOUCH, a, (x << 16) | y));
    return true;
}
```

Dùng thang tương đối → khung to nhỏ thế nào dịch vụ cũng không cần biết.

### Bước 16 — Dịch vụ tách lại và chuyển cho nguồn hình (trên luồng riêng)

```java
case Link.TOUCH: {
    int a = m.arg1 == Link.T_DOWN ? Proto.TOUCH_DOWN : m.arg1 == Link.T_MOVE ? Proto.TOUCH_MOVE : Proto.TOUCH_UP;
    int x = m.arg2 >>> 16, y = m.arg2 & 0xFFFF;
    io.post(() -> { if (dongle != null) dongle.send(Proto.touch(a, x, y)); });
    break;
}
```

### Bước 17 — Các lệnh khác đi cùng đường

```java
case Link.KEY:   cmd(m.arg1); break;                 // phím vô lăng
case Link.POWER: power(m.arg1 != 0); break;          // ✕ = tắt hẳn
case Link.ZOOM:  zoom(m.arg1 > 0, m.arg2); break;    // viên bi phóng to bản đồ
case Link.PANEL: panelSize(m.arg1, m.arg2); break;   // cỡ khung
case Link.NIGHT: ...                                 // sáng / tối theo đèn xe
```

---

## F. Ẩn, hiện, đóng, mất nối

### Bước 18 — Car Home bị app khác che

```java
void setVisible(boolean v) {
    wantSurface = v;
    syncSurface();          // false → gửi SURFACE_GONE; true → gửi SURFACE mới
}
```

Gọi `setVisible(false)` trong `onStop`, `setVisible(true)` trong `onResume`. Bộ giải mã nghỉ, tiếng và kết nối
với điện thoại vẫn chạy.

### Bước 19 — Người dùng đóng khung

```java
void open()    { bind(); send(Message.obtain(null, POWER, 1, 0)); userOpen = true; update(); }
void close()   { userOpen = false; update(); }                          // chỉ ẩn khung
void turnOff() { close(); send(Message.obtain(null, POWER, 0, 0)); }    // ẩn + tắt hẳn CarPlay
```

### Bước 20 — Car Home chết đột ngột

Dịch vụ kiểm tra `isBinderAlive()` / `isValid()` trong `pickSurface()` (bước 12) → tự bỏ chỗ vẽ của bên đã chết.

```java
private void dropClient(IBinder k) {
    clients.remove(k);
    if (surfaces.remove(k) != null) pickSurface();
}
```

### Bước 21 — App CarPlay chết hoặc được cài lại

Car Home nhận `onServiceDisconnected` (bước 7), xoá trạng thái, hiện "đang nối lại…". Lần `bind()` sau, nếu mối
nối cũ treo quá 5 giây thì gỡ ra nối lại:

```java
void bind() {
    if (bound && svc == null && SystemClock.uptimeMillis() - boundAt > 5000) unbind();
    if (bound || !installed(ctx)) return;
    boundAt = SystemClock.uptimeMillis();
    bound = ctx.bindService(new Intent(ACTION_BIND).setPackage(PKG), conn, Context.BIND_AUTO_CREATE);
}

void unbind() {
    if (!bound) return;
    send(Message.obtain(null, UNREGISTER));
    try { ctx.unbindService(conn); } catch (RuntimeException ignored) {}
    bound = false;
    svc = null;
}
```

---

## Ba chỗ dễ sai nhất

1. **Thứ tự khi huỷ chỗ vẽ**: báo `SURFACE_GONE` trước, `surface.release()` sau. Làm ngược → bộ giải mã lỗi.
2. **Quên `b.setClassLoader(Surface.class.getClassLoader())`** ở bên nhận → ném lỗi ngay khi đọc tin.
3. **Đổi chỗ vẽ mà không xin khung hình đầy đủ** → hình vỡ / đen cho tới khung đầy đủ kế tiếp.

## Thứ tự nên làm nếu dựng từ đầu

1. Bước 1–4 và 6–8: hai app nối được, thấy trạng thái trong nhật ký.
2. Bước 11–13: thấy hình (chưa cần đúng tỉ lệ).
3. Bước 9–10: hình đúng cỡ.
4. Bước 15–16: chạm.
5. Bước 18–21: ẩn hiện, mất nối — tốn công nhất và hay lỗi nhất.

## Điều kiện chung để một app làm "bên có hình" theo cơ chế này

- Có **dịch vụ nền** nhận `Surface` từ bên ngoài (bước 2, 4, 12).
- Bộ giải mã hình **đổi được đầu ra** sang `Surface` nhận về (bước 13).
- Kết nối với điện thoại, tiếng, micro **sống trong dịch vụ nền**, không chết theo màn hình (bước 4, 18).
- Hai app **ký cùng khoá** (bước 2–3).
