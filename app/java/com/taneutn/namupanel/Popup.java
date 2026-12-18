package com.taneutn.namupanel;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.util.*;

/** 새 알림을 잠깐 보여 주고 사라지는 작은 창. 전화처럼 급한 알림은 사라지지 않고 버튼을 함께 보여 준다. */
class Popup {
  final PanelService s; View v; String key; final Runnable end = this::hide;
  Popup(PanelService s) { this.s = s; }

  static boolean urgent(Notification n) { return n.fullScreenIntent != null || Notification.CATEGORY_CALL.equals(n.category) || Notification.CATEGORY_ALARM.equals(n.category); }

  TextView text(CharSequence t, float size, int color, int lines) {
    TextView x = new TextView(s); x.setText(t); x.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, s.dp(size * s.font())); x.setTextColor(color); x.setMaxLines(lines); x.setEllipsize(TextUtils.TruncateAt.END); return x;
  }
  GradientDrawable round(int c, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(s.dp(r)); return g; }

  /** 결과를 사람이 읽을 말로 돌려준다. */
  String show(StatusBarNotification b) {
    Notification n = b.getNotification(); Bundle x = n.extras; boolean dark = s.dark(), urgent = urgent(n);
    CharSequence t = x.getCharSequence(Notification.EXTRA_TITLE), m = x.getCharSequence(Notification.EXTRA_TEXT);
    if (t == null && m == null) return "내용이 없어서 건너뜀";
    hide(); key = b.getKey();
    int ink = dark ? 0xFFFFFFFF : 0xFF17181A, sub = dark ? 0xC8FFFFFF : 0xC817181A;
    LinearLayout all = new LinearLayout(s); all.setOrientation(LinearLayout.VERTICAL); all.setBackground(round(dark ? 0xF2383C3F : 0xF5E4E8EC, 34)); all.setPadding(s.dp(16), s.dp(14), s.dp(18), s.dp(14));
    LinearLayout r = new LinearLayout(s); r.setGravity(Gravity.CENTER_VERTICAL);
    ImageView i = new ImageView(s); try { i.setImageDrawable(s.getPackageManager().getApplicationIcon(b.getPackageName())); } catch (Exception ignored) { }
    r.addView(i, new LinearLayout.LayoutParams(s.dp(44), s.dp(44)));
    LinearLayout c = new LinearLayout(s); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(s.dp(14), 0, 0, 0);
    TextView title = text(t == null ? s.appName(b.getPackageName()) : t, 16, ink, 1); title.setTypeface(Typeface.DEFAULT_BOLD); c.addView(title);
    if (m != null) c.addView(text(m, 15, sub, 2));
    r.addView(c, new LinearLayout.LayoutParams(0, -2, 1)); all.addView(r);
    if (urgent) buttons(all, n, x, ink, dark);
    all.setOnTouchListener(new View.OnTouchListener() {
      float ox, oy;
      @Override public boolean onTouch(View w, MotionEvent e) {
        float dx = e.getRawX() - ox, dy = e.getRawY() - oy;
        switch (e.getActionMasked()) {
          case MotionEvent.ACTION_DOWN: ox = e.getRawX(); oy = e.getRawY(); s.ui.removeCallbacks(end); w.animate().scaleX(.965f).scaleY(.965f).setDuration(120); break;
          case MotionEvent.ACTION_MOVE: if (Math.abs(dx) > Math.abs(dy)) { w.setTranslationX(dx); w.setAlpha(Math.max(.2f, 1 - Math.abs(dx) / s.dp(320))); } else { w.setTranslationX(0); w.setAlpha(1); } break;
          case MotionEvent.ACTION_UP: w.animate().scaleX(1).scaleY(1).setDuration(160);
            if (Math.abs(dx) > s.dp(90) && Math.abs(dx) > Math.abs(dy)) { if (b.isClearable() && NotiService.self != null) NotiService.self.cancelNotification(b.getKey()); hide(); }
            else if (dy < -s.dp(20)) hide();
            else if (dy > s.dp(36)) { hide(); s.mid = true; s.cur = "n"; s.open(); }
            else if (Math.hypot(dx, dy) < s.dp(10)) { hide(); s.openNoti(b); }
            else { w.animate().translationX(0).alpha(1).setDuration(200); later(urgent); } break;
          case MotionEvent.ACTION_CANCEL: w.animate().scaleX(1).scaleY(1).translationX(0).alpha(1).setDuration(200); later(urgent); break;
        }
        return true;
      } });
    int w = Math.min(s.dp(440), s.screen().x - s.dp(24)); WindowManager.LayoutParams l = s.lp(w, -2, 0);
    l.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; l.y = s.statusH() + s.dp(6); l.windowAnimations = R.style.Anim_p; l.setTitle("Namu Panel popup");
    try { s.wm.addView(all, l); v = all; later(urgent); return "표시함"; } catch (Exception e) { Log.e("namupanel", "popup", e); return "오류: " + e.getClass().getSimpleName(); }
  }
  /** 설정에서 눌러 보는 시험용. */
  void demo() {
    Notification n = new Notification.Builder(s, "run").setSmallIcon(R.drawable.ic_stat).setContentTitle("Namu Panel").setContentText(s.t("알림 팝업이 이렇게 나와요")).build();
    show(new StatusBarNotification(s.getPackageName(), s.getPackageName(), 99, null, 0, android.os.Process.myUid(), 0, n, android.os.Process.myUserHandle(), android.os.SystemClock.uptimeMillis()));
  }
  void later(boolean urgent) { s.ui.removeCallbacks(end); s.ui.postDelayed(end, urgent ? 60000 : 5000); }

  /** 전화 받기·거절, 알람 끄기 같은 버튼. */
  void buttons(LinearLayout all, Notification n, Bundle x, int ink, boolean dark) {
    Map<String, PendingIntent> a = new LinkedHashMap<>();
    if (n.actions != null) for (Notification.Action q : n.actions) if (q.actionIntent != null && q.title != null && q.getRemoteInputs() == null && a.size() < 3) a.put(q.title.toString(), q.actionIntent);
    if (a.isEmpty()) { put(a, "거절", x.getParcelable("android.declineIntent")); put(a, "끊기", x.getParcelable("android.hangUpIntent")); put(a, "받기", x.getParcelable("android.answerIntent")); }
    if (a.isEmpty()) return;
    LinearLayout r = new LinearLayout(s); r.setPadding(0, s.dp(12), 0, 0);
    for (Map.Entry<String, PendingIntent> e : a.entrySet()) {
      TextView b = text(e.getKey(), 16, ink, 1); b.setGravity(Gravity.CENTER); b.setBackground(round(dark ? 0x33FFFFFF : 0x1F000000, 23));
      b.setOnClickListener(w -> { hide(); try { s.fire(e.getValue()); } catch (Exception z) { Log.e("namupanel", "action", z); } });
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, s.dp(46), 1); p.setMargins(s.dp(4), 0, s.dp(4), 0); r.addView(b, p);
    }
    all.addView(r);
  }
  void put(Map<String, PendingIntent> a, String k, Parcelable p) { if (p instanceof PendingIntent) a.put(s.t(k), (PendingIntent) p); }
  void hide() { s.ui.removeCallbacks(end); if (v != null) { s.drop(v); v = null; } key = null; }
}
