package com.taneutn.namupanel;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.*;
import android.hardware.input.InputManager;
import android.location.LocationManager;
import android.media.*;
import android.media.session.*;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.*;
import android.provider.*;
import android.service.notification.StatusBarNotification;
import android.telephony.TelephonyManager;
import android.util.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.webkit.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.json.*;
import rikka.shizuku.Shizuku;

/** 맨 위 띠에서 손짓을 받아 패널 창을 띄우고, 패널 화면(assets/index.html)의 요청을 실제 기능에 연결한다. */
public class PanelService extends AccessibilityService {
  static volatile PanelService self;
  final Handler ui = new Handler(Looper.getMainLooper());
  final Map<String, String> icons = new HashMap<>();
  WindowManager wm; View bar, warm; WindowManager.LayoutParams barLp;
  Dialog dlg; WebView web; GradientDrawable bg;
  String cur = "q"; volatile String artKey, art = ""; boolean mid, loaded, torch; String torchId; int wantH = 0; boolean want, jsOk, shotOk; long mute; Bitmap soft, deep; View back; android.animation.ValueAnimator grow;

  /** 접었다 펴거나 화면 배율을 바꿔도 맞도록, 지금 화면의 실제 배율을 읽는다. */
  float den() { if (wm == null) return getResources().getDisplayMetrics().density; DisplayMetrics m = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(m); return m.density; }
  int dp(float v) { return Math.round(v * den()); }
  SharedPreferences pref() { return getSharedPreferences("p", 0); }

  /** 원래 시스템 패널이 열리면 닫고 나무패널을 대신 연다. */
  @Override public void onAccessibilityEvent(AccessibilityEvent e) {
    int et = e.getEventType();
    if (et == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && want && dlg != null && dlg.isShowing()) {
      try {
        String pkg = String.valueOf(e.getPackageName()), cls = String.valueOf(e.getClassName()).toLowerCase(Locale.ROOT);
        if (pkg != null && !pkg.equals(getPackageName())) {
          boolean home = false;
          if (!"com.android.systemui".equals(pkg)) {
            Intent hi = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(hi, PackageManager.MATCH_DEFAULT_ONLY);
            home = ri != null && ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName);
          }
          if (home || cls.contains("launcher") || cls.contains("recents") || cls.contains("overview")) { close(); return; }
        }
      } catch (Exception ignored) { }
    }
    if (et != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !"com.android.systemui".contentEquals(String.valueOf(e.getPackageName()))) return;
    if (!pref().getBoolean("strip", true) || pref().getBoolean("orig", false) || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
    String s = (e.getText() + " " + e.getContentDescription()).toLowerCase(Locale.ROOT), c = String.valueOf(e.getClassName()).toLowerCase(Locale.ROOT);
    boolean q = has(s, sys("accessibility_desc_quick_settings"), "빠른 설정", "クイック設定", "コントロールセンター", "quick settings", "快捷设置", "快速设置", "控制中心", "제어 센터") || c.matches(".*(controlcenter|quicksettings|qspanel).*");
    boolean n = has(s, sys("accessibility_desc_notification_shade"), "알림 창", "通知シェード", "通知パネル", "notification shade", "通知栏", "通知面板") || c.contains("notificationshade");
    if (!q && !n) { if (s.length() > 4) pref().edit().putString("seen", (e.getClassName() + " " + s).substring(0, Math.min(160, (e.getClassName() + " " + s).length()))).apply(); return; }
    long now = SystemClock.uptimeMillis();
    // 손을 대지 않았는데 방금 알림이 왔거나 알람·전화처럼 급한 알림이 떠 있다면,
    // 원래 알림창이 열린 게 아니라 시스템이 알림 팝업을 띄운 것이다. 이때는 나무패널을 내리지 않는다.
    if (now - downAt > 8000 && (now - NotiService.postedAt < 10000 || urgentActive())) return;
    boolean again = now < mute; mute = now + 900; hush();
    if (!again) log("event " + (q ? "qs" : "shade"));
    if (again || want || dlg != null && dlg.isShowing()) return;
    // 시스템이 손짓을 가로챈 경우: 어느 쪽인지는 실제로 손가락이 닿은 자리로 정한다
    if (now - downAt < 8000 && !getSystemService(KeyguardManager.class).isKeyguardLocked()) { zone(downX); }
    else { cur = q ? "q" : "n"; mid = false; }
    ui.postDelayed(() -> { if (!want && (dlg == null || !dlg.isShowing())) { own = true; open(); } }, 120);
  }
  static boolean has(String s, String... w) { for (String x : w) if (x != null && x.length() > 1 && s.contains(x.toLowerCase(Locale.ROOT).replaceAll("[.。]$", ""))) return true; return false; }
  String sys(String name) { try { android.content.res.Resources r = getPackageManager().getResourcesForApplication("com.android.systemui"); return r.getString(r.getIdentifier(name, "string", "com.android.systemui")); } catch (Exception e) { return null; } }
  /** 지금 떠 있는 알림 중에 알람·전화·전체 화면처럼 급한 알림이 있는지. */
  boolean urgentActive() {
    for (StatusBarNotification n : NotiService.all()) try { Notification x = n.getNotification(); if (x != null && Popup.urgent(x)) return true; } catch (Exception ignored) { }
    return false;
  }
  final Popup popup = new Popup(this);
  boolean popOn() { return pref().getBoolean("pop", false) && canSec(); }
  /** 새 알림이 왔을 때. 원래 팝업을 꺼 둔 경우에만 대신 보여 준다. */
  String peek(StatusBarNotification n) {
    if (self != this || !popOn()) return "Namu 알림 팝업이 꺼져 있음";
    if (dlg != null && dlg.isShowing()) {
      // 패널이 열려 있어도 알람·전화 같은 급한 알림은 패널을 접고 팝업으로 보여 준다
      if (!Popup.urgent(n.getNotification())) return "패널이 열려 있어서 건너뜀";
      close();
    }
    if (!getSystemService(PowerManager.class).isInteractive() || getSystemService(KeyguardManager.class).isKeyguardLocked()) return "잠금 화면이라 건너뜀";
    return popup.show(n);
  }
  /** 원래 알림 팝업을 끄거나 되돌린다. 나무패널이 멈추면 반드시 되돌린다. */
  void applyPop(boolean alive) {
    if (!canSec()) return; boolean off = alive && pref().getBoolean("pop", false);
    try { if (off || pref().getBoolean("popSet", false)) { Settings.Global.putInt(getContentResolver(), "heads_up_notifications_enabled", off ? 0 : 1); pref().edit().putBoolean("popSet", off).apply(); } } catch (Exception e) { Log.e("namupanel", "pop", e); }
    if (!off) popup.hide();
  }
  void openNoti(StatusBarNotification n) {
    PendingIntent p = n.getNotification().contentIntent != null ? n.getNotification().contentIntent : n.getNotification().fullScreenIntent;
    if (p != null) try { fire(p); if ((n.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0 && NotiService.self != null) NotiService.self.cancelNotification(n.getKey()); } catch (Exception e) { Log.e("namupanel", "open", e); }
  }
  long hushUntil; boolean touching;
  /** 손가락이 닿아 있는 동안과 정한 시간까지 원래 패널을 계속 닫는다. 천천히 내리면 원래 패널이 손가락을 따라 다시 내려오기 때문이다. */
  final Runnable hushNow = this::hushLoop;
  void hushLoop() {
    ui.removeCallbacks(hushNow); long now = SystemClock.uptimeMillis();
    if (getSystemService(KeyguardManager.class).isKeyguardLocked() || !pref().getBoolean("strip", true)) return;
    shade();
    if (touching && now - downAt < 15000 || now < hushUntil) ui.postDelayed(hushNow, 150);
  }
  /** 원래 패널은 손가락을 따라 다시 내려올 수 있어서, 잠깐 동안 여러 번 닫는다. */
  void hush() { hush(900); }
  void hush(long ms) { hushUntil = Math.max(hushUntil, SystemClock.uptimeMillis() + ms); hushLoop(); }
  void shade() {
    if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
    else try { sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (Exception ignored) { }
  }
  @Override public void onInterrupt() { }
  @Override protected void onServiceConnected() {
    self = this; wm = (WindowManager) getSystemService(WINDOW_SERVICE); cur = pref().getString("last", "q"); lastScr = screen(); shape = shape(getResources().getConfiguration());
    try {
      CameraManager cm = getSystemService(CameraManager.class);
      for (String id : cm.getCameraIdList()) if (Boolean.TRUE.equals(cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) { torchId = id; break; }
      torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { if (id.equals(torchId)) { torch = on; changed(); } }
        @Override public void onTorchStrengthLevelChanged(String id, int n) { if (id.equals(torchId)) { beam = n; changed(); } } };
      cm.registerTorchCallback(torchCb, ui);
      if (Build.VERSION.SDK_INT >= 33 && torchId != null) {
        CameraCharacteristics c = cm.getCameraCharacteristics(torchId); Integer x = c.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL), d = c.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL);
        if (x != null) beamMax = x; beam = Math.min(beamMax, pref().getInt("beam", d == null ? 1 : d));
      }
    } catch (Exception ignored) { }
    front(); strip(); applyPop(true); NotiService.wake(this);
    try { getSystemService(InputManager.class).registerInputDeviceListener(penInput, ui); } catch (Exception ignored) { }
    try {
      IntentFilter pf = new IntentFilter(); pf.addAction(BluetoothAdapter.ACTION_STATE_CHANGED); pf.addAction(BluetoothDevice.ACTION_ACL_CONNECTED); pf.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); pf.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
      registerReceiver(penBt, pf);
    } catch (Exception ignored) { }
    ui.removeCallbacks(tick); ui.postDelayed(tick, 5000);
    getSystemService(android.hardware.display.DisplayManager.class).registerDisplayListener(disp, ui);
    Shizuku.addBinderReceivedListenerSticky(shizukuOn, ui);
    IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF); f.addAction(Intent.ACTION_USER_PRESENT); registerReceiver(lock, f);
    try { registerReceiver(closeDlg, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (Exception ignored) { }
    ui.postDelayed(() -> { if (self == this && web == null) make(); }, 800);
  }
  @Override public boolean onUnbind(Intent i) { clean(); return super.onUnbind(i); }
  @Override public void onDestroy() { clean(); super.onDestroy(); }
  CameraManager.TorchCallback torchCb;
  void clean() {
    ui.removeCallbacksAndMessages(null);
    if (self != null) { popup.hide(); applyPop(false); if (torchCb != null) getSystemService(CameraManager.class).unregisterTorchCallback(torchCb); getSystemService(android.hardware.display.DisplayManager.class).unregisterDisplayListener(disp); try { unregisterReceiver(lock); } catch (Exception ignored) { } Shizuku.removeBinderReceivedListener(shizukuOn); if (pref().getBoolean("blocked", false)) Shell.block(false); }
    try { getSystemService(InputManager.class).unregisterInputDeviceListener(penInput); } catch (Exception ignored) { }
    try { unregisterReceiver(penBt); } catch (Exception ignored) { }
    try { unregisterReceiver(closeDlg); } catch (Exception ignored) { }
    scanStop(); self = null; close(); drop(bar); drop(warm); bar = warm = null;
    if (web != null) { web.destroy(); web = null; dlg = null; loaded = false; }
  }
  /** 안드로이드 17부터는 포그라운드 서비스가 아니면 음량 변경이 조용히 무시된다. */
  boolean fg; String fgErr = "";
  @Override public int onStartCommand(Intent i, int f, int id) { wm = wm == null ? (WindowManager) getSystemService(WINDOW_SERVICE) : wm; front(); if (self == null) stopSelf(); return START_NOT_STICKY; }
  int beam = 1, beamMax = 1;
  /** 손전등 세기. 0이면 끈다. */
  void beam(double v) {
    try {
      CameraManager cm = getSystemService(CameraManager.class); int n = (int) Math.round(v / 100 * beamMax);
      if (n < 1) { if (torch) cm.setTorchMode(torchId, false); return; }
      if (torch && n == beam) return;
      beam = n; pref().edit().putInt("beam", n).apply(); light();
    } catch (Exception e) { Log.e("namupanel", "beam", e); }
  }
  void light() throws Exception {
    CameraManager cm = getSystemService(CameraManager.class);
    if (Build.VERSION.SDK_INT >= 33 && beamMax > 1) cm.turnOnTorchWithStrengthLevel(torchId, Math.max(1, Math.min(beamMax, beam))); else cm.setTorchMode(torchId, true);
  }
  void front() {
    if (fg) return;
    try {
      nm().createNotificationChannel(new NotificationChannel("run", "Namu Panel", NotificationManager.IMPORTANCE_MIN));
      Notification n = new Notification.Builder(this, "run").setSmallIcon(R.drawable.ic_stat).setContentTitle("Namu Panel").setContentIntent(PendingIntent.getActivity(this, 2, self((String) null), PendingIntent.FLAG_IMMUTABLE)).build();
      if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(7, n);
      fg = true; fgErr = "";
    } catch (Exception e) { fgErr = e.getClass().getSimpleName(); Log.e("namupanel", "front", e); }
  }
  /** 언어를 바꾼 뒤 패널 화면을 새로 읽는다. */
  void relang() { close(); if (web != null) { loaded = false; web.reload(); } }
  final Shizuku.OnBinderReceivedListener shizukuOn = this::applyBlock;
  /** 잠금 화면에서는 원래 알림창을 쓸 수 있게 풀어 두고, 잠금을 풀면 다시 막는다. */
  final BroadcastReceiver closeDlg = new BroadcastReceiver() {
    @Override public void onReceive(Context c, Intent i) {
      if (i == null) return;
      String r = i.getStringExtra("android.intent.extra.reason");
      if (r == null || "home".equals(r) || "recentapps".equals(r) || "recent_apps".equals(r)) ui.post(PanelService.this::close);
    }
  };
  final BroadcastReceiver lock = new BroadcastReceiver() {
    @Override public void onReceive(Context c, Intent i) { if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) { if (wantBlock()) Shell.block(false); } else applyBlock(); }
  };
  boolean wantBlock() { return pref().getBoolean("block", false) && pref().getBoolean("strip", true) && !pref().getBoolean("orig", false); }
  void applyBlock() {
    if (!Shell.ready()) return;
    Shell.grant(this);
    if (wantBlock() && !getSystemService(KeyguardManager.class).isKeyguardLocked()) { Shell.block(true); pref().edit().putBoolean("blocked", true).apply(); }
    else if (pref().getBoolean("blocked", false)) { Shell.block(false); if (!wantBlock()) pref().edit().putBoolean("blocked", false).apply(); }
  }
  Point lastScr = new Point();
  /** 접거나 펴고 돌릴 때 손짓 띠를 새 화면에 맞춘다. */
  final android.hardware.display.DisplayManager.DisplayListener disp = new android.hardware.display.DisplayManager.DisplayListener() {
    @Override public void onDisplayAdded(int i) { }
    @Override public void onDisplayRemoved(int i) { }
    @Override public void onDisplayChanged(int i) { if (i != Display.DEFAULT_DISPLAY || self == null) return; Point p = screen(); if (p.equals(lastScr)) return; lastScr = p; close(); strip(); }
  };
  void drop(View v) { if (v != null) try { wm.removeView(v); } catch (Exception ignored) { } }
  @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c);
    String k = shape(c);
    if (k.equals(shape)) { if (dlg != null && dlg.isShowing()) { place(); changed(); } return; } // 다크 모드만 바뀌면 닫지 않고 색만 바꾼다
    shape = k; close(); strip();
    scrap(); ui.removeCallbacks(remake); ui.postDelayed(remake, 600);
  }
  /** 시스템 글자 크기. 버튼 글자가 잘리지 않게 1.5배까지만 따라간다. */
  float font() { return Math.max(.8f, Math.min(1.5f, getResources().getConfiguration().fontScale)); }
  static String shape(Configuration c) { return c.fontScale + "/" + c.densityDpi + "/" + c.screenWidthDp + "/" + c.screenHeightDp + "/" + c.getLocales().get(0); }
  String shape = ""; final Runnable remake = () -> { if (self == this && web == null) make(); };
  /** 화면 크기나 배율이 바뀌면 예전 배율이 남지 않게 패널 화면을 새로 만든다. */
  void scrap() { if (web == null) return; WebView w = web; web = null; dlg = null; loaded = false; if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w); w.destroy(); drop(back); back = null; soft = deep = null; }

  int statusH() {
    if (Build.VERSION.SDK_INT >= 30) try { int t = wm.getMaximumWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top; if (t > 0) return t; } catch (Exception ignored) { }
    int id = getResources().getIdentifier("status_bar_height", "dimen", "android"); return id > 0 ? getResources().getDimensionPixelSize(id) : dp(28); }
  Point screen() { Point p = new Point(); wm.getDefaultDisplay().getRealSize(p); return p; }
  WindowManager.LayoutParams lp(int w, int h, int flags) {
    WindowManager.LayoutParams l = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
      flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
    l.gravity = Gravity.TOP | Gravity.START; edge(l); return l;
  }
  void edge(WindowManager.LayoutParams l) {
    if (Build.VERSION.SDK_INT >= 30) { l.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; l.setFitInsetsTypes(0); }
    else l.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
  }

  int briSent = -1; long briAt;
  int volWant = -1; long volAt; boolean volBusy;
  final Runnable volSet = this::applyVol, volCheck = this::checkVol;
  /** 끄는 동안 단계가 바뀔 때만, 최대 0.06초에 한 번 보낸다. */
  void vol(double v) {
    int n = (int) Math.round(v / 100 * am().getStreamMaxVolume(AudioManager.STREAM_MUSIC)); if (n == volWant && volBusy) return;
    volWant = n; volBusy = true; ui.removeCallbacks(volSet); ui.postDelayed(volSet, Math.max(0, volAt + 60 - SystemClock.uptimeMillis()));
  }
  void applyVol() {
    volAt = SystemClock.uptimeMillis(); front();
    try { if (am().getStreamVolume(AudioManager.STREAM_MUSIC) != volWant) am().setStreamVolume(AudioManager.STREAM_MUSIC, volWant, 0); } catch (Exception e) { Log.e("namupanel", "vol", e); }
    ui.removeCallbacks(volCheck); ui.postDelayed(volCheck, 250);
  }
  /** 시스템이 무시했으면 재생 중인 앱의 미디어 세션으로 다시 시도한다. */
  void checkVol() {
    int aim = volWant, got = am().getStreamVolume(AudioManager.STREAM_MUSIC); MediaController m = got == volWant ? null : player();
    boolean sh = got != volWant && Shell.ready();
    if (sh) Shell.run(null, "cmd", "media_session", "volume", "--stream", "3", "--set", String.valueOf(volWant));
    else if (m != null) try { m.setVolumeTo(volWant, 0); } catch (Exception ignored) { }
    ui.postDelayed(() -> {
      if (aim != volWant) return;
      int now = am().getStreamVolume(AudioManager.STREAM_MUSIC); volBusy = false;
      pref().edit().putString("vol", "SDK" + Build.VERSION.SDK_INT + " fg=" + fg + fgErr + " want=" + volWant + " first=" + got + " now=" + now + " fixed=" + am().isVolumeFixed()).apply();
      if (now != volWant) js("NP.volFail()");
    }, sh ? 900 : m == null ? 0 : 250);
  }

  void strip() {
    drop(bar); bar = new View(this);
    boolean on = pref().getBoolean("strip", true);
    int over = dp(12); // 화면 맨 끝 줄도 잡히도록 띠를 화면 바깥에서 시작한다
    barLp = lp(-1, on ? statusH() + dp(pref().getInt("tall", 0)) + over : 1, on ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    if (on) barLp.y = -over;
    bar.setOnTouchListener(new View.OnTouchListener() {
      float x, y, ly; boolean hit;
      @Override public boolean onTouch(View v, MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) { x = e.getRawX(); ly = y = e.getRawY(); hit = false; downX = x / screen().x; downAt = SystemClock.uptimeMillis(); touching = true; }
        else if (e.getAction() == MotionEvent.ACTION_MOVE) { ly = e.getRawY(); if (!hit && ly - y > dp(5)) { hit = true; log("swipe"); pull(downX); } }
        else if (e.getAction() == MotionEvent.ACTION_CANCEL) {
          // 시스템이 가져가면 손을 언제 떼는지 알 수 없으므로 넉넉히 닫는다
          touching = false; boolean late = !hit && (ly - y >= dp(1) || y < dp(6)); if (late) { hit = true; log("taken"); pull(downX); }
          if (hit && own) hush(5000);
        }
        else if (e.getAction() == MotionEvent.ACTION_UP) { touching = false; if (hit && own) hush(); }
        return true;
      } });
    try { wm.addView(bar, barLp); } catch (Exception e) { Log.e("namupanel", "strip", e); bar = null; ui.postDelayed(() -> { if (self == this && bar == null) strip(); }, 2000); }
  }
  /** 마지막으로 쓸어내린 것이 나무패널용이었는지. 일부러 원래 패널을 연 때는 닫지 않는다. */
  boolean own;
  float downX; long downAt, shownAt;
  /** 왼쪽은 알림창, 오른쪽은 퀵패널, 설정한 너비의 가운데는 마지막에 쓴 창. */
  void zone(float at) {
    if (pref().getBoolean("swap", false)) at = 1 - at;
    if (pref().getString("split", "half").equals("one")) { mid = false; cur = at > .7f ? "q" : "n"; return; }
    float h = pref().getInt("mid", 20) / 200f; mid = Math.abs(at - .5f) < h; if (!mid) cur = at < .5f ? "n" : "q"; }
  void log(String s) { pref().edit().putString("act", s + " x=" + Math.round(downX * 100) + "% sb=" + statusH() + " scr=" + screen().x).apply(); }
  void pull(float at) {
    own = false; hushUntil = 0; ui.removeCallbacks(hushNow);
    if (getSystemService(KeyguardManager.class).isKeyguardLocked()) { zone(at); performGlobalAction((mid ? at >= .5f : cur.equals("q")) ? GLOBAL_ACTION_QUICK_SETTINGS : GLOBAL_ACTION_NOTIFICATIONS); return; }
    if (at > .95f && pref().getBoolean("orig", false)) { close(); ui.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS), 60); return; }
    zone(at);
    pref().edit().putString("last", cur).apply(); own = true; mute = SystemClock.uptimeMillis() + 900; open(); hush();
  }

  /** 패널 밖에서 쓸어내리면 그쪽 창을 열고, 그냥 누르면 닫는다. */
  class Pane extends Dialog {
    boolean out, near, hit; float x, y;
    Pane(Context c) { super(c); }
    @Override public void onBackPressed() { if (web == null || !loaded) PanelService.this.close(); else web.evaluateJavascript("NP.back()", r -> { if (!"1".equals(r)) PanelService.this.close(); }); }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        View d = getWindow().getDecorView(); x = e.getRawX(); y = e.getRawY(); hit = false;
        out = e.getX() < 0 || e.getY() < 0 || e.getX() > d.getWidth() || e.getY() > d.getHeight();
        // 테두리 바로 바깥을 잘못 눌렀거나 막 열린 직후라면 닫지 않는다
        int m = dp(36); near = e.getX() > -m && e.getY() > -m && e.getX() < d.getWidth() + m && e.getY() < d.getHeight() + m || SystemClock.uptimeMillis() - shownAt < 350;
      }
      if (!out) return super.dispatchTouchEvent(e);
      if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !hit && e.getRawY() - y > dp(24) && e.getRawY() - y > Math.abs(e.getRawX() - x)) { hit = true; pull(x / screen().x); }
      else if (hit && own && (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) hush();
      else if (e.getActionMasked() == MotionEvent.ACTION_UP && !hit && !near) PanelService.this.close();
      return true;
    }
  }

  void make() {
    web = new WebView(this); web.setBackgroundColor(0); web.setOverScrollMode(View.OVER_SCROLL_NEVER); web.setOnLongClickListener(v -> true); web.setHapticFeedbackEnabled(false);
    WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setTextZoom(Math.round(100 * font())); s.setUseWideViewPort(true); s.setLoadWithOverviewMode(false); s.setSupportZoom(false); s.setBuiltInZoomControls(false);
    int ww = width(cur), hh = maxH(); web.measure(View.MeasureSpec.makeMeasureSpec(ww, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY)); web.layout(0, 0, ww, hh); s.setBlockNetworkLoads(true);
    web.addJavascriptInterface(new Bridge(), "Native");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
      @Override public void onPageFinished(WebView v, String u) { loaded = true; if (want) open(); } });
    web.loadUrl("file:///android_asset/index.html");
    dlg = new Pane(new ContextThemeWrapper(this, R.style.Panel)); 
    // 안쪽 화면은 늘 최대 높이로 두고 창만 늘이고 줄인다. 매 순간 다시 배치되어 틀어지는 것을 막는다
    android.widget.FrameLayout box = new android.widget.FrameLayout(this); box.addView(web, new android.widget.FrameLayout.LayoutParams(-1, maxH(), Gravity.TOP));
    dlg.setContentView(box, new ViewGroup.LayoutParams(-1, -1)); dlg.setCanceledOnTouchOutside(true);
    dlg.setOnDismissListener(d -> { if (web != null && !want && !dlg.isShowing()) { js("NP.closed()"); web.onPause(); drop(back); back = null; soft = deep = null; } });
    bg = new GradientDrawable(); bg.setCornerRadius(dp(44));
    Window w = dlg.getWindow(); w.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY); w.setFormat(PixelFormat.TRANSLUCENT);
    w.setBackgroundDrawable(bg); w.setGravity(Gravity.TOP | Gravity.START); 
    w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  }
  boolean dark() { return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }
  /** 지금 cur/mid 위치로 연다. 이미 열려 있으면 닫히는 움직임과 겹쳐 새 자리에서 열린다. */
  void open() {
    if (bar == null) return;
    want = true; front(); popup.hide();
    if (web == null) { make(); return; }
    if (!loaded) return;
    boolean again = dlg.isShowing();
    if (again) dlg.dismiss(); else { drop(back); back = null; soft = deep = null; }
    jsOk = false; shotOk = again || sysBlur() || level() == 0 || Build.VERSION.SDK_INT < 30;
    if (!shotOk) shoot();
    web.onResume();
    web.evaluateJavascript("NP.open('" + cur + "')", v -> { jsOk = true; ui.postDelayed(this::ready, 16); });
    ui.removeCallbacks(reveal); ui.postDelayed(reveal, 450);
  }
  void ready() { if (jsOk && shotOk) reveal(); }
  boolean sysBlur() { return Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled(); }
  int level() { return pref().getInt("blur2", 10); }
  /** 0=불투명, 100=완전 투명. 기본은 10%만 투명. */
  int opa() { return Math.max(0, Math.min(90, pref().getInt("opa", 10))); }
  int panelTint() { int a = Math.round(255 * (100 - opa()) / 100f); return (a << 24) | (dark() ? 0x4C5053 : 0xE4E8EC); }
  /** 패널 자체의 흐림(dp). 배경 흐림 설정을 따라간다. */
  float panelBlur() { return Math.min(38, level() * .9f); }
  @android.annotation.TargetApi(30) void shoot() {
    try {
      takeScreenshot(Display.DEFAULT_DISPLAY, Runnable::run, new TakeScreenshotCallback() {
        @Override public void onSuccess(ScreenshotResult r) {
          Bitmap a = null, b = null;
          try (android.hardware.HardwareBuffer h = r.getHardwareBuffer()) {
            Bitmap x = Bitmap.wrapHardwareBuffer(h, r.getColorSpace()).copy(Bitmap.Config.ARGB_8888, false);
            Bitmap s = Bitmap.createScaledBitmap(x, Math.max(1, x.getWidth() / 8), Math.max(1, x.getHeight() / 8), true); if (s != x) x.recycle();
            a = Glass.blur(s, Math.round(level() * .19f)); b = Glass.blur(s, Math.round(dp(panelBlur()) / 8f * .6f));
          } catch (Exception e) { Log.e("namupanel", "blur", e); }
          Bitmap A = a, B = b; ui.post(() -> { if (want && !shotOk) { soft = oldSoft = A; deep = oldDeep = B; shotAt = SystemClock.uptimeMillis(); shotOk = true; ready(); } });
        }
        // 연달아 열면 시스템이 거절하므로 방금 쓴 그림을 다시 쓴다
        @Override public void onFailure(int c) { ui.post(() -> { if (want && !shotOk && SystemClock.uptimeMillis() - shotAt < 4000) { soft = oldSoft; deep = oldDeep; } shotOk = true; ready(); }); } });
    } catch (Exception e) { shotOk = true; }
  }
  Bitmap oldSoft, oldDeep; long shotAt;
  final Runnable reveal = this::reveal;
  void reveal() {
    ui.removeCallbacks(reveal);
    if (!want || dlg == null || bar == null) return;
    if (fade != null) fade.cancel();
    clear = 1; want = false; shotOk = true; place();
    if (soft != null && back == null && level() > 0) {
      back = new View(this); back.setBackground(new BitmapDrawable(getResources(), soft));
      Point p = screen(); WindowManager.LayoutParams l = lp(p.x, p.y, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE); l.windowAnimations = R.style.Anim_f;
      try { wm.addView(back, l); } catch (Exception e) { back = null; }
    }
    try { dlg.show(); shownAt = SystemClock.uptimeMillis(); js("NP.shown()"); } catch (Exception e) { Log.e("namupanel", "show", e); }
  }
  float clear = 1; Drawable skin; android.animation.ValueAnimator fade;
  /** 밝기·음량 막대를 움직이는 동안 막대만 남기고 패널 바탕과 흐림, 어두움을 걷는다. */
  void solo(boolean on) {
    if (fade != null) fade.cancel();
    if (dlg == null || !dlg.isShowing()) { clear = 1; return; }
    fade = android.animation.ValueAnimator.ofFloat(clear, on ? 0 : 1); fade.setDuration(220); fade.setInterpolator(new android.view.animation.PathInterpolator(.22f, .25f, 0, 1));
    fade.addUpdateListener(a -> {
      if (dlg == null || !dlg.isShowing()) { a.cancel(); clear = 1; return; }
      clear = (float) a.getAnimatedValue(); Window w = dlg.getWindow(); WindowManager.LayoutParams x = w.getAttributes(); boolean b = sysBlur() && level() > 0;
      if (skin != null) skin.setAlpha(Math.round(255 * clear)); if (back != null) back.setAlpha(clear);
      x.dimAmount = .2f * clear;
      if (Build.VERSION.SDK_INT >= 31) { w.setBackgroundBlurRadius(b ? Math.round(dp(panelBlur()) * clear) : 0); x.setBlurBehindRadius(b ? Math.round(level() * 1.5f * clear) : 0); }
      w.setAttributes(x);
    });
    fade.start();
  }
  int width(String id) { return Math.min(dp(440), screen().x - 2 * dp(12)); }
  int maxH() { return Math.max(dp(200), screen().y - statusH() - dp(32)); }
  int height() { return Math.min(wantH > 0 ? wantH : dp(600), maxH()); }
  void resize() {
    if (dlg == null || !dlg.isShowing()) return;
    WindowManager.LayoutParams l = dlg.getWindow().getAttributes(); int to = height();
    if (grow != null) grow.cancel();
    if (l.height == to) return;
    grow = android.animation.ValueAnimator.ofInt(l.height, to); grow.setDuration(400); grow.setInterpolator(new android.view.animation.PathInterpolator(.22f, .25f, 0, 1));
    grow.addUpdateListener(a -> { if (dlg == null || !dlg.isShowing()) { a.cancel(); return; } Window w = dlg.getWindow(); WindowManager.LayoutParams x = w.getAttributes(); x.height = (int) a.getAnimatedValue(); w.setAttributes(x); });
    grow.start();
  }
  void place() {
    if (dlg == null) return;
    if (grow != null) grow.cancel();
    Point p = screen(); int m = dp(12), top = statusH() + dp(4), w = width(cur);
    ViewGroup.LayoutParams wl = web.getLayoutParams(); if (wl.height != maxH()) { wl.height = maxH(); web.setLayoutParams(wl); }
    Window win = dlg.getWindow(); boolean blur = sysBlur() && level() > 0;
    int tint = panelTint();
    bg.setColor(tint);
    if (Build.VERSION.SDK_INT >= 31) win.setBackgroundBlurRadius(blur ? Math.round(dp(panelBlur()) * clear) : 0);
    WindowManager.LayoutParams l = win.getAttributes(); edge(l);
    l.token = barLp.token; l.width = w; l.height = height(); l.windowAnimations = R.style.Anim_p;
    l.x = mid ? (p.x - w) / 2 : cur.equals("q") != pref().getBoolean("swap", false) ? p.x - w - m : m; l.y = top; l.dimAmount = .2f * clear;
    if (Build.VERSION.SDK_INT >= 31) { if (blur && level() > 0) l.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND; else l.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND; l.setBlurBehindRadius(blur ? Math.round(level() * 1.5f * clear) : 0); }
    skin = deep != null ? new Glass(deep, p, l.x, l.y, dp(44), tint) : bg; skin.setAlpha(Math.round(255 * clear)); win.setBackgroundDrawable(skin); l.setTitle("Namu Panel");
    win.setAttributes(l);
  }
  /** 투명도 설정이 바뀌면 열려 있는 패널 바탕을 바로 다시 칠한다. */
  void reskin() { if (dlg != null && dlg.isShowing()) place(); }
  void close() { want = false; if (dlg != null && dlg.isShowing()) dlg.dismiss(); }
  void js(String s) { if (web != null && loaded) web.evaluateJavascript(s, null); }
  final Runnable push = () -> { if (dlg != null && dlg.isShowing()) js("NP.sync()"); };
  static void changed() { PanelService s = self; if (s != null) { s.ui.removeCallbacks(s.push); s.ui.postDelayed(s.push, 150); } }
  final Runnable tick = new Runnable() { @Override public void run() { if (self != PanelService.this) return; if (dlg != null && dlg.isShowing()) push.run(); ui.postDelayed(this, 5000); } };
  final InputManager.InputDeviceListener penInput = new InputManager.InputDeviceListener() {
    @Override public void onInputDeviceAdded(int id) { changed(); }
    @Override public void onInputDeviceRemoved(int id) { changed(); }
    @Override public void onInputDeviceChanged(int id) { changed(); }
  };
  final BroadcastReceiver penBt = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { changed(); } };

  String appName(String p) { try { PackageManager m = getPackageManager(); return m.getApplicationLabel(m.getApplicationInfo(p, 0)).toString(); } catch (Exception e) { return p; } }
  synchronized String appIcon(String p) {
    String s = icons.get(p); if (s != null) return s;
    try {
      Drawable d = getPackageManager().getApplicationIcon(p); Bitmap b = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
      d.setBounds(0, 0, 120, 120); d.draw(new Canvas(b)); s = data(b, true);
    } catch (Exception e) { s = ""; }
    icons.put(p, s); return s;
  }
  static String data(Bitmap b, boolean png) {
    ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 82, o);
    return "data:image/" + (png ? "png" : "jpeg") + ";base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP);
  }

  String lastMediaPkg = "";
  MediaController player() {
    if (NotiService.self == null) return null;
    try {
      List<MediaController> l = getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(this, NotiService.class));
      for (MediaController c : l) if (c.getPlaybackState() != null && c.getPlaybackState().getState() == PlaybackState.STATE_PLAYING) return c;
      return l.isEmpty() ? null : l.get(0);
    } catch (Exception e) { return null; }
  }
  JSONObject media() throws JSONException {
    MediaController c = player(); MediaMetadata m = c == null ? null : c.getMetadata(); if (m == null) return null;
    try { String pk = c.getPackageName(); if (pk != null && !pk.equals(lastMediaPkg)) { lastMediaPkg = pk; pref().edit().putString("lastMedia", pk).apply(); } } catch (Exception ignored) { }
    PlaybackState s = c.getPlaybackState(); long pos = s == null ? 0 : s.getPosition(); boolean play = s != null && s.getState() == PlaybackState.STATE_PLAYING;
    if (play) pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
    String t = m.getString(MediaMetadata.METADATA_KEY_TITLE), a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
    Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART); if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART); if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
    String k = t + "|" + a + (b == null ? "" : b.getWidth());
    if (!k.equals(artKey)) {
      artKey = k; art = "";
      if (b != null) try { float f = Math.min(1, 640f / b.getWidth()); Bitmap x = b.copy(Bitmap.Config.ARGB_8888, false); art = data(Bitmap.createScaledBitmap(x, Math.max(1, Math.round(b.getWidth() * f)), Math.max(1, Math.round(b.getHeight() * f)), true), false); } catch (Exception ignored) { }
    }
    return new JSONObject().put("title", t == null ? appName(c.getPackageName()) : t).put("artist", a == null ? "" : a).put("pos", pos / 1000).put("dur", Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION)) / 1000).put("playing", play).put("art", art.isEmpty() ? "" : artKey);
  }

  String ssid() {
    try {
      WifiManager w = getApplicationContext().getSystemService(WifiManager.class); String s = w.getConnectionInfo().getSSID();
      if (s != null && !s.contains("unknown ssid")) return s.replaceAll("^\"|\"$", "");
      return w.getConnectionInfo().getNetworkId() != -1 || onWifi() ? t("연결됨") : "";
    } catch (Exception e) { return ""; }
  }
  boolean onWifi() {
    android.net.ConnectivityManager c = getSystemService(android.net.ConnectivityManager.class); android.net.NetworkCapabilities n = c.getNetworkCapabilities(c.getActiveNetwork());
    return n != null && n.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
  }

  boolean granted(String p) { return checkSelfPermission("android.permission." + p) == PackageManager.PERMISSION_GRANTED; }
  /** Wi-Fi 상세 창: 지금 연결된 것과 주변에서 보이는 이름. */
  String wifiList() {
    try {
      WifiManager w = getApplicationContext().getSystemService(WifiManager.class); boolean loc = granted("ACCESS_FINE_LOCATION");
      JSONObject o = new JSONObject().put("perm", loc); JSONArray l = new JSONArray(); String cur = onWifi() ? ssid() : "";
      o.put("cur", cur).put("level", WifiManager.calculateSignalLevel(w.getConnectionInfo().getRssi(), 4));
      if (loc && w.isWifiEnabled()) {
        List<android.net.wifi.ScanResult> r = new ArrayList<>(w.getScanResults()); r.sort((a, b) -> b.level - a.level); Set<String> seen = new HashSet<>(); seen.add(cur); seen.add("");
        for (android.net.wifi.ScanResult s : r) if (s.SSID != null && seen.add(s.SSID) && l.length() < 20) l.put(new JSONObject().put("name", s.SSID).put("level", WifiManager.calculateSignalLevel(s.level, 4)).put("lock", s.capabilities.matches(".*(WPA|WEP|SAE|EAP).*")));
      }
      return o.put("list", l).toString();
    } catch (Exception e) { Log.e("namupanel", "wifi", e); return "{\"list\":[]}"; }
  }
  final Map<String, JSONObject> found = new LinkedHashMap<>(); BroadcastReceiver finder; final Runnable scanEnd = this::scanStop;
  static String look(android.bluetooth.BluetoothClass k) { int c = k == null ? 0 : k.getMajorDeviceClass(); return c == 0x400 ? "ear" : c == 0x100 ? "tv" : c == 0x200 ? "phone" : "bt"; }
  boolean canScan() { return Build.VERSION.SDK_INT >= 31 ? granted("BLUETOOTH_SCAN") && granted("BLUETOOTH_CONNECT") : granted("ACCESS_FINE_LOCATION"); }
  android.bluetooth.BluetoothAdapter bta() { return getSystemService(android.bluetooth.BluetoothManager.class).getAdapter(); }
  /** 새 기기와 네트워크를 10초 동안 찾는다. */
  void scan(String k) {
    scanStop();
    try {
      if (k.equals("wifi")) { if (Shell.ready()) Shell.run(null, "cmd", "wifi", "start-scan"); else getApplicationContext().getSystemService(WifiManager.class).startScan(); return; }
      if (!canScan() || bta() == null || !bta().isEnabled()) return;
      synchronized (found) { found.clear(); }
      finder = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
          try {
            android.bluetooth.BluetoothDevice d = i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE); String n = i.getStringExtra(android.bluetooth.BluetoothDevice.EXTRA_NAME);
            if (n == null) n = d.getName(); if (n == null || n.trim().isEmpty() || d.getBondState() == android.bluetooth.BluetoothDevice.BOND_BONDED) return;
            synchronized (found) { found.put(d.getAddress(), new JSONObject().put("name", n).put("addr", d.getAddress()).put("kind", look(d.getBluetoothClass()))); }
          } catch (Exception e) { Log.e("namupanel", "found", e); }
        } };
      IntentFilter f = new IntentFilter(android.bluetooth.BluetoothDevice.ACTION_FOUND); f.addAction(android.bluetooth.BluetoothDevice.ACTION_NAME_CHANGED); registerReceiver(finder, f);
      bta().startDiscovery(); ui.postDelayed(scanEnd, 10000);
    } catch (Exception e) { Log.e("namupanel", "scan", e); }
  }
  void scanStop() {
    ui.removeCallbacks(scanEnd); if (finder == null) return;
    try { unregisterReceiver(finder); } catch (Exception ignored) { } finder = null;
    try { bta().cancelDiscovery(); } catch (Exception ignored) { }
  }
  /** 새 기기 등록. 확인 창은 시스템이 띄우므로 패널을 닫는다. */
  void pair(String addr) {
    scanStop(); close();
    try {
      android.widget.Toast.makeText(this, t("기기를 등록하는 중…"), android.widget.Toast.LENGTH_SHORT).show();
      if (!bta().getRemoteDevice(addr).createBond()) set(Settings.ACTION_BLUETOOTH_SETTINGS);
    } catch (Exception e) { Log.e("namupanel", "pair", e); set(Settings.ACTION_BLUETOOTH_SETTINGS); }
  }
  /** 블루투스 상세 창: 등록된 기기와 연결 여부. */
  String btList() {
    try {
      boolean ok = Build.VERSION.SDK_INT < 31 || granted("BLUETOOTH_CONNECT"); JSONArray l = new JSONArray(); JSONObject o = new JSONObject().put("perm", ok && canScan());
      android.bluetooth.BluetoothAdapter a = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
      if (ok && a != null && a.isEnabled()) {
        Set<String> live = new HashSet<>(); for (AudioDeviceInfo d : outs()) if ("bt".equals(kind(d.getType()))) { live.add(d.getAddress()); live.add(d.getProductName().toString()); }
        for (android.bluetooth.BluetoothDevice d : a.getBondedDevices()) {
          String n = d.getAlias() == null ? d.getName() : d.getAlias(); int bat = -1; boolean on = live.contains(d.getAddress()) || live.contains(n) || live.contains(d.getName());
          try { on |= (boolean) d.getClass().getMethod("isConnected").invoke(d); bat = (int) d.getClass().getMethod("getBatteryLevel").invoke(d); } catch (Throwable ignored) { }
          l.put(new JSONObject().put("name", n == null ? d.getAddress() : n).put("on", on).put("bat", on ? bat : -1).put("kind", look(d.getBluetoothClass())));
        }
      }
      synchronized (found) { o.put("found", new JSONArray(found.values())); }
      return o.put("list", l).toString();
    } catch (Exception e) { Log.e("namupanel", "bt", e); return "{\"list\":[]}"; }
  }

  static String kind(int t) {
    switch (t) {
      case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "spk";
      case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: case 26: case 27: return "bt";
      case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_USB_HEADSET: case AudioDeviceInfo.TYPE_USB_DEVICE: case AudioDeviceInfo.TYPE_LINE_ANALOG: return "ear";
      case AudioDeviceInfo.TYPE_HDMI: case AudioDeviceInfo.TYPE_HDMI_ARC: case AudioDeviceInfo.TYPE_DOCK: return "tv";
    }
    return null;
  }
  AudioDeviceInfo[] outs() { return am().getDevices(AudioManager.GET_DEVICES_OUTPUTS); }
  /** 지금 소리가 나가는 기기의 종류와 주소. */
  String active() {
    if (Build.VERSION.SDK_INT >= 33) try {
      for (AudioDeviceInfo d : am().getAudioDevicesForAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())) if (kind(d.getType()) != null) return kind(d.getType()) + d.getAddress();
    } catch (Exception ignored) { }
    AudioDeviceInfo s = null;
    for (AudioDeviceInfo d : outs()) { String k = kind(d.getType()); if (k == null) continue; if (k.equals("bt") && am().isBluetoothA2dpOn()) return k + d.getAddress(); if (k.equals("spk")) { if (s == null) s = d; } else if (!k.equals("bt")) s = d; }
    return s == null ? "" : kind(s.getType()) + s.getAddress();
  }
  /** 지금 쓰는 출력이 이어폰·헤드셋인지. 유선은 종류로, 블루투스는 연결된 기기의 등급으로 가린다. */
  boolean earOut() {
    String a = active(); if (a.startsWith("ear")) return true; if (!a.startsWith("bt")) return false;
    try {
      android.bluetooth.BluetoothAdapter ad = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter(); if (ad == null) return false;
      String addr = a.substring(2);
      for (android.bluetooth.BluetoothDevice d : ad.getBondedDevices()) {
        android.bluetooth.BluetoothClass c = d.getBluetoothClass(); int dc = c == null ? 0 : c.getDeviceClass(), mc = c == null ? 0 : c.getMajorDeviceClass();
        if (!(dc == 0x404 || dc == 0x408 || dc == 0x410 || (dc == 0 && mc == 0x400))) continue;
        boolean on = addr.length() > 0 && addr.equalsIgnoreCase(String.valueOf(d.getAddress()));
        try { on |= (boolean) d.getClass().getMethod("isConnected").invoke(d); } catch (Throwable ignored) { }
        if (on) return true;
      }
    } catch (Throwable ignored) { }
    return false;
  }
  JSONArray devices() throws JSONException {
    JSONArray a = new JSONArray(); Set<String> seen = new HashSet<>(); String now = active();
    String me = getResources().getConfiguration().smallestScreenWidthDp >= 600 && !getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY) ? t("이 태블릿") : t("이 휴대전화");
    for (AudioDeviceInfo d : outs()) {
      String k = kind(d.getType()); if (k == null) continue; String n = k.equals("spk") ? me : k.equals("ear") ? t("유선 이어폰") : d.getProductName().toString();
      if (!seen.add(k + n)) continue;
      a.put(new JSONObject().put("id", k + d.getAddress()).put("kind", k).put("name", n).put("on", (k + d.getAddress()).equals(now) || k.equals("spk") && now.startsWith("spk")));
    }
    return a;
  }
  /** 스피커와 블루투스 사이는 바로 바꿔 보고, 바뀌지 않으면 시스템의 출력 선택 창을 연다. */
  void route(String id) {
    if (id.equals(active())) return;
    if (!id.startsWith("spk") && !id.startsWith("bt")) { switcher(); return; }
    try {
      MediaRouter r = (MediaRouter) getSystemService(MEDIA_ROUTER_SERVICE); MediaRouter.RouteInfo to = null; String name = null;
      for (AudioDeviceInfo d : outs()) if (id.equals(kind(d.getType()) + d.getAddress())) name = d.getProductName().toString();
      if (id.startsWith("spk")) to = r.getDefaultRoute();
      else for (int i = 0; i < r.getRouteCount(); i++) { MediaRouter.RouteInfo x = r.getRouteAt(i); if (x.getDeviceType() == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH && (to == null || String.valueOf(x.getName()).equals(name))) to = x; }
      if (to != null) r.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, to);
    } catch (Exception e) { Log.e("namupanel", "route", e); }
    ui.postDelayed(() -> { if (active().startsWith(id.substring(0, 2))) push.run(); else if (dlg != null && dlg.isShowing()) switcher(); }, 900);
  }
  void switcher() {
    MediaController c = player(); String p = c == null ? getPackageName() : c.getPackageName();
    if (Build.VERSION.SDK_INT >= 31) { close(); sendBroadcast(new Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", p)); }
    else start(new Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", p), new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
  }

  interface Q { boolean get() throws Exception; }
  static int on(Q q) { try { return q.get() ? 1 : 0; } catch (Throwable t) { return 0; } }
  boolean glob(String k) { return Settings.Global.getInt(getContentResolver(), k, 0) != 0; }
  boolean sec(String k) { return Settings.Secure.getInt(getContentResolver(), k, 0) != 0; }
  boolean canSec() { return checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED; }
  AudioManager am() { return getSystemService(AudioManager.class); }
  NotificationManager nm() { return getSystemService(NotificationManager.class); }

  static boolean btOk(Context c) {
    if (Build.VERSION.SDK_INT < 31) return true;
    return c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
  }
  static String btName(BluetoothDevice d) {
    String n = null;
    try { n = d.getName(); } catch (Exception ignored) { }
    if (n == null && Build.VERSION.SDK_INT >= 30) try { n = d.getAlias(); } catch (Exception ignored) { }
    return n == null ? "" : n;
  }
  static boolean penName(String n) {
    if (n == null) return false;
    String s = n.toLowerCase(Locale.ROOT).trim();
    if (s.isEmpty()) return false;
    if (s.matches(".*(headphone|headset|earbud|earphone|buds|speaker|soundbar|mouse|keyboard|watch|band|airpod|freebuds|phone|tv|car|printer|gamepad|controller).*")) return false;
    return s.matches(".*(\\bpen\\b|\\bstylus\\b|precision\\s*pen|tab\\s*pen|smart\\s*pen|lenovo.*(pen|stylus)|ap[56]00[a-z]?|zg38\\w*|\\blpp\\b|\\bmpp\\b).*");
  }
  static boolean isPenBt(BluetoothDevice d) { return d != null && penName(btName(d)); }
  static int hidHost() { try { return BluetoothProfile.class.getField("HID_HOST").getInt(null); } catch (Throwable t) { return 4; } }
  static boolean btConnected(BluetoothManager bm, BluetoothAdapter a, BluetoothDevice d, int profile) {
    try { if (bm.getConnectionState(d, profile) == BluetoothProfile.STATE_CONNECTED) return true; } catch (Throwable ignored) { }
    try { java.lang.reflect.Method m = BluetoothDevice.class.getMethod("isConnected", int.class); Object r = m.invoke(d, profile); if (Boolean.TRUE.equals(r)) return true; } catch (Throwable ignored) { }
    return false;
  }
  /** 레노버 펜(블루투스 스타일러스 입력장치 또는 블루투스 펜)의 연결 상태와 배터리. */
  static JSONObject pen(Context c) {
    JSONObject o = new JSONObject(); boolean on = false; int bat = -1; String src = ""; String name = "";
    try {
      InputManager im = c.getSystemService(InputManager.class);
      if (im != null) for (int id : im.getInputDeviceIds()) {
        InputDevice d = im.getInputDevice(id); if (d == null) continue;
        int s = d.getSources();
        boolean bl = (s & InputDevice.SOURCE_BLUETOOTH_STYLUS) == InputDevice.SOURCE_BLUETOOTH_STYLUS, st = (s & InputDevice.SOURCE_STYLUS) != 0;
        if (!bl && !st) continue;
        boolean hasBat = false; int cap = -1;
        if (Build.VERSION.SDK_INT >= 31) {
          try {
            android.hardware.BatteryState bs = d.getBatteryState();
            if (bs != null && bs.isPresent()) { hasBat = true; float f = bs.getCapacity(); if (f >= 0 && f <= 1) cap = Math.round(f * 100); }
          } catch (Throwable ignored) { }
        }
        if (bl) { on = true; if (src.isEmpty()) src = "btstylus"; if (cap >= 0) bat = cap; if (name.isEmpty() && d.getName() != null) name = d.getName(); }
        else if (st && hasBat) { on = true; if (src.isEmpty()) src = "stylus"; if (cap >= 0) bat = cap; if (name.isEmpty() && d.getName() != null) name = d.getName(); }
      }
    } catch (Throwable ignored) { }
    if (!on && btOk(c)) {
      try {
        BluetoothManager bm = c.getSystemService(BluetoothManager.class); BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a != null && a.isEnabled()) {
          for (int pid : new int[]{BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER, hidHost()}) {
            try { for (BluetoothDevice d : bm.getConnectedDevices(pid)) if (isPenBt(d)) { on = true; src = "bt"; if (name.isEmpty()) { String n = btName(d); if (n != null) name = n; } break; } } catch (Throwable ignored) { }
            if (on) break;
          }
          if (!on) try { for (BluetoothDevice d : a.getBondedDevices()) if (isPenBt(d) && (btConnected(bm, a, d, BluetoothProfile.GATT) || btConnected(bm, a, d, hidHost()))) { on = true; src = "bt"; if (name.isEmpty()) { String n = btName(d); if (n != null) name = n; } break; } } catch (Throwable ignored) { }
        }
      } catch (Throwable ignored) { }
    }
    try { o.put("on", on ? 1 : 0).put("bat", bat).put("src", src).put("name", name); } catch (Exception ignored) { }
    return o;
  }
  /** 펜이 안 잡히면 설정의 감지 기록으로 원인을 확인한다. */
  static String penInfo(Context c) {
    StringBuilder b = new StringBuilder("pen=");
    JSONObject p = pen(c); b.append(p.optInt("on")).append(" bat=").append(p.optInt("bat")).append(" src=").append(p.optString("src"));
    try {
      InputManager im = c.getSystemService(InputManager.class);
      if (im != null) for (int id : im.getInputDeviceIds()) {
        InputDevice d = im.getInputDevice(id); if (d == null) continue;
        int s = d.getSources(); if ((s & InputDevice.SOURCE_STYLUS) == 0 && (s & InputDevice.SOURCE_BLUETOOTH_STYLUS) == 0) continue;
        b.append(" in=").append(d.getName()).append(":").append(Integer.toHexString(s));
        if (Build.VERSION.SDK_INT >= 31) try { android.hardware.BatteryState bs = d.getBatteryState(); if (bs != null && bs.isPresent()) b.append(":bat=").append(Math.round(bs.getCapacity() * 100)); } catch (Throwable ignored) { }
      }
    } catch (Throwable ignored) { }
    if (btOk(c)) try {
      BluetoothManager bm = c.getSystemService(BluetoothManager.class); BluetoothAdapter a = bm == null ? null : bm.getAdapter();
      if (a != null && a.isEnabled()) {
        for (int pid : new int[]{BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER, hidHost()}) try { for (BluetoothDevice d : bm.getConnectedDevices(pid)) b.append(" bt").append(pid).append("=").append(btName(d)); } catch (Throwable ignored) { }
        try { for (BluetoothDevice d : a.getBondedDevices()) { String n = btName(d); if (penName(n)) b.append(" bond=").append(n); } } catch (Throwable ignored) { }
      }
    } catch (Throwable ignored) { }
    return b.toString();
  }
  /** 레노버 설정/기능 화면을 이름으로 찾는다. 기기·언어마다 달라도 열리게 한다. */
  Intent findLenovo(Context c, String... kws) {
    PackageManager pm = c.getPackageManager();
    String[] acts = {"com.android.settings.action.SETTINGS", "com.android.settings.action.IA_SETTINGS", "com.android.settings.action.TEST", "android.service.quicksettings.action.QS_TILE"};
    for (String act : acts) {
      List<android.content.pm.ResolveInfo> rs;
      try { rs = pm.queryIntentActivities(new Intent(act), 0); } catch (Exception e) { continue; }
      for (android.content.pm.ResolveInfo ri : rs) {
        if (ri.activityInfo == null || ri.activityInfo.packageName.equals(c.getPackageName())) continue;
        String label = ""; try { label = String.valueOf(ri.loadLabel(pm)); } catch (Exception ignored) { }
        String s = (label + " " + ri.activityInfo.name).toLowerCase(Locale.ROOT);
        for (String k : kws) if (k.length() > 1 && s.contains(k.toLowerCase(Locale.ROOT))) return new Intent().setClassName(ri.activityInfo.packageName, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      }
    }
    return null;
  }

  String state() {
    try {
      JSONObject o = new JSONObject(); JSONObject pn = pen(this);
      o.put("wifi", on(() -> getApplicationContext().getSystemService(WifiManager.class).isWifiEnabled())).put("bt", on(() -> glob("bluetooth_on"))).put("pen", pn.optInt("on")).put("torch", torch ? 1 : 0)
        .put("rot", on(() -> Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION) == 1)).put("air", on(() -> glob("airplane_mode_on")))
        .put("nfc", on(() -> NfcAdapter.getDefaultAdapter(this).isEnabled())).put("data", on(() -> getSystemService(TelephonyManager.class).isDataEnabled()))
        .put("moon", dark() ? 1 : 0).put("save", on(() -> getSystemService(PowerManager.class).isPowerSaveMode())).put("loc", on(() -> getSystemService(LocationManager.class).isLocationEnabled()))
        .put("dnd", on(() -> nm().getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL)).put("eye", warm != null ? 1 : 0)
        .put("sync", on(ContentResolver::getMasterSyncAutomatically)).put("eq", on(() -> Settings.Global.getInt(getContentResolver(), "dlb_dap_state", 1) == 1))
        .put("vca", on(() -> Settings.Global.getInt(getContentResolver(), "settings_global_video_call_assistant_mode", 0) == 1))
        .put("work", on(() -> Settings.System.getInt(getContentResolver(), "zui_pc_mode", 0) == 1));
      int r = am().getRingerMode();
      double bri = Math.sqrt(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0) * 100;
      return new JSONObject().put("on", o).put("penBat", pn.optInt("bat", -1)).put("penName", pn.optString("name", "")).put("snd", r == AudioManager.RINGER_MODE_NORMAL ? 0 : r == AudioManager.RINGER_MODE_VIBRATE ? 1 : 2)
        .put("vol", am().getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / am().getStreamMaxVolume(AudioManager.STREAM_MUSIC)).put("bri", Math.min(100, bri)).put("step", 100.0 / am().getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        .put("media", media()).put("ssid", ssid()).put("fast", fast()).put("mute", nm().isNotificationPolicyAccessGranted()).put("swap", pref().getBoolean("swap", false)).put("split", pref().getString("split", "half")).put("flash", torch ? beam * 100.0 / beamMax : 0).put("flashMax", beamMax).put("outs", devices()).put("ear", earOut() ? 1 : 0).put("noti", NotiService.list(this)).put("access", NotiService.self != null).toString();
    } catch (Exception e) { Log.e("namupanel", "state", e); return "{}"; }
  }

  String t(String s) { return Lang.t(this, s); }
  boolean has(String p) { try { getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; } }
  /** 실행 아이콘이 없는 앱(모드 및 루틴 등)에서 바깥에 열려 있는 대표 화면을 찾는다. */
  Intent front(String p, String like) {
    Intent i = app(p); if (i != null) return i;
    try { for (android.content.pm.ActivityInfo a : getPackageManager().getPackageInfo(p, PackageManager.GET_ACTIVITIES).activities) if (a.exported && a.enabled && a.permission == null && a.name.matches(like)) return new Intent().setClassName(p, a.name); } catch (Exception ignored) { }
    return null;
  }
  void fire(PendingIntent p) throws PendingIntent.CanceledException {
    Bundle o = null;
    if (Build.VERSION.SDK_INT >= 34) { ActivityOptions x = ActivityOptions.makeBasic(); x.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED); o = x.toBundle(); }
    p.send(this, 0, null, null, null, null, o);
  }
  /** 재생 중인 앱이 알려 준 화면을 열고, 없으면 앱을 그냥 실행한다. */
  void openPlayer(MediaController m) {
    PendingIntent p = m.getSessionActivity(); close();
    if (p != null) try { fire(p); return; } catch (Exception e) { Log.e("namupanel", "player", e); }
    Intent i = app(m.getPackageName()); if (i != null) start(i);
  }
  void start(Intent... list) {
    close();
    for (Intent i : list) { if (i == null) continue; try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Exception ignored) { } }
    try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
  }
  void set(String... a) { Intent[] l = new Intent[a.length]; for (int i = 0; i < a.length; i++) l[i] = new Intent(a[i]); start(l); }
  Intent app(String p) { return getPackageManager().getLaunchIntentForPackage(p); }
  Intent self(String action) { return new Intent(this, MainActivity.class).setAction(action); }

  /** 눌렀을 때 설정 화면을 거치지 않고 바로 바뀌는 버튼들. 패널이 색을 먼저 바꿔도 되는지 판단하는 데 쓴다. */
  JSONArray fast() {
    JSONArray a = new JSONArray(Arrays.asList("torch", "eye", "sync", "snd"));
    if (Settings.System.canWrite(this)) a.put("rot"); if (nm().isNotificationPolicyAccessGranted()) a.put("dnd");
    if (canSec()) a.put("loc"); if (canSec() || Shell.ready()) a.put("eq"); if (Settings.System.canWrite(this) || canSec() || Shell.ready()) a.put("work"); if (Shell.ready()) for (String k : Shell.KEYS) a.put(k);
    return a;
  }
  /** Dolby Atmos를 켜거나 끈다. 설정 키는 SystemUI 타일과 같은 dlb_dap_state를 쓴다. */
  void dolby(int want) {
    if (canSec()) { try { Settings.Global.putInt(getContentResolver(), "dlb_dap_state", want); } catch (Exception e) { Log.e("namupanel", "dolby", e); } changed(); return; }
    if (Shell.ready()) { Shell.run(ok -> { if (ok) changed(); }, "settings", "put", "global", "dlb_dap_state", String.valueOf(want)); return; }
    plain("eq_settings");
  }
  void dolbySettings() {
    start(new Intent("com.zui.settings.ACTION_DOLBY_ATMOS_SETTINGS"), new Intent("com.actions.display.dolby.ui"),
      new Intent().setClassName("com.dolby.daxappui", "com.dolby.daxappui.MainActivity"), app("com.dolby.daxappui"), new Intent(Settings.ACTION_SOUND_SETTINGS));
  }
  /** want: 1 켜기, 0 끄기, -1 모름. */
  /** Lenovo PC 모드: zui_pc_mode_switch에 3_<시각>을 쓰면 시스템이 zui_pc_mode를 전환한다. */
  void askWriteSettings() {
    try { start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + getPackageName()))); }
    catch (Exception e) { plain("work_settings"); }
  }
  void pcMode(int want) {
    try {
      if (want < 0) want = Settings.System.getInt(getContentResolver(), "zui_pc_mode", 0) == 1 ? 0 : 1;
      final String val = "3_" + System.currentTimeMillis();
      boolean shell = Shell.ready(), sysW = Settings.System.canWrite(this), sec = canSec();
      boolean ota = false, ovOff = false;
      try { ota = Settings.Secure.getInt(getContentResolver(), "lenovo_ota_process", 0) == 1; } catch (Exception ignored) { }
      try { ovOff = Settings.System.getInt(getContentResolver(), "enable_onevision_all_feature", 1) == 0; } catch (Exception ignored) { }
      if (shell) {
        if (ota || ovOff) {
          StringBuilder b = new StringBuilder();
          if (ota) b.append("settings put secure lenovo_ota_process 0; ");
          if (ovOff) b.append("settings put system enable_onevision_all_feature 1; ");
          b.append("settings put system zui_pc_mode_switch ").append(val);
          if (ota) b.append("; sleep 4; settings put secure lenovo_ota_process 1");
          Shell.run(ok -> { if (ok) { ui.postDelayed(push, 600); ui.postDelayed(push, 1800); } else askWriteSettings(); }, "sh", "-c", b.toString());
        } else {
          Shell.run(ok -> { if (ok) { ui.postDelayed(push, 400); ui.postDelayed(push, 1500); } else askWriteSettings(); }, "settings", "put", "system", "zui_pc_mode_switch", val);
        }
        return;
      }
      boolean wrote = false;
      if (sysW || sec) {
        if (ota && sec) { try { Settings.Secure.putInt(getContentResolver(), "lenovo_ota_process", 0); ui.postDelayed(() -> { try { Settings.Secure.putInt(getContentResolver(), "lenovo_ota_process", 1); } catch (Exception ignored) { } }, 4000); } catch (Exception ignored) { } }
        if (ovOff) { try { Settings.System.putInt(getContentResolver(), "enable_onevision_all_feature", 1); } catch (Exception ignored) { } }
        try { Settings.System.putString(getContentResolver(), "zui_pc_mode_switch", val); wrote = true; } catch (Exception ignored) { }
      }
      if (wrote) { changed(); ui.postDelayed(push, 300); ui.postDelayed(push, 1200); return; }
      askWriteSettings();
    } catch (Exception e) { Log.e("namupanel", "pc", e); askWriteSettings(); }
  }
  void act(String k, int want) {
    if (k.equals("work")) { pcMode(want); return; }
    if (k.equals("eq") && want >= 0) { dolby(want); return; }
    if (want >= 0 && Shell.KEYS.contains(k) && Shell.ready()) { Shell.first(ok -> { if (ok) { for (int d : new int[]{50, 600, 2000}) ui.postDelayed(push, d); } else plain(k); }, Shell.toggle(k, want == 1), 0); return; }
    plain(k);
  }
  /** 셸 권한 없이 할 수 있는 방법. 안 되는 것은 설정 화면을 연다. */
  void plain(String k) {
    ContentResolver cr = getContentResolver();
    try {
      switch (k) {
        case "torch": if (torch) getSystemService(CameraManager.class).setTorchMode(torchId, false); else light(); break;
        case "rot": if (!Settings.System.canWrite(this)) { start(self(null)); return; }
          Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) == 1 ? 0 : 1); break;
        case "snd": { int r = am().getRingerMode(), n = r == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE : r == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT : AudioManager.RINGER_MODE_NORMAL;
          if (n != AudioManager.RINGER_MODE_VIBRATE && !nm().isNotificationPolicyAccessGranted()) { if (n == AudioManager.RINGER_MODE_SILENT) n = AudioManager.RINGER_MODE_NORMAL; }
          am().setRingerMode(n); break; }
        case "dnd": if (!nm().isNotificationPolicyAccessGranted()) { start(self(null)); return; }
          nm().setInterruptionFilter(nm().getCurrentInterruptionFilter() > 1 ? NotificationManager.INTERRUPTION_FILTER_ALL : NotificationManager.INTERRUPTION_FILTER_PRIORITY); break;
        case "sync": ContentResolver.setMasterSyncAutomatically(!ContentResolver.getMasterSyncAutomatically()); break;
        case "eye": if (warm != null) { drop(warm); warm = null; } else { View v = new View(this); v.setBackgroundColor(0x33FF8A1E); wm.addView(v, lp(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)); warm = v; } break;
        case "loc": if (!canSec()) { set(Settings.ACTION_LOCATION_SOURCE_SETTINGS); return; }
          Settings.Secure.putInt(cr, "location_mode", getSystemService(LocationManager.class).isLocationEnabled() ? 0 : 3); break;
        case "lock": close(); performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); return;
        case "power": close(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); return;
        case "clear": if (NotiService.self != null) NotiService.self.cancelAllNotifications(); break;
        case "timer": start(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)); return;
        case "wifi": set("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS); return;
        case "bt": set(Settings.ACTION_BLUETOOTH_SETTINGS); return;
        case "share": start(new Intent("com.google.android.gms.RECEIVE_NEARBY").setPackage("com.google.android.gms").setType("*/*"), new Intent("com.google.android.gms.settings.SHARING").setPackage("com.google.android.gms"), new Intent("com.google.android.gms.SHARE_NEARBY").setPackage("com.google.android.gms").setType("*/*"), front("com.samsung.android.app.sharelive", ".*(Share|Main).*Activity"), findLenovo(this, "quick share", "퀵쉐어", "퀵 쉐어", "nearby share", "근처 공유", "クイック共有", "快速分享"), new Intent("android.settings.CONNECTED_DEVICE_SETTINGS"), new Intent(Settings.ACTION_SETTINGS)); return;
        case "data": set("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_DATA_ROAMING_SETTINGS); return;
        case "air": set(Settings.ACTION_AIRPLANE_MODE_SETTINGS); return;
        case "nfc": set("android.settings.panel.action.NFC", Settings.ACTION_NFC_SETTINGS); return;
        case "hot": set("android.settings.TETHER_SETTINGS", "com.android.settings.WIFI_TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS); return;
        case "save": set(Settings.ACTION_BATTERY_SAVER_SETTINGS); return;
        case "moon": set(Settings.ACTION_DISPLAY_SETTINGS); return;
        case "book": set(Settings.ACTION_NIGHT_DISPLAY_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS); return;
        case "eq": if (!canSec() && !Shell.ready()) { dolbySettings(); return; }
          dolby(Settings.Global.getInt(cr, "dlb_dap_state", 1) == 1 ? 0 : 1); return;
        case "eq_settings": dolbySettings(); return;
        case "cast": start(has("com.samsung.android.smartmirroring") ? new Intent().setClassName("com.samsung.android.smartmirroring", "com.samsung.android.smartmirroring.CastingActivity") : null, front("com.samsung.android.smartmirroring", ".*Cast.*Activity"), new Intent(Settings.ACTION_CAST_SETTINGS), new Intent("android.settings.WIFI_DISPLAY_SETTINGS")); return;
        case "near": start(app("com.motorola.mobiledesktop"), app("com.lenovo.smartconnect"), app("com.zui.smartconnect"), findLenovo(this, "smart connect", "스마트 커넥트", "스마트커넥트", "SmartConnect", "スマートコネクト"), new Intent("android.settings.CONNECTED_DEVICE_SETTINGS"), new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return;
        case "hub": start(app("com.samsung.android.oneconnect"), app("com.google.android.apps.chromecast.app"), new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.samsung.android.oneconnect"))); return;
        case "pad": start(front("com.samsung.android.app.routines", ".*(Launch|Main|Home).*"), new Intent("android.settings.MODES_SETTINGS"), new Intent("android.settings.ZEN_MODE_SETTINGS"), new Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)); return;
        case "tr": start(app("com.google.android.apps.translate")); return;
        case "wall": start(new Intent(Intent.ACTION_SET_WALLPAPER)); return;
        case "noti": set("android.settings.NOTIFICATION_SETTINGS", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"); return;
        case "system": set(Settings.ACTION_SETTINGS); return;
        case "outsys": switcher(); return;
        case "wifi_more": set(Settings.ACTION_WIFI_SETTINGS); return;
        case "bt_more": set(Settings.ACTION_BLUETOOTH_SETTINGS); return;
        case "pen": start(new Intent("com.lenovo.pen.ACTION_SETTINGS"), new Intent().setClassName("com.lenovo.penservice", "com.lenovo.pen.bt.ui.BtSettingsActivity"), new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return;
        case "vca": {
          if (canSec()) { int v = Settings.Global.getInt(cr, "settings_global_video_call_assistant_mode", 0) == 1 ? 0 : 1; Settings.Global.putInt(cr, "settings_global_video_call_assistant_mode", v); changed(); return; }
          start(new Intent().setClassName("com.zui.camera.assistant", "com.zui.camera.assistant.GlobalVideoCallAssistantActivity"), findLenovo(this, "video call assistant", "비디오 통화", "영상 통화", "화상 통화", "통화 어시스턴트", "视频通话", "ビデオ通話"), new Intent(Settings.ACTION_SETTINGS)); return;
        }
        case "work": pcMode(-1); return;
        case "work_settings": start(new Intent("com.zui.settings.PC_MODE_SETTINGS"), new Intent().setClassName("com.android.settings", "com.android.settings.Settings$PcModeSettingActivity"), new Intent(Settings.ACTION_SETTINGS)); return;
        case "peri": start(findLenovo(this, "peripheral", "주변 기기 모드", "주변기기 모드", "외부 기기 모드", "外设模式", "周边模式", "周辺機器"), new Intent("com.zui.settings.PERIPHERAL_MODE_SETTINGS"), new Intent("com.zui.settings.ADVANCED_FEATURES"), new Intent(Settings.ACTION_SETTINGS)); return;
        case "hover": start(findLenovo(this, "hover recognition", "hover to know", "호버 인식", "호버", "悬停", "ホバー"), new Intent("com.lenovo.pen.ACTION_SETTINGS"), new Intent().setClassName("com.lenovo.penservice", "com.lenovo.pen.bt.ui.BtSettingsActivity"), new Intent(Settings.ACTION_SETTINGS)); return;
        case "update": start(self("update")); return;
        case "config": start(self(null)); return;
      }
    } catch (Exception e) { Log.e("namupanel", k, e); }
    changed();
  }

  class Bridge {
    @JavascriptInterface public String ja() { return Lang.isJa(PanelService.this) ? Lang.table(PanelService.this).toString() : "{}"; }
    @JavascriptInterface public String state() { return PanelService.this.state(); }
    @JavascriptInterface public void act(String k) { ui.post(() -> PanelService.this.act(k, -1)); }
    @JavascriptInterface public void toggle(String k, int on) { ui.post(() -> PanelService.this.act(k, on)); }
    @JavascriptInterface public String icon(String p) { return appIcon(p); }
    @JavascriptInterface public String wifi() { return wifiList(); }
    @JavascriptInterface public String bt() { return btList(); }
    @JavascriptInterface public void scan(String k) { ui.post(() -> PanelService.this.scan(k)); }
    @JavascriptInterface public void scanStop() { ui.post(PanelService.this::scanStop); }
    @JavascriptInterface public void pair(String a) { ui.post(() -> PanelService.this.pair(a)); }
    @JavascriptInterface public void solo(int on) { ui.post(() -> PanelService.this.solo(on == 1)); }
    @JavascriptInterface public void opt(String k, String v) { if (k.equals("swap")) pref().edit().putBoolean("swap", v.equals("1")).apply(); else if (k.equals("split")) pref().edit().putString("split", v.equals("one") ? "one" : "half").apply(); ui.post(PanelService.this::place); }
    @JavascriptInterface public String art() { return art; }
    @JavascriptInterface public void close() { ui.post(PanelService.this::close); }
    @JavascriptInterface public void show(String id) { ui.post(() -> { cur = id.equals("n") ? "n" : "q"; pref().edit().putString("last", cur).apply(); open(); }); }
    @JavascriptInterface public int width(String id) { return PanelService.this.width(id); }
    @JavascriptInterface public void diag(String s) { pref().edit().putString("ui", s + " den=" + den() + " res=" + getResources().getDisplayMetrics().density + " scr=" + screen()).apply(); }
    @JavascriptInterface public int screenWidth() { return screen().x; }
    @JavascriptInterface public int nav() { int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android"); return id > 0 ? getResources().getDimensionPixelSize(id) : dp(48); }
    @JavascriptInterface public void size(int h) { ui.post(() -> { if (h > dp(60) && h != wantH) { wantH = h; resize(); } }); }
    @JavascriptInterface public void set(String k, double v) { ui.post(() -> {
      try {
        if (k.equals("vol")) PanelService.this.vol(v);
        else if (k.equals("flash")) beam(v);
        else if (dlg == null || !dlg.isShowing()) return;
        else if (Settings.System.canWrite(PanelService.this)) {
          int n = Math.max(1, (int) Math.round(v * v / 10000 * 255)); if (n == briSent && SystemClock.uptimeMillis() - briAt < 1000) return; briSent = n; briAt = SystemClock.uptimeMillis();
          Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
          Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, n);
        } else start(self(null));
      } catch (Exception e) { Log.e("namupanel", k, e); } }); }
    @JavascriptInterface public void media(String c, double v) { ui.post(() -> {
      MediaController m = player();
      if (c.equals("last")) {
        if (m != null) { m.getTransportControls().play(); ui.postDelayed(push, 500); return; }
        String pk = lastMediaPkg; if (pk == null || pk.isEmpty()) pk = pref().getString("lastMedia", "");
        if (pk != null && !pk.isEmpty()) start(app(pk));
        return;
      }
      if (m == null) return; if (c.equals("open")) { openPlayer(m); return; } MediaController.TransportControls t = m.getTransportControls();
      if (c.equals("next")) t.skipToNext(); else if (c.equals("seek")) t.seekTo((long) (v * 1000)); else if (c.equals("play")) t.play(); else t.pause();
      ui.postDelayed(push, 500); }); }
    @JavascriptInterface public void out(String id) { ui.post(() -> route(id)); }
    @JavascriptInterface public void noti(String c, String key) { ui.post(() -> {
      if (NotiService.self == null) return;
      if (c.equals("dismiss")) { NotiService.self.cancelNotification(key); return; }
      if (c.equals("hide")) { NotiService.self.hide(key); return; }
      for (StatusBarNotification n : NotiService.all()) if (n.getKey().equals(key)) {
        PendingIntent p = n.getNotification().contentIntent; close();
        if (p != null) try {
          fire(p);
          if ((n.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0) NotiService.self.cancelNotification(key);
        } catch (Exception e) { Log.e("namupanel", "open", e); }
      } }); }
  }
}
