package com.taneutn.namupanel;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** 시스템 블러가 없는 기기용: 화면을 작게 줄여 흐리게 만든 그림. 메모리에만 두고 패널을 닫으면 버린다. */
class Glass extends Drawable {
  final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG); final float r; final int tint;
  Glass(Bitmap b, Point screen, int x, int y, float r, int tint) {
    BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); Matrix m = new Matrix();
    m.setScale(screen.x / (float) b.getWidth(), screen.y / (float) b.getHeight()); m.postTranslate(-x, -y); s.setLocalMatrix(m);
    p.setShader(s); t.setColor(tint); this.r = r; this.tint = tint;
  }
  @Override public void draw(Canvas c) { RectF f = new RectF(getBounds()); c.drawRoundRect(f, r, r, p); c.drawRoundRect(f, r, r, t); }
  @Override public void getOutline(Outline o) { o.setRoundRect(getBounds(), r); }
  @Override public void setAlpha(int a) { p.setAlpha(a); t.setAlpha(Color.alpha(tint) * a / 255); invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter f) { }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

  static Bitmap blur(Bitmap src, int r) {
    Bitmap b = src.copy(Bitmap.Config.ARGB_8888, true); if (r < 1) return b;
    int w = b.getWidth(), h = b.getHeight(); int[] a = new int[w * h], o = new int[w * h]; b.getPixels(a, 0, w, 0, 0, w, h);
    for (int i = 0; i < 3; i++) { pass(a, o, w, h, r); pass(o, a, h, w, r); }
    b.setPixels(a, 0, w, 0, 0, w, h); return b;
  }
  /** 가로로 평균을 내고 행과 열을 바꿔 쓴다. 두 번 부르면 원래 방향이 된다. */
  static void pass(int[] in, int[] out, int w, int h, int r) {
    int n = 2 * r + 1;
    for (int y = 0; y < h; y++) {
      int R = 0, G = 0, B = 0, row = y * w;
      for (int k = -r; k <= r; k++) { int c = in[row + Math.max(0, Math.min(w - 1, k))]; R += c >> 16 & 255; G += c >> 8 & 255; B += c & 255; }
      for (int x = 0; x < w; x++) {
        out[x * h + y] = 0xFF000000 | R / n << 16 | G / n << 8 | B / n;
        int d = in[row + Math.max(0, x - r)], c = in[row + Math.min(w - 1, x + r + 1)];
        R += (c >> 16 & 255) - (d >> 16 & 255); G += (c >> 8 & 255) - (d >> 8 & 255); B += (c & 255) - (d & 255);
      }
    }
  }
}
