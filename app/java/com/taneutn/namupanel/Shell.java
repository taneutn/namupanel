package com.taneutn.namupanel;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.*;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

/** Shizuku(셸 권한)로 정해진 명령만 실행한다. 바깥에서 받은 글자를 명령에 넣지 않는다. */
class Shell {
  static final ExecutorService Q = Executors.newSingleThreadExecutor();
  static boolean running() { try { return Shizuku.pingBinder() && !Shizuku.isPreV11(); } catch (Throwable t) { return false; } }
  static boolean ready() { try { return running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; } catch (Throwable t) { return false; } }

  /** 차례대로 실행하고, 끝나면 성공 여부를 알려 준다. */
  static void run(java.util.function.Consumer<Boolean> done, String... cmd) {
    Q.execute(() -> {
      boolean ok = false;
      try {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class); m.setAccessible(true);
        java.lang.Process p = (java.lang.Process) m.invoke(null, cmd, null, null);
        ok = p.waitFor(6, TimeUnit.SECONDS) && p.exitValue() == 0; p.destroy();
      } catch (Throwable t) { Log.e("namupanel", "shell", t); }
      if (done != null) { boolean r = ok; new Handler(Looper.getMainLooper()).post(() -> done.accept(r)); }
    });
  }
  /** 원래 알림창·퀵패널 막기. 재부팅하면 시스템이 스스로 푼다. */
  static void block(boolean on) { if (ready()) run(null, "cmd", "statusbar", "send-disable-flag", on ? "statusbar-expansion" : "none"); }
  static void grant(Context c) { if (ready() && c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) run(null, "pm", "grant", c.getPackageName(), "android.permission.WRITE_SECURE_SETTINGS"); }

  /** 패널 버튼에 맞는 명령. 없으면 null. */
  static String[] toggle(String k, boolean on) {
    String e = on ? "enable" : "disable";
    switch (k) {
      case "wifi": return new String[]{"svc", "wifi", e};
      case "bt": return new String[]{"svc", "bluetooth", e};
      case "data": return new String[]{"svc", "data", e};
      case "nfc": return new String[]{"svc", "nfc", e};
      case "air": return new String[]{"cmd", "connectivity", "airplane-mode", e};
      case "save": return new String[]{"cmd", "power", "set-mode", on ? "1" : "0"};
      case "moon": return new String[]{"cmd", "uimode", "night", on ? "yes" : "no"};
    }
    return null;
  }
}
