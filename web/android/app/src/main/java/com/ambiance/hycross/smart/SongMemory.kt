package com.ambiance.hycross.smart

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The colours each song had. In the car a cover often will not load (Spotify gives only a link to it,
 * which stalls under Android Auto), and the lights then had to make colours up from the title. A song
 * whose cover was read once keeps its own from then on, from its first second.
 *
 * The last [MOST] songs, in a file that is left out of backups. Called from the lights' own thread.
 */
object SongMemory {
    private const val MOST = 1_000

    class Song(val colours: IntArray, val mood: String)

    private val songs = object : LinkedHashMap<String, Song>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Song>?) = size > MOST
    }
    private val io = Executors.newSingleThreadExecutor()
    private var loaded = false

    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "songs.json")

    /** The same song from another album or a remaster has another title often enough; this is only case and spaces. */
    fun keyOf(title: String, artist: String) = "${title.trim().lowercase()}\n${artist.trim().lowercase()}"

    @Synchronized
    fun recall(ctx: Context, key: String): Song? {
        load(ctx)
        return songs[key]
    }

    @Synchronized
    fun remember(ctx: Context, key: String, colours: IntArray, mood: String) {
        load(ctx)
        val was = songs[key]
        if (was != null && was.mood == mood && was.colours.contentEquals(colours)) return
        songs[key] = Song(colours.copyOf(), mood)
        val text = write()
        val f = file(ctx)
        io.execute { try { f.writeText(text) } catch (_: IOException) {} }
    }

    @Synchronized
    fun forget(ctx: Context) {
        songs.clear()
        loaded = true
        val f = file(ctx)
        io.execute { f.delete() }
    }

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        read(try { file(ctx).readText() } catch (_: IOException) { return })
    }

    fun write(): String = JSONObject().apply {
        for ((k, s) in songs) put(k, JSONArray().put(s.mood).also { a -> s.colours.forEach { a.put(it) } })
    }.toString()

    fun read(text: String) {
        try {
            val o = JSONObject(text)
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                songs[k] = Song(IntArray(a.length() - 1) { a.getInt(it + 1) }, a.getString(0))
            }
        } catch (_: JSONException) {
            songs.clear() // a half-written file: begin again
        }
    }
}
