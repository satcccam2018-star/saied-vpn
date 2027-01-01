package vn.carhome.launcher;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

public final class MediaListener extends NotificationListenerService {
    @Override public void onNotificationPosted(StatusBarNotification sbn) {}
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {}
}
