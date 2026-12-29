package com.ambiance.hycross.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.FrameLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Afterglow on the car screen without a car: the same virtual display, Presentation and surface that
 * CarWebHost gives it on Android Auto, read back to see that it paints. Pictures of each theme are
 * left in the app's files (car-*.png) to look at.
 */
@RunWith(AndroidJUnit4.class)
public class AfterglowEmbedTest {
    private static final int W = 1280;
    private static final int H = 720;
    private static final int DPI = 200;

    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final AtomicInteger changes = new AtomicInteger();
    private ImageReader screen;
    private VirtualDisplay display;
    private Presentation window;
    private AfterglowEmbed embed;

    private static void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    @Before
    public void openOnACarScreen() {
        screen = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3);
        display = ctx.getSystemService(DisplayManager.class)
                .createVirtualDisplay("car", W, H, DPI, screen.getSurface(), 0);
        Bundle trip = new Bundle();
        trip.putFloat("trip.speed", 17f);
        trip.putFloat("trip.avg", 13f);
        trip.putFloat("trip.top", 25f);
        trip.putFloat("trip.dist", 12_400f);
        trip.putLong("trip.drive", 42 * 60_000L);
        trip.putLong("trip.start", System.currentTimeMillis() - 45 * 60_000L);
        onMain(() -> {
            window = new Presentation(ctx, display.getDisplay(), android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            FrameLayout frame = new FrameLayout(window.getContext());
            window.setContentView(frame);
            window.show();
            embed = new AfterglowEmbed(ctx, frame, changes::incrementAndGet);
            Rect all = new Rect(0, 0, W, H);
            embed.open(all, all, DPI, "music", trip);
        });
    }

    @After
    public void close() {
        onMain(() -> {
            embed.close();
            window.dismiss();
        });
        display.release();
        screen.close();
    }

    /** The newest frame, saved as car-{@code name}.png. */
    private Bitmap look(String name) throws Exception {
        SystemClock.sleep(1500);
        Image img = screen.acquireLatestImage();
        for (int i = 0; img == null && i < 40; i++) {
            SystemClock.sleep(50);
            img = screen.acquireLatestImage();
        }
        assertTrue("nothing reached the car screen", img != null);
        Image.Plane p = img.getPlanes()[0];
        Bitmap b = Bitmap.createBitmap(p.getRowStride() / p.getPixelStride(), H, Bitmap.Config.ARGB_8888);
        b.copyPixelsFromBuffer(p.getBuffer());
        img.close();
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), "car-" + name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return b;
    }

    /** How many of a grid of pixels are lit at all: a surface nobody painted is black. */
    private static int lit(Bitmap b) {
        int n = 0;
        for (int y = 20; y < H; y += 40) {
            for (int x = 20; x < W; x += 40) {
                int c = b.getPixel(x, y);
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 24) n++;
            }
        }
        return n;
    }

    @Test
    public void paintsEveryTheme() throws Exception {
        for (String theme : CarWebHost.THEMES) {
            onMain(() -> embed.theme(theme));
            assertTrue(theme + " is not painted", lit(look(theme)) > 200);
        }
    }

    @Test
    public void opensToBeWatchedAndWakesToATouch() throws Exception {
        assertFalse("it opens with no controls", embed.awake());
        int before = changes.get();
        embed.tap(400, 300);
        assertTrue(lit(look("touched")) > 200);
        assertTrue("a touch brings them up", embed.awake());
        assertTrue("and the car's buttons hear of it", changes.get() > before);
    }

    @Test
    public void remembersTheWordCapsule() {
        boolean was = embed.capsule();
        onMain(embed::toggleCapsule);
        assertEquals(!was, embed.capsule());
        onMain(embed::toggleCapsule);
        assertEquals(was, embed.capsule());
    }

    @Test
    public void survivesTheScreenComingAndGoing() throws Exception {
        onMain(() -> {
            embed.pause(); // another app takes the car screen
            embed.resume();
            Rect half = new Rect(0, 0, W / 2, H); // Android Auto's split view
            embed.place(half, new Rect(0, 0, W / 2, H));
        });
        look("half");
        onMain(() -> embed.place(new Rect(0, 0, W, H), new Rect(0, 0, W, H)));
        assertTrue(lit(look("whole")) > 200);
    }
}
