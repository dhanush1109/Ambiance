package com.ambiance.hycross.ui.music

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.afterglow.AfterglowActivity
import com.ambiance.hycross.afterglow.AfterglowDesigns
import com.ambiance.hycross.afterglow.AfterglowThemes
import com.ambiance.hycross.ui.light.PictureClock
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How Afterglow looks: what moves behind the words, and what the car's screen shows. */
data class Glow(val design: String, val theme: String) {
    val words: String get() = "${AfterglowDesigns.NAMES[AfterglowDesigns.IDS.indexOf(design)]}. In the car: ${AfterglowThemes.NAMES[AfterglowThemes.IDS.indexOf(theme)]}."

    companion object {
        fun of(ctx: Context) = Glow(AfterglowDesigns.chosen(ctx), AfterglowThemes.chosen(ctx))
    }
}

/** As it is chosen now, whoever chooses: this sheet, a spoken wish, Afterglow itself, the car's screen. */
@Composable
fun glow(): Glow {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Glow.of(ctx)) }
    DisposableEffect(ctx) {
        val store = PageStore.of(ctx)
        val heard = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == AfterglowDesigns.KEY || key == AfterglowThemes.KEY) now = Glow.of(ctx) }
        store.registerOnSharedPreferenceChangeListener(heard)
        now = Glow.of(ctx)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(heard) }
    }
    return now
}

private val DESIGNS = listOf(
    "Everything, in the song’s mood.", "Stage lights through the haze.", "Only the words, large, on a dark screen.",
    "Curtains of light.", "Lines of sound.", "A slow spiral of stars.",
)
private val THEMES = listOf(
    "The words of the song.", "Your speed, and the trip under it.", "Distance, time, average and top speed.", "The words, and your speed beneath.",
)

/** Two choices, each made by looking: small pictures that move as the real one does, in the light of the car. */
@Composable
fun ColumnScope.GlowBody(glow: Glow, lights: List<Color>) {
    val ctx = LocalContext.current
    val clock = remember { PictureClock() }
    clock.Run(!LocalStill.current)
    val measure = rememberTextMeasurer()
    val type = LocalType.current
    val a = lights.first()
    val b = lights.last()
    SheetBody(space = 24.dp) {
        val design = AfterglowDesigns.IDS.indexOf(glow.design)
        Choices("Behind the words", AfterglowDesigns.NAMES, DESIGNS, design, 3, 1.18f, { clock.touch(); AfterglowDesigns.choose(ctx, AfterglowDesigns.IDS[it]) }) { i ->
            design(AfterglowDesigns.IDS[i], clock.time, a, b)
        }
        val theme = AfterglowThemes.IDS.indexOf(glow.theme)
        Choices("On the car’s screen", AfterglowThemes.NAMES, THEMES, theme, 2, 1.72f, { clock.touch(); AfterglowThemes.choose(ctx, AfterglowThemes.IDS[it]) }) { i ->
            theme(AfterglowThemes.IDS[i], clock.time, a, b, measure, type.large)
        }
        BigButton("Open Afterglow", Modifier.fillMaxWidth()) { ctx.startActivity(Intent(ctx, AfterglowActivity::class.java)) }
    }
}

/** A row or two of pictures, and a word about the chosen one. */
@Composable
private fun Choices(
    title: String, names: List<String>, about: List<String>, chosen: Int, across: Int, shape: Float, choose: (Int) -> Unit, picture: DrawScope.(Int) -> Unit,
) {
    val type = LocalType.current
    val touch = LocalTouch.current
    Column {
        BasicText(title, Modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() }, style = type.head)
        for (row in names.indices.chunked(across)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                for (i in row) {
                    val on = i == chosen
                    val ring by animateFloatAsState(if (on) 1f else 0f, Motion.lively(), label = names[i])
                    val round = remember { Smooth(18.dp) }
                    Column(
                        Modifier.weight(1f).press(give = 0.95f) { touch.click(); choose(i) }.semantics { contentDescription = "${names[i]}. ${about[i]}"; selected = on },
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(shape).drawWithContent {
                                drawContent()
                                drawOutline(
                                    round.createOutline(size, layoutDirection, this), Color.White.copy(alpha = 0.10f + 0.90f * ring.coerceIn(0f, 1f)),
                                    style = Stroke((1f + 1.5f * ring.coerceIn(0f, 1.2f)).dp.toPx()),
                                )
                            }.clip(round).background(Color(0xFF060608)).drawBehind { picture(i) },
                        ) {
                            if (ring > 0.01f) Box(
                                Modifier.align(Alignment.TopStart).padding(7.dp).size(22.dp).graphicsLayer { scaleX = ring; scaleY = ring }.drawBehind { drawCircle(Color.White) }, Alignment.Center,
                            ) { Glyph(Icon.Check, size = 14.dp, colour = Color.Black, weight = 2.8f) }
                        }
                        Spacer(Modifier.height(6.dp))
                        BasicText(names[i], Modifier.fillMaxWidth(), style = type.note.copy(color = Ink.High, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        AnimatedContent(about[chosen], label = title, transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) }) {
            BasicText(it, Modifier.fillMaxWidth(), style = type.note.copy(color = Ink.Mid, textAlign = TextAlign.Center))
        }
    }
}

// ---------------------------------------------------------------- pictures --

private fun part(x: Float) = x - kotlin.math.floor(x)

/** Lines of a song: the one that is sung fills as it goes. */
private fun DrawScope.words(y: Float, t: Float, large: Boolean = false) {
    val high = if (large) 6.5.dp.toPx() else 3.dp.toPx()
    val gap = high * 2.6f
    val wide = if (large) floatArrayOf(0.70f, 0.52f) else floatArrayOf(0.34f, 0.58f, 0.42f)
    val sung = if (large) 0 else 1
    wide.forEachIndexed { i, w ->
        val x = size.width * (1 - w) / 2
        val at = size.height * y + (i - (wide.size - 1) / 2f) * gap - high / 2
        fun bar(to: Float, alpha: Float) = drawRoundRect(Color.White.copy(alpha = alpha), Offset(x, at), Size(size.width * w * to, high), CornerRadius(high / 2))
        bar(1f, if (i == sung) 0.42f else 0.20f)
        if (i == sung) bar((part(t * 0.21f) * 1.25f).coerceIn(0.12f, 1f), 1f)
    }
}

/** The room's two lights. */
private fun DrawScope.room(a: Color, b: Color, much: Float) {
    drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.62f * much), Color.Transparent), Offset(size.width * 0.18f, size.height * 0.2f), size.width * 0.75f))
    drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.62f * much), Color.Transparent), Offset(size.width * 0.86f, size.height * 0.88f), size.width * 0.75f), blendMode = BlendMode.Plus)
}

private fun DrawScope.design(id: String, t: Float, a: Color, b: Color) {
    val w = size.width
    val h = size.height
    when (id) {
        AfterglowDesigns.ALL -> {
            room(a, b, 1f)
            for (i in 0 until 18) {
                val up = part(i * 0.371f + t * (0.05f + 0.012f * (i % 5)))
                val x = part(i * 0.618f) + 0.03f * sin(t + i)
                drawCircle(lerp(if (i % 2 == 0) a else b, Color.White, 0.55f), (0.8f + 0.5f * (i % 3)).dp.toPx(), Offset(x * w, (1 - up) * h), alpha = sin(up * PI.toFloat()) * 0.9f)
            }
            words(0.5f, t)
        }
        AfterglowDesigns.GLOW -> {
            room(a, b, 0.35f)
            for (i in 0 until 4) {
                val x = w * (0.14f + 0.24f * i)
                val lean = 0.34f * sin(t * 0.55f + i * 1.7f)
                val foot = x + lean * h * 1.5f
                val beam = Path().apply { moveTo(x - w * 0.012f, 0f); lineTo(x + w * 0.012f, 0f); lineTo(foot + w * 0.13f, h); lineTo(foot - w * 0.13f, h); close() }
                drawPath(beam, Brush.verticalGradient(listOf((if (i % 2 == 0) a else b).copy(alpha = 0.72f), Color.Transparent)), blendMode = BlendMode.Plus)
            }
            words(0.56f, t)
        }
        AfterglowDesigns.WORDS -> words(0.5f, t, large = true)
        AfterglowDesigns.AURORA -> {
            for (i in 0 until 3) {
                val curtain = Path()
                val top = { x: Float -> h * (0.24f + 0.13f * i) + h * 0.10f * sin(x / w * 5.2f + t * (0.5f + 0.14f * i) + i * 2.1f) + h * 0.05f * sin(x / w * 11f - t * 0.4f) }
                curtain.moveTo(0f, top(0f))
                for (s in 1..24) curtain.lineTo(w * s / 24, top(w * s / 24))
                curtain.lineTo(w, h)
                curtain.lineTo(0f, h)
                curtain.close()
                drawPath(curtain, Brush.verticalGradient(listOf(lerp(a, b, i / 2f).copy(alpha = 0.62f), Color.Transparent), h * (0.14f + 0.13f * i), h * (0.72f + 0.14f * i)), blendMode = BlendMode.Plus)
            }
            words(0.6f, t)
        }
        AfterglowDesigns.WAVES -> {
            room(a, b, 0.28f)
            for (i in 0 until 3) {
                val line = Path()
                for (s in 0..36) {
                    val x = s / 36f
                    val y = h * 0.76f + h * (0.13f - 0.03f * i) * sin(x * PI.toFloat()) * sin(x * (7f + 2f * i) + t * (1.3f + 0.3f * i) + i)
                    if (s == 0) line.moveTo(0f, y) else line.lineTo(x * w, y)
                }
                drawPath(line, lerp(lerp(a, b, i / 2f), Color.White, 0.25f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            }
            words(0.36f, t)
        }
        AfterglowDesigns.GALAXY -> {
            val c = center
            drawRect(Brush.radialGradient(listOf(lerp(a, Color.White, 0.5f).copy(alpha = 0.75f), a.copy(alpha = 0.22f), Color.Transparent), c, h * 0.46f))
            for (k in 0 until 84) {
                val far = k / 84f
                val turn = far * 5.6f + (k % 2) * PI.toFloat() + t * 0.22f + 0.5f * part(k * 0.618f)
                val r = far * w * 0.47f
                drawCircle(
                    lerp(lerp(a, b, far), Color.White, 0.35f), (0.65f + 0.5f * part(k * 0.377f)).dp.toPx(), c + Offset(cos(turn) * r, sin(turn) * r * 0.62f), alpha = 1f - 0.65f * far,
                )
            }
        }
    }
}

private fun DrawScope.theme(id: String, t: Float, a: Color, b: Color, measure: TextMeasurer, type: TextStyle) {
    val w = size.width
    val h = size.height
    room(a, b, 0.8f)
    fun say(text: String, x: Float, y: Float, high: Float, alpha: Float = 1f) {
        val l = measure.measure(text, type.copy(fontSize = (high * h).toSp(), lineHeight = (high * h * 1.1f).toSp(), color = Color.White.copy(alpha = alpha)), maxLines = 1)
        drawText(l, topLeft = Offset(w * x - l.size.width / 2f, h * y - l.size.height / 2f))
    }
    val speed = 62 + 4 * sin(t * 0.5f)
    when (id) {
        "music" -> words(0.5f, t)
        "speed" -> {
            val r = h * 0.31f
            val at = Offset(w * 0.5f - r, h * 0.44f - r)
            val line = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Color.White.copy(alpha = 0.2f), 150f, 240f, false, at, Size(2 * r, 2 * r), style = line)
            drawArc(Color.White, 150f, 240f * speed / 120f, false, at, Size(2 * r, 2 * r), style = line)
            say("${speed.roundToInt()}", 0.5f, 0.44f, 0.24f)
            say("12.4 km     18 min", 0.5f, 0.86f, 0.095f, 0.75f)
        }
        "trip" -> listOf("12.4" to "km", "18" to "min", "42" to "km/h").forEachIndexed { i, (n, unit) ->
            say(n, 0.2f + 0.3f * i, 0.46f, 0.21f)
            say(unit, 0.2f + 0.3f * i, 0.67f, 0.10f, 0.7f)
        }
        "mix" -> {
            words(0.36f, t)
            say("${speed.roundToInt()}", 0.46f, 0.76f, 0.22f)
            say("km/h", 0.64f, 0.785f, 0.10f, 0.7f)
        }
    }
}
