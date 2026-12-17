package com.taneutn.namupanel;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import java.io.*;
import java.net.*;
import java.security.*;
import org.json.JSONObject;

/** GitHub의 update.json을 보고, APK의 SHA-256을 확인한 뒤 설치 화면을 연다. */
class Updater {
  static final String BASE = "https://raw.githubusercontent.com/taneutn/namupanel/main/";

  /** raw 주소는 최대 5분 동안 예전 내용을 주므로, 버전 정보는 API에서 먼저 읽는다. */
  static final String API = "https://api.github.com/repos/taneutn/namupanel/contents/update.json?ref=main";

  static InputStream open(String path) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(path.startsWith("https:") ? path : BASE + path).openConnection();
    if (path.equals(API)) { c.setRequestProperty("Accept", "application/vnd.github.raw+json"); c.setRequestProperty("User-Agent", "NamuPanel"); }
    c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setUseCaches(false);
    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
    return c.getInputStream();
  }

  static JSONObject check() throws Exception {
    try { return read(API); } catch (Exception e) { return read("update.json"); }
  }
  static JSONObject read(String path) throws Exception {
    try (InputStream in = open(path)) {
      ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
      while ((n = in.read(b)) > 0) o.write(b, 0, n);
      return new JSONObject(o.toString("UTF-8"));
    }
  }

  static void install(Activity a, JSONObject j) throws Exception {
    File f = new File(a.getCacheDir(), "update.apk");
    MessageDigest d = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[65536]; int n;
    try (InputStream in = open(j.getString("apk")); OutputStream o = new FileOutputStream(f)) {
      while ((n = in.read(b)) > 0) { o.write(b, 0, n); d.update(b, 0, n); }
    }
    StringBuilder h = new StringBuilder(); for (byte x : d.digest()) h.append(String.format("%02x", x));
    if (!h.toString().equalsIgnoreCase(j.getString("sha256"))) { f.delete(); throw new IOException("받은 파일이 올바르지 않아요"); }
    PackageInstaller pi = a.getPackageManager().getPackageInstaller();
    PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    p.setAppPackageName(a.getPackageName());
    int id = pi.createSession(p);
    try (PackageInstaller.Session s = pi.openSession(id)) {
      try (InputStream in = new FileInputStream(f); OutputStream o = s.openWrite("apk", 0, f.length())) {
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        s.fsync(o);
      }
      Intent i = new Intent("com.taneutn.namupanel.INSTALLED").setPackage(a.getPackageName());
      int fl = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
      s.commit(PendingIntent.getBroadcast(a, 1, i, fl).getIntentSender());
    }
    f.delete();
  }
}
