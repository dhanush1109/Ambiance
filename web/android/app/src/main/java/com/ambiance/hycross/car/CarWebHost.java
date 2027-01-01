package com.ambiance.hycross.car;

import android.annotation.SuppressLint;
import android.app.Presentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.net.Uri;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.CarToast;

import com.ambiance.hycross.MusicSyncBridge;
import com.ambiance.hycross.PageStore;
import com.ambiance.hycross.afterglow.AfterglowConductor;
import com.ambiance.hycross.afterglow.AfterglowDesigns;
import com.ambiance.hycross.afterglow.AfterglowLights;
import com.ambiance.hycross.cabin.Cabin;
import com.ambiance.hycross.cabin.CabinMoods;
import com.ambiance.hycross.cabin.Levels;
import com.ambiance.hycross.drive.DriveLog;
import com.ambiance.hycross.lights.LightsLink;
import com.ambiance.hycross.smart.CarArrival;
import com.ambiance.hycross.smart.Habits;
import com.ambiance.hycross.smart.Signs;
import com.ambiance.hycross.sound.AutoEq;
import com.ambiance.hycross.sound.SoundCard;
import com.ambiance.hycross.voice.Ears;
import com.ambiance.hycross.voice.Voice;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Shows the phone app's own page on the car screen.
 *
 * Android Auto does not mirror apps, and its templates can only ever look like
 * Android Auto. To make the car look like the phone app, the car app asks for a
 * bare drawing surface instead (the navigation category's privilege) and puts the very same page on it: a private
 * virtual display drawn into that surface, a Presentation on the display, and a
 * WebView in it loading the app's built web assets (assets/public, what
 * Capacitor serves on the phone), from the same https://localhost origin.
 *
 * That WebView has no Capacitor, so it gets one JavaScript object instead,
 * {@code window.AmbianceCar} ({@link Bridge}): the app's saved settings (the
 * SharedPreferences store Capacitor Preferences writes), the controller (the
 * app's one link, {@link LightsLink}), and Music Sync. The page side is
 * web/src/services/carShell.js and carTransport.js.
 *
 * Touch: the car reports taps with a position, and drags only as distances.
 * A tap becomes a touch down and up at that point; a drag becomes a touch held
 * at the middle of the screen and moved by those distances, so the page
 * scrolls, and flings, as it does under a finger.
 *
 * Show Afterglow puts Afterglow over the page, in whatever part of the car screen Ambiance has
 * ({@link AfterglowEmbed}), with the theme chosen on the Saved screen and
 * the trip so far ({@link TripMeter}). The car's touches go to it until it is closed again.
 *
 * Personal use only: a navigation app that is not one is not allowed on Play.
 */
final class CarWebHost implements SurfaceCallback {

    /** What the car screen's buttons follow: Afterglow showing, and its controls up or not. */
    interface Listener {
        void onAfterglowChanged();
    }

    /** Afterglow's themes, in the order the car's theme button goes round them (the Saved screen's). */
    static final List<String> THEMES = Arrays.asList("music", "speed", "trip", "mix");
    private static final List<String> THEME_NAMES = Arrays.asList("Music", "Speed", "Trip", "Lyrics & speed");
    /** The page's saved theme (state/afterglowThemeStore.js), in Capacitor Preferences' store. */
    private static final String THEME_KEY = "ambiance.afterglowTheme";

    private static final String TAG = "AmbianceCarWeb";

    /** As on the phone (Capacitor's androidScheme https), so the relay and dash cam calls are the same. */
    private static final String ORIGIN_HOST = "localhost";
    private static final String START_URL = "https://" + ORIGIN_HOST + "/";

    /**
     * A full car screen is laid out about this many CSS pixels wide: past the app's 900 px
     * tablet layout (rail on the left, cards across), and large enough to read and touch at arm's
     * length. Never smaller than the car's own scale.
     */
    private static final float TARGET_CSS_WIDTH = 1040f;

    /** A drag with no movement for this long has ended (the car does not say when a finger lifts). */
    private static final long DRAG_END_MS = 90L;
    /**
     * A drag's first step is the finger's travel past the touch slop: a few pixels. One of
     * hundreds is not a finger (the Desktop Head Unit reports one when its window misses the
     * press), and would set the page scrolling the wrong way: it is dropped.
     */
    private static final float FIRST_STEP_MAX_PX = 160f;
    /** How long a synthesised tap is held, so the page sees the press. */
    private static final long TAP_HOLD_MS = 45L;

    private final CarContext car;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final boolean debuggable;

    private VirtualDisplay display;
    private Presentation presentation;
    private FrameLayout frame;
    private WebView web;

    private Surface surface;
    private int width;
    private int height;
    private int densityDpi;
    private Rect visible = new Rect();
    private Rect stable = new Rect();
    /** The car's own scale (Afterglow is drawn at it). */
    private int carDpi = 160;

    private TripMeter trip;
    private AfterglowEmbed afterglow;
    private Listener listener;
    /** The most of the screen the page has had full screen (see {@link #pageArea}). */
    private final Rect fullArea = new Rect();
    /** The same for the dashboard's card, while it stays the same card (see {@link #pageArea}). */
    private final Rect cardArea = new Rect();
    /** Android Auto has said what is visible (until then {@link #visible} is the whole surface). */
    private boolean visibleKnown;
    private boolean shown;

    /**
     * Samsung phones stop an app's screen updates a few seconds after its phone screen is left, and
     * do not see that it is on the car screen too: a page that starts after that is loaded, answers,
     * and is never drawn (20 s of black on the Galaxy A73, One UI 8, 2026-12-26). So the car screen
     * asks for a frame now and then; while none comes, the page is redrawn by the clock instead.
     */
    private static final long FRAME_LATE_MS = 250L;
    private static final long REDRAW_MS = 33L;
    private boolean frameAsked;
    private long frameAskedAt;
    private boolean framesStopped;
    private final Choreographer.FrameCallback onFrame = t -> frameAsked = false;
    private final Runnable keepDrawing = new Runnable() {
        @Override
        public void run() {
            if (web == null || !shown) return; // resume() or the next page starts it again
            long now = SystemClock.uptimeMillis();
            if (!frameAsked) {
                frameAsked = true;
                frameAskedAt = now;
                Choreographer.getInstance().postFrameCallback(onFrame);
            }
            boolean stopped = now - frameAskedAt > FRAME_LATE_MS;
            if (stopped != framesStopped) {
                framesStopped = stopped;
                Log.i(TAG, stopped ? "the phone stopped this screen's updates: drawing by the clock"
                        : "the phone's screen updates are back");
            }
            if (stopped) web.invalidate();
            main.postDelayed(this, stopped ? REDRAW_MS : FRAME_LATE_MS);
        }
    };

    // A drag in progress
    private long dragDown = -1L;
    private float dragX;
    private float dragY;
    private final Runnable endDrag = this::finishDrag;

    private final MusicSyncBridge.Listener onMusicSync = (on, by) -> {
        // the page's own changes come back as the car's; only the phone's are news to it
        if (MusicSyncBridge.BY_CAR.equals(by)) return;
        emit("musicSync", "{\"on\":" + on + ",\"by\":" + JSONObject.quote(by) + "}");
    };

    private final LightsLink.Listener onLights = now -> emit("lights", lightsJson(now));
    private final AutoEq.Listener onAutoEq = now -> emit("autoEq", now.json().toString());
    private final Runnable onMood = () -> emit("cabinMood", "{\"id\":" + (CabinMoods.id() == null ? "null" : JSONObject.quote(CabinMoods.id())) + "}");
    private final Runnable onHour = () -> {
        String light = Cabin.hour();
        if (light != null) emit("hour", light);
    };
    /** The page asked for the lights and has not let them go (Music Sync has them otherwise). */
    private boolean pageWantsLights;

    CarWebHost(@NonNull CarContext car) {
        this.car = car;
        this.debuggable = (car.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    /** Whether this phone and car can show the page: a WebView, and a car that reports taps. */
    static boolean canShow(@NonNull CarContext car) {
        try {
            // SurfaceCallback.onClick needs car API 5; without it the page could not be touched
            return car.getCarAppApiLevel() >= 5 && WebView.getCurrentWebViewPackage() != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Ask for the surface. Call before the first template is returned. */
    void start() {
        try {
            car.getCarService(AppManager.class).setSurfaceCallback(this);
        } catch (RuntimeException e) {
            Log.w(TAG, "setSurfaceCallback failed", e);
        }
        MusicSyncBridge.addListener(onMusicSync);
        saved().registerOnSharedPreferenceChangeListener(onSaved);
        LightsLink.addListener(onLights);
        Cabin.addHourListener(onHour);
        CabinMoods.addListener(onMood);
        SoundCard.addListener(car, onAutoEq);
        trip = new TripMeter(car);
        trip.setListener(t -> {
            if (afterglow != null) afterglow.trip(t.toBundle());
        });
        trip.start();
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Android Auto puts the last app back on its screen as the car starts: within this, nobody has opened it. */
    private static final long SETTLING_MS = 20_000;
    /** The page asks a little after it was opened: it may have to load, and play its film, first. */
    private static final long OPENED_MS = 25_000;
    /** When someone opened Ambiance on the car screen (elapsedRealtime); 0: nobody did, or the page has asked. */
    private volatile long openedAt;

    /** Opened, or asked for again while it was in front: the page may listen for a wish (web/src/services/voice.js). */
    void opened() {
        if (CarArrival.connectedFor() < SETTLING_MS) return;
        openedAt = SystemClock.elapsedRealtime();
        emit("opened", "{}");
    }

    /** The car screen is up: keep the link, and let the page know it is in front. */
    void resume() {
        shown = true;
        DriveLog.screen(true);
        if (pageWantsLights) LightsLink.want(car, LightsLink.Who.CAR, true);
        if (web != null) web.onResume();
        watchFrames();
        if (afterglow != null) afterglow.resume();
        emit("screen", "{\"shown\":true}");
        opened();
    }

    /** Another app is on the car screen: the lights stay as they are, and the link closes after a moment. */
    void pause() {
        shown = false;
        DriveLog.screen(false);
        openedAt = 0;
        emit("screen", "{\"shown\":false}");
        LightsLink.want(car, LightsLink.Who.CAR, false);
        Ears.stop(Ears.CAR);
        Signs.listening(car, Ears.CAR, false); // the page hears of it, but may not get to say so any more
        if (web != null) web.onPause();
        if (afterglow != null) afterglow.pause();
        cancelDrag();
    }

    void stop() {
        pause();
        MusicSyncBridge.removeListener(onMusicSync);
        saved().unregisterOnSharedPreferenceChangeListener(onSaved);
        LightsLink.removeListener(onLights);
        Cabin.removeHourListener(onHour);
        CabinMoods.removeListener(onMood);
        SoundCard.removeListener(car, onAutoEq);
        if (trip != null) trip.stop();
        closeAfterglow("the car screen closed");
        try {
            car.getCarService(AppManager.class).setSurfaceCallback(IdleSurfaceCallback.INSTANCE);
        } catch (RuntimeException ignored) {
            // the car has gone
        }
        tearDown();
    }

    private void tearDown() {
        if (web != null) {
            web.removeJavascriptInterface("AmbianceCar");
            web.destroy();
            web = null;
        }
        if (presentation != null) {
            try {
                presentation.dismiss();
            } catch (RuntimeException ignored) {
                // its display is already gone
            }
            presentation = null;
        }
        frame = null;
        if (display != null) {
            display.release();
            display = null;
        }
        surface = null;
    }

    private static final class IdleSurfaceCallback implements SurfaceCallback {
        static final IdleSurfaceCallback INSTANCE = new IdleSurfaceCallback();

        @Override
        public void onSurfaceAvailable(@NonNull SurfaceContainer container) {}

        @Override
        public void onSurfaceDestroyed(@NonNull SurfaceContainer container) {}
    }

    // ---- the surface -------------------------------------------------------

    @Override
    public void onSurfaceAvailable(@NonNull SurfaceContainer container) {
        Surface s = container.getSurface();
        if (s == null) return;
        surface = s;
        width = container.getWidth();
        height = container.getHeight();
        carDpi = container.getDpi() > 0 ? container.getDpi() : 160;
        // the car's own scale, or larger, so the page is about TARGET_CSS_WIDTH wide full screen
        float scale = Math.max(carDpi / 160f, width / TARGET_CSS_WIDTH);
        densityDpi = Math.round(160f * scale);
        if (visible.isEmpty()) visible = new Rect(0, 0, width, height);
        fullArea.setEmpty();
        cardArea.setEmpty();
        Log.i(TAG, "surface " + width + "x" + height + " at " + carDpi + " dpi; page at "
                + densityDpi + " dpi (" + Math.round(width / scale) + " CSS px wide)");

        try {
            if (display == null) {
                DisplayManager dm = car.getSystemService(DisplayManager.class);
                display = dm.createVirtualDisplay("Ambiance", width, height, densityDpi, s, 0);
                showPage();
            } else {
                display.resize(width, height, densityDpi);
                display.setSurface(s);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "could not show the page on the car screen", e);
        }
    }

    @Override
    public void onSurfaceDestroyed(@NonNull SurfaceContainer container) {
        if (surface == container.getSurface()) {
            surface = null;
            if (display != null) display.setSurface(null);
        }
    }

    @Override
    public void onVisibleAreaChanged(@NonNull Rect visibleArea) {
        if (visibleArea.equals(visible)) return;
        Log.i(TAG, "visible area " + visibleArea + " of " + width + "x" + height + " (stable " + stable + ")");
        visible = new Rect(visibleArea);
        visibleKnown = true;
        place();
    }

    @Override
    public void onStableAreaChanged(@NonNull Rect stableArea) {
        if (stableArea.equals(stable)) return;
        Log.i(TAG, "stable area " + stableArea + " of " + width + "x" + height);
        stable = new Rect(stableArea);
        place();
    }

    /** In the dashboard the page has a card beside Android Auto's own. */
    private boolean inDashboard() {
        return width > 0 && visible.width() < width * 0.7f;
    }

    /**
     * The car's touches are the page's: full screen, and in the dashboard's big card beside the
     * media card (about 750 of 1190 px), where Android Auto passes them on and does not open the
     * app full screen (seen on the DHU, 2026-12-26: the Saved tab and Show Afterglow did nothing
     * there while they were dropped). Only the narrow card's are left to Android Auto.
     */
    private boolean touchable() {
        return width <= 0 || visible.width() >= width * 0.5f;
    }

    // ---- the page ----------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private void showPage() {
        presentation = new Presentation(car, display.getDisplay(), android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        Context ui = presentation.getContext();
        frame = new FrameLayout(ui);
        frame.setBackgroundColor(Color.BLACK);
        presentation.setContentView(frame);
        presentation.setCancelable(false);
        if (debuggable) WebView.setWebContentsDebuggingEnabled(true);
        addWebView(ui);
        try {
            presentation.show();
        } catch (RuntimeException e) {
            Log.e(TAG, "the car screen refused the page", e);
            tearDown();
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void addWebView(Context ui) {
        web = new WebView(ui);
        web.setBackgroundColor(Color.BLACK);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        web.setHapticFeedbackEnabled(false);

        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        // as Capacitor's allowMixedContent: the dash cam is plain HTTP on its own Wi-Fi
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setTextZoom(100);
        ws.setSupportZoom(false);

        web.addJavascriptInterface(new Bridge(), "AmbianceCar");
        web.setWebViewClient(new PageClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (debuggable || m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Log.i(TAG, "page: " + m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
                }
                return true;
            }
        });
        frame.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        place();
        web.loadUrl(START_URL);
        watchFrames();
    }

    private void watchFrames() {
        main.removeCallbacks(keepDrawing);
        main.post(keepDrawing);
    }

    /**
     * Where the page goes. In the dashboard, the card Android Auto gives it. Full screen, the most
     * of the screen it has had: each touch brings Android Auto's button row in over the top (the
     * visible area shrinks by it) and it leaves again a few seconds later. Following that would
     * slide the whole page down and back under the driver's finger. The row's one button is see-
     * through and its corner is kept clear by the page (App.css, html[data-shell=car]).
     */
    private Rect pageArea() {
        Rect v = visible.isEmpty() ? new Rect(0, 0, width, height) : visible;
        if (!visibleKnown) return v;
        if (inDashboard()) {
            // Android Auto's button row comes and goes over the card's top too (its top moves
            // between 16 and 96): the page keeps the most it has had, so it never slides under
            // a finger. Another card (other sides) starts again.
            if (cardArea.isEmpty() || cardArea.left != v.left || cardArea.right != v.right
                    || cardArea.bottom != v.bottom) {
                cardArea.set(v);
            } else {
                cardArea.union(v);
            }
            return new Rect(cardArea);
        }
        // Android Auto's own margin is the same all round; any more at the top is its button row
        // (which may be showing already when the app opens, so the full area is never reported)
        Rect a = new Rect(v);
        int margin = height - v.bottom;
        if (margin >= 0 && margin < a.top) a.top = margin;
        fullArea.union(a);
        return fullArea;
    }

    /**
     * What is drawn on: the whole screen, right into its rounded corners, as Android Auto's own apps do; with a margin
     * round it the page would stand there as a box in a black frame. In the dashboard, the card.
     */
    private Rect drawnArea() {
        return inDashboard() ? pageArea() : new Rect(0, 0, width, height);
    }

    /** How much of each edge the page has to keep clear, in its own px (web/src/services/carShell.js). */
    private volatile String edges;

    private void tellEdges(Rect drawn) {
        Rect clear = pageArea();
        float px = densityDpi / 160f;
        String now = String.format(Locale.ROOT, "{\"top\":%.1f,\"right\":%.1f,\"bottom\":%.1f,\"left\":%.1f}",
                (clear.top - drawn.top) / px, (drawn.right - clear.right) / px, (drawn.bottom - clear.bottom) / px, (clear.left - drawn.left) / px);
        if (now.equals(edges)) return;
        edges = now;
        emit("edges", now);
    }

    /** Fit the page to the screen, and tell it which edges are Android Auto's. */
    private void place() {
        if (web == null || width <= 0) return;
        Rect v = drawnArea();
        tellEdges(v);
        if (afterglow != null) afterglow.place(v, visibleIn(v));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) web.getLayoutParams();
        if (lp == null) return;
        if (lp.leftMargin == v.left && lp.topMargin == v.top
                && lp.width == v.width() && lp.height == v.height()) return;
        lp.width = v.width();
        lp.height = v.height();
        lp.leftMargin = v.left;
        lp.topMargin = v.top;
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        web.setLayoutParams(lp);
    }

    // ---- Afterglow ---------------------------------------------------------

    boolean afterglowShowing() {
        return afterglow != null;
    }

    /** Afterglow's controls are up (someone touched it lately); idle, the car's buttons go too. */
    boolean afterglowAwake() {
        return afterglow != null && afterglow.awake();
    }

    boolean afterglowCapsule() {
        return afterglow == null || afterglow.capsule();
    }

    /** What of [area] Android Auto leaves clear, in the area's own coordinates. */
    private Rect visibleIn(Rect area) {
        Rect v = new Rect(visible.isEmpty() ? new Rect(0, 0, width, height) : visible);
        if (!v.intersect(area)) return new Rect(0, 0, area.width(), area.height());
        v.offset(-area.left, -area.top);
        return v;
    }

    /** Show Afterglow: over the page, in the part of the screen the page has. */
    void showAfterglow() {
        if (afterglow != null || frame == null || web == null || width <= 0) return;
        cancelDrag();
        Rect area = drawnArea();
        String theme = savedTheme();
        AfterglowEmbed a = new AfterglowEmbed(car, frame, this::changed);
        a.open(area, visibleIn(area), carDpi, theme, trip != null ? trip.toBundle() : null);
        afterglow = a;
        web.setVisibility(View.INVISIBLE);
        if (!shown) a.pause();
        askForSpeed(theme);
        emit("afterglow", "{\"shown\":true}");
        changed();
    }

    /** Back to the page; {@code why} goes in the log. */
    void closeAfterglow(String why) {
        if (afterglow == null) return;
        Log.i(TAG, "Afterglow closed: " + why);
        afterglow.close();
        afterglow = null;
        if (web != null) web.setVisibility(View.VISIBLE);
        emit("afterglow", "{\"shown\":false}");
        changed();
    }

    /** The car's theme button: the next theme, saved as the Saved screen saves it. */
    void nextTheme() {
        String now = savedTheme();
        String next = THEMES.get((THEMES.indexOf(now) + 1) % THEMES.size());
        setTheme(next, true);
        if (afterglow != null) afterglow.wake();
        try {
            CarToast.makeText(car, THEME_NAMES.get(THEMES.indexOf(next)), CarToast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // no toast on this car
        }
    }

    /** The car's design button: the next of {@link AfterglowDesigns}, on the phone too. An Afterglow showing follows. */
    void nextDesign() {
        String name = AfterglowDesigns.next(car);
        if (afterglow != null) afterglow.wake();
        try {
            CarToast.makeText(car, name, CarToast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // no toast on this car
        }
    }

    /** Chosen here or on the phone, the page's Saved screen shows it. */
    private final SharedPreferences.OnSharedPreferenceChangeListener onSaved = this::savedElsewhere;

    private void savedElsewhere(SharedPreferences prefs, String key) {
        if (key == null) return;
        if (AfterglowDesigns.KEY.equals(key)) tellDesign();
        if (THEME_KEY.equals(key) && !PageStore.isFromCar(car, key)) { // chosen on the phone: an Afterglow showing here follows
            emit("afterglowTheme", "{\"theme\":" + JSONObject.quote(savedTheme()) + "}");
            setTheme(savedTheme(), false);
        }
        if (!PageStore.isFromCar(car, key)) emit("saved", "{\"key\":" + JSONObject.quote(key) + "}");
    }

    private void tellDesign() {
        emit("afterglowDesign", "{\"design\":" + JSONObject.quote(AfterglowDesigns.chosen(car)) + "}");
    }

    /** The word capsule on Afterglow's sung word, on or off (remembered). */
    void toggleCapsule() {
        if (afterglow != null) afterglow.toggleCapsule();
    }

    /** One of the car's buttons was touched: Afterglow's controls stay up. */
    void wakeAfterglow() {
        if (afterglow != null) afterglow.wake();
    }

    private void setTheme(String id, boolean fromCar) {
        if (!THEMES.contains(id)) return;
        if (fromCar) {
            JSONObject o = new JSONObject();
            try {
                o.put("state", new JSONObject().put("theme", id));
                o.put("version", 1);
            } catch (JSONException ignored) {
                // cannot happen for strings
            }
            saved().edit().putString(THEME_KEY, o.toString()).apply();
            emit("afterglowTheme", "{\"theme\":" + JSONObject.quote(id) + "}");
        }
        if (afterglow != null) afterglow.theme(id);
        askForSpeed(id);
        changed();
    }

    /** The theme the Saved screen chose (the page saves it as zustand's persist does). */
    String savedTheme() {
        String raw = saved().getString(THEME_KEY, null);
        if (raw == null) return THEMES.get(0);
        try {
            String id = new JSONObject(raw).getJSONObject("state").optString("theme", THEMES.get(0));
            return THEMES.contains(id) ? id : THEMES.get(0);
        } catch (JSONException e) {
            return THEMES.get(0);
        }
    }

    private SharedPreferences saved() {
        return PageStore.of(car);
    }

    /**
     * A theme that shows the speed, and Ambiance may not read it yet: the phone asks once a drive
     * (the driver chose a speed theme, so the question is theirs to answer). Given on the phone
     * some other way (Ambiance asks for everything the first time it opens), the next theme or
     * Afterglow picks it up.
     */
    private void askForSpeed(String theme) {
        if ("music".equals(theme) || trip == null) return;
        trip.listen();
        if (trip.allowed() && !trip.wantsLocation()) return;
        if (askedForSpeed) return;
        askedForSpeed = true;
        try {
            // on the phone: Android 15 will not open the car library's question on the car's screen
            SpeedPermissionActivity.ask(car.getApplicationContext(), () -> {
                if (trip != null) trip.listen();
            });
            CarToast.makeText(car, "Allow Location for Ambiance on your phone to show the speed", CarToast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not ask for the car's speed", e);
        }
    }

    private boolean askedForSpeed;

    private void changed() {
        Listener l = listener;
        if (l != null) main.post(l::onAfterglowChanged);
    }

    /** Tell the page: window.__ambianceCar.emit(type, data). Main thread or any. */
    private void emit(String type, String json) {
        main.post(() -> {
            if (web == null) return;
            web.evaluateJavascript("window.__ambianceCar&&window.__ambianceCar.emit("
                    + JSONObject.quote(type) + "," + json + ")", null);
        });
    }

    private final class PageClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (!ORIGIN_HOST.equals(url.getHost())) return null; // the relay, the dash cam: the network
            return serve(url.getPath());
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            // the car screen shows the app and nothing else
            return !ORIGIN_HOST.equals(request.getUrl().getHost());
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            Log.w(TAG, "the page's renderer went away; loading it again");
            if (view == web && frame != null) {
                frame.removeView(web);
                web.destroy();
                web = null;
                addWebView(frame.getContext());
            }
            return true;
        }
    }

    /** The built page, from assets/public, as Capacitor serves it on the phone. */
    private WebResourceResponse serve(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
        if (path.contains("..")) return notFound();
        try {
            InputStream in = car.getAssets().open("public" + path);
            return ok(path, in);
        } catch (IOException e) {
            // a route, not a file: the app's one page
            if (!path.substring(path.lastIndexOf('/') + 1).contains(".")) {
                try {
                    return ok("/index.html", car.getAssets().open("public/index.html"));
                } catch (IOException ignored) {
                    // fall through
                }
            }
            return notFound();
        }
    }

    private static WebResourceResponse ok(String path, InputStream in) {
        String mime = mime(path);
        boolean text = mime.startsWith("text/") || mime.endsWith("json") || mime.endsWith("javascript")
                || mime.endsWith("svg+xml");
        WebResourceResponse r = new WebResourceResponse(mime, text ? "UTF-8" : null, in);
        r.setResponseHeaders(Collections.singletonMap("Cache-Control", "no-cache"));
        return r;
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String path) {
        String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "html": return "text/html";
            case "js":
            case "mjs": return "text/javascript";
            case "css": return "text/css";
            case "json": return "application/json";
            case "webmanifest": return "application/manifest+json";
            case "svg": return "image/svg+xml";
            case "png": return "image/png";
            case "jpg":
            case "jpeg": return "image/jpeg";
            case "webp": return "image/webp";
            case "gif": return "image/gif";
            case "ico": return "image/x-icon";
            case "woff2": return "font/woff2";
            case "woff": return "font/woff";
            case "ttf": return "font/ttf";
            case "mp3": return "audio/mpeg";
            case "mp4": return "video/mp4";
            case "wasm": return "application/wasm";
            default: return "application/octet-stream";
        }
    }

    // ---- touch -------------------------------------------------------------

    @Override
    public void onClick(float x, float y) {
        if (debuggable) Log.i(TAG, "tap from the car at " + x + ", " + y + (inDashboard() ? " (dashboard)" : "")
                + (touchable() ? "" : ", left to Android Auto"));
        main.post(() -> {
            if (!touchable() || presentation == null) return;
            if (afterglow != null) {
                if (onCarButtons(x, y)) return;
                Rect a = drawnArea();
                afterglow.tap(x - a.left, y - a.top);
                return;
            }
            cancelDrag();
            long down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, x, y);
            main.postDelayed(() -> touch(down, MotionEvent.ACTION_UP, x, y), TAP_HOLD_MS);
        });
    }

    /**
     * On Android Auto's own buttons for Afterglow (Back, Theme, Design, the word capsule), at the top right
     * above the stable area. Their taps reach the surface too; given to Afterglow they put its
     * panels to sleep, the buttons go with them, and the car drops the button's own click (seen on
     * the DHU, 2026-12-26).
     */
    private boolean onCarButtons(float x, float y) {
        if (!afterglowAwake()) return false; // out of sight: a touch there wakes them, as anywhere
        int top = Math.max(visibleKnown ? visible.top : 0, stable.isEmpty() ? 0 : stable.top);
        float strip = 340f * carDpi / 160f;
        return y < top && x > visible.right - strip;
    }

    @Override
    public void onScroll(float distanceX, float distanceY) {
        main.post(() -> {
            if (!touchable() || presentation == null) return;
            if (afterglow != null) {
                afterglow.scroll(distanceX, distanceY);
                return;
            }
            if (dragDown < 0) {
                Rect v = pageArea();
                dragX = v.exactCenterX();
                dragY = v.exactCenterY();
                dragDown = SystemClock.uptimeMillis();
                if (debuggable) Log.i(TAG, "drag from the car: " + distanceX + ", " + distanceY);
                touch(dragDown, MotionEvent.ACTION_DOWN, dragX, dragY);
                if (Math.abs(distanceX) + Math.abs(distanceY) > FIRST_STEP_MAX_PX) {
                    main.removeCallbacks(endDrag);
                    main.postDelayed(endDrag, DRAG_END_MS);
                    return;
                }
            }
            // the distances are the way the content moves back: the finger went the other way
            dragX -= distanceX;
            dragY -= distanceY;
            touch(dragDown, MotionEvent.ACTION_MOVE, dragX, dragY);
            main.removeCallbacks(endDrag);
            main.postDelayed(endDrag, DRAG_END_MS);
        });
    }

    @Override
    public void onFling(float velocityX, float velocityY) {
        // the moves so far carry the speed; lifting now lets the page fling on with it
        main.post(() -> {
            if (afterglow != null) {
                if (touchable()) afterglow.fling(velocityX, velocityY);
                return;
            }
            finishDrag();
        });
    }

    private void finishDrag() {
        main.removeCallbacks(endDrag);
        if (dragDown < 0) return;
        touch(dragDown, MotionEvent.ACTION_UP, dragX, dragY);
        dragDown = -1L;
    }

    private void cancelDrag() {
        main.removeCallbacks(endDrag);
        if (dragDown < 0) return;
        touch(dragDown, MotionEvent.ACTION_CANCEL, dragX, dragY);
        dragDown = -1L;
    }

    /** One touch event at surface coordinates (the window covers the whole display). */
    private void touch(long downTime, int action, float x, float y) {
        if (presentation == null || presentation.getWindow() == null) return;
        View root = presentation.getWindow().getDecorView();
        MotionEvent ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
        ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        root.dispatchTouchEvent(ev);
        ev.recycle();
    }

    // ---- what the page can ask for ----------------------------------------

    private void voice(JSONObject event) {
        emit("voice", event.toString());
    }

    /** The car's microphone button, in Android Auto's own row: the page listens, as for its own button. */
    void talk() {
        emit("talk", "{}");
    }

    private static String lightsJson(LightsLink.Now now) {
        JSONObject o = new JSONObject();
        try {
            o.put("state", now.state.name());
            if (now.detail != null) o.put("detail", now.detail);
            if (now.trouble != null) o.put("trouble", now.trouble);
        } catch (JSONException ignored) {
            // cannot happen for strings
        }
        return o.toString();
    }

    private void pageWants(boolean on) {
        main.post(() -> {
            pageWantsLights = on;
            if (shown || !on) LightsLink.want(car, LightsLink.Who.CAR, on);
        });
    }

    /**
     * {@code window.AmbianceCar}. Called on the WebView's own thread: anything that touches the
     * link or the car goes to the main thread, in order.
     */
    private final class Bridge {

        @JavascriptInterface
        public String prefsGet(String key) {
            return saved().getString(key, null);
        }

        @JavascriptInterface
        public void prefsSet(String key, String value) {
            PageStore.saveFromCar(car, key, value);
        }

        @JavascriptInterface
        public void prefsRemove(String key) {
            PageStore.saveFromCar(car, key, null);
        }

        @JavascriptInterface
        public String lightsState() {
            return lightsJson(LightsLink.state());
        }

        /** The light of the hour, while the cabin has that and not what was chosen ("Follow the time of day"); it comes as "hour" too. */
        @JavascriptInterface
        public String hour() {
            return Cabin.hour();
        }

        /** The edges the page keeps clear, as it starts; later changes come as "edges". */
        @JavascriptInterface
        public String edges() {
            return edges;
        }

        /** The mood of the whole cabin that is on, by its id, or null; a change comes as "cabinMood" {id}. */
        @JavascriptInterface
        public String cabinMoodNow() {
            return CabinMoods.id();
        }

        /** Light, Afterglow and sound together. */
        @JavascriptInterface
        public void cabinMood(String id) {
            CabinMoods.choose(id);
        }

        /** Away with it, and all is as it was before. */
        @JavascriptInterface
        public void cabinMoodOver() {
            CabinMoods.undo();
        }

        /** How bright the two parts really are: after dark, less than the page has chosen. Null while nobody knows. */
        @JavascriptInterface
        public String lit() {
            Levels l = Cabin.lit();
            return l == null ? null : "{\"1\":" + l.getFront() + ",\"2\":" + l.getFeet() + "}";
        }

        @JavascriptInterface
        public void lightsConnect() {
            pageWants(true);
        }

        @JavascriptInterface
        public void lightsDisconnect() {
            pageWants(false);
        }

        @JavascriptInterface
        public void lightsWrite(String hex) {
            try {
                LightsLink.send(car, LightsLink.Who.CAR, CarCatalog.bytes(hex));
            } catch (RuntimeException e) {
                Log.w(TAG, "not a command: " + hex);
            }
        }

        /** True once a drive, to the first screen that asks: fade the cabin up. */
        @JavascriptInterface
        public boolean lightsWelcome() {
            return LightsLink.claimWelcome();
        }

        // Test my lights: someone looked at the cabin
        @JavascriptInterface
        public void lightsAnotherWay() {
            LightsLink.anotherWay();
        }

        @JavascriptInterface
        public void lightsRememberWay() {
            LightsLink.rememberWay();
        }

        @JavascriptInterface
        public String lightsReport() {
            return LightsLink.report();
        }

        @JavascriptInterface
        public String musicSyncState() {
            JSONObject o = new JSONObject();
            try {
                o.put("access", MusicSyncBridge.hasAccess(car));
                o.put("linked", AfterglowLights.linked());
                o.put("trouble", AfterglowConductor.quiet() ? "quiet" : AfterglowLights.trouble());
                o.put("on", MusicSyncBridge.isOn(car));
                o.put("known", MusicSyncBridge.known(car));
            } catch (JSONException ignored) {
                // cannot happen for booleans
            }
            return o.toString();
        }

        @JavascriptInterface
        public void musicSyncRemember(boolean on) {
            main.post(() -> MusicSyncBridge.remember(car, on, MusicSyncBridge.BY_CAR));
        }

        /** The page has stopped sending already (musicSync.js): the music leads the lights. */
        @JavascriptInterface
        public void musicSyncStart() {
            main.post(() -> MusicSyncBridge.start(car, MusicSyncBridge.BY_CAR));
        }

        @JavascriptInterface
        public void musicSyncStop() {
            main.post(() -> MusicSyncBridge.stop(car, MusicSyncBridge.BY_CAR));
        }

        /** What Ambiance has noticed (smart/Habits). Offers are for the phone; the car screen asks nothing. */
        @JavascriptInterface
        public String smartState() {
            return Habits.state(car).toString();
        }

        /** The car sound's switch (sound/SoundCard), as last heard. It is asked again now: news comes as an 'autoEq' event. */
        @JavascriptInterface
        public String autoEqState() {
            SoundCard.look(car, null);
            return SoundCard.getNow().json().toString();
        }

        /** Answered by an 'autoEqTurned' event {id, now}; now is null when AutoEQ does not answer. */
        @JavascriptInterface
        public void autoEqTurn(boolean on, int id) {
            SoundCard.turn(car, on, now -> emit("autoEqTurned",
                    "{\"id\":" + id + ",\"now\":" + (now == null ? "null" : now.json().toString()) + "}"));
        }

        // ---- voice (web/src/services/voice.js) ----

        /** Which languages the phone can hear offline: answered by a 'voice' event {type: can}. */
        @JavascriptInterface
        public void voiceState() {
            main.post(() -> Voice.tellLanguages(car, CarWebHost.this::voice));
        }

        /** True once after someone opened Ambiance here, not when Android Auto put it back by itself, and never during a call. */
        @JavascriptInterface
        public boolean voiceOpened() {
            long at = openedAt;
            openedAt = 0;
            AudioManager sound = car.getSystemService(AudioManager.class);
            boolean talking = sound != null && sound.getMode() != AudioManager.MODE_NORMAL;
            return at != 0 && !talking && SystemClock.elapsedRealtime() - at < OPENED_MS;
        }

        /** Listen for one wish with the car's microphone. */
        @JavascriptInterface
        public void voiceListen(String lang) {
            main.post(() -> Voice.listen(car, Ears.CAR, new CarMic(car), lang, CarWebHost.this::voice));
        }

        /** The same recording in the other language. */
        @JavascriptInterface
        public void voiceAgain(String lang) {
            main.post(() -> Voice.again(car, Ears.CAR, lang, CarWebHost.this::voice));
        }

        @JavascriptInterface
        public void voiceStop() {
            main.post(() -> Ears.stop(Ears.CAR));
        }

        /** Someone is speaking to the page, or what they said is still being read: the cabin shows it. */
        @JavascriptInterface
        public void listening(boolean on) {
            Signs.listening(car, Ears.CAR, on);
        }

        /** Someone has reached for the lights on the page. */
        @JavascriptInterface
        public void handsOn() {
            LightsLink.handsOn();
        }

        /** One short line on the car screen while Afterglow covers the page. */
        @JavascriptInterface
        public void say(String text) {
            main.post(() -> {
                if (afterglow == null) return; // the page says it itself
                try {
                    CarToast.makeText(car, text, CarToast.LENGTH_SHORT).show();
                } catch (RuntimeException ignored) {
                    // no toast on this car
                }
            });
        }

        /** Show Afterglow: over the page, on this screen (see {@link #showAfterglow}), lights unchanged. */
        @JavascriptInterface
        public void musicSyncOpen() {
            main.post(CarWebHost.this::showAfterglow);
        }

        /** The Saved screen chose a theme (and saved it): an Afterglow showing takes it at once. */
        @JavascriptInterface
        public void afterglowTheme(String id) {
            main.post(() -> setTheme(id, false));
        }
    }
}
