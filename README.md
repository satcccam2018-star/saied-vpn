# Car Home

Màn hình chính (launcher) cho màn hình xe Android **1920×720**, làm cho xe **BAIC BEIJING U5 Plus** dùng đầu Qinggan / PATEO
(Android 8.1, Snapdragon 450, RAM 2 GB). Viết bằng Java thuần, không dùng thư viện ngoài, nhẹ để chạy mượt trên máy yếu.

Tác giả: **legiatien97** (cùng AI hỗ trợ viết mã). Phát hành theo giấy phép **GNU GPL-3.0** — xem [LICENSE](LICENSE).

## Có gì

- Màn hình chính: thẻ nhạc đang phát, lưới ô ứng dụng, nhiều kiểu giao diện (tự đổi theo ngày/đêm), ảnh xe đổi màu.
- **Khung CarPlay / Android Auto** trong màn hình chính, kéo đổi 3 cỡ (Nhỏ / Vừa / Toàn màn hình). Khung chỉ hiển thị —
  phần nhận CarPlay (hộp Carlinkit CPC200) và Android Auto nằm ở hai app riêng.
- Ô **riutube** (YouTube) và **Bản đồ** nhúng trong màn hình chính (app riêng, nối qua dịch vụ).
- **MinAI**: trợ lý giọng nói tiếng Việt (cần máy chủ MinAI — không có trong kho này), lệnh điều hoà, mở app, chỉ đường.
- Điều khiển bằng **viên bi / phím vô lăng**, khung xanh chọn mục; vuốt cạnh trái để Quay lại; đa nhiệm.
- Đọc thông số xe qua dịch vụ CAN của hãng (chỉ đọc): tốc độ, số, xăng, điều hoà, lốp, điện áp ắc quy — trang Thông số xe.
- Trang Âm thanh (EQ, cân bằng loa), quyền ứng dụng, kích hoạt theo mã xe.

Các phần đọc thông số xe, cửa lệnh điều hoà, trợ lý tiếng Trung của hãng… **chỉ đúng với đầu Qinggan**; trên xe khác các phần
đó tự tắt hoặc không có tác dụng.

## Dựng

Cần Android SDK (build-tools 36, platform 37) và Java (JBR của Android Studio).

```bash
# bản đầy đủ, chỉ cho xe (armeabi-v7a)
CAR=1 ./build-gradle.sh
# bản rút gọn "chia sẻ" (không MinAI, không Bản đồ)
LITE=1 CAR=1 ./build-gradle.sh
```

`build-gradle.sh` dùng Gradle 9.x (đặt biến `GRADLE` nếu `gradle` không có trong PATH).

### Khoá ký

Kho mã **không chứa khoá ký nào**.

- Car Home chạy đủ tính năng khi ký **cùng khoá hệ thống của xe**. Xe Qinggan dùng bản dựng *test-keys* nên khoá đó là khoá
  `platform` công khai của AOSP. Đặt `PLATFORM_KEY_DIR` trỏ tới thư mục chứa `platform.pk8` và `platform.x509.pem`.
- Ký bằng khoá khác (`CARHOME_KEYSTORE`, `CARHOME_KEYSTORE_PASS`, `CARHOME_KEY_ALIAS` với `build.sh`) thì app chạy với quyền
  của app thường: thiếu đọc bài hát, đa nhiệm, cài thẳng, khung CarPlay…

## Cài lên xe

Xe thường chặn `adb install`; cài bằng cách đẩy tệp rồi gọi `cmd package install` (cần root `su 0`). Đặt Car Home làm màn hình
chính và bật dịch vụ Trợ năng `vn.carhome.launcher/.BackGestureService`. **Không ghi gì vào /system của xe** — mọi thứ cài ở
/data/app, gỡ được bất cứ lúc nào.

## Máy chủ

MinAI, kích hoạt theo mã xe và Cửa hàng ứng dụng dùng máy chủ của tác giả (`minai.shoptq.vn`). Mã máy chủ **không** nằm trong
kho này; muốn tự chạy thì đổi địa chỉ trong `MinAiServer.java`, `Activation.java`, `Modules.java`.

## Tài liệu

- [docs/CO-CHE-KHUNG-CARPLAY.md](docs/CO-CHE-KHUNG-CARPLAY.md) — cách khung CarPlay nhận hình, chạm, đổi cỡ.
- [docs/DANH-SACH-SUA.md](docs/DANH-SACH-SUA.md) — nhật ký thay đổi theo từng bản.
- [docs/TOI-UU-DE-DUYET.md](docs/TOI-UU-DE-DUYET.md) — ghi chú tối ưu.

## Giấy phép

Mã nguồn: GNU GPL-3.0. Phông VT323: SIL Open Font License (`res/raw/vt323_ofl.txt`).
Tên CarPlay, Android Auto, YouTube… là nhãn hiệu của chủ sở hữu tương ứng; Car Home không liên quan tới các hãng đó.
