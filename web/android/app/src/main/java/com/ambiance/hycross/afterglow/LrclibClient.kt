package com.ambiance.hycross.afterglow

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * Timed lyrics from LRCLIB (lrclib.net), looked up by the song's title, artist and album.
 * Returns timed lines as [{tMs, text}] (line start times). No Spotify API key.
 */
object LrclibClient {
    /** After an error (no internet, mostly), how long to wait before asking again. Errors are never cached. */
    const val RETRY_MS = 12_000L

    data class Line(val tMs: Long, val text: String)

    data class Result(
        val status: String, // ok | notfound | error | idle
        val lines: List<Line> = emptyList(),
        val plain: String = "",
        val instrumental: Boolean = false,
    )

    private val cache = ConcurrentHashMap<String, Result>()

    fun lookup(title: String, artist: String, album: String = ""): Result {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty()) return Result("idle")
        val key = listOf(a, t, album.trim()).joinToString("\n")
        cache[key]?.let { return it }

        return try {
            val got = get(a, t, album.trim())
            val out = got ?: search(a, t)
            cache[key] = out
            out
        } catch (_: Exception) {
            Result("error")
        }
    }

    fun lineAt(lines: List<Line>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var at = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].tMs <= posMs) {
                at = mid
                lo = mid + 1
            } else hi = mid - 1
        }
        return at
    }

    private fun get(artist: String, title: String, album: String): Result? {
        val q = StringBuilder("https://lrclib.net/api/get?artist_name=")
            .append(enc(artist)).append("&track_name=").append(enc(title))
        if (album.isNotEmpty()) q.append("&album_name=").append(enc(album))
        val body = http(q.toString()) ?: return null
        if (body.contains("\"statusCode\"") || body.contains("\"error\"")) return null
        return pack(body)
    }

    private fun search(artist: String, title: String): Result {
        val body = http("https://lrclib.net/api/search?q=" + enc("$artist $title")) ?: return Result("notfound")
        if (!body.trimStart().startsWith("[")) return Result("notfound")
        val arr = JSONArray(body)
        if (arr.length() == 0) return Result("notfound")
        // Prefer an entry that already carries synced lyrics
        var pick: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val synced = o.optString("syncedLyrics", "")
            if (synced.isNotBlank()) { pick = o; break }
            if (pick == null) pick = o
        }
        val item = pick ?: return Result("notfound")
        val synced = item.optString("syncedLyrics", "")
        if (synced.isNotBlank()) return Result("ok", parseLrc(synced), item.optString("plainLyrics", ""))
        val id = item.optInt("id", -1)
        if (id <= 0) return Result("notfound")
        val byId = http("https://lrclib.net/api/get/$id") ?: return Result("notfound")
        return pack(byId)
    }

    private fun pack(body: String): Result {
        val o = JSONObject(body)
        val synced = o.optString("syncedLyrics", "")
        val plain = o.optString("plainLyrics", "")
        val instrumental = o.optBoolean("instrumental", false)
        val lines = parseLrc(synced)
        if (instrumental && lines.isEmpty() && plain.isBlank()) {
            return Result("ok", emptyList(), "", true)
        }
        if (lines.isEmpty() && plain.isBlank()) return Result("notfound")
        return Result("ok", lines, plain, instrumental)
    }

    fun parseLrc(text: String): List<Line> {
        val out = ArrayList<Line>()
        val re = Regex("""\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")
        for (raw in text.split('\n')) {
            val lead = Regex("""^\s*(?:\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?]\s*)+""").find(raw) ?: continue
            val words = raw.substring(lead.range.last + 1).trim()
            for (m in re.findAll(lead.value)) {
                val min = m.groupValues[1].toInt()
                val sec = m.groupValues[2].replace(':', '.').toFloatOrNull() ?: continue
                out += Line(Math.round((min * 60 + sec) * 1000.0), words)
            }
        }
        return out.sortedBy { it.tMs }
    }

    private fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8.name())

    private fun http(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("User-Agent", "Ambiance/1.0")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }
            if (code == 404) null else if (code in 200..299) text else null
        } finally {
            conn.disconnect()
        }
    }
}
