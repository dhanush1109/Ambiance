package com.ambiance.hycross.afterglow

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.MusicSyncBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/*
 * From PhoneBox's PhoneMediaMonitor (MIT License, Copyright (c) 2026 Ersin KOÇ;
 * assets/licenses/PhoneBox-MIT.txt), cut down to what Music Sync needs.
 */

/**
 * What the phone is playing (Spotify, YouTube Music, a browser...), from Android's media sessions.
 *
 * Android shows sessions only to an app with notification access, which is why it needs
 * [MusicListener] to be allowed; no notification is read. It listens only while Music Sync is on,
 * Afterglow is on screen or the car sound is at work ([hold]). The song leaves the phone only as a
 * lyrics lookup ([LrclibClient]) and to ask what kind of music it is (sound/brain/GenreLookup).
 *
 * The session callbacks run on the main thread and some players write their state every second, so
 * what they hand over is kept (a session is never asked twice) and the cover is read and shrunk on a
 * background thread, once per song.
 */
object NowPlaying {
    private const val TAG = "AfterglowSong"
    private const val COVER_PX = 256
    /** A cover link that gives nothing by then is given up: Spotify's stalls for good while Android Auto is connected. */
    private const val LINK_MS = 5_000L
    /** A cover that could not be read is tried again (its player had no internet, mostly), so many times. */
    private const val COVER_RETRY_MS = 12_000L
    /** The first time sooner, and the song still waits for it: as a song starts, Spotify's link often works a moment later. */
    private const val COVER_SOON_MS = 1_500L
    private const val COVER_TRIES = 10

    private val main = Handler(Looper.getMainLooper())
    private val encoder = Executors.newSingleThreadExecutor()
    private val linkReader = Executors.newCachedThreadPool { r -> Thread(r, "cover-link").apply { isDaemon = true } }

    private class Held(val controller: MediaController) {
        var state: PlaybackState? = null
        var metadata: MediaMetadata? = null
        lateinit var callback: MediaController.Callback
    }

    // main thread only
    private var context: Context? = null
    private var manager: MediaSessionManager? = null
    private var sessions: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var held: List<Held> = emptyList()
    private val holders = HashMap<Any, Boolean>() // and whether they want the cover
    private var chosen: MediaController? = null
    private var track: Track? = null
    private var readAt = 0L
    private var artKey = ""
    private var artHadBitmap = false
    private var artUri: String? = null
    private var artPending = false
    private var coverTries = 0
    private var artSeq = 0
    private var coverGen = 0

    private class Cover(val id: Int, val jpeg: ByteArray)
    @Volatile private var cover: Cover? = null

    /** Music plays now. Any thread. */
    @Volatile
    var playing = false
        private set

    private val read = MutableStateFlow<Track?>(null)

    /** The song as it was last read, for whoever wants to hear of changes rather than look ([current]). Any thread. */
    val song: StateFlow<Track?> = read

    /** The song as of now, or null. Main thread. */
    fun current(): Track? = NowPlayingModel.advance(track, readAt, SystemClock.elapsedRealtime())

    /** Play or pause the player Afterglow follows. Main thread, as the two below. */
    fun playPause() = drive { if (track?.playing == true) it.pause() else it.play() }

    // a pause Ambiance made itself, while someone speaks: the player that waits, then the one about to go on
    private var paused: MediaController? = null
    private var resuming: MediaController? = null
    private const val PAUSED_LOOK_MS = 100L
    private const val PAUSED_LOOKS = 25

    /** Pause the song for a moment ([resume] goes on). False when none plays. */
    fun pause(): Boolean {
        val c = resuming ?: chosen.takeIf { track?.playing == true } ?: return false
        resuming = null
        paused = c
        tell(c) { it.pause() }
        return true
    }

    /**
     * Go on after [pause], in the same player. It may not have said yet that it paused, and "play" sent before that is
     * lost: wait for it. One that never says so was not paused, or someone has pressed play since.
     */
    fun resume() {
        val c = paused ?: return
        paused = null
        val app = context ?: return tell(c) { it.play() }
        resuming = c
        val watch = Any()
        hold(app, watch, true) // see the player until then
        fun look(left: Int) {
            val state = held.firstOrNull { it.controller.sessionToken == c.sessionToken }?.state?.state ?: 0
            val still = resuming === c // else someone speaks again
            if (still && !NowPlayingModel.isPaused(state) && left > 0) {
                main.postDelayed({ look(left - 1) }, PAUSED_LOOK_MS)
                return
            }
            if (still) {
                resuming = null
                if (NowPlayingModel.isPaused(state)) tell(c) { it.play() }
            }
            hold(app, watch, false)
        }
        look(PAUSED_LOOKS)
    }

    fun next() = drive { it.skipToNext() }
    fun previous() = drive { it.skipToPrevious() }

    private fun drive(act: (MediaController.TransportControls) -> Unit) {
        chosen?.let { tell(it, act) }
    }

    private fun tell(c: MediaController, act: (MediaController.TransportControls) -> Unit) {
        try { act(c.transportControls) } catch (e: RuntimeException) { Log.i(TAG, "the player would not: ${e.javaClass.simpleName}") }
    }

    /** The cover [id] as a JPEG at most 256 px on a side, or null once another song has come. */
    fun cover(id: Int): ByteArray? = cover?.takeIf { id != 0 && it.id == id }?.jpeg

    /**
     * An Afterglow on screen ([who]) follows the song, whether or not Music Sync is on. Main thread.
     * Without [cover] it wants only the song's name (sound/CarSound): no cover is read for its sake.
     */
    fun hold(app: Context, who: Any, on: Boolean, cover: Boolean = true) {
        if (on) holders[who] = cover else holders -= who
        sync(app)
    }

    /** Starts or stops to match who needs the song and whether Android lets Ambiance see it. Safe to call often. */
    fun sync(app: Context) = onMain {
        val ctx = app.applicationContext
        if (MusicListener.connected && (holders.isNotEmpty() || MusicSyncBridge.isOn(ctx))) start(ctx) else stop()
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == main.looper) block() else main.post(block)
    }

    private fun start(app: Context) {
        if (sessions != null) return refresh() // whoever came may want the cover, which nobody did so far
        try {
            val component = ComponentName(app, MusicListener::class.java)
            val m = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val listener = MediaSessionManager.OnActiveSessionsChangedListener { adopt(it.orEmpty()) }
            m.addOnActiveSessionsChangedListener(listener, component, main)
            context = app
            manager = m
            sessions = listener
            adopt(m.getActiveSessions(component))
        } catch (e: Exception) {
            Log.w(TAG, "the phone's music is out of reach: ${e.javaClass.simpleName}")
            stop() // the access was taken back
        }
    }

    private fun stop() {
        val app = context ?: return
        try { sessions?.let { manager?.removeOnActiveSessionsChangedListener(it) } } catch (_: Exception) {}
        sessions = null
        manager = null
        context = null
        release()
        chosen = null
        track = null
        read.value = null
        playing = false
        coverGen++ // a cover still being read is dropped
        artKey = ""
        artHadBitmap = false
        artUri = null
        artPending = false
        cover = null
        AfterglowConductor.update(app)
    }

    private fun release() {
        for (h in held) try { h.controller.unregisterCallback(h.callback) } catch (_: Exception) {}
        held = emptyList()
    }

    private fun adopt(controllers: List<MediaController>) {
        release()
        held = controllers.map { c ->
            val h = Held(c)
            h.callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) { h.state = state; refresh() }
                override fun onMetadataChanged(metadata: MediaMetadata?) { h.metadata = metadata; refresh() }
                override fun onSessionDestroyed() { h.state = null; h.metadata = null; refresh() }
            }
            try { c.registerCallback(h.callback, main) } catch (_: Exception) {}
            // read once it is listened to, so that no change falls in between
            try { h.state = c.playbackState; h.metadata = c.metadata } catch (_: Exception) {}
            h
        }
        refresh()
    }

    private fun titleOf(md: MediaMetadata?): String = NowPlayingModel.cut(
        md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    )

    private fun refresh() {
        val app = context ?: return
        val at = NowPlayingModel.pick(app.packageName, held.map { h ->
            val state = h.state?.state ?: 0
            SessionFacts(h.controller.packageName, NowPlayingModel.isPlaying(state), NowPlayingModel.isPaused(state), titleOf(h.metadata).isNotEmpty())
        })
        chosen = if (at < 0) null else held[at].controller
        val next = if (at < 0) null else try { build(held[at]) } catch (_: Exception) { null }
        val now = SystemClock.elapsedRealtime()
        if (!NowPlayingModel.isNews(track, readAt, next, now)) return
        track = next
        readAt = now
        playing = next?.playing == true
        read.value = next
        AfterglowConductor.update(app)
    }

    private fun build(h: Held): Track {
        val md = h.metadata
        val st = h.state
        val title = titleOf(md)
        val artist = NowPlayingModel.cut(
            md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        )
        val album = NowPlayingModel.cut(md?.getString(MediaMetadata.METADATA_KEY_ALBUM))
        val playing = NowPlayingModel.isPlaying(st?.state ?: 0)
        val dur = NowPlayingModel.duration(md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0)
        val speed = st?.playbackSpeed ?: 1f
        val pos = NowPlayingModel.position(st?.position ?: -1, st?.lastPositionUpdateTime ?: 0, SystemClock.elapsedRealtime(), speed, playing, dur)
        val pkg = h.controller.packageName
        val art = coverFor(pkg, title, artist, album, md) // sets artPending
        return Track(pkg, title, artist, album, playing, pos, dur, NowPlayingModel.rate(speed), art, artPending)
    }

    /**
     * The id of this song's cover (0 while there is none). It is read once per song, and again only
     * if a better one arrives after the first metadata; when it is ready the song is worked out
     * again, which gives it the new id.
     */
    private fun coverFor(pkg: String, title: String, artist: String, album: String, md: MediaMetadata?): Int {
        if (holders.none { it.value } && context?.let { MusicSyncBridge.isOn(it) } != true) return 0
        val key = "$pkg|$title|$artist|$album"
        val bitmap = try {
            md?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        } catch (_: Exception) { null }
        // some players (Spotify among them) hand over only a link to the cover
        val uri = if (bitmap != null) null else try {
            listOf(MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                .firstNotNullOfOrNull { k -> md?.getString(k)?.takeIf { it.isNotBlank() } }
        } catch (_: Exception) { null }
        // this song's cover is done, pending, or there is none; a picture that arrives after a link still replaces it
        if (key == artKey && (artHadBitmap || (bitmap == null && (uri == null || uri == artUri)))) return cover?.id ?: 0
        if (key != artKey) coverTries = 0
        val gen = ++coverGen
        artKey = key
        artHadBitmap = bitmap != null
        artUri = uri
        cover = null
        artPending = false
        if (bitmap == null && uri == null) return 0
        val app = context ?: return 0
        artPending = true
        encoder.execute {
            val loaded = if (bitmap == null && uri != null) loadCover(app, uri) else null
            val jpeg = (bitmap ?: loaded)?.let { encode(it) }
            loaded?.recycle() // made here; a session's own bitmap is never recycled
            if (jpeg == null) Log.i(TAG, "the cover from $pkg could not be read")
            main.post {
                if (gen != coverGen) return@post // another song since
                val again = jpeg == null && uri != null && ++coverTries < COVER_TRIES
                val soon = again && coverTries == 1
                artPending = soon
                if (jpeg != null) cover = Cover(++artSeq, jpeg)
                if (again) {
                    main.postDelayed({
                        if (gen == coverGen) {
                            artUri = null // read the link afresh
                            refresh()
                        }
                    }, if (soon) COVER_SOON_MS else COVER_RETRY_MS)
                }
                refresh()
            }
        }
        return 0
    }

    /** A cover the player gave only as a link, at most about 512 px on a side. Null when it can't be read. */
    private fun loadCover(app: Context, uri: String): Bitmap? = try {
        val u = Uri.parse(uri)
        val bytes: ByteArray? = when (u.scheme?.lowercase()) {
            "content", "file", "android.resource" -> readLink(app, u)
            "https" -> (URL(uri).openConnection() as HttpURLConnection).run {
                connectTimeout = LINK_MS.toInt()
                readTimeout = LINK_MS.toInt()
                try { if (responseCode in 200..299) inputStream.use { it.readBytes() } else null } finally { disconnect() }
            }
            else -> null
        }
        if (bytes == null || bytes.isEmpty() || bytes.size > 8_000_000) null
        else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: Exception) {
        Log.i(TAG, "cover link refused: ${e.javaClass.simpleName}")
        null
    }

    /** The bytes behind a content or file link, or null when they don't come within [LINK_MS]. */
    private fun readLink(app: Context, u: Uri): ByteArray? {
        val open = AtomicReference<InputStream?>()
        val task = linkReader.submit<ByteArray?> {
            app.contentResolver.openInputStream(u)?.also { open.set(it) }?.use { it.readBytes() }
        }
        return try {
            task.get(LINK_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            Log.i(TAG, "cover link gave nothing in ${LINK_MS / 1000} s")
            task.cancel(true)
            try { open.get()?.close() } catch (_: Exception) {} // a read stuck in the pipe ends when its stream is closed
            null
        } catch (e: ExecutionException) {
            throw (e.cause as? Exception) ?: e
        }
    }

    /** A small JPEG, or null when the bitmap cannot be encoded. */
    private fun encode(src: Bitmap): ByteArray? {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return null
        val made = ArrayList<Bitmap>(2) // bitmaps made here; src belongs to the media session
        return try {
            var bmp = src
            // a hardware bitmap cannot be drawn into a software canvas: copy it first
            if (bmp.config == Bitmap.Config.HARDWARE) {
                bmp = bmp.copy(Bitmap.Config.ARGB_8888, false)?.also { made += it } ?: return null
            }
            val side = maxOf(bmp.width, bmp.height)
            if (side > COVER_PX) {
                bmp = Bitmap.createScaledBitmap(bmp, maxOf(1, bmp.width * COVER_PX / side), maxOf(1, bmp.height * COVER_PX / side), true)
                    .also { made += it }
            }
            val out = ByteArrayOutputStream()
            if (bmp.compress(Bitmap.CompressFormat.JPEG, 85, out) && out.size() > 0) out.toByteArray() else null
        } catch (_: Exception) { null } finally { made.forEach { it.recycle() } }
    }
}
