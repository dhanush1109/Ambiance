package com.ambiance.hycross.cabin

/** What the music makes the cabin show, as it is told: the screen moves with the same beats. */
data class MusicLight(val front: String, val feet: String, val frontLevel: Int, val feetLevel: Int) {

    /** With one more command of the music's ([frame], ASCII between < and >: web/src/protocol/frames.js). */
    fun after(frame: ByteArray): MusicLight {
        val s = String(frame, Charsets.US_ASCII).trim('<', '>')
        val colour = if (s.length == 8) "#" + s.substring(2).lowercase() else ""
        val level = s.lastOrNull()?.digitToIntOrNull() ?: 0
        return when {
            s.length == 8 && s.startsWith("06") -> copy(front = colour, feet = colour)
            s.length == 8 && s.startsWith("10") -> copy(front = colour)
            s.length == 8 && s.startsWith("09") -> copy(feet = colour)
            s.length == 6 && s.startsWith("02000") -> copy(frontLevel = level, feetLevel = level)
            s.length == 6 && s.startsWith("01010") -> copy(frontLevel = level)
            s.length == 6 && s.startsWith("01020") -> copy(feetLevel = level)
            else -> this
        }
    }
}
