package com.ambiance.hycross.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.Image;
import android.media.ImageReader;
import android.os.SystemClock;
import android.util.Log;
import android.webkit.WebView;

import androidx.car.app.SurfaceContainer;
import androidx.car.app.testing.TestCarContext;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ambiance.hycross.PageStore;
import com.ambiance.hycross.afterglow.AfterglowThemes;
import com.ambiance.hycross.lights.LightsLink;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The whole car screen without a car: Ambiance's page on the surface that Android Auto would give it, touched as a car
 * touches it, and read back; and what it tells the lights. For the shrunk build too, which is what goes on the phones:
 * gradlew assembleRelease assembleReleaseAndroidTest -Pdesk -PtestRelease. It chooses looks, so it is for the emulator or
 * the test copy only. Pictures are left in the app's files (car-page-*.png).
 */
@RunWith(AndroidJUnit4.class)
public class CarPageTest {
    private static final int W = 1280;
    private static final int H = 720;
    private static final int DPI = 160;

    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final List<String> told = Collections.synchronizedList(new ArrayList<>());
    private final LightsLink.Watcher ear = (who, frame) -> {
        if (who == LightsLink.Who.CAR) told.add(new String(frame, StandardCharsets.US_ASCII));
    };
    private ImageReader screen;
    private CarWebHost host;

    private static void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    @Before
    public void openOnACarScreen() {
        screen = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3);
        LightsLink.watch(ear, true);
        onMain(() -> {
            host = new CarWebHost(TestCarContext.createCarContext(ctx));
            host.start();
            host.resume();
            host.onSurfaceAvailable(new SurfaceContainer(screen.getSurface(), W, H, DPI));
            host.onVisibleAreaChanged(new Rect(0, 0, W, H));
            host.onStableAreaChanged(new Rect(0, 0, W, H));
        });
    }

    @After
    public void close() {
        onMain(host::stop);
        LightsLink.watch(ear, false);
        screen.close();
    }

    /** What the page answers, as JSON. */
    private String page(String code) throws Exception {
        Field f = CarWebHost.class.getDeclaredField("web");
        f.setAccessible(true);
        String[] out = new String[1];
        CountDownLatch done = new CountDownLatch(1);
        onMain(() -> {
            try {
                WebView web = (WebView) f.get(host);
                assertNotNull("the page has no view", web);
                web.evaluateJavascript(code, v -> {
                    out[0] = v;
                    done.countDown();
                });
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        });
        assertTrue("the page does not answer", done.await(20, TimeUnit.SECONDS));
        return out[0];
    }

    /** Touch the first thing whose name begins so, once it is there and nothing (the film at the start) lies on it. */
    private void tap(String name) throws Exception {
        String where = "(function(n){for(const e of document.querySelectorAll('button,[role=button],a')){"
                + "const s=(e.getAttribute('aria-label')||e.textContent).trim();if(!s.startsWith(n))continue;"
                + "e.scrollIntoView({block:'center'});const r=e.getBoundingClientRect();if(!r.width)continue;"
                + "const x=r.left+r.width/2,y=r.top+r.height/2,o=document.elementFromPoint(x,y);"
                + "if(o&&(e.contains(o)||o.contains(e)))return [x*devicePixelRatio,y*devicePixelRatio]}return null})("
                + JSONObject.quote(name) + ")";
        long end = SystemClock.uptimeMillis() + 60_000;
        String at = "null";
        while ("null".equals(at)) {
            assertTrue("never there to touch: " + name + "; the page says " + page("document.body.innerText.slice(0,300)"), SystemClock.uptimeMillis() < end);
            SystemClock.sleep(400);
            at = page(where);
        }
        SystemClock.sleep(500); // it may still be gliding there
        JSONArray p = new JSONArray(page(where));
        host.onClick((float) p.getDouble(0), (float) p.getDouble(1));
        SystemClock.sleep(900);
    }

    private interface Check { boolean holds() throws Exception; }

    /** What has to be so at once for a person, and on a laptop that does other things too at least before long. The log says how long. */
    private void within(String what, Check c) throws Exception {
        long began = SystemClock.uptimeMillis();
        boolean so;
        while (!(so = c.holds()) && SystemClock.uptimeMillis() - began < 6_000) SystemClock.sleep(50);
        Log.i("CarPageTest", what + ": " + (so ? "after " : "not within ") + (SystemClock.uptimeMillis() - began) + " ms");
        assertTrue(what, so);
    }

    /** The theme that the Afterglow on the car's screen is painting. */
    private String painted() throws Exception {
        Object o = host;
        for (String name : new String[] {"afterglow", "painter", "theme"}) {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            o = f.get(o);
            assertNotNull(name, o);
        }
        return String.valueOf(o);
    }

    private void hears(String frame) {
        long end = SystemClock.uptimeMillis() + 6_000;
        while (!told.contains(frame)) {
            assertTrue("the lights were never told " + frame + ", only " + told, SystemClock.uptimeMillis() < end);
            SystemClock.sleep(50);
        }
    }

    /** The newest frame, saved as car-page-{@code name}.png; how many of a grid of pixels are lit at all. */
    private int look(String name) throws Exception {
        SystemClock.sleep(1200);
        Image img = screen.acquireLatestImage();
        for (int i = 0; img == null && i < 60; i++) {
            SystemClock.sleep(50);
            img = screen.acquireLatestImage();
        }
        assertNotNull("nothing reached the car screen", img);
        Image.Plane p = img.getPlanes()[0];
        Bitmap b = Bitmap.createBitmap(p.getRowStride() / p.getPixelStride(), H, Bitmap.Config.ARGB_8888);
        b.copyPixelsFromBuffer(p.getBuffer());
        img.close();
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), "car-page-" + name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        int lit = 0;
        for (int y = 20; y < H; y += 40) {
            for (int x = 20; x < W; x += 40) {
                int c = b.getPixel(x, y);
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 24) lit++;
            }
        }
        return lit;
    }

    @Test
    public void thePageIsPaintedTouchedAndTellsTheLights() throws Exception {
        tap("Moods");
        assertEquals("it knows that it is on a car's screen", "\"car\"", page("document.documentElement.dataset.shell"));
        tap("Cobalt Cruise");
        hears("<102e6bff>");
        hears("<090b2b8a>");
        within("the phone's screens hear of it", () -> PageStore.of(ctx).getString("ambiance.chosen", "").contains("\"moodId\":\"cobalt-cruise\""));
        assertTrue("the page is not painted", look("moods") > 200);
        assertEquals("and the page can ask how bright the cabin really is", "\"{\\\"1\\\":6,\\\"2\\\":3}\"", page("AmbianceCar.lit()"));

        tap("Home");
        told.clear();
        tap("Turn cabin lights off");
        hears("<0700>");
        tap("Turn cabin lights on");
        hears("<0701>");
        assertTrue(look("home") > 200);

        tap("Effects");
        assertTrue(look("effects") > 200);
        tap("Saved");
        assertTrue(look("saved") > 200);
    }

    @Test
    public void afterglowCoversThePageAndLeavesIt() throws Exception {
        tap("Moods");
        onMain(host::showAfterglow);
        assertTrue(host.afterglowShowing());
        int[] lit = {0};
        within("Afterglow is painted", () -> (lit[0] = look("afterglow")) > 100);
        Log.i("CarPageTest", "Afterglow: " + lit[0] + " of 576 points lit");
        // chosen on the phone meanwhile (Music, How Afterglow looks): the car follows at once
        for (String theme : new String[] {"trip", "music"}) {
            AfterglowThemes.INSTANCE.choose(ctx, theme);
            // at once for a person; a PC that is building something else may take longer
            for (int i = 0; i < 40 && !theme.equals(painted()); i++) SystemClock.sleep(75);
            assertEquals(theme, painted());
        }
        // several in a row, and none of them comes back: the page used to save each once more, some after the next
        for (String theme : new String[] {"trip", "speed", "mix", "music"}) {
            AfterglowThemes.INSTANCE.choose(ctx, theme);
            SystemClock.sleep(15);
        }
        SystemClock.sleep(900);
        assertEquals("music", painted());
        // the car's own choice, then another on the phone, then the car's again
        page("AmbianceCar.prefsSet('ambiance.afterglowTheme', JSON.stringify({state:{theme:'trip'},version:1}))");
        SystemClock.sleep(300);
        for (String theme : new String[] {"music", "trip"}) {
            AfterglowThemes.INSTANCE.choose(ctx, theme);
            for (int i = 0; i < 40 && !theme.equals(painted()); i++) SystemClock.sleep(75);
            assertEquals(theme, painted());
        }
        AfterglowThemes.INSTANCE.choose(ctx, "music");
        onMain(() -> host.closeAfterglow("the test"));
        tap("Home");
        assertTrue(look("after") > 200);
    }
}
