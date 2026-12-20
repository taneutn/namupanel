package com.taneutn.namupanel;

import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/** 재부팅·업데이트 뒤 Shizuku 연결과 알림 접근을 다시 준비한다. */
public class BootReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    String a = i == null ? "" : String.valueOf(i.getAction());
    if (!(Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a)
      || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a) || "android.intent.action.QUICKBOOT_POWERON".equals(a))) return;
    if (!c.getSharedPreferences("p", 0).getBoolean("boot", true)) return;
    try {
      if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED) try {
        ContentResolver cr = c.getContentResolver();
        Settings.Global.putInt(cr, "adb_wifi_enabled", 1);
        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
        Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L);
      } catch (Exception ignored) { }
      NotiService.wake(c);
      Intent s = new Intent(c, BootService.class);
      if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
    } catch (Exception e) { Log.e("namupanel", "boot", e); }
  }
}
