package com.ambiance.hycross.ui.theme

import android.content.res.AssetManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Black and white only: every colour on the screen is the car's light. */
object Ink {
    val Black = Color(0xFF000000)
    /** 18.9:1 on black. */
    val High = Color(0xFFF5F5F7)
    /** 9.6:1 */
    val Mid = Color(0xFFB4B4BC)
    /** 5.6:1, the faintest that still carries words. */
    val Low = Color(0xFF8A8A93)
    val Hair = Color(0x1FFFFFFF)
    val Fill = Color(0x14FFFFFF)
    val FillStrong = Color(0x26FFFFFF)
    /** For what takes something away. 6.2:1 on black. */
    val Warn = Color(0xFFFF6B60)
}

/** One family, Inter, at the optical size of its use. */
class Type(private val assets: AssetManager) {
    @OptIn(ExperimentalTextApi::class)
    private fun face(weight: Int, opsz: Float) = Font(
        "fonts/Inter-Variable.ttf", assets, FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opsz)),
    )

    private val plain = FontFamily(face(400, 14f), face(500, 14f), face(600, 14f), face(700, 14f))
    private val display = FontFamily(face(500, 32f), face(600, 32f), face(700, 32f))

    private fun style(family: FontFamily, size: Int, line: Int, weight: Int, track: TextUnit) = TextStyle(
        fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = track, color = Ink.High,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    /** A screen's name. */
    val title = style(display, 32, 38, 700, (-0.024).em)
    /** A song, a look, the answer to a wish. */
    val large = style(display, 24, 30, 600, (-0.018).em)
    val head = style(plain, 17, 22, 600, (-0.012).em)
    val body = style(plain, 16, 22, 400, (-0.008).em)
    val label = style(plain, 15, 20, 500, (-0.006).em)
    val note = style(plain, 13, 18, 400, 0.em)
    val tab = style(plain, 11, 14, 600, 0.01.em)
}

val LocalType = staticCompositionLocalOf<Type> { error("no type") }

/**
 * For bars that keep their height: words grow with the phone's setting as far as they fit, 1.3 times. Everything that is
 * read rather than pressed grows all the way.
 */
@Composable
fun Bounded(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    if (d.fontScale <= MOST) content() else CompositionLocalProvider(LocalDensity provides Density(d.density, MOST), content = content)
}

private const val MOST = 1.3f

/**
 * How things move. Springs, so whatever is moving can be caught and turned round at any moment. With [still] nothing
 * moves: it is simply there ("remove animations" on the phone, "Less movement" here).
 */
object Motion {
    var still by mutableStateOf(false)

    private fun <T> moves(damping: Float, stiffness: Float): FiniteAnimationSpec<T> = if (still) snap() else spring(damping, stiffness)

    /** For what answers a finger: there at once, no swing. */
    fun <T> quick(): FiniteAnimationSpec<T> = moves(0.9f, 900f)
    /** For what comes and goes. */
    fun <T> smooth(): FiniteAnimationSpec<T> = moves(0.96f, 300f)
    /** For the car turning, and other things with weight. */
    fun <T> heavy(): FiniteAnimationSpec<T> = moves(0.86f, 110f)
    /** For what is thrown open: a little past, and back. */
    fun <T> lively(): FiniteAnimationSpec<T> = moves(0.68f, 420f)
    /** Light: quick off the mark, long to settle. */
    val Light = CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f)
}

/** The phone's "remove animations", or the switch in Settings: things change without moving. */
val LocalStill = staticCompositionLocalOf { false }
