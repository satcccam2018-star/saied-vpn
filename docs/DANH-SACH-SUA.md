# Danh sách sửa Car Home (chốt 25/11/2026)

**26/11: đã sửa A, giọng đọc, B, C, D, F, G, H, Sport GPU, tối ưu 2 + 3 (✅ = đã sửa + thử máy ảo, CHƯA cài lên xe, CHƯA thử khi lái).**

Nguồn: chuyến đi thử 25/11 13:43–14:21 (`~/Music/car-logs/drive-1125-1343/PHAN-TICH.md`) + trao đổi với chủ xe.
Làm xong mục nào thì đánh dấu ✅.

## Ưu tiên 1: lái xe

- ✅ **A. Nhạc không bị dừng khi có giọng đọc.**
  - Hiện tại: mỗi câu chỉ dẫn / cảnh báo tốc độ / MinAI, Car Home giành nguồn media (`holdCarAudio` / AudioBridge), làm nhạc
    Bluetooth dừng 14–22 giây. Chuyến đi có 30 lần; từ 13:59 nhạc dừng hẳn.
  - Sửa: khi nhạc của hãng đang phát → giọng đọc xin **kênh chỉ dẫn đường** của hãng (STREAM_NAVI trong qg.audio_policy,
    hãng tự hạ nhỏ nhạc) thay vì giành media. Chỉ giành media khi không có gì đang phát (tránh hãng tắt tiếng kênh media).
- ✅ **Giọng đọc chỉ dẫn / cảnh báo** (bỏ HẾT tiếng tít, chủ xe chọn) (đi cùng A):
  - **Bỏ tiếng "tít tít"** (ToneGenerator BEEP2 trong `BackGestureService.sayNext`) cho chỉ dẫn rẽ. Có thể giữ một tiếng tít
    nhẹ riêng cho cảnh báo quá tốc độ (hỏi lại chủ xe).
  - **Tải trước giọng đọc**: có tuyến thì xin máy chủ MinAI đọc sẵn các câu của chỗ rẽ kế và chỗ rẽ sau nữa (mốc 300 m,
    100 m, tại chỗ rẽ). Tới mốc (GPS quyết định như cũ) thì phát ngay tệp có sẵn. Hiện trễ 1,5–2,5 s, mạng yếu trễ
    15–20 s hoặc mất tiếng.
  - **Câu cố định lưu hẳn trong xe**: "Quá tốc độ, giới hạn 40/50/60/80…", "Rẽ trái", "Rẽ phải", "Quay đầu",
    "Đã tính lại đường", "Bạn đã đến nơi". Mất mạng vẫn đọc được.
  - **Tính lại tuyến**: lấy lộ trình mới → bỏ tiếng tuyến cũ → đọc ngay câu có sẵn ("Đã tính lại đường", hoặc "Rẽ
    trái/phải" nếu chỗ rẽ < 100 m) → tải tiếng các chỗ rẽ mới.
  - **Dọn tiếng**: xoá khi tới nơi, khi bấm ✕ dừng, khi tính lại tuyến, khi đã qua chỗ rẽ; tiếng tuyến nằm quá 24 giờ tự
    xoá. Chỉ lưu trong bộ nhớ tạm của Car Home.
- ✅ **B. Bản đồ không xoay loạn.** (Heading.java)
  - Hiện tại: bản đồ xoay theo hướng GPS; dưới ~5–8 km/h hướng gần như ngẫu nhiên; khi rẽ thì hướng báo trễ rồi nhảy.
  - Sửa: dưới ~8 km/h giữ hướng cũ; bỏ cú nhảy hướng vô lý; xoay mượt. Làm ở Car Home trước khi gửi vị trí sang app Bản đồ.
- ✅ **C. Tính lại đường ổn định hơn.** (5 lần đo, chờ 15 s, gửi hướng đã làm mượt)
  - Hiện tại: 14:03:36 lệch 69 m → tính lại → 9 giây sau lại lệch 72 m.
  - Sửa: lệch liên tục ~5 giây (3 lần đo) mới tính lại; gửi kèm hướng xe đang chạy; sau khi tính lại chờ 15 giây mới xét
    lệch tiếp.
- ✅ **D. Xoá hẳn phần tuyến đã đi qua** (chủ xe chọn xoá hẳn, không đổi màu xám).
  - Vạch xanh chỉ còn từ chỗ xe tới điểm đến.
  - Chỉ cắt khi xe nằm trên tuyến (lệch < ~30 m), chỉ cắt tiến lên (không vẽ lại khi GPS lùi); tính lại tuyến thì vẽ mới.
  - NavGuide gửi vị trí trên tuyến sang app Bản đồ.

- ✅ **F. Phóng to / thu nhỏ vẫn bám theo xe.**
  - Hiện tại: chụm 2 ngón hay xoay viên bi để phóng thì bản đồ phóng quanh chỗ đó và THÔI bám GPS. Lý do: cử chỉ chụm làm
    MapLibre bỏ chế độ bám xe, và lệnh phóng của viên bi (`animateCamera`) cũng cắt chế độ bám. Tự phóng thì dừng 15 giây.
  - Sửa: phóng (chụm hoặc viên bi) giữ xe ở tâm và vẫn bám theo (`zoomWhileTracking`, chụm lấy tâm là xe). Chỉ khi KÉO bản
    đồ mới tạm thôi bám, rồi tự về xe sau ~10 giây (hoặc chạm nút về vị trí xe). Mức phóng tay được giữ một lúc rồi tự phóng
    theo tốc độ lại.
  - Làm trong app Bản đồ (`~/Music/car-map/src/vn/carhome/map/MapHost.java`).

- ✅ **G. Bản đồ lấp kín khoảng trống phía dưới, vẫn bo tròn 4 góc.**
  - Hiện tại: khung bản đồ ở kiểu 5 là y 110 → 660 (`HomeView.mapRectDesign`: MY 110 + MH 550), màn hình cao 720 → còn
    trống ~60 px dưới bản đồ.
  - Sửa: kéo mép dưới khung bản đồ xuống gần sát đáy màn hình (chừa một khe nhỏ cho góc bo tròn vẫn thấy rõ), 4 góc giữ bo
    tròn như cũ. Chụp màn hình trước/sau cho chủ xe duyệt khe chừa ở đáy. Kiểm tra cả các kiểu màn hình chính khác.

- ✅ **H. Khung CarPlay bo tròn cả 4 góc** (khe 16 px, CarPlay 800×634) (đồng bộ với bản đồ ở mục G).
  - Hiện tại: khung CarPlay sát mép phải + mép dưới, chỉ bo góc trên-trái (`CarPlayPanel` outline mở rộng ra ngoài,
    `HomeView.drawCarPlayBacking` cũng vậy).
  - Sửa: bo đủ 4 góc với cùng bán kính. Chừa một khe nhỏ ở mép phải và mép dưới (cùng khe với bản đồ ở mục G) để góc bo
    thấy rõ; báo lại cỡ khung mới gửi hộp CPC200. Chụp màn hình trước/sau cho chủ xe duyệt.

## Ưu tiên 2: điều tra

- **Ảnh bìa nhạc Bluetooth**: bộ Bluetooth của hãng có nhận ảnh bìa (AvrcpControllerCoverArt / BIP) nhưng Car Home chưa
  lấy được. Ảnh bìa CarPlay: app CarPlay đã có nhật ký "ảnh bìa từ hộp" — cần chạy CarPlay trên xe để xem hộp có gửi không.
- **App Xe của hãng bị tắt 5 giây sau khi mở** (14:09:40, `com.qinggan.app.vehicle ... has died`), không có báo lỗi sập.
  Không phải do thiếu RAM (xe còn ~734 MB dùng được).
- **Mất nối Mac ↔ xe 13:46–13:58** lúc đi (không có dữ liệu đoạn này).
- **I. Cảm biến lùi đo cm?** VehicleService của hãng có khoảng cách từng mắt cảm biến (LeftRear / LeftRearMiddle /
  RightMiddleRear / RightRear / LeftFront / RightFront `SersorDistance`) và mức theo vùng (<40 cm, 40–100, 100–150).
  Cần thử trên xe (chỉ đọc): vào số lùi, đứng cách tường ~1 m rồi ~50 cm, đọc giá trị, so thước. Nếu đúng cm → có thể hiện
  số cm khi lùi (KHÔNG che camera 360, chỉ làm khi chủ xe đồng ý).
- **J. Dòng chữ Trung Quốc trên camera 360.** Do `dls_reverse_svr` của hãng vẽ, ở lớp trên cùng (che cả viên RAM / Wi-Fi của
  Car Home) → nhiều khả năng Car Home KHÔNG che / dịch được; xoá thật thì phải sửa /system (CẤM). Cần thử (chỉ đọc): vào số
  lùi khi đỗ, đọc danh sách lớp hình (SurfaceFlinger) + chụp màn hình để đọc dòng chữ, rồi chủ xe quyết.

## Tối ưu (chờ duyệt, xem `TOI-UU-DE-DUYET.md`)

- Đã làm: chữ tên bài chạy 1 lượt / 60 giây, nhạc dừng thì đứng.
- ✅ 26/11: **2** (nhạc theo sự kiện, không hỏi mỗi giây), **3** (gom sự kiện cửa sổ 150 ms, quét 1 lượt), **4** (Sport vẽ GPU).
- ✅ Thanh thời gian: kiểm tra lại thì đã chỉ vẽ khi số giây đổi và dừng khi nhạc dừng (không cần sửa).
- Lỗi phát hiện khi thử 26/11 và đã sửa: cửa sổ màn hình ảo của app Bản đồ giành tiêu điểm nhập của Car Home (màn chào Sport
  không chạy, phím có thể đi nhầm) → đặt FLAG_NOT_FOCUSABLE.
- (cũ) Đề xuất làm trước: **2** (ảnh bìa lấy mỗi giây), **3** (dịch vụ nền hỏi cửa sổ dồn dập), **4** (màn chào Sport: bỏ lớp
  vẽ phần mềm, vẽ chữ + bóng bằng GPU — chủ xe đồng ý hướng này 25/11).
- **13 (nén lại video Sport): BỎ** — chủ xe muốn giữ nguyên video 60 khung/giây cho mượt.
- Thanh thời gian bài hát: chỉ vẽ lại khi số phút:giây đổi, ngừng khi nhạc dừng.

## Nhật ký xe (25/11, chủ xe yêu cầu) — Car Home 0.4 ✅ thử máy ảo, CHƯA cài xe
- Cài đặt → thẻ "Nhật ký": công tắc "Ghi nhật ký xe" (mặc định tắt), nút Đánh dấu lúc này / Gửi lên máy chủ / Xoá (chạm 2 lần).
- Ghi logcat mọi app (READ_LOGS, khoá platform) 7×4 MB xoay vòng + snap.txt mỗi phút (RAM, nhiệt CPU, mạng, Bluetooth, app
  trước, tốc độ, số, top CPU). Tự chạy lại khi Car Home khởi động lại (ghi tiếp, không chép lặp).
- Gửi: làm sạch toạ độ / NMEA / polyline / số điện thoại / MAC / mã → gzip → POST {gốc MinAI}/carlog (mã xe). Máy chủ trả mã.
- Chờ Windows làm POST /minai/v1/carlog (đặc tả đã gửi 25/11 tối).
- Sau này có thể thêm: đánh dấu bằng giọng nói / phím vô lăng (đang phải mở Cài đặt).
- Giới hạn ~30 MB chỉ giữ ~25–30 phút gần nhất trên xe (log xe ~0,8–1 MB/phút, CanBusService ~40%). Đề xuất lọc log rác +
  nâng ~100 MB để giữ 2–3 giờ: chủ xe chọn ĐỂ NHƯ CŨ (25/11). Đi thử lâu thì gửi giữa chừng.

## Khác

- Công tắc **tắt hẳn CarPlay** trong Cài đặt → Tính năng (chủ xe chưa trả lời).
- **E. App CarPlay nghỉ khi không cắm hộp**: bỏ (chỉ ~4 MB, không đáng).
- **Loa chỉ phát ở ghế lái khi có cuộc gọi**: làm sau, chủ xe thử tay trước (Cài đặt → Âm thanh → 音量平衡).

## Chờ cài lên xe (đã dựng, đã thử máy ảo)

CarPlay → Bản đồ (`~/Music/car-map/Map.apk`) → Car Home. Bản đang trên xe đã cất trên Mac.
Máy chủ: ✅ đã có module trên minai.shoptq.vn/carhome/apps/ (25/11 17:30, Mac tự tải kiểm: khớp).
Máy chủ lần 2 (25/11 17:54, Car Home 0.3 + Cửa hàng): ✅ Mac kiểm mã băm khớp; app Cửa hàng trên máy ảo đọc danh mục thật,
bấm "Cập nhật" Car Home 0.2 → 0.3 cài thẳng thành công + tự bật Trợ năng. (Bản đồ thật là ARM, chỉ thử được trên xe.)

## Bản đồ 1.1 (vc 2) — né màn hình số 1 (25/11 22:20) ✅ thử máy ảo, CHƯA cài xe
- Lỗi trên xe: ô bản đồ bị app hãng com.qinggan.qingcastdisplay che bằng "请连接手机" — nó chèn màn chiếu lên MỌI màn hình
  mang số 1; màn hình ảo của Bản đồ là màn hình phụ đầu tiên từ lúc khởi động nên nhận số 1. Không do Cửa hàng/root.
- Sửa (MapHost.skipDisplayOne): mỗi tiến trình tạo màn hình ảo mồi 1×1 rồi nhả ngay → bản đồ lấy số ≥2. Không đụng hệ thống.
- Máy ảo sau khởi động lạnh: mồi số 1, bản đồ số 2, sẵn sàng 681 ms.
- Tệp: car-map/Map.apk (chỉ armeabi-v7a, sha 1a618c89…, 4 032 625 byte), car-apps/cua-hang/Map.apk + catalog.json (map version 2).
  Sao lưu: car-map/backup/Map-v1-*.apk (bản đang trên xe, sha 6f2e4d7d).

## 5 yêu cầu chủ xe (25/11 tối, gửi qua Windows) — ✅ thử máy ảo, CHƯA cài xe, CHƯA đưa lên máy chủ
1. Cửa hàng 2.1 (vc 3): thẻ "Đã cài" — liệt kê app người dùng cài (bỏ app có cờ SYSTEM/UPDATED_SYSTEM), nút Mở + Gỡ
   (chạm 2 lần trong 3 giây). Gỡ bằng PackageInstaller.uninstall, quyền DELETE_PACKAGES (khoá platform → gỡ thẳng).
   Không tự gỡ Cửa hàng; app hệ thống bị chặn cả trong Installer.uninstall. Máy ảo: DELETE_SUCCEEDED.
2. Hiệu ứng cài (Widgets.java): vòng tiến độ chuyển màu quanh biểu tượng (theo %, quay đều lúc kiểm/cài, xong khép vòng +
   huy hiệu ✓ nảy), nút thành thanh tiến độ có vệt sáng; app chưa cài có biểu tượng chữ cái trên nền chuyển màu.
3. Mũi tên Apple Maps (CarPlay) chưa giữa: chủ xe bảo KHÔNG cần chỉnh DPI nữa → bỏ.
4. Car Home 0.5 (vc 5): kiểu có xe — CarPlay sang TRÁI (16..816, mép trên dưới nút Ứng dụng), Bản đồ sang PHẢI (chỗ lưới ô),
   xe + đồng hồ + thanh nhạc nhỏ ở giữa; CarPlay bật mà không bật bản đồ thì lưới ô vẫn ở phải. Kiểu "Hai nửa" giữ như cũ.
   Khung CarPlay đổi cỡ 800×634 → 800×606: app CarPlay lưu cỡ mới, dùng từ lần nối CarPlay sau.
5. Menu Ứng dụng 2 trang: "Car Home" (CarPlay, app vn.carhome.*, Âm lượng app, Máy chủ MinAI, rồi app cài thêm) |
   "Hệ thống xe" (Wi-Fi, Ngày & giờ, app hãng, Trợ năng). Nút trang trên cùng + vuốt ngang, nhớ trang.
- Tệp: car-apps/cua-hang/CarHome.apk (sha 03a72e76…, 4 478 885) + Store.apk (sha 2162e949…, 33 260) + catalog.json (carhome 5,
  store 3, map 2). Sao lưu: car-home-launcher/backup/carhome-*-0.4-truoc-doi-cho-carplay.apk, car-store/backup/.

## Kéo đổi cỡ CarPlay 3 nấc (25/11 23:15) — Car Home 0.6 (vc 6) + CarPlay 0.2 (vc 2) ✅ máy ảo, CHƯA cài xe/máy chủ
- Tay nắm trắng ở mép phải khung CarPlay (kiểu có xe, CarPlay bên trái). Kéo: khung mờ màu nhấn + tên nấc (Nhỏ / Vừa /
  Toàn màn hình) trượt mượt tới nấc gần ngón tay. Thả: màn mờ + khung mới tô kín + vòng loading 2 cung (xoay View trên lớp
  phần cứng, không vẽ lại mỗi khung) tới khi CarPlay hiện lại ĐÚNG cỡ mới (CarPlayPanel.showingPanelSize), quá 25 giây thì thôi.
- Nấc: Nhỏ 800×606 (xe + đồng hồ giữa); Vừa tới sát cột phải 1284×606 (cột phải: bản đồ thu ngắn + thanh nhạc nhỏ, hoặc
  hộp nhạc lớn khi tắt bản đồ); Toàn màn hình 1888×606 (bản đồ huỷ cho nhẹ). Mép trên giữ dưới nút Ứng dụng. Nhớ nấc (cp_snap).
- CarPlay 0.2: PANEL đổi cỡ lúc ĐANG chiếu → đóng hộp, báo ST_READY "Đang đổi cỡ" (không ST_NO_BOX để Car Home không đóng
  khung), mở lại → iPhone nối lại vài giây. Demo nhả Surface khi dừng (lỗi "already connected").
- Bản đồ đang hiện mà khung đổi cỡ: Car Home dựng lại bản đồ (app Bản đồ không vẽ lại khi màn hình ảo resize).
- CHƯA đo 60 khung/giây trên xe (máy ảo vẽ bằng CPU, số đo không có nghĩa) → đo bằng dumpsys gfxinfo khi cài xe.
- Tệp: cua-hang/CarHome.apk (0.6, sha a963a0b4…, 4 487 077) + CarPlay.apk (0.2, sha 1634636f…, 45 616); catalog carhome 6, carplay 2.

## Nút ✕ tắt CarPlay / Bản đồ (25/11 23:30) — Car Home 0.7 (vc 7) + CarPlay 0.3 (vc 3) ✅ máy ảo, CHƯA cài xe/máy chủ
- Chạm đâu trên màn hình → hiện ✕ (tròn tối, viền trắng) ở góc TRÊN PHẢI khung CarPlay và góc TRÊN TRÁI khung bản đồ
  (góc phải là nút Tối/Sáng của bản đồ); 3,5 giây không chạm thì mờ đi. Chạm ✕: đóng khung CarPlay / tắt bản đồ. Lượt chạm
  làm hiện ✕ vẫn đi xuống CarPlay / màn hình như thường. (CarPlayResizer: poke/xAlpha/drawX).
- CarPlay 0.3: chỉ sửa CHẾ ĐỘ THỬ (dịch vụ nhả Surface cũ khi Car Home bỏ chỗ vẽ, chỉ khi không có hộp) — hộp thật không đổi.
- Lưu ý: máy chủ Windows đã giữ Car Home 0.6 (a963a0b4, chưa có ✕) + CarPlay 0.2 (1634636f). Bản mới: CarHome 656dc9bf…,
  CarPlay 9a93bbed… (catalog Mac: carhome 7, carplay 3).

## Ô YouTube thay ô Bản đồ (25/11 24:00, chủ xe chọn cách 2) — Car Home 0.8 (vc 8) + app YouTube 0.1 ✅ máy ảo, CHƯA cài xe/máy chủ
- App mới ~/Music/car-youtube (vn.carhome.youtube, khoá platform, 5,6 MB, không thư viện native): NewPipeExtractor v0.27.1
  + desugar_jdk_libs_nio (như app NewPipe) + Media3 ExoPlayer/Session 1.4.1. Vẽ vào khung Car Home qua màn hình ảo (như Bản đồ,
  có né màn hình số 1); khung đổi cỡ → dựng lại giao diện, video chạy tiếp (Player sống riêng).
- Giao diện ô: thanh tìm (mở hộp gõ chữ trên màn hình chính — bàn phím không lên màn hình ảo), Thịnh hành / Nhạc / Lịch sử,
  danh sách thẻ ảnh bìa; màn phát: video 16:9, lùi/tới 10 giây, phát/dừng, bài sau, thanh tiến độ kéo được, "Tiếp theo";
  hết bài tự phát bài sau; ✕ trong ô (Car Home không vẽ ✕ đè). Tối đa 720p H.264. Bỏ phát trực tiếp.
- Xe chạy > 5 km/h (Car Home gửi tốc độ mỗi giây) → ẩn hình, chỉ phát tiếng (an toàn). Car Home bị che → tiếng vẫn phát.
- MediaSession: thẻ nhạc Car Home hiện bài YouTube + nút; phím vô lăng / media điều khiển được.
- YouTube bỏ trang "Thịnh hành" chung (lỗi "Could not get Trending name") → Thịnh hành = trang phim/chương trình, thiếu thì tìm
  "thịnh hành việt nam"; Nhạc: trang trending_music không hỗ trợ VN → tìm "nhạc việt mới nhất".
- Car Home: SidePanel (MapPanel | YtPanel), prefs "side_panel" (mặc định youtube), ô 0 "YouTube" + Icons.YOUTUBE; MinAI tìm
  đường không mở ô (thẻ dẫn đường + đồng hồ vẫn chạy). Quyền vn.carhome.youtube.permission.LINK khai báo cả ở Car Home.
- Danh mục cần THÊM mục "youtube" (Windows): sha 513e8e16…, 5 634 659 B, url …/carhome/apps/YouTube.apk. Car Home 0.8 sha 5a3afe42….
- Lưu ý: NewPipeExtractor GPL-3; YouTube đổi cách chặn thì phải cập nhật thư viện (gửi bản mới qua Cửa hàng).

## Ô YouTube: 60 km/h, kéo 3 nấc, toàn màn hình tràn viền (26/11 01:00) — Car Home 0.9 (vc 9) + YouTube 0.2 (vc 2) ✅ máy ảo, CHƯA cài xe/máy chủ
- Ngưỡng an toàn 60 km/h (Link.SAFE_KMH): quá 60 → hình mờ dần (0,4 s), phủ ảnh bìa nhoè + chữ "Car Home" mờ + "Xe đang chạy trên
  60 km/h · chỉ phát tiếng"; tiếng vẫn phát, nút phát/dừng vẫn dùng được. Thử máy ảo: MINAI state speedtest --ei speed 80.
- Kéo tay nắm mép phải ô YouTube (khi CarPlay đóng, ô bên trái): Nhỏ (chỗ cũ) / Vừa (tới sát lưới ô, 16..TX-20) / Toàn màn hình.
  Đổi nấc tức thì (không màn chờ). Tay nắm dùng chung CarPlayResizer: ưu tiên YouTube toàn màn hình > CarPlay trái > YouTube trái.
- Toàn màn hình = TRÀN VIỀN cả 1920×720 (không khe, không bo góc), nằm TRÊN CarPlay (mapHost.bringToFront; thoát thì trả thứ tự
  bản đồ < thẻ dẫn đường < CarPlay < tay nắm < hiệu ứng bung). Nút ⛶ trên video (góc trên phải; toàn màn hình thì hàng nút hạ
  70 px khỏi dòng giờ của hãng). Không nhớ toàn màn hình khi mở lại (nhớ nấc Nhỏ/Vừa: prefs yt_snap).
- App YouTube: ô rộng → video chiếm cả ô (ẩn tên + "Tiếp theo"), danh sách 2–3 cột (GridView). Đổi cỡ: tạo MÀN HÌNH ẢO MỚI (resize
  màn hình cũ làm Presentation bị đóng lặp vô hạn "display metrics have changed").
- Tệp: cua-hang/CarHome.apk 0.9 (sha 7754e5c6…, 4 491 173) + YouTube.apk 0.2 (sha 5292848e…, 5 634 659); catalog carhome 9, youtube 2.

## Danh sách phát theo giọng MinAI + lớp phủ "Car Home" to (26/11 01:15) — Car Home 0.10 (vc 10) + YouTube 0.3 (vc 3) ✅ máy ảo, CHƯA cài xe/máy chủ
- MinAI "phát A xong phát B (xong C)": máy chủ trả nhiều play_youtube → Car Home (YtPanel.usable) gửi cả danh sách cho app YouTube
  (Link.VOICE) thay vì SmartTube. App tìm từng bài (bài đầu phát ngay), nối vào hàng chờ; trả câu báo (Link.SAY) → thanh MinAI hiện
  "Đang phát A, xong sẽ phát B." "Hết bài này / sau bài này phát C" (after_current) → chèn C ngay sau bài đang phát.
  Mỗi lệnh "phát …" mới = danh sách phát MỚI; lệnh "hết bài này" nối vào; không lặp bài. Lưu ở mục "Danh sách phát" (nút mới).
  Car Home đang hiện → tự mở ô YouTube; đang ở app khác → app YouTube phát nền (nối riêng, không kéo màn hình về). Chưa cài app
  YouTube / để ô Bản đồ → vẫn SmartTube + SongQueue như cũ. Thử máy ảo: MINAI state ytvoice --es q "A|B" [--ez after true].
- Màn phát ô rộng (nấc vừa): video trái (≤70%), cột "Danh sách phát · tiếp theo" phải. Toàn màn hình: dòng "Tiếp theo: …" trên
  thanh tiến độ. Bài đang phát viền đỏ trong mọi danh sách. Video GIỮ TỈ LỆ (trước bị kéo giãn ở ô không 16:9).
- Lớp phủ > 60 km/h: chữ "Car Home" to (~17% chiều cao video, tối đa 84 px) đặt cao (~10%), chú thích ngay dưới, cả hai nằm
  trên hàng nút giữa (trước bị nút tạm dừng đè).
- Mạng: OkHttp connect 8 s / call 25 s + thử lại 1 lần khi lấy luồng (máy ảo từng treo ở bước mở kết nối).
- Tệp: cua-hang/CarHome.apk 0.10 (sha 96f748c9…, 4 491 173) + YouTube.apk 0.3 (sha db610507…, 5 638 755); catalog carhome 10, youtube 3.

## Viên bi vô lăng + cột nút to + KHUNG XANH dùng chung (26/11 01:45) — Car Home 0.11 (vc 11) + YouTube 0.4 (vc 4) ✅ máy ảo, CHƯA cài xe/máy chủ
- KHUNG XANH = FocusRing (Car Home vn.carhome.launcher.FocusRing, bản sao y hệt ở app YouTube): viền 3 dp màu nhấn theme
  (mặc định 0xFF5ED2F2), quầng 6 dp mờ 25 %, nằm ngoài mục 3 dp, bo góc = mục + 3 dp. draw(Canvas…) / background(…).
  Dùng lại ở mọi chỗ điều khiển bằng viên bi. Car Home gửi màu nhấn theme sang app YouTube (SHOW "accent").
- Ô YouTube nấc VỪA / TOÀN MÀN HÌNH: cột nút dọc cỡ đầu ngón tay (SideMenu, 1 View tự vẽ, 64–88 dp): Danh sách · Lùi 10 ·
  Phát/Dừng · Tới 10 · Bài sau · Toàn màn hình; trên video chỉ còn thanh tiến độ. Nấc NHỎ giữ nút cũ.
  Bố cục nấc vừa: [cột nút][video][Danh sách phát · tiếp theo]; toàn màn hình: [cột nút][video].
- Viên bi (RemoteMode, mã hãng): khi ô YouTube to + Car Home đang hiện (MainActivity.updateYtRemote → ytEligible):
  ĐẨY TRÁI (PREV 4) = vào menu nhanh, khung xanh ở nút Phát; LĂN (VOL_UP 2 / VOL_DOWN 1) = lên / xuống; ĐẨY PHẢI (NEXT 3) =
  sang danh sách; TRÁI = về cột nút; OK (5/48/256) = bấm; TỪ CHỐI (176) = thoát; 10 giây không bấm = thoát (bi lại chỉnh âm).
  Màn danh sách: lăn = chọn bài, trái = hàng nút Thịnh hành/Nhạc/Danh sách phát/Lịch sử. Không cần công tắc "Vô lăng
  điều khiển SmartTube" (công tắc đó giờ chỉ còn cho SmartTube / bản đồ: RemoteMode.tubeEnabled).
  CHƯA thử trên xe: chiều lăn bi (lên = VOL_UP?) và mã OK thật — đọc nhật ký CarHomeVoiceKey khi nối xe.
  Thử máy ảo: MINAI state remotepress --ei code 4|1|2|3|48|176.
- Đo máy ảo (YouTube 720p đang phát + CarPlay chế độ thử + Car Home, 26/11 01:43): RAM (PSS) YouTube ~56 MB, Car Home ~15 MB,
  CarPlay ~12 MB; máy ảo còn trống 1,4 GB. CPU máy ảo KHÔNG phản ánh xe (máy ảo giải mã video + vẽ bằng CPU: media.codec 59 %,
  YouTube 52 %, surfaceflinger 31 % trên 400 %) — trên xe giải mã phần cứng OMX.qcom → phải đo lại khi nối xe.
- Tệp: cua-hang/CarHome.apk 0.11 (sha 5be7e6b9…, 4 491 173) + YouTube.apk 0.4 (sha 39c805b6…, 5 642 851); catalog carhome 11, youtube 4.

## "Menu YouTube công thái học" — 6 nút giữa video (26/11 02:15, chủ xe chọn mẫu 2b) — YouTube 0.5 (vc 5) ✅ máy ảo, CHƯA cài xe/máy chủ
- Thay cột nút dọc: nấc VỪA / TOÀN MÀN HÌNH hiện cụm 2×3 GIỮA video (Menu6): trên Lùi 10s · Phát/Dừng (đỏ) · Tới 10s, dưới
  Danh sách · Bài sau · Toàn màn hình ("Thu nhỏ" khi đang toàn màn hình); nút có biểu tượng + chữ, bo 18 dp, tiêu đề
  "Menu YouTube công thái học" phía trên ("riutube" chủ xe gõ → hiểu là YouTube). Cỡ theo chiều cao video (to hơn ở toàn màn hình).
  Hiện khi chạm video hoặc khi viên bi vào menu; tự ẩn sau 5 giây (giữ nguyên khi đang chọn bằng viên bi). Nấc NHỎ giữ nút cũ.
  Vẽ trong lớp Controls có sẵn (không thêm View). Viên bi: lăn đi lần lượt 6 nút, OK bấm, phải → danh sách, trái → về menu.
- Nút Phát/Dừng theo "đang muốn phát" (playWhenReady) — trước bị nháy "Phát" lúc đang nạp.
- Ảnh mẫu: car-ui-designs/nut-youtube-giua/2b-vien-co-chu-bo-18.png. Tệp: cua-hang/YouTube.apk 0.5 (catalog youtube 5); Car Home vẫn 0.11.
- 26/11 02:25: tiêu đề đổi thành "Menu riutube công thái học" — "riutube" là tên chủ xe CỐ Ý đặt, giữ nguyên. YouTube 0.6 (vc 6).
- 26/11 02:20: chữ tiêu đề "Menu riutube công thái học" to gấp đôi (40 dp × hệ số cỡ), chân chữ cách hàng nút 30 dp (trước 16). YouTube 0.7 (vc 7).

## "Gửi lên xe" + MinAI / viên bi điều khiển CarPlay (26/11 02:55) — Car Home 0.12 (vc 12) + riutube/YouTube 0.8 (vc 8) ✅ máy ảo, CHƯA cài xe/máy chủ
- GỬI LÊN XE: điện thoại → POST {gốc MinAI}/send {"url"} (Bearer mã xe; Phím tắt iPhone, hướng dẫn car-apps/gui-len-xe/HUONG-DAN-PHIM-TAT-IPHONE.md)
  → Car Home (SendInbox) hỏi GET /inbox?after=<id>&wait=25 (chờ dài) → mở trong ô riutube. Chỉ nhận youtube.com / youtu.be.
  Link danh sách phát (list=, trừ "mix" RD…) → cả danh sách thành danh sách phát mới, bắt đầu ở bài v= (nếu có); link video → phát ngay.
  Máy chủ: Windows đã viết xong (id = số giây từ 01/01/2026, hộp thư trong bộ nhớ 10 phút / 20 món), CHƯA cài lên máy chủ.
  Thử máy ảo: link danh sách "Lái xe" → 14 video ✅; máy chủ giả → link tới xe ngay ✅. Phát thật bị YouTube chặn tạm IP nhà
  (SignInConfirmNotBotException) lúc thử — không phải lỗi app. Lệnh thử: MINAI state ytopen --es url "<link>".
- MinAI điều khiển CarPlay: hành động {"type":"carplay","op":open|close|home|siri|answer|reject} (đã gửi Windows thêm vào máy chủ).
  Máy chủ chỉ trả "say" thì Car Home tự nhận câu ("mở Siri", "mở/tắt CarPlay", "về màn hình chính CarPlay", "nghe máy",
  "từ chối cuộc gọi / cúp máy" — 2 câu cuối chỉ khi CarPlay đang chiếu). Siri: đóng MinAI trước để trả micro. Gửi qua
  Link.KEY của app CarPlay (không cần sửa app CarPlay). context MinAI thêm "carplay": {installed, open, streaming}.
  Nhạc CarPlay (bài sau / dừng) vẫn qua "media" như cũ. Thử: MINAI state cpcmd --es op home; cpsays --es text "mở siri".
- Viên bi vô lăng → CarPlay (chế độ "núm xoay"): khi CarPlay đang chiếu ở nấc VỪA / TOÀN MÀN HÌNH trên màn hình chính
  (ô YouTube to được ưu tiên): ĐẨY TRÁI = vào chế độ; lăn lên/xuống = núm xoay trái/phải (100/101); OK = nhấn núm (104 rồi 105);
  đẩy trái = quay lại (106); đẩy phải = màn hình chính CarPlay (200); Từ chối = thoát; 10 giây không bấm = thoát. Nấc NHỎ:
  đẩy trái vẫn là lùi bài. CHƯA thử trên xe: iPhone có hiện khung chọn theo núm không (tuỳ hộp CPC200).
- Tệp: cua-hang/CarHome.apk 0.12 (sha 3d0cfe8e…, 4 495 269) + YouTube.apk 0.8 (sha 5b88ecf0…, 5 646 947); catalog carhome 12, youtube 8.

## Sửa CarPlay đứng "Đang mở CarPlay…" + kéo to riutube khi CarPlay mở (26/11 09:45) — Car Home 0.13 (vc 13) + CarPlay 0.4 (vc 4) ✅ máy ảo, ✅ ĐÃ CÀI XE 26/11 09:46 (root, chủ xe cho cài), CHƯA lên máy chủ
- Lỗi trên xe 09:25 (đọc nhật ký): đóng khung CarPlay → Car Home báo cỡ 800×634 (tính theo kiểu "CarPlay bên phải"), mở lại →
  800×606 → hộp CPC200 khởi động lại 2 lần liên tiếp; lần 2 "ghi lỗi -1", iPhone không nối lại, khung đứng "Đang mở CarPlay…".
- Car Home (CarPlayPanel.sendPanel): CHỈ báo cỡ khung khi khung đang mở, không gửi lại cỡ đã gửi. Máy ảo: đóng / mở không còn "cỡ khung".
- App CarPlay 0.4: cỡ lệch ≤ 5 % mỗi chiều → không mở lại hộp (Car Home co hình); đổi cỡ thật → chờ 1 giây cho ổn định rồi mở lại
  MỘT lần (kéo đi kéo về thì thôi). Tự cứu: "đang chiếu" mà 15 giây không có gói hình → mở lại hộp (tối đa 2 lần / 2 phút), quá
  thì báo "CarPlay chưa có hình — rút hộp ra cắm lại, hoặc tắt/bật Wi-Fi trên iPhone" (vẫn canh, iPhone tự nối lại thì chiếu tiếp).
  Phần tự cứu chỉ thử được với hộp thật (máy ảo chạy chế độ thử, không có hộp).
- Ô riutube ở CỘT PHẢI khi CarPlay mở (chủ xe: "không thể kéo YouTube to ra nữa"): tay nắm thứ hai ở mép TRÁI ô, kéo sang trái:
  nhỏ (cột phải) → vừa (tới sát CarPlay, che xe + đồng hồ — chỉ khi CarPlay ở nấc nhỏ) → toàn màn hình; toàn màn hình thì tay nắm
  ở cách mép trái 44 dp (tránh dải vuốt Quay lại 24 dp). CarPlay kéo lên nấc vừa → ô riutube tự về nấc nhỏ. Mở CarPlay: ô về nhỏ.
  Hai tay nắm sát nhau thì lấy cái gần ngón tay hơn. Máy ảo: nhỏ→vừa→toàn màn hình→nhỏ, CarPlay vừa ✅.
- Tệp: cua-hang/CarHome.apk 0.13 (sha 305831e2…) + CarPlay.apk 0.4 (sha 37db24fc…); catalog carhome 13, carplay 4.
  Sao lưu: car-home-launcher/backup/carhome-*-0.13-*.apk, car-carplay/CarPlay-0.4-*.apk (bản 0.3 = CarPlay-0.3-sua-che-do-thu-*.apk).

## 26/11 sáng — Car Home 0.14 (vc 14) + CarPlay 0.5 (vc 5) + riutube 0.10 (vc 10) ✅ máy ảo, CHƯA cài xe / máy chủ
- CarPlay 0.5 — hai tiếng chồng nhau (nhạc iPhone qua CarPlay + riutube): iPhone phát nhạc (AU_MEDIA_START) → app CarPlay giành
  quyền phát tiếng (app khác dừng); app khác giành → gửi Tạm dừng cho iPhone; bị giành tạm thời → dừng rồi phát lại; chỉ đường
  CarPlay xin "tạm, nhỏ tiếng". Siri / cuộc gọi khi đang giữ quyền nhạc thì không xin thêm (khỏi tự dừng nhạc iPhone).
  Máy ảo: "song" → riutube dừng; riutube phát → "tạm dừng nhạc iPhone" ✅.
- TẮT HẲN CarPlay (Link POWER 9): ✕ / "tắt CarPlay" / chạm khung chưa có hình → app CarPlay đóng hộp, không tự nối lại (cả khi
  cắm lại hộp) tới khi mở khung CarPlay → iPhone thôi CarPlay, nhạc về iPhone. Nút "về xe" trong CarPlay chỉ ẩn khung.
- Danh sách phát bay lên thanh trên (DockStrip + riutube Link DOCK 107 / DOCK_HIDE 108 / UNDOCK 26 / PLAY_AT 27): ✕ cạnh "Tiếp
  theo" (ẩn khi trống) → các bài bay lên hàng ngang sau nút "Ứng dụng" (tới trước viên Wi-Fi / RAM), video cao hết ô, đúng 16:9,
  nằm giữa; chạm bài = phát; nút mũi tên xuống = bay về. Nhớ trạng thái (prefs yt/docked). Bóng bay: lớp phần cứng, chỉ đổi
  translation/scale, bài sau trễ 45 ms. RAM đo máy ảo: không đổi (Car Home 18,8 → 18,2 MB). 60 khung/giây CHƯA đo trên xe.
- riutube chậm / giật — NGUYÊN NHÂN (đo 26/11): YouTube bóp tốc độ luồng cho app "lạ" trên mạng di động: điểm phát iPhone mạng
  2,8 MB/s nhưng googlevideo 35–75 KB/s; Wi-Fi nhà 14 MB/s không bóp. App YouTube chính chủ có mã chứng nhận nên không bị.
  riutube 0.10: đủ 1 s đệm là phát; trần đệm 24 MB; tải SONG SONG 3 đoạn 1 MB (clen) + nối lại đoạn đứt; tự chọn độ nét theo
  tốc độ đo (đo từng giây), hạ giữa chừng khi đệm < 4 s mà tốc độ không đủ (không hạ khi vừa tua); lỗi tải → hạ + phát tiếp;
  lấy sẵn bài kế + nạp sẵn vào trình phát → chuyển bài liền mạch (máy ảo: bài sau mở 0,7 s thay ~7 s). Nhật ký "CarHomeYT đo:".
  CHƯA thử trên 4G thật (song song có cộng được tốc độ không). Bước sau nếu vẫn chậm: mã chứng nhận (PoToken qua WebView như app
  NewPipe). NewPipeExtractor 0.27.1 đã là bản mới nhất.
- Tệp: Car Home 0.14 (sha 5e656a4b…, 4 503 461), CarPlay 0.5 (sha 7df9aa4f…, 45 616), YouTube 0.10 (sha 19375fbb…, 5 655 139).
  Sao lưu: backup/carhome-*-0.14-*, car-carplay/CarPlay-0.5-*, car-youtube/backup/YouTube-0.10-*.

## 26/11 chiều — App Zing MP3 0.1 (vn.carhome.zing, vc 1, MỚI) + Car Home 0.15 (vc 15) ✅ máy ảo, CHƯA cài xe / máy chủ
- Chủ xe yêu cầu: "MinAI mở bài anh nhớ em của Tuấn Hưng" → MinAI hỏi "Bạn muốn mở trên Zing MP3 hay YouTube?" (đọc câu hỏi +
  2 nút "Zing MP3" / "YouTube"; đọc xong tự mở mic, nói "Zing" / "YouTube" / "thôi"). "… trên YouTube" → mở YouTube như cũ (không
  hỏi); "… trên Zing" → mở Zing luôn. Nói nhiều bài → hỏi một lần. Câu lệnh mới (có lệnh phát / dài) không bị coi là câu trả lời.
  Zing không có bài / bài cần VIP → "Zing MP3 không có bài … Mở trên YouTube nhé?" (nút Mở YouTube / Thôi, hoặc nói "có").
- Máy chủ MinAI CHƯA cần đổi: vẫn trả play_youtube; Car Home tự đọc câu nói (ZingLink.platformInCommand / answer / yesNo).
- App Zing: không có API công khai → gọi máy chủ web zingmp3.vn như trình duyệt (ký HMAC-SHA512 bằng khoá trong mã web; Zing đổi
  mã thì app tự đọc lại khoá + phiên bản từ trang web). Chỉ TIẾNG 128 kbps (320 cần VIP), không đăng nhập, chỉ gửi tên bài.
  Chọn bài: so tên bài (bỏ dấu) + ca sĩ (GIỮ dấu: Hưng ≠ Hùng), xét cả "tên của ca sĩ" lẫn cả câu là tên bài ("chúng ta của hiện
  tại"), ưu tiên bản gốc hơn remix / cover / live. Thử: chúng ta của hiện tại / em của ngày hôm qua / hãy trao cho anh sơn tùng /
  lạc trôi → đúng bản Sơn Tùng M-TP; "anh nhớ em của tuấn hưng" → Zing KHÔNG có bản của Tuấn Hưng → hỏi mở YouTube.
  Tìm + lấy link 0,4–1 s; ảnh bìa tải sau khi đã phát (60–360 ms). Màn hình đang phát (chạm thẻ nhạc Car Home lúc Zing phát):
  ảnh bìa, tên bài, thanh thời gian, nút, danh sách phát, nút "Tìm bài" (gõ khi đỗ xe).
- Âm thanh KHÔNG chồng (chủ xe dặn): Zing xin quyền phát như riutube. Máy ảo: riutube đang phát → mở Zing → riutube dừng ✅;
  Zing đang phát → mở YouTube → Zing dừng ✅; CarPlay nhận "mất quyền" ✅. MinAI thu lại không phát tiếp nguồn cũ (mediaReplaced).
  Nhạc Bluetooth của xe: app của hãng, CHƯA thử trên xe có nhường không.
- RAM Zing khi phát: ~22–33 MB (máy ảo). Máy ảo phát tiếng chậm do loa ảo (chỉ ~3 500 mẫu/giây) — không phải lỗi app.
- Thử bằng ADB (máy ảo chưa có mã xe): am broadcast -a vn.carhome.launcher.MINAI --es state fakereply --es you "…" [--es query "…"].
- Tệp: Car Home 0.15 (sha 97a313e4…, 4507557), Zing 0.1 (sha 56128924…, 3842867; cùng một APK cho máy ảo và xe).
  Sao lưu: backup/carhome-*-0.15-zing-hoi-noi-phat.apk, car-zing/backup/Zing-0.1-*.apk.

## 26/11 chiều — Car Home 0.16 (vc 16) + Zing 0.2 (vc 2) + riutube 0.11 (vc 11) ✅ máy ảo, CHƯA cài xe / máy chủ
- XEM DANH SÁCH (chủ xe yêu cầu): "cho tôi xem danh sách video / bài hát anh nhớ em của Tuấn Hưng", "tìm bài …", "xem các bài
  của …" → MinAI hỏi "Bạn muốn tìm trên Zing MP3 hay YouTube?" → HIỆN kết quả, CHƯA phát ("… trên Zing / YouTube" thì không hỏi).
  Zing: màn hình Zing thẻ "Kết quả tìm" (20 bài, ảnh nhỏ, thời lượng, VIP, hàng "Phát tất cả"); chạm / bấm bi = phát từ bài đó,
  các bài sau vào hàng chờ. YouTube: ô YouTube Car Home (nhỏ thì phóng toàn màn hình) mở trang kết quả tìm (riutube Link SEARCH 28);
  không có ô thì trang tìm SmartTube.
- TỰ BẬT VIÊN BI khi hiện danh sách (RemoteMode listPick): lăn = chọn, bấm bi = phát rồi TỰ TẮT; 10 giây không bấm / Từ chối /
  chạm hay vuốt màn hình (ô YouTube; màn hình Zing báo qua broadcast REMOTE_OFF có quyền signature) = tắt. Zing: nghiêng trái /
  phải = đổi thẻ. Viên đỏ: "Zing MP3 lăn bi: chọn bài …" / "YouTube lăn bi: chọn video · OK: phát · Từ chối: thoát".
- GẦN ĐÂY (Zing): 50 bài nghe ≥ 30 giây, mới nhất trước, không trùng, lưu trong xe. Thẻ "Gần đây" trên màn hình Zing.
  MinAI: "mở nhạc gần đây" → phát cả danh sách; "mở lại bài vừa nghe" → bài cuối; "xem danh sách (bài) nghe gần đây" → mở thẻ
  Gần đây + viên bi. Màn hình Zing ba thẻ: Kết quả tìm · Danh sách phát · Gần đây; nút "Tìm bài" giờ chỉ hiện kết quả.
- Máy ảo ✅: hỏi → "Zing" → danh sách + viên đỏ, lăn 2 lần đúng hàng, vuốt màn hình = tắt; YouTube: danh sách + khung xanh vào
  video đầu, lăn = sang video kế, bấm = phát + tắt, chạm ô = tắt; "mở nhạc gần đây" (chưa có bài) báo đúng; thẻ Gần đây mở đúng.
  CHƯA thử: ghi "Gần đây" thật (máy ảo phát tiếng quá chậm, chưa nghe đủ 30 giây), viên bi thật trên xe.
- Sửa thêm: viên bi ô YouTube tính lại "ô có to không" trước khi thoát (ô vừa mở có lúc báo sai). Zing không tự thoát khi màn
  hình Zing đang mở. Máy chủ MinAI vẫn chưa cần đổi.
- Tệp (bản cho xe): Car Home 0.16 (sha 8daaa16c…, 4 507 557), Zing 0.2 (sha 847e2b67…, 3 846 963), riutube 0.11 (sha e8cdc6cb…,
  5 655 139). Sao lưu: backup/carhome-*-0.16-*, car-zing/backup/Zing-0.2-*, car-youtube/backup/YouTube-0.11-*.
- Bổ sung (theo Windows 26/11): câu trả lời cho câu Car Home TỰ HỎI gửi kèm context "carhome_ask" (zing_or_youtube /
  open_youtube / find_zing_or_youtube) → máy chủ chỉ nhận dạng giọng, KHÔNG gọi DeepSeek, KHÔNG trừ hạn mức. Nếu chữ nghe được
  không phải câu trả lời → Car Home gửi lại như câu hỏi thường. Car Home 0.16 dựng lại: sha 9f46841a… (4 507 557).
- Bộ cửa hàng (car-apps/cua-hang, CHƯA gửi): catalog.json + CarHome 16 / CarPlay 5 / YouTube 11 / Zing 2 (mục mới "zing",
  order 4). Bản cũ sao lưu ở car-apps/cua-hang-sao-luu/1126-1648/.
- Thêm cách đọc (Windows báo): Zing = ring / rinh / dinh / zing (ring) mờ pê ba / zing em pi ba; YouTube = riu túp / riu tút / riu tu be. Car Home 0.16 dựng lại: sha 0095ff08…; bộ cửa hàng đã cập nhật.

## 26/11 chiều — Zing 0.3 (vc 3): LƯU NHẠC NGHE OFFLINE (tối đa 20 bài) + Car Home 0.16 (dựng lại) ✅ máy ảo, CHƯA cài xe / máy chủ
- Nút "Lưu" ở mỗi bài (Kết quả · Danh sách phát · Gần đây) + trên màn hình đang phát: "Lưu" → "45%" → "✓ Đã lưu". Thẻ thứ tư
  "Đã lưu n/20": chạm / bấm bi = phát, "Phát tất cả", nút Xoá (hỏi lại). Đủ 20 bài: hỏi "Xoá bài cũ nhất để lưu bài này?".
- Tệp MP3 128 kbps (~3,6 MB / bài, 20 bài ≈ 75–100 MB) + ảnh bìa trong bộ nhớ RIÊNG của app (files/offline), không ra thẻ nhớ;
  chừa ≥ 200 MB trống cho xe. Bài VIP không lưu được. Bài đã lưu LUÔN phát từ tệp (mở tức thì, không tốn 4G). Mất mạng: lệnh
  "mở bài …" tự tìm trong bài đã lưu.
- MinAI (Car Home): "lưu bài này (để nghe offline)" → lưu bài Zing đang phát; "phát nhạc offline" / "mở nhạc đã lưu" → phát các
  bài đã lưu; "xem danh sách nhạc đã lưu" → mở thẻ Đã lưu + viên bi.
- Máy ảo ✅: lưu Lạc Trôi 3 658 KB, Em Của Ngày Hôm Qua 3 634 KB (bằng MinAI); TẮT MẠNG → phát bài đã lưu từ tệp (có ảnh bìa),
  "lạc trôi của sơn tùng" khi mất mạng → tìm ra bài đã lưu; "phát nhạc offline" → 2 bài; thẻ Đã lưu + viên bi đúng.
  CHƯA kiểm: dung lượng trống thật trên xe (sẽ đọc df khi nối xe, chỉ đọc).
- Bộ cửa hàng (car-apps/cua-hang, CHƯA gửi): CarHome 16 (sha 28e8c7b1…, 4 511 653), CarPlay 5 (7df9aa4f…), YouTube 11
  (e8cdc6cb…), Zing 3 (sha 4f12d9a1…, 3 855 155). Sao lưu: backup/carhome-*-0.16-luu-offline, car-zing/backup/Zing-0.3-*.
- Catalog trên Mac đã thêm mục "tiktok" (external, com.tiktok.tv 1203071, TikTokTV.apk chỉ có trên máy chủ) cho khớp máy chủ.

## 26/11 chiều — Car Home 0.17 (vc 17): viên bi điều khiển Cho Phim TV (bản mod) ✅ máy ảo, CHƯA cài xe; KHÔNG có trong bộ cửa hàng (bộ đã gửi là 0.16)
- RemoteMode: app com.chophim.tv ở trước màn hình → nghiêng bi TRÁI vào chế độ remote TV (không cần công tắc REMOTE); lăn = lên/
  xuống, nghiêng = trái/phải, bấm bi = chọn, Từ chối = quay lại; 10 s không bấm thì thoát. Viên đỏ ghi đúng tên app + cách bấm
  bi (SmartTube cũng đổi chữ cho đúng viên bi). Chi tiết bản mod Cho Phim: car-apps/CHO-CAI-LEN-XE.md.

## 26/11 tối — Car Home 0.18 (vc 18) + riutube 0.12 (vc 12) + Zing 0.4 (vc 4) ✅ máy ảo, CHƯA cài xe / máy chủ
- Car Home 0.18 (gồm cả phần 0.17 dựng lại: AudioBridge xin nguồn media cho app phát tiếng không có MediaSession — Cho Phim câm;
  vuốt về Car Home thì buộc dừng Cho Phim): ô "Video" → ô "CarPlay" (biểu tượng mới Icons.CARPLAY), chạm hiện bảng CarPlayChoice
  "Hộp CPC200" / "DiPlay" (chọn cái này thì tắt cái kia; chưa cài DiPlay thì ô mờ). Viên Wi-Fi ↔ viên RAM đổi chỗ (RAM trái,
  Wi-Fi sát mép phải). MinAI "mở video" vẫn mở SmartTube. Sha ebc9bb85… (4 511 653).
- riutube 0.12: menu nút bấm trên video tự ẩn chắc chắn (trước chỉ ẩn nếu đúng lúc hết giờ video đang chạy; giờ 2 giây xem lại,
  hẹn ẩn ngay khi vào màn phát; đang dừng / đang chọn bằng viên bi thì giữ). Sha 34009fa8….
- Zing 0.4: phông Roboto của xe (Fonts.java, chỉ đọc /system/fonts), toàn màn hình ẩn cột trái + bố cục theo getRealMetrics;
  thêm Zing.lyric(id) (lời có giờ từng dòng: "sentences" hoặc tệp .lrc; có bài không có lời) — CHƯA có giao diện lời: 3 ảnh mẫu
  car-ui-designs/zing-loi/zing-loi-mau{1,2,3}.png đã gửi chủ xe, chờ chọn. Sha 1b6c9f31….
- Sao lưu: backup/carhome-*-0.18-*, car-youtube/backup/YouTube-0.12-*, car-zing/backup/Zing-0.4-*.
- Car Home 0.18 dựng lại (chủ xe chốt 26/11 22:40): lệnh video của MinAI CHỈ mở riutube — "mở video / mở YouTube" → lên Car Home
  và bật ô riutube (EXTRA_SHOW_YOUTUBE); "mở bài … (trên YouTube)", xem danh sách video → riutube; chưa dùng được riutube thì báo
  "Chưa mở được riutube…", KHÔNG mở SmartTube thay. SmartTube: chủ xe điều khiển bằng phím vô lăng (RemoteMode giữ nguyên), MinAI
  không mở / không tìm trên SmartTube nữa (mã playOnYouTube/openVideo/SongQueue của SmartTube còn đó nhưng không được gọi).
  Máy ảo ✅: đang ở Zing, "mở video" → Car Home + ô riutube, không khởi động SmartTube. Sha 110f9251….
- Zing 0.5 (vc 5) — LỜI BÀI HÁT kiểu karaoke (mẫu 2, chủ xe chọn 26/11): nút "Lời" cạnh chữ Zing MP3 (nhớ trạng thái); bật thì
  ảnh bìa + tên bài + nút thu nhỏ sang trái, thanh thời gian xuống đáy, danh sách ẩn; LyricsView vẽ dòng vừa hát (mờ), dòng ĐANG
  hát chữ rất to — phần đã hát đổi tím dần theo giờ TỪNG CHỮ của Zing (không có thì theo tỉ lệ thời gian dòng), 2 dòng sắp hát;
  dòng dài tự thu nhỏ. Bài không có lời: "Bài này Zing chưa có lời"; mạng lỗi: 15 giây thử lại. Bài lưu offline lưu kèm lời
  (.lyr) → xem lời không cần mạng. Car Home 0.18 dựng lại: MinAI "hiện / xem / bật lời (bài hát)", "karaoke" → bật; "tắt lời" → tắt.
  Máy ảo ✅ (Em Của Ngày Hôm Qua 108 dòng, tô màu từng chữ đúng nhịp). Sha Zing 120b7f45…, Car Home 6e8771e2….
  Ảnh: car-ui-designs/zing-loi/ (3 mẫu + ảnh chạy thật). Sao lưu: car-zing/backup/Zing-0.5-*, backup/carhome-*-0.18-lenh-loi-bai-hat.apk.

## 26/11 đêm — đợt 2 (chủ xe duyệt): Zing 0.6, Cho Phim 2.0 mod + Roboto, CarPlay 0.6, Car Home 0.18 dựng lại ✅ máy ảo, CHƯA cài xe
- Zing 0.6: MENU TÌM KIẾM làm lại — bảng phủ màn hình (thay hộp thoại Android): ô gõ lớn, nút "Tìm" to, phím Tìm trên bàn phím,
  hàng "Đã tìm gần đây" (10 từ khoá, chạm là tìm lại) ngay dưới ô gõ; né viên RAM / Wi-Fi; Back = đóng. Kết quả ở thẻ "Kết quả".
- Cho Phim 2.0.0 mod bản Roboto (car-apps/chophim/va-phong2.py + lớp carhome/F): MỌI phông app xin của hệ thống đổi sang Roboto
  có sẵn trong xe (sửa chữ có dấu bị giãn + lỗi phông rỗng): 6 chỗ ép kiểu, 13 chỗ tạo phông, 6 chỗ phông mặc định. Máy ảo ✅
  (vào tới màn phát phim). Chữ đẹp hay chưa phải xem trên xe (máy ảo không có lỗi phông).
- DiPlay: đổi biểu tượng / chữ BYD → Car Home bằng CÀI ĐẶT CÓ SẴN của DiPlay (không mod) — xem car-apps/CHO-CAI-LEN-XE.md.
- Nhúng DiPlay bằng CỬA SỔ NỔI — thử máy ảo ✅: `settings put global enable_freeform_support 1` (+ force_resizable_activities 1),
  KHỞI ĐỘNG LẠI, rồi `am start --stack 2 -n com.shihab.diplay/…DiPlayActivity` + `am task resize <id> 16 98 1300 704` → DiPlay nằm
  đúng khung CarPlay. Có THANH TIÊU ĐỀ nhỏ (nút phóng to / đóng) trên đầu cửa sổ. Chưa làm phần Car Home tự mở / đổi cỡ / đóng
  (cần quyết: bật cài đặt + khởi động lại màn hình xe).
- THU PHÓNG BẢN ĐỒ CARPLAY (hộp CPC200) bằng viên bi: CarPlay 0.6 (vc 6) thêm Link ZOOM 10 + gói đa chạm 0x17 (theo
  node-carplay) — cách 2 mở / chụm 2 ngón (mặc định), cách 1 chạm đúp / chạm 2 ngón; Car Home 0.18: trong chế độ núm CarPlay,
  nghiêng PHẢI = vào / ra "thu phóng bản đồ" (lăn lên phóng to, lăn xuống thu nhỏ; viên đỏ đổi chữ); "màn hình chính CarPlay"
  nói với MinAI. Thử trên xe: `am broadcast -a vn.carhome.launcher.MINAI --es state cpzoom --ei dir 1 --ei method 2` (đổi
  method 1/2; chọn cách chạy tốt → prefs carhome/cp_zoom_method). CHƯA thử với hộp thật (máy ảo không có hộp).

## 0.19 (2026-11-27) — rà vòng lặp, xung đột, tối ưu hiệu ứng (chưa cài lên xe, mới thử máy ảo)

Bản sao lưu trước khi sửa: `backup/CarHome-0.18-truoc-ra-vong-lap-*.apk`, `backup/src-0.18-truoc-ra-vong-lap-*.tgz`. Bản mới: `backup/CarHome-0.19-ra-vong-lap-xung-dot.apk`.

### Vòng lặp đã sửa
1. MinAI tự mở mic hỏi lại vô hạn khi trong xe có tiếng ồn → tối đa 2 lượt liền nhau (`BackGestureService.handleReply`, `autoFollow`).
2. Dẫn đường đọc "Bạn đã đi lệch tuyến" mỗi 20 giây mãi khi không tính lại được → chỉ đọc lần đầu, giãn 20/40/80/160/300 giây (`NavGuide.reroute`).
3. Mỗi giây đọc giao diện app đang mở khi có biển tốc độ → dùng `MainActivity.clockAnchor()` + nhớ kết quả (`SpeedLimitWatcher.placeSign`, `foregroundPackage`).
4. GPS USB quay vòng không nghỉ khi cổng lỗi (100 % một nhân) → 3 lỗi tức thì liền nhau thì đóng, nghỉ 1 giây, mở lại; chặn 2 luồng đọc song song (`UsbGps`).
5. Tạm dừng Car Home mà không có màn hình chính khác → màn hình nháy đen liên tục → ở lại Car Home / không cho tạm dừng (`MainActivity.forwardIfPaused`, `CarHomePause.toggle`).
6. Nhật ký xe: tắt đúng lúc đang chụp thì sập; bấm Xoá thì 2 chuỗi chụp chạy song song (`CarLog`).
7. Vòng xoay "đang đổi cỡ CarPlay" chạy mồ côi mãi (`CarPlayResizer.startLoading`).
8. App điện thoại của hãng bị khởi động lại mỗi phút không giới hạn → tối đa 3 lần liền (`CallWatchdog`).

### Xung đột đã sửa
1. "Mở bài … trên YouTube": nguồn cũ tự phát lại, giành tiếng với riutube → riutube báo "Đang phát" thì bỏ nguồn cũ (`ytReply`).
2. Câu hỏi "Zing MP3 hay YouTube?": nhạc phát đè lên câu hỏi → giữ nhạc dừng trước khi hỏi (`ask`). Không đọc được câu hỏi thì giữ 2 nút trên màn hình.
3. Trả lời cũ của máy chủ về sau khi đã nói câu mới → bỏ (`MinAiBar.session()`).
4. Bấm nói tiếp / chạm tắt / chạm nút / gọi Siri mà giọng MinAI vẫn đọc (mic thu chính giọng MinAI) → dừng giọng (`MinAiBar.Listener.onInterrupt`).
5. MinAI và câu đọc ngắn (dẫn đường, quá tốc độ) dùng chung một cờ giữ nguồn → mỗi bên giữ riêng; câu đọc ngắn chờ MinAI nghe xong (`AudioBridge.holdForAssistant(who, on)`, `sayNext`).
6. Lời nhắc không có giọng (mất mạng) làm nhạc im tới 2 phút → nhả nhạc sau 1,5 giây.
7. Có cuộc gọi mà đang ở chế độ viên bi: nút Từ chối bị nuốt → nhả mọi phím khi có cuộc gọi; phím giọng nói không mở MinAI trong cuộc gọi (`CallWatchdog.inCall`).
8. Tắt công tắc "MinAI bằng phím giọng nói" nhưng phím vẫn bị nuốt → trả phím về hãng (`VoiceKey`).
9. Danh sách Zing đã không còn trước màn hình mà viên bi vẫn chọn bài → tắt chế độ (`RemoteMode`).
10. Câu hỏi bị bỏ (hết giờ / chạm tắt) mà câu nói sau vẫn bị coi là câu trả lời → xoá câu hỏi đang chờ.
11. MinAI xong thì trả nguồn media rồi xin lại ngay (tiếng video hụt) → giữ nguyên nguồn của app đang tạm dừng (`assistantOnly`).
12. App không có phiên phát (Cho Phim…) giành lại nguồn sau khi chủ xe chuyển Radio / Bluetooth → nhường tới khi app đó thôi phát / lên trước màn hình (`rawYield`).
13. Bảng đa nhiệm không tự đóng khi đổi app / bảng hãng mở → tự đóng (`winScan`).
14. Tạm dừng Car Home: bỏ tuyến dẫn đường, trả kênh chỉ dẫn và nguồn MinAI (`stopUi`, `AudioBridge.destroy`).
15. `onDestroy` dọn đủ như `stopUi` (biển tốc độ, GPS, hẹn giờ cũ).

### Tối ưu hiệu ứng (hình vẽ ra giữ nguyên)
1. Icon: nhớ Path đã đổi sang điểm ảnh khi icon đứng yên → GPU dùng lại ảnh đã tô thay vì tô lại mỗi khung (`Icons.path`).
2. Nút phát / bài trước / bài sau, vòng nét đứt kiểu Sân khấu: không dựng lại mỗi khung (`HomeView`).
3. Giờ hiệu ứng lấy theo khung hình (`getDrawingTime`) → chữ chạy đều; hiện dần bắt đầu từ khung đầu thật sự vẽ.
4. Lớp mờ lúc hiện dần dài thêm theo quãng trượt → hết bị cắt phẳng mép dưới ô (đẹp hơn trước).
5. Ảnh nền đánh dấu đặc (GPU khỏi trộn màu cả màn hình); bảng chọn CarPlay mờ vào bằng lớp GPU; thu hồi bộ nhớ chạy ở luồng phụ; nhớ mối nối dịch vụ xe (`CarInfo`).

### Chưa làm (cần đo trên xe / cần duyệt)
- Tách dải tên bài chạy chữ thành View riêng (lợi lớn nhất khi tên bài dài, sửa nhiều chỗ).
- Quét cửa sổ và đọc dữ liệu xe ở luồng phụ; ẩn màn hình chính dưới video chào Sport.
- Nhóm có khác hình rất nhẹ: bo góc ảnh bìa bằng shader, icon bung bằng scale, `withLayer` cho menu Ứng dụng.
- Câu đọc ngắn chưa hạ nhỏ nhạc khi nguồn là riutube / Zing / SmartTube; tạm dừng Car Home chưa bật lại trợ lý giọng nói của hãng.

## 0.20 (2026-11-27) — chọn màu xe (sha 7dbf5273, chưa cài lên xe)
- 3 ô màu (trắng / đen bóng / đỏ thẫm) ở góc trên trái ảnh xe trên màn hình chính; chạm là đổi ảnh xe, nhớ lựa chọn (prefs `car_color`). Chỉ giữ 1 ảnh trong RAM.
- Ảnh đen, đỏ cắt từ ảnh chủ xe gửi (`car-ui-designs/xe-mau/hai-xe-chu-xe-gui.png`, công cụ `Cat.java`) → `res/drawable-nodpi/u5plus_den.png`, `u5plus_do.png` (640×293).

## 0.21 (2026-11-27) — bảng màu xe chỉ hiện khi ấn giữ (sha 923f9431, chưa cài lên xe)
- Chủ xe chốt: bình thường không có ô màu; ấn giữ vào xe → hiện 3 ô; chạm ô = đổi màu (bảng vẫn mở); chạm chỗ khác = ẩn (lần chạm đó không làm việc khác); màu được lưu.

## 0.22 (2026-11-27) — hiệu ứng quét màu xe (sha 56526681, chưa cài lên xe)
- Chạm ô màu: màu mới quét từ đầu xe (trái) về đuôi xe (phải) trong 1 giây, mép mềm + vệt sáng, vẽ theo nhịp màn hình (`HomeView.drawCarWipe`). Máy ảo chỉ đạt ~10 khung/giây (vẽ bằng phần mềm) — PHẢI đo trên xe xem có đủ 60.

## 0.23 (2026-11-27) — nạp sẵn ảnh màu xe (sha 031ce06e, chưa cài lên xe)
- Mở bảng màu (ấn giữ xe) là nạp sẵn 2 ảnh màu còn lại + bóng phản chiếu ở luồng phụ, gọi prepareToDraw; chạm ô màu thì hiệu ứng quét chạy ngay. Đóng bảng thì bỏ (~1,5 MB).

## 0.24 (2026-11-27) — đèn pha trên hình theo đèn pha thật (sha c03bf313, chưa cài lên xe)
- Màn hình chính đang hiện thì mỗi giây đọc đèn pha ở luồng phụ (`CarInfo.headlightsOn`: qg.carsignal lệnh 40 getHeadLampStatus, dự phòng qg.canbus lệnh 5 trường headLight). Đổi trạng thái → quầng đèn trên hình sáng / tắt dần 1 giây theo nhịp màn hình (`HomeView.lightLevel`).
- CHƯA xác nhận tín hiệu trên xe: xem nhật ký `CarHomeLights` (in carsignal=…, canbus=…) khi bật / tắt đèn. Thử không cần xe: `am broadcast -a vn.carhome.launcher.MINAI --es state lights --ei on 1|0|-1`.

## 0.25 (2026-11-27) — luồng đèn pha chiếu ra phía trước (sha d779a8b2, chưa cài lên xe)
- Mỗi đèn một chùm hình nón (4 lớp lồng nhau cho mép mềm) toả về phía đầu xe, vẽ sau thân xe, sáng / tắt dần cùng quầng đèn trong 1 giây (`HomeView.drawBeams`). Chùm sáng lướt qua cả thẻ nhạc bên trái.

## 0.30 (2026-11-28) — CarPlay của DiPlay NẰM TRONG khung CarPlay của Car Home (thử máy ảo ✅, chưa cài lên xe) — ĐÃ GỠ
> **ĐÃ GỠ 28/11 11:10 (chủ xe yêu cầu trả về 0.29).** Mã phần này không còn trong src/. Lý do: thử máy ảo ra 5 lỗi (chạm Car Home là CarPlay bị che, khe hở cầu chạm làm treo, mở app khác thì Car Home nhảy đè, đóng không sạch, tự ghi cài đặt hệ thống). Bản sao đầy đủ: backup/src-0.30-cua-so-noi-1128-1109.tgz và backup/CarHome-0.30-cua-so-noi-1128-1109.apk. Phần dưới giữ lại để tham khảo.

- Chủ xe: "tích hợp CarPlay của DiPlay vào Car Home thành một chức năng của Car Home, thay app DiPlay đang cài". Chạm ô
  CarPlay → chọn DiPlay → CarPlay (cửa sổ của DiPlay) hiện ĐÚNG trong khung CarPlay, Car Home vẫn hiện đủ giao diện quanh
  nó và vẫn bấm được (thẻ nhạc, ô Ứng dụng, …). Chạm trong hình CarPlay đi thẳng tới iPhone.
- Lớp mới: `DiPlayEmbed` (điều khiển cửa sổ nổi: mở / đặt khung / đóng / tự dọn), `CarPlayTouch` (cầu chạm + nút ✕ vẽ
  trên lớp phủ của dịch vụ Trợ năng, chừa đúng khung CarPlay, dải mép trái và dải mép dưới).
- `MainActivity`: `openDiPlayEmbed` / `closeDiPlayEmbed` / `deliverTouch` / `closeOldTasks` / `hideFreeformCaption`; giữ
  đồng hồ + thẻ nhạc chạy khi Car Home bị tạm dừng (`onPause` bỏ qua khi đang nhúng); `onMultiWindowModeChanged` bỏ qua
  (cửa sổ nổi không phải "chia đôi"); Back / ✕ / DiPlay tự đóng / `onStop` đều dọn sạch.
- Một lần bật cửa sổ nổi (Car Home tự ghi `enable_freeform_support` + `force_resizable_activities`) rồi KHỞI ĐỘNG LẠI màn
  hình xe; máy không nhận thì tự quay về cách cũ (chia đôi / toàn màn hình) kèm Toast.
- Chi tiết + các bẫy Android 8.1 đã gặp: mục "CarPlay của DiPlay nằm TRONG khung CarPlay" trong `README.md`.

## 0.31 (2026-11-28) — gỡ nhóm giao diện "Không gian" (chủ xe yêu cầu "gỡ các hình nền ở chế độ không gian")
- Từ 0.29 (0.30 = thử DiPlay cửa sổ nổi, đã gỡ — xem mục trên). Số 0.31 để khỏi lẫn với bản 0.30 đã cất.
- Xoá 15 ảnh `res/drawable-nodpi/bg_kg*.jpg` (APK 7091 → 5287 KB). 5 kiểu 11..15 (Tinh vân Carina, Bình minh quỹ đạo, Trái Đất mọc,
  Cực quang NASA, Trường sâu) không còn trong Cài đặt; số 11..15 để trống cho các kiểu khác khỏi lệch (`HomeStyle.removed`).
- Máy đang lưu kiểu Không gian → tự dùng "Cực quang" (`HomeStyle.saved`). Tự đổi giao diện "Cả 14 kiểu" bỏ qua số đã gỡ (`AutoTheme.next`).
- Cài đặt → Giao diện còn 5 thẻ: Cơ bản · Theo màu xe · Pixel · Bố cục · Tự đổi (`SettingsActivity.SUB_LAY / SUB_AUTO` thay số viết cứng).
- Lấy lại: `backup/src-0.29-truoc-go-khong-gian-1128-1119.tgz` (có đủ 15 ảnh), `backup/CarHome-0.29-truoc-go-khong-gian-1128-1119.apk`.
- Thử máy ảo 28/11 11:20–11:40: Cài đặt đủ 5 thẻ, đặt thử kiểu 12 → về "Cực quang", không sập.

## 0.32 (2026-11-28) — ô riutube: vào menu điều khiển bằng 3 lần TỪ CHỐI, bỏ đẩy bi trái (chủ xe yêu cầu)
- Trước: ô riutube ở nấc vừa / toàn màn hình, đẩy bi TRÁI (mã 4) = vào "Menu riutube" → dễ vào nhầm khi đang xem.
- Nay (`RemoteMode`): đẩy bi trái NGOÀI chế độ không bị Car Home giữ nữa (về hãng: lùi bài như cũ). Bấm nút TỪ CHỐI CUỘC GỌI
  (mã 176) 3 lần trong 1,5 giây = vào menu. Trong menu như cũ: lăn bi chọn, OK bấm, Từ chối thoát, 10 giây không bấm thoát.
  Bấm dư lần thứ 4 trong 0,8 giây đầu thì bỏ qua (không thoát nhầm). Đang có cuộc gọi: mọi phím vẫn về hãng.
- KHÔNG đổi: CarPlay to và app Cho Phim vẫn vào chế độ bằng đẩy bi trái.
- CHƯA CHẮC TRÊN XE: mã 176 của nút Từ chối là mã GIẢ ĐỊNH (QGKeyEvent.HANGUP), chưa từng đọc được trên xe. Lên xe: bấm nút Từ chối
  1 lần, đọc `logcat -s CarHomeVoiceKey CarHomeRemote` xem mã thật; khác 176 thì sửa `RemoteMode.K_HANGUP` rồi dựng lại.
  Nếu nút không gửi mã nào ngoài cuộc gọi → không còn cách mở menu bằng vô lăng (chạm màn hình vẫn được) → báo chủ xe chọn nút khác.
- Thử máy ảo 28/11 12:30 (remotepress): mã 4 "không dùng"; 176 ×2 không vào; 176 ×3 vào (hiện menu + viên đỏ); 176 ×4 vẫn ở trong; 176 ×1 thoát.
- Bản trước: `backup/src-0.31-truoc-doi-phim-menu-riutube-1128-1229.tgz`, `backup/CarHome-0.31-truoc-doi-phim-menu-riutube-1128-1229.apk`.

## 0.33 (2026-11-28) — CarPlay cũng vào chế độ viên bi bằng 3 lần TỪ CHỐI (chủ xe: "Đổi cả CarPlay")
- `RemoteMode`: CarPlay to (nấc vừa / toàn màn hình, đang chiếu) không còn giữ phím đẩy bi trái ngoài chế độ; 3 lần Từ chối (176)
  trong 1,5 giây = vào chế độ núm xoay CarPlay. Chung một khối với ô riutube (ô riutube to được ưu tiên). Bấm dư lần 4 trong 0,8 s: bỏ qua.
- Trong chế độ CarPlay như cũ: lăn bi = mục trước / sau, OK = nhấn, đẩy trái = quay lại, đẩy phải = thu phóng bản đồ, Từ chối = thoát.
- App Cho Phim KHÔNG đổi (vẫn đẩy bi trái).
- Rủi ro mã 176 chưa kiểm chứng trên xe: như mục 0.32 — nay ảnh hưởng cả CarPlay.
- Thử máy ảo 28/11 12:36 (CarPlay hình giả): mã 4 ngoài chế độ "không dùng"; 176 ×3 và ×4 → "BẬT (CarPlay)"; trong chế độ mã 4 → lệnh 106 (quay lại),
  mã 1 → lệnh 101; 176 ×1 → thoát. Không sập.
- Bản trước: `backup/src-0.32-truoc-doi-phim-carplay-1128-1234.tgz`, `backup/CarHome-0.32-truoc-doi-phim-carplay-1128-1234.apk`.

## 0.34 (2026-11-28) — Cho Phim: về màn hình chính Car Home bằng CÁCH NÀO cũng tắt hẳn (chủ xe báo vẫn còn tiếng)
- Lỗi: từ 0.18 chỉ tắt Cho Phim khi về bằng vuốt từ dưới lên (`openHome`), và bỏ qua nếu 1,2 giây sau Car Home chưa lên kịp
  (xe chậm) → đang xem toàn màn hình, thoát ra Car Home vẫn còn tiếng.
- Sửa (`BackGestureService`): ghi nhớ app trong `CLOSE_ON_HOME` mỗi khi nó ở trước màn hình (`closable`); `MainActivity.onResume`
  gọi `homeShown()` → 0,7 giây sau nếu màn hình chính Car Home còn hiện (`MainActivity.homeResumed()`) thì buộc dừng app đó.
  Áp dụng cho: vuốt lên, phím HOME của xe, Back tới khi thoát, MinAI "về màn hình chính". Gọi MinAI (lớp phủ) khi đang xem KHÔNG tắt app.
- Lệnh thử: `--es state closetest --es pkg <gói>` thêm tạm một gói vào danh sách.
- Thử máy ảo 28/11 12:45 (Cho Phim thật trên máy ảo): HOME → tắt hẳn (pid mất, nhật ký "về Car Home: đã tắt hẳn com.chophim.tv");
  MinAI phủ 4 giây → app còn; Back ×4 ra Car Home → tắt hẳn. Không sập. CHƯA thử khi đang phát phim thật (máy ảo không phát).
- Bản trước: `backup/src-0.33-truoc-tat-chophim-ve-home-1128-1241.tgz`, `backup/CarHome-0.33-truoc-tat-chophim-ve-home-1128-1241.apk`.

## 0.35 (2026-11-28) — GỠ cảnh báo tốc độ của Car Home (chủ xe yêu cầu; định dùng app WYN thay)
- Xoá `SpeedLimitWatcher.java` (biển giới hạn tròn viền đỏ + MinAI nhắc "Quá tốc độ"), công tắc "Cảnh báo tốc độ" (`Features.SPEED`),
  phần tạo / huỷ trong `BackGestureService`. Car Home không còn gọi `GET /map/speedlimit` của máy chủ MinAI.
- Đồng hồ táp-lô: `ClusterNav.withLimit` chỉ còn tên đường (không còn "50 km/h · …" / "QUA TOC DO 50").
- Biến thử tốc độ giả chuyển sang `CarInfo.testSpeed` (riutube > 60 km/h chỉ phát tiếng, bản đồ, dẫn đường vẫn dùng); lệnh thử
  `speedtest` còn `--ei speed N`.
- KHÔNG gỡ: riutube tự chuyển chỉ phát tiếng khi > 60 km/h; cảnh báo lốp; chỉ dẫn rẽ lên đồng hồ.
- Thử máy ảo 28/11 13:00: giả 80 km/h không còn biển; Cài đặt → Tính năng không còn công tắc; không sập.
- Lấy lại: `backup/src-0.34-truoc-go-canh-bao-toc-do-1128-1259.tgz`, `backup/CarHome-0.34-truoc-go-canh-bao-toc-do-1128-1259.apk`.

## 0.36 (2026-11-28) — Cầu GPS: đưa vị trí GPS USB vào Android cho app khác (chủ xe yêu cầu, để dùng app WYN)
- Lớp mới `GpsBridge`: nghe `UsbGps`, mỗi vị trí → `LocationManager.setTestProviderLocation("gps")`. Nguồn "gps" thật của xe vốn
  không có dữ liệu (đo 26/11) được thay bằng nguồn thử; tắt thì Android trả lại nguồn thật.
- Công tắc mới Cài đặt → Tính năng → "Cầu GPS cho app khác", **MẶC ĐỊNH TẮT** (`Features.GPS_BRIDGE`, `F.def`). Bật = Car Home tự
  cho mình quyền AppOps MOCK_LOCATION (cần quyền chữ ký UPDATE_APP_OPS_STATS, có nhờ khoá platform) — là ĐỔI MỘT CÀI ĐẶT CỦA XE nên
  chỉ làm khi chủ xe tự bật; tắt công tắc = gỡ nguồn thử + trả quyền về mặc định. Không đụng /system.
- Manifest thêm ACCESS_MOCK_LOCATION, UPDATE_APP_OPS_STATS. Bản chia sẻ không có (không có UsbGps).
- Hạn chế: vị trí mang cờ "mock" (app từ chối vị trí thử sẽ không dùng); không có danh sách vệ tinh; phải cắm GPS USB.
- Thử máy ảo 28/11 13:15: mặc định tắt (appops "No operations"); bật → "MOCK_LOCATION: allow", `dumpsys location` có
  "Mock Providers: gps" và Last Known gps 20.8449,106.6881 vel=15.0 (54 km/h) mock; tắt → hết. Không sập.
  CHƯA thử trên xe: quyền UPDATE_APP_OPS_STATS có được cấp không, WYN có nhận vị trí thử không.
- Lệnh xem trạng thái: `--es state gpsstatus` → nhật ký CarHomeGps; nhật ký cầu: thẻ CarHomeGpsCau.
- Bản trước: `backup/src-0.35-truoc-cau-gps-1128-1312.tgz`, `backup/CarHome-0.35-truoc-cau-gps-1128-1312.apk`.

## 0.37 (2026-11-28) — không giữ nguồn tiếng "media" của xe khi không còn app nào của mình phát (lỗi nhạc Bluetooth im trên xe)
- Trên xe 28/11 15:17 (Car Home 0.28): điện thoại phát nhạc Bluetooth, xe nhận (A2DP sink, AVRCP "đang phát", Android cấp quyền phát
  tiếng cho com.android.bluetooth, dịch vụ hãng ghi "onBtMusicBegin" mỗi giây) nhưng loa im. `dumpsys qg.audio_policy`: đỉnh ngăn xếp nguồn
  là `vn.carhome.launcher.AudioBridge / stream_media`, `stream_a2dp(4)=>0`. Hãng KHÔNG tự chuyển sang nhạc Bluetooth khi bên khác đang giữ
  nguồn; chỉ khi app nhạc gốc (com.qinggan.app.music) xin `stream_a2dp`. Chủ xe mở app nhạc gốc 15:24:01 → hãng gửi Car Home lệnh 4 (dừng),
  a2dp lên 16, có tiếng ngay.
- Vì sao Car Home còn giữ: CHƯA xác định (nhật ký lúc xin nguồn đã bị ghi đè). Đã loại trừ: dừng hẳn app CarPlay (đang tạm dừng ~18 giờ)
  thì Car Home vẫn không trả. Tiến trình Car Home chạy từ lúc cài lại 27/11 22:40:50.
- Sửa (`AudioBridge.evaluate` + đường trả nguồn sau MinAI): (1) app còn phiên phát nhưng TẠM DỪNG quá 20 giây → trả nguồn (trước: giữ mãi);
  (2) hãng bảo tạm dừng mà 3 phút không cho phát lại → trả nguồn (trước: `pausedByCar` kẹt thì giữ mãi); (3) chốt an toàn: đang giữ mà
  không có đích, không app nào phát, MinAI không đọc → trả sau 20 giây. Phát lại thì xin lại như thường.
- KHÔNG thử được trên máy ảo (máy ảo không có dịch vụ âm thanh của hãng) — mới chỉ biên dịch. Lên xe cần thử: dùng CarPlay / riutube rồi tạm
  dừng > 20 giây, bật nhạc Bluetooth trên điện thoại → phải có tiếng mà không cần mở app nhạc gốc; nếu vẫn im thì do hãng chỉ mở tiếng khi app
  nhạc gốc xin nguồn (khi đó cần cách khác).
- Bản trước: `backup/src-0.36-truoc-tra-nguon-khi-tam-dung-*.tgz`, `backup/CarHome-0.36-truoc-tra-nguon-khi-tam-dung-*.apk`.

## 0.38 (2026-11-28) — giữ màn hình xe luôn NGANG (chủ xe yêu cầu sau khi quảng cáo WYN xoay dọc màn hình)
- Trên xe: quảng cáo toàn màn hình của WYN (AppLovinFullscreenActivity) ép chiều dọc → màn hình xe xoay (rotation 3, ảnh chụp 720x1920),
  nút ✕ nằm góc dưới-trái, quá nhỏ; `input tap` vào ✕ và phím Back đều không đóng được; Home → về launcher của hãng mà màn hình VẪN xoay,
  phải mở Car Home mới về ngang.
- Lớp mới `OrientationLock`: lớp phủ Trợ năng 1x1, trong suốt, không nhận chạm, `screenOrientation = LANDSCAPE` → Android giữ màn hình ngang
  dù app đòi xoay dọc. Không đổi cài đặt nào của xe. Công tắc Cài đặt → Tính năng → "Giữ màn hình ngang" (`Features.LANDSCAPE`, mặc định BẬT,
  có cả ở bản chia sẻ).
- Cài đặt → Tính năng: 8 dòng mỗi cột (ROW_TOP 144, ROW_STEP 70, CARD_H 63; trước 146 / 77 / 68).
- Thử máy ảo 28/11 15:55: ép `user_rotation 1`, mở app tự do xoay — công tắc TẮT → rotation 1 (xoay dọc); BẬT → rotation 0, ảnh chụp 1920x720.
  CHƯA thử với quảng cáo WYN thật trên xe (quảng cáo dọc sẽ bị Android vẽ trong khung ngang — có thể co / méo).
- Bản trước: `backup/src-0.37-truoc-giu-man-hinh-ngang-*.tgz`, `backup/CarHome-0.37-tren-xe-*.apk`.

## 0.39 (2026-11-28) — dải vuốt Back chừa trống góc trên-trái (chủ xe: "sửa phần vuốt back cho wyn")
- Trên xe: nút ✕ quảng cáo WYN (góc trên-trái, ~24 px, điểm ăn chạm thật khoảng (30,30)) và mũi tên "←" của WYN bị dải CarHomeBackEdge
  (x 0–24, cả chiều cao) che nửa → ngón tay không bấm được.
- `BackGestureService`: `EDGE_TOP_FREE_DP = 88` → dải vuốt Back bắt đầu từ y = 88 (lp.y), góc trên-trái để app nhận chạm.
- Thử máy ảo: khung dải [0,88]–[24,…]; vuốt ở giữa mép trái vẫn Back; vuốt ở y = 40 không Back (app nhận). Không sập.
- Bản trước: `backup/CarHome-0.38-tren-xe-*.apk`.

## 0.40 (2026-11-28) — cầu GPS: thêm tốc độ xe (CAN) + độ chính xác tốc độ / hướng / độ cao (WYN luôn hiện 0 km/h)
- Trên xe 16:17: WYN nhận vị trí (hiện biển 50, đang nghe gps 1 giây / lần) nhưng bong bóng luôn "0 km/h". Thử bơm 12 vị trí giả vel = 15 m/s
  (54 km/h) qua cầu khi xe đứng yên → Android có vel=15.0 nhưng WYN vẫn 0. Vị trí cầu cấp lúc đó thiếu sAcc / bAcc / vAcc ("???").
- `GpsBridge.onLocation`: tốc độ lấy từ CAN (`CarInfo.speedKmh`, 1 lần / giây; `CarInfo.testSpeed` khi thử) nếu đọc được, không thì tốc độ GPS;
  luôn có hướng (giữ hướng cuối), độ cao; đặt speedAccuracy 0,5 m/s, bearingAccuracy 10°, verticalAccuracy 10 m.
- Thử máy ảo: `dumpsys location` → "vel=15.0 bear=90.0 vAcc=10 sAcc=1 bAcc=10 mock"; `speedtest --ei speed 72` → vel=20.0. Không sập.
- CHƯA BIẾT có giải quyết được không: WYN có thể tự tính tốc độ từ quãng đường giữa các vị trí, hoặc bỏ tốc độ của vị trí mang cờ "mock"
  (cờ này Android tự gắn, không bỏ được). Lên xe thử lại bằng `speedtest --ei speed 54` rồi nhìn bong bóng.
- Bản trước: `backup/CarHome-0.39-tren-xe-*.apk`.

## 0.41 (2026-11-28) — lệnh dò `wynprobe` (bước đầu của "Car Home tự ghi lại cảnh báo tốc độ của WYN để chủ xe xem lại và sửa tay")
- Chủ xe 28/11: dữ liệu giới hạn tốc độ của Car Home (OSM) cũ / sai → muốn Car Home TỰ GHI lại những gì WYN báo khi chạy, lúc dừng xe xem lại
  và tự điền sửa dữ liệu của mình (không tự chép vào dữ liệu).
- Bước đầu: xem dịch vụ Trợ năng có đọc được CHỮ trên bong bóng WYN (cửa sổ nổi Flutter) không. Lệnh thử
  `--es state wynprobe [--es pkg <gói>]` → nhật ký thẻ CarHomeDo: mọi chữ / mô tả + khung của các cửa sổ thuộc gói đó.
  Đọc được → ghi nhật ký rất nhẹ. Không đọc được → phải chụp vùng bong bóng và nhận dạng chữ số (nặng hơn).
- Thử máy ảo: đọc được chữ của app Cài đặt (34 nút). Ngay sau khi cài phải chờ dịch vụ Trợ năng chạy lại vài giây.
- Gồm cả thay đổi 0.40 (cầu GPS thêm tốc độ xe + độ chính xác).

## 0.42 (2026-11-28) — tự ghi lại cảnh báo của WYN (chủ xe: "làm phần ghi lại tốc độ của wyn đi")
- Lớp mới `WynLog` (công tắc Cài đặt → Tính năng → "Ghi cảnh báo của WYN", mặc định bật, chỉ bản đầy đủ). CHỈ GHI NHẬT KÝ, không chép vào dữ liệu nào.
- 2 giây / lần, khi bong bóng WYN đang hiện: tìm cửa sổ nổi của com.wynauto.wyn qua Trợ năng → thử đọc chữ → chụp RIÊNG vùng bong bóng
  (`SurfaceControl.screenshot(Rect…)`, quyền READ_FRAME_BUFFER đã có) → so "dấu vân" phần biển báo (nửa dưới, lưới 8x6 sáng + đỏ; bỏ vòng tốc độ
  ở trên vì đổi liên tục) với lần ghi trước → ĐỔI thì lưu ảnh JPEG + 1 dòng CSV.
- Lưu ở xe: `/sdcard/Android/data/vn.carhome.launcher/files/wyn-log/` — `nhat-ky.csv` (gio, vi_do, kinh_do, huong, toc_do_xe_kmh, sai_so_m, chu, anh)
  + ảnh `MMdd-HHmmss.jpg`. Tối đa 1500 ảnh.
- Thử máy ảo (thay WYN bằng một cửa sổ nổi của Car Home, lệnh `wynlogtest --es pkg …`): tìm được cửa sổ, chụp, lưu ảnh, dòng CSV đủ
  "20.844900,106.688103,45,47,5". Không sập.
- CHƯA THỬ TRÊN XE: (1) Trợ năng có thấy cửa sổ bong bóng của WYN không (nếu cửa sổ Flutter không có gốc Trợ năng thì bộ ghi không tìm ra
  bong bóng → nhật ký "chưa thấy bong bóng"); (2) ngưỡng "đổi" (14) có vừa không — có thể ghi thừa / thiếu; (3) có đọc được chữ không.
- CHƯA LÀM: màn xem lại trên xe và chỗ điền tay sửa dữ liệu. Tạm thời Mac kéo thư mục wyn-log về để xem.
- Gồm cả 0.40 (cầu GPS thêm tốc độ xe) và 0.41 (lệnh dò wynprobe).

## 0.43 (2026-11-28) — XÁO TRỘN MÃ (chủ xe yêu cầu bảo vệ bản quyền)
- Bỏ dòng `-keep class vn.carhome.launcher.** { *; }` (trước đây giữ NGUYÊN tên mọi lớp → không xáo gì). Nay R8 đổi tên lớp/hàm/biến
  thành tên vô nghĩa, dồn vào gói gốc (`-repackageclasses ''`, `-allowaccessmodification`).
- GIỮ TÊN 7 thành phần manifest (bị hệ thống / tập lệnh gọi bằng tên): MainActivity, AppListActivity, SettingsActivity, MinAiActivity,
  BackGestureService, MediaListener, Reminders$Receiver. Các lớp còn lại (87/94) đã xáo.
- An toàn vì: phản chiếu toàn bộ lên lớp HỆ THỐNG dùng chuỗi "android.*" (không đổi khi xáo lớp mình); không có chỗ nào phản chiếu vào
  lớp của chính mình; "REMOTE_OFF" là action, "FocusRing/MapPanel/YtPanel" trong app anh em chỉ là ghi chú.
- Thử máy ảo 28/11 21:09 (bản xáo): mở màn chính, Cài đặt, lưới Ứng dụng, Trợ năng chạy, lệnh phản chiếu fakecar/fakegear/faketire/
  gpsstatus/speedtest OK, 0 sập cả phiên.
- NHẬT KÝ SẬP sẽ hiện tên vô nghĩa → đọc ngược bằng `backup/mapping-0.43-*.txt` (R8 retrace). Mỗi lần dựng lại mapping đổi, phải giữ đúng mapping của bản đang chạy trên xe.
- Bản trước (chưa xáo): `backup/CarHome-0.42-truoc-xao-tron-*.apk`, `backup/proguard-rules-*.pro`.
- CHƯA làm: đánh dấu bản quyền (chờ chủ xe cho TÊN). Các app anh em (riutube, CarPlay, Bản đồ, Zing, Store) dựng bằng build.sh, CHƯA xáo
  — muốn xáo phải thêm R8 vào từng app và giữ tên lớp bị Car Home gọi (vd. CarPlayService của app CarPlay).

## 0.43 — thêm dấu bản quyền "legiatien97 + AI" (chủ xe cấp tên)
- Dòng ghi đầu 110 tệp .java của CẢ BỘ (Car Home + riutube + CarPlay + Bản đồ + Zing + Cửa hàng): "© 2026 legiatien97 + AI — Bản quyền thuộc legiatien97…".
- Màn Cài đặt → góc dưới-trái mọi thẻ: "Car Home <ver> · © 2026 legiatien97 + AI" (drawHeader). CHỒNG nhẹ dòng tính năng cuối — chờ chủ xe chọn chỗ.
- Chuỗi "legiatien97 + AI" nằm trong classes.dex (string literal, không bị xáo) → dấu nhận trong bản dựng.
- md5 mới: full `92f29b69482f867272b0453de87da7a3`, lite `c7b7145eca07ee65ebb9459d5be10ecb`. mapping: backup/mapping-0.43-banquyen-1128-2115.txt.
- CHƯA: dấu ẩn truy nguồn RIÊNG từng người nhận (làm khi đóng gói phát cho bạn bè); ghi công Claude theo cách chủ xe chọn là "+ AI".

## 0.44 (2026-11-28) — Cài đặt KIỂU iPAD + "trời tối không đổi sang giao diện sáng" (thử máy ảo ✅, chưa cài lên xe)
- Chủ xe: "phần cài đặt đang rối, nhất là công tắc; làm gọn kiểu iPad cả phần giao diện" + "tự đổi giao diện: không đổi sang giao diện sáng khi trời tối, tự đánh giá kiểu nào sáng theo ảnh nền / độ sáng".
- `SettingsActivity` viết lại: cột danh mục trái (Giao diện · Bố cục · Tự đổi · Hiển thị · Điều khiển · Lái xe · Nhật ký; ô màu + hình nhỏ),
  nội dung phải. Công tắc gom thành thẻ có tiêu đề nhỏ (`Features.PAGES / SECTION_NAMES / SECTIONS`), mỗi dòng một công tắc xanh lá kiểu iOS.
  Trang Giao diện: thanh chọn nhóm (Cơ bản | Theo màu xe | Pixel) + 6 ảnh; kiểu sáng có nhãn "☀ Sáng". Dòng phiên bản + bản quyền xuống
  đáy cột trái (hết chồng dòng tính năng). Vùng chạm ghi lúc vẽ (`zone()` / `hit()`), không còn toạ độ viết 2 nơi. Bản chia sẻ tự ẩn "Lái xe".
- Tự đổi: công tắc mới "Trời tối không đổi sang giao diện sáng" (prefs `auto_theme_skip_bright`, MẶC ĐỊNH BẬT). `AutoTheme.next` bỏ qua kiểu sáng
  khi `nightNow()`; không còn kiểu tối nào → giữ nguyên. Hai nút "Nhóm / Cả N kiểu", "Giữ nguyên / Đổi cả bố cục" thành 2 công tắc.
- Kiểu SÁNG = độ sáng trung bình cả màn hình ≥ 100/255, ĐO THẬT bằng lệnh thử `--es state lumatest` (vẽ HomeView 240×90, nhật ký CarHomeLuma),
  bảng `AutoTheme.LUMA`: Hai nửa khi bật nút sáng (221), Ban ngày (213), Tối giản theo màu xe khi xe TRẮNG (231), Máy chơi game (128);
  còn lại 25–81. THÊM KIỂU / ĐỔI ẢNH NỀN → chạy lại lumatest rồi sửa bảng.
- Trời tối = xe báo đang bật đèn (`CarInfo.headlightsOn`, bật từ nấc đèn định vị) HOẶC ngoài khoảng mặt trời mọc−15' … lặn+15' (công thức NOAA,
  vị trí GPS USB nếu có, không thì Hải Phòng; 28/11: mọc 6:12, lặn 17:11). Lệnh thử `--es state nighttest --ei n 1|0|-1`.
- Thử máy ảo 28/11 21:55: 7 trang vẽ đúng, bấm công tắc ăn, 0 sập; giả trời tối: Cực quang → Sân khấu → Đêm neon (bỏ Ban ngày) → Tối giản →
  Hai nửa → Cực quang; giả trời sáng: có Ban ngày. Ảnh: `screenshots/cai-dat-ipad-0.44/`.
- CHƯA thử trên xe: bề ngang 1776 (máy ảo 1920; bố cục co theo bề ngang), đọc đèn thật. CHƯA có: điều khiển Cài đặt bằng viên bi.
- md5: full `14eb0391476ec5f9f3c751a3dbfa1ce2`, chia sẻ `abe4d398195b63b832269a532361135f`; mapping `backup/mapping-0.44-1128-2155.txt`.
- Bản trước: `backup/src-0.43-truoc-cai-dat-ipad-1128-2149.tgz`, `backup/CarHome-0.43-truoc-cai-dat-ipad-1128-2149.apk`.

## 0.45 (2026-11-28) — mục "THÔNG SỐ XE": vòng tua, nhiên liệu, điện áp ắc quy theo chuyến / ngày / tuần / tháng / năm (máy ảo ✅, chưa cài xe)
- Chủ xe duyệt 5 ảnh mẫu (`car-ui-designs/theo-doi-may/`, dựng bằng `make_theo_doi_may.py`) và đặt tên mục là "Thông số xe".
- `CarStats` (bộ ghi, chạy trong BackGestureService, luồng riêng 2 giây / nhịp, CHỈ ĐỌC / NGHE): lưu `files/stats/yyyy-MM.csv` (mỗi giờ một dòng),
  `cur.txt` (giờ đang chạy, ghi lại mỗi phút), `trips/yyyyMMdd-HHmmss.csv` (mỗi chuyến, 10 giây một mẫu, giữ 300 chuyến). Chuyến kết thúc khi máy
  nghỉ quá 3 phút. Công tắc Cài đặt → Lái xe → "Ghi thông số xe" (`Features.STATS`, mặc định bật, có ở cả bản chia sẻ).
- `StatsActivity`: 5 thẻ kỳ, nút ‹ › đổi kỳ, 6 ô số, 3 biểu đồ (dải tua xếp chồng một sắc xanh · lít · cột điện áp thấp–cao + chấm lúc nghỉ, vạch
  vàng "yếu dưới 12,2 V" — ngưỡng 12,2 là tôi tự đặt). Mở từ Cài đặt → mục đầu cột trái "Thông số xe", hoặc lệnh thử `--es state stats`.
- NGUỒN SỐ LIỆU — đọc từ mã VehicleService của hãng (dòng baic/c62x, dịch ngược bản sao trên Mac), CHƯA KIỂM TRÊN XE:
  - Vòng tua: hàm hỏi getEngineSpeed (lệnh 27) LUÔN trả 0 trên dòng xe này (bảng phân tích 27/11 ghi "có" là chưa đúng); số thật chỉ tới qua
    tin báo cho app đã đăng ký: addCallback (lệnh 28, như TireWatch) → onEngineSpeedChanged(int) = lệnh 13 (-9999 = không hợp lệ).
  - Nhiên liệu: xe KHÔNG có tiêu hao tức thời (getInstantFuelConsumption trả 0). Có % xăng (hàm hỏi lệnh 9 đã chạy trên xe 27/11; tin báo lệnh 17
    FuelLevel: bình I, còn I, % F, thiếu xăng I, tức thời F, trung bình F = byte × 0,1). Lít đã dùng = phần % TỤT × dung tích bình
    (mặc định 48 lít — CHƯA xác nhận với chủ xe, đổi bằng prefs `tank_l`; tăng ≥ 3 % coi là đổ xăng). Bước 1 % ≈ 0,5 lít → chuyến ngắn có thể 0.
  - Điện áp: getBatteryState của dòng xe này trả RỖNG. Bộ ghi thử lần lượt: tin báo onBatteryStateChanged (lệnh 26, đơn vị chưa biết → nhận hệ số
    cho ra 9–16,5 V), `/sys/class/power_supply/*/voltage_now`, tin pin Android. Không nguồn nào ra 9–16,5 V → màn hình ghi "Xe chưa cho đọc điện áp"
    + trạng thái nguồn của máy giải trí (qg.carsignal lệnh 34: bình thường / thấp / cao…), KHÔNG bịa số.
  - Quãng đường: cộng dồn tốc độ CAN (lệnh 26, đã chạy trên xe).
- VIỆC ĐẦU TIÊN KHI NỐI XE (chỉ đọc): cho nổ máy rồi `--es state statsprobe` và xem nhật ký `CarHomeStats` — có dòng "xe báo vòng tua", "xe báo
  xăng", "xe báo ắc quy", "dò điện áp" không; từ đó biết nguồn nào chạy.
- Lệnh thử máy ảo: `statsfake` (sinh số MẪU 12 tháng + 8 chuyến, XOÁ số cũ — KHÔNG chạy trên xe), `statsclear`, `statslive --ei rpm N --ef volt V --ef fuel P`.
- Thử máy ảo 28/11 22:25: 5 kỳ vẽ đúng với số mẫu; ghi thật bằng tín hiệu thử: dải tua 8/14/0/14 giây đúng, 54 km/h × 36 giây = 0,545 km, tụt 2 % =
  0,96 lít, vôn nghỉ 12,55 / chạy 14,1–14,3 đúng; 0 sập. Máy ảo không có dịch vụ xe nên tra tên dịch vụ chờ vài giây (không xảy ra trên xe).
- Cài đặt: cột trái thêm "Thông số xe" ở đầu (8 mục, bước 59).
- md5: full `250a38f61a0b9b887d4a6bbd8ee5196f`, chia sẻ `72c6ad2f69b1767299dd1718dc164a8d`; mapping `backup/mapping-0.45-1128-2225.txt`.
  Bản trước: `backup/src-0.44-truoc-thong-so-xe-*.tgz`, `backup/CarHome-0.44-truoc-thong-so-xe-*.apk`. Ảnh: `screenshots/thong-so-xe-0.45/`.

## riutube 0.18 (2026-11-28) — video tự LẤP ĐẦY khung khi khung rộng hơn video (chủ xe: "tỉ lệ chưa vừa khung thì tự dãn ra vừa khung") — máy ảo ✅, chưa cài xe
- `YtUi.fitVideo`: khung rộng (ô ngang, KHÔNG phải toàn màn hình) → phóng video giữ đúng tỉ lệ cho lấp khung, cắt đều phần thừa; phóng tối đa
  1,4 lần (`FILL_MAX_ZOOM`) so với lúc nằm trọn — quá thì còn viền đen (video dọc, hoặc khung nấc vừa rất dài ~2,9:1 trên xe). KHÔNG kéo méo hình.
- Khi danh sách phát đã lên thanh trên (docked): khung video chiếm cả bề ngang ô (trước: chỉ rộng bằng 16:9, hai bên đen).
- Toàn màn hình và ô hẹp: như cũ (hiện trọn hình). App riutube không biết "nấc" — chỉ xét khung rộng / toàn màn hình, nên nấc nhỏ dạng ngang cũng lấp.
- Thử máy ảo: video 16:9 trong khung 1284×606 (2,12:1) → hình 1284×722, hết viền đen, mất 8 % trên + 8 % dưới (ảnh screenshots/riutube-0.18-lap-khung.png).
  CHƯA chụp được đúng nấc vừa (kéo tay nắm bằng lệnh adb không ăn ở bố cục cũ) — theo phép tính: khung ~1744×606, video 16:9 phóng 1,4 → 1508×606
  (phủ 86 % bề ngang, cắt 14 % trên + 14 % dưới), còn viền đen mỗi bên ~118 px. CHỜ chủ xe chọn: giữ 1,4 / lấp hẳn (mất ~39 % chiều cao) / kéo méo.
- md5 `1bac7f8a2190ec42fb30ac9244e79700`. Bản trước: car-youtube/backup/riutube-0.17-truoc-lap-day-khung-*.apk, src-0.17-truoc-lap-day-khung-*.tgz.

## Car Home 0.46 + riutube 0.19 (2026-11-28) — video LẤP HẲN khung + công tắc trong Cài đặt Car Home (chủ xe: "lấp hẳn khung đi, bật tắt được trong cài đặt carhome") — máy ảo ✅, chưa cài xe
- riutube `YtUi.fitVideo`: khung ngang (không phải toàn màn hình) → phóng video giữ đúng tỉ lệ cho LẤP HẲN khung, cắt đều phần thừa (bỏ mức trần 1,4 của 0.18).
  Chỉ thôi lấp khi phải phóng quá 2,2 lần (video dọc 9:16 trong khung ngang) → hiện trọn hình. Toàn màn hình + ô hẹp: như cũ.
- Công tắc Cài đặt → Hiển thị → MÀN HÌNH CHÍNH → "riutube: video lấp đầy khung" (`Features.YT_FILL`, mặc định BẬT). Car Home báo riutube bằng tin mới
  `FILL = 30` (arg1 1/0) khi đổi công tắc + kèm "fill" trong tin SHOW mỗi lần mở ô. riutube cũ bỏ qua tin lạ; riutube 0.19 với Car Home cũ: mặc định lấp.
- Thử máy ảo (bố cục cũ, nấc vừa 1284×606 = 2,12:1, video 16:9): BẬT → hình 1284×722 kín khung; TẮT → 1077×606 có viền đen; đổi công tắc ăn ngay. 0 sập.
  Ảnh: screenshots/riutube-0.19-lap-khung/. CHƯA thử nấc vừa của bố cục mới (~2,85:1: video 16:9 sẽ mất ~19 % trên + 19 % dưới) và trên xe.
- md5: Car Home full `0112632fbd6255079b4dfc893e21376c`, chia sẻ `7d124ed955e786ec549d8b18a6a41fa9`, riutube `65e2c83e00c95e2f84efc73720f74cbd`; mapping backup/mapping-0.46-1128-2246.txt.
- Sót: không chép APK Car Home 0.45 / riutube 0.18 vào backup/ trước khi dựng đè (hai bản đó chưa từng lên xe; mã nguồn 0.44 + 0.17 có trong backup/).

## Cửa hàng 2.2 (2026-11-28) — APK Cửa hàng MANG SẴN Car Home (chủ xe: "build cửa hàng thành 1 apk riêng để gửi bạn, cài carhome mới qua apk") — máy ảo ✅
- Tệp gửi bạn: `car-apps/gui-ban/CuaHang-CarHome-0.46.apk` (5,4 MB, vn.carhome.store 2.2 vc 4, khoá platform; md5 `e2d3277d31d5fcad8c9eb00dc3b4e473`, sha256 trong tệp .sha256 cạnh đó).
  Bên trong (assets): Car Home 0.46 BẢN ĐẦY ĐỦ (đúng tệp car-home-launcher/CarHome.apk, md5 0112632f…) + bundle.json.
- `Catalog.bundled / merge`: app mang sẵn thắng khi máy chủ chưa có hoặc bản máy chủ CŨ hơn (máy chủ đang Car Home 16 → dùng bản 46 mang sẵn);
  không có mạng → chỉ hiện app mang sẵn, vẫn cài được. `Installer`: url "asset:<tệp>" → chép từ assets, vẫn kiểm sha256 + tên gói + khoá ký.
- Dựng: `BUNDLE=full ./build.sh` (hoặc `BUNDLE=lite` = kèm bản chia sẻ) → `CuaHang-kem-CarHome.apk`; `./build.sh` thường vẫn ra Store.apk không kèm
  (Store.apk 2.1 hiện tại CHƯA dựng lại, giữ nguyên md5 d3264574…).
- Thử máy ảo 23:01: gỡ Car Home → mở Cửa hàng → thẻ Car Home "Chưa cài · Bản mới: 46" → Cài → INSTALL_SUCCEEDED, Car Home 0.46, Trợ năng tự bật.
  (Máy ảo vì thế mất cài đặt Car Home cũ + số liệu mẫu Thông số xe.)
- LƯU Ý cho xe bạn bè: (1) ROM xe chặn cài APK kiểu thường (đo 25/11: chỉ `su 0 cmd package install` chạy) → tệp này vẫn phải cài bằng máy tính
  (car-apps/cai-usb/CAI-CAR-HOME.bat, đổi Store.apk thành tệp này) trừ khi xe bạn cho cài từ trình quản lý tệp — CHƯA thử; (2) các app khác trong Cửa hàng
  vẫn lấy từ máy chủ, đang là bản CŨ (riutube 0.11, CarPlay 0.5…); (3) bản đầy đủ có MinAI (cần mã) + tự đóng kính khi tắt máy (lệnh CAN riêng dòng xe này).

## Car Home 0.47 (2026-11-28) — KÍCH HOẠT THEO MÃ XE qua máy chủ (chủ xe: "kích hoạt qua server và dữ liệu MinAI không trùng nhau"; "cập nhật xong là phải nhập mã mới dùng được, mã tôi cấp") — máy ảo ✅ với máy chủ GIẢ; máy chủ thật CHƯA có /activate
- `Activation` + `ActivationActivity` (màn "Kích hoạt Car Home": ô nhập mã, nút Kích hoạt, nút "Về màn hình gốc của xe"). `MainActivity.onResume` chưa
  được phép thì mở màn này thay màn hình chính. Khoá chỉ chặn màn hình chính Car Home; không đụng hệ thống xe.
- Giao thức + luật: xem `minai-server/KICH-HOAT-CAR-HOME.md` (đã nhắn Windows). Tóm tắt phía xe: đã kích hoạt → hỏi lại 24 giờ / lần, mất mạng chạy
  tối đa 30 ngày; bị từ chối (unauthorized / used_elsewhere / revoked) → khoá; xe CHƯA từng có mã (cài mới, bản rút gọn) → không có đường chạy khi
  chưa kích hoạt, kể cả lúc máy chủ trả 404; xe ĐÃ có mã từ trước ("xe cũ", cờ `act_legacy` chốt ở lần chạy đầu của bản này) → 404 vẫn chạy, và có
  7 ngày ân hạn. Bản rút gọn (LITE) cũng phải kích hoạt (dùng `Activation.ACT_BASE` vì LITE không có gốc MinAI).
- Dấu xe gửi lên = SHA-256("carhome:" + ANDROID_ID) 32 ký tự đầu. Mã xe không ghi nhật ký.
- Lệnh thử: `--es state actstatus [--ez reset true] [--ez check true] [--es code MÃ]` → nhật ký CarHomeKichHoat.
- Thử máy ảo với máy chủ giả (scratchpad may_chu_gia.py, cổng 8787): chưa có mã + 404 → KHOÁ; chưa có mã + 401 → màn Kích hoạt; mã đã gắn xe khác →
  "Mã xe này đã kích hoạt cho một xe khác…"; mã đúng → vào màn hình chính, "dùng được thêm 29 ngày". 0 sập. Ảnh: screenshots/kich-hoat-0.47/.
- CHƯA thử: bàn phím gõ mã trên xe thật; nhánh "xe cũ" (xe chủ xe) — mới đọc mã, chưa chạy thử; hết hạn 30 ngày.
- RỦI RO với xe chủ xe: cài 0.47 khi máy chủ chưa có /activate → vẫn chạy (xe cũ + 404). Nếu máy chủ có /activate mà TỪ CHỐI mã của chủ xe → khoá;
  lối ra: nút "Về màn hình gốc của xe", hoặc cài lại bản 0.46 (backup/CarHome-0.46-truoc-kich-hoat-*.apk).
- md5: full `ccf6c84461fc40ae1071053a33fb23a6`, rút gọn `4d776af1dad601f9813d2d5449778ffa`; mapping backup/mapping-0.47-1128-2310.txt.
- Tệp gửi bạn (THAY bản 0.46 không khoá, đã xoá khỏi gui-ban/): `car-apps/gui-ban/CuaHang-CarHome-0.47.apk` (Cửa hàng 2.2 mang sẵn Car Home 0.47 ĐẦY ĐỦ,
  md5 `8b0e8489a5aa443a39f30f3b30e9de66`). Xe bạn đang chạy bản rút gọn → Cửa hàng cập nhật đè lên được (cùng gói, cùng khoá, versionCode cao hơn).

## Car Home 0.44.1 (2026-11-28 khuya) — bản 0.44 + KÍCH HOẠT theo mã xe (chủ xe: "làm cho bản 0.44 đi, để bạn tôi cài không trùng dữ liệu và MinAI không gửi lệnh nhầm xe") — máy ảo ✅
- NHÁNH RIÊNG: `~/Music/car-home-0.44-kich-hoat/` = mã 0.44 (từ backup/src-0.44-truoc-thong-so-xe-*.tgz) + `Activation` + `ActivationActivity` + 3 chỗ nối
  (MainActivity.onResume, hộp nhập mã AppListActivity, lệnh thử actstatus) + manifest. KHÔNG có Thông số xe, KHÔNG có công tắc lấp khung riutube.
  **versionName 0.44.1, versionCode 45** (> 44 trên Cửa hàng để hiện Cập nhật; < 47 của nhánh chính để sau này 0.47+ đè lên được). Số 45 trùng số của
  bản 0.45 cũ chưa từng phát ra ngoài (chỉ chạy trên máy ảo) — từ nay 45 = 0.44.1.
- Sửa chung cho CẢ 0.44.1 và nhánh chính 0.47 (đã dựng lại 0.47): (1) theo hợp đồng Windows chốt: chỉ 401/403 với unauthorized / used_elsewhere / revoked
  mới khoá; 400 bad_request, 429 rate_limited và lỗi lạ coi như lỗi mạng; (2) màn Kích hoạt: thẻ nằm sát trên, ô nhập + nút Kích hoạt cùng hàng, phím Xong
  của bàn phím = Kích hoạt, không tự bật bàn phím — trước đó bàn phím CHE mất nút Kích hoạt (thấy trên máy ảo).
- Máy chủ THẬT đã có POST /minai/v1/activate (Windows báo 28/11 khuya, gói 21c5107b). Thử máy ảo với máy chủ thật: cài mới, chưa nhập mã → máy chủ trả
  401 → màn "Kích hoạt Car Home". KHÔNG thử nhập mã thật (mã gắn với xe đầu tiên gọi; Windows dặn đừng dùng mã chủ xe trên máy ảo).
  Với máy chủ giả: mã gắn xe khác → từ chối đúng câu; 429 → không đổi trạng thái; mã đúng → vào màn hình chính.
- CHƯA thử: kích hoạt bằng một mã THẬT (cần chủ xe tạo mã thử ở trang quản trị); bàn phím trên xe thật; xe chủ xe (đã có mã → lần đầu gọi là gắn).
- md5: full `eed5c41d098e83cb76a03260090f25ac` (sha256 c11d96dd…7576636b, 5 377 141 byte), rút gọn `de4f42ea48745175c3ffd7e4b55a86b5`.
  Bản lưu: backup/CarHome-0.44.1-kich-hoat-1128-2333.apk, src-0.44.1-kich-hoat-*.tgz, mapping-0.44.1-*.txt.
  Nhánh chính 0.47 dựng lại: full `f9779789fea701d6c10aa6b17c8d41bf`, rút gọn `46ed9403fb50f96e2f684f00cb0dcfc6` (thay md5 ccf6c844… ghi ở mục 0.47).
- Tệp gửi bạn: `car-apps/gui-ban/CuaHang-CarHome-0.44.1.apk` (Cửa hàng 2.2 mang sẵn Car Home 0.44.1 đầy đủ, md5 `b36b554325592ce3d5e14dc910530af3`);
  bản kèm 0.47 đã bỏ khỏi gui-ban/ (còn trong car-store/backup/). Dựng: `BUNDLE=full CARHOME_APK=<tệp> ./build.sh`.
- CHƯA đưa 0.44.1 lên Cửa hàng (cần chủ xe nói "cho gửi" với Mac). Đưa lên rồi thì xe chủ xe (đang 0.39, có mã) cập nhật sẽ tự gắn mã của chủ xe với xe đó.

## 0.48 THỬ (2026-11-29) — xe XOAY bằng video thay ảnh xe tĩnh, chỉ ở kiểu "Ban ngày" (chủ xe: "thay cho hình cái xe đang làm hình nền", "thử trên 1 mẫu trước")
- Video chủ xe tải: ~/Downloads/Beijing U5 Plus 2025 3D model by 3DModels.org_1080p.mp4 (1920x1080, 25 fps, 40 giây, nền trắng, CÓ CHỮ ĐÓNG DẤU 3dmodels.org
  trên sàn + biển số + 2 góc trên). Làm trên Mac bằng Swift/AVFoundation (Mac không có ffmpeg): car-ui-designs/video-xe/lam-cham.swift → cắt vùng xe
  (bỏ 2 logo góc trên), 896x400, chậm 0,3 lần, 60 khung/giây (mỗi khung gốc trộn dần thành 8 khung), nối đuôi để lặp, bỏ tiếng → xe-xoay-0.3x-60fps.mp4
  (133 giây, 36,6 MB, 2,2 Mbps). KHÔNG nằm trong APK: app đọc {ngoài}/Android/data/vn.carhome.launcher/files/xe-xoay.mp4; không có tệp → ảnh xe như cũ.
- CarVideoView (TextureView + EGL/GLES2 trên luồng riêng, MediaPlayer giải mã phần cứng → SurfaceTexture): shader tách nền trắng — độ trong = 1 − độ sáng/0,955,
  màu đã nhân alpha = màu − (1 − alpha)·0,955 (≈ hoà "nhân": bóng đổ, kính xe tự nhiên), mép khung mờ dần. HomeView.drawCar ở kiểu VIDEO_CAR_STYLE (Ban ngày)
  không vẽ ảnh xe, báo khung (rộng = 1,16 × bề ngang ảnh xe) → MainActivity.syncCarVideo đặt CarVideoView ngay trên HomeView; dừng khi rời Car Home,
  tắt khi mở YouTube / CarPlay hoặc đổi kiểu khác.
- Thử máy ảo 29/11 01:31: chạy, xe hoà vào nền đẹp, chữ đóng dấu trên sàn còn mờ mờ ở mép dưới. Máy ảo chỉ ~3 khung/giây (giải mã H.264 PHẦN MỀM,
  media.codec 100 % CPU) → video xem thử 60 fps làm trên Mac bằng ĐÚNG công thức shader: car-ui-designs/video-xe/xem-thu-ban-ngay-60fps.mp4 (40 giây,
  ghep-thu.swift, nền = ảnh chụp máy ảo nen-ban-ngay-may-ao.png). screenrecord của máy ảo không quay được (ra tệp rỗng).
- CHƯA đo trên xe: SDM450 có giải mã H.264 phần cứng (dự kiến đủ 60 fps cho 896x400), CPU / nhiệt khi chạy liên tục.
- md5 0.48 thử: `0ef7ddea44ef701f905078fa63186479`. SÓT: không chép CarHome.apk 0.47 (f9779789…) vào backup/ trước khi dựng đè; mã nguồn 0.46 + bản 0.47 cũ (ccf6c844, kèm trong
  car-store/backup/CuaHang-2.2-kem-CarHome-0.47-*.apk) còn. Máy ảo: Car Home trỏ máy chủ GIẢ (kích hoạt thử GOODCODE) — đừng dùng máy ảo để thử MinAI thật.
- 29/11 (chủ xe: video xem thử bị giật, "làm lại đi, và xoá cái chữ ở dưới nền"): đo — video gốc chuyển động đều (sai khác giữa khung 2,0–2,9); giật do cách
  làm chậm bằng TRỘN MỜ (xe chỉ đổi vị trí 7,5 lần / giây). Thử nội suy chuyển động bằng Vision (car-ui-designs/video-xe/lam-cham-flow.swift, có ảnh soi
  soi-*.png): Vision đo thiếu chuyển động (≈5 px so với ~14 px thật) vì thân xe sơn trơn ít chi tiết; tính trên khung 1/4 (FDIV=4) đỡ hơn nhưng vẫn
  còn bóng đôi ở mâm, biển số → CHƯA đạt. Hướng tiếp: ffmpeg minterpolate (cần cài qua Homebrew — chờ chủ xe đồng ý tải) hoặc tự viết dò khối.
  Phần xoá chữ đóng dấu 3dmodels.org trên sàn: KHÔNG làm (dấu của bên làm mẫu 3D trên video của họ); đã báo chủ xe cách lấy bản sạch.
- 29/11 03:00: chủ xe cho cài ffmpeg (Homebrew, 9.0.2). Video xe làm lại bằng NỘI SUY CHUYỂN ĐỘNG: car-ui-designs/video-xe/xe-xoay-0.3x-60fps-noisuy.mp4
  (896x400, 60 fps, 133 giây, 36,8 MB, 2,2 Mbps, lặp liền nhờ -stream_loop). Lệnh:
  ffmpeg -stream_loop 1 -t 40.04 -i <gốc> -an -vf "crop=1700:759:145:126,scale=896:400:flags=lanczos,setpts=PTS/0.3,minterpolate=fps=60:mi_mode=mci:
  mc_mode=aobmc:me_mode=bidir:me=epzs:vsbmc=1:scd=none" -frames:v 8000 -c:v libx264 -preset slow -profile:v high -b:v 2200k -maxrate 3000k -bufsize 4000k -g 120
  (máy Mac mất ~23 phút). Soi cận khung chèn giữa: sắc, không bóng đôi (soi-ff-*.png). Xem thử: xem-thu-ban-ngay-60fps-noisuy.mp4 (30 giây). Bản trộn mờ cũ cất
  trong video-xe/cu/. Đã chép bản mới vào máy ảo. Chữ đóng dấu vẫn còn (không xoá).

## 0.49 (2026-11-29) — ĐIỆN ÁP ẮC QUY cho "Thông số xe" (chủ xe: "tìm cách làm điện áp acquy đi") — CHƯA cài xe
- Nguồn tìm được trên xe (chỉ đọc): MCU gửi điện áp cho nhân, nhân ghi `cis_mcu_recv_handler>>battery_state: 00 05 61` (byte 2–3 = V × 100).
  Dòng này có trong `logcat -b kernel` (logd có bộ đệm nhân), Car Home đọc được nhờ READ_LOGS — không cần root (su của xe chỉ cho uid shell).
  Đo 29/11: tắt máy 12,60 V; nổ máy 13,06 → 13,77 V. MCU chỉ gửi khi điện áp đổi → giữ số cuối.
- CarStats: luồng "CarHomeVolt" lấy số cuối (`logcat -b kernel -d`) rồi theo dõi (`-T 1`); readVolt ưu tiên: lệnh thử → tin CAN (≤ 60 s) → MCU nhân → sysfs → pin Android.
- md5 0.49: `aedac972e8297fc591f42e4e5dc2734f`. Bản trước: backup/CarHome-0.48-tren-xe-truoc-dien-ap-1129-1654.apk, src-0.48-truoc-dien-ap-1129-1654.tgz.

## 0.50 (2026-11-29) — BỎ HẲN video xe xoay (chủ xe: "tạm thời bỏ phần video ra khỏi carhome… cho các bản cập nhật sau bao gồm loại bỏ cả video ra")
- Lý do: đo trên xe, video tốn thêm ~1 nhân CPU (tổng 84 % → 172–182 % / 800 %), chip ấm thêm 1–2 °C.
- Gỡ: syncCarVideo / carVideo (MainActivity), videoCar / videoRect / VIDEO_CAR_STYLE và nhánh video trong drawCar (HomeView); CarVideoView.java chuyển ra
  car-ui-designs/video-xe/ma-nguon-cu/CarVideoView.java.txt (không còn trong bản dựng). Kiểu "Ban ngày" vẽ lại ảnh xe tĩnh như trước 0.48.
- Giữ 0.49: điện áp ắc quy từ MCU. md5 0.50: `f6bef4c5c21c84dfff13825444ee1688`. Bản trước: backup/CarHome-0.49-tren-xe-*.apk, src-0.49-truoc-bo-video-*.tgz.
- Trên xe: CẦN xoá /sdcard/Android/data/vn.carhome.launcher/files/xe-xoay.mp4 (36,8 MB; lệnh rm lúc 17:1x bị rớt vì xe mất nối) — xoá tệp là 0.49 tự về ảnh tĩnh ngay.

## 0.51 (2026-11-29) — CUỘC GỌI CHỈ Ở LOA GHẾ LÁI (chủ xe: "khi có cuộc gọi âm thanh chỉ phát loa chỗ người lái và định hướng âm thanh vào tai người lái") — CHƯA cài xe, CHƯA thử
- CallDriverAudio: CallWatchdog thấy cuộc gọi Bluetooth bắt đầu → đọc cân bằng hiện tại (qg.audio_policy 0x20), lưu prefs "call_bf_saved", đặt
  setBalanceFaderLevel(0, 0) (0x1e) = hết TRÁI + hết TRƯỚC (chiều theo DragView của màn cân bằng gốc). Hết gọi → trả đúng mức cũ. Car Home chết giữa
  cuộc gọi → lần chạy sau tự trả (recover). Công tắc Cài đặt → Điều khiển → CUỘC GỌI "Cuộc gọi chỉ ở loa ghế lái" (mặc định BẬT).
- Lệnh thử khi xe đỗ (không cần cuộc gọi): `am broadcast --user 0 -a vn.carhome.launcher.MINAI --es state callaudio --ez on true` / `--ez on false`.
- CHƯA BIẾT trên xe: tiếng cuộc gọi (SCO) có đi qua cân bằng/trước-sau không; mức tối đa; hãng có tự đặt lại cân bằng khi gọi không → thử thật 1 cuộc gọi.
- Dựa trên 0.50 (đã bỏ video). SÓT: không chép CarHome.apk 0.50 (f6bef4c5…, chưa cài đâu) vào backup trước khi dựng — dựng lại được từ mã (bỏ CallDriverAudio).
- md5 0.51 (bản cuối, có trang Âm thanh): `596a1b2b49b1097d8c8224c5148ce2be`.
- 29/11 tối (cùng bản 0.51, CHƯA cài): TRANG "ÂM THANH" (chủ xe: "cho vào cài đặt âm thanh, làm phần cài đặt âm thanh gồm 10 mẫu EQ sẵn, mục EQ của xe và tuỳ chỉnh";
  "phần chuyển cuộc gọi sang điện thoại không làm"). Cài đặt → Âm thanh (mục thứ 2, mở màn riêng SoundActivity, theo mẫu 4 đã duyệt).
  · Trái: buồng xe có khung thân xe + 4 ghế ô tô, kéo điểm nghe → setBalanceFaderLevel (0 = trái / trước); chọn nhanh Ghế lái / Ghế phụ / Hàng sau / Cả xe.
  · Thẻ "Mẫu sẵn": 10 mẫu Car Home (CarAudio.PRESETS, thang −6…+6). Thẻ "EQ của xe": 6 mẫu hãng (setEQMode). Thẻ "Tuỳ chỉnh": 5 thanh, nút Về phẳng.
  · Dưới: Loudness (setLoudness / getLoudnessState) và "Cuộc gọi chỉ ở loa ghế lái" (chuyển từ Cài đặt → Điều khiển sang đây).
  · CarAudio: lưu prefs "carhome_audio"; Car Home chạy → reapply sau 6 s; mẫu hãng đổi so với lúc đặt → theo cài đặt gốc (không đè).
  · Lệnh thử: `--es state sound` (mở màn), `soundprobe` (ghi số thô CarHomeAudio), `soundbase --ei b 0|1|-1` (sửa chỉ số dải đầu).
  · Máy ảo ✅ (ảnh car-ui-designs/am-thanh-3d/that-*.png). CHƯA biết trên xe: dải đánh số 0 hay 1, thang dải (getMaxBandValue), số nấc cân bằng.
  · Cột trái Cài đặt 9 mục → bước 52 / cao 48 cho khỏi đè dòng bản quyền.

## 0.52 (2026-11-30) — QUYỀN ỨNG DỤNG (chủ xe: "phần xin quyền không hiển thị hộp thoại xin quyền, phải cấp quyền qua lệnh… làm cho Car Home đi") — máy ảo ✅, CHƯA cài xe
- Car Home khai báo GRANT_RUNTIME_PERMISSIONS / REVOKE_RUNTIME_PERMISSIONS (signature; máy ảo: granted=true) → cấp / thu quyền bằng PackageManager.grantRuntimePermission (phản chiếu).
- Hộp xin quyền (PermPrompt, lớp phủ trợ năng): app cài thêm (không hệ thống, không vn.carhome.*) lên trước mà còn thiếu quyền nguy hiểm → sau 1,2 s hiện hộp:
  tên + biểu tượng app, các nhóm (Vị trí, Micro, Máy ảnh, Danh bạ, Điện thoại, Bộ nhớ, Tin nhắn, Lịch, Cảm biến) bấm để bỏ chọn; "Cho phép" / "Không, đừng hỏi lại" /
  "Để sau"; cho phép xong gợi ý "Mở lại app" (forceStopPackage + mở lại). Trả lời rồi thì 30 phút không hỏi lại app đó; "đừng hỏi lại" nhớ theo nhóm (xin nhóm MỚI thì hỏi).
- Trang Cài đặt → "Quyền ứng dụng" (PermsActivity, mục cuối cột trái — cột trái 10 mục: bước 48 / cao 44): mỗi app một hàng, chip từng nhóm bật / tắt (đọc lại thật
  từ hệ thống sau khi bấm), nút Mở lại app, công tắc "Tự hỏi khi mở app thiếu quyền" (Features.PERM_ASK, mặc định bật).
- Lệnh thử: `--es state permask --es pkg <gói>` (hiện hộp cho gói bất kỳ), `--es state perms` (mở trang).
- Máy ảo: Kiwi Browser bị thu Vị trí + Micro → mở lên hiện hộp; bỏ Danh bạ, Cho phép → cấp đúng 6 quyền; trang Quyền bật Danh bạ / thu rồi cấp lại Bộ nhớ ✅. Ảnh: car-ui-designs/quyen-ung-dung/.
- CHƯA biết trên xe: vì sao hộp gốc không hiện (packageinstaller tắt hay bị che) — kiểm chỉ đọc lần nối tới. Hộp chưa có khung xanh viên bi vô lăng (chạm tay).
- Gồm cả 0.51 (trang Âm thanh, bỏ video). md5 0.52: `ed20186ad4da25ddffd3291b8fdd2591`. Bản trước: backup/CarHome-0.51-am-thanh-chua-cai-*.apk, src-0.51-truoc-quyen-ung-dung-*.tgz.
