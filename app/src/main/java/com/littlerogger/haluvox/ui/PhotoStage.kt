package com.littlerogger.haluvox.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.model.Backdrop
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Mark
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.Marks
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.Change
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.arriving
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 6f
private const val FINGER = 0.006f // o risco que aparece ao marcar um objeto; não muda o que é apagado

/** Mantém a foto ampliada dentro da tela. */
internal fun limitPan(pan: Offset, zoom: Float, size: Size): Offset {
    val reach = (zoom - 1) / 2
    return Offset(pan.x.coerceIn(-size.width * reach, size.width * reach), pan.y.coerceIn(-size.height * reach, size.height * reach))
}

internal fun fitted(image: Bitmap, width: Dp, height: Dp): DpSize {
    val scale = minOf(width.value / image.width, height.value / image.height).coerceAtLeast(0f)
    return DpSize((image.width * scale).dp, (image.height * scale).dp)
}

/** Foto ajustada ao espaço; [content] ocupa exatamente a área da foto. */
@Composable
fun FittedStage(image: Bitmap, modifier: Modifier = Modifier, padding: Dp = 0.dp, photo: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    BoxWithConstraints(modifier.padding(padding), Alignment.Center) {
        Box(photo.size(fitted(image, maxWidth, maxHeight))) {
            Picture(image, Modifier.fillMaxSize(), tr(R.string.photo))
            content()
        }
    }

/**
 * Foto com gestos: toque, dois dedos para ampliar, segurar para ver [original], [onSwipe] ao deslizar para o lado
 * e, com [doubleTap], dois toques para aproximar. Sem ampliação e sem [onSwipe], arrastar com um dedo fica livre
 * para quem estiver em volta (ex.: passar fotos). [overlay] é desenhado na área exata da foto e amplia com ela.
 * [change] é a troca de filme em curso: a foto que sai se dissolve na nova.
 * [photo] vale para a área exata da foto, como [overlay].
 */
@Composable
fun ZoomableImage(
    image: Bitmap, modifier: Modifier = Modifier, original: Bitmap? = null, padding: Dp = 0.dp, doubleTap: Boolean = false,
    onSwipe: ((Int) -> Unit)? = null, change: Change? = null, photo: Modifier = Modifier, overlay: @Composable BoxScope.() -> Unit = {}, onTap: () -> Unit,
) {
    var comparing by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val tap by rememberUpdatedState(onTap)
    val swipe by rememberUpdatedState(onSwipe)
    val before by rememberUpdatedState(original)
    val scope = rememberCoroutineScope()
    val zooming = remember { arrayOfNulls<Job>(1) }

    fun toggleZoom(at: Offset, size: Size) {
        val fromZoom = zoom
        val fromPan = pan
        val toZoom = if (zoom > 1.05f) 1f else 2.5f
        val focus = at - Offset(size.width / 2, size.height / 2)
        val toPan = if (toZoom == 1f) Offset.Zero else limitPan(focus * (1 - toZoom), toZoom, size)
        zooming[0]?.cancel()
        zooming[0] = scope.launch {
            animate(0f, 1f, animationSpec = Tokens.Motion.normal()) { t, _ ->
                zoom = fromZoom + (toZoom - fromZoom) * t
                pan = fromPan + (toPan - fromPan) * t
            }
        }
    }

    BoxWithConstraints(
        modifier.clipToBounds().pointerInput(doubleTap) {
            awaitEachGesture {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                val down = awaitFirstDown(requireUnconsumed = false)
                // Decide entre toque (true), arrastar ou ampliar (false) e segurar (null).
                val tapped = withTimeoutOrNull(300) {
                    var result: Boolean? = null
                    while (result == null) {
                        val event = awaitPointerEvent()
                        val moved = (event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop
                        if (moved || event.changes.count { it.pressed } > 1) result = false
                        else if (event.changes.none { it.pressed }) result = true
                    }
                    result
                }
                if (tapped == true) {
                    val second = if (doubleTap) withTimeoutOrNull(280) { awaitFirstDown(requireUnconsumed = false) } else null
                    if (second == null) tap()
                    else {
                        toggleZoom(second.position, area)
                        while (awaitPointerEvent().changes.any { it.pressed }) Unit
                    }
                    return@awaitEachGesture
                }
                comparing = tapped == null && before != null
                var single = zoom <= 1.01f && !comparing
                var last = currentEvent.changes.first().position
                while (currentEvent.changes.any { it.pressed }) {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    last = event.changes.first().position
                    if (fingers > 1) { comparing = false; single = false }
                    if (!comparing && fingers > 0 && (fingers > 1 || zoom > 1f)) {
                        zooming[0]?.cancel()
                        val old = zoom
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                        val focus = event.calculateCentroid() - Offset(area.width / 2, area.height / 2)
                        pan = limitPan((pan - focus) * (zoom / old) + focus + event.calculatePan(), zoom, area)
                        event.changes.forEach { it.consume() }
                    }
                }
                comparing = false
                val way = last - down.position
                if (single && abs(way.x) > 48.dp.toPx() && abs(way.x) > 1.6f * abs(way.y)) swipe?.invoke(if (way.x < 0) 1 else -1)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val shown = if (comparing) original ?: image else image
        val room = DpSize(maxWidth - padding * 2, maxHeight - padding * 2)
        val fit = fitted(shown, room.width, room.height)
        val leaving = change.takeIf { !comparing }
        Box(
            Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }.then(photo).size(fit),
        ) {
            Picture(shown, Modifier.fillMaxSize().melting(leaving) { fitted(it, room.width, room.height) }, if (comparing) tr(R.string.original_photo) else tr(R.string.photo))
            if (!comparing) overlay()
        }
        if (comparing) Engraved("ORIGINAL", Modifier.align(Alignment.TopCenter).padding(12.dp))
    }
}

/**
 * Dissolve em [change] as fotos que saem, cada uma no tamanho que tinha ([fit]): uma moldura entra ou sai junto com a câmera.
 * As partes são somadas numa camada só, e a soma é sempre 1: a foto não escurece nem clareia no caminho.
 */
private fun Modifier.melting(change: Change?, fit: (Bitmap) -> DpSize) = if (change == null) this else drawWithContent {
    val leaving = change.from.map { (image, share) ->
        val area = fit(image).toSize()
        val scale = max(area.width / image.width, area.height / image.height)
        val full = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
        Triple(image.asImageBitmap(), share, full)
    }
    val wide = max(size.width, leaving.maxOf { it.third.width.toFloat() }) / 2 + 1
    val tall = max(size.height, leaving.maxOf { it.third.height.toFloat() }) / 2 + 1
    val area = Rect(center.x - wide, center.y - tall, center.x + wide, center.y + tall)
    val canvas = drawContext.canvas
    canvas.saveLayer(area, Paint())
    for ((image, share, full) in leaving) {
        val at = IntOffset(((size.width - full.width) / 2).roundToInt(), ((size.height - full.height) / 2).roundToInt())
        drawImage(image, dstOffset = at, dstSize = full, alpha = share * (1 - change.at), blendMode = BlendMode.Plus)
    }
    canvas.saveLayer(area, Paint().apply { alpha = change.at; blendMode = BlendMode.Plus })
    drawContent()
    canvas.restore()
    canvas.restore()
}

/** Legenda em mono sobre vidro escuro, para ficar por cima da foto. */
@Composable
fun Engraved(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.clip(Tokens.Radius.frame).background(DarkPalette.glass).padding(horizontal = 10.dp, vertical = 5.dp),
    style = Tokens.Type.code, color = DarkPalette.text, maxLines = 1,
)

/** Textos e carimbos, desenhados com o mesmo código da exportação. */
@Composable
fun MarksLayer(drawer: Marks, marks: List<Mark>, date: LocalDate) {
    if (marks.isNotEmpty()) Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { drawer.draw(it.nativeCanvas, marks, size.width, size.height, date) } }
}

/** Arrastar move, dois dedos aumentam e giram, tocar no vazio solta. */
@Composable
fun MarksEditor(
    drawer: Marks, marks: List<Mark>, selected: String?, date: LocalDate, onSelect: (String?) -> Unit, onChange: (Mark) -> Unit, onDone: () -> Unit,
) {
    val list by rememberUpdatedState(marks)
    val chosen by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val accent = Tokens.colors.accent
    MarksLayer(drawer, marks, date)
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = tr(R.string.marks_area) }.pointerInput(Unit) {
            val long = max(size.width, size.height).toFloat()
            fun hit(at: Offset) = list.lastOrNull { m ->
                val a = Math.toRadians(-m.angle.toDouble())
                val d = at - Offset(m.x * size.width, m.y * size.height)
                val x = d.x * cos(a) - d.y * sin(a)
                val y = d.x * sin(a) + d.y * cos(a)
                val (rx, ry) = drawer.reach(m)
                abs(x) < max(rx * long, 24.dp.toPx()) && abs(y) < max(ry * long, 24.dp.toPx())
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                val target = hit(down.position)
                if (target != null) select(target.id)
                var mark = target ?: list.find { it.id == chosen }
                var angle = mark?.angle ?: 0f
                var way = Offset.Zero
                var moved = false
                do {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    val m = mark
                    if (m != null && fingers > 0 && (fingers > 1 || target != null)) {
                        val step = event.calculatePan()
                        way += step
                        if (!moved && fingers == 1 && way.getDistance() < viewConfiguration.touchSlop) continue
                        moved = true
                        angle += event.calculateRotation()
                        // Encaixe reto a cada 90 graus
                        val straight = Math.round(angle / 90f) * 90f
                        mark = m.copy(
                            x = (m.x + step.x / size.width).coerceIn(0f, 1f), y = (m.y + step.y / size.height).coerceIn(0f, 1f),
                            size = (m.size * event.calculateZoom()).coerceIn(0.012f, 0.45f), angle = if (abs(angle - straight) < 3f) straight else angle,
                        ).also(change)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (moved) done() else if (target == null) select(null)
            }
        },
    ) {
        val m = marks.find { it.id == selected } ?: return@Canvas
        val (rx, ry) = drawer.reach(m)
        val long = max(size.width, size.height)
        val center = Offset(m.x * size.width, m.y * size.height)
        rotate(m.angle, center) {
            drawRect(
                accent, center - Offset(rx * long, ry * long), Size(rx * long * 2, ry * long * 2),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        }
    }
}

/**
 * Um dedo marca o que vai sumir, dois ampliam: com [brush] ele pinta, e sem ele basta tocar no objeto. Os pontos saem em
 * 0..1 da foto mostrada e o raio em fração do lado maior. [picked] é o objeto que está sendo apagado.
 */
@Composable
fun EraseStage(image: Bitmap, brush: Float?, enabled: Boolean, picked: Bitmap?, modifier: Modifier, padding: Dp, onStroke: (List<Offset>, Float) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val trail = remember { mutableStateListOf<Offset>() }
    val thick by rememberUpdatedState(brush ?: FINGER)
    val finish by rememberUpdatedState(onStroke)
    val ready by rememberUpdatedState(enabled)
    val color = Tokens.colors.accent
    // A foto pode ser refeita enquanto se procura o objeto; o ponto tocado continua à vista até ele acender.
    LaunchedEffect(image) { if (ready) trail.clear() }
    LaunchedEffect(enabled) { if (enabled && brush == null) trail.clear() }
    BoxWithConstraints(modifier.clipToBounds(), Alignment.Center) {
        val fit = fitted(image, maxWidth - padding * 2, maxHeight - padding * 2)
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = tr(if (brush == null) R.string.erase_touch_area else R.string.erase_area) }.pointerInput(fit) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                val shown = Size(fit.width.toPx(), fit.height.toPx())
                fun place(p: Offset): Offset {
                    val c = (p - Offset(area.width / 2, area.height / 2) - pan) / zoom
                    return Offset(c.x / shown.width + 0.5f, c.y / shown.height + 0.5f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var painting = ready
                    if (painting) { trail.clear(); trail += place(down.position) }
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1) {
                            painting = false
                            trail.clear()
                            val old = zoom
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                            val focus = event.calculateCentroid() - Offset(area.width / 2, area.height / 2)
                            pan = limitPan((pan - focus) * (zoom / old) + focus + event.calculatePan(), zoom, area)
                        } else if (painting && fingers == 1) {
                            val p = place(event.changes.first { it.pressed }.position)
                            val d = p - trail.last()
                            if (abs(d.x) * shown.width + abs(d.y) * shown.height > 3f) trail += p
                        }
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    // O pincel mantém o tamanho na tela: ampliar a foto dá mais precisão.
                    if (painting && trail.any { it.x in 0f..1f && it.y in 0f..1f }) finish(trail.toList(), thick / zoom) else trail.clear()
                }
            },
            Alignment.Center,
        ) {
            Box(Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }.size(fit)) {
                Picture(image, Modifier.fillMaxSize(), tr(R.string.photo), ContentScale.FillBounds)
                if (picked != null) Glowing(picked)
                else Canvas(Modifier.fillMaxSize()) {
                    val r = thick / zoom * max(size.width, size.height)
                    fun at(p: Offset) = Offset(p.x * size.width, p.y * size.height)
                    if (trail.size == 1) drawCircle(color.copy(alpha = 0.55f), r, at(trail[0]))
                    else if (trail.size > 1) {
                        val path = androidx.compose.ui.graphics.Path().apply { trail.forEachIndexed { i, p -> at(p).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
                        drawPath(path, color.copy(alpha = 0.55f), style = Stroke(2 * r, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
            }
        }
    }
}

/** O objeto que está sendo apagado, aceso e apagando devagar sobre a foto. */
@Composable
private fun Glowing(shape: Bitmap) {
    val glow by rememberInfiniteTransition().animateFloat(0.35f, 0.65f, infiniteRepeatable(tween(700), RepeatMode.Reverse))
    val color = Tokens.colors.accent
    val picture = remember(shape) { shape.asImageBitmap() }
    Canvas(Modifier.fillMaxSize()) { drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = glow, colorFilter = ColorFilter.tint(color)) }
}

/** Cobre tudo, inclusive as barras do sistema, sobre preto. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    BackHandler(onBack = onClose)
    HideSystemBars()
    DarkRoom {
        Box(Modifier.fillMaxSize().arriving().background(Color.Black).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }, Alignment.Center, content = content)
    }
}

@Composable
fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // O sistema traz as barras de volta quando a pessoa sai do app; ao retornar, elas somem de novo.
    LifecycleResumeEffect(view) {
        (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).hide(WindowInsetsCompat.Type.systemBars()) }
        onPauseOrDispose { }
    }
}

@Composable
fun FadingHint(text: String, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(2800); visible = false }
    AnimatedVisibility(visible, modifier, exit = fadeOut(Tokens.Motion.normal())) {
        Text(
            text, Modifier.clip(Tokens.Radius.control).background(DarkPalette.glass).border(1.dp, DarkPalette.hairline, Tokens.Radius.control).padding(horizontal = 14.dp, vertical = 9.dp),
            color = DarkPalette.text, style = Tokens.Type.small,
        )
    }
}

/** Foto em que o toque escolhe o foco: um anel fecha sobre o ponto, como no visor de uma câmera. Segurar mostra [original]. */
@Composable
fun FocusStage(image: Bitmap, original: Bitmap?, modifier: Modifier, padding: Dp, onFocus: (Offset) -> Unit) {
    var spot by remember { mutableStateOf<Offset?>(null) }
    var comparing by remember { mutableStateOf(false) }
    val ring = remember { Animatable(0f) }
    val focus by rememberUpdatedState(onFocus)
    val color = Tokens.colors.accent
    LaunchedEffect(spot) { if (spot != null) { ring.snapTo(1f); ring.animateTo(0f, tween(900)) } }
    FittedStage(if (comparing && original != null) original else image, modifier, padding) {
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = tr(R.string.focus_area) }.pointerInput(Unit) {
                detectTapGestures(
                    onPress = { tryAwaitRelease(); comparing = false }, onLongPress = { comparing = true },
                    onTap = { p -> Offset(p.x / size.width, p.y / size.height).let { spot = it; focus(it) } },
                )
            },
        ) {
            val at = spot ?: return@Canvas
            if (ring.value > 0f) drawCircle(color.copy(alpha = min(1f, ring.value * 2)), 26.dp.toPx() * (1f + 0.6f * ring.value * ring.value), Offset(at.x * size.width, at.y * size.height), style = Stroke(2.dp.toPx()))
        }
    }
}

/**
 * Queimar e segurar, como no ampliador: enquanto o dedo está na foto a luz se acumula ali, e a mão nunca é marcada.
 * Dois dedos ampliam. [onShine] recebe o lugar (0..1 da foto mostrada), a luz do instante em pontos, o raio e se é o
 * começo da passada, e devolve quanto já há naquele lugar.
 */
@Composable
fun LightStage(image: Bitmap, lamp: Lamp, modifier: Modifier, padding: Dp, onShine: (Offset, Float, Float, Boolean) -> Float, onDone: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var spot by remember { mutableStateOf<Offset?>(null) }
    var stops by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(lamp)
    val shine by rememberUpdatedState(onShine)
    val done by rememberUpdatedState(onDone)
    val haptics = rememberHaptics()
    BoxWithConstraints(modifier.clipToBounds(), Alignment.Center) {
        val fit = fitted(image, maxWidth - padding * 2, maxHeight - padding * 2)
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = tr(if (lamp.dodge) R.string.dodge_area else R.string.burn_area) }.pointerInput(fit) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                val shown = Size(fit.width.toPx(), fit.height.toPx())
                fun place(p: Offset): Offset {
                    val c = (p - Offset(area.width / 2, area.height / 2) - pan) / zoom
                    return Offset(c.x / shown.width + 0.5f, c.y / shown.height + 0.5f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val began = SystemClock.uptimeMillis()
                    var at = place(down.position)
                    var lit = true
                    var started = false
                    var last = began
                    var pulse = 0
                    var pressed = true
                    while (pressed) {
                        // O dedo parado não gera eventos: o relógio é que soma a luz.
                        val event = withTimeoutOrNull(33) { awaitPointerEvent() }
                        if (event != null) {
                            val fingers = event.changes.count { it.pressed }
                            pressed = fingers > 0
                            if (fingers > 1) {
                                lit = false
                                spot = null
                                val old = zoom
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                                val focus = event.calculateCentroid() - Offset(area.width / 2, area.height / 2)
                                pan = limitPan((pan - focus) * (zoom / old) + focus + event.calculatePan(), zoom, area)
                            } else if (fingers == 1) at = place(event.changes.first { it.pressed }.position)
                            event.changes.forEach { it.consume() }
                        }
                        val now = SystemClock.uptimeMillis()
                        // A espera curta no começo separa um toque para queimar de uma pinça para ampliar.
                        if (!lit || now - began < 140 || now - last < 30) continue
                        val light = LIGHT_SPEED * (now - last).coerceAtMost(100) / 1000f * if (current.dodge) 1 else -1
                        last = now
                        if (at.x !in 0f..1f || at.y !in 0f..1f) { spot = null; continue }
                        stops = shine(at, light, current.size / zoom, !started)
                        spot = at
                        val step = (stops * 4).toInt()
                        if (started && step != pulse) if (abs(stops) > 1.95f) haptics.detent() else haptics.tick()
                        pulse = step
                        started = true
                    }
                    spot = null
                    if (started) done()
                }
            },
            Alignment.Center,
        ) {
            Box(Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }.size(fit)) {
                Picture(image, Modifier.fillMaxSize(), tr(R.string.photo), ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize()) {
                    val at = spot ?: return@Canvas
                    val center = Offset(at.x * size.width, at.y * size.height)
                    val r = lamp.size / zoom * max(size.width, size.height)
                    drawCircle(Color.Black.copy(alpha = 0.35f), r, center, style = Stroke(2.5.dp.toPx() / zoom))
                    drawCircle(Color.White.copy(alpha = 0.9f), r, center, style = Stroke(1.dp.toPx() / zoom))
                }
            }
        }
        if (spot != null) Engraved(stopsLabel(stops), Modifier.align(Alignment.TopCenter).padding(12.dp))
    }
}

/** Pontos de luz por segundo. */
private const val LIGHT_SPEED = 0.7f

private fun stopsLabel(v: Float) = tr(R.string.stops, (if (v > 0.04f) "+" else if (v < -0.04f) "−" else "") + "%.1f".format(Words.locale, abs(v)))

/** Cinco exposições da mesma foto, em faixas. Tocar em uma delas escolhe. */
@Composable
fun TestStrip(model: EditorViewModel, look: Look, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val haptics = rememberHaptics()
    // Meio ponto entre uma faixa e outra; perto do limite da régua, o conjunto se desloca para caber.
    val center = remember { look[Param.EXPOSURE].coerceIn(Param.EXPOSURE.min + 0.5f, 0.5f) }
    val values = remember { listOf(0.5f, 0.25f, 0f, -0.25f, -0.5f).map { ((center + it) * 100).roundToInt() / 100f } }
    val base = remember { look.copy(backdrop = Backdrop()) }
    val shots = values.map { rememberThumb(model.compare, base.with(Param.EXPOSURE, it)) }
    Box(Modifier.fillMaxSize().background(Tokens.colors.canvas).clickable(remember { MutableInteractionSource() }, null, onClickLabel = tr(R.string.close), onClick = onClose), Alignment.Center) {
        val first = shots.firstNotNullOfOrNull { it }
        if (first == null) { Text(tr(R.string.exposing), style = Tokens.Type.micro, color = Tokens.colors.secondary); return@Box }
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) {
            val fit = fitted(first, maxWidth, maxHeight - 28.dp)
            val wide = first.width >= first.height
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr(R.string.tap_best), Modifier.height(28.dp), style = Tokens.Type.micro, color = Tokens.colors.secondary)
                val band: @Composable (Int, Modifier) -> Unit = { i, m ->
                    val current = values[i] == ((look[Param.EXPOSURE] * 100).roundToInt() / 100f)
                    Box(
                        m.semantics { contentDescription = tr(R.string.exposure_value, signed(values[i])); selected = current }
                            .clickable(role = Role.Button) { haptics.success(); model.look { it.with(Param.EXPOSURE, values[i]) }; onClose() },
                        Alignment.BottomCenter,
                    ) {
                        shots[i]?.let { shot ->
                            val picture = remember(shot) { shot.asImageBitmap() }
                            Canvas(Modifier.fillMaxSize()) {
                                val n = values.size
                                val offset = if (wide) IntOffset(shot.width * i / n, 0) else IntOffset(0, shot.height * i / n)
                                val part = if (wide) IntSize(shot.width / n, shot.height) else IntSize(shot.width, shot.height / n)
                                drawImage(picture, offset, part, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                            }
                        }
                        Engraved(signed(values[i]), Modifier.padding(6.dp).then(if (current) Modifier.border(1.dp, Tokens.colors.accent, Tokens.Radius.frame) else Modifier))
                    }
                }
                if (wide) Row(Modifier.size(fit)) { values.indices.forEach { band(it, Modifier.weight(1f).fillMaxSize()) } }
                else Column(Modifier.size(fit)) { values.indices.forEach { band(it, Modifier.weight(1f).fillMaxSize()) } }
            }
        }
    }
}
