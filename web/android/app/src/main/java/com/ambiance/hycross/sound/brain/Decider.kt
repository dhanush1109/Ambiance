package com.ambiance.hycross.sound.brain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What a song is called. */
data class SongName(val title: String, val artist: String, val album: String = "") {
    val key: String get() = SongText.key(title, artist)
}

/**
 * Decides how a song is to sound. The first that knows wins:
 *
 * 1. the owner's own sound for this song, or what was found out the last time ([find]);
 * 2. words in its title;
 * 3. Apple's free song search ([askGenre]);
 * 4. a well known artist;
 * 5. nothing: a balanced sound, and it is asked again the next time.
 *
 * Nobody waits for the internet: the best guess is given at once, and a better one within a few seconds
 * replaces it. What comes later is only saved, for the sound is not to change in the middle of a song.
 */
class Decider(
    /** Where answers that come late are still received. It is to run on one thread, the one [decide] is called on. */
    private val scope: CoroutineScope,
    private val find: suspend (String) -> Decision?,
    private val save: suspend (SongName, Decision) -> Unit,
    /** Null when it does not know the song, or cannot be asked now. */
    private val askGenre: suspend (SongName) -> GenreLookup.Answer?,
) {
    private val asking = HashMap<String, CompletableDeferred<Decision?>>()

    /** Calls [tell] once or twice: with what is known now, then with a better answer if one comes in time. */
    suspend fun decide(song: SongName, tell: (Decision) -> Unit) {
        find(song.key)?.let { return tell(it) }
        SongText.fromTitle(song.title, song.album)?.let { style ->
            val d = Decision(style, From.TITLE)
            tell(d)
            return save(song, d)
        }
        val artist = SongText.fromArtist(song.artist)
        val first = if (artist != null) Decision(artist, From.ARTIST) else Decision(Style.NEUTRAL, From.NOTHING)
        tell(first)
        val better = withTimeoutOrNull(PATIENCE_MS) { ask(song, artist).await() } ?: return
        if (better != first) tell(better)
    }

    /** One question at a time for a song, which goes on when nobody waits any more. Its answer is saved. */
    private fun ask(song: SongName, artist: Style?): CompletableDeferred<Decision?> =
        asking[song.key] ?: CompletableDeferred<Decision?>().also { answer ->
            asking[song.key] = answer
            scope.launch {
                try {
                    val d = calm { askGenre(song) }?.let { g ->
                        // "Bollywood" says less about the sound than knowing who sings
                        if (!g.sound && artist != null) Decision(artist, From.ARTIST) else Decision(g.style, From.GENRE)
                    }
                    if (d != null) save(song, d)
                    answer.complete(d)
                } finally {
                    asking.remove(song.key)
                    answer.complete(null) // changes nothing when it was answered
                }
            }
        }

    /** No internet, a refusal or nonsense is no answer, and nothing worse. */
    private suspend fun <T> calm(ask: suspend () -> T?): T? = try {
        ask()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        /** How long a better answer is waited for. */
        const val PATIENCE_MS = 8_000L
    }
}
