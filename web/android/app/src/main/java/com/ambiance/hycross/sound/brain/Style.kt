package com.ambiance.hycross.sound.brain

import com.ambiance.hycross.sound.engine.Curve

/**
 * The kinds of sound a song can have. The bass itself is not decided here: [com.ambiance.hycross.sound.engine.BuzzGuard]
 * gives every song punch and takes it back from those that have too much. So a wrong guess is never a
 * loud mistake; it only changes how clear and bright the song is.
 *
 * The gains are for 31, 62, 125, 250, 500 Hz, 1, 2, 4, 8 and 16 kHz.
 */
enum class Style(val short: String, private val does: String, vararg gains: Number) {
    NEUTRAL("Balanced", "", -2, 0, 0, -1, 0, 0, 0, 0, 0, 0),
    FILM("Film song", "clear voice", -2, 0, 0, -1, 0, 1, 2, 1, 1, 1),
    POP("Pop", "lively", -2, 0, 1, -1, -1, 0, 1, 2, 2, 1),
    DANCE("Dance", "punchy", -2, 0, 1.5, -1, -1, 0, 1, 2, 2, 1),
    HIPHOP("Hip-hop", "deep and clear", -1, 1, 1.5, -1, -1, 0, 1, 1, 1, 0),
    EDM("Electronic", "punch and sparkle", -1, 1, 1.5, -1, -2, -1, 1, 2, 3, 2),
    ROCK("Rock", "clear guitars", -3, 0, 1, -2, -1, 1, 2, 1, 1, 1),
    CLASSICAL("Classical", "natural", -2, -1, -1.5, -1, 0, 1, 1, 1, 1, 1),
    ACOUSTIC("Acoustic", "close and clear", -3, -1, -1, -1, 0, 1, 2, 2, 1, 1),
    LOFI("Lo-fi", "soft", -2, 0, 0, -1, 0, 0, -1, -1, -2, -2),
    SPEECH("Talk", "clear words", -6, -5, -4, -2, 0, 2, 3, 2, 0, -1),
    ;

    /** The name, and in two or three words what it does. */
    val label: String get() = if (does.isEmpty()) short else "$short: $does"

    val curve: Curve = Curve.of(FloatArray(gains.size) { gains[it].toFloat() })

    companion object {
        fun named(name: String?): Style? = entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) }
    }
}

/** Where an answer came from, best first. */
enum class From(val label: String) {
    OWN("Your own"),
    TITLE("From the title"),
    GENRE("Looked up"),
    ARTIST("From the artist"),
    NOTHING("Not known yet"),
}

/** The sound for a song, and why. */
data class Decision(
    val style: Style,
    val from: From,
    /** With [From.OWN]: the bars as the owner set them. */
    val bars: Curve? = null,
) {
    val own: Boolean get() = from == From.OWN

    val curve: Curve get() = bars ?: style.curve
}
