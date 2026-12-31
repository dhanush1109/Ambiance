package com.ambiance.hycross.ui.voice

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.glass.takesTouches
import com.ambiance.hycross.ui.light.slowness
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.stage.Field
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.voice.Languages
import com.ambiance.hycross.voice.VoiceSession
import com.ambiance.hycross.voice.VoiceState
import com.ambiance.hycross.voice.VoiceState.Phase
import com.ambiance.hycross.voice.VoiceState.Trouble
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val EXAMPLES = listOf("Make it blue", "Aage laal, neeche neela", "Thoda kam karo", "Something romantic", "Sunset by the sea", "Follow the music", "Not green", "Go back")

private fun said(t: Trouble?): Pair<String, String> = when (t) {
    Trouble.PERMISSION -> "Ambiance needs the microphone" to "Allow it, and speak to your lights."
    Trouble.MICROPHONE -> "The microphone is busy" to "Another app or a call has it. Try again in a moment."
    Trouble.NOTHING -> "I didn’t hear anything" to "Tap the microphone, and speak within a few seconds."
    Trouble.LANGUAGE -> "One download first" to "Your phone fetches it once, on Wi-Fi. After that you can speak without internet."
    Trouble.UNSUPPORTED -> "This phone cannot listen without internet" to "You can still type what you want."
    else -> "That did not work" to "Tap the microphone and try again."
}

/** What is said to the lights, and what they made of it. [colours]: the car's light, which the voice moves. */
@Composable
fun ColumnScope.VoiceBody(s: VoiceState, session: VoiceSession, colours: List<Color>, allow: () -> Unit) {
    val type = LocalType.current
    val busy = s.phase == Phase.LISTENING || s.phase == Phase.THINKING
    var typing by remember { mutableStateOf(false) }
    SheetBody(14.dp) {
        AnimatedContent(
            s.phase, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.TopCenter, label = "voice",
            transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) },
        ) { phase ->
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                when (phase) {
                    Phase.LISTENING, Phase.THINKING -> {
                        Ribbon({ s.level }, colours, phase == Phase.THINKING, Modifier.fillMaxWidth().height(112.dp))
                        if (s.text.isEmpty()) Hint() else Heard(s.text)
                    }
                    Phase.DONE -> {
                        Badge(if (s.failed) Icon.Info else Icon.Check, !s.failed)
                        BasicText(s.reply, Modifier.fillMaxWidth(), style = type.large.copy(textAlign = TextAlign.Center))
                        if (s.text.isNotEmpty()) BasicText("“${s.text}”", style = type.label.copy(color = Ink.Mid, textAlign = TextAlign.Center))
                    }
                    Phase.UNSURE -> {
                        Heard(s.text)
                        BasicText(if (s.choices.isEmpty()) "I’m not sure what you mean. Say it another way?" else "Did you mean one of these?", style = type.label.copy(color = Ink.Mid, textAlign = TextAlign.Center))
                        if (s.choices.isEmpty()) Chips(EXAMPLES.take(4)) { session.type(it) }
                        else for (c in s.choices.take(4)) BigButton(c.say, Modifier.fillMaxWidth(), quiet = true) { session.pick(c) }
                    }
                    Phase.TROUBLE -> {
                        val (head, note) = said(s.why)
                        BasicText(head, Modifier.fillMaxWidth(), style = type.large.copy(textAlign = TextAlign.Center))
                        BasicText(note, style = type.label.copy(color = Ink.Mid, textAlign = TextAlign.Center))
                        if (s.why == Trouble.PERMISSION) BigButton("Allow the microphone", Modifier.fillMaxWidth(), press = allow)
                        if (s.why == Trouble.LANGUAGE) Fetch(s.can, session)
                    }
                    Phase.READY, Phase.HELP -> {
                        BasicText("Say it your way, in English or Hindi", Modifier.fillMaxWidth(), style = type.head.copy(textAlign = TextAlign.Center))
                        Chips(EXAMPLES) { session.type(it) }
                    }
                }
            }
        }
        if (s.phase != Phase.DONE) {
            if (typing || s.phase == Phase.READY && s.can?.here == false) Typing(session)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                if (!typing) SmallButton("Type instead") {
                    typing = true
                    session.open()
                }
                if (s.can?.here != false) MicButton(busy) {
                    typing = false
                    session.talk()
                }
            }
        }
    }
}

@Composable
private fun Heard(text: String) {
    val type = LocalType.current
    BasicText("“$text”", Modifier.fillMaxWidth(), style = type.large.copy(textAlign = TextAlign.Center))
}

/** While nothing is said yet: what could be. */
@Composable
private fun Hint() {
    val type = LocalType.current
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2_600); at = (at + 1) % EXAMPLES.size } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText("Listening", style = type.large)
        Spacer(Modifier.height(4.dp))
        AnimatedContent(EXAMPLES[at], label = "hint", transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) }) {
            BasicText("“$it”", style = type.label.copy(color = Ink.Mid, textAlign = TextAlign.Center))
        }
    }
}

@Composable
private fun Badge(icon: Icon, good: Boolean) {
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { there = true }
    val s by animateFloatAsState(if (there) 1f else 0.4f, Motion.lively(), label = "badge")
    Box(
        Modifier.size(64.dp).drawBehind { drawCircle(if (good) Color.White else Color.White.copy(alpha = 0.16f), size.minDimension / 2 * s) }, Alignment.Center,
    ) { Glyph(icon, size = 30.dp, colour = if (good) Color.Black else Ink.High, weight = 2.4f) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(words: List<String>, choose: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
        for (w in words) SmallButton(w) { choose(w) }
    }
}

@Composable
private fun Typing(session: VoiceSession) {
    var text by remember { mutableStateOf(TextFieldValue()) }
    fun go() {
        val t = text.text
        if (t.isBlank()) return
        text = TextFieldValue()
        session.type(t)
    }
    Field(text, "Type what the lights should do", ImeAction.Go, ::go, "Make it blue") { text = it }
}

@Composable
private fun MicButton(busy: Boolean, press: () -> Unit) {
    val lit by animateFloatAsState(if (busy) 1f else 0f, Motion.smooth(), label = "mic")
    Box(
        Modifier.press(give = 0.88f, press = press).semantics { contentDescription = if (busy) "Stop listening" else "Speak" }.size(68.dp)
            .drawBehind { drawCircle(lerp(Color.White, Color.White.copy(alpha = 0.16f), lit)) },
        Alignment.Center,
    ) { Glyph(if (busy) Icon.Stop else Icon.Mic, size = 28.dp, colour = lerp(Color.Black, Ink.High, lit), weight = 2f) }
}

/** The languages this phone could hear offline, and does not yet. */
@Composable
fun Fetch(can: Languages?, session: VoiceSession) {
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    val names = mapOf("en-IN" to "English", "hi-IN" to "Hindi")
    for (l in can?.possible.orEmpty()) {
        val name = names[l] ?: continue
        if (l in can!!.ready) continue
        BigButton(if (busy == l) "Fetching $name" else "Get $name for this phone", Modifier.fillMaxWidth(), busy == null, quiet = true) {
            busy = l
            scope.launch {
                if (session.fetchLanguage(l)) say("$name is on its way. It is ready in a few minutes.") else say("The phone could not fetch it just now")
                busy = null
            }
        }
    }
}

private const val RIBBON = """
    uniform float2 uSize;
    uniform float uTime;
    uniform float uLevel;
    uniform float3 uA;
    uniform float3 uB;
    half4 main(float2 p) {
        float x = p.x / uSize.x * 2.0 - 1.0;
        float y = p.y / uSize.y - 0.5;
        float e = 1.0 - x * x;
        e = e * e * e;
        float3 c = float3(0.0);
        for (int i = 0; i < 5; i++) {
            float k = float(i);
            float way = mod(k, 2.0) < 0.5 ? 1.0 : -1.0;
            float w = e * (0.012 + uLevel * (0.40 - 0.06 * k)) * sin(x * (3.4 + 1.3 * k) + uTime * way * (2.4 + 0.7 * k) + k * 1.9);
            float d = abs(y - w) * uSize.y;
            float thin = 1.1 + 1.5 * e;
            float line = thin / (d + thin);
            float haze = exp(-d * d / (uSize.y * uSize.y * (0.004 + 0.02 * uLevel)));
            c += mix(uA, uB, 0.5 + 0.5 * sin(k * 2.1 + x * 1.7)) * (line * line * 0.95 + haze * 0.16) * (0.25 + 0.75 * e) * (1.0 - 0.1 * k);
        }
        c *= smoothstep(1.0, 0.82, abs(x));
        c = 1.0 - exp(-1.5 * c);
        float a = clamp(max(c.r, max(c.g, c.b)), 0.0, 1.0);
        return half4(half3(c), half(a));
    }
"""

/** The voice, as ribbons of the car's own light. */
@Composable
private fun Ribbon(level: () -> Float, colours: List<Color>, thinking: Boolean, modifier: Modifier) {
    val still = LocalStill.current
    val loud by animateFloatAsState(if (thinking) 0.12f else level().coerceIn(0f, 1f), spring(0.8f, 260f), label = "loud")
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val slow = slowness()
        var last = withFrameNanos { it }
        while (true) withFrameNanos { t ->
            time += (t - last) / 1e9f / slow
            last = t
        }
    }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(RIBBON) else null }
    val paint = remember { Paint() }
    Canvas(modifier) {
        val a = lerp(colours.first(), Color.White, 0.12f)
        val b = lerp(colours.last(), Color.White, 0.12f)
        if (shader != null && Build.VERSION.SDK_INT >= 33) {
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uTime", time)
            shader.setFloatUniform("uLevel", loud)
            shader.setFloatUniform("uA", a.red, a.green, a.blue)
            shader.setFloatUniform("uB", b.red, b.green, b.blue)
            paint.shader = shader
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        } else {
            val path = Path()
            for (i in 0..60) {
                val x = i / 60f * 2 - 1
                val e = (1 - x * x) * (1 - x * x)
                val y = size.height / 2 + e * size.height * (0.02f + 0.4f * loud) * kotlin.math.sin(x * 5f + time * 3f)
                if (i == 0) path.moveTo(0f, y) else path.lineTo(i / 60f * size.width, y)
            }
            drawPath(path, androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(a, b), 0f, size.width), style = Stroke(4.dp.toPx()))
        }
    }
}

/** A question that waits quietly above the controls: yes, no, or nothing at all. */
@Composable
fun Asks(question: String?, yes: String, no: String, modifier: Modifier = Modifier, answer: (Boolean) -> Unit) {
    val type = LocalType.current
    var last by remember { mutableStateOf("") }
    if (question != null) last = question
    AnimatedVisibility(
        question != null, modifier, enter = fadeIn(Motion.smooth()) + slideInVertically(Motion.lively()) { it / 2 }, exit = fadeOut(Motion.quick()) + slideOutVertically(Motion.smooth()) { it / 3 },
    ) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().takesTouches().glass(28.dp, tint = 0.6f).padding(18.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp),
        ) {
            BasicText(last, style = type.body)
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.spacedBy(10.dp)) {
                BigButton(no, Modifier.weight(1f), quiet = true) { answer(false) }
                BigButton(yes, Modifier.weight(1f)) { answer(true) }
            }
        }
    }
}
