package com.littlerogger.haluvox.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.ui.DarkPalette
import com.littlerogger.haluvox.ui.Tokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Falso quando a pessoa desligou as animações nas Preferências. A opção do Android já vale sozinha: zera os tempos. */
val LocalMoving = staticCompositionLocalOf { true }

/** Escala de tempo das animações escolhida no Android; 0 é "remover animações". */
internal fun timeScale(context: Context) = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/** Sai devagar, cruza rápido e assenta: para o que atravessa a foto. */
internal val Cross = CubicBezierEasing(0.65f, 0f, 0.25f, 1f)

// region Obturador

private const val BLADES = 7
private const val STEP = (2 * PI / BLADES).toFloat()

private fun ray(angle: Float, length: Float) = Offset(cos(angle) * length, sin(angle) * length)

/** Raio em que as lâminas já saíram todas da tela. */
internal fun fullOpen(size: Size) = hypot(size.width, size.height) / 2 / cos(STEP / 2) * 1.03f

/** O buraco entre as lâminas. */
internal fun aperture(center: Offset, radius: Float, turn: Float) = Path().apply {
    for (i in 0 until BLADES) (center + ray(turn + i * STEP, radius)).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
    close()
}

/** As lâminas giram enquanto abrem. */
internal fun bladeTurn(open: Float) = (1 - open) * 1.35f - 0.25f

/** Obturador de lâminas sobre a área toda: [open] 0 fechado, 1 fora da vista. */
fun DrawScope.shutter(open: Float) = clipRect {
    if (open >= 1f) return@clipRect
    val full = fullOpen(size)
    val radius = full * open.coerceAtLeast(0f)
    val turn = bladeTurn(open)
    val hole = aperture(center, radius, turn)
    // Um fundo só, por baixo: sem ele aparecem fios de luz entre uma lâmina e outra.
    drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addPath(hole) }, DarkPalette.canvas)
    val far = full * 2.4f
    for (i in 0 until BLADES) {
        val a = center + ray(turn + i * STEP, radius)
        val b = center + ray(turn + (i + 1) * STEP, radius)
        val along = turn + (i + 0.5f) * STEP + PI.toFloat() / 2
        val end = b + ray(along, far)
        val blade = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(end.x, end.y); (a + ray(along - STEP, far)).let { lineTo(it.x, it.y) }; close() }
        drawPath(blade, lerp(DarkPalette.canvas, METAL, 0.5f + 0.5f * cos(along + 0.9f)))
        drawLine(EDGE, b, end, 1.dp.toPx())
    }
    if (radius > 0) {
        val heat = 1 - open
        halo(hole, 22.dp.toPx(), 0.5f * heat)
        drawPath(hole, HOT.copy(alpha = heat), style = Stroke(1.5.dp.toPx()))
    }
}

/** Halo do filme em volta de [path]: forte no traço e sumindo até [reach]. */
internal fun DrawScope.halo(path: Path, reach: Float, strength: Float) {
    for (i in 1..HALO) drawPath(path, HOT.copy(alpha = strength / HALO), style = Stroke(reach * i * i / (HALO * HALO), join = StrokeJoin.Round), blendMode = BlendMode.Plus)
}

private const val HALO = 8
private val METAL = Color(0xFF2B2924)
private val EDGE = Color(0xFF45413A)
internal val HOT = Color(0xFFFF8A3C)

// endregion

// region Troca de foto

/** Como a foto nova entra: varrida pela luz, para um lado ou outro, ou atrás do obturador. */
enum class Turn { NONE, FORWARD, BACK, SHUTTER }

/** A foto que está saindo. A que entra é sempre a atual: se ela mudar no meio do caminho, a passagem segue. */
class Change(val from: Bitmap, val turn: Turn) {
    private val clock = Animatable(0f)
    val at get() = clock.value

    /** O obturador já fechou e trocou de foto? */
    val swapped get() = turn != Turn.SHUTTER || clock.value >= SHUT

    val open get() = if (clock.value < SHUT) 1 - Cross.transform(clock.value / SHUT) else Tokens.Motion.easing.transform((clock.value - SHUT) / (1 - SHUT))

    suspend fun play(onShut: () -> Unit) {
        if (turn == Turn.SHUTTER) {
            clock.animateTo(SHUT, tween(170, easing = LinearEasing))
            onShut()
            clock.animateTo(1f, tween(420, easing = LinearEasing))
        } else clock.animateTo(1f, tween(560, easing = LinearEasing))
    }

    /** Onde está a luz, em pontos a partir do centro, numa área de largura [width]. */
    fun line(width: Float, margin: Float) = (width / 2 + margin) * (1 - 2 * Cross.transform(at)) * if (turn == Turn.BACK) -1 else 1

    private companion object {
        const val SHUT = 0.3f
    }
}

/**
 * Acompanha a troca de [image]: quando [turn] diz que ela merece uma passagem, devolve a foto que sai até a passagem acabar.
 * [value] é o que [turn] compara (a edição de cada foto).
 */
@Composable
fun <T : Any> rememberChange(value: T, image: (T) -> Bitmap, turn: (T, T) -> Turn): Change? {
    val moving = LocalMoving.current
    val haptics = rememberHaptics()
    val before = remember { arrayOf<Any?>(null, null) } // o valor anterior e a passagem em curso
    val change = remember(value) {
        @Suppress("UNCHECKED_CAST") val old = before[0] as T?
        val way = if (old == null || !moving) Turn.NONE else turn(old, value)
        val fresh = if (way != Turn.NONE) Change(image(old!!), way) else before[1] as Change?
        before[0] = value
        before[1] = fresh
        fresh
    }
    LaunchedEffect(change) { change?.play(haptics::detent); before[1] = null }
    val running by remember(change) { derivedStateOf { change != null && change.at < 1f } }
    return change.takeIf { running }
}

/** Faixa de luz que varre a foto: um fio branco com o halo laranja do filme em volta. [at] em pixels, na largura da área. */
fun DrawScope.lightBar(at: Float, strength: Float) {
    val reach = 84.dp.toPx()
    fun band(half: Float, blend: BlendMode, vararg stops: Pair<Float, Color>) = drawRect(
        Brush.horizontalGradient(*stops, startX = at - half, endX = at + half), Offset(at - half, 0f), Size(2 * half, size.height), blendMode = blend,
    )
    // O halo cobre em vez de somar: somado a um céu azul, o laranja viraria branco.
    val halo = listOf(0f, 0.07f, 0.26f, 0.62f, 0.92f)
    band(reach, BlendMode.SrcOver, *Array(9) { i -> i / 8f to HOT.copy(alpha = halo[if (i < 5) i else 8 - i] * strength) })
    band(9.dp.toPx(), BlendMode.Plus, 0f to Color.Transparent, 0.3f to Color(0xFFFF9D5C).copy(alpha = 0.45f * strength), 0.5f to Color(0xFFFFEBDB).copy(alpha = strength), 0.7f to Color(0xFFFF9D5C).copy(alpha = 0.45f * strength), 1f to Color.Transparent)
}

// endregion

// region Telas e textos

/** Uma tela que cobre a outra chega subindo de leve, em vez de aparecer de estalo. */
@Composable
fun Modifier.arriving(): Modifier {
    if (!LocalMoving.current) return this
    val seen = remember { Animatable(0f) }
    LaunchedEffect(Unit) { seen.animateTo(1f, tween(280, easing = Tokens.Motion.easing)) }
    return graphicsLayer { alpha = seen.value; translationY = (1 - seen.value) * 28.dp.toPx() }
}

/** Texto que rola quando muda, como o contador de poses. */
@Composable
fun Rolling(text: String, modifier: Modifier = Modifier, alignment: Alignment = Alignment.CenterStart, content: @Composable (String) -> Unit) {
    if (!LocalMoving.current) { androidx.compose.foundation.layout.Box(modifier, alignment) { content(text) }; return }
    AnimatedContent(
        text, modifier, contentAlignment = alignment, label = "rolar",
        transitionSpec = { slideInVertically(Tokens.Motion.long()) { it } + fadeIn(Tokens.Motion.long()) togetherWith slideOutVertically(Tokens.Motion.long()) { -it } + fadeOut(Tokens.Motion.quick()) },
    ) { content(it) }
}

/** A passagem entre telas em curso, para uma foto atravessar de uma para a outra. */
@OptIn(ExperimentalSharedTransitionApi::class)
class Passage(val shared: SharedTransitionScope, val screen: AnimatedVisibilityScope) {
    /** A tela está saindo de cena? */
    val leaving get() = screen.transition.targetState == EnterExitState.PostExit
}

val LocalPassage = compositionLocalOf<Passage?> { null }

/** Troca de telas em que uma foto pode atravessar de uma para a outra: ver [travels]. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <T> Screens(current: T, modifier: Modifier, transition: (T, T) -> ContentTransform, content: @Composable (T) -> Unit) = SharedTransitionLayout(modifier) {
    val shared = this
    AnimatedContent(current, transitionSpec = { transition(initialState, targetState) }, label = "telas") { screen ->
        CompositionLocalProvider(LocalPassage provides remember(shared, this) { Passage(shared, this) }) { content(screen) }
    }
}

/**
 * A foto que está sendo aberta ou guardada: uma em cada tela, e ela mesma cresce ou encolhe de um lugar para o outro.
 * O tamanho muda quadro a quadro, então o recorte da miniatura vai se abrindo até a foto inteira.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.travels(on: Boolean = true): Modifier {
    val passage = LocalPassage.current
    if (!on || passage == null || !LocalMoving.current) return this
    return with(passage.shared) { this@travels.sharedElement(rememberSharedContentState("foto"), passage.screen, { _, _ -> tween(440, easing = Tokens.Motion.easing) }) }
}

// endregion
