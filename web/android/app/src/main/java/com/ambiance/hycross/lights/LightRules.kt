package com.ambiance.hycross.lights

/*
 * The rules of the light link, free of Android types so they run on a plain JVM (LightRulesTest):
 * what each command is, which waiting ones a newer one replaces, what the lights show by now, and
 * when to try the controller again. LightsLink does the Bluetooth.
 */

/** What a command changes. Type A commands are ASCII in < >; see PROTOCOL.md. */
enum class Kind { POWER, MIC, MODE, COLOUR_ALL, COLOUR_FRONT, COLOUR_REAR, BRIGHT_ALL, BRIGHT_FRONT, BRIGHT_REAR, SPEED_RGB, SPEED_SYMPHONY }

object LightRules {
    /**
     * The kind of [frame], or null for anything Ambiance never sends. The factory page's commands
     * (LED counts, wiring, reset) look much like these and could undo the installer's setup, so the
     * link takes nothing it does not know.
     */
    fun kindOf(frame: ByteArray): Kind? {
        val s = String(frame, Charsets.US_ASCII)
        if (s.length < 5 || s.first() != '<' || s.last() != '>') return null
        val body = s.substring(1, s.length - 1)
        return when {
            body == "0701" || body == "0700" -> Kind.POWER
            body == "040501" || body == "040500" -> Kind.MIC
            body.length == 6 && body.startsWith("04") -> Kind.MODE
            body.length == 6 && body.startsWith("28") -> Kind.MODE
            COLOUR.matches(body) -> when (body.substring(0, 2)) {
                "06" -> Kind.COLOUR_ALL
                "10" -> Kind.COLOUR_FRONT
                else -> Kind.COLOUR_REAR
            }
            BRIGHT.matches(body) -> when (body.substring(0, 4)) {
                "0200" -> Kind.BRIGHT_ALL
                "0101" -> Kind.BRIGHT_FRONT
                else -> Kind.BRIGHT_REAR
            }
            SPEED.matches(body) -> if (body[0] == '3') Kind.SPEED_RGB else Kind.SPEED_SYMPHONY
            else -> null
        }
    }

    private val COLOUR = Regex("(06|09|10)[0-9a-fA-F]{6}")
    private val BRIGHT = Regex("(02000|01010|01020)[0-9]")
    private val SPEED = Regex("(3e0|0b0)[0-9a]")

    fun on(frame: ByteArray): Boolean = frame[frame.size - 2] == '1'.code.toByte()

    fun isColour(k: Kind) = k == Kind.COLOUR_ALL || k == Kind.COLOUR_FRONT || k == Kind.COLOUR_REAR
}

/**
 * The commands waiting to go: the newest of each kind, in an order that ends with the lights showing
 * what was asked for last. A colour ends an effect, so an effect waiting before it is dropped; one
 * asked for after it goes after it. A command for the whole cabin replaces those for its parts.
 */
class SendQueue {
    private val waiting = LinkedHashMap<Kind, ByteArray>()

    val size get() = waiting.size

    fun put(kind: Kind, frame: ByteArray) {
        when (kind) {
            Kind.POWER -> {
                waiting.remove(kind)
                if (LightRules.on(frame)) return first(kind, frame)
            }
            Kind.MIC, Kind.MODE -> {
                waiting.remove(Kind.MODE)
                waiting.remove(Kind.MIC)
            }
            Kind.COLOUR_ALL -> {
                waiting.remove(Kind.COLOUR_FRONT)
                waiting.remove(Kind.COLOUR_REAR)
                endEffect()
            }
            Kind.COLOUR_FRONT, Kind.COLOUR_REAR -> endEffect()
            Kind.BRIGHT_ALL -> {
                waiting.remove(Kind.BRIGHT_FRONT)
                waiting.remove(Kind.BRIGHT_REAR)
            }
            else -> {}
        }
        // a kind already waiting keeps its place, so a steady stream of one never holds up the others
        waiting[kind] = frame
    }

    /** Ahead of everything but the power. */
    fun putFirst(kind: Kind, frame: ByteArray) {
        val power = waiting.remove(Kind.POWER)
        first(kind, frame)
        if (power != null && LightRules.on(power)) first(Kind.POWER, power) else if (power != null) waiting[Kind.POWER] = power
    }

    /** One that did not go: back to the front, unless a newer one of its kind has come. */
    fun putBack(kind: Kind, frame: ByteArray) {
        if (!waiting.containsKey(kind)) first(kind, frame)
    }

    fun poll(): Pair<Kind, ByteArray>? {
        val it = waiting.entries.iterator()
        if (!it.hasNext()) return null
        val next = it.next().toPair()
        it.remove()
        return next
    }

    fun peek(): Kind? = waiting.keys.firstOrNull()

    fun forget(vararg kinds: Kind) = kinds.forEach(waiting::remove)

    fun clear() = waiting.clear()

    private fun endEffect() {
        waiting.remove(Kind.MODE)
        waiting[Kind.MIC]?.let { if (LightRules.on(it)) waiting.remove(Kind.MIC) }
    }

    private fun first(kind: Kind, frame: ByteArray) {
        val rest = LinkedHashMap(waiting)
        rest.remove(kind)
        waiting.clear()
        waiting[kind] = frame
        waiting.putAll(rest)
    }
}

/**
 * What the lights were last told, so a link that comes back after a drop (the controller lost its
 * power as the engine started) can say it all again.
 */
class Shown {
    private val told = LinkedHashMap<Kind, ByteArray>()

    fun note(kind: Kind, frame: ByteArray) {
        when (kind) {
            Kind.COLOUR_ALL -> { told.remove(Kind.COLOUR_FRONT); told.remove(Kind.COLOUR_REAR); endEffect() }
            Kind.COLOUR_FRONT, Kind.COLOUR_REAR -> endEffect()
            Kind.BRIGHT_ALL -> { told.remove(Kind.BRIGHT_FRONT); told.remove(Kind.BRIGHT_REAR) }
            Kind.MODE -> told.remove(Kind.MIC)
            Kind.MIC -> {
                told.remove(Kind.MODE)
                if (!LightRules.on(frame)) { told.remove(Kind.MIC); return }
            }
            else -> {}
        }
        told.remove(kind)
        told[kind] = frame
    }

    fun effect(): Kind? = when {
        told.containsKey(Kind.MIC) -> Kind.MIC
        told.containsKey(Kind.MODE) -> Kind.MODE
        else -> null
    }

    /** Everything, in order; only "off" when they were switched off. Empty when nothing was told yet. */
    fun again(): List<Pair<Kind, ByteArray>> {
        val power = told[Kind.POWER]
        if (power != null && !LightRules.on(power)) return listOf(Kind.POWER to power)
        val out = ArrayList<Pair<Kind, ByteArray>>()
        fun add(k: Kind) { told[k]?.let { out += k to it } }
        add(Kind.POWER)
        add(Kind.COLOUR_ALL); add(Kind.COLOUR_FRONT); add(Kind.COLOUR_REAR)
        add(Kind.BRIGHT_ALL); add(Kind.BRIGHT_FRONT); add(Kind.BRIGHT_REAR)
        add(Kind.MODE); add(Kind.MIC)
        add(Kind.SPEED_RGB); add(Kind.SPEED_SYMPHONY)
        return out
    }

    private fun endEffect() {
        told.remove(Kind.MODE)
        told.remove(Kind.MIC)
    }
}

/**
 * A controller that never answers may miss a command, and nothing tells: two that travel in the same meeting of the
 * radios arrive on each other's heels. After a run of them the colours and levels it ended with are said once more. Only
 * once, not over a running effect (a colour would end it), and what was already a repeat is not repeated.
 */
class Repeat {
    private val said = LinkedHashMap<Kind, ByteArray>()
    private val repeats = ArrayList<ByteArray>()
    private var effect = false

    fun sent(kind: Kind, frame: ByteArray) {
        if (repeats.removeAll { it === frame }) return
        when (kind) {
            Kind.MODE -> effect = true
            Kind.MIC -> effect = LightRules.on(frame)
            Kind.COLOUR_ALL, Kind.COLOUR_FRONT, Kind.COLOUR_REAR -> { effect = false; again(kind, frame) }
            Kind.POWER, Kind.BRIGHT_ALL, Kind.BRIGHT_FRONT, Kind.BRIGHT_REAR -> again(kind, frame)
            else -> {}
        }
    }

    private fun again(kind: Kind, frame: ByteArray) {
        // one for the whole cabin stands for the two before it
        if (kind == Kind.COLOUR_ALL) { said.remove(Kind.COLOUR_FRONT); said.remove(Kind.COLOUR_REAR) }
        if (kind == Kind.BRIGHT_ALL) { said.remove(Kind.BRIGHT_FRONT); said.remove(Kind.BRIGHT_REAR) }
        said.remove(kind) // in the order they were last said
        said[kind] = frame
    }

    /** What to say once more, in order; none when there is nothing, or an effect runs. */
    fun take(): List<Pair<Kind, ByteArray>> {
        val out = if (effect) emptyList() else said.map { (k, f) -> k to f.copyOf() }
        said.clear()
        repeats.clear()
        out.mapTo(repeats) { it.second }
        return out
    }

    fun clear() {
        said.clear()
        repeats.clear()
    }
}

/**
 * When to try again. Quick at first (the controller starts a moment after the car), then slower so an
 * empty garage costs the phone little. Later every other try is a standing request: Android waits for
 * the controller itself, for next to nothing, and links the moment it appears. Not every phone
 * honours one, hence every other.
 */
class RetryPlan {
    var fails = 0
        private set

    fun reset() { fails = 0 }

    /** One more failed: how long to wait before the next. */
    fun failed(): Long = WAIT_MS[minOf(fails++, WAIT_MS.size - 1)]

    val patient: Boolean get() = fails > WAIT_MS.size && fails % 2 == 0

    /** This try should look for the controller first: Android then knows how to address it, and we know whether it is there. */
    val scanFirst: Boolean get() = !patient && (fails == 2 || (fails > 2 && fails % 5 == 0))

    companion object {
        val WAIT_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000)
    }
}

/**
 * Tells one drive from the next. A drive ends when the lights have not been linked for [SAME_MS]: a fuel
 * stop is the same drive. The link also closes on purpose, though, as soon as no screen and no music needs
 * it, and an hour of Maps is no new drive: while Android Auto stays connected, it is the one it was.
 */
class Drive {
    private var inCar = false
    private var linkedHere = false // since Android Auto connected

    /** Android Auto connected or went. True when the time is to be written down: the drive lasted until now. */
    fun car(here: Boolean, linked: Boolean): Boolean {
        if (here == inCar) return false
        val lasted = inCar && linkedHere
        inCar = here
        linkedHere = here && linked
        return lasted
    }

    /** The lights are linked, last until [lastLinkedAt]: whether that begins a new drive. */
    fun linked(lastLinkedAt: Long, now: Long): Boolean {
        val same = inCar && linkedHere
        linkedHere = inCar
        return !same && isNew(lastLinkedAt, now)
    }

    /** Still the drive the lights were linked in, linked just now or not. */
    val going: Boolean get() = inCar && linkedHere

    companion object {
        const val SAME_MS = 20 * 60_000L

        /** [lastLinkedAt] and [now] are wall-clock times; 0 or a clock set back counts as a new drive. */
        fun isNew(lastLinkedAt: Long, now: Long) = lastLinkedAt <= 0L || now < lastLinkedAt || now - lastLinkedAt > SAME_MS
    }
}
