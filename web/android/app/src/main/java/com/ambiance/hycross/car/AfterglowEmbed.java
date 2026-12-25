package com.ambiance.hycross.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Afterglow on Ambiance's own car screen: what Show Afterglow opens.
 *
 * Android Auto shows one app at a time, and no app can put another's screen up. So Afterglow is
 * not opened as an app of its own: a surface goes over the page (the size of the part of the
 * car screen Ambiance has, all of it or its half beside Android Auto's cards), and Phone Server,
 * which knows the song, its lyrics and its colours and drives the lights, paints Afterglow into
 * it (its AfterglowEmbedService). The car's touches on it, the theme and the trip are passed on.
 *
 * The message codes mirror Phone Server's AfterglowEmbedService.
 */
final class AfterglowEmbed implements SurfaceHolder.Callback, ServiceConnection {

    private static final String TAG = "AmbianceAfterglow";
    static final String PKG = "com.phoneserver.ctl";
    private static final String ACTION = "com.phoneserver.ctl.AFTERGLOW_EMBED";

    private static final int MSG_ATTACH = 1;
    private static final int MSG_GONE = 2;
    private static final int MSG_AREA = 3;
    private static final int MSG_TAP = 4;
    private static final int MSG_SCROLL = 5;
    private static final int MSG_FLING = 6;
    private static final int MSG_CAPSULE = 7;
    private static final int MSG_THEME = 8;
    private static final int MSG_TRIP = 9;
    private static final int MSG_PAUSE = 10;
    private static final int MSG_RESUME = 11;
    private static final int MSG_CLOSE = 12;
    private static final int MSG_WAKE = 13;
    private static final int MSG_STATE = 100;

    interface Listener {
        /** Afterglow's controls came or went ({@code awake}), or the word capsule changed. */
        void onAfterglowState(boolean awake, boolean capsule);

        /** Phone Server has gone and is not coming back: show the page again. */
        void onAfterglowLost();
    }

    private final Context ctx;
    private final FrameLayout frame;
    private final Listener listener;
    private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), this::onReply));

    private SurfaceView view;
    private Surface surface;
    private Messenger service;
    private boolean bound;
    private int w;
    private int h;
    private int dpi = 160;
    private Rect visible = new Rect();
    private String theme;
    private Bundle trip;
    private boolean paused;

    /** Afterglow opens settled (no controls), so the car's buttons start out of sight too. */
    boolean awake = false;
    boolean capsule = true;

    AfterglowEmbed(@NonNull Context ctx, @NonNull FrameLayout frame, @NonNull Listener listener) {
        this.ctx = ctx;
        this.frame = frame;
        this.listener = listener;
    }

    private static Intent intent() {
        return new Intent(ACTION).setPackage(PKG);
    }

    /** Phone Server is installed, and new enough to paint Afterglow here. */
    static boolean available(@NonNull Context ctx) {
        try {
            List<ResolveInfo> r = ctx.getPackageManager().queryIntentServices(intent(), 0);
            return r != null && !r.isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Lay the surface over [area] of the screen and ask Phone Server to paint into it.
     * [visibleInArea] is the part Android Auto leaves clear, in the surface's own coordinates.
     */
    boolean open(@NonNull Rect area, @NonNull Rect visibleInArea, int dpi, @NonNull String theme, @Nullable Bundle trip) {
        this.dpi = dpi;
        this.theme = theme;
        this.trip = trip;
        this.visible = new Rect(visibleInArea);
        try {
            bound = ctx.bindService(intent(), this, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not reach Phone Server", e);
            bound = false;
        }
        if (!bound) return false;
        view = new SurfaceView(frame.getContext());
        // over the page (hidden under it anyway while Afterglow shows), below nothing else of ours
        view.setZOrderMediaOverlay(true);
        view.getHolder().setFormat(PixelFormat.RGBA_8888);
        view.getHolder().addCallback(this);
        frame.addView(view, params(area));
        Log.i(TAG, "Afterglow over " + area + " at " + dpi + " dpi, theme " + theme);
        return true;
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
            view.setLayoutParams(params(area)); // surfaceChanged sends the new size
        }
        if (!visibleInArea.equals(visible)) {
            visible = new Rect(visibleInArea);
            Bundle d = new Bundle();
            d.putIntArray("visible", rect(visible));
            send(MSG_AREA, d);
        }
    }

    void tap(float x, float y) {
        send(MSG_TAP, xy(x, y));
    }

    void scroll(float dx, float dy) {
        send(MSG_SCROLL, xy(dx, dy));
    }

    void fling(float vx, float vy) {
        send(MSG_FLING, xy(vx, vy));
    }

    void toggleCapsule() {
        send(MSG_CAPSULE, null);
    }

    /** A touch on one of the car's buttons: keep the controls up. */
    void wake() {
        send(MSG_WAKE, null);
    }

    void theme(@NonNull String id) {
        theme = id;
        Bundle d = new Bundle();
        d.putString("theme", id);
        send(MSG_THEME, d);
    }

    void trip(@Nullable Bundle t) {
        trip = t;
        if (t != null) send(MSG_TRIP, new Bundle(t));
    }

    void pause() {
        paused = true;
        send(MSG_PAUSE, null);
    }

    void resume() {
        if (!paused) return;
        paused = false;
        send(MSG_RESUME, null);
    }

    void close() {
        send(MSG_CLOSE, null);
        if (bound) {
            try {
                ctx.unbindService(this);
            } catch (RuntimeException ignored) {
                // already gone
            }
            bound = false;
        }
        service = null;
        if (view != null) {
            view.getHolder().removeCallback(this);
            frame.removeView(view);
            view = null;
        }
        surface = null;
    }

    // ---- the surface ----------------------------------------------------------

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        surface = holder.getSurface();
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        surface = holder.getSurface();
        w = width;
        h = height;
        attach();
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        if (surface != null) send(MSG_GONE, null);
        surface = null;
    }

    private void attach() {
        if (service == null || surface == null || !surface.isValid() || w <= 0 || h <= 0) return;
        Bundle d = new Bundle();
        d.putParcelable("surface", surface);
        d.putInt("w", w);
        d.putInt("h", h);
        d.putInt("dpi", dpi);
        d.putIntArray("visible", rect(visible.isEmpty() ? new Rect(0, 0, w, h) : visible));
        d.putString("theme", theme);
        d.putBoolean("settle", true);
        if (trip != null) d.putAll(trip);
        send(MSG_ATTACH, d);
        if (paused) send(MSG_PAUSE, null);
    }

    // ---- Phone Server ---------------------------------------------------------

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        service = new Messenger(binder);
        attach();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        // Phone Server stopped (an update, say); the binding brings it back and paints again
        service = null;
    }

    @Override
    public void onBindingDied(ComponentName name) {
        service = null;
        listener.onAfterglowLost();
    }

    @Override
    public void onNullBinding(ComponentName name) {
        listener.onAfterglowLost();
    }

    private boolean onReply(Message m) {
        if (m.what != MSG_STATE || !fromPhoneServer(m.sendingUid)) return true;
        awake = m.arg1 == 1;
        capsule = m.arg2 == 1;
        listener.onAfterglowState(awake, capsule);
        return true;
    }

    private boolean fromPhoneServer(int uid) {
        try {
            String[] pkgs = ctx.getPackageManager().getPackagesForUid(uid);
            if (pkgs == null) return false;
            for (String p : pkgs) if (PKG.equals(p)) return true;
        } catch (RuntimeException ignored) {
            // not known
        }
        return false;
    }

    private void send(int what, @Nullable Bundle data) {
        Messenger to = service;
        if (to == null) return;
        Message m = Message.obtain(null, what);
        if (data != null) m.setData(data);
        m.replyTo = replies;
        try {
            to.send(m);
        } catch (RemoteException e) {
            service = null;
        }
    }

    private static Bundle xy(float x, float y) {
        Bundle d = new Bundle();
        d.putFloat("x", x);
        d.putFloat("y", y);
        return d;
    }

    private static int[] rect(Rect r) {
        return new int[] {r.left, r.top, r.right, r.bottom};
    }
}
