package com.taneutn.namupanel;

import android.app.Notification;
import android.service.notification.*;
import org.json.*;

/** 알림 목록과 미디어 세션 접근 권한을 담당한다. 알림 내용은 기기 밖으로 보내지 않는다. */
public class NotiService extends NotificationListenerService {
  static volatile NotiService self;
  @Override public void onListenerConnected() { self = this; PanelService.changed(); }
  @Override public void onListenerDisconnected() { self = null; }
  @Override public void onDestroy() { self = null; super.onDestroy(); }
  @Override public void onNotificationPosted(StatusBarNotification n) { PanelService.changed(); }
  @Override public void onNotificationRemoved(StatusBarNotification n) { PanelService.changed(); }

  static StatusBarNotification[] all() {
    try { StatusBarNotification[] a = self == null ? null : self.getActiveNotifications(); return a == null ? new StatusBarNotification[0] : a; }
    catch (Exception e) { return new StatusBarNotification[0]; }
  }

  static JSONArray list(PanelService s) {
    JSONArray out = new JSONArray();
    for (StatusBarNotification n : all()) {
      try {
        Notification x = n.getNotification();
        if (n.getPackageName().equals(s.getPackageName())) continue;
        if ((x.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || Notification.CATEGORY_TRANSPORT.equals(x.category)) continue;
        CharSequence t = x.extras.getCharSequence(Notification.EXTRA_TITLE), b = x.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (b == null) b = x.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (t == null && b == null) continue;
        out.put(new JSONObject().put("key", n.getKey()).put("title", t == null ? s.appName(n.getPackageName()) : t.toString())
          .put("text", b == null ? "" : b.toString()).put("time", n.getPostTime()).put("icon", s.appIcon(n.getPackageName())).put("clear", n.isClearable()));
      } catch (Exception ignored) { }
    }
    return out;
  }
}
