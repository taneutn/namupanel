package com.taneutn.namupanel;

import android.app.Notification;
import android.service.notification.*;
import org.json.*;

/** 알림 목록과 미디어 세션 접근 권한을 담당한다. 알림 내용은 기기 밖으로 보내지 않는다. */
public class NotiService extends NotificationListenerService {
  static volatile NotiService self;
  @Override public void onListenerConnected() { self = this; for (StatusBarNotification n : all()) { known.add(n.getKey()); if (hidden(this).contains(n.getKey())) snoozeNotification(n.getKey(), DAY); } PanelService.changed(); }
  @Override public void onListenerDisconnected() { self = null; wake(this); }
  @Override public void onDestroy() { self = null; super.onDestroy(); }
  static final long DAY = 24 * 3600 * 1000L;
  static java.util.Set<String> hidden(android.content.Context c) { return c.getSharedPreferences("p", 0).getStringSet("hide", new java.util.HashSet<>()); }
  /** 지울 수 없는 알림을 숨긴다. 하루 동안 재우고, 다시 나오면 또 재운다. */
  void hide(String key) {
    for (StatusBarNotification n : all()) if (n.getKey().equals(key) && Notification.CATEGORY_CALL.equals(n.getNotification().category)) return;
    java.util.Set<String> h = new java.util.HashSet<>(hidden(this)); h.add(key); getSharedPreferences("p", 0).edit().putStringSet("hide", h).apply();
    try { snoozeNotification(key, DAY); } catch (Exception e) { android.util.Log.e("namupanel", "hide", e); }
    PanelService.changed();
  }
  /** 앱을 업데이트하면 시스템이 알림 연결을 끊은 채 두는 일이 있어 다시 잇는다. */
  static void wake(android.content.Context c) {
    if (self == null) try { requestRebind(new android.content.ComponentName(c, NotiService.class)); } catch (Exception ignored) { }
  }
  void why(String s) { getSharedPreferences("p", 0).edit().putString("peek", s).apply(); }
  static volatile long postedAt; final java.util.Set<String> known = new java.util.HashSet<>();
  @Override public void onNotificationPosted(StatusBarNotification n, RankingMap map) {
    if (hidden(this).contains(n.getKey())) { try { snoozeNotification(n.getKey(), DAY); } catch (Exception ignored) { } return; }
    postedAt = android.os.SystemClock.uptimeMillis(); PanelService.changed();
    boolean first = known.add(n.getKey()); Notification x = n.getNotification(); Ranking r = new Ranking();
    if (!first && (x.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0 || (x.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || n.getPackageName().equals(getPackageName())) return;
    boolean ok = map != null && map.getRanking(n.getKey(), r); why("imp=" + (ok ? r.getImportance() : -1) + " dnd=" + (ok && !r.matchesInterruptionFilter()));
    if (!ok || r.getImportance() < android.app.NotificationManager.IMPORTANCE_DEFAULT || !r.matchesInterruptionFilter()
      || (r.getSuppressedVisualEffects() & android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) != 0 || Notification.CATEGORY_TRANSPORT.equals(x.category)) return;
    PanelService p = PanelService.self; if (p != null) p.ui.post(() -> p.peek(n));
  }
  @Override public void onNotificationRemoved(StatusBarNotification n) {
    known.remove(n.getKey()); PanelService.changed();
    PanelService p = PanelService.self; if (p != null) p.ui.post(() -> { if (n.getKey().equals(p.popup.key)) p.popup.hide(); });
  }

  static StatusBarNotification[] all() {
    try { StatusBarNotification[] a = self == null ? null : self.getActiveNotifications(); return a == null ? new StatusBarNotification[0] : a; }
    catch (Exception e) { return new StatusBarNotification[0]; }
  }

  static JSONArray list(PanelService s) {
    JSONArray out = new JSONArray();
    StatusBarNotification[] every = all(); java.util.Set<String> kids = new java.util.HashSet<>();
    for (StatusBarNotification n : every) if ((n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) kids.add(n.getGroupKey());
    for (StatusBarNotification n : every) {
      try {
        Notification x = n.getNotification();
        if (n.getPackageName().equals(s.getPackageName()) || hidden(s).contains(n.getKey())) continue;
        if ((x.flags & Notification.FLAG_GROUP_SUMMARY) != 0 && kids.contains(n.getGroupKey()) || Notification.CATEGORY_TRANSPORT.equals(x.category)) continue;
        CharSequence t = x.extras.getCharSequence(Notification.EXTRA_TITLE), b = x.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (b == null) b = x.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (t == null && b == null) continue;
        out.put(new JSONObject().put("key", n.getKey()).put("title", t == null ? s.appName(n.getPackageName()) : t.toString())
          .put("text", b == null ? "" : b.toString()).put("time", n.getPostTime()).put("icon", n.getPackageName()).put("clear", n.isClearable()));
      } catch (Exception ignored) { }
    }
    return out;
  }
}
