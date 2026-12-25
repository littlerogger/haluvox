package com.littlerogger.lensphoto.ui

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 6f

/** Mantém a foto ampliada dentro da tela. */
internal fun limitPan(pan: Offset, zoom: Float, size: Size): Offset {
    val reach = (zoom - 1) / 2
    return Offset(pan.x.coerceIn(-size.width * reach, size.width * reach), pan.y.coerceIn(-size.height * reach, size.height * reach))
}

/**
 * Foto com gestos: toque, dois dedos para ampliar, segurar para ver [original] e, com [doubleTap], dois toques
 * para aproximar. Sem ampliação, arrastar com um dedo fica livre para quem estiver em volta (ex.: passar fotos).
 */
@Composable
fun ZoomableImage(
    image: Bitmap, modifier: Modifier = Modifier, original: Bitmap? = null,
    padding: Dp = 0.dp, doubleTap: Boolean = false, onTap: () -> Unit,
) {
    var comparing by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val tap by rememberUpdatedState(onTap)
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
            animate(0f, 1f) { t, _ ->
                zoom = fromZoom + (toZoom - fromZoom) * t
                pan = fromPan + (toPan - fromPan) * t
            }
        }
    }

    Box(
        modifier.clipToBounds().pointerInput(doubleTap) {
            val area = Size(size.width.toFloat(), size.height.toFloat())
            awaitEachGesture {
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
                while (currentEvent.changes.any { it.pressed }) {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    if (fingers > 1) comparing = false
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
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val shown = if (comparing) original ?: image else image
        Image(
            remember(shown) { shown.asImageBitmap() }, if (comparing) "Foto original" else "Foto",
            Modifier.fillMaxSize().padding(horizontal = padding).graphicsLayer {
                scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
            },
            contentScale = ContentScale.Fit,
        )
        if (comparing) Text(
            "ORIGINAL", Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(6.dp)).background(Ink.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 4.dp),
            color = Amber, style = EdgePrint,
        )
    }
}

/** Cobre tudo, inclusive as barras do sistema. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    BackHandler(onBack = onClose)
    HideSystemBars()
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }, Alignment.Center, content = content)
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
    LaunchedEffect(Unit) { delay(2500); visible = false }
    AnimatedVisibility(visible, modifier.padding(bottom = 40.dp), exit = fadeOut()) {
        Text(text, Modifier.clip(RoundedCornerShape(20.dp)).background(Ink.copy(alpha = 0.75f)).padding(horizontal = 16.dp, vertical = 8.dp), color = Cream, fontSize = 13.sp)
    }
}
