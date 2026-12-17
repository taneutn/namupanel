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
  static final android.os.Handler H = new android.os.Handler(android.os.Looper.getMainLooper());
  /** 앱을 업데이트하면 시스템이 알림 연결을 끊은 채 두는 일이 있어 다시 잇는다. */
  static void wake(android.content.Context c) {
    if (self != null) return;
    android.content.ComponentName me = new android.content.ComponentName(c, NotiService.class);
    try { requestRebind(me); } catch (Exception ignored) { }
    // 그래도 안 이어지면 서비스를 껐다 켜서 시스템이 새로 연결하게 한다 (허용 상태는 유지된다)
    H.removeCallbacksAndMessages(null);
    H.postDelayed(() -> {
      if (self != null || !c.getSystemService(android.app.NotificationManager.class).isNotificationListenerAccessGranted(me)) return;
      android.content.pm.PackageManager p = c.getPackageManager();
      p.setComponentEnabledSetting(me, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP);
      p.setComponentEnabledSetting(me, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP);
      try { requestRebind(me); } catch (Exception ignored) { }
    }, 3000);
  }
  void why(StatusBarNotification n, String s) { getSharedPreferences("p", 0).edit().putString("peek", s).putString("peekApp", n.getPackageName()).apply(); }
  static volatile long postedAt; final java.util.Set<String> known = new java.util.HashSet<>();
  @Override public void onNotificationPosted(StatusBarNotification n, RankingMap map) {
    if (hidden(this).contains(n.getKey())) { try { snoozeNotification(n.getKey(), DAY); } catch (Exception ignored) { } return; }
    postedAt = android.os.SystemClock.uptimeMillis(); PanelService.changed();
    judge(n, map);
  }
  final java.util.Map<String, String> said = new java.util.HashMap<>();
  /** 팝업으로 보여 줄 알림인지 정하고, 안 보여 주면 이유를 남긴다. */
  void judge(StatusBarNotification n, RankingMap map) {
    Notification x = n.getNotification(); String k = n.getKey(); if (n.getPackageName().equals(getPackageName())) return;
    Ranking r = new Ranking(); boolean ok = map != null && map.getRanking(k, r), urgent = Popup.urgent(x);
    String now = x.extras.getCharSequence(Notification.EXTRA_TITLE) + "|" + x.extras.getCharSequence(Notification.EXTRA_TEXT), old = said.put(k, now);
    known.add(k);
    if (Notification.CATEGORY_TRANSPORT.equals(x.category) || x.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return;
    if (!urgent && ((x.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0 || x.extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0)) return;
    if (now.equals(old) && (x.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) return;
    if (ok && r.getImportance() < android.app.NotificationManager.IMPORTANCE_DEFAULT) { why(n, "무음 알림이라 건너뜀"); return; }
    if (ok && !r.matchesInterruptionFilter()) { why(n, "방해 금지 중이라 건너뜀"); return; }
    android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    Runnable go = () -> { PanelService p = PanelService.self; why(n, p == null ? "접근성이 꺼져 있음" : p.peek(n)); };
    // 묶음 대표 알림은 안에 든 알림이 따로 없을 때만 보여 준다
    if ((x.flags & Notification.FLAG_GROUP_SUMMARY) != 0) h.postDelayed(() -> {
      for (StatusBarNotification o : all()) if (!o.getKey().equals(k) && n.getGroupKey().equals(o.getGroupKey())) return;
      go.run(); }, 400);
    else h.post(go);
  }
  @Override public void onNotificationRemoved(StatusBarNotification n) {
    known.remove(n.getKey()); said.remove(n.getKey()); PanelService.changed();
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
