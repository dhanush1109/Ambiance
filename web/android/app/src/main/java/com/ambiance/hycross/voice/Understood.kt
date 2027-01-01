package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.cabin.Scene

/*
 * What the words of a wish may lean on, and what comes out of them. No Android types here, nor in Understanding, Words
 * and Act: all of it runs on a plain JVM.
 */

/** What a phrase of the owner's own stands for ("Nani's house"); [say] is how they put it. */
data class Taught(val scene: Scene, val say: String? = null)

/** What the wish before this one did, as far as "a bit more" and "the back too" can build on it. */
data class Last(val colour: String? = null, val by: Int = 0, val part: Part? = null)

class WishContext(
    /** What the lights show now. */
    val now: Scene? = null,
    val last: Last = Last(),
    /** The owner's own looks: their names come before anything else a word may mean. */
    val saved: List<SavedLook> = emptyList(),
    /** By phrase, as [Understanding.normalise] leaves it. */
    val taught: Map<String, Taught> = emptyMap(),
)

/** One thing to do to the lights. [Act] does it. */
sealed interface Action {
    /** [of] is the colour or idea it was asked for by; null where another was kept out of it ("calm but not purple"). */
    data class Colour(val part: Part, val hex: String, val level: Int? = null, val of: String? = null) : Action

    /** [to] a level, or else [by] so many steps. */
    data class Bright(val part: Part, val by: Int = 0, val to: Int? = null) : Action

    data class Power(val on: Boolean) : Action

    /** One of the ready-made looks. */
    data class Mood(val id: String, val part: Part) : Action

    /** A mood of the whole cabin ([com.ambiance.hycross.cabin.CabinMood]). */
    data class Cabin(val id: String) : Action

    /** One of the owner's own looks. */
    data class Saved(val id: String) : Action

    /** A phrase the owner taught. */
    data class Take(val scene: Scene) : Action

    /** A ready-made look, whichever. */
    data class Surprise(val part: Part) : Action

    /** Moving light, or lights that listen ([Effect.LISTEN]). */
    data class Run(val effect: Effect) : Action

    data class Speed(val by: Int) : Action

    /** Whatever moves stands still again. */
    data object Still : Action

    data class Drift(val on: Boolean) : Action

    /** The lights follow the music. */
    data class Music(val on: Boolean) : Action

    data object Afterglow : Action

    data class Design(val id: String) : Action

    data class Theme(val id: String) : Action

    data object Undo : Action

    /** Out of a look that was named, known by its two colours: back to what there was before it. */
    data class Leave(val front: String, val feet: String) : Action {
        /** [now] is that look, however bright or fast. */
        fun isIt(now: Scene) = now.front.hex.equals(front, true) && now.feet.hex.equals(feet, true)

        /** [now] still has one of its colours. */
        fun isIn(now: Scene) = listOf(now.front.hex, now.feet.hex).any { it.equals(front, true) || it.equals(feet, true) }
    }

    /** Show what can be said. */
    data object Help : Action

    /** It was understood, and there is nothing to do. */
    data object None : Action
}

/** Something it may have been: what to do, and what to say of it. */
data class Choice(val did: List<Action>, val say: String)

/** What was made of a wish. From [Understanding.SURE] up it is done without asking; below that there may be [choices]. */
class Understood(val sure: Double, val did: List<Action>, val say: String, val text: String, val choices: List<Choice> = emptyList())

/** The parts it is made of. */
internal val Part.each get() = if (this == Part.ALL) listOf(Part.FRONT, Part.FEET) else listOf(this)
