package com.ambiance.hycross.afterglow

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.CarArrival
import com.ambiance.hycross.smart.SongMemory
import java.util.concurrent.Executors

/**
 * Music Sync with no Afterglow to be seen: the phone locked, or another app in front.
 *
 * An Afterglow on screen ([AfterglowPainter]) lights the cabin with what it paints. When none is,
 * this follows the song the same way and sends the lights the same colours and beats, painting
 * nothing: the cover's colours cast in the song's mood, a beat per sung word, and the sound or the
 * mood's tempo where nobody sings. It runs only while Music Sync is on and music plays, and while the
 * lights are not linked (the same music on a walk) it only looks now and then whether they are.
 *
 * Main thread only, like the painter.
 */
object AfterglowConductor {
    private const val TAG = "AfterglowConductor"
    private const val TICK_MS = 50L
    private const val AWAY_MS = 700L

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    /** The internet has a queue of its own: with no signal a search takes many seconds, and the cover's colours waited behind it. */
    private val net = Executors.newSingleThreadExecutor()
    private val painters = HashSet<Any>()
    private var app: Context? = null
    private var running = false

    private val amb = AfterglowAmbience(AfterglowLights.Source.BACKGROUND)
    private var music: AfterglowMusic? = null
    private var songKey = ""
    private var artIdSeen = 0
    private var coloured = false
    private var lines: List<LrclibClient.Line> = emptyList()
    private var lyricsOf = "" // the song they were looked up for
    private var wordMs = 600L
    private var quiet = false
    private var sungLine = -1
    private var sungWord = -1

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val lit = LightsLink.isReady()
            step(lit)
            if (running) main.postDelayed(this, if (lit) TICK_MS else AWAY_MS)
        }
    }

    /** An Afterglow started or stopped painting: it leads the lights while it does. */
    internal fun painting(ctx: Context, who: Any, source: AfterglowLights.Source, on: Boolean) {
        if (on) {
            painters += who
            AfterglowLights.near()
        } else if (painters.remove(who)) AfterglowLights.left(source)
        update(ctx)
    }

    /** No music plays, so there is nothing to light. Any thread. */
    @JvmStatic
    fun quiet(): Boolean = !NowPlaying.playing

    /** Music Sync, the song or who is painting changed: start or stop to match. Any thread. */
    @JvmStatic
    fun update(ctx: Context) {
        if (Looper.myLooper() != main.looper) {
            main.post { update(ctx) }
            return
        }
        val a = ctx.applicationContext
        app = a
        CarArrival.watch(a)
        val want = painters.isEmpty() && MusicSyncBridge.isOn(a) && NowPlaying.current()?.playing == true
        if (want == running) return
        running = want
        main.removeCallbacks(tick)
        if (want) {
            Log.i(TAG, "following the music, with no Afterglow on screen")
            if (music == null) music = AfterglowMusic(a)
            songKey = "" // a painter may have lit another song since: work this one out afresh
            main.post(tick)
        } else {
            music?.stop()
            AfterglowLights.left(AfterglowLights.Source.BACKGROUND)
        }
    }

    private fun step(lit: Boolean) {
        val ctx = app ?: return
        val t = NowPlaying.current()
        if (t == null || !t.playing) return update(ctx)
        follow(ctx, t)
        if (!lit) {
            music?.stop()
            AfterglowLights.stillPlaying()
            return
        }
        if (lyricsOf != songKey) {
            lyricsOf = songKey
            lookUp(songKey, t)
        }
        val now = SystemClock.elapsedRealtime()
        val pos = t.posMs + LyricTiming.OFFSET_MS
        val li = if (lines.isEmpty()) -1 else LrclibClient.lineAt(lines, pos)
        quiet = LyricTiming.quiet(lines, li, pos, t.durMs, wordMs, quiet)
        // the beat is the music's own when it can be heard; else the words', or the mood's tempo where nobody sings
        val wordless = lines.isEmpty() || quiet
        music?.listen(now, true, t.pkg, amb.mood) { s, at, heard ->
            if (heard) AfterglowLights.heard(s, AfterglowLights.Source.BACKGROUND)
            if (wordless) amb.beat(s, at)
        }
        if (li < 0 || quiet) return
        val n = LyricTiming.words(lines[li].text).size
        if (n == 0) return
        val word = LyricTiming.wordAt(lines, li, n, pos).toInt().coerceIn(0, n - 1)
        if (li == sungLine && word == sungWord) return
        amb.beat(if (li != sungLine) 1f else 0.55f, now)
        sungLine = li
        sungWord = word
    }

    /** Another song: its lyrics and colours. Its cover may come a moment after it does. */
    private fun follow(ctx: Context, t: Track) {
        val key = listOf(t.title, t.artist, t.album).joinToString("\n")
        if (key != songKey) {
            songKey = key
            artIdSeen = 0
            coloured = false
            lines = emptyList()
            quiet = false
            sungLine = -1
            sungWord = -1
            amb.setPace(0.5f)
            lyricsOf = ""
        }
        if (t.artId == 0 && !t.artPending && !coloured) {
            coloured = true
            val own = AfterglowAmbience.songPalette(t.title, t.artist)
            colours(ctx, t, own, SongColours.vivid(null, own.accent), fromCover = false)
        }
        if (t.artId != 0 && t.artId != artIdSeen) {
            artIdSeen = t.artId
            coloured = true
            io.execute {
                val cover = SongColours.decode(NowPlaying.cover(t.artId)) ?: return@execute
                // a cover with no colour to read (all black, all white): the song's own
                val read = AfterglowAmbience.analyse(cover) ?: AfterglowAmbience.songPalette(t.title, t.artist)
                val vivid = SongColours.vivid(cover, SongColours.accent(cover))
                cover.recycle()
                main.post { if (key == songKey) colours(ctx, t, read, vivid, fromCover = true) }
            }
        }
    }

    /** Its lyrics, tried again until the internet is there or the song is over (as the painter does). */
    private fun lookUp(key: String, t: Track) {
        net.execute {
            val found = LrclibClient.lookup(t.title, t.artist, t.album)
            main.post {
                if (key != songKey) return@post
                lines = found.lines
                wordMs = LyricTiming.wordMs(lines)
                amb.setPace(LyricTiming.songPace(lines))
                if (found.status == "error") {
                    main.postDelayed({ if (running && key == songKey) lookUp(key, t) }, LrclibClient.RETRY_MS)
                }
            }
        }
    }

    private fun colours(ctx: Context, t: Track, read: AfterglowAmbience.Analysis, vivid: IntArray, fromCover: Boolean) {
        amb.setPalette(read, vivid)
        AfterglowLights.palette(ctx, amb.palette, amb.mood, AfterglowLights.Source.BACKGROUND, SongMemory.keyOf(t.title, t.artist), fromCover)
    }
}
