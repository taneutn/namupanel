package com.taneutn.namupanel;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import android.util.Log;

/** 재부팅 뒤 Shizuku가 늦게 켜져도 몇 분 동안 기다렸다가 권한과 패널 설정을 다시 잇는다. */
public class BootService extends Service {
  static final String CH = "boot", SZ = "moe.shizuku.privileged.api";
  static final int NID = 9;
  final Handler h = new Handler(Looper.getMainLooper());
  long until; boolean done, asked;

  SharedPreferences pref() { return getSharedPreferences("p", 0); }

  @Override public void onCreate() {
    super.onCreate();
    try {
      NotificationManager nm = getSystemService(NotificationManager.class);
      nm.createNotificationChannel(new NotificationChannel(CH, "Namu Panel 자동 시작", NotificationManager.IMPORTANCE_LOW));
      startForeground(NID, note("Shizuku 연결을 기다리는 중"));
    } catch (Exception e) { Log.e("namupanel", "bootfg", e); }
  }

  Notification note(String msg) {
    Intent open = getPackageManager().getLaunchIntentForPackage(SZ);
    if (open == null) open = new Intent(this, MainActivity.class);
    PendingIntent pi = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    return new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle("Namu Panel")
      .setContentText(msg).setContentIntent(pi).setOngoing(true).build();
  }

  void adb() {
    if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
    try {
      ContentResolver cr = getContentResolver();
      Settings.Global.putInt(cr, "adb_wifi_enabled", 1);
      Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
      Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L);
    } catch (Exception ignored) { }
  }

  boolean installed() { try { getPackageManager().getPackageInfo(SZ, 0); return true; } catch (Exception e) { return false; } }

  @Override public int onStartCommand(Intent i, int f, int id) {
    if (!pref().getBoolean("boot", true)) { stopSelf(); return START_NOT_STICKY; }
    until = SystemClock.uptimeMillis() + 10 * 60 * 1000L;
    h.removeCallbacks(poll);
    adb();
    poll.run();
    return START_NOT_STICKY;
  }

  final Runnable poll = new Runnable() {
    @Override public void run() {
      if (done) return;
      if (Shell.ready()) {
        Shell.grant(BootService.this);
        Shell.prepareShizuku();
        if (PanelService.self != null) PanelService.self.applyBlock();
        done = true; stopSelf(); return;
      }
      if (!installed()) { done = true; stopSelf(); return; }
      if (!asked && SystemClock.uptimeMillis() > until - 9 * 60 * 1000L + 20000L) {
        asked = true;
        try { getSystemService(NotificationManager.class).notify(NID, note("Shizuku 앱에서 시작을 눌러 주세요")); } catch (Exception ignored) { }
      }
      if (SystemClock.uptimeMillis() > until) { stopSelf(); return; }
      h.postDelayed(this, 4000);
    }
  };

  @Override public void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); }
  @Override public IBinder onBind(Intent i) { return null; }
}
