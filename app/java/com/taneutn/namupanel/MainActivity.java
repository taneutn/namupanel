package com.taneutn.namupanel;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

/** 설정 창: 권한, 동작 설정, 수동 업데이트 확인. */
public class MainActivity extends Activity {
  LinearLayout box; TextView status; Button upd; JSONObject found; boolean busy;

  int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    Handler h = new Handler(getMainLooper()); Shizuku.addBinderReceivedListener(on, h); Shizuku.addBinderDeadListener(off, h); Shizuku.addRequestPermissionResultListener(res, h);
    IntentFilter f = new IntentFilter("com.taneutn.namupanel.INSTALLED");
    if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(result, f, RECEIVER_NOT_EXPORTED); else registerReceiver(result, f);
    ScrollView sv = new ScrollView(this); sv.setBackgroundColor(0xFF101415); sv.setFitsSystemWindows(true);
    box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(20), dp(28), dp(20), dp(40));
    sv.addView(box); setContentView(sv);
    handle(getIntent());
    if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) try { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 3); } catch (Exception ignored) { }
  }
  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handle(i); }
  @Override protected void onResume() { super.onResume(); if (getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(this, NotiService.class))) NotiService.wake(this); draw();
    // 화면이 보이는 동안 시작해야 시스템이 포그라운드 서비스를 확실히 허용한다
    if (PanelService.self != null && !PanelService.self.fg) try { startForegroundService(new Intent(this, PanelService.class)); } catch (Exception ignored) { } }

  void handle(Intent i) {
    if (i == null) return;
    if ("update".equals(i.getAction())) { i.setAction(null); draw(); check(); }
  }
  final BroadcastReceiver result = new BroadcastReceiver() {
    @Override public void onReceive(Context c, Intent i) {
      int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -99);
      if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
        Intent x = i.getParcelableExtra(Intent.EXTRA_INTENT);
        if (x != null) try { startActivity(x); } catch (Exception e) { say(t("설치하지 못했어요") + ": " + e.getMessage()); }
      } else if (st != PackageInstaller.STATUS_SUCCESS) say(t("설치하지 못했어요") + ": " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
    }
  };
  @Override protected void onDestroy() { unregisterReceiver(result); Shizuku.removeBinderReceivedListener(on); Shizuku.removeBinderDeadListener(off); Shizuku.removeRequestPermissionResultListener(res); super.onDestroy(); }

  String appName(String p) { try { return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(p, 0)).toString(); } catch (Exception e) { return p; } }
  static final String SZ = "moe.shizuku.privileged.api";
  final Shizuku.OnBinderReceivedListener on = () -> { if (status != null) draw(); };
  final Shizuku.OnBinderDeadListener off = () -> { if (status != null) draw(); };
  final Shizuku.OnRequestPermissionResultListener res = (c, r) -> { block(); draw(); };
  void block() { if (PanelService.self != null) PanelService.self.applyBlock(); }
  /** Shizuku가 실행 중이 아닐 때 할 일을 알려 준다. */
  void guide() {
    new AlertDialog.Builder(this).setTitle(t("Shizuku가 아직 연결되지 않았어요")).setMessage(t("1. 개발자 옵션에서 ‘무선 디버깅’을 켜요.\n2. Shizuku를 열고 처음이면 ‘페어링’을, 그다음 ‘시작’을 눌러요.\n3. Shizuku 맨 위에 ‘실행 중’이 나오면 여기로 돌아와 다시 눌러요.\n\n‘실행 중’인데도 이 창이 나오면 Shizuku가 이 안드로이드 버전에 아직 맞지 않는 거예요."))
      .setPositiveButton(t("Shizuku 열기"), (d, i) -> open(true)).setNeutralButton(t("개발자 옵션"), (d, i) -> go(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, false)).setNegativeButton(t("닫기"), null).show();
  }
  void open(boolean installed) {
    Intent i = installed ? getPackageManager().getLaunchIntentForPackage(SZ) : new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + SZ));
    if (i != null) try { startActivity(i); } catch (Exception ignored) { }
  }
  String t(String s) { return Lang.t(this, s); }
  void copy(String s) { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("adb", s)); Toast.makeText(this, t("복사했어요"), Toast.LENGTH_SHORT).show(); }
  TextView text(String s, float size, int color) { TextView t = new TextView(this); t.setText(t(s)); t.setTextSize(size); t.setTextColor(color); return t; }
  GradientDrawable round(int c) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(26)); return g; }
  LinearLayout card(String title) {
    TextView h = text(title, 14, 0xFFA9B5B6); h.setPadding(dp(14), dp(22), 0, dp(8)); box.addView(h);
    LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(20), dp(8), dp(20), dp(8)); l.setBackground(round(0xFF1F2628)); box.addView(l); return l;
  }
  void row(LinearLayout p, String t, String sub, String right, boolean ok, View.OnClickListener c) {
    LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setMinimumHeight(dp(64)); r.setOnClickListener(c);
    LinearLayout m = new LinearLayout(this); m.setOrientation(LinearLayout.VERTICAL);
    m.addView(text(t, 17, Color.WHITE)); m.addView(text(sub, 13.5f, 0xFFA9B5B6)); m.setPadding(0, dp(10), dp(12), dp(10));
    r.addView(m, new LinearLayout.LayoutParams(0, -2, 1)); r.addView(text(right, 15, ok ? 0xFF8FD6A5 : 0xFFFF8A66)); p.addView(r);
  }
  void go(String a, boolean pkg) {
    try { Intent i = new Intent(a); if (pkg) i.setData(Uri.parse("package:" + getPackageName())); startActivity(i); }
    catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
  }
  SharedPreferences pref() { return getSharedPreferences("p", 0); }

  void seek(LinearLayout p, String title, String sub, int min, int max, int val, java.util.function.IntConsumer c) {
    LinearLayout b = new LinearLayout(this); b.setOrientation(LinearLayout.VERTICAL); b.setPadding(0, dp(10), 0, dp(4));
    LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout m = new LinearLayout(this); m.setOrientation(LinearLayout.VERTICAL);
    m.addView(text(title, 17, Color.WHITE)); m.addView(text(sub, 13.5f, 0xFFA9B5B6));
    top.addView(m, new LinearLayout.LayoutParams(0, -2, 1));
    TextView v = text(val + "%", 15, 0xFF8FD6A5); top.addView(v);
    b.addView(top);
    SeekBar sb = new SeekBar(this); sb.setMax(max - min); sb.setProgress(Math.max(0, Math.min(max - min, val - min))); sb.setPadding(0, dp(10), 0, dp(2));
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) { int x = progress + min; v.setText(x + "%"); if (fromUser) c.accept(x); }
      @Override public void onStartTrackingTouch(SeekBar s) { }
      @Override public void onStopTrackingTouch(SeekBar s) { }
    });
    b.addView(sb); p.addView(b);
  }

  void bootGuide() {
    new AlertDialog.Builder(this).setTitle(t("재부팅 후 Shizuku 자동 시작"))
      .setMessage(t("1. Shizuku 앱 → 설정 → ‘시작 시 자동 시작’을 켜요.\n2. Shizuku 앱의 배터리 최적화를 끄고, 자동 시작을 허용해요.\n3. 신뢰하는 Wi-Fi에서 무선 디버깅을 켜고 ‘이 네트워크에서 항상 허용’을 눌러요.\n4. 아래 ‘준비 실행’을 누르면 Shizuku가 재부팅 뒤 스스로 켜지는 데 필요한 권한과 설정을 준비해요.\n\nShizuku는 루트 없이 재부팅 뒤 스스로 켜지려면 이 설정이 필요해요."))
      .setPositiveButton(t("준비 실행"), (d, i) -> runBootPrep())
      .setNeutralButton(t("Shizuku 열기"), (d, i) -> open(true))
      .setNegativeButton(t("닫기"), null).show();
  }

  void runBootPrep() {
    if (!Shell.ready()) { open(true); return; }
    Shell.prepareShizuku();
    if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED) try {
      ContentResolver cr = getContentResolver();
      Settings.Global.putInt(cr, "adb_wifi_enabled", 1);
      Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
      Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L);
    } catch (Exception ignored) { }
    Toast.makeText(this, t("자동 시작 준비를 마쳤어요"), Toast.LENGTH_SHORT).show();
    draw();
  }

  void draw() {
    CharSequence old = status == null ? null : status.getText();
    box.removeAllViews();
    box.addView(text("Namu Panel", 34, Color.WHITE));
    LinearLayout p = card("권한");
    boolean acc = PanelService.self != null, no = NotiService.self != null, ws = Settings.System.canWrite(this);
    boolean dnd = getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
    boolean sec = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    row(p, "접근성 (필수)", "화면 위에서 쓸어내려 패널 열기", acc ? "켜짐" : "켜기", acc, v -> go(Settings.ACTION_ACCESSIBILITY_SETTINGS, false));
    row(p, "알림 접근", "알림창과 미디어 조작", no ? "켜짐" : "켜기", no, v -> go("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", false));
    row(p, "시스템 설정 변경", "밝기와 자동 회전", ws ? "켜짐" : "켜기", ws, v -> go(Settings.ACTION_MANAGE_WRITE_SETTINGS, true));
    row(p, "방해 금지 접근", "방해 금지와 무음", dnd ? "켜짐" : "켜기", dnd, v -> go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false));
    boolean f = checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == PackageManager.PERMISSION_GRANTED;
    boolean bgl = f && (android.os.Build.VERSION.SDK_INT < 29 || checkSelfPermission("android.permission.ACCESS_BACKGROUND_LOCATION") == PackageManager.PERMISSION_GRANTED);
    row(p, "와이파이 이름 (선택)", "안드로이드가 이름을 위치 정보로 다뤄서 위치 ‘항상 허용’이 필요해요", bgl ? "켜짐" : "켜기", bgl, v -> {
      if (bgl) go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true);
      else requestPermissions(f ? new String[]{"android.permission.ACCESS_BACKGROUND_LOCATION"} : new String[]{"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"}, 1); });
    if (android.os.Build.VERSION.SDK_INT >= 31) {
      boolean bt = checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED && checkSelfPermission("android.permission.BLUETOOTH_SCAN") == PackageManager.PERMISSION_GRANTED;
      row(p, "블루투스 기기 목록", "등록된 기기를 보여 주고 새 기기를 찾아요", bt ? "켜짐" : "켜기", bt, v -> { if (bt) go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true); else requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN"}, 2); });
    }
    row(p, "앱 정보", "접근성이 막혀 있으면 오른쪽 위 메뉴에서 ‘제한된 설정 허용’", "열기", true, v -> go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true));

    boolean zi = false; try { getPackageManager().getPackageInfo(SZ, 0); zi = true; } catch (Exception ignored) { }
    boolean zr = Shell.running(), z = Shell.ready(), zin = zi;

    LinearLayout look = card("패널 모양");
    int opa = pref().getInt("opa", 10);
    seek(look, "배경 투명도", "알림창과 퀵패널 바탕의 투명도. 기본은 10%만 투명해요", 0, 80, opa, v -> { pref().edit().putInt("opa", v).apply(); if (PanelService.self != null) PanelService.self.reskin(); });
    int bl = pref().getInt("blur2", 10);
    row(look, "배경 흐림", "패널과 뒤 화면을 흐리게. 누를 때마다 바뀌어요", bl == 0 ? "끔" : bl + "%", bl > 0, v -> { pref().edit().putInt("blur2", bl == 0 ? 10 : bl == 10 ? 20 : bl == 20 ? 40 : bl == 40 ? 70 : 0).apply(); draw(); });
    int mw = pref().getInt("mid", 20), th = pref().getInt("tall", 0);
    row(look, "가운데 구간", "마지막에 쓴 창이 가운데에 열리는 너비. 왼쪽은 알림창, 오른쪽은 퀵패널이에요", mw == 0 ? "없음" : mw + "%", mw > 0, v -> { pref().edit().putInt("mid", mw == 20 ? 34 : mw == 34 ? 0 : 20).apply(); draw(); });
    row(look, "쓸어내리는 높이", "넓히면 시작하기 쉽지만 그만큼 앱 위쪽이 안 눌려요", th == 0 ? "기본" : th == 10 ? "넓게" : "더 넓게", true, v -> { pref().edit().putInt("tall", th == 0 ? 10 : th == 10 ? 20 : 0).apply(); if (PanelService.self != null) PanelService.self.strip(); draw(); });
    String lg = Lang.pref(this);
    row(look, "언어", "자동은 기기 언어를 따라가요", lg.isEmpty() ? "자동" : lg.equals("ja") ? "日本語" : "한국어", true, v -> new AlertDialog.Builder(this).setTitle(t("언어"))
      .setItems(new String[]{t("자동"), "한국어", "日本語"}, (d, i) -> { pref().edit().putString("lang", i == 0 ? "" : i == 1 ? "ko" : "ja").apply(); status = null; if (PanelService.self != null) PanelService.self.relang(); draw(); }).show());

    LinearLayout g = card("동작");
    boolean strip = pref().getBoolean("strip", true);
    row(g, "쓸어내려 열기", "끄면 Namu Panel을 쓰지 않고 원래 패널만 열려요", strip ? "켜짐" : "꺼짐", strip, v -> {
      pref().edit().putBoolean("strip", !strip).apply(); if (PanelService.self != null) PanelService.self.strip(); block(); draw(); });
    boolean orig = pref().getBoolean("orig", false);
    row(g, "원래 패널 켜기", "오른쪽 위 맨 끝에서 내리면 기기의 원래 퀵패널이 열려요", orig ? "켜짐" : "꺼짐", orig, v -> { pref().edit().putBoolean("orig", !orig).apply(); block(); draw(); });
    boolean bk = pref().getBoolean("block", false);
    if (z) row(g, "원래 패널 완전히 막기", orig || !strip ? "‘쓸어내려 열기’가 켜져 있고 ‘원래 패널 켜기’가 꺼져 있을 때만 막아요" : "잠금 화면에서는 원래 알림창을 쓸 수 있어요", bk ? "켜짐" : "꺼짐", bk, v -> { pref().edit().putBoolean("block", !bk).apply(); block(); draw(); });
    else row(g, "원래 패널 완전히 막기 (ADB)", "알림창·퀵패널 모두 아예 안 열리게 해요. 재부팅하면 풀려요", "명령어", true, v -> new AlertDialog.Builder(this).setTitle(t("원래 패널 완전히 막기 (ADB)"))
      .setItems(new String[]{t("막는 명령어 복사"), t("다시 푸는 명령어 복사")}, (d, i) -> copy("adb shell cmd statusbar send-disable-flag " + (i == 0 ? "statusbar-expansion" : "none"))).show());
    boolean pop = pref().getBoolean("pop", false) && sec;
    row(g, "Namu 알림 팝업", "새 알림이 오면 원래 팝업 대신 잠깐 떴다가 사라져요", pop ? "켜짐" : "꺼짐", pop, v -> {
      if (!sec) { new AlertDialog.Builder(this).setTitle(t("ADB 권한이 필요해요")).setMessage(t("원래 팝업을 끄려면 이 권한이 있어야 해요. 컴퓨터에서 명령어를 한 번만 실행하면 되고, 재부팅해도 유지돼요. Shizuku를 연결해도 자동으로 켜져요."))
        .setPositiveButton(t("명령어 복사"), (d, i) -> copy("adb shell pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS")).setNegativeButton(t("닫기"), null).show(); return; }
      pref().edit().putBoolean("pop", !pop).apply(); if (PanelService.self != null) PanelService.self.applyPop(true); draw(); });
    String pk = pref().getString("peek", "");
    if (pop) row(g, "마지막 알림", pk.isEmpty() ? "아직 들어온 알림이 없어요" : appName(pref().getString("peekApp", "")) + " · " + t(pk), no ? "새로고침" : "연결 끊김", no, v -> { NotiService.wake(this); draw(); });
    if (pop) row(g, "알림 팝업 시험", "누르면 시험용 팝업이 떠요", "보기", true, v -> { if (PanelService.self != null) PanelService.self.popup.demo(); });
    int hid = NotiService.hidden(this).size();
    if (hid > 0) row(g, "숨긴 알림 되돌리기", "밀어서 숨긴 알림을 다시 보여 줘요. 나오기까지 하루쯤 걸릴 수 있어요", String.valueOf(hid), true, v -> { pref().edit().remove("hide").apply(); draw(); });

    LinearLayout zc = card("Shizuku 자동 시작");
    row(zc, "Shizuku (선택)", z ? "Wi-Fi·블루투스·데이터 등을 패널에서 바로 켜고 꺼요" : !zi ? "설치하면 Wi-Fi·블루투스를 바로 켜고 끄고, 원래 패널도 막을 수 있어요" : zr ? "누르고 허용해 주세요" : "Shizuku 앱에서 ‘시작’을 먼저 해 주세요", z ? "연결됨" : !zi ? "설치" : zr ? "허용" : "열기", z, v -> {
      if (zr && !z) { try { Shizuku.requestPermission(5); } catch (Throwable e) { open(true); } } else if (z) Toast.makeText(this, t("연결됨"), Toast.LENGTH_SHORT).show(); else if (!zin) open(false); else guide(); });
    if (!z) row(zc, "ADB 권한 (선택)", "위치·흑백·색상 반전을 바로 전환. 누르면 명령어를 복사해요", sec ? "켜짐" : "복사", sec, v -> {
      copy("adb shell pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS"); });
    row(zc, "자동 시작 준비", "Shizuku가 재부팅 뒤 스스로 켜지도록 권한과 백그라운드 실행을 준비해요", z ? "실행" : "안내", z, v -> { if (z) runBootPrep(); else bootGuide(); });
    boolean boot = pref().getBoolean("boot", true);
    row(zc, "재부팅 후 Shizuku 자동 시작", "재부팅하면 Shizuku가 다시 켜질 때까지 기다렸다가 연결해요. Shizuku 설정의 ‘시작 시 자동 시작’도 켜 주세요", boot ? "켜짐" : "꺼짐", boot, v -> { pref().edit().putBoolean("boot", !boot).apply(); draw(); });
    row(zc, "Shizuku 자동 시작 설정", "Shizuku 앱 설정과 배터리 최적화를 확인해요", "열기", true, v -> bootGuide());
    String seen = ("v" + version() + " " + pref().getString("ui", "") + "\n" + pref().getString("act", "") + "\n" + "pop " + pref().getBoolean("pop", false) + " listen=" + (NotiService.self != null) + " " + pref().getString("peek", "") + "\n" + pref().getString("vol", "") + "\n" + pref().getString("seen", "") + "\n" + PanelService.penInfo(this)).trim();
    if (!seen.isEmpty()) row(zc, "감지 기록", "문제가 있으면 복사해서 알려 주세요", "복사", true, v -> copy(seen));

    LinearLayout u = card("업데이트");
    status = text(old != null ? old.toString() : t("설치된 버전") + " " + version(), 16, Color.WHITE); status.setPadding(0, dp(12), 0, dp(12)); u.addView(status);
    upd = new Button(this); upd.setAllCaps(false); upd.setTextSize(16); upd.setTextColor(Color.WHITE); upd.setBackground(round(0xFFD0380F)); upd.setText(t(found == null ? "업데이트 확인" : "내려받아 설치")); upd.setEnabled(!busy);
    upd.setOnClickListener(v -> { if (found == null) check(); else install(); });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52)); lp.bottomMargin = dp(12); u.addView(upd, lp);
  }
  PackageInfo info() { try { return getPackageManager().getPackageInfo(getPackageName(), 0); } catch (Exception e) { throw new RuntimeException(e); } }
  String version() { return info().versionName; }
  void say(String s) { if (status != null) status.setText(t(s)); }
  void done(String s, JSONObject j) { runOnUiThread(() -> { busy = false; found = j; say(s); if (!isDestroyed()) draw(); }); }

  void check() {
    if (busy) return; busy = true; upd.setEnabled(false); say("확인하는 중…");
    new Thread(() -> {
      try {
        JSONObject j = Updater.check();
        if (j.getLong("versionCode") > info().getLongVersionCode()) done(t("새 버전") + " " + j.getString("versionName") + "\n" + (Lang.isJa(this) ? j.optString("notes_ja", j.optString("notes")) : j.optString("notes")), j);
        else done(t("최신 버전이에요") + " (" + version() + ")", null);
      } catch (Exception e) { done(t("확인하지 못했어요") + ": " + e.getMessage(), null); }
    }).start();
  }
  void install() {
    if (!getPackageManager().canRequestPackageInstalls()) { Toast.makeText(this, t("이 앱의 설치를 허용한 뒤 다시 눌러 주세요"), Toast.LENGTH_LONG).show(); go(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, true); return; }
    JSONObject j = found; busy = true; upd.setEnabled(false); say("내려받는 중…");
    new Thread(() -> { try { Updater.install(this, j); done("설치 화면에서 ‘업데이트’를 눌러 주세요", j); } catch (Exception e) { done(t("업데이트하지 못했어요") + ": " + t(String.valueOf(e.getMessage())), j); } }).start();
  }
}
