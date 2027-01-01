package com.ambiance.hycross.sound

import com.ambiance.hycross.afterglow.PlayerSounds.Stream
import com.ambiance.hycross.sound.brain.Decider
import com.ambiance.hycross.sound.brain.Decision
import com.ambiance.hycross.sound.brain.From
import com.ambiance.hycross.sound.brain.GenreLookup
import com.ambiance.hycross.sound.brain.SongName
import com.ambiance.hycross.sound.brain.Style
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Chain
import com.ambiance.hycross.sound.engine.Curve
import com.ambiance.hycross.sound.engine.Desk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** What the sound has to know of the phone around it ([Phone]). Each flow watches only while someone listens to it. */
internal interface Around {
    /** The song now, or null. */
    val song: Flow<Song?>

    /** Every player's stream, the newest last. */
    val streams: Flow<Map<String, Stream>>
    val androidAuto: Flow<Boolean>
    val bluetooth: Flow<List<BluetoothOutput>>

    /** Whether the AutoEQ app is installed and switched on. Says nothing until that is known. */
    val otherApp: Flow<Boolean>

    /** The owner lets Ambiance see the song. */
    fun access(): Boolean

    /** Android has the part running that sees it. */
    fun sees(): Boolean

    /** Asks again for what may have changed without a word: AutoEQ, and that part. */
    fun askAgain()

    /** A player as its icon calls it. */
    fun nameOf(pkg: String): String

    /** What kind of music it is, asked on the internet. Null when nobody knows; throws when nobody can be asked. */
    suspend fun kindOf(song: SongName): GenreLookup.Answer?

    /** Whether [search] can find anything: the one-time step with a computer is done. */
    val canSearch: Boolean

    /** The stream of a player that does not announce it, or null. [known] is what it was so far. */
    suspend fun search(pkg: String, known: Int?): Int?
    fun found(pkg: String, session: Int)

    /** ms on a clock that never jumps. */
    fun now(): Long
    fun log(text: String)
}

/**
 * How the parts meet: which song plays, in which player, whether that goes to the car, how it is to sound, and the
 * effect that does it. Free of Android types, so that a test can play a whole drive; [CarSound] has the real parts.
 *
 * All of it, and every call to it, is on the one thread of [scope], so nothing here needs a lock. While the sound is
 * switched off nothing is watched and no timer runs; away from the car only that is watched which tells of the car.
 */
internal class SoundCore(
    private val scope: CoroutineScope,
    private val around: Around,
    private val desk: Desk,
    private val songs: SongStore,
    /** Where [songs] may read and write, one at a time. */
    private val disk: CoroutineContext,
    private var settings: SoundSettings,
    private val save: (SoundSettings) -> Unit,
    private val shown: MutableStateFlow<SoundState>,
) {
    /** What the effects were last told. */
    private data class Aim(val curve: Curve, val guard: Int, val own: Boolean) {
        val chain: Chain get() = Chain.of(curve, BuzzGuard.step(guard), own)
        val bars: Curve get() = Chain.bars(curve, BuzzGuard.step(guard), own)
    }

    /** A style whatever the song, for as long as a mood of the whole cabin lasts (cabin/MoodCore). [name] is the mood's. */
    private class ForNow(val style: Style, val name: String)

    private var forNow: ForNow? = null

    private val decider = Decider(scope, { withContext(disk) { songs.find(it) } }, ::remember, around::kindOf)

    private var watching: Job? = null // while it is switched on
    private var working: Job? = null // while the music goes to the car
    private var looking: Job? = null
    private var waiting: Job? = null
    private var deciding: Job? = null
    private var drawing: Job? = null
    private var comparing: Job? = null
    private var searching: Job? = null

    private var androidAuto = false
    private var bluetooth = emptyList<BluetoothOutput>()
    private var streams = emptyMap<String, Stream>()
    private var otherApp: Boolean? = null
    private var song: Song? = null
    private var decision: Decision? = null
    private var before: Decision? = null // the last song's: its sound stays until the next is decided
    private var aimed: Aim? = null
    private var searchedAt: Long? = null
    private var reached = Reach.OFF
    private var reachedAt = 0L

    // ---- what a screen can ask for ([CarSound] says what each does)

    fun turn(on: Boolean) {
        if (!on) forNow = null
        change { it.copy(on = on) }
    }

    /** [style] for now, or null for the sound there would be without it. Nothing of it is written down. */
    fun forNow(style: Style?, name: String) {
        forNow = style?.let { ForNow(it, name) }
        refresh()
    }
    fun guard(step: Int) = change { it.copy(guard = step.coerceIn(BuzzGuard.FIRST, BuzzGuard.LAST)) }
    fun everywhere(on: Boolean) = change { it.copy(everywhere = on) }
    fun simple(on: Boolean) = change { it.copy(simple = on) }
    fun car(name: String?) = change { it.copy(car = name.orEmpty()) }

    /** The first time it begins with what is heard now. After that, with what the owner has made of it. */
    fun own(on: Boolean) {
        forNow = null // theirs from here, and what was only lent is not to become it
        change { it.copy(own = on, ownBars = it.ownBars ?: if (on) bars() else null) }
    }

    /** Heard at once, and written down when the finger rests. */
    fun draw(bars: Curve) {
        forNow = null
        settings = settings.copy(own = true, ownBars = bars)
        drawing?.cancel()
        drawing = scope.launch {
            delay(REST_MS)
            save(settings)
        }
        soon()
    }

    fun keep() {
        val s = song ?: return
        forNow = null
        val d = Decision(decision?.style ?: Style.NEUTRAL, From.OWN, bars())
        deciding?.cancel()
        decision = d
        scope.launch { remember(s.name, d) }
        change { it.copy(own = false) }
    }

    fun forget() {
        val s = song ?: return
        forNow = null
        deciding?.cancel()
        deciding = scope.launch {
            withContext(disk) { songs.forget(s.name.key) }
            decide(s, 0)
        }
    }

    fun forgetSongs() {
        scope.launch { withContext(disk) { songs.forgetGuesses() } }
    }

    fun compare(on: Boolean) {
        comparing?.cancel()
        comparing = if (!on) null else scope.launch {
            delay(COMPARE_MS) // no finger rests that long: its screen has gone away
            compare(false)
        }
        refresh()
    }

    fun check() = desk.check()

    /** Something may have changed that nobody tells of: the owner is back from Android's settings, or has opened Ambiance. */
    fun look() {
        if (!settings.on) return
        around.askAgain()
        desk.mend()
        soon()
        scope.launch {
            delay(AGAIN_MS) // Android may write down whether it is allowed only after telling
            soon()
        }
    }

    private fun change(how: (SoundSettings) -> SoundSettings) {
        val next = how(settings)
        if (next != settings) save(next)
        settings = next
        refresh()
    }

    /** What is heard with the settings as they are now, though the effects may not have been told yet. */
    private fun bars(): Curve = aim(settings).bars

    private fun aim(s: SoundSettings): Aim = when {
        comparing != null -> Aim(Curve.FLAT, s.guard, own = false) // the guard stays, for the doors' sake
        forNow != null -> Aim(forNow!!.style.curve, s.guard, own = false)
        s.own -> Aim(s.ownBars ?: Curve.FLAT, s.guard, own = true)
        else -> (decision ?: before).let { Aim(it?.curve ?: Curve.FLAT, s.guard, it?.own == true) }
    }

    // ---- the song

    private fun songIs(next: Song?) {
        val same = next != null && next.sameAs(song)
        song = next
        if (!same) {
            undecided()
            if (next != null) deciding = scope.launch { decide(next, SETTLE_MS) }
        }
        if (next?.playing == true) scope.launch {
            delay(SETTLE_MS) // it announces its stream by then, if it does
            search()
        }
        soon()
    }

    private fun undecided() {
        deciding?.cancel()
        before = decision ?: before
        decision = null
    }

    /** Waits first: whoever skips through ten songs does not want ten sounds. */
    private suspend fun decide(s: Song, wait: Long) {
        delay(wait)
        decider.decide(s.name) { d ->
            around.log("${d.style} (${d.from})")
            decision = d
            soon()
        }
    }

    private suspend fun remember(name: SongName, d: Decision) = withContext(disk) { songs.save(name.key, d) }

    // ---- the player's stream

    /** For players that do not announce their stream, and for one that has opened another without a word. */
    private fun search() {
        val s = song?.takeIf { it.playing } ?: return
        val now = around.now()
        if (searching?.isActive == true || searchedAt?.let { now - it < SEARCH_AGAIN_MS } == true || !around.canSearch) return
        searchedAt = now
        val before = streams[s.pkg]
        searching = scope.launch {
            val found = around.search(s.pkg, before?.session)
            // unless the player has said something newer meanwhile
            if (found != null && streams[s.pkg] == before) around.found(s.pkg, found)
        }
    }

    /** An effect waits on every stream, so a song is right from its first note. Not on more than anyone has open: each costs one. */
    private fun seats(): Set<Int> {
        val players = streams.filterKeys { !it.startsWith(OURS) }
        return (players.values.toList().takeLast(MOST_STREAMS) + listOfNotNull(players[song?.pkg])).map { it.session }.toSet()
    }

    // ---- the sound

    /** Several changes that come together are looked at once. */
    fun soon() {
        if (looking != null) return
        looking = scope.launch {
            looking = null // first: what the look itself stirs up is to be looked at as well
            refresh()
        }
    }

    private fun refresh() {
        val s = settings
        watch(s.on)
        val access = s.on && around.access()
        val active = Reach.atWork(s.on, otherApp, access, s.everywhere, inCar(androidAuto, bluetooth, s.car))
        work(active)

        val aim = aim(s)
        if (aim != aimed) {
            aimed = aim
            desk.aim(aim.chain, quick = comparing != null || drawing?.isActive == true)
        }
        desk.seat(if (active) seats() else emptySet(), s.simple)

        val playing = song
        val player = playing?.let { around.nameOf(it.pkg) }.orEmpty()
        val stream = playing?.let { streams[it.pkg] }
        val found = Reach.of(s.on, otherApp, access, access && around.sees(), active, playing, stream, stream?.let { desk.works(it.session) })
        val lasts = lasts(found)
        // A player announces its stream a moment after its song. Nobody is to read "can't reach" for that
        val reach = if (found == Reach.LOST && !lasts) Reach.FINDING else found
        shown.value = SoundState(
            ready = true, on = s.on, reach = reach,
            status = SoundWords.status(reach, player),
            help = if (reach == Reach.STARTING && !lasts) null else SoundWords.help(reach, player, playing?.playing == true, s.on && around.canSearch, bluetooth.firstOrNull()?.name),
            song = playing,
            sound = forNow?.name ?: if (playing == null) "" else SoundWords.sound(s.own, decision),
            why = forNow?.let { SoundWords.forNow(it.style, it.name) } ?: if (playing == null) "" else SoundWords.why(s.own, decision),
            // their own bars stay in sight under a mood's sound: a finger on one of them goes on from there
            bars = if (forNow != null && s.own) Aim(s.ownBars ?: Curve.FLAT, s.guard, own = true).bars else if (active || s.own) aim.bars else Curve.FLAT,
            guard = s.guard, own = s.own, kept = decision?.own == true, holds = !active || desk.holds,
            everywhere = s.everywhere, simple = s.simple, bluetooth = bluetooth.map { it.name }, car = carOf(bluetooth, s.car),
        )
    }

    /** Whether it has been so for a while. If not, it is looked at again when it has. */
    private fun lasts(now: Reach): Boolean {
        if (now != reached) {
            reached = now
            reachedAt = around.now()
            waiting?.cancel()
            if (now == Reach.LOST || now == Reach.STARTING) waiting = scope.launch {
                delay(PATIENCE_MS)
                soon()
            }
            if (now == Reach.TAKEN) around.askAgain() // it may be the AutoEQ app, installed or switched on without a word
        }
        return around.now() - reachedAt >= PATIENCE_MS
    }

    /** Switched on, it hears of the car, the players and the AutoEQ app. */
    private fun watch(on: Boolean) {
        if (on == (watching != null)) return
        if (on) {
            watching = scope.launch {
                while (true) {
                    try {
                        listen()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        around.log("watching stumbled: ${e.javaClass.simpleName}")
                    }
                    // Whoever no longer hears of the car must not go on as if it were still there
                    forgetAround()
                    soon()
                    delay(WATCH_AGAIN_MS)
                }
            }
            return
        }
        watching?.cancel()
        watching = null
        forgetAround()
    }

    /** Hears of the car, the players and the AutoEQ app. When one of them ends, all of it does. */
    private suspend fun listen() = coroutineScope {
        launch {
            around.androidAuto.collect {
                if (it && !androidAuto) around.askAgain() // AutoEQ may have been taken off the phone since the last drive
                androidAuto = it
                soon()
            }
        }
        launch { around.bluetooth.collect { bluetooth = it; soon() } }
        launch { around.streams.collect { streams = it; soon() } }
        launch { around.otherApp.collect { otherApp = it; soon() } }
    }

    private fun forgetAround() {
        androidAuto = false
        bluetooth = emptyList()
        streams = emptyMap()
        otherApp = null
    }

    /** In the car, it follows the song, and mends what has stopped. */
    private fun work(on: Boolean) {
        if (on == (working != null)) return
        around.log(if (on) "at work" else "at rest")
        if (on) {
            working = scope.launch {
                launch { around.song.collect(::songIs) }
                launch { beat() }
            }
            return
        }
        working?.cancel()
        working = null
        song = null
        undecided()
    }

    private suspend fun beat() {
        var beats = 0
        while (true) {
            delay(BEAT_MS)
            desk.mend()
            // Often while the stream is unknown, else now and then: some players open another without a word
            if (song?.let { streams[it.pkg]?.sure } != true || ++beats % 6 == 0) search()
            soon() // another equaliser may have come or gone without a word
        }
    }

    companion object {
        /** Ambiance's own apps: what they play is no music. */
        private const val OURS = "com.ambiance."
        private const val MOST_STREAMS = 6

        /** A song has to stay this long before it is asked about. */
        const val SETTLE_MS = 1_500L
        const val BEAT_MS = 5_000L
        const val PATIENCE_MS = 3_000L
        const val AGAIN_MS = 1_500L
        const val REST_MS = 400L
        const val COMPARE_MS = 60_000L
        const val SEARCH_AGAIN_MS = 3_000L
        const val WATCH_AGAIN_MS = 5_000L
    }
}
