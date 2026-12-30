# Car Home: những chỗ chưa tối ưu (chờ chủ xe duyệt, CHƯA sửa)

Rà ngày 25/11/2026, sau khi đã tách Bản đồ ra app riêng. Mỗi mục ghi: chỗ trong mã, vì sao tốn trên xe (chip SDM450 32 bit,
2 GB RAM), cách sửa, lợi ích, rủi ro. Duyệt mục nào thì ghi số mục đó.

## Dung lượng Car Home hiện tại: 4,4 MB

| Phần | Cỡ trong APK | Ghi chú |
|---|---|---|
| Video màn chào Sport `sport_splash.mp4` | **3,9 MB** (~89%) | 1920×720, 60 khung/giây, ~6 Mbps |
| Mã chương trình `classes.dex` | 0,16 MB | |
| Ảnh xe `u5plus.png` | 0,21 MB | PNG 640×269 có nền trong suốt |
| Tiếng "ting" MinAI `minai_ting.wav` | 0,17 MB | Stereo 44,1 kHz cho 0,95 giây |

## A. Tốc độ: nhanh và mát máy hơn khi đứng ở màn hình chính

1. ✅ *Đã làm một phần (25/11, chủ xe duyệt): chữ chạy 1 lượt rồi đứng 60 giây; nhạc dừng thì đứng. Chưa tách lớp.*
   **Vẽ lại cả màn hình 60 lần/giây khi tên bài hát dài đang chạy chữ.** `HomeView.java:700`, `:544`
   - Mỗi khung hình đều vẽ lại toàn bộ 1920×720: nền, các thẻ kính, ảnh xe và bóng phản chiếu. Ngoài ra cứ mỗi giây
     lại vẽ lại hết chỉ để đổi số giây trên thanh nhạc.
   - Sửa: tách dòng tên bài và thanh thời gian thành phần vẽ riêng, chỉ vẽ lại đúng phần nhỏ đó; chữ chạy ở 30 khung/giây.
   - Lợi ích: **cao** (đỡ CPU/GPU nhiều nhất lúc đang nghe nhạc). Rủi ro: vừa.
2. **Ảnh bìa bài hát bị lấy và thu nhỏ lại mỗi giây.** `MainActivity.java:474-486`, `:498-516`, `:546-556`
   - Mỗi giây Car Home hỏi app nhạc một lần, nhận về ảnh bìa mới, thu nhỏ rồi vẽ lại. Việc hỏi các phiên nhạc cũng chạy trên
     luồng giao diện.
   - Sửa: chỉ cập nhật khi app nhạc báo đổi bài hoặc đổi trạng thái (như SmartTubeRescue đã làm); thời gian bài tự tính.
   - Lợi ích: **cao**. Rủi ro: thấp.
3. **Mỗi lần đổi cửa sổ, dịch vụ nền hỏi danh sách cửa sổ 3–4 lần.** `BackGestureService.java:1129`, `:1151`, `CallWatchdog.java:129`
   - Mỗi lần hỏi còn đọc cây giao diện của app đang mở. `notificationTimeout="0"` nên chính hiệu ứng của Car Home cũng
     gây ra hàng loạt lần hỏi.
   - Sửa: hỏi 1 lần mỗi sự kiện, gom sự kiện 150 ms một lần, lấy tên app trước mặt từ chính sự kiện.
   - Lợi ích: **cao/vừa** (app khác mở mượt hơn). Rủi ro: thấp.
4. **Màn chào Sport vẽ phần mềm một lớp phủ kín màn hình.** `SportSplash.java:149`
   - Mỗi khung hình là một ảnh 5,5 MB vẽ bằng CPU, đúng lúc đang giải mã video 60 khung/giây (ghi chú trong mã nói "chỉ
     lớp chữ nhỏ" nhưng lớp này phủ kín màn hình).
   - Sửa: bỏ lớp phần mềm (Android 8.1 vẽ bóng chữ bằng GPU được), hoặc thu lớp lại đúng cỡ chữ.
   - Lợi ích: vừa–cao (màn chào mượt hơn). Rủi ro: thấp.
5. **Đọc dữ liệu xe (số, tốc độ, kính) bằng nhiều vòng lặp riêng, mỗi lần đều tìm lại dịch vụ.** `CarInfo.java:40`, `AutoWindow.java:126`, `MainActivity.java:395` (số: 4 lần/giây trên luồng giao diện)
   - Sửa: nhớ sẵn kết nối dịch vụ, gom về một luồng nền chung; đọc số 2–4 lần/giây ngoài luồng giao diện.
   - Lợi ích: vừa. Rủi ro: thấp.
6. **Biển giới hạn tốc độ: mỗi giây dò lại app đang mở và vẽ lại dù không đổi gì.** `SpeedLimitWatcher.java:137-151`, `:229-241`
   - Sửa: chỉ đặt lại khi app trước mặt đổi, chỉ vẽ khi biển đổi. Lợi ích: vừa. Rủi ro: thấp.
7. **Quay về màn hình chính bị chậm.** `MainActivity.java:242-252`, `HomeView.java:841-851`
   - Khi rời màn chính, Car Home bỏ ảnh xe và ép dọn rác bộ nhớ đúng lúc app kia đang mở. Khi quay lại, giải mã ảnh xe ngay
     trong lúc vẽ khung đầu.
   - Sửa: nạp ảnh xe ở luồng phụ, bỏ lệnh ép dọn rác.
   - Lợi ích: vừa. Rủi ro: vừa (đánh đổi RAM).
8. **Tạo đối tượng mới trong lúc vẽ** (gradient, khung chữ nhật, cắt chuỗi...). `HomeView.java` nhiều chỗ
   - Gây dọn rác bộ nhớ thường xuyên. Sửa: tạo sẵn khi đổi giao diện hoặc bố cục. Lợi ích: thấp–vừa. Rủi ro: thấp.
9. **Biểu tượng vẽ lại đường nét mỗi khung hình** (`Icons.java`); biểu tượng mặt trăng còn tính cắt hình mỗi lần.
   - Sửa: nhớ sẵn hình từng biểu tượng. Lợi ích: thấp–vừa.
10. **Chạm nhẹ vào mép trái hoặc mép dưới cũng chụp màn hình 1,4 MB.** `HomeBar.java:159`, `BackSwipeFx.java:46`
    - Sửa: chỉ chụp khi ngón tay đã kéo 8–10 dp. Lợi ích: thấp–vừa.
11. **Menu Ứng dụng đọc tên và biểu tượng mọi app trên luồng giao diện** (`AppListActivity.java`).
    - Sửa: đọc ở luồng phụ. Lợi ích: thấp–vừa (menu mở nhanh hơn).
12. Nhỏ: 4 chỗ cùng theo dõi phiên nhạc (gộp làm 1); GPS USB dò thiết bị 3 giây/lần mãi mãi (đổi sang báo khi cắm);
    viên Wi-Fi nghe 2 nguồn báo trùng nhau.

## B. Dung lượng: Car Home nhẹ hơn

13. **Video Sport: mã hoá lại 30 khung/giây, ~2,5 Mbps** → bớt ~2,3 MB (4,4 → ~2,1 MB) và đỡ tải giải mã. Rủi ro: thấp
    (hình hơi kém mịn hơn, cần chủ xe xem lại).
14. **Tiếng "ting" WAV → OGG mono** (~0,17 MB → ~15 KB); **ảnh xe PNG → WebP** (~0,21 → ~0,05 MB).
15. **Cho bộ nén R8 cắt mã của chính Car Home** (hiện giữ nguyên toàn bộ) + bật `shrinkResources`.
    - Lợi ích: nhỏ về dung lượng, mở app nhanh hơn chút. Rủi ro: vừa (phải giữ đúng các lớp gọi bằng phản chiếu).
16. **Mã thử nghiệm qua ADB** (`BackGestureService.java` ~180 dòng, giả lập dẫn đường, thử đồng hồ) nằm cả trong bản cài
    xe; `MinAiView` (408 dòng) chỉ là dự phòng của MinAiBar. Có thể tách hoặc bỏ khỏi bản cài xe.

## Đề xuất thứ tự

- Làm trước: **2, 3, 4, 13** (lợi lớn, rủi ro thấp), rồi **1** (lợi lớn nhất nhưng cần thử kỹ), rồi 5, 6, 14.
- Sau cùng: 7–12, 15, 16.
