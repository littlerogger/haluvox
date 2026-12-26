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

/** Sai devagar, cruza rápido e assenta. */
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

/** Uma foto se dissolvendo na atual. Em [from], as que saem, com o quanto cada uma aparecia quando a troca começou. */
class Change(val from: List<Pair<Bitmap, Float>>) {
    private val clock = Animatable(0f)

    /** Quanto a foto nova já aparece, de 0 a 1. */
    val at get() = clock.value

    suspend fun play() { clock.animateTo(1f, tween(FADE, easing = Melt)) }

    /** Outra troca chegou no meio desta: a próxima parte do que está na tela, e não de uma foto inteira. */
    fun cutBy(image: Bitmap): Change {
        val mixed = (from.map { (old, share) -> old to share * (1 - at) } + (image to at)).filter { it.second > 0.02f }.takeLast(3)
        val sum = mixed.fold(0f) { all, it -> all + it.second }
        return Change(mixed.map { (old, share) -> old to share / sum })
    }
}

/** Milissegundos da fusão entre um filme e outro. */
internal const val FADE = 340
private val Melt = CubicBezierEasing(0.4f, 0f, 0.35f, 1f)

/** Acompanha a troca de [image]: quando [fades] diz que ela merece uma fusão, devolve a que está em curso até acabar. */
@Composable
fun <T : Any> rememberChange(value: T, image: (T) -> Bitmap, fades: (T, T) -> Boolean): Change? {
    val moving = LocalMoving.current
    val before = remember { arrayOf<Any?>(null, null) } // o valor anterior e a fusão em curso
    val change = remember(value) {
        @Suppress("UNCHECKED_CAST") val old = before[0] as T?
        val current = before[1] as Change?
        val fresh = when {
            old == null || !moving || !fades(old, value) -> current
            current != null -> current.cutBy(image(old))
            else -> Change(listOf(image(old) to 1f))
        }
        before[0] = value
        before[1] = fresh
        fresh
    }
    LaunchedEffect(change) { change?.play(); before[1] = null }
    val running by remember(change) { derivedStateOf { change != null && change.at < 1f } }
    return change.takeIf { running }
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
