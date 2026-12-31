package com.ambiance.hycross.sound

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.util.concurrent.TimeUnit

/** A stream of sound some app has open, as Android lists it. */
data class OpenStream(val uid: Int, val session: Int, val playing: Boolean)

/**
 * Finds the stream of a player that never announces it (YouTube, among others), in the list Android keeps
 * for developers. That needs a permission only a computer can give, once:
 *
 *     adb shell pm grant com.ambiance.hycross android.permission.DUMP
 *
 * The list is made for people to read and its form changes, so anything not understood is left out.
 */
object StreamDump {
    private const val TAG = "AmbianceSound"
    private const val WAIT_S = 3L

    fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    /** The stream [uid]'s app plays on, or null. [known] is what it was so far. Takes a moment: never on the main thread. */
    fun find(uid: Int, known: Int?): Int? {
        val open = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) fromAudio(run("audio")) else emptyList()
        return choose(uid, open.ifEmpty { fromPolicy(run("media.audio_policy")) }, known)
    }

    /** The one known so far if it still plays, for an app may have several. Else the newest that plays, else the newest. */
    fun choose(uid: Int, open: List<OpenStream>, known: Int? = null): Int? {
        val mine = open.filter { it.uid == uid && it.session > 0 }
        val playing = mine.filter { it.playing }
        return known?.takeIf { k -> playing.any { it.session == k } } ?: (playing.lastOrNull() ?: mine.lastOrNull())?.session
    }

    private fun run(service: String): String = try {
        val p = ProcessBuilder("dumpsys", "-t", "$WAIT_S", service).redirectErrorStream(true).start()
        p.outputStream.close()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        if (!p.waitFor(WAIT_S, TimeUnit.SECONDS)) p.destroy()
        text
    } catch (e: Exception) {
        Log.i(TAG, "the list of streams is out of reach: ${e.javaClass.simpleName}")
        ""
    }

    private val PLAYER = Regex("""AudioPlaybackConfiguration piid:\d+ .*?u/pid:(\d+)/\d+ state:(\w+) attr:AudioAttributes: usage=(\w+) .*sessionId:(\d+)""")

    /** From "dumpsys audio", Android 12 and later: one line for each player. */
    fun fromAudio(text: String): List<OpenStream> = text.lineSequence().mapNotNull { PLAYER.find(it) }
        .filter { it.groupValues[3] == "USAGE_MEDIA" || it.groupValues[3] == "USAGE_UNKNOWN" }
        .mapNotNull { m ->
            OpenStream(m.groupValues[1].toIntOrNull() ?: return@mapNotNull null, m.groupValues[4].toIntOrNull() ?: return@mapNotNull null, m.groupValues[2] == "started")
        }.toList()

    private val CLIENT = Regex("""Session I[Dd]: (\d+);? (?:UID:|uid) (\d+)(?:; State: (\w+))?""")
    private val STATE = Regex("""^\s*- State: (\w+)""")

    /** From "dumpsys media.audio_policy": Android 10 to 12 over several lines, with the state in the last; 13 and later in one. */
    fun fromPolicy(text: String): List<OpenStream> {
        val out = ArrayList<OpenStream>()
        var music = true
        var waiting: OpenStream? = null
        fun put() {
            waiting?.let { if (music) out += it }
            waiting = null
            music = true
        }
        for (line in text.lineSequence()) {
            val c = CLIENT.find(line)
            if (c != null) {
                put()
                waiting = OpenStream(c.groupValues[2].toIntOrNull() ?: continue, c.groupValues[1].toIntOrNull() ?: continue, c.groupValues[3] == "Active")
            } else if (waiting != null) {
                STATE.find(line)?.let { waiting = waiting?.copy(playing = it.groupValues[1] == "Active") }
                if ("Usage: AUDIO_USAGE_" in line && "AUDIO_USAGE_MEDIA" !in line && "AUDIO_USAGE_UNKNOWN" !in line) music = false
            }
        }
        put()
        return out
    }
}
