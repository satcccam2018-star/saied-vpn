# Car Home — xáo trộn mã (28/11): đổi tên lớp / hàm / biến của mình thành tên vô nghĩa,
# dồn vào gói gốc, cho đổi mức truy cập. GIỮ TÊN 7 thành phần khai trong manifest vì chúng bị
# hệ thống hoặc tập lệnh cài gọi bằng tên (Trợ năng, màn hình chính, truy cập thông báo…).
# Phản chiếu lên lớp HỆ THỐNG dùng chuỗi "android.*" nên không bị ảnh hưởng khi xáo lớp của mình.

-repackageclasses ''
-allowaccessmodification

# Giữ TÊN (xáo nội dung bên trong vẫn được) các thành phần manifest:
-keepnames class vn.carhome.launcher.MainActivity
-keepnames class vn.carhome.launcher.AppListActivity
-keepnames class vn.carhome.launcher.SettingsActivity
-keepnames class vn.carhome.launcher.MinAiActivity
-keepnames class vn.carhome.launcher.BackGestureService
-keepnames class vn.carhome.launcher.MediaListener
-keepnames class vn.carhome.launcher.Reminders$Receiver

# Thư viện bản đồ (chỉ bản đầy đủ) — giữ như cũ.
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
