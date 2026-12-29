package com.ambiance.hycross.car;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.SurfaceContainer;

import com.ambiance.hycross.afterglow.AfterglowLights;
import com.ambiance.hycross.afterglow.AfterglowPainter;

/**
 * Afterglow on the car screen: what Show Afterglow opens.
 *
 * A surface goes over the page (the size of the part of the car screen Ambiance has, all of it or
 * its half beside Android Auto's cards) and {@link AfterglowPainter} paints Afterglow into it. The
 * car's touches on it, the theme and the trip are passed on.
 */
final class AfterglowEmbed implements SurfaceHolder.Callback {

    private static final String TAG = "AmbianceAfterglow";
    /**
     * Painted at most this wide, and scaled up to a larger screen by the graphics chip. The car's
     * canvas is a software one: at 1080p a frame took 39 ms on the Galaxy A73 (18 a second).
     */
    private static final float MAX_PAINT_W = 1200f;

    private final FrameLayout frame;
    private final AfterglowPainter painter;

    private SurfaceView view;
    private SurfaceContainer container;
    private int dpi = 160;
    /** The painter's pixels to the screen's (1 on screens up to {@link #MAX_PAINT_W}). */
    private float scale = 1f;
    private Rect visible = new Rect();

    /** {@code changed}: Afterglow's controls came or went, or the word capsule changed. */
    AfterglowEmbed(@NonNull Context ctx, @NonNull FrameLayout frame, @NonNull Runnable changed) {
        this.frame = frame;
        this.painter = new AfterglowPainter(ctx, AfterglowLights.Source.CAR);
        painter.setOnAwakeChanged(changed);
        this.changed = changed;
    }

    private final Runnable changed;

    /** Its controls are up: someone touched it lately. It opens settled, with none. */
    boolean awake() {
        return painter.getAwake();
    }

    boolean capsule() {
        return painter.getCapsuleOn();
    }

    /**
     * Lay the surface over [area] of the screen and paint into it. [visibleInArea] is the part
     * Android Auto leaves clear, in the surface's own coordinates.
     */
    void open(@NonNull Rect area, @NonNull Rect visibleInArea, int dpi, @NonNull String theme, @Nullable Bundle trip) {
        this.dpi = dpi;
        this.visible = new Rect(visibleInArea);
        painter.setTheme(theme);
        painter.setTrip(AfterglowPainter.Trip.of(trip));
        view = new SurfaceView(frame.getContext());
        // over the page (hidden under it anyway while Afterglow shows), below nothing else of ours
        view.setZOrderMediaOverlay(true);
        view.getHolder().setFormat(PixelFormat.RGBA_8888);
        view.getHolder().addCallback(this);
        frame.addView(view, params(area));
        fit(area);
        painter.start();
        painter.settle(); // to be watched: straight to the lyrics and the light, no controls
        Log.i(TAG, "Afterglow over " + area + " at " + dpi + " dpi, theme " + theme);
    }

    /** Size what is painted for [area] of the screen. */
    private void fit(Rect area) {
        scale = Math.min(1f, MAX_PAINT_W / Math.max(1, area.width()));
        if (scale < 1f) {
            view.getHolder().setFixedSize(Math.round(area.width() * scale), Math.round(area.height() * scale));
        } else {
            view.getHolder().setSizeFromLayout();
        }
    }

    private Rect scaled(Rect r) {
        return new Rect(Math.round(r.left * scale), Math.round(r.top * scale), Math.round(r.right * scale), Math.round(r.bottom * scale));
    }

    private static FrameLayout.LayoutParams params(Rect area) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(area.width(), area.height());
        lp.leftMargin = area.left;
        lp.topMargin = area.top;
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    /** The page's area moved or changed size (Android Auto's layout changed). */
    void place(@NonNull Rect area, @NonNull Rect visibleInArea) {
        if (view == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp == null || lp.leftMargin != area.left || lp.topMargin != area.top
                || lp.width != area.width() || lp.height != area.height()) {
            view.setLayoutParams(params(area)); // surfaceChanged brings the new size
            fit(area);
        }
        if (!visibleInArea.equals(visible)) {
            visible = new Rect(visibleInArea);
            painter.onVisibleAreaChanged(scaled(visible));
        }
    }

    void tap(float x, float y) {
        painter.onClick(x * scale, y * scale);
    }

    void scroll(float dx, float dy) {
        painter.onScroll(dx, dy);
    }

    void fling(float vx, float vy) {
        painter.onFling(vx, vy);
    }

    void toggleCapsule() {
        painter.toggleCapsule();
        changed.run();
    }

    /** A touch on one of the car's buttons: keep the controls up. */
    void wake() {
        painter.touch();
    }

    void theme(@NonNull String id) {
        painter.setTheme(id);
    }

    void trip(@Nullable Bundle t) {
        painter.setTrip(AfterglowPainter.Trip.of(t));
    }

    void pause() {
        painter.pause();
    }

    void resume() {
        painter.resume();
    }

    void close() {
        painter.stop();
        if (view != null) {
            view.getHolder().removeCallback(this);
            frame.removeView(view);
            view = null;
        }
        container = null;
    }

    // ---- the surface ----------------------------------------------------------

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        // surfaceChanged always follows, with the size
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        Surface s = holder.getSurface();
        if (s == null || !s.isValid() || width <= 0 || height <= 0) return;
        container = new SurfaceContainer(s, width, height, Math.max(1, Math.round(dpi * scale)));
        painter.onSurfaceAvailable(container);
        painter.onVisibleAreaChanged(visible.isEmpty() ? new Rect(0, 0, width, height) : scaled(visible));
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        if (container != null) painter.onSurfaceDestroyed(container);
        container = null;
    }
}
