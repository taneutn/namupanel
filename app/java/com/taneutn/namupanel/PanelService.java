package com.taneutn.namupanel;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.*;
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

/** 맨 위 띠에서 손짓을 받아 패널 창을 띄우고, 패널 화면(assets/index.html)의 요청을 실제 기능에 연결한다. */
public class PanelService extends AccessibilityService {
  static volatile PanelService self;
  final Handler ui = new Handler(Looper.getMainLooper());
  final Map<String, String> icons = new HashMap<>();
  WindowManager wm; View bar, warm; WindowManager.LayoutParams barLp;
  Dialog dlg; WebView web; GradientDrawable bg;
  String cur = "q", artKey, art = ""; boolean mid, loaded, torch; String torchId; int wantH = 600; boolean want; android.animation.ValueAnimator grow;

  float den() { return getResources().getDisplayMetrics().density; }
  int dp(float v) { return Math.round(v * den()); }
  SharedPreferences pref() { return getSharedPreferences("p", 0); }

  @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
  @Override public void onInterrupt() { }
  @Override protected void onServiceConnected() {
    self = this; wm = (WindowManager) getSystemService(WINDOW_SERVICE); cur = pref().getString("last", "q");
    try {
      CameraManager cm = getSystemService(CameraManager.class);
      for (String id : cm.getCameraIdList()) if (Boolean.TRUE.equals(cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) { torchId = id; break; }
      cm.registerTorchCallback(new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { if (id.equals(torchId)) { torch = on; changed(); } } }, ui);
    } catch (Exception ignored) { }
    strip();
    ui.postDelayed(() -> { if (self == this && web == null) make(); }, 800);
  }
  @Override public boolean onUnbind(Intent i) { clean(); return super.onUnbind(i); }
  @Override public void onDestroy() { clean(); super.onDestroy(); }
  void clean() {
    self = null; close(); drop(bar); drop(warm); bar = warm = null;
    if (web != null) { web.destroy(); web = null; dlg = null; loaded = false; }
  }
  void drop(View v) { if (v != null) try { wm.removeView(v); } catch (Exception ignored) { } }
  @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); close(); strip(); }

  int statusH() { int id = getResources().getIdentifier("status_bar_height", "dimen", "android"); return id > 0 ? getResources().getDimensionPixelSize(id) : dp(28); }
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

  void strip() {
    drop(bar); bar = new View(this);
    boolean on = pref().getBoolean("strip", true);
    barLp = lp(-1, on ? statusH() : 1, on ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    bar.setOnTouchListener(new View.OnTouchListener() {
      float x, y; boolean hit;
      @Override public boolean onTouch(View v, MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) { x = e.getRawX(); y = e.getRawY(); hit = false; }
        else if (e.getAction() == MotionEvent.ACTION_MOVE && !hit && e.getRawY() - y > dp(24)) { hit = true; pull(x / screen().x); }
        return true;
      } });
    try { wm.addView(bar, barLp); } catch (Exception e) { Log.e("namupanel", "strip", e); bar = null; }
  }
  void pull(float at) {
    if (getSystemService(KeyguardManager.class).isKeyguardLocked()) { performGlobalAction(at < .5f ? GLOBAL_ACTION_NOTIFICATIONS : GLOBAL_ACTION_QUICK_SETTINGS); return; }
    mid = at >= 1 / 3f && at <= 2 / 3f;
    if (!mid) cur = at < .5f ? "n" : "q";
    pref().edit().putString("last", cur).apply(); open();
  }

  /** 패널 밖에서 쓸어내리면 그쪽 창을 열고, 그냥 누르면 닫는다. */
  class Pane extends Dialog {
    boolean out, hit; float x, y;
    Pane(Context c) { super(c); }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        View d = getWindow().getDecorView(); x = e.getRawX(); y = e.getRawY(); hit = false;
        out = e.getX() < 0 || e.getY() < 0 || e.getX() > d.getWidth() || e.getY() > d.getHeight();
      }
      if (!out) return super.dispatchTouchEvent(e);
      if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !hit && e.getRawY() - y > dp(24) && e.getRawY() - y > Math.abs(e.getRawX() - x)) { hit = true; pull(x / screen().x); }
      else if (e.getActionMasked() == MotionEvent.ACTION_UP && !hit) PanelService.this.close();
      return true;
    }
  }

  void make() {
    web = new WebView(this); web.setBackgroundColor(0); web.setOverScrollMode(View.OVER_SCROLL_NEVER);
    WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setTextZoom(100); s.setBlockNetworkLoads(true);
    web.addJavascriptInterface(new Bridge(), "Native");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
      @Override public void onPageFinished(WebView v, String u) { loaded = true; if (want) open(); } });
    web.loadUrl("file:///android_asset/index.html");
    dlg = new Pane(new ContextThemeWrapper(this, R.style.Panel)); dlg.setContentView(web, new ViewGroup.LayoutParams(-1, -1)); dlg.setCanceledOnTouchOutside(true);
    dlg.setOnDismissListener(d -> { if (web != null && !want && !dlg.isShowing()) { js("NP.closed()"); web.onPause(); } });
    bg = new GradientDrawable(); bg.setCornerRadius(dp(44));
    Window w = dlg.getWindow(); w.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY); w.setFormat(PixelFormat.TRANSLUCENT);
    w.setBackgroundDrawable(bg); w.setGravity(Gravity.TOP | Gravity.START); 
    w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  }
  boolean dark() { return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }
  /** 지금 cur/mid 위치로 연다. 이미 열려 있으면 닫히는 움직임과 겹쳐 새 자리에서 열린다. */
  void open() {
    if (bar == null) return;
    want = true;
    if (web == null) { make(); return; }
    if (!loaded) return;
    if (dlg.isShowing()) dlg.dismiss();
    web.onResume();
    web.evaluateJavascript("NP.open('" + cur + "')", v -> ui.postDelayed(reveal, 16));
    ui.removeCallbacks(reveal); ui.postDelayed(reveal, 300);
  }
  final Runnable reveal = this::reveal;
  void reveal() {
    ui.removeCallbacks(reveal);
    if (!want || dlg == null || bar == null) return;
    want = false; place();
    try { dlg.show(); } catch (Exception e) { Log.e("namupanel", "show", e); }
  }
  int width(String id) { return Math.min(dp(id.equals("q") ? 440 : 580), screen().x - 2 * dp(12)); }
  int height() { return Math.min(dp(wantH), screen().y - statusH() - dp(32)); }
  void resize() {
    if (dlg == null || !dlg.isShowing()) return;
    WindowManager.LayoutParams l = dlg.getWindow().getAttributes(); int to = height();
    if (grow != null) grow.cancel();
    if (l.height == to) return;
    grow = android.animation.ValueAnimator.ofInt(l.height, to); grow.setDuration(260); grow.setInterpolator(new android.view.animation.PathInterpolator(.2f, .8f, .2f, 1));
    grow.addUpdateListener(a -> { if (dlg == null || !dlg.isShowing()) { a.cancel(); return; } Window w = dlg.getWindow(); WindowManager.LayoutParams x = w.getAttributes(); x.height = (int) a.getAnimatedValue(); w.setAttributes(x); });
    grow.start();
  }
  void place() {
    if (dlg == null) return;
    if (grow != null) grow.cancel();
    Point p = screen(); int m = dp(12), top = statusH() + dp(4), w = width(cur);
    Window win = dlg.getWindow(); boolean blur = Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled();
    bg.setColor(dark() ? (blur ? 0x8C4C5053 : 0xF2383C3F) : (blur ? 0xB0E4E8EC : 0xF5E4E8EC));
    if (Build.VERSION.SDK_INT >= 31) win.setBackgroundBlurRadius(blur ? dp(38) : 0);
    WindowManager.LayoutParams l = win.getAttributes(); edge(l);
    l.token = barLp.token; l.width = w; l.height = height(); l.windowAnimations = mid ? R.style.Anim_m : cur.equals("q") ? R.style.Anim_q : R.style.Anim_n;
    l.x = mid ? (p.x - w) / 2 : cur.equals("q") ? p.x - w - m : m; l.y = top; l.dimAmount = .2f; l.setTitle("나무패널");
    win.setAttributes(l);
  }
  void close() { want = false; if (dlg != null && dlg.isShowing()) dlg.dismiss(); }
  void js(String s) { if (web != null && loaded) web.evaluateJavascript(s, null); }
  final Runnable push = () -> { if (dlg != null && dlg.isShowing()) js("NP.sync()"); };
  static void changed() { PanelService s = self; if (s != null) { s.ui.removeCallbacks(s.push); s.ui.postDelayed(s.push, 150); } }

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
    PlaybackState s = c.getPlaybackState(); long pos = s == null ? 0 : s.getPosition(); boolean play = s != null && s.getState() == PlaybackState.STATE_PLAYING;
    if (play) pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
    String t = m.getString(MediaMetadata.METADATA_KEY_TITLE), a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
    Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART); if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART); if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
    String k = t + "|" + a + (b == null ? "" : b.getWidth());
    if (!k.equals(artKey)) {
      artKey = k; art = "";
      if (b != null) try { float f = Math.min(1, 640f / b.getWidth()); Bitmap x = b.copy(Bitmap.Config.ARGB_8888, false); art = data(Bitmap.createScaledBitmap(x, Math.max(1, Math.round(b.getWidth() * f)), Math.max(1, Math.round(b.getHeight() * f)), true), false); } catch (Exception ignored) { }
    }
    return new JSONObject().put("title", t == null ? appName(c.getPackageName()) : t).put("artist", a == null ? "" : a).put("pos", pos / 1000).put("dur", Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION)) / 1000).put("playing", play).put("art", art);
  }

  interface Q { boolean get() throws Exception; }
  static int on(Q q) { try { return q.get() ? 1 : 0; } catch (Throwable t) { return 0; } }
  boolean glob(String k) { return Settings.Global.getInt(getContentResolver(), k, 0) != 0; }
  boolean sec(String k) { return Settings.Secure.getInt(getContentResolver(), k, 0) != 0; }
  boolean canSec() { return checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED; }
  AudioManager am() { return getSystemService(AudioManager.class); }
  NotificationManager nm() { return getSystemService(NotificationManager.class); }

  String state() {
    try {
      JSONObject o = new JSONObject();
      o.put("wifi", on(() -> getApplicationContext().getSystemService(WifiManager.class).isWifiEnabled())).put("bt", on(() -> glob("bluetooth_on"))).put("torch", torch ? 1 : 0)
        .put("rot", on(() -> Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION) == 1)).put("air", on(() -> glob("airplane_mode_on")))
        .put("nfc", on(() -> NfcAdapter.getDefaultAdapter(this).isEnabled())).put("data", on(() -> getSystemService(TelephonyManager.class).isDataEnabled()))
        .put("moon", dark() ? 1 : 0).put("save", on(() -> getSystemService(PowerManager.class).isPowerSaveMode())).put("loc", on(() -> getSystemService(LocationManager.class).isLocationEnabled()))
        .put("dnd", on(() -> nm().getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL)).put("eye", warm != null ? 1 : 0)
        .put("gray", on(() -> sec("accessibility_display_daltonizer_enabled") && Settings.Secure.getInt(getContentResolver(), "accessibility_display_daltonizer", -1) == 0))
        .put("inv", on(() -> sec("accessibility_display_inversion_enabled"))).put("sync", on(ContentResolver::getMasterSyncAutomatically));
      int r = am().getRingerMode();
      double bri = Math.sqrt(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0) * 100;
      return new JSONObject().put("on", o).put("snd", r == AudioManager.RINGER_MODE_NORMAL ? 0 : r == AudioManager.RINGER_MODE_VIBRATE ? 1 : 2)
        .put("vol", am().getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / am().getStreamMaxVolume(AudioManager.STREAM_MUSIC)).put("bri", Math.min(100, bri))
        .put("media", media()).put("noti", NotiService.list(this)).put("access", NotiService.self != null).toString();
    } catch (Exception e) { Log.e("namupanel", "state", e); return "{}"; }
  }

  void start(Intent... list) {
    close();
    for (Intent i : list) { if (i == null) continue; try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Exception ignored) { } }
    try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
  }
  void set(String... a) { Intent[] l = new Intent[a.length]; for (int i = 0; i < a.length; i++) l[i] = new Intent(a[i]); start(l); }
  Intent app(String p) { return getPackageManager().getLaunchIntentForPackage(p); }
  Intent self(String action) { return new Intent(this, MainActivity.class).setAction(action); }

  void act(String k) {
    ContentResolver cr = getContentResolver();
    try {
      switch (k) {
        case "torch": getSystemService(CameraManager.class).setTorchMode(torchId, !torch); break;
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
        case "inv": if (!canSec()) { set("android.settings.COLOR_INVERSION_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS); return; }
          Settings.Secure.putInt(cr, "accessibility_display_inversion_enabled", sec("accessibility_display_inversion_enabled") ? 0 : 1); break;
        case "gray": if (!canSec()) { set(Settings.ACTION_ACCESSIBILITY_SETTINGS); return; }
          { boolean g = sec("accessibility_display_daltonizer_enabled"); if (!g) Settings.Secure.putInt(cr, "accessibility_display_daltonizer", 0); Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", g ? 0 : 1); } break;
        case "lock": close(); performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); return;
        case "power": close(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); return;
        case "clear": if (NotiService.self != null) NotiService.self.cancelAllNotifications(); break;
        case "timer": start(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)); return;
        case "wifi": set("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS); return;
        case "bt": set(Settings.ACTION_BLUETOOTH_SETTINGS); return;
        case "data": set("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_DATA_ROAMING_SETTINGS); return;
        case "air": set(Settings.ACTION_AIRPLANE_MODE_SETTINGS); return;
        case "nfc": set("android.settings.panel.action.NFC", Settings.ACTION_NFC_SETTINGS); return;
        case "hot": set("android.settings.TETHER_SETTINGS", "com.android.settings.WIFI_TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS); return;
        case "save": set(Settings.ACTION_BATTERY_SAVER_SETTINGS); return;
        case "moon": set(Settings.ACTION_DISPLAY_SETTINGS); return;
        case "book": set(Settings.ACTION_NIGHT_DISPLAY_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS); return;
        case "eq": set(Settings.ACTION_SOUND_SETTINGS); return;
        case "cast": set(Settings.ACTION_CAST_SETTINGS); return;
        case "near": set("android.settings.CONNECTED_DEVICE_SETTINGS", Settings.ACTION_BLUETOOTH_SETTINGS); return;
        case "hub": start(app("com.samsung.android.oneconnect")); return;
        case "pad": start(app("com.samsung.android.app.routines"), new Intent().setPackage("com.samsung.android.app.routines").setAction(Intent.ACTION_MAIN), new Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)); return;
        case "tr": start(app("com.google.android.apps.translate")); return;
        case "wall": start(new Intent(Intent.ACTION_SET_WALLPAPER)); return;
        case "noti": set("android.settings.NOTIFICATION_SETTINGS", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"); return;
        case "system": set(Settings.ACTION_SETTINGS); return;
        case "update": start(self("update")); return;
        case "config": start(self(null)); return;
      }
    } catch (Exception e) { Log.e("namupanel", k, e); }
    changed();
  }

  class Bridge {
    @JavascriptInterface public String state() { return PanelService.this.state(); }
    @JavascriptInterface public void act(String k) { ui.post(() -> PanelService.this.act(k)); }
    @JavascriptInterface public void close() { ui.post(PanelService.this::close); }
    @JavascriptInterface public void show(String id) { ui.post(() -> { cur = id.equals("n") ? "n" : "q"; pref().edit().putString("last", cur).apply(); open(); }); }
    @JavascriptInterface public int width(String id) { return Math.round(PanelService.this.width(id) / den()); }
    @JavascriptInterface public int screenWidth() { return Math.round(screen().x / den()); }
    @JavascriptInterface public void size(int h) { ui.post(() -> { if (h > 80 && h != wantH) { wantH = h; resize(); } }); }
    @JavascriptInterface public void set(String k, double v) { ui.post(() -> {
      try {
        if (k.equals("vol")) am().setStreamVolume(AudioManager.STREAM_MUSIC, (int) Math.round(v / 100 * am().getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0);
        else if (Settings.System.canWrite(PanelService.this)) {
          Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
          Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(1, (int) Math.round(v * v / 10000 * 255)));
        } else start(self(null));
      } catch (Exception e) { Log.e("namupanel", k, e); } }); }
    @JavascriptInterface public void media(String c, double v) { ui.post(() -> {
      MediaController m = player(); if (m == null) return; MediaController.TransportControls t = m.getTransportControls();
      if (c.equals("next")) t.skipToNext(); else if (c.equals("seek")) t.seekTo((long) (v * 1000)); else if (c.equals("play")) t.play(); else t.pause();
      ui.postDelayed(push, 500); }); }
    @JavascriptInterface public void noti(String c, String key) { ui.post(() -> {
      if (NotiService.self == null) return;
      if (c.equals("dismiss")) { NotiService.self.cancelNotification(key); return; }
      for (StatusBarNotification n : NotiService.all()) if (n.getKey().equals(key)) {
        PendingIntent p = n.getNotification().contentIntent; close();
        if (p != null) try {
          Bundle o = null;
          if (Build.VERSION.SDK_INT >= 34) { ActivityOptions x = ActivityOptions.makeBasic(); x.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED); o = x.toBundle(); }
          p.send(PanelService.this, 0, null, null, null, null, o);
          if ((n.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0) NotiService.self.cancelNotification(key);
        } catch (Exception e) { Log.e("namupanel", "open", e); }
      } }); }
  }
}
