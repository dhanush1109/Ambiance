package com.ambiance.hycross.sound

import com.ambiance.hycross.sound.brain.Decision
import com.ambiance.hycross.sound.brain.From
import com.ambiance.hycross.sound.brain.Style
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The sound each song has, found out once or made by the owner: heard again, it has it at once and without internet.
 *
 * At most [most] songs. The ones not heard for longest go first, the owner's own never. The style is kept by its name,
 * not as ten gains: when a style is tuned in a later version, the songs saved with it follow.
 *
 * One file, written anew beside the old one and then put in its place: a process killed in the middle loses the newest
 * song and nothing else. Reads and writes at once, so it is to be called on a thread for that, and only on one at a time.
 */
internal class SongStore(private val file: File, private val most: Int = MOST) {
    private val songs by lazy { LinkedHashMap<String, Decision>(64, 0.75f, true).also(::read) }

    fun find(key: String): Decision? = songs[key]

    /** A guess never takes the place of the owner's own sound. */
    fun save(key: String, d: Decision) {
        val was = songs[key]
        if (was == d || (was?.own == true && !d.own)) return
        songs[key] = d
        var over = songs.size - most
        val oldest = songs.values.iterator()
        while (over > 0 && oldest.hasNext()) {
            if (oldest.next().own) continue
            oldest.remove()
            over--
        }
        write()
    }

    fun forget(key: String) {
        if (songs.remove(key) != null) write()
    }

    /** All but the owner's own sounds. */
    fun forgetGuesses() {
        if (songs.values.removeAll { !it.own }) write()
    }

    private fun write() {
        val all = JSONArray()
        for ((key, d) in songs) {
            all.put(JSONArray().put(key).put(d.style.name).put(d.from.name).also { song -> d.bars?.let { song.put(it.written()) } })
        }
        val next = File(file.path + ".new")
        try {
            FileOutputStream(next).use {
                it.write(JSONObject().put("songs", all).toString().toByteArray())
                it.fd.sync()
            }
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            next.delete() // no room: the old file stays, and this process still knows
        }
    }

    /** A song that cannot be understood, from a version that knew other styles, is left out. */
    private fun read(into: MutableMap<String, Decision>) {
        try {
            val all = JSONObject(file.readText()).getJSONArray("songs")
            for (i in 0 until all.length()) {
                val song = all.optJSONArray(i) ?: continue
                val style = Style.named(song.optString(1)) ?: continue
                val from = From.entries.firstOrNull { it.name == song.optString(2) } ?: continue
                val bars = curveFrom(song.optString(3))
                if ((from == From.OWN) != (bars != null)) continue
                into[song.getString(0)] = Decision(style, from, bars)
            }
        } catch (_: IOException) {
            // there is none yet
        } catch (_: JSONException) {
            // not one of ours: begin again
        }
    }

    companion object {
        const val MOST = 2_000
    }
}
