package com.ambiance.hycross.car;

import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.SystemClock;
import android.webkit.WebView;

import androidx.car.app.SurfaceContainer;
import androidx.car.app.testing.TestCarContext;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/**
 * Pictures of every page at the size of a real car's screen, to look at: the film at the start, then each tab. Nothing is
 * judged here. The owner's car is the one it begins with (Android Auto keeps its bar below and rounds the corners):
 *
 *   am instrument -w -e class com.ambiance.hycross.car.CarShapesTest [-e w 1180 -e h 630 -e dpi 160 -e seen 16,12,1164,618] ...
 *
 * They are in the app's files as shape-*.png.
 */
@RunWith(AndroidJUnit4.class)
public class CarShapesTest {
    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Bundle args = InstrumentationRegistry.getArguments();
    private final int w = Integer.parseInt(args.getString("w", "1180"));
    private final int h = Integer.parseInt(args.getString("h", "630"));
    private ImageReader screen;
    private CarWebHost host;

    private static void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    private void look(String name) throws Exception {
        Image img = null;
        for (int i = 0; img == null && i < 60; i++) {
            SystemClock.sleep(50);
            img = screen.acquireLatestImage();
        }
        assertNotNull("nothing reached the car screen", img);
        Image.Plane p = img.getPlanes()[0];
        Bitmap b = Bitmap.createBitmap(p.getRowStride() / p.getPixelStride(), h, Bitmap.Config.ARGB_8888);
        b.copyPixelsFromBuffer(p.getBuffer());
        img.close();
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), "shape-" + name + ".png"))) {
            Bitmap.createBitmap(b, 0, 0, w, h).compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private void page(String js) throws Exception {
        Field f = CarWebHost.class.getDeclaredField("web");
        f.setAccessible(true);
        WebView web = (WebView) f.get(host);
        onMain(() -> web.evaluateJavascript(js, null));
    }

    private void open(String tab) throws Exception {
        page("window.dispatchEvent(new CustomEvent('ambiance:open',{detail:'" + tab + "'}))");
        SystemClock.sleep(1600);
    }

    @Test
    public void everyPageAtThisSize() throws Exception {
        String[] seen = args.getString("seen", "16,12,1164,618").split(",");
        Rect area = new Rect(Integer.parseInt(seen[0]), Integer.parseInt(seen[1]), Integer.parseInt(seen[2]), Integer.parseInt(seen[3]));
        screen = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        onMain(() -> {
            host = new CarWebHost(TestCarContext.createCarContext(ctx));
            host.start();
            host.resume();
            host.onSurfaceAvailable(new SurfaceContainer(screen.getSurface(), w, h, Integer.parseInt(args.getString("dpi", "160"))));
            host.onVisibleAreaChanged(area);
            host.onStableAreaChanged(area);
        });
        // the film, a picture every half second
        for (int i = 0; i < 18; i++) {
            SystemClock.sleep(330);
            look(String.format(java.util.Locale.ROOT, "film%02d", i));
        }
        SystemClock.sleep(3000);
        for (String tab : new String[] {"home", "moods", "effects", "favorites", "dashcam", "settings"}) {
            open(tab);
            look(tab);
        }
        // Home at its fullest: an effect running, the music leading, and the lights not to be found
        open("effects");
        page("document.querySelector('.effectcard').click()");
        open("home");
        look("home-effect");
        page("window.__ambianceCar.emit('musicSync',{on:true,by:'car'})");
        SystemClock.sleep(1500);
        look("home-music");
        page("window.__ambianceCar.emit('musicSync',{on:false,by:'car'});window.__ambianceCar.emit('lights',{state:'FAILED',detail:'Not found. Is the car on?',trouble:'taken'})");
        SystemClock.sleep(1500);
        look("home-away");
        onMain(host::showAfterglow);
        SystemClock.sleep(2000);
        look("afterglow");
        onMain(host::stop);
        screen.close();
    }
}
