package com.ambiance.hycross.sound

import com.ambiance.hycross.sound.brain.Decision
import com.ambiance.hycross.sound.brain.From
import com.ambiance.hycross.sound.brain.Style

/** What a screen says about the car's sound, in everyday words. */
internal object SoundWords {
    /** Also shown by itself, on the car's screen: so it names no button. */
    fun status(reach: Reach, player: String): String = when (reach) {
        Reach.OFF -> "Switched off"
        Reach.OTHER_APP -> "The AutoEQ app takes care of it"
        Reach.NO_ACCESS -> "Needs access to see the song"
        Reach.STARTING -> "Starting"
        Reach.AWAY -> "Waiting for the car"
        Reach.QUIET -> "Ready. Play a song"
        Reach.WORKS -> "Working on $player"
        Reach.UNSURE -> "Probably working on $player"
        Reach.TAKEN -> "Another equaliser has taken over $player"
        Reach.FINDING -> "Finding $player"
        Reach.LOST -> "Can't reach $player"
    }

    /** What to do about it, or null when nothing is to be done. [canSearch]: the one-time step with a computer is done. */
    fun help(reach: Reach, player: String, playing: Boolean, canSearch: Boolean, bluetooth: String? = null): String? = when (reach) {
        Reach.OTHER_APP -> "Switch the AutoEQ app off, and Ambiance takes over."
        Reach.NO_ACCESS -> "Android calls it notification access. Ambiance reads no notifications."
        Reach.STARTING -> "If this stays, switch Ambiance's notification access off and on again."
        // whoever sits in a car that does not say it is one reads what to do; at home it is the headphones, and nothing is wrong
        Reach.AWAY -> if (bluetooth == null) "It starts by itself, with Android Auto or your car's Bluetooth." else "Is “$bluetooth” your car? Say so under More."
        Reach.UNSURE -> if (playing) "To make sure, open More and tap “Check that it works”." else null
        Reach.TAKEN -> "Switch the other equaliser off, for example the one in $player's own settings."
        Reach.LOST -> if (canSearch) "Start the song again. If that does not help, close $player fully and open it again."
        else "Close $player fully and open it again. Some players, YouTube for one, need a one-time step with a computer."
        else -> null
    }

    /** The sound in a word or two. */
    fun sound(own: Boolean, d: Decision?): String = if (own || d?.own == true) OWN else d?.style?.short.orEmpty()

    /** Why the song sounds as it does. Like [sound], nothing while that is being decided. */
    fun why(own: Boolean, d: Decision?): String = when {
        own -> "Your own bars, for every song"
        d == null -> ""
        d.own -> "Your own sound for this song"
        d.from == From.NOTHING -> d.style.label
        else -> "${d.style.label}. ${d.from.label}"
    }

    /** With a mood of the whole cabin. */
    fun forNow(style: Style, mood: String): String = "${style.label}. For “$mood”, until you choose another light or the drive is over"

    private const val OWN = "Your own"
}
