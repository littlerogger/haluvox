package com.littlerogger.haluvox.ui

import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.ui.kit.Cross
import com.littlerogger.haluvox.ui.kit.aperture
import com.littlerogger.haluvox.ui.kit.bladeTurn
import com.littlerogger.haluvox.ui.kit.fullOpen
import com.littlerogger.haluvox.ui.kit.halo
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Abertura: o anel do ícone é focado em três cliques, o obturador abre para a luz do filme com o nome do app em letras
 * que se esticam, e abre de novo para a mesa de luz. Começa igual à tela que o Android mostra ao carregar.
 */
@Stable
class OpeningState(start: Boolean) {
    var playing by mutableStateOf(start)
        private set
    private val clock = Animatable(if (start) 0f else 1f)
    private val uncovered = CompletableDeferred<Unit>()

    /** A tela de carregamento do Android saiu da frente: o anel pode girar. */
    fun uncover() { uncovered.complete(Unit) }

    /** Milissegundos desde o começo. */
    private val now get() = clock.value * TOTAL
    private fun part(from: Float, to: Float) = ((now - from) / (to - from)).coerceIn(0f, 1f)

    /** O anel gira em cliques: cada um arranca e trava. */
    val dial: Float get() = (0..2).sumOf { i -> SNAP.transform(part(i * CLICK, (i + 1) * CLICK)).toDouble() }.toFloat() * 40f
    val light get() = Cross.transform(part(LIT, LIT + 560))
    val table get() = Cross.transform(part(LEAVE, TOTAL.toFloat()))
    val letters get() = part(LIT, TOTAL.toFloat())

    /** Tamanho da tela que está atrás: chega um pouco maior e assenta. */
    val behind get() = 1.08f - 0.08f * Tokens.Motion.easing.transform(part(LEAVE, TOTAL.toFloat()))

    suspend fun play(onClick: () -> Unit) {
        // O primeiro quadro monta a tela inicial inteira; contar a partir dele comeria o começo da animação.
        repeat(2) { withFrameNanos { } }
        withTimeoutOrNull(1500) { uncovered.await() }
        for (i in 1..3) { clock.animateTo(i * CLICK / TOTAL, tween(CLICK.toInt(), easing = LinearEasing)); onClick() }
        clock.animateTo(1f, tween((TOTAL - 3 * CLICK).toInt(), easing = LinearEasing))
        playing = false
    }

    /** Um toque leva direto ao fim da abertura. */
    suspend fun skip() {
        if (now < LEAVE) clock.snapTo(LEAVE / TOTAL)
        clock.animateTo(1f, tween(260, easing = LinearEasing))
        playing = false
    }

    private companion object {
        const val TOTAL = 1900
        const val CLICK = 150f
        const val LIT = 430f
        const val LEAVE = 1330f
        val SNAP = CubicBezierEasing(0.5f, 0f, 0.1f, 1f)
    }
}

@Composable
fun Opening(state: OpeningState) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val word = remember { Word(ResourcesCompat.getFont(context, R.font.anybody_haluvox)) }
    LaunchedEffect(Unit) { state.play(haptics::tick) }
    BackHandler { scope.launch { state.skip() } }
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "Haluvox" }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); scope.launch { state.skip() } } },
    ) {
        val unit = DIAL.dp.toPx() / 108
        val light = state.light
        val table = state.table
        val full = fullOpen(size)
        // A segunda abertura é um buraco em tudo o que está desenhado aqui: por ele aparece a mesa de luz.
        val exit = aperture(center, full * table, bladeTurn(table))
        clipPath(exit, ClipOp.Difference) {
            drawRect(DarkPalette.canvas)
            if (light > 0f) {
                val hole = aperture(center, 10 * unit + (full - 10 * unit) * light, bladeTurn(light))
                clipPath(hole) {
                    drawRect(Brush.radialGradient(listOf(Color(0xFFFFB057), Color(0xFFF98A1E), Color(0xFFD9540C)), Offset(size.width * 0.5f, size.height * 0.42f), size.maxDimension * 0.72f))
                    word.draw(this, state.letters)
                }
                rim(hole, 1 - light)
            }
        }
        if (table > 0f) rim(exit, 1 - table)
        if (light < 1f) dial(unit, state.dial, light)
    }
}

/** A beirada quente do buraco. */
private fun DrawScope.rim(hole: Path, heat: Float) {
    halo(hole, 56.dp.toPx(), 0.75f * heat)
    drawPath(hole, Color(0xFFFFE2C8).copy(alpha = heat), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round), blendMode = BlendMode.Plus)
}

/** O anel do ícone (res/drawable/splash.xml); ao abrir ele cresce junto com as lâminas e sai da tela. */
private fun DrawScope.dial(unit: Float, turned: Float, open: Float) {
    val grow = 1 + open * 9
    val seen = (1 - open * 2.2f).coerceIn(0f, 1f)
    if (seen == 0f) return
    fun ring(radius: Float, width: Float, color: Color) = drawCircle(color.copy(alpha = seen), radius * unit * grow, center, style = Stroke(width * unit * (1 + open)))
    ring(27f, 2.2f, DarkPalette.text)
    ring(14.5f, 1.6f, DarkPalette.text)
    if (open == 0f) drawCircle(DarkPalette.elevated, 10 * unit, center)
    for (i in 0 until 24) rotate(turned + i * 15f) {
        if (i == 0) drawRect(DarkPalette.accent.copy(alpha = seen), Offset(center.x - 1.6f * unit, center.y - 24.8f * unit * grow), Size(3.2f * unit, 9.4f * unit * grow))
        else drawLine(DarkPalette.secondary.copy(alpha = seen), Offset(center.x, center.y - (if (i % 6 == 0) 19.6f else 21.2f) * unit * grow), Offset(center.x, center.y - 24f * unit * grow), 1.1f * unit)
    }
}

/** HA, LU e VOX empilhados, cada linha sempre da largura da tela: o que ela ganha em altura o eixo de largura da letra devolve. */
private class Word(face: android.graphics.Typeface?) {
    private val rows = listOf("HA", "LU", "VOX")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 1000f; color = 0xFF0C0C0B.toInt() }
    private val box = android.graphics.Rect()
    private val narrow = rows.map { measure(it, NARROW) }
    private val wide = rows.map { measure(it, WIDE) }
    private val cap = paint.run { fontVariationSettings = "'wdth' 100"; getTextBounds("H", 0, 1, box); box.height().toFloat() }

    private fun measure(text: String, width: Float): Float {
        paint.fontVariationSettings = "'wdth' $width"
        paint.getTextBounds(text, 0, text.length, box)
        return box.width().toFloat()
    }

    fun draw(scope: DrawScope, t: Float) = with(scope) {
        val gap = 12.dp.toPx()
        val area = Size(min(size.width - 32.dp.toPx(), size.height * 0.62f), size.height * 0.7f)
        val left = (size.width - area.width) / 2
        // Uma onda passa pelas linhas, de cima para baixo, e no fim as três se igualam.
        val wave = 1 - Cross.transform((t / 0.62f).coerceAtMost(1f))
        val shares = List(3) { i -> (1f + wave * 1.6f * sin(t * 13f - i * 1.9f + 0.6f)).coerceAtLeast(0.24f) }
        val whole = shares.sum()
        var top = (size.height - area.height) / 2
        rows.forEachIndexed { i, text ->
            val height = (area.height - 2 * gap) * shares[i] / whole
            // Largura natural pedida ao desenho da letra; o que faltar é escala.
            val asked = area.width * cap / height
            val axis = (NARROW + (WIDE - NARROW) * (asked - narrow[i]) / (wide[i] - narrow[i])).coerceIn(NARROW, WIDE)
            val real = measure(text, axis)
            drawIntoCanvas {
                val c = it.nativeCanvas
                c.save()
                c.translate(left, top)
                c.scale(area.width / real, height / cap)
                c.drawText(text, -box.left.toFloat(), cap, paint)
                c.restore()
            }
            top += height + gap
        }
    }

    private companion object {
        const val NARROW = 50f
        const val WIDE = 150f
    }
}

/** Lado do desenho do anel, em dp: o mesmo do ícone na tela de carregamento do Android. */
private const val DIAL = 288
