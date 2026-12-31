package com.ambiance.hycross.sound

import com.ambiance.hycross.afterglow.PlayerSounds
import com.ambiance.hycross.sound.brain.SongName
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Curve

/** The song now, as far as its sound depends on it. */
data class Song(val pkg: String, val title: String, val artist: String, val album: String, val playing: Boolean) {
    /** The same song as [other], whether it plays or not. */
    fun sameAs(other: Song?) = other != null && pkg == other.pkg && title == other.title && artist == other.artist

    internal val name: SongName get() = SongName(title, artist, album)
}

/** Whether Ambiance really changes what is heard. A screen says exactly this, never more. */
enum class Reach {
    /** Switched off. */
    OFF,

    /** The AutoEQ app is installed and switched on: it has the sound, and Ambiance stands back. */
    OTHER_APP,

    /** The owner has not let Ambiance see the song yet. */
    NO_ACCESS,

    /** It may, but Android has not started the part that sees it, or it is not known yet whether AutoEQ is on. */
    STARTING,

    /** Waiting for the car. */
    AWAY,

    /** In the car, and nothing plays. */
    QUIET,

    WORKS,

    /** The effect is on, but on a stream written down before Ambiance last started: it may be an old one. */
    UNSURE,

    /** Another equaliser has taken the stream over. */
    TAKEN,

    /** It has just begun to play: its stream is about to be known. */
    FINDING,

    /** The player's stream is not known, or takes no effect. */
    LOST,
    ;

    companion object {
        /**
         * Whether the sound is to be changed at all: only in the car, and only once the owner has given access. The guard
         * could do without the song's name, but then the car would be quieter while the screen says that nothing works.
         * @param otherApp null while that is not known: two effects on one stream would fight
         */
        fun atWork(on: Boolean, otherApp: Boolean?, access: Boolean, everywhere: Boolean, inCar: Boolean): Boolean =
            on && otherApp == false && access && (everywhere || inCar)

        /**
         * @param sees Android has the part running that sees the song
         * @param active what [atWork] says
         * @param works what the effect says: null when there is none
         */
        fun of(
            on: Boolean, otherApp: Boolean?, access: Boolean, sees: Boolean, active: Boolean,
            song: Song?, stream: PlayerSounds.Stream?, works: Boolean?,
        ): Reach = when {
            !on -> OFF
            otherApp == true -> OTHER_APP
            !access -> NO_ACCESS
            !sees || otherApp == null -> STARTING
            !active -> AWAY
            song == null -> QUIET
            // It opens its stream only as it begins to play
            !song.playing && (stream == null || works == null) -> QUIET
            stream == null || works == null -> LOST
            !works -> TAKEN
            stream.sure -> WORKS
            else -> UNSURE
        }
    }
}

/** A Bluetooth device the music can go to. [saysCar]: it says of itself that it is a car's. */
data class BluetoothOutput(val name: String, val saysCar: Boolean)

/** The Bluetooth device that is the car: the one the owner [marked] ("" for none). Never asked, the one that says so of itself. */
internal fun carOf(bluetooth: List<BluetoothOutput>, marked: String?): String? =
    (marked ?: bluetooth.firstOrNull { it.saysCar }?.name)?.ifEmpty { null }

/** Whether the music goes to the car. Everything else, earbuds above all, is to sound as it always did. */
internal fun inCar(androidAuto: Boolean, bluetooth: List<BluetoothOutput>, marked: String?): Boolean =
    androidAuto || carOf(bluetooth, marked).let { car -> bluetooth.any { it.name == car } }

/** All a screen shows of the car's sound ([CarSound.state]). */
data class SoundState(
    /** False until the settings have been read: nothing is to flash up before. */
    val ready: Boolean = false,
    /** The switch. */
    val on: Boolean = false,
    val reach: Reach = Reach.OFF,
    /** [reach] in one short line, such as "Working on Spotify". */
    val status: String = "",
    /** What to do about it, or null when nothing is to be done. */
    val help: String? = null,
    /** The song that is being shaped. Null outside the car as well: the song is not looked at there. */
    val song: Song? = null,
    /** Its sound in a word or two, "Rock" or "Your own". Empty while that is being decided. */
    val sound: String = "",
    /** What that does, and how it was found: "Rock: clear guitars. Looked up". Empty when [sound] is. */
    val why: String = "",
    /** What is heard, as ten bars show it; flat while nothing is changed. With [own], the owner's, heard or not. */
    val bars: Curve = Curve.FLAT,
    /** 1 more bass … 5 less buzz. */
    val guard: Int = BuzzGuard.START,
    /** The owner's own bars for every song, instead of a sound for each. */
    val own: Boolean = false,
    /** This song has a sound the owner made for it ([CarSound.keep]); [CarSound.forget] takes it away again. */
    val kept: Boolean = false,
    /** False: on this phone loud bass cannot be held back, only turned down. */
    val holds: Boolean = true,
    /** Also outside the car. */
    val everywhere: Boolean = false,
    /** The phone's plain equaliser is used ([CarSound.simple]). */
    val simple: Boolean = false,
    /** Bluetooth devices the music can go to now, while the sound is on: one of them may be the car. */
    val bluetooth: List<String> = emptyList(),
    /** The one that is the car: as the owner said ([CarSound.car]), or else as it says of itself. */
    val car: String? = null,
) {
    /** The effect is on the player's sound, whether it plays just now or waits. */
    val works: Boolean get() = reach == Reach.WORKS || reach == Reach.UNSURE

    /** ... and it plays: [CarSound.check] and [CarSound.compare] can be heard. */
    val audible: Boolean get() = works && song?.playing == true

    /** Switched on, and it has to stand back for the AutoEQ app ([CarSound.takeOver]). */
    val otherApp: Boolean get() = reach == Reach.OTHER_APP

    /** Switched on, and the owner has to let Ambiance see the song first (MusicSyncBridge.accessSettings). */
    val needsAccess: Boolean get() = reach == Reach.NO_ACCESS

    internal companion object {
        /** What the settings alone say, with nothing running. */
        fun resting(s: SoundSettings): SoundState {
            val reach = if (s.on) Reach.STARTING else Reach.OFF
            return SoundState(
                ready = true, on = s.on, reach = reach, status = SoundWords.status(reach, ""), guard = s.guard, own = s.own,
                bars = if (s.own) s.ownBars ?: Curve.FLAT else Curve.FLAT, everywhere = s.everywhere, simple = s.simple, car = carOf(emptyList(), s.car),
            )
        }
    }
}
