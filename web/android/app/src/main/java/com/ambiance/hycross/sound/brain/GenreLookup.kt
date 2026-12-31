package com.ambiance.hycross.sound.brain

import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder

/**
 * The song's genre from Apple's free song search. No key is needed.
 *
 * Tried with 14 Indian and Western songs (2026-12-31): it knew them all, but calls most Hindi songs just
 * "Bollywood" and one of Sidhu Moose Wala's "New Age". So several results vote, and a label that only says
 * where a song is from is marked as such.
 */
object GenreLookup {
    private const val MS = 3_000

    /** [sound]: the label is about how it sounds ("Hip-Hop"), not only where it is from ("Bollywood", "Punjabi Pop"). */
    data class Answer(val style: Style, val sound: Boolean)

    /** Only the title and the artist are sent. */
    fun ask(title: String, artist: String, country: String): Answer? {
        val term = SongText.bare(title) + " " + SongText.artists(artist).firstOrNull().orEmpty()
        val url = "https://itunes.apple.com/search?entity=song&limit=15&country=${shop(country)}&term=" + URLEncoder.encode(term.trim(), "UTF-8")
        return vote(Web.ask(url, MS), title, artist)
    }

    private fun shop(country: String) = if (country.length == 2 && country.all { it in 'A'..'Z' || it in 'a'..'z' }) country.uppercase() else "IN"

    /** Which style the results in [json] speak for, or null when they do not agree or are about other artists. */
    fun vote(json: String, title: String, artist: String): Answer? {
        val names = SongText.artists(artist)
        val bare = SongText.bare(title).lowercase()
        val genres = HashMap<String, Int>()
        try {
            val results = JSONObject(json).getJSONArray("results")
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                val genre = r.optString("primaryGenreName").trim()
                val by = r.optString("artistName").lowercase()
                if (genre.isEmpty() || (names.isNotEmpty() && names.none { it in by })) continue
                val same = SongText.bare(r.optString("trackName")).lowercase() == bare
                genres.merge(genre.lowercase(), if (same) 3 else 1, Int::plus)
            }
        } catch (_: JSONException) {
            return null
        }
        // "New Age" and "Worldwide" are put on Punjabi songs by mistake: they count only when nothing better is there
        if (genres.keys.any { it !in VAGUE }) genres.keys.removeAll(VAGUE)
        val votes = HashMap<Answer, Int>()
        for ((genre, n) in genres) read(genre)?.let { votes.merge(it, n, Int::plus) }
        val best = votes.maxByOrNull { it.value } ?: return null
        return best.key.takeIf { best.value * 2 >= genres.values.sum() }
    }

    private val VAGUE = setOf("new age", "worldwide", "world", "holiday")

    private fun words(list: String) = Regex("""(?<![a-z])(?:$list)(?![a-z])""")

    // The first line that fits decides
    private val NAMES = listOf(
        words("spoken word|audiobook|podcast|comedy") to Answer(Style.SPEECH, true),
        words("hip-hop|hip hop|rap") to Answer(Style.HIPHOP, true),
        words("electronic|house|techno|trance|dubstep|idm") to Answer(Style.EDM, true),
        words("dance|bhangra|reggaeton|dancehall") to Answer(Style.DANCE, true),
        words("rock|metal|punk|alternative|grunge") to Answer(Style.ROCK, true),
        words("classical|ghazals?|sufi|devotional|spiritual|orchestral|opera|carnatic|hindustani|gospel") to Answer(Style.CLASSICAL, true),
        words("singer/songwriter|folk|acoustic|country") to Answer(Style.ACOUSTIC, true),
        words("ambient|lounge|easy listening|relaxation|chill") to Answer(Style.LOFI, true),
        words("punjabi") to Answer(Style.DANCE, false),
        words("bollywood|tamil|telugu|kannada|malayalam|marathi|bengali|gujarati|bhojpuri|assamese|odia|urdu|soundtrack|regional indian") to Answer(Style.FILM, false),
        words("pop|r&b|soul|funk|reggae") to Answer(Style.POP, true),
        words("indian") to Answer(Style.FILM, false),
    )

    fun read(genre: String): Answer? = genre.lowercase().let { g -> NAMES.firstOrNull { it.first.containsMatchIn(g) }?.second }
}
