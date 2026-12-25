package com.littlerogger.lensphoto.ui

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.littlerogger.lensphoto.model.Mark
import com.littlerogger.lensphoto.render.Marks
import com.littlerogger.lensphoto.ui.kit.Picture
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private const val MAX_ZOOM = 6f

/** Mantém a foto ampliada dentro da tela. */
internal fun limitPan(pan: Offset, zoom: Float, size: Size): Offset {
    val reach = (zoom - 1) / 2
    return Offset(pan.x.coerceIn(-size.width * reach, size.width * reach), pan.y.coerceIn(-size.height * reach, size.height * reach))
}

private fun fitted(image: Bitmap, width: Dp, height: Dp): DpSize {
    val scale = minOf(width.value / image.width, height.value / image.height).coerceAtLeast(0f)
    return DpSize((image.width * scale).dp, (image.height * scale).dp)
}

/** Foto ajustada ao espaço; [content] ocupa exatamente a área da foto. */
@Composable
fun FittedStage(image: Bitmap, modifier: Modifier = Modifier, padding: Dp = 0.dp, content: @Composable BoxScope.() -> Unit) =
    BoxWithConstraints(modifier.padding(padding), Alignment.Center) {
        Box(Modifier.size(fitted(image, maxWidth, maxHeight))) {
            Picture(image, Modifier.fillMaxSize(), "Foto", ContentScale.FillBounds)
            content()
        }
    }

/**
 * Foto com gestos: toque, dois dedos para ampliar, segurar para ver [original], [onSwipe] ao deslizar para o lado
 * e, com [doubleTap], dois toques para aproximar. Sem ampliação e sem [onSwipe], arrastar com um dedo fica livre
 * para quem estiver em volta (ex.: passar fotos). [overlay] é desenhado na área exata da foto e amplia com ela.
 */
@Composable
fun ZoomableImage(
    image: Bitmap, modifier: Modifier = Modifier, original: Bitmap? = null, padding: Dp = 0.dp, doubleTap: Boolean = false,
    onSwipe: ((Int) -> Unit)? = null, overlay: @Composable BoxScope.() -> Unit = {}, onTap: () -> Unit,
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
        Box(
            Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                .size(fitted(shown, maxWidth - padding * 2, maxHeight - padding * 2)),
        ) {
            Picture(shown, Modifier.fillMaxSize(), if (comparing) "Foto original" else "Foto", ContentScale.FillBounds)
            if (!comparing) overlay()
        }
        if (comparing) Engraved("ORIGINAL", Modifier.align(Alignment.TopCenter).padding(12.dp))
    }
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
        Modifier.fillMaxSize().semantics { contentDescription = "Área dos textos e carimbos" }.pointerInput(Unit) {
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

/** Um dedo pinta o que vai sumir, dois ampliam. Os pontos saem em 0..1 da foto mostrada e o raio em fração do lado maior. */
@Composable
fun EraseStage(image: Bitmap, brush: Float, enabled: Boolean, modifier: Modifier, padding: Dp, onStroke: (List<Offset>, Float) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val trail = remember { mutableStateListOf<Offset>() }
    val thick by rememberUpdatedState(brush)
    val finish by rememberUpdatedState(onStroke)
    val ready by rememberUpdatedState(enabled)
    val color = Tokens.colors.accent
    LaunchedEffect(image) { trail.clear() }
    BoxWithConstraints(modifier.clipToBounds(), Alignment.Center) {
        val fit = fitted(image, maxWidth - padding * 2, maxHeight - padding * 2)
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = "Passe o dedo sobre o que quer apagar" }.pointerInput(fit) {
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
                Picture(image, Modifier.fillMaxSize(), "Foto", ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize()) {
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

/** Cobre tudo, inclusive as barras do sistema, sobre preto. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    BackHandler(onBack = onClose)
    HideSystemBars()
    DarkRoom {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }, Alignment.Center, content = content)
    }
}

@Composable
fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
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
