package com.ambiance.hycross.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import com.ambiance.hycross.afterglow.NowPlaying
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Hearing one spoken wish, from the phone's microphone or the car's.
 *
 * Ambiance records it itself (16 kHz, one channel) and hands the sound to the phone's on-device
 * recogniser through a pipe, as Chrome does. Two reasons. In the car the sound comes from the car's
 * microphone, which only Ambiance is given. And a wish may be in English or Hindi: what was recorded
 * can be read again in the other language, without asking the driver to repeat it.
 *
 * It must be the on-device recogniser. Android refuses the other one (error 9) to an app that is not
 * in front on the phone, which Ambiance is not while only the car shows it; the on-device one takes
 * piped sound even then (measured on the Galaxy A73, Android 16, 2026-12-28), and nothing leaves the
 * phone.
 *
 * It listens only after a tap, for [LONGEST_MS] at most, and stops by itself when the talking does.
 * The recording lives in memory until the next one, and goes nowhere. Main thread only.
 */
object Ears {
    private const val TAG = "AmbianceEars"
    const val RATE = 16_000
    /** 40 ms of sound. */
    const val CHUNK = 1_280
    private const val LONGEST_MS = 8_000L
    /** Nobody spoke. */
    private const val NOTHING_MS = 5_000L
    /** Quiet for this long after speech: that was it. */
    private const val PAUSE_MS = 900L
    /** The recogniser's own idea of the end: longer, so it never cuts in before ours. */
    private const val ITS_PAUSE_MS = 1_500
    /** What goes in ahead of the moment speech is noticed: 0.6 s. */
    private const val BEFORE_BYTES = RATE * 2 * 6 / 10
    private const val ANSWER_MS = 5_000L
    /** A microphone that gives nothing at all, not even silence, is given up this long after it should have ended. */
    private const val DEAF_MS = 1_500L

    /** The recogniser gave up and is starting again. */
    private const val RESTART_MS = 500L
    /** Reading a wish again, all of it at hand, takes a second or two. */
    private const val AGAIN_MS = 8_000L

    /** Where the sound comes from. Opened, read and closed on one thread of its own. */
    interface Source {
        /** False when it cannot be had (busy, refused). */
        fun open(): Boolean
        /** Bytes read, 0 or less at the end. */
        fun read(buf: ByteArray): Int
        fun close()
    }

    /** What came of it, on the main thread. */
    interface Listener {
        /** The microphone is open: speak. */
        fun onListening()
        /** How loud, 0–1, a few times a second. */
        fun onLevel(level: Float) {}
        /** The words so far. */
        fun onPartial(text: String) {}
        /** The guesses at what was said, best first; empty when nothing could be made of it. */
        fun onHeard(guesses: List<String>, lang: String)
        /** One of the reasons below. */
        fun onTrouble(why: String)
    }

    const val NO_PERMISSION = "permission"
    const val NO_MICROPHONE = "microphone"
    const val NO_SPEECH = "nothing"
    const val NO_LANGUAGE = "language"
    const val NOT_HERE = "unsupported"
    const val FAILED = "failed"
    /** Something else took its place: the screen was left, or the other one is being spoken to. */
    const val STOPPED = "stopped"

    /** Which screen is being spoken to: each may end only its own wish. */
    const val PHONE = "phone"
    const val CAR = "car"

    private val main = Handler(Looper.getMainLooper())
    private var listener: Listener? = null
    private var whose: String? = null
    private var recogniser: SpeechRecognizer? = null
    private var soundEnd: ParcelFileDescriptor? = null // the recogniser's end of the pipe, until it has it
    private var recording: Recording? = null
    private var last: ByteArray? = null // the last wish, for [again]
    private var reread: (() -> Unit)? = null // the recogniser gave up on this wish: once it is all recorded, read it again
    private var turn = 0
    private var hushed = false

    @JvmStatic
    fun canListen(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)

    /** Listen to [source] for one wish in [lang] ("en-IN", "hi-IN"), said to screen [who]. */
    @JvmStatic
    fun listen(ctx: Context, who: String, source: Source, lang: String, l: Listener) {
        if (whose != null && whose != who) stop(whose!!)
        end()
        whose = who
        listener = l
        if (!canListen(ctx) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return trouble(NOT_HERE)
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return trouble(NO_PERMISSION)
        val t = ++turn
        last = null
        hush(ctx, true)
        // The recogniser is only woken when someone speaks: it takes the pause before that for the end.
        val r = Recording(source, t) { if (t == turn) recognise(ctx, lang, tries = 2, sound = recording!!::feed) }
        recording = r
        r.start()
        main.postDelayed({
            if (t != turn || recording !== r) return@postDelayed
            Log.w(TAG, "the microphone gives nothing")
            trouble(NO_MICROPHONE)
        }, LONGEST_MS + DEAF_MS)
    }

    /** What was just said, once more, in another language. */
    @JvmStatic
    fun again(ctx: Context, who: String, lang: String, l: Listener) {
        if (whose != who) return l.onTrouble(STOPPED) // the other screen was spoken to since
        val sound = last
        if (sound == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            listener = l
            return trouble(FAILED)
        }
        closeRecogniser()
        turn++
        listener = l
        recognise(ctx, lang, AGAIN_MS, tries = 1) { out -> out.write(sound) }
    }

    /** Never mind, or screen [who] is gone. Its page is told; the other screen's wish goes on. */
    @JvmStatic
    fun stop(who: String) {
        if (whose != who) return
        val l = listener
        end()
        l?.onTrouble(STOPPED)
    }

    private fun end() {
        turn++
        reread = null
        recording?.end()
        recording = null
        closeRecogniser()
        listener = null
        whose = null
        hush(null, false)
    }

    private fun trouble(why: String) {
        val l = listener
        end()
        l?.onTrouble(why)
    }

    // ------------------------------------------------------------- the song --

    /** The song waits while someone speaks, so its words are not taken for theirs, and goes on after. */
    private fun hush(ctx: Context?, on: Boolean) {
        if (on) {
            val c = ctx?.applicationContext ?: return
            app = c
            NowPlaying.hold(c, this, true) // see the player, whether or not Music Sync is on
            hushed = NowPlaying.pause()
        } else {
            if (hushed) NowPlaying.resume()
            hushed = false
            app?.let { NowPlaying.hold(it, this, false) }
            app = null
        }
    }

    @SuppressLint("StaticFieldLeak") // the application's
    private var app: Context? = null

    // ------------------------------------------------------------ recording --

    /** Reads the microphone until the talking stops, and passes the sound on as it comes. */
    private class Recording(private val source: Source, private val t: Int, private val onSpeech: () -> Unit) : Thread("ambiance-ears") {
        private val sound = ByteArrayOutputStream()
        private val lock = Object()
        private var over = false
        private var from = 0 // where the speech begins, and a little before
        private val asked = AtomicBoolean(true)

        /** That was all of it: keep what there is. */
        fun enough() = asked.set(false)

        fun end() {
            asked.set(false)
            // mostly it ends by itself at the next 40 ms of sound; where none comes, it is stuck reading
            main.postDelayed({ if (isAlive) try { source.close() } catch (_: Exception) {} }, 1_000)
        }

        /** From the first word on; blocks until all of it has gone into [out]. */
        fun feed(out: java.io.OutputStream) {
            var sent = from
            while (true) {
                val part = synchronized(lock) {
                    while (sound.size() == sent && !over) lock.wait(500)
                    if (sound.size() == sent && over) return
                    sound.toByteArray().copyOfRange(sent, sound.size())
                }
                out.write(part)
                sent += part.size
            }
        }

        override fun run() {
            var why: String? = null
            var spoke = false
            try {
                if (!source.open()) why = NO_MICROPHONE
                else {
                    say { onListening() }
                    val began = SystemClock.elapsedRealtime()
                    val buf = ByteArray(CHUNK)
                    val talk = TalkMeter()
                    var toldAt = 0L
                    while (asked.get()) {
                        val n = source.read(buf)
                        val now = SystemClock.elapsedRealtime()
                        if (n <= 0) {
                            if (sound.size() == 0) why = NO_MICROPHONE // refused, or another app has it
                            break
                        }
                        synchronized(lock) { sound.write(buf, 0, n); lock.notifyAll() }
                        talk.hear(buf, n)
                        if (talk.spoke && !spoke) {
                            spoke = true
                            from = max(0, sound.size() - BEFORE_BYTES)
                            main.post(onSpeech)
                        }
                        if (now - toldAt > 90) { toldAt = now; val lv = talk.level; say { onLevel(lv) } }
                        if (talk.quietMs >= PAUSE_MS && spoke || now - began > LONGEST_MS || (!spoke && now - began > NOTHING_MS)) break
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "microphone: ${e.javaClass.simpleName}")
                why = NO_MICROPHONE
            } finally {
                try { source.close() } catch (_: Exception) {}
                synchronized(lock) {
                    sound.write(ByteArray(RATE * 4)) // two seconds of silence, all at once, tell the recogniser it is over
                    over = true
                    lock.notifyAll()
                }
            }
            Log.i(TAG, "recorded ${sound.size() / 32} ms, ${if (spoke) "speech" else "no speech"}${why?.let { ", $it" } ?: ""}")
            main.post {
                if (t != turn) return@post
                recording = null
                last = sound.toByteArray().let { it.copyOfRange(minOf(from, it.size), it.size) }
                hush(null, false)
                if (why != null) trouble(why)
                else if (!spoke) trouble(NO_SPEECH)
                else reread?.let { reread = null; it() }
            }
        }

        private fun say(what: Listener.() -> Unit) {
            main.post { if (t == turn) listener?.what() }
        }
    }

    // ---------------------------------------------------------- recognising --

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun recognise(ctx: Context, lang: String, atMostMs: Long = LONGEST_MS + ANSWER_MS, tries: Int = 0, sound: (java.io.OutputStream) -> Unit) {
        val t = turn
        val pipe = try { ParcelFileDescriptor.createPipe() } catch (e: IOException) { return trouble(FAILED) }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx.applicationContext)
        recogniser = r
        soundEnd = pipe[0]
        val guesses = LinkedHashSet<String>()
        var partial = ""
        var done = false
        val finish = { found: List<String> ->
            if (!done && t == turn) {
                done = true
                closeRecogniser()
                listener?.onHeard(found.map { it.trim() }.filter { it.isNotEmpty() }, lang)
            }
        }
        val late = Runnable { finish(listOf(partial)) }
        r.setRecognitionListener(object : RecognitionListener {
            private fun texts(b: Bundle?): List<String> = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            override fun onReadyForSpeech(p: Bundle?) { if (t == turn) closeSoundEnd() }
            override fun onPartialResults(b: Bundle?) {
                val p = texts(b).firstOrNull().orEmpty()
                if (p.isBlank() || t != turn) return
                partial = p
                listener?.onPartial(p.trim())
                // piped sound may end without a word more: then this was it
                main.removeCallbacks(late)
                main.postDelayed(late, ANSWER_MS)
            }
            override fun onSegmentResults(b: Bundle) {
                guesses += texts(b)
                finish(guesses.toList())
            }
            override fun onEndOfSegmentedSession() = finish(if (guesses.isEmpty()) listOf(partial) else guesses.toList())
            override fun onResults(b: Bundle?) = finish(texts(b).ifEmpty { listOf(partial) })
            override fun onError(e: Int) {
                Log.i(TAG, "recogniser: error $e in $lang")
                if (done || t != turn) return
                when (e) {
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> trouble(NO_LANGUAGE)
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(listOf(partial))
                    // With noise around, a room or a road, it may find the wish over while sound still comes: it
                    // closes the pipe it is reading, and reports that as an error (5, Galaxy A73, 2026-12-30).
                    // Nothing is lost, the sound is here: read once more, from the start, when all of it is.
                    // It needs a moment to start again after that: asked at once it is still gone (error 11, 2026-12-31).
                    else -> if (tries > 0) {
                        done = true
                        closeRecogniser()
                        val whole: () -> Unit = {
                            val s = last
                            if (s == null) trouble(FAILED)
                            else main.postDelayed({ if (t == turn) recognise(ctx, lang, AGAIN_MS, tries - 1) { out -> out.write(s) } }, RESTART_MS)
                        }
                        if (recording == null) whole()
                        else {
                            reread = whole
                            if (partial.isNotBlank()) recording?.enough() // words were heard, and then quiet
                        }
                    } else if (partial.isNotBlank()) finish(listOf(partial)) else trouble(FAILED)
                }
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(type: Int, b: Bundle?) {}
        })
        val quiet = RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS
        r.startListening(
            ask(lang)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
                .putExtra(quiet, ITS_PAUSE_MS)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, quiet)
        )
        main.postDelayed(late, atMostMs) // one that never even takes the sound
        Thread({
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use(sound)
            } catch (_: IOException) {
                // the recogniser has heard enough
            }
            main.postDelayed(late, ANSWER_MS)
        }, "ambiance-ears-pipe").start()
    }

    private fun ask(lang: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)

    /** Ours of it: once the recogniser has its own, or will never want one. Left open, whoever writes to it waits for ever. */
    private fun closeSoundEnd() {
        try { soundEnd?.close() } catch (_: IOException) {}
        soundEnd = null
    }

    private fun closeRecogniser() {
        closeSoundEnd()
        val r = recogniser ?: return
        recogniser = null
        try { r.destroy() } catch (_: RuntimeException) {} // some Samsung phones throw here
    }

    // ----------------------------------------------------------- languages --

    /** Which of [langs] can be heard without internet, and which could after a download. */
    @JvmStatic
    fun languages(ctx: Context, langs: List<String>, told: (ready: List<String>, possible: List<String>) -> Unit) {
        if (!canListen(ctx) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return told(emptyList(), emptyList())
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx.applicationContext)
        val end = { a: List<String>, b: List<String> ->
            told(langs.filter { it in a }, langs.filter { it in b })
            try { r.destroy() } catch (_: RuntimeException) {}
        }
        r.checkRecognitionSupport(ask(langs.first()), ctx.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) = end(s.installedOnDeviceLanguages, s.supportedOnDeviceLanguages + s.pendingOnDeviceLanguages)
            override fun onError(e: Int) = end(emptyList(), emptyList())
        })
    }

    /** Fetch [lang] for good (Android asks first, on the phone). Google's own, about 60 MB. */
    @JvmStatic
    fun fetch(ctx: Context, lang: String, told: (ok: Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canListen(ctx)) return told(false)
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx.applicationContext)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            r.triggerModelDownload(ask(lang))
            told(true)
            return
        }
        r.triggerModelDownload(ask(lang), ctx.mainExecutor, object : ModelDownloadListener {
            override fun onProgress(percent: Int) {}
            override fun onSuccess() { told(true); r.destroy() }
            override fun onScheduled() { told(true) }
            override fun onError(e: Int) { Log.i(TAG, "download of $lang: error $e"); told(false); r.destroy() }
        })
    }
}

/**
 * Whether someone is speaking, from how loud it is against the noise around: a parked car is quiet, a
 * highway is not, so what counts as speech follows the quietest sound heard lately. Pure.
 */
class TalkMeter(private val rate: Int = Ears.RATE) {
    private var floor = -1.0
    private var loudMs = 0
    var spoke = false
        private set
    /** Since the last speech, ms; 0 while speaking. */
    var quietMs = 0L
        private set
    /** For the meter on screen, 0–1. */
    var level = 0f
        private set

    fun hear(buf: ByteArray, n: Int) {
        var sum = 0.0
        val count = n / 2
        for (i in 0 until count) {
            val s = (buf[2 * i].toInt() and 255) or (buf[2 * i + 1].toInt() shl 8)
            sum += s.toDouble() * s
        }
        val rms = max(20.0, sqrt(sum / max(1, count)))
        val ms = count * 1000 / rate
        // the noise around: down at once to anything quieter, up only slowly
        floor = if (floor < 0) rms.coerceAtMost(1_500.0) else if (rms < floor) floor + (rms - floor) * 0.3 else floor + (rms - floor) * 0.01
        val over = rms / floor
        level = (((over - 1) / 9).coerceIn(0.0, 1.0)).toFloat()
        if (over > 2.4 && rms > 110) {
            loudMs += ms
            if (loudMs >= 160) spoke = true
            quietMs = 0
        } else {
            quietMs += ms
            if (quietMs > 240) loudMs = 0
        }
    }
}
