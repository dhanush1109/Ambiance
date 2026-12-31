package com.ambiance.hycross.sound.engine

/**
 * Takes the sound from where it is to where it should be within a second, so that no change is heard as a
 * click or a jump. A new aim halfway starts from the sound as it is then.
 */
class Glide(start: Chain) {
    private var from = start
    private var to = start
    private var startedAt = 0L
    private var length = 0L

    val aim: Chain get() = to

    fun aim(target: Chain, now: Long, ms: Long = MS) {
        from = at(now)
        to = target
        startedAt = now
        length = ms
    }

    fun at(now: Long): Chain =
        if (length <= 0) to else Chain.between(from, to, (now - startedAt).toFloat() / length)

    fun done(now: Long): Boolean = length <= 0 || now - startedAt >= length

    companion object {
        const val MS = 1_000L
        const val QUICK_MS = 300L
        const val STEP_MS = 100L
    }
}
