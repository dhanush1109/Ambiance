package com.ambiance.hycross.afterglow

/*
 * From PhoneBox (MIT License, Copyright (c) 2026 Ersin KOÇ; assets/licenses/PhoneBox-MIT.txt),
 * cut down to what Music Sync needs.
 */

/** The facts about one active media session that decide which one Afterglow follows. */
data class SessionFacts(val pkg: String, val playing: Boolean, val paused: Boolean, val hasTitle: Boolean)

/** The phone's song. Its position counts on by itself between updates ([NowPlayingModel.advance]). */
data class Track(
    val pkg: String, val title: String, val artist: String, val album: String,
    val playing: Boolean, val posMs: Long, val durMs: Long, val rate: Double,
    /** The cover's id ([NowPlaying.cover]), or 0 while there is none. */
    val artId: Int,
    /** The cover is on its way: keep the last song's colours a moment longer rather than flash others first. */
    val artPending: Boolean = false,
)

/** The rules behind [NowPlaying], free of Android types so they run on a plain JVM. */
object NowPlayingModel {
    // android.media.session.PlaybackState values, copied so this file needs no Android classes
    const val STATE_PAUSED = 2
    const val STATE_PLAYING = 3
    const val STATE_BUFFERING = 6

    /** Longest title, artist or album kept: a stream's "title" can be a whole paragraph. */
    private const val MAX_TEXT = 300

    private const val CAR_LIGHTS = "com.ambiance.voicekey"

    fun isPlaying(state: Int) = state == STATE_PLAYING
    fun isPaused(state: Int) = state == STATE_PAUSED || state == STATE_BUFFERING

    /**
     * The index of the session to follow, or -1. Android lists the most recently active first: the
     * first one playing wins, else the first one paused with a title. Ambiance's own and sessions
     * without a title never count, nor does Car Lights (carvoice): it only says for a moment that it plays,
     * after each wish, and the lights would take the wish for a song.
     */
    fun pick(own: String, sessions: List<SessionFacts>): Int {
        val usable = sessions.indices.filter { sessions[it].pkg != own && sessions[it].pkg != CAR_LIGHTS && sessions[it].hasTitle }
        return usable.firstOrNull { sessions[it].playing } ?: usable.firstOrNull { sessions[it].paused } ?: -1
    }

    /**
     * Where the song is right now. A playback state is a position and the moment it was written (on
     * the elapsed-realtime clock); while playing, the time since then, at the playback speed, is
     * added. Unknown positions (Android's -1) give 0.
     */
    fun position(positionMs: Long, updatedAtMs: Long, nowMs: Long, speed: Float, playing: Boolean, durMs: Long): Long {
        if (positionMs < 0) return 0
        val since = if (playing && updatedAtMs > 0 && nowMs > updatedAtMs) (nowMs - updatedAtMs) * rate(speed) else 0.0
        val pos = positionMs + since.toLong()
        return if (durMs > 0) minOf(durMs, maxOf(0L, pos)) else maxOf(0L, pos)
    }

    /** The track as it is [nowMs] - [atMs] after it was read: a playing song has moved on (never past its length). */
    fun advance(t: Track?, atMs: Long, nowMs: Long): Track? {
        if (t == null || !t.playing || nowMs <= atMs) return t
        val pos = t.posMs + ((nowMs - atMs) * t.rate).toLong()
        return t.copy(posMs = if (t.durMs > 0) minOf(t.durMs, pos) else pos)
    }

    /** A speed of 0, below 0 or not a number counts as normal speed. */
    fun rate(speed: Float): Double = if (speed > 0f && speed.isFinite()) speed.toDouble() else 1.0

    /** A length of 0 or less means unknown (a live stream). */
    fun duration(durMs: Long): Long = if (durMs > 0) durMs else 0

    fun cut(text: String?): String = text?.trim().orEmpty().take(MAX_TEXT)

    /**
     * Whether a new reading says anything new. Some players write their state every second; the
     * position counts on by itself, so only another song, play or pause, a new length or cover, or a
     * jump of more than 1.5 s goes through.
     */
    fun isNews(prev: Track?, prevAtMs: Long, next: Track?, nowMs: Long): Boolean {
        if (prev == null || next == null) return prev != next
        if (prev.copy(posMs = 0) != next.copy(posMs = 0)) return true
        val counted = prev.posMs + if (prev.playing) ((nowMs - prevAtMs).coerceAtLeast(0) * prev.rate).toLong() else 0L
        return kotlin.math.abs(counted - next.posMs) > 1500
    }
}
