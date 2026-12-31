package com.ambiance.hycross.ui.parts

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import kotlinx.coroutines.launch

/**
 * A pane that comes up from below with one matter on it. It follows the finger, and goes when it is thrown or pulled
 * down, when the screen beside it is touched, with Back, or with its own button.
 *
 * @param tall fills the screen to just under the clock, for much to scroll through
 * @param dim how much the screen behind steps back
 */
@Composable
fun Sheet(open: Boolean, title: String, close: () -> Unit, tall: Boolean = false, dim: Float = 0.5f, content: @Composable ColumnScope.() -> Unit) {
    var there by remember { mutableStateOf(open) }
    val at = remember { Animatable(1f) } // 0 up, 1 out of sight
    var high by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val still = LocalStill.current
    val shut = rememberUpdatedState(close)
    val up = rememberUpdatedState(open)
    val type = LocalType.current
    LaunchedEffect(open) {
        if (open) there = true
        if (still) at.animateTo(if (open) 0f else 1f, snap()) else at.animateTo(if (open) 0f else 1f, Motion.smooth())
        if (!open) there = false
    }
    if (!there) return
    BackHandler(open) { shut.value() }

    // one that is leaving is no longer held by a finger, or it would stay half way and cover the app
    fun drag(by: Float) { if (up.value && high > 0) scope.launch { at.snapTo((at.value + by / high).coerceIn(0f, 1f)) } }
    fun settle(speed: Float) {
        if (!up.value) return
        val away = at.value > 0.3f && speed > -200f || speed > 1_400f
        if (away) shut.value() else scope.launch { at.animateTo(0f, Motion.lively()) }
    }
    // a list pulled down at its top takes the sheet along
    val pull = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (at.value <= 0f || available.y >= 0f || at.isRunning) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (at.value <= 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Spacer(
            Modifier.fillMaxSize().graphicsLayer { alpha = 1f - at.value }.background(Color.Black.copy(alpha = dim))
                .pointerInput(Unit) { detectTapGestures { shut.value() } },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).then(if (tall) Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 10.dp) else Modifier)
                .graphicsLayer { translationY = at.value * (high + 40.dp.toPx()) }.onSizeChanged { high = it.height }.widthIn(max = 640.dp).fillMaxWidth()
                .then(if (tall) Modifier.fillMaxSize() else Modifier).semantics { paneTitle = title }.sheetGlass().nestedScroll(pull),
        ) {
            Column(
                Modifier.fillMaxWidth().draggable(rememberDraggableState(::drag), Orientation.Vertical, onDragStopped = { settle(it) }).padding(start = 22.dp, end = 12.dp),
            ) {
                Spacer(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(38.dp, 5.dp).drawBehind { drawRoundRect(Color.White.copy(alpha = 0.32f), cornerRadius = CornerRadius(size.height / 2)) },
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    BasicText(title, Modifier.weight(1f).semantics { heading() }, style = type.large, maxLines = 2)
                    Spacer(Modifier.width(12.dp))
                    val touch = LocalTouch.current
                    Box(
                        Modifier.press(give = 0.86f) { touch.tick(); shut.value() }.semantics { contentDescription = "Close" }.size(48.dp).padding(7.dp).drawBehind { drawCircle(Color.White.copy(alpha = 0.14f)) },
                        Alignment.Center,
                    ) { Glyph(Icon.Close, size = 16.dp, weight = 2.4f, colour = Ink.High) }
                }
            }
            content()
        }
    }
}

@Composable
private fun Modifier.sheetGlass(): Modifier = glass(34.dp, tint = 0.74f, blur = 30.dp)

/** What most sheets hold: a column that scrolls, clear of the keyboard and the phone's own bar. */
@Composable
fun ColumnScope.SheetBody(space: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val under = with(density) { WindowInsets.navigationBars.union(WindowInsets.ime).getBottom(this).toDp() }
    val scroll = rememberScrollState()
    Column(
        Modifier.weight(1f, fill = false).fillMaxWidth().fadeAbove(scroll).verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = under + 22.dp),
        Arrangement.spacedBy(space), content = content,
    )
}

/** What is scrolled away goes out softly rather than at a line. */
private fun Modifier.fadeAbove(scroll: ScrollState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val deep = minOf(scroll.value.toFloat(), 26.dp.toPx())
    if (deep > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, deep), size = Size(size.width, deep), blendMode = BlendMode.DstIn)
}
