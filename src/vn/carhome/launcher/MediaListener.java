// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import android.service.notification.NotificationListenerService;

/**
 * Dịch vụ rỗng. Android chỉ cho app đọc "bài đang phát" khi app có một NotificationListenerService
 * được bật; lớp này tồn tại vì lý do đó và không xử lý thông báo nào.
 */
public final class MediaListener extends NotificationListenerService {
}
