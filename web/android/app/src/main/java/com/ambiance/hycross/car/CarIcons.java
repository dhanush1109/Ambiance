package com.ambiance.hycross.car;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;

/**
 * Small drawn icons for the buttons at the top of a car screen.
 *
 * Android Auto allows two buttons there but only one with words, so the
 * second one is a picture: minus and plus for the animation speed, a sun for
 * brightness. Drawn, not shipped as files: they are a few strokes.
 */
final class CarIcons {

    private static final int N = 96;

    private CarIcons() {}

    static CarIcon minus() {
        Canvas c = new Canvas();
        Bitmap b = canvas(c);
        c.drawLine(N * 0.24f, N / 2f, N * 0.76f, N / 2f, stroke());
        return icon(b);
    }

    static CarIcon plus() {
        Canvas c = new Canvas();
        Bitmap b = canvas(c);
        Paint p = stroke();
        c.drawLine(N * 0.24f, N / 2f, N * 0.76f, N / 2f, p);
        c.drawLine(N / 2f, N * 0.24f, N / 2f, N * 0.76f, p);
        return icon(b);
    }

    static CarIcon sun() {
        Canvas c = new Canvas();
        Bitmap b = canvas(c);
        Paint p = stroke();
        float m = N / 2f;
        c.drawCircle(m, m, N * 0.16f, p);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            c.drawLine(m + cos * N * 0.28f, m + sin * N * 0.28f, m + cos * N * 0.40f, m + sin * N * 0.40f, p);
        }
        return icon(b);
    }

    private static Bitmap canvas(Canvas c) {
        Bitmap b = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888);
        c.setBitmap(b);
        return b;
    }

    private static Paint stroke() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xffffffff);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(N * 0.08f);
        p.setStrokeCap(Paint.Cap.ROUND);
        return p;
    }

    private static CarIcon icon(Bitmap b) {
        return new CarIcon.Builder(IconCompat.createWithBitmap(b)).build();
    }
}
