package com.ambiance.hycross.sound.brain

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrainTest {
    @Test
    fun `words in the title say how a song sounds`() {
        fun t(title: String, album: String = "") = SongText.fromTitle(title, album)
        assertEquals(Style.ACOUSTIC, t("Channa Mereya (Unplugged)"))
        assertEquals(Style.LOFI, t("Kesariya (Lofi Flip)"))
        assertEquals(Style.LOFI, t("Raataan Lambiyan - Slowed + Reverb"))
        assertEquals(Style.LOFI, t("Lo-Fi Remix of Tum Hi Ho"))
        assertEquals(Style.DANCE, t("Channa Mereya (Remix By DJ Chetas)"))
        assertEquals(Style.SPEECH, t("Episode 12: The road north"))
        assertEquals(Style.CLASSICAL, t("Raag Yaman"))
        assertEquals(Style.CLASSICAL, t("Shri Hanuman Chalisa"))
        assertEquals(Style.NEUTRAL, t("Dynamite (Bass Boosted)"))
        assertEquals(Style.LOFI, t("Kesariya", album = "Bollywood Lofi"))
        assertNull(t("Kesariya", album = "Brahmastra"))
        assertNull(t("Beauty And A Beat"))
        assertNull(t("Lean On (feat. MØ & DJ Snake)")) // who sings, not what it is
        assertEquals(Style.DANCE, t("Lean On (feat. DJ Snake) [Dance Remix]"))
        assertNull(t("Adjourned")) // "dj" inside a word is no DJ
        assertNull(t("Kesariya", album = "Party Remixes 2022")) // a remix album says nothing sure about each song
    }

    @Test
    fun `a song is bare to search with, and saved with its version`() {
        assertEquals("Kesariya", SongText.bare("Kesariya (From \"Brahmastra\")"))
        assertEquals("Beauty and a Beat", SongText.bare("Beauty and a Beat (feat. Nicki Minaj)"))
        assertEquals("Lean On", SongText.bare("Lean On feat. MØ & DJ Snake"))
        assertEquals("(Intro)", SongText.bare("(Intro)"))
        assertEquals(SongText.key(" Tum  Hi Ho", "Arijit Singh"), SongText.key("tum hi ho", "ARIJIT SINGH "))
        assertNotEquals(SongText.key("Channa Mereya", "A"), SongText.key("Channa Mereya (Unplugged)", "A"))
    }

    @Test
    fun `a known artist is found among several`() {
        assertEquals(Style.FILM, SongText.fromArtist("Pritam, Arijit Singh & Amitabh Bhattacharya"))
        assertEquals(Style.HIPHOP, SongText.fromArtist("Sidhu Moose Wala"))
        assertEquals(Style.DANCE, SongText.fromArtist("Major Lazer feat. MØ"))
        assertEquals(Style.ROCK, SongText.fromArtist("AC/DC"))
        assertNull(SongText.fromArtist("Nobody Knows Me"))
    }

    private fun results(vararg r: Triple<String, String, String>) = JSONObject().put(
        "results", JSONArray(r.map { JSONObject().put("trackName", it.first).put("artistName", it.second).put("primaryGenreName", it.third) }),
    ).toString()

    @Test
    fun `the song search votes`() {
        // As it answered for "295" on 2026-12-31: "New Age" most often, and wrong
        val sidhu = results(
            *Array(5) { Triple("295", "Sidhu Moose Wala & The Kidd", "New Age") },
            *Array(3) { Triple("Other $it", "Sidhu Moose Wala", "Punjabi Pop") }, Triple("So High", "Sidhu Moose Wala", "Hip-Hop/Rap"),
        )
        assertEquals(GenreLookup.Answer(Style.DANCE, false), GenreLookup.vote(sidhu, "295", "Sidhu Moose Wala"))
        assertEquals(GenreLookup.Answer(Style.HIPHOP, true), GenreLookup.vote(results(Triple("HUMBLE.", "Kendrick Lamar", "Hip-Hop/Rap")), "HUMBLE.", "Kendrick Lamar"))
        assertEquals(GenreLookup.Answer(Style.FILM, false), GenreLookup.vote(results(Triple("Kesariya", "Pritam, Arijit Singh", "Bollywood")), "Kesariya", "Arijit Singh"))
        // someone else's song, no result, no sense
        assertNull(GenreLookup.vote(results(Triple("Old Town Road", "KIDZ BOP Kids", "Children's Music")), "Dynamite", "Diplo"))
        assertNull(GenreLookup.vote("""{"resultCount":0,"results":[]}""", "x", "y"))
        assertNull(GenreLookup.vote("<html>", "x", "y"))
    }

    @Test
    fun `genres are read by whole words`() {
        fun g(n: String) = GenreLookup.read(n)?.style
        assertEquals(Style.CLASSICAL, g("Indian Classical"))
        assertEquals(Style.POP, g("Indian Pop"))
        assertEquals(Style.CLASSICAL, g("Sufi & Ghazals"))
        assertEquals(Style.ACOUSTIC, g("Singer/Songwriter"))
        assertEquals(Style.FILM, g("Telugu"))
        assertEquals(Style.ROCK, g("Metal"))
        assertNull(g("Trapezoid")) // no "rap" in it
    }
}
