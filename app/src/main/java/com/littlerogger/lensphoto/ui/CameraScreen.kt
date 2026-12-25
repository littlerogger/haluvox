package com.littlerogger.lensphoto.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterFrames
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlipCameraAndroid
import androidx.compose.material.icons.outlined.Grid3x3
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.CameraUi
import com.littlerogger.lensphoto.EditorUi
import com.littlerogger.lensphoto.EditorViewModel
import com.littlerogger.lensphoto.ShotRatio
import com.littlerogger.lensphoto.camera.LiveCamera
import com.littlerogger.lensphoto.model.Cameras
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FrameStyle
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.render.LiveRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

private val NEEDED = buildList {
    add(Manifest.permission.CAMERA)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

private fun allowed(context: Context) = NEEDED.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun CameraScreen(model: EditorViewModel, ui: EditorUi, onClose: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ready = allowed(context) }
    LifecycleResumeEffect(Unit) { ready = allowed(context); onPauseOrDispose { } }
    LaunchedEffect(Unit) { if (!ready) ask.launch(NEEDED.toTypedArray()) }
    BackHandler(onBack = onClose)
    if (ready) Viewfinder(model, ui, onClose)
    else Column(Modifier.fillMaxSize().safeDrawingPadding(), Arrangement.Center) {
        AccessCard("Câmera desligada", "Para ver o filme ao vivo, o LensPhoto precisa usar a câmera.", "Permitir câmera") {
            val asks = NEEDED.any { (context as Activity).shouldShowRequestPermissionRationale(it) }
            if (asks) ask.launch(NEEDED.toTypedArray()) else openSettings(context)
        }
        TextButton(onClick = onClose, Modifier.padding(8.dp)) { Text("Voltar") }
    }
}

private enum class Flash(val mode: Int, val icon: ImageVector, val label: String) {
    OFF(ImageCapture.FLASH_MODE_OFF, Icons.Outlined.FlashOff, "Flash desligado"),
    AUTO(ImageCapture.FLASH_MODE_AUTO, Icons.Outlined.FlashAuto, "Flash automático"),
    ON(ImageCapture.FLASH_MODE_ON, Icons.Outlined.FlashOn, "Flash ligado"),
}

@Composable
private fun Viewfinder(model: EditorViewModel, ui: EditorUi, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state by model.camera.collectAsStateWithLifecycle()
    val renderer = remember { LiveRenderer() }
    val camera = remember { LiveCamera(context.applicationContext, renderer) }

    var front by rememberSaveable { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(Flash.OFF) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var timer by rememberSaveable { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var focus by remember { mutableStateOf<Offset?>(null) }
    var light by remember { mutableFloatStateOf(0f) }
    var countdown by remember { mutableIntStateOf(0) }
    var shooting by remember { mutableStateOf<Job?>(null) }
    var side by rememberSaveable { mutableFloatStateOf(MAX_SIDE) }
    val blink = remember { Animatable(0f) }

    DisposableEffect(Unit) {
        renderer.onFrame = { running = true }
        renderer.onSlow = { side = maxOf(MIN_SIDE, side * 0.7f) }
        view.keepScreenOn = true
        val activity = context as? Activity
        val before = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // A tela fica parada em pé; a foto sai certa mesmo com o celular deitado.
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val turning = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) camera.turnTo(rotationFor(degrees))
            }
        }
        turning.enable()
        onDispose {
            turning.disable()
            activity?.requestedOrientation = before
            view.keepScreenOn = false
            renderer.onFrame = null
            renderer.onSlow = null
            camera.stop()
            renderer.close()
        }
    }
    LaunchedEffect(front) {
        running = false; zoom = 1f; light = 0f; focus = null
        try {
            front = camera.start(owner, front)
            hasFlash = camera.hasFlash
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("LensPhoto", "câmera", e)
            model.message("Não foi possível abrir a câmera")
        }
    }
    LaunchedEffect(state.style) { renderer.setStyle(state.style, model.lut(state.style)) }
    // As miniaturas acompanham a cena, sem gastar bateria a cada quadro.
    LaunchedEffect(running) {
        while (running) {
            delay(700)
            renderer.snapshot()?.let { model.cameraThumbs(it) }
            delay(4000)
        }
    }
    LaunchedEffect(focus, light) { if (focus != null) { delay(3500); focus = null } }

    fun shoot() {
        shooting?.let { if (countdown > 0) { it.cancel(); shooting = null; countdown = 0 }; return }
        shooting = scope.launch {
            try {
                for (left in timer downTo 1) { countdown = left; delay(1000) }
                countdown = 0
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                launch { blink.snapTo(1f); blink.animateTo(0f, tween(220)) }
                val taken = state
                model.develop(camera.shoot(model.newShotFile(), if (hasFlash) flash.mode else ImageCapture.FLASH_MODE_OFF), taken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("LensPhoto", "disparo", e)
                model.message("A foto não saiu. Tente de novo.")
            } finally {
                shooting = null
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fechar câmera") }
            IconButton(onClick = { flash = Flash.entries[(flash.ordinal + 1) % 3] }, enabled = hasFlash) {
                Icon(if (hasFlash) flash.icon else Icons.Outlined.FlashOff, flash.label, tint = if (hasFlash && flash != Flash.OFF) Amber else Muted)
            }
            TextButton(onClick = { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } }) {
                Icon(Icons.Outlined.Timer, "Temporizador", tint = if (timer > 0) Amber else Muted)
                if (timer > 0) Text("${timer}s", Modifier.padding(start = 4.dp), color = Amber)
            }
            IconButton(onClick = { grid = !grid }) { Icon(Icons.Outlined.Grid3x3, "Grade", tint = if (grid) Amber else Muted) }
            TextButton(onClick = { model.camera { it.copy(ratio = ShotRatio.entries[(it.ratio.ordinal + 1) % ShotRatio.entries.size]) } }) {
                Text(state.ratio.label, Modifier.semantics { contentDescription = "Proporção ${state.ratio.label}" }, color = Cream, style = EdgePrint, fontSize = 14.sp)
            }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val portrait = LocalView.current.resources.configuration.let { it.screenHeightDp >= it.screenWidthDp }
            val ratio = if (portrait) 1 / state.ratio.value else state.ratio.value
            val wide = minOf(maxWidth, maxHeight * ratio)
            val density = LocalDensity.current
            // Resolução de trabalho: nítida na tela sem pesar no processador gráfico.
            val pixels = with(density) {
                val w = wide.toPx()
                val h = w / ratio
                val scale = minOf(1f, side / max(w, h))
                IntSize((w * scale).roundToInt(), (h * scale).roundToInt())
            }
            Box(Modifier.size(wide, wide / ratio)) {
                // Sem o recorte, a superfície apaga tudo o que foi desenhado antes dela na janela inteira.
                AndroidExternalSurface(Modifier.fillMaxSize().clipToBounds(), surfaceSize = pixels) {
                    onSurface { surface, width, height ->
                        renderer.setOutput(surface, width, height)
                        surface.onChanged { w, h -> renderer.setOutput(surface, w, h) }
                        surface.onDestroyed { renderer.setOutput(null) }
                    }
                }
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { at ->
                                focus = at
                                camera.focus(at, Size(size.width.toFloat(), size.height.toFloat()), view.display)
                            }
                        }
                        .pointerInput(Unit) { detectTransformGestures { _, _, factor, _ -> if (factor != 1f) camera.zoomBy(factor)?.let { zoom = it } } }
                        .drawBehind {
                            if (grid) for (i in 1..2) {
                                val line = Cream.copy(alpha = 0.35f)
                                drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
                                drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
                            }
                            focus?.let { drawCircle(Amber, 34.dp.toPx(), it, style = Stroke(1.5.dp.toPx())) }
                            if (blink.value > 0) drawRect(Color.Black.copy(alpha = blink.value))
                        },
                )
                if (!running) Box(Modifier.fillMaxSize().background(Ink), Alignment.Center) { CircularProgressIndicator(color = Amber) }
                if (countdown > 0) Text("$countdown", Modifier.align(Alignment.Center), fontSize = 96.sp, fontWeight = FontWeight.Bold, color = Cream)
                if (zoom > 1.01f || zoom < 0.99f) Badge("%.1fx".format(zoom), Modifier.align(Alignment.TopCenter))
                if (state.analyzing) Badge("Olhando a cena…", Modifier.align(Alignment.BottomCenter))
                LightSlider(focus != null, light, Modifier.align(Alignment.BottomCenter)) { light = it; camera.brightness(it) }
            }
        }

        StyleStrip(model, ui, state) { scope.launch { renderer.snapshot()?.let(model::suggestForCamera) } }

        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val last = state.lastShot
            Box(
                Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(PanelHigh)
                    .clickable { if (last != null) model.openShot(last) else onClose() },
                Alignment.Center,
            ) {
                val thumb = last?.thumb
                if (thumb != null) Image(remember(thumb) { thumb.asImageBitmap() }, "Abrir a última foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Outlined.PhotoLibrary, "Galeria", tint = Muted)
                if (state.developing > 0) CircularProgressIndicator(Modifier.size(30.dp), color = Amber, strokeWidth = 3.dp)
            }
            Canvas(
                Modifier.size(76.dp).clip(CircleShape).clickable(enabled = running, onClick = ::shoot)
                    .semantics { contentDescription = if (countdown > 0) "Cancelar" else "Fotografar" },
            ) {
                drawCircle(Cream, style = Stroke(4.dp.toPx()), radius = size.minDimension / 2 - 2.dp.toPx())
                drawCircle(if (countdown > 0) Red else if (running) Amber else PanelHigh, radius = size.minDimension / 2 - 9.dp.toPx())
            }
            IconButton(onClick = { front = !front }, Modifier.size(54.dp).background(PanelHigh, CircleShape)) {
                Icon(Icons.Outlined.FlipCameraAndroid, "Virar câmera")
            }
        }
    }
}

@Composable
private fun LightSlider(visible: Boolean, value: Float, modifier: Modifier, onChange: (Float) -> Unit) =
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.padding(16.dp).fillMaxWidth().background(Ink.copy(alpha = 0.6f), CircleShape).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.WbSunny, "Claridade", Modifier.size(20.dp), tint = Amber)
            Slider(value, onChange, Modifier.padding(start = 10.dp), valueRange = -1f..1f)
        }
    }

@Composable
private fun Badge(text: String, modifier: Modifier) =
    Text(text, modifier.padding(12.dp).background(Ink.copy(alpha = 0.65f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp), color = Amber, style = EdgePrint)

private class Option(val id: String, val title: String, val look: Look)

private const val SCENE = "Para a cena"
private const val CAMERAS = "Câmeras"
private const val FAVORITES = "Favoritos"
private const val MINE = "Minhas"
private const val MONO = "P&B"

@Composable
private fun StyleStrip(model: EditorViewModel, ui: EditorUi, state: CameraUi, onSuggest: () -> Unit) {
    var group by rememberSaveable { mutableStateOf(CAMERAS) }
    val groups = remember { listOf(SCENE, CAMERAS, FAVORITES, MINE) + model.catalog.brands.take(2) + MONO + model.catalog.brands.drop(2) }
    val options = remember(group, ui.library, state.suggestions) {
        fun List<Film>.options() = map { Option(it.id, it.name, Look(lut = it.normal.lut, strength = it.defaultStrength)) }
        val films = model.catalog.films
        when (group) {
            SCENE -> state.suggestions.map { Option(it.id, it.title, it.look) }
            CAMERAS -> Cameras.all.map { Option(it.id, it.name, it.look(model.catalog)) }
            FAVORITES -> (films + ui.library.customFilms).filter { it.id in ui.library.favorites }.options()
            MINE -> ui.library.recipes.map { Option(it.id, it.name, it.look) } + ui.library.customFilms.options()
            MONO -> films.filter { it.mono }.options()
            else -> films.filter { it.brand == group }.options()
        }
    }
    val name = remember(state.style, ui.library) {
        val style = state.style
        Cameras.all.find { it.look(model.catalog) == style }?.name ?: ui.library.recipes.find { it.look == style }?.name
            ?: model.filmOf(style.lut)?.fullName ?: "Sem filme"
    }
    val list = rememberLazyListState()
    LaunchedEffect(group, state.suggestions) { list.requestScrollToItem(0) }

    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = EdgePrint, color = Amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val extras = listOfNotNull("moldura".takeIf { state.style.frame != FrameStyle.NONE }, "data".takeIf { state.style.dateStamp })
            if (extras.isNotEmpty()) Row(
                Modifier.clip(CircleShape).clickable { model.camera { it.copy(extras = !it.extras) } }.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val color = if (state.extras) Cream else Muted
                Icon(Icons.Outlined.FilterFrames, null, Modifier.size(16.dp), tint = color)
                Text((if (state.extras) "Com " else "Sem ") + extras.joinToString(" e ") + " na foto", Modifier.padding(start = 6.dp), fontSize = 12.sp, color = color)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups) { g -> Chip(g, g == group) { group = g; if (g == SCENE) onSuggest() } }
        }
        LazyRow(Modifier.height(88.dp), list, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (group == SCENE) item { StyleTile("Sugerir de novo", false, null, Icons.Outlined.AutoAwesome, onSuggest) }
            else item { StyleTile("Sem filme", state.style == Look(), rememberThumb(model, ui, Look())) { model.cameraStyle(Look()) } }
            items(options, key = { it.id }) { o -> StyleTile(o.title, state.style == o.look, rememberThumb(model, ui, o.look)) { model.cameraStyle(o.look) } }
            if (options.isEmpty() && group in setOf(FAVORITES, MINE)) item {
                Text(
                    if (group == FAVORITES) "No editor, segure um filme\npara favoritar." else "Salve receitas no editor,\nem Câmeras › Minhas receitas.",
                    Modifier.padding(12.dp), color = Muted, fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun StyleTile(title: String, selected: Boolean, thumb: android.graphics.Bitmap?, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(64.dp).clip(shape).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(shape).background(PanelHigh).border(if (selected) 2.5.dp else 0.dp, if (selected) Amber else PanelHigh, shape), Alignment.Center) {
            if (thumb != null) Image(remember(thumb) { thumb.asImageBitmap() }, null, Modifier.fillMaxSize().padding(if (selected) 2.5.dp else 0.dp).clip(shape), contentScale = ContentScale.Crop)
            if (icon != null) Icon(icon, null, tint = Amber)
        }
        Text(title, Modifier.fillMaxWidth().padding(top = 3.dp), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = if (selected) Amber else Cream)
    }
}

/** Lado maior da imagem ao vivo; diminui sozinho em aparelhos lentos. */
private const val MAX_SIDE = 1280f
private const val MIN_SIDE = 480f

/** Posição do aparelho (graus no sentido horário) para a rotação que o CameraX espera. */
internal fun rotationFor(degrees: Int) = when (degrees) {
    in 45 until 135 -> Surface.ROTATION_270
    in 135 until 225 -> Surface.ROTATION_180
    in 225 until 315 -> Surface.ROTATION_90
    else -> Surface.ROTATION_0
}
