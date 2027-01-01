package com.ambiance.hycross.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.ImageReader;
import android.os.SystemClock;
import android.webkit.WebView;

import androidx.car.app.SurfaceContainer;
import androidx.car.app.testing.TestCarContext;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ambiance.hycross.afterglow.AfterglowDesigns;
import com.ambiance.hycross.cabin.CabinMoods;
import com.ambiance.hycross.lights.Cue;
import com.ambiance.hycross.lights.LightsLink;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * What the car's page asks the phone's side for and hears back, for the smart parts (docs/SMART.md): a mood of the whole cabin, and
 * the sign at the feet. In the shrunk build too, as CarPageTest. Needs the pretend lights (tools/car-sim, box.py).
 */
@RunWith(AndroidJUnit4.class)
public class CarCabinMoodTest {
    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private ImageReader screen;
    private CarWebHost host;

    private static void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    private static void until(String what, BooleanSupplier is) {
        long end = SystemClock.uptimeMillis() + 60_000;
        while (!is.getAsBoolean()) {
            assertTrue(what, SystemClock.uptimeMillis() < end);
            SystemClock.sleep(100);
        }
    }

    @Before
    public void openOnACarScreen() {
        screen = ImageReader.newInstance(1180, 630, PixelFormat.RGBA_8888, 3); // the owner's own
        onMain(() -> {
            host = new CarWebHost(TestCarContext.createCarContext(ctx));
            host.start();
            host.resume();
            host.onSurfaceAvailable(new SurfaceContainer(screen.getSurface(), 1180, 630, 160));
            host.onVisibleAreaChanged(new Rect(16, 88, 1164, 618));
            host.onStableAreaChanged(new Rect(16, 88, 1164, 618));
        });
    }

    @After
    public void close() {
        CabinMoods.undo();
        onMain(host::stop);
        screen.close();
    }

    private String page(String code) {
        try {
            Field f = CarWebHost.class.getDeclaredField("web");
            f.setAccessible(true);
            String[] out = new String[1];
            CountDownLatch done = new CountDownLatch(1);
            onMain(() -> {
                try {
                    WebView web = (WebView) f.get(host);
                    assertNotNull(web);
                    web.evaluateJavascript(code, v -> {
                        out[0] = v;
                        done.countDown();
                    });
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue("the page answers", done.await(20, TimeUnit.SECONDS));
            return out[0];
        } catch (ReflectiveOperationException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static String button(String name) {
        return "[...document.querySelectorAll('button,a')].find(b=>(b.getAttribute('aria-label')||b.textContent).trim()==='" + name + "')";
    }

    private void tap(String name) {
        until("a button " + name, () -> "true".equals(page("!!" + button(name))));
        page(button(name) + ".click()");
    }

    private boolean pressed(String name) {
        return "\"true\"".equals(page(button(name) + "?.getAttribute('aria-pressed')"));
    }

    @Test
    public void aMoodOfTheWholeCabinFromTheCarAndOutOfItAgain() {
        until("the lights are there", LightsLink::isReady);
        String design = AfterglowDesigns.chosen(ctx);
        tap("Moods");
        tap("Relax");
        until("the phone's side has it", () -> "relax".equals(CabinMoods.id()));
        until("the button says so", () -> pressed("Relax"));
        assertEquals(AfterglowDesigns.GALAXY, AfterglowDesigns.chosen(ctx));
        until("the page has its colours", () -> page("JSON.parse(AmbianceCar.prefsGet('ambiance.chosen')).zones[1].hex").contains("#4f7dff"));
        tap("Relax");
        until("and it is over", () -> CabinMoods.id() == null && !pressed("Relax"));
        assertEquals(design, AfterglowDesigns.chosen(ctx));
    }

    @Test
    public void thePageAsksForTheSignAtTheFeetAndAHandEndsIt() {
        until("the lights are there", LightsLink::isReady);
        tap("Moods");
        tap("Long drive"); // something the feet can come back to
        SystemClock.sleep(1_500);
        page("AmbianceCar.listening(true)");
        until("the sign", () -> LightsLink.getCue().getValue() == Cue.LISTENING);
        page("AmbianceCar.handsOn()");
        until("a hand ends it", () -> LightsLink.getCue().getValue() == null);
        page("AmbianceCar.listening(false)");
    }
}
