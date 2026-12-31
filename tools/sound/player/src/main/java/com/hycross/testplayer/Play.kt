package com.hycross.testplayer

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.audiofx.AudioEffect
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Opens [Play] with what it was started with, and goes. */
class Start : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        startForegroundService(Intent(this, Play::class.java).putExtras(intent))
        finish()
    }
}

/**
 * A music player for tests: plays a file of its own (32 bit float, stereo, 48 kHz, no header) as a song of
 * any name, and announces its stream as real players do. tools/sound/measure.py makes the files.
 *
 *     am start -n com.hycross.testplayer/.Start --es file tones.f32 --es title Kesariya --es artist "Arijit Singh"
 *
 * Extras: loop (true), quiet (true: does not announce its stream), stop. Its stream's number goes to files/session.
 */
class Play : Service() {
    private var session: MediaSession? = null
    private var track: AudioTrack? = null
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build()
    private var writer: Thread? = null
    @Volatile private var next: Sound? = null
    @Volatile private var running = true
    private val main = Handler(Looper.getMainLooper())
    private val end = Runnable { stopSelf() }
    private var gone: BroadcastReceiver? = null

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("p", "Test player", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "p").setSmallIcon(android.R.drawable.ic_media_play).build())
        if (i == null || i.hasExtra("stop")) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Never left playing on someone's phone: it ends by itself, and as soon as the cable or the car goes
        main.removeCallbacks(end)
        main.postDelayed(end, 240_000)
        if (gone == null) {
            gone = object : BroadcastReceiver() {
                override fun onReceive(c: Context, x: Intent) = stopSelf()
            }.also {
                registerReceiver(it, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY).apply { addAction(Intent.ACTION_POWER_DISCONNECTED) })
            }
        }
        val s = session ?: MediaSession(this, "test").also { session = it }
        s.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, i.getStringExtra("title") ?: "Test tones")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, i.getStringExtra("artist") ?: "Nobody")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, i.getStringExtra("album").orEmpty()).build(),
        )
        s.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        s.isActive = true
        i.getStringExtra("file")?.let { play(File(filesDir, it), i.getBooleanExtra("loop", true), i.getBooleanExtra("quiet", false)) }
        return START_NOT_STICKY
    }

    private class Sound(val samples: FloatArray, val loop: Boolean)

    private fun play(file: File, loop: Boolean, quiet: Boolean) {
        val bytes = file.readBytes()
        next = Sound(FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }, loop)
        // One stream for all files, so that the effect stays on it, as with a real player
        val t = track ?: AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(RATE * 2 * 4 / 5).build().also {
                track = it
                it.play()
                writer = Thread { write(it) }.apply { start() }
                File(filesDir, "session").writeText("${it.audioSessionId}")
                Log.i("TESTPLAYER", "session ${it.audioSessionId}")
            }
        // As real players do: Android Auto takes the sound over only for the one that has asked for it
        getSystemService(AudioManager::class.java).requestAudioFocus(focus)
        if (!quiet) announce(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, t)
    }

    /** The only one that writes: two at once crash the track. Between two files it goes on with silence, as a player does between songs. */
    private fun write(t: AudioTrack) {
        val silence = FloatArray(PART)
        while (running) {
            val s = next
            next = null
            if (s == null) {
                if (t.write(silence, 0, PART, AudioTrack.WRITE_BLOCKING) < 0) return
                continue
            }
            do {
                var at = 0
                while (at < s.samples.size && running && next == null) {
                    val n = t.write(s.samples, at, minOf(PART, s.samples.size - at), AudioTrack.WRITE_BLOCKING)
                    if (n < 0) return
                    at += n
                }
            } while (s.loop && running && next == null)
        }
    }

    private fun announce(what: String, t: AudioTrack) = sendBroadcast(
        Intent(what).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, t.audioSessionId).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
    )

    override fun onDestroy() {
        running = false
        main.removeCallbacks(end)
        gone?.let { unregisterReceiver(it) }
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
        track?.let {
            announce(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, it)
            writer?.join(1_000)
            it.release()
        }
        session?.release()
        super.onDestroy()
    }

    private companion object {
        const val RATE = 48_000
        const val PART = 4_800 // 50 ms
    }
}
