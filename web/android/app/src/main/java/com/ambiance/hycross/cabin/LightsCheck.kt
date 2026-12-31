package com.ambiance.hycross.cabin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max

/**
 * Test my lights: the app does something plain to see, and asks whether it happened (web/src/services/lightsCheck.js).
 *
 * The lights never say whether they obeyed. A command can leave the phone, and even be answered, while the cabin stays as
 * it was. Only someone looking at it knows. When the first question is answered No, the next way of sending is tried, and
 * the one that worked is remembered for the whole app.
 */
class LightsCheck(private val cabin: CabinCore, private val ways: Ways) {

    interface Ways {
        fun another()
        fun remember()
        /** What the link has been through lately. Nothing personal. */
        fun report(): String
        /** The build and the phone, a line each. */
        fun about(): String
    }

    enum class End { OK, PARTLY, DARK, UNLINKED, STOPPED }

    /** What the screen shows: a question to answer, or how it ended. */
    data class Now(val step: Int = 0, val ask: String? = null, val end: End? = null, val report: String = "")

    private val shown = MutableStateFlow(Now())
    val now: StateFlow<Now> = shown.asStateFlow()
    private var answer: CompletableDeferred<Boolean?>? = null

    /** Yes, no, or null to stop. */
    fun answer(yes: Boolean?) { answer?.complete(yes) }

    private class Step(val ask: String, val fault: Boolean = true, val show: suspend () -> Unit)

    private fun paint(front: String, feet: String, level: Int = 9) = cabin.demonstrate(Light(front, level), Light(feet, level))

    /** One colour for each way of sending, so "is it blue now?" can only be about the last one. */
    private val colours = listOf("red" to "#ff0000", "blue" to "#0000ff", "green" to "#00ff00", "white" to "#ffffff")

    private val steps = listOf(
        Step("Is the front blue, and are the handles and feet green?") { paint("#0000ff", "#00ff00") },
        Step("Did they go dim, and then bright again?") {
            paint("#ff7a00", "#ff7a00", 1)
            delay(2_200)
            paint("#ff7a00", "#ff7a00", 9)
        },
        Step("Did they pulse evenly, about twice a second, while the colours changed?") {
            val hues = listOf("#ff0055", "#7a00ff", "#0077ff", "#00c896")
            for (beat in 0 until 14) {
                val at = beat / 4
                for (level in listOf(9, 7, 5, 4)) {
                    cabin.demonstrate(Light(hues[at % 4], level), Light(hues[(at + 1) % 4], max(1, level - 1)))
                    delay(125)
                }
            }
        },
        // not reacting to a clap is no fault: not every car's lights have a microphone
        Step("Clap your hands a few times. Do the lights react?", fault = false) { cabin.demonstrateListening() },
        Step("Clap again. Are they red now, and still?") { paint("#ff0000", "#ff0000") },
    )

    val count = steps.size + 1

    suspend fun run() {
        val answers = ArrayList<Pair<String, String>>()
        var faults = 0

        suspend fun ask(step: Int, question: String, show: suspend () -> Unit): Boolean? = coroutineScope {
            val wait = CompletableDeferred<Boolean?>()
            answer = wait
            shown.value = Now(step, question)
            val showing = launch { show() }
            val yes = wait.await()
            showing.cancel()
            answers += question to (if (yes == null) "stopped" else if (yes) "yes" else "no")
            yes
        }

        fun finish(end: End) {
            if (end != End.UNLINKED) cabin.endDemonstration()
            shown.value = Now(end = end, report = report(end, answers))
        }

        shown.value = Now(0, "Connecting to your lights")
        cabin.beginDemonstration()
        val linked = withTimeoutOrNull(LINK_MS) { cabin.state.map { it.link }.first { it == Link.ON } }
        if (linked == null) return finish(End.UNLINKED)
        delay(400) // whatever the link paints as it opens goes first

        var obeyed = false
        for ((i, c) in colours.withIndex()) {
            if (i > 0) ways.another()
            val yes = ask(1, if (i == 0) "Is the whole cabin ${c.first}?" else "Is it ${c.first} now?") { paint(c.second, c.second) } ?: return finish(End.STOPPED)
            if (yes) {
                ways.remember()
                obeyed = true
                break
            }
        }
        if (!obeyed) return finish(End.DARK)
        for ((i, s) in steps.withIndex()) {
            val yes = ask(i + 2, s.ask, s.show) ?: return finish(End.STOPPED)
            if (!yes && s.fault) faults++
        }
        finish(if (faults > 0) End.PARTLY else End.OK)
    }

    private fun report(end: End, answers: List<Pair<String, String>>): String = buildString {
        appendLine("Ambiance lights test: ${end.name.lowercase()}")
        appendLine(ways.about())
        appendLine()
        for ((q, a) in answers) appendLine(a.uppercase().padEnd(9) + q)
        appendLine()
        append(ways.report())
    }

    private companion object {
        const val LINK_MS = 25_000L
    }
}
