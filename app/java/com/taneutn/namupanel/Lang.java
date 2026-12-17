package com.taneutn.namupanel;

import android.content.Context;
import java.io.*;
import java.util.Locale;
import org.json.JSONObject;

/** 한국어 원문을 열쇠로 쓰는 번역표(assets/ja.json). 설정: 자동, 한국어, 일본어. */
class Lang {
  static JSONObject ja;
  static String pref(Context c) { return c.getSharedPreferences("p", 0).getString("lang", ""); }
  static boolean isJa(Context c) { String p = pref(c); return p.equals("ja") || p.isEmpty() && android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage().equals("ja"); }
  static synchronized JSONObject table(Context c) {
    if (ja == null) try (InputStream in = c.getAssets().open("ja.json")) {
      ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n);
      ja = new JSONObject(o.toString("UTF-8"));
    } catch (Exception e) { ja = new JSONObject(); }
    return ja;
  }
  static String t(Context c, String s) { return isJa(c) ? table(c).optString(s, s) : s; }
}
