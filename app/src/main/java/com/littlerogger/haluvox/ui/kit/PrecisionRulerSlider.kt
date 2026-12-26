package com.littlerogger.haluvox.ui.kit

import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Curso da régua em passos inteiros. Em cada encaixe ([detents]) o dedo percorre uma folga antes de a régua
 * andar de novo: é a resistência que faz parar exatamente no zero.
 */
internal class RulerTravel(val min: Int, val max: Int, val default: Int, detents: List<Int>, private val slack: Float = 2.5f) {
    val detents = (detents + default).filter { it > min && it < max }.distinct().sorted()

    /** Posição do dedo -> posição da régua. */
    fun toPosition(finger: Float): Float {
        var shift = 0f
        for (d in detents) {
            if (finger < d + shift) break
            if (finger <= d + shift + 2 * slack) return d.toFloat()
            shift += 2 * slack
        }
        return (finger - shift).coerceIn(min.toFloat(), max.toFloat())
    }

    fun toFinger(position: Float): Float {
        var shift = 0f
        for (d in detents) {
            if (position < d) break
            if (position == d.toFloat()) return d + shift + slack
            shift += 2 * slack
        }
        return position + shift
    }

    fun limit(finger: Float) = finger.coerceIn(toFinger(min.toFloat()), toFinger(max.toFloat()))

    /** Onde a inércia para: sempre em um passo válido, e no encaixe se cair perto dele. */
    fun rest(position: Float): Int {
        val step = position.roundToInt().coerceIn(min, max)
        return detents.firstOrNull { abs(it - step) <= 2 } ?: step
    }
}

/**
 * Régua graduada que rola sob uma agulha fixa. O número e os traços se movem na hora, sem esperar a foto:
 * quem usa recebe [onValueChange] a cada passo e [onValueChangeFinished] quando a régua para. [onHold] é o toque
 * demorado sem arrastar, descrito por [holdLabel] para o leitor de tela.
 */
@Composable
fun PrecisionRulerSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    min: Float = 0f,
    max: Float = 1f,
    default: Float = 0f,
    step: Float = 0.01f,
    snaps: List<Float> = emptyList(),
    toneGradient: List<Color>? = null,
    enabled: Boolean = true,
    onHold: (() -> Unit)? = null,
    holdLabel: String? = null,
    format: (Float) -> String,
) {
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    fun steps(v: Float) = (v / step).roundToInt()
    val travel = remember(min, max, default, step, snaps) { RulerTravel(steps(min), steps(max), steps(default), snaps.map(::steps)) }
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    val held by rememberUpdatedState(onHold)
    val ruler = remember(travel) {
        Ruler(travel, value / step, haptics, scope, { change((it * step).coerceIn(min, max)) }, { finished() })
    }
    LaunchedEffect(value, ruler) { ruler.follow(steps(value)) }
    DisposableEffect(ruler) { onDispose(ruler::release) }

    val shown = ruler.index
    val changed = shown != travel.default
    val text = format(shown * step)
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = label
            stateDescription = text
            progressBarRangeInfo = ProgressBarRangeInfo(value, min..max, (travel.max - travel.min - 1).coerceAtLeast(0))
            setProgress { target -> ruler.jump(steps(target)); true }
            if (onHold != null) onLongClick(holdLabel) { onHold(); true }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), Modifier.weight(1f).clearAndSetSemantics { }, style = Tokens.Type.micro, color = c.secondary, maxLines = 1)
            Row(
                Modifier.clip(Tokens.Radius.frame).clickable(enabled = enabled && changed, onClickLabel = tr(R.string.reset)) { ruler.reset() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (changed) Box(Modifier.padding(end = 6.dp).size(4.dp).background(c.accent, CircleShape))
                Text(text, Modifier.clearAndSetSemantics { }, style = Tokens.Type.value, color = if (changed) c.text else c.secondary)
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(48.dp).pointerInput(ruler, enabled) {
                if (!enabled) return@pointerInput
                val unit = SPACING.toPx()
                var lastTap = 0L
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val wasMoving = ruler.hold()
                    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    var over = 0f
                    var still = held != null && !wasMoving
                    val start = if (!still) awaitHorizontalTouchSlopOrCancellation(down.id) { change, extra -> change.consume(); over = extra }
                    else withTimeoutOrNull(HOLD) {
                        awaitHorizontalTouchSlopOrCancellation(down.id) { change, extra -> change.consume(); over = extra }.also { still = false }
                    }
                    if (still) {
                        haptics.hold()
                        held?.invoke()
                        while (currentEvent.changes.any { it.pressed }) awaitPointerEvent().changes.forEach { it.consume() }
                        return@awaitEachGesture
                    }
                    if (start == null) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastTap < 320 && !wasMoving) { lastTap = 0; ruler.reset() } else { lastTap = now; ruler.settle(0f) }
                        return@awaitEachGesture
                    }
                    ruler.grab()
                    // Pela posição do dedo, e não pela soma dos passos: em aparelho lento o último trecho só chega junto com o "soltar".
                    var last = start.position.x - over
                    fun follow(change: PointerInputChange) {
                        ruler.drag((last - change.position.x) / unit)
                        last = change.position.x
                    }
                    follow(start)
                    horizontalDrag(start.id) { change ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        follow(change)
                        change.consume()
                    }
                    currentEvent.changes.firstOrNull { it.id == start.id }?.let(::follow)
                    ruler.settle(-tracker.calculateVelocity().x / unit)
                }
            },
        ) {
            val unit = SPACING.toPx()
            val center = size.width / 2
            val base = size.height - 14.dp.toPx()
            val position = ruler.position
            val pixel = maxOf(1f, 1.dp.toPx() * 0.6f)
            fun x(i: Float) = center + (i - position) * unit
            fun fade(x: Float) = ((1f - abs(x - center) / center) / 0.45f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

            val from = maxOf(travel.min, ceil(position - center / unit).toInt())
            val to = minOf(travel.max, floor(position + center / unit).toInt())
            for (i in from..to) {
                val at = x(i.toFloat())
                val (height, color, alpha) = when {
                    i % 10 == 0 -> Triple(20.dp, c.text, 0.9f)
                    i % 5 == 0 -> Triple(15.dp, c.secondary, 0.7f)
                    else -> Triple(10.dp, c.muted, 0.45f)
                }
                drawLine(
                    color.copy(alpha = alpha * fade(at)), Offset(at, base - height.toPx()), Offset(at, base),
                    if (i % 10 == 0) pixel * 1.5f else pixel,
                )
            }
            for (d in travel.detents + travel.default) {
                val at = x(d.toFloat())
                if (at in 0f..size.width) drawCircle(c.accent.copy(alpha = fade(at)), 1.5.dp.toPx(), Offset(at, base - 26.dp.toPx()))
            }
            if (toneGradient != null) {
                val left = maxOf(0f, x(travel.min.toFloat()))
                val right = minOf(size.width, x(travel.max.toFloat()))
                val pieces = 48
                for (k in 0 until pieces) {
                    val a = left + (right - left) * k / pieces
                    val b = left + (right - left) * (k + 1) / pieces
                    val middle = (a + b) / 2
                    val t = ((middle - center) / unit + position - travel.min) / (travel.max - travel.min)
                    drawLine(tone(toneGradient, t).copy(alpha = 0.8f * fade(middle)), Offset(a, base + 5.dp.toPx()), Offset(b, base + 5.dp.toPx()), 2.dp.toPx())
                }
            }
            drawLine(if (changed) c.accent else c.text, Offset(center, base - 24.dp.toPx()), Offset(center, base + 2.dp.toPx()), 2.dp.toPx())
        }
    }
}

private val SPACING = 4.dp
private const val HOLD = 550L

private fun tone(colors: List<Color>, t: Float): Color {
    val at = t.coerceIn(0f, 1f) * (colors.size - 1)
    val i = at.toInt().coerceAtMost(colors.size - 2)
    return lerp(colors[i], colors[i + 1], at - i)
}

private class Ruler(
    private val travel: RulerTravel, start: Float, private val haptics: Haptics, private val scope: CoroutineScope,
    private val onStep: (Int) -> Unit, private val onRest: () -> Unit,
) {
    var position by mutableFloatStateOf(start.coerceIn(travel.min.toFloat(), travel.max.toFloat()))
        private set
    var index by mutableIntStateOf(position.roundToInt())
        private set
    private var finger = 0f
    private var busy = false
    private var motion: Job? = null

    /** O valor mudou por fora (desfazer, outra receita): a régua vai até ele. */
    suspend fun follow(target: Int) {
        if (busy || target == index) return
        animate(position, target.toFloat(), animationSpec = Tokens.Motion.normal()) { v, _ ->
            position = v
            index = v.roundToInt()
        }
    }

    /** Segura a régua em movimento; devolve se ela estava andando. */
    fun hold(): Boolean {
        val moving = motion?.isActive == true
        motion?.cancel()
        return moving
    }

    fun grab() {
        busy = true
        finger = travel.toFinger(position)
    }

    fun drag(delta: Float) {
        finger = travel.limit(finger + delta)
        move(travel.toPosition(finger))
    }

    fun settle(velocity: Float) {
        if (!busy) return
        val thrown = exponentialDecay<Float>(frictionMultiplier = 1.6f).calculateTargetValue(position, velocity)
        val target = travel.rest(thrown)
        val duration = (120 + abs(target - position) * 9).toInt().coerceAtMost(620)
        glide(target, duration)
    }

    fun reset() = jump(travel.default)

    fun jump(target: Int) {
        busy = true
        glide(target.coerceIn(travel.min, travel.max), Tokens.Motion.NORMAL)
    }

    /** A régua saiu da tela: fecha o gesto em andamento para ele entrar no histórico. */
    fun release() {
        motion?.cancel()
        if (busy) { busy = false; onRest() }
    }

    private fun glide(target: Int, duration: Int) {
        motion?.cancel()
        motion = scope.launch {
            animate(position, target.toFloat(), animationSpec = tween(duration, easing = Tokens.Motion.easing)) { v, _ -> move(v) }
            move(target.toFloat())
            busy = false
            onRest()
        }
    }

    private fun move(to: Float) {
        position = to
        val next = to.roundToInt()
        if (next == index) return
        index = next
        if (next in travel.detents || next == travel.default || next == travel.min || next == travel.max) haptics.detent() else haptics.tick()
        onStep(next)
    }
}
