package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * From what someone said to what the lights should do. English, Hindi and Hinglish, on the phone itself, with no model
 * and no internet: a vocabulary ([Words]) and a few rules about how people put such wishes.
 *
 * It would rather ask than guess. A word it does not know counts against the rest, so talk that only happens to have a
 * colour in it ("call my brother about the red car") does nothing.
 *
 * This is web/src/voice/understand.js, rule for rule and under the same names, because the car's screen is still the page
 * and must take the same words the same way: what changes here changes there. UnderstandingTest compares the two on some
 * thousands of wishes.
 *
 * Regular expressions are kept to what a plain JVM, Android and JavaScript read alike: on Android \w, \d and \b take in
 * Hindi letters and digits, elsewhere they do not.
 */
object Understanding {
    /** From here up it is done without asking; above [MAYBE] it is offered. */
    const val SURE = 0.6
    private const val MAYBE = 0.3

    // ------------------------------------------------------------------ text

    private val NO_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    /** Lower case, one way of writing each Hindi letter, no punctuation. */
    fun normalise(text: String): String {
        val s = StringBuilder()
        // composed or not, a letter with a nukta comes out of this as the letter and the nukta
        for (c in Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC)) when (c) {
            '\u093c', '\'', '\u2019', '`' -> {} // nukta, apostrophes
            '\u0901' -> s.append('\u0902') // chandrabindu, written either way
            in '\u0966'..'\u096f' -> s.append('0' + (c - '\u0966'))
            '%' -> s.append(" percent ")
            else -> s.append(c)
        }
        return s.replace(NO_WORD, " ").trim()
    }

    private fun isHindi(s: String) = s.any { it in '\u0900'..'\u097f' }

    // ------------------------------------------------------------ vocabulary

    /** What one word may mean: it may be several things, and the rest of the sentence decides. */
    private data class Senses(
        val saying: Saying? = null,
        val colour: String? = null,
        val idea: String? = null,
        val zone: Part? = null,
        val act: Verb? = null,
        val amount: Int? = null,
        val thing: Thing? = null,
        val design: String? = null,
        val theme: String? = null,
        val effect: String? = null,
        val flashing: Boolean = false,
        val not: Boolean = false,
        val and: Boolean = false,
        val also: Boolean = false,
        val more: Boolean = false,
        val half: Boolean = false,
        val unit: Boolean = false,
        val number: Double? = null,
        val mood: String? = null,
        val filler: Boolean = false,
        val saved: SavedLook? = null,
    )

    /** By phrase, in the order they are listed: of two that are equally near, the first is taken. */
    private val words: Map<String, Senses> by lazy { build() }
    private val longest by lazy { words.keys.maxOf { w -> w.count { it == ' ' } + 1 } }

    /** Reads the words in ahead of the first wish, which would wait a moment for them. Any thread. */
    fun prepare() {
        understand("purpel") // a word it does not know goes past all of them
    }

    /** Where a word is listed twice for the same kind of thing, the first stands. */
    private fun build(): Map<String, Senses> {
        val words = LinkedHashMap<String, Senses>()
        fun add(list: String, mean: Senses.() -> Senses) {
            for (w in list.split('|')) {
                val key = normalise(w)
                if (key.isNotEmpty()) words[key] = (words[key] ?: Senses()).mean()
            }
        }
        for ((id, v) in Words.SAYINGS) add(v) { copy(saying = saying ?: id) }
        for ((id, v) in Words.COLOURS) add(v.words) { copy(colour = colour ?: id) }
        for ((id, v) in Words.IDEAS) add(v.words) { copy(idea = idea ?: id) }
        for ((id, v) in Words.ZONES) add(v) { copy(zone = zone ?: id) }
        for ((id, v) in Words.ACTS) add(v) { copy(act = act ?: id) }
        for ((n, v) in Words.AMOUNTS) add(v) { copy(amount = amount ?: n) }
        for ((id, v) in Words.THINGS) add(v) { copy(thing = thing ?: id) }
        for ((id, v) in Words.DESIGNS) add(v) { copy(design = design ?: id) }
        for ((id, v) in Words.THEMES) add(v) { copy(theme = theme ?: id) }
        for ((id, v) in Words.EFFECTS) add(v.words) { copy(effect = effect ?: id) }
        add(Words.FLASHING) { copy(flashing = true) }
        add(Words.NOT) { copy(not = true) }
        add(Words.AND) { copy(and = true) }
        add("also | too | bhi | same | same to same | भी | वही") { copy(also = true) }
        add("more | aur | again | और | फिर से | phir se | even more") { copy(more = true) }
        add("half | aadha | aadhi | adha | medium | आधा | आधी | मीडियम") { copy(half = true) }
        add("percent | per cent | level | प्रतिशत | परसेंट | लेवल") { copy(unit = true) }
        val numbers = listOf(
            "zero | शून्य", "one | एक नंबर", "two | do number | दो नंबर", "three | teen | तीन", "four | chaar | char | चार",
            "five | paanch | panch | पांच", "six | chhe | chhah | छह | छः", "seven | saat | सात", "eight | aath | आठ", "nine | nau | नौ",
        )
        numbers.forEachIndexed { i, w -> add(w) { copy(number = number ?: i.toDouble()) } }
        val tens = listOf(
            100 to "hundred | sau | सौ", 50 to "fifty | pachas | पचास", 70 to "seventy", 80 to "eighty", 30 to "thirty", 20 to "twenty",
            10 to "ten | das | दस | टेन",
        )
        for ((n, w) in tens) add(w) { copy(number = number ?: n.toDouble()) }
        // not a name made of words that have a meaning here anyway ("Bright White"): see read
        for ((id, m) in Words.MOODS) if (!normalise(m.name).split(' ').all { it in words }) add(m.name) { copy(mood = mood ?: id) }
        for ((id, name) in Words.LOOKS) add(name) { copy(mood = mood ?: id) }
        add(Words.FILLER) { copy(filler = true) }
        // a mood by its first word alone, where that word means nothing else
        for ((id, m) in Words.MOODS) {
            val first = normalise(m.name).substringBefore(' ')
            if (first !in words) add(first) { copy(mood = id) }
        }
        return words
    }

    /** How many letters differ, up to [max] and one more for anything over it; two swapped neighbours count as one. */
    fun distance(a: String, b: String, max: Int = 2): Int {
        if (abs(a.length - b.length) > max) return max + 1
        var before: IntArray? = null
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (before != null && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) next[j] = min(next[j], before[j - 2] + 1)
            }
            if (next.min() > max) return max + 1 // it only grows from here
            before = row
            row = next
        }
        return min(row[b.length], max + 1)
    }

    /** The single words that mean something, Hindi script or not: what a word that is not known may be a slip for. */
    private val single by lazy {
        words.filter { (w, senses) -> ' ' !in w && !senses.filler && w.length >= 3 }.toList().groupBy { (w, _) -> isHindi(w) }
    }

    private val others by lazy { Words.OTHER.split('|').map(::normalise).toSet() }

    private class Near(val far: Int, val word: String, val senses: Senses)

    /** The nearest known single words to one that is not known. */
    private fun near(word: String, max: Int): List<Near> {
        if (max == 0 || word in others) return emptyList()
        val out = ArrayList<Near>()
        for ((w, senses) in single.getValue(isHindi(word))) {
            val d = distance(word, w, max)
            if (d <= max && d < w.length / 2.0) out += Near(d, w, senses)
        }
        return out.sortedWith(compareBy({ it.far }, { -it.word.length }))
    }

    /** How many letters may be wrong. Hindi letters carry their vowels, so its words are shorter than they sound. */
    private fun slack(word: String): Int {
        val n = if (isHindi(word)) word.length + 1 else word.length
        return if (n >= 9) 2 else if (n >= 5) 1 else 0
    }

    /** A word, or [n] of them that belong together. [unsure]: taken for the nearest one it knows. */
    private class Token(val senses: Senses, val text: String, val n: Int = 1, val unsure: Boolean = false, val unknown: Boolean = false) {
        val isContent: Boolean = senses.run {
            saying != null || colour != null || idea != null || zone != null || act != null || thing != null || effect != null ||
                flashing || mood != null || saved != null || design != null || theme != null
        }
    }

    private fun read(text: String, saved: List<SavedLook>): List<Token> {
        val own = saved.associateBy { normalise(it.name) } - ""
        val all = normalise(text).split(' ').filter { it.isNotEmpty() }
        val tokens = ArrayList<Token>()
        var i = 0
        while (i < all.size) {
            var hit: Token? = null
            for (n in min(max(longest, 6), all.size - i) downTo 1) {
                val phrase = all.subList(i, i + n).joinToString(" ")
                val senses = words[phrase]
                // the owner's own names for looks come before anything else they may mean
                if (phrase in own && !(n == 1 && senses?.filler == true)) hit = Token((senses ?: Senses()).copy(saved = own[phrase]), phrase, n)
                else if (senses != null) hit = Token(senses, phrase, n)
                if (hit != null) break
            }
            val word = all[i]
            if (hit == null && word.all { it in '0'..'9' }) hit = Token(Senses(number = word.toDouble()), word)
            if (hit == null) {
                val close = near(word, slack(word)).firstOrNull()
                hit = if (close != null) Token(close.senses, word, unsure = true) else Token(Senses(), word, unknown = true)
            }
            tokens += hit
            i += hit.n
        }
        // "bright white", and only small words beside it, is the look of that name; "bright white and blue" is two colours
        val rest = tokens.filter { !it.senses.filler && it.senses.act != Verb.ON }.joinToString(" ") { it.text }
        val named = if (rest in own || rest in words) null else Words.MOODS.entries.find { normalise(it.value.name) == rest }
        return if (named != null) listOf(Token(Senses(mood = named.key), rest, n = 2)) else tokens
    }

    // --------------------------------------------------------------- meaning

    /** The nearest level. A half goes up, as in JavaScript; kotlin.math.round would take it to the even one. */
    private fun clamp(n: Double) = n.coerceIn(0.0, 9.0).roundToInt()

    private enum class Scale { PERCENT, LEVEL }

    /** A look asked for by its name: one the owner saved, or a ready-made one. */
    private class Named(val saved: SavedLook?, val mood: String?)

    /** One wish of the several that may be in a sentence. */
    private class Clause {
        val zones = ArrayList<Part>()
        val colours = ArrayList<String>()
        val ideas = ArrayList<String>()
        val looks = ArrayList<Named>()
        val effects = ArrayList<String>()
        val things = ArrayList<Thing>()
        var act: Verb? = null
        var amount = 0
        var number: Double? = null
        var unit: Scale? = null
        /** It was said, before or after another unit: "level 10 percent". */
        var percent = false
        var half = false
        var more = false
        var also = false
        val notColours = ArrayList<String>()
        val notIdeas = ArrayList<String>()
        var notAct = false
        /** "No music": what was named is to end. */
        var refused = false
        /** [act] is how it is, and not how it should be. */
        var isSo = false
        /** It names moving light: an effect, an animation. */
        var moving = false
        /** "Party mode" is more than a light for a party. */
        var mode = false
        /** [number] is what something is to be set to. */
        var sets = false
        var flashing = false
        var saying: Saying? = null
        val designs = ArrayList<String>()
        val themes = ArrayList<String>()

        val isPainted get() = colours.isNotEmpty() || ideas.isNotEmpty()
        val hasWish get() = isPainted || looks.isNotEmpty() || effects.isNotEmpty() || act != null || saying != null || number != null || half
        val saysAnything
            get() = hasWish || zones.isNotEmpty() || things.isNotEmpty() || more || also || notColours.isNotEmpty() || notIdeas.isNotEmpty() ||
                notAct || flashing || designs.isNotEmpty() || themes.isNotEmpty() || amount != 0
    }

    private val HINDI_NOT = setOf("nahi", "nahin", "nai", "na", "naa", "mat", "ke alawa")
    /** These Hindi ones come before, too: "बिना लाल". */
    private val NOT_FIRST = setOf("mat", "मत", "बिना", "bina")
    private val PERCENT = listOf("perc", "per c", "प्रति", "पर")
    /** Told not to, these end. */
    private val SWITCHED = setOf(Thing.MUSIC, Thing.LISTEN, Thing.DRIFT, Thing.AFTERGLOW)

    /** How it is, and not how it should be: "light kam hai", "kam lag rahi hai" by what follows the word ... */
    private val IT_IS = Regex("^(?:(?:lag|aa|ho|लग|आ|हो) (?:raha|rahi|rahe|रहा|रही|रहे) )?(?:hai|hain|है|हैं)(?: |$)")
    /** ... and "the light is very dim" by what leads up to it. */
    private val IS_IT = Regex("(?:^| )(?:its|is|are)(?: (?:so|very|really|quite|still|a bit|a little))* (?:very )?(?:dark|dim|bright)$")
    private val MUCH = "bahut | bohot | zyada | jyada | बहुत | ज्यादा".split(" | ")
    /** What puts a number to use ("10 kar do", "set it to 4"), and what it may be the number of ("make it two colours"). */
    private val SETS = "set | make | put | kar | karo | kardo | karna | kijiye | rakho | rakh | कर | करो | करदो | करना | कीजिए | रखो | रख".split(" | ")
    private val COUNTED = "colour | colours | color | colors | tone | mood | mode | look | time | effect | effects | rang | रंग | कलर | मूड | मोड".split(" | ")
    private val MOVING = "effect | effects | animation | pattern | इफेक्ट | एनिमेशन".split(" | ")
    private val MODE = listOf("mode", "मोड")

    private fun clauses(tokens: List<Token>): MutableList<Clause> {
        val texts = tokens.map { it.text }
        fun itIs(i: Int) = IT_IS.containsMatchIn(texts.drop(i + 1).joinToString(" "))
        fun isSo(i: Int) = itIs(i) || IS_IT.containsMatchIn(texts.take(i + 1).joinToString(" "))
        // English puts "not" before, Hindi after: "not green", "हरा नहीं"
        val negated = HashSet<Int>()
        // "no music", "गाने के साथ मत चलाओ"
        val refused = HashSet<Int>()
        tokens.forEachIndexed { i, t ->
            if (!t.senses.not) return@forEachIndexed
            fun skip(from: Int, step: Int): Int {
                var k = from
                while (k in tokens.indices && !tokens[k].isContent && !tokens[k].senses.not) k += step
                return k
            }
            val after = skip(i + 1, 1)
            val beforeIt = skip(i - 1, -1)
            val hindi = isHindi(t.text) || t.text in HINDI_NOT
            val order = if (hindi && t.text !in NOT_FIRST) listOf(beforeIt, after) else listOf(after, beforeIt)
            for (k in order) {
                val s = tokens.getOrNull(k)?.senses ?: continue
                if (s.colour != null || s.idea != null || s.act != null || s.effect != null) negated += k
                else if (s.thing in SWITCHED || s.saying == Saying.MUSIC_ON || s.saying == Saying.SURPRISE) refused += k
                else continue
                break
            }
        }
        // "too blue", "bahut neela hai": there is more of it than they like
        tokens.forEachIndexed { i, t ->
            val much = texts.getOrNull(i - 1)
            if (t.senses.colour != null && (much == "too" || much in MUCH && itIs(i))) negated += i
        }

        val out = arrayListOf(Clause())
        fun next() {
            if (out.last().hasWish || out.last().zones.isNotEmpty()) out += Clause()
        }
        val wantsDesign = tokens.any { it.senses.thing == Thing.DESIGN || it.senses.thing == Thing.AFTERGLOW }
        val wantsTheme = tokens.any { it.senses.thing == Thing.THEME }
        // a look the owner called "Red" is that look, but not in "front red and handles green"
        val partOfMore = tokens.any { it.senses.zone != null } || tokens.count { it.senses.colour != null || it.senses.idea != null } > 1
        val countsLevels = tokens.any { it.senses.unit || it.senses.thing == Thing.BRIGHTNESS }

        tokens.forEachIndexed { i, t ->
            val s = t.senses
            var c = out.last()
            if (t.text in MOVING) c.moving = true
            if (t.text in MODE) c.mode = true
            when {
                s.and && !s.more -> if (c.hasWish) next()
                s.not -> {}
                wantsDesign && s.design != null -> c.designs += s.design
                wantsTheme && s.theme != null -> c.themes += s.theme
                s.saying != null -> {
                    if (c.hasWish) next()
                    c = out.last()
                    c.saying = s.saying
                    if (i in refused) c.refused = true
                }
                s.zone != null -> {
                    // "aage laal | peeche neela", but "laal aage" is one wish
                    if (c.zones.isNotEmpty() && c.hasWish) next()
                    c = out.last()
                    if (s.zone !in c.zones) c.zones += s.zone
                }
                s.saved != null && !(partOfMore && (s.colour != null || s.idea != null)) -> c.looks += Named(s.saved, null)
                s.mood != null -> c.looks += Named(null, s.mood)
                s.colour != null -> if (i in negated) c.notColours += s.colour else {
                    if (c.colours.isNotEmpty() && c.zones.isNotEmpty()) next()
                    out.last().colours += s.colour
                }
                // "bright" and "dark" and the like act on a colour or an idea beside them
                s.idea != null && !(s.act != null && i !in negated) -> if (i in negated) c.notIdeas += s.idea else c.ideas += s.idea
                s.effect != null -> if (i in negated) c.act = Verb.STOP else c.effects += s.effect
                s.flashing -> c.flashing = true
                s.act != null -> when {
                    i in negated -> c.notAct = true
                    c.act == null || c.act == Verb.ON || s.act == Verb.UNDO || s.act == Verb.OFF || s.act == Verb.MAX || s.act == Verb.MIN -> {
                        c.act = s.act
                        c.isSo = isSo(i)
                    }
                }
                s.thing != null -> {
                    c.things += s.thing
                    if (i in refused) c.refused = true
                }
                s.number != null && !(s.filler && !countsLevels) -> c.number = s.number
                s.unit -> {
                    val percent = PERCENT.any { it in t.text }
                    if (percent) c.percent = true
                    c.unit = c.unit ?: if (percent) Scale.PERCENT else Scale.LEVEL
                }
                s.half -> c.half = true
                s.also -> c.also = true
                s.more -> {
                    c.more = true
                    if (c.hasWish && c.act != Verb.UP && c.act != Verb.DOWN) next()
                }
                s.amount != null -> c.amount = max(c.amount, s.amount)
            }
        }
        // "10 kar do", "set it to 4", "aage 5 karo": how bright, when there is nothing else it could be the number of
        val sets = texts.any { it in SETS } && tokens.all { t -> t.senses.run { number != null || zone != null || (filler && t.text !in COUNTED) } }
        if (sets) for (c in out) c.sets = true
        return out.filterTo(ArrayList()) { it.saysAnything }
    }

    private class Hsl(val h: Int, val s: Double, val l: Double)

    private fun hsl(hex: String): Hsl {
        val rgb = if (HEX.matches(hex)) hex.takeLast(6).chunked(2).map { it.toInt(16) } else listOf(255, 138, 61)
        val (r, g, b) = rgb.map { it / 255.0 }
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val sixth = when {
            d == 0.0 -> 0.0
            max == r -> ((g - b) / d) % 6
            max == g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        val h = (sixth * 60).roundToInt()
        val l = (max + min) / 2
        val s = if (d != 0.0) d / (1 - abs(2 * l - 1)) else 0.0
        return Hsl(if (h < 0) h + 360 else h, s * 100, l * 100)
    }

    private val HEX = Regex("#?[0-9a-fA-F]{6}")

    private fun hex(h: Int, s: Double, l: Double): String {
        val a = s * min(l, 100 - l) / 10000
        fun part(n: Int): String {
            val k = (n + h / 30.0) % 12
            val c = l / 100 - a * max(-1.0, min(k - 3, min(9 - k, 1.0)))
            return (255 * c).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0')
        }
        return "#${part(0)}${part(8)}${part(4)}"
    }

    private fun hueGap(a: Int, b: Int) = (abs(a - b) % 360).let { min(it, 360 - it) }

    /** [hex] moved out of the way of [colour], far enough to be called something else. */
    private fun away(hex: String, colour: String): String {
        val it = hsl(hex)
        val bad = hsl(Words.COLOURS.getValue(colour).hex)
        if (it.s < 12 || hueGap(it.h, bad.h) >= 35) return hex
        val up = (it.h - bad.h + 540) % 360 - 180 >= 0
        return hex((bad.h + (if (up) 75 else -75) + 360) % 360, it.s, it.l)
    }

    private val Part.spoken get() = when (this) {
        Part.FRONT -> "front"
        Part.FEET -> "feet"
        Part.ALL -> "whole cabin"
    }

    private fun cap(s: String) = s.take(1).uppercase() + s.drop(1)

    private fun spoken(id: String) = when (id) {
        "warmwhite" -> "warm white"
        "sky" -> "sky blue"
        "navy" -> "dark blue"
        else -> id
    }

    private class Meant {
        val did = ArrayList<Action>()
        val say = ArrayList<String>()
        fun add(action: Action, words: String? = null) {
            did += action
            if (words != null) say += words
        }
    }

    /** A colour or an idea that was asked for. */
    private class Hue(val id: String, val idea: Words.Idea?) {
        val name = spoken(id)
        val front = idea?.front ?: Words.COLOURS.getValue(id).hex
    }

    private fun mean(list: MutableList<Clause>, ctx: WishContext): Meant {
        // "surprise me with something red" is no surprise
        if (list.any { it.isPainted || it.looks.isNotEmpty() }) list.removeAll { it.saying == Saying.SURPRISE && !it.isPainted && it.looks.isEmpty() }
        // two bare colours or ideas in one breath are for the two parts: "red and blue"
        val bare = list.filter { it.zones.isEmpty() && it.isPainted }
        if (bare.size > 1 && list.none { it.zones.isNotEmpty() && it.hasWish }) {
            for (c in bare.drop(1)) {
                bare[0].colours += c.colours
                bare[0].ideas += c.ideas
                bare[0].act = bare[0].act ?: c.act
                list -= c
            }
        } else if (bare.size == 1 && list.size > 1) {
            // "blue in front and green": the one left over is the other part's
            val used = list.filter { it !== bare[0] && it.isPainted }.flatMap { it.zones }
            if (used.size == 1 && used[0] != Part.ALL) bare[0].zones += if (used[0] == Part.FRONT) Part.FEET else Part.FRONT
        }
        return Meant().apply { for (c in list) mean(c, ctx, alone = list.size == 1) }
    }

    private fun Meant.mean(c: Clause, ctx: WishContext, alone: Boolean) {
        val zone = if (c.zones.size > 1) Part.ALL else c.zones.firstOrNull()
        val all = zone ?: Part.ALL
        val at = if (all == Part.ALL) "" else ", ${all.spoken}"
        val step = if (c.amount != 0) c.amount else 2
        val over = c.act == Verb.OFF || c.act == Verb.STOP
        fun music(on: Boolean) = add(Action.Music(on), if (on) "The lights follow the music" else "The lights are yours again")
        fun putOut() = if (all == Part.ALL) add(Action.Power(false), "Lights off") else add(Action.Bright(all, to = 0), "Off$at")

        when {
            c.notAct -> return add(Action.None, "Left as it is")
            c.act == Verb.HELP -> return add(Action.Help)
            c.act == Verb.UNDO -> return add(Action.Undo, "Back to the look before")
            c.flashing -> return add(Action.None, "No flashing by voice: not while someone may be driving")
            c.designs.isNotEmpty() -> return add(Action.Design(c.designs[0]), "Afterglow design changed")
            c.themes.isNotEmpty() -> return add(Action.Theme(c.themes[0]), "Afterglow theme changed")
            c.saying == Saying.MUSIC_ON -> return music(c.act != Verb.OFF && !c.refused)
            c.saying == Saying.DIMMER -> return add(Action.Bright(all, by = -3), "Dimmer$at")
            c.saying == Saying.BRIGHTER -> return add(Action.Bright(all, by = 3), "Brighter$at")
        }

        // "turn off the blue light", "party mode off": no wish for blue, nor for a party
        val one = alone && c.colours.size + c.ideas.size + c.looks.size == 1 && c.effects.isEmpty() && c.things.all { it == Thing.LIGHTS }
        if (one && c.act == Verb.OFF) {
            if (c.colours.isNotEmpty() || c.things.isNotEmpty()) return putOut()
            if (ctx.now?.power == false) return add(Action.None, "Left as it is") // dark already
            val look = c.looks.firstOrNull()
            val (front, feet) = when {
                look?.saved != null -> look.saved.run { front.hex to feet.hex }
                look?.mood != null -> Words.MOODS.getValue(look.mood).run { front to feet }
                else -> Words.IDEAS.getValue(c.ideas[0]).run { front to feet }
            }
            return add(Action.Leave(front.lowercase(), feet.lowercase()), "Back to the look before")
        }

        c.looks.firstOrNull()?.let {
            if (it.saved != null) add(Action.Saved(it.saved.id), it.saved.name)
            else if (it.mood != null) add(Action.Mood(it.mood, all), Words.MOODS.getValue(it.mood).name + at)
        }

        // colours and ideas, and what is not wanted
        val hues = c.colours.map { Hue(it, null) } + c.ideas.map { Hue(it, Words.IDEAS.getValue(it)) }
        val level = if (c.number != null || c.half) levelOf(c) else null
        // "party mode": all of the cabin, when nothing else is said of it
        if (c.mode && alone && c.ideas.size == 1 && hues.size == 1 && c.looks.isEmpty() && all == Part.ALL && level == null && c.notColours.isEmpty() &&
            c.notIdeas.isEmpty() && (c.act == null || c.act == Verb.ON) && c.things.isEmpty() && !c.more && !c.also && c.amount == 0
        ) Words.CABIN[c.ideas[0]]?.let { (id, name) -> return add(Action.Cabin(id), name) }
        if (hues.isNotEmpty()) {
            val louder = when (c.act) {
                Verb.UP, Verb.MAX -> 9
                Verb.DOWN -> 3
                Verb.MIN -> 1
                else -> null
            }
            fun tune(n: Int) = level ?: when (c.act) {
                Verb.MAX -> 9
                Verb.MIN -> 1
                Verb.UP -> min(9, n + 2)
                Verb.DOWN -> max(1, n - 2)
                else -> n
            }
            fun put(part: Part, hex: String, brightness: Int?, name: String?, of: String) =
                add(Action.Colour(part, c.notColours.fold(hex, ::away), brightness, of.takeIf { c.notColours.isEmpty() }), name)

            val a = hues[0]
            val b = hues.getOrNull(1)
            when {
                b != null -> {
                    // two at once: the front has the first, the handles and feet the second
                    put(Part.FRONT, a.front, a.idea?.let { tune(it.frontLevel) } ?: level ?: louder, "Front ${a.name}", a.id)
                    put(Part.FEET, b.front, b.idea?.let { tune(max(2, it.frontLevel - 2)) } ?: level ?: louder, "feet ${b.name}", b.id)
                }
                a.idea != null -> {
                    if (zone != Part.FEET) put(Part.FRONT, a.idea.front, tune(a.idea.frontLevel), cap(a.name) + at, a.id)
                    if (zone != Part.FRONT) put(Part.FEET, a.idea.feet, tune(a.idea.feetLevel), if (zone == Part.FEET) cap(a.name) + at else null, a.id)
                }
                else -> put(all, a.front, level ?: louder, cap(a.name) + at, a.id)
            }
            return
        }
        if (c.looks.isNotEmpty()) {
            if (c.act == Verb.UP) add(Action.Bright(all, by = step))
            if (c.act == Verb.DOWN) add(Action.Bright(all, by = -step))
            return
        }

        if (c.notColours.isNotEmpty() || c.notIdeas.isNotEmpty()) {
            val bad = c.notColours + c.notIdeas.filter { it in Words.COLOURS }
            var moved = false
            for (part in all.each) {
                val now = ctx.now?.light(part)?.hex ?: "#ffffff"
                val hex = bad.fold(now, ::away)
                if (hex == now) continue
                add(Action.Colour(part, hex))
                moved = true
            }
            if (moved) say += "Less ${spoken(bad[0])}"
            else add(Action.None, "There is no ${spoken(bad.firstOrNull() ?: "such colour")} now")
            return
        }

        if (c.effects.isNotEmpty()) {
            if (over) return add(Action.Still, "Still again")
            val e = Words.EFFECTS.getValue(c.effects[0])
            return add(Action.Run(Effect(e.family, e.index, cap(e.words.substringBefore('|').trim()))), cap(c.effects[0]))
        }
        val off = over || c.refused
        if (c.saying == Saying.SURPRISE) return if (c.refused) add(Action.None, "Left as it is") else add(Action.Surprise(all))
        if (Thing.DRIFT in c.things) return add(Action.Drift(!off), if (off) "Still again" else "Wandering")
        if (Thing.AFTERGLOW in c.things && !off) return add(Action.Afterglow, "Afterglow")
        if (Thing.MUSIC in c.things && c.act !in listOf(Verb.UP, Verb.DOWN, Verb.MAX, Verb.MIN)) return music(!off)
        if (Thing.LISTEN in c.things) return if (off) add(Action.Still, "Still again") else add(Action.Run(Effect.LISTEN), "The lights are listening")
        if (Thing.AFTERGLOW in c.things) return add(Action.None, "Left as it is") // it has a screen of its own to be closed on

        // "light kam hai": they would have it otherwise
        val act = if (!c.isSo) c.act else when (c.act) {
            Verb.UP -> Verb.DOWN
            Verb.DOWN, Verb.MIN -> Verb.UP
            else -> c.act
        }
        val pace = when {
            act == Verb.FASTER -> 1
            act == Verb.SLOWER -> -1
            Thing.SPEED !in c.things -> 0
            else -> when (act) {
                Verb.UP -> 1
                Verb.DOWN -> -1
                Verb.MAX -> 5
                Verb.MIN -> -5
                else -> 0
            }
        }
        when {
            // "effect band karo" is about the effect, not the light
            c.act == Verb.STOP || c.act == Verb.OFF && c.moving && zone == null && Thing.LIGHTS !in c.things -> return add(Action.Still, "Still again")
            c.act == Verb.OFF -> return putOut()
            pace != 0 -> return add(Action.Speed(if (c.amount == 4) pace * 2 else pace), if (pace > 0) "Faster" else "Slower")
            level != null && (c.unit != null || c.act != null || Thing.BRIGHTNESS in c.things || Thing.LIGHTS in c.things || c.half || c.sets) ->
                return add(Action.Bright(all, to = level), "Brightness $level$at")
            act == Verb.MAX -> return add(Action.Bright(all, to = 9), "Full brightness$at")
            act == Verb.MIN -> return add(Action.Bright(all, to = 1), "As dim as it goes$at")
            act == Verb.UP -> return add(Action.Bright(all, by = step), "Brighter$at")
            act == Verb.DOWN -> return add(Action.Bright(all, by = -step), "Dimmer$at")
            act == Verb.ON -> {
                // after "turn off the back lights" they have no brightness to come back with
                val dark = all.each.all { ctx.now?.light(it)?.level == 0 }
                add(Action.Power(true), if (dark) "Lights on$at" else "Lights on")
                if (dark) add(Action.Bright(all, to = 5))
                return
            }
        }

        // "a bit more", "the back too": more of what was just done
        val was = ctx.last
        if (zone != null && was.colour != null) return add(Action.Colour(zone, was.colour), "${cap(zone.spoken)} too")
        if ((c.more || c.amount != 0) && was.by != 0) {
            add(Action.Bright(zone ?: was.part ?: Part.ALL, by = was.by.sign * step), if (was.by > 0) "Brighter" else "Dimmer")
        }
    }

    /** A brightness the way people say one: "5", "level 7", "50 percent", "half". "10" is all of it, but not in "level 10 percent", nor in "dim it to 10". */
    private fun levelOf(c: Clause): Int {
        val n = c.number
        if (c.half || n == null) return 5
        val most = if (c.percent || c.act == Verb.DOWN && !c.isSo) 9 else 10
        if (c.unit == Scale.PERCENT || n > most) return clamp(min(100.0, n) / 100 * 9)
        return clamp(n)
    }

    // ------------------------------------------------------------- the whole

    private class One(val sure: Double, val did: List<Action>, val say: String, val text: String, val tokens: List<Token> = emptyList())

    private fun understandOne(text: String, ctx: WishContext): One {
        val key = normalise(text)
        if (key.isEmpty()) return One(0.0, emptyList(), "", text)
        ctx.taught[key]?.let { return One(1.0, listOf(Action.Take(it.scene)), it.say.orEmpty().ifEmpty { cap(text.trim()) }, text) }
        val tokens = read(text, ctx.saved)
        val known = tokens.filter { !it.unknown && !(it.senses.filler && !it.isContent) }
        val unknown = tokens.count { it.unknown }
        val meant = mean(clauses(tokens), ctx)
        val weight = known.fold(0.0) { n, t -> n + (if (t.unsure) 0.7 else 1.0) * (if (t.n > 1) 1.5 else 1.0) }
        // each word it has never heard counts as much as one it knows, and a little more
        val sure = if (meant.did.isEmpty()) 0.0 else weight / (weight + unknown * 1.2 + if (tokens.any { it.unsure }) 0.25 else 0.0)
        return One(sure, meant.did, meant.say.joinToString(" · "), text, tokens)
    }

    /** [heard] is what was said, or the recogniser's guesses at it, best first. */
    fun understand(heard: List<String>, ctx: WishContext = WishContext()): Understood {
        val guesses = heard.filter { it.isNotEmpty() }
        var best = One(0.0, emptyList(), "", guesses.firstOrNull().orEmpty())
        var rank = 0.0
        guesses.forEachIndexed { i, g ->
            val r = understandOne(g, ctx)
            val its = r.sure - i * 0.04 // a later guess has to make clearly more sense
            if (r.did.isNotEmpty() && its > rank) {
                best = r
                rank = its
            }
        }
        val choices = if (best.sure >= SURE) emptyList() else guessAt(if (best.did.isNotEmpty()) best else understandOne(guesses.firstOrNull().orEmpty(), ctx), ctx)
        return Understood(best.sure, best.did, best.say, best.text, choices)
    }

    fun understand(heard: String, ctx: WishContext = WishContext()): Understood = understand(listOf(heard), ctx)

    /** Up to three things it might have been. */
    private fun guessAt(r: One, ctx: WishContext): List<Choice> {
        val out = ArrayList<Choice>()
        fun offer(o: One) {
            if (o.did.isNotEmpty() && o.say.isNotEmpty() && out.none { it.say == o.say } && out.size < 3) out += Choice(o.did, o.say)
        }
        if (r.sure >= MAYBE && r.did.any { it != Action.None }) offer(r)
        // talk that has little to do with the lights gets no suggestions either
        val strange = r.tokens.filter { it.unknown }
        if (strange.size > 2 || strange.size > r.tokens.size / 2.0) return out
        for (t in strange.filter { it.text.length > 3 }) {
            for (n in near(t.text, if (t.text.length >= 7) 2 else 1).take(3)) offer(understandOne(n.word, ctx))
        }
        return out
    }

    /** What of [did] a next wish can build on ("a bit more", "the back too"). */
    fun remember(did: List<Action>): Last {
        val colour = did.filterIsInstance<Action.Colour>().lastOrNull()
        val bright = did.filterIsInstance<Action.Bright>().lastOrNull { it.by != 0 }
        return Last(colour?.hex, bright?.by ?: 0, bright?.part)
    }
}
