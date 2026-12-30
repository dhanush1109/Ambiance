package com.ambiance.voicekey;

import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A music app as far as Android Auto and Google can tell. Its songs are looks for the lights.
 *
 * It plays nothing and never asks for the sound, so the song that is on goes on. It says it plays for a
 * moment after a wish, because Google waits to see that, and then that it has stopped.
 */
public class LightsPlayer extends MediaBrowserService {
    private static final String ROOT = "looks";
    private static final String[] LOOKS = {"Blue", "Red", "Green", "Purple", "Pink", "Orange", "White", "Sunset", "Sea",
            "Romantic", "Party", "Brighter", "Dimmer", "Lights on", "Lights off"};
    private static final long SHOWN_MS = 2_500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable over = () -> state(PlaybackState.STATE_STOPPED);
    private MediaSession session;

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "Car Lights");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlayFromSearch(String query, Bundle extras) {
                wish(query, "asked by voice");
            }

            @Override
            public void onPrepareFromSearch(String query, Bundle extras) {
                Log.i(Wish.TAG, "getting ready: \"" + query + "\"");
            }

            @Override
            public void onPlayFromMediaId(String id, Bundle extras) {
                wish(id, "picked");
            }

            @Override
            public void onPlay() {
                Log.i(Wish.TAG, "play, and nothing named");
                state(PlaybackState.STATE_STOPPED);
            }

            @Override
            public void onStop() {
                state(PlaybackState.STATE_STOPPED);
            }

            @Override
            public void onPause() {
                state(PlaybackState.STATE_STOPPED);
            }
        });
        state(PlaybackState.STATE_STOPPED);
        session.setActive(true);
        setSessionToken(session.getSessionToken());
        Log.i(Wish.TAG, "ready");
    }

    private void wish(String what, String how) {
        String said = what == null ? "" : what.trim();
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, said.isEmpty() ? "Car Lights" : said)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Car Lights")
                .build());
        state(PlaybackState.STATE_PLAYING);
        main.removeCallbacks(over);
        main.postDelayed(over, SHOWN_MS);
        if (!said.isEmpty()) Wish.send(this, said, how);
        else Log.i(Wish.TAG, how + ", and nothing named");
    }

    private void state(int s) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_FROM_SEARCH | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                        | PlaybackState.ACTION_PREPARE_FROM_SEARCH | PlaybackState.ACTION_STOP | PlaybackState.ACTION_PAUSE)
                .setState(s, PlaybackState.PLAYBACK_POSITION_UNKNOWN, s == PlaybackState.STATE_PLAYING ? 1f : 0f)
                .build());
    }

    @Override
    public BrowserRoot onGetRoot(String client, int uid, Bundle hints) {
        Log.i(Wish.TAG, "opened by " + client);
        return new BrowserRoot(ROOT, null);
    }

    @Override
    public void onLoadChildren(String parent, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        for (String look : LOOKS) {
            items.add(new MediaBrowser.MediaItem(new MediaDescription.Builder()
                    .setMediaId(look.toLowerCase(Locale.ROOT)).setTitle(look).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
        }
        result.sendResult(items);
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(over);
        session.release();
        super.onDestroy();
    }
}
