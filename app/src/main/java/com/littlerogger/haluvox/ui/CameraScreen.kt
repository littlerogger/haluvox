package com.littlerogger.haluvox.ui

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.CameraUi
import com.littlerogger.haluvox.CameraViewModel
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.ShotRatio
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.camera.LiveCamera
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.MovieWriter
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.LocalMoving
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.PrecisionRulerSlider
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.Rolling
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.TextTab
import com.littlerogger.haluvox.ui.kit.FADE
import com.littlerogger.haluvox.ui.kit.ViewfinderCorners
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import com.littlerogger.haluvox.ui.kit.shutter
import com.littlerogger.haluvox.ui.kit.timeScale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val NEEDED = buildList {
    add(Manifest.permission.CAMERA)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

private fun has(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
private fun allowed(context: Context) = NEEDED.all { has(context, it) }

@Composable
fun CameraScreen(model: CameraViewModel, onClose: () -> Unit, onOpen: (String) -> Unit, onGallery: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(allowed(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ready = allowed(context); refused = !ready }
    LifecycleResumeEffect(Unit) { ready = allowed(context); onPauseOrDispose { } }
    LaunchedEffect(Unit) { if (!ready) ask.launch(NEEDED.toTypedArray()) }
    HideSystemBars()
    val c = Tokens.colors
    Box(Modifier.fillMaxSize().background(c.canvas)) {
        if (ready) Viewfinder(model, onClose, onOpen, onGallery)
        else Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.Center) {
            val blocked = refused && NEEDED.none { context.activity()?.shouldShowRequestPermissionRationale(it) == true }
            ViewfinderCorners(Modifier.fillMaxWidth().height(340.dp)) {
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr(R.string.camera_off), style = Tokens.Type.micro, color = c.text)
                    Text(
                        tr(R.string.camera_why), Modifier.padding(top = 10.dp, bottom = 22.dp),
                        style = Tokens.Type.body, color = c.secondary, textAlign = TextAlign.Center,
                    )
                    if (blocked) PrimaryButton(tr(R.string.open_settings), Modifier.fillMaxWidth()) { openSettings(context) }
                    else PrimaryButton(tr(R.string.camera_allow), Modifier.fillMaxWidth()) { ask.launch(NEEDED.toTypedArray()) }
                    SecondaryButton(tr(R.string.back), Modifier.padding(top = 10.dp).fillMaxWidth(), onClick = onClose)
                }
            }
        }
    }
}

private enum class Flash(val mode: Int, val icon: ImageVector, private val word: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF, Icons.FlashOff, R.string.flash_off),
    AUTO(ImageCapture.FLASH_MODE_AUTO, Icons.Flash, R.string.flash_auto),
    ON(ImageCapture.FLASH_MODE_ON, Icons.Flash, R.string.flash_on);

    val label get() = tr(word)
}

@Composable
private fun Viewfinder(model: CameraViewModel, onClose: () -> Unit, onOpen: (String) -> Unit, onGallery: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val c = Tokens.colors
    val state by model.ui.collectAsStateWithLifecycle()
    val renderer = remember { LiveRenderer() }
    val camera = remember { LiveCamera(context.applicationContext, renderer) }

    var front by rememberSaveable { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(Flash.OFF) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var timer by rememberSaveable { mutableIntStateOf(0) }
    var filming by rememberSaveable { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var focus by remember { mutableStateOf<Offset?>(null) }
    var light by remember { mutableFloatStateOf(0f) }
    var countdown by remember { mutableIntStateOf(0) }
    var shooting by remember { mutableStateOf<Job?>(null) }
    var side by rememberSaveable { mutableFloatStateOf(MAX_SIDE) }
    var held by remember { mutableIntStateOf(0) }
    var output by remember { mutableStateOf(IntSize.Zero) }
    var movie by remember { mutableStateOf<MovieWriter?>(null) }
    var starting by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(0L) }
    var seconds by remember { mutableIntStateOf(0) }
    val moving = LocalMoving.current
    /** O obturador do visor: 0 fechado, 1 fora da vista. */
    val blades = remember { Animatable(0f) }
    val aim = remember { Animatable(1f) }
    var framing by remember { mutableStateOf(state.ratio) }
    var waiting by remember { mutableStateOf(false) }
    val shut = tween<Float>(110, easing = LinearEasing)
    val opening = tween<Float>(380, easing = Tokens.Motion.easing)

    fun stopMovie() {
        val writer = movie ?: return
        movie = null
        haptics.detent()
        model.finish(writer, renderer)
    }

    DisposableEffect(Unit) {
        renderer.onFrame = { running = true }
        renderer.onSlow = { side = maxOf(MIN_SIDE, side * 0.7f) }
        view.keepScreenOn = true
        val activity = context.activity()
        val before = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // A tela fica parada em pé; a foto sai certa mesmo com o celular deitado.
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val turning = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                camera.turnTo(rotationFor(degrees))
                held = (degrees + 45) / 90 % 4 * 90
            }
        }
        turning.enable()
        onDispose {
            turning.disable()
            activity?.requestedOrientation = before
            view.keepScreenOn = false
            renderer.onFrame = null
            renderer.onSlow = null
            movie?.let { renderer.unrecord(it.surface); model.finish(it) }
            camera.stop()
            renderer.close()
        }
    }
    // Sair do app no meio da gravação fecha e guarda o vídeo; no meio da contagem, desiste dela.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        movie?.let { movie = null; renderer.unrecord(it.surface); model.finish(it) }
        if (countdown > 0) { shooting?.cancel(); shooting = null; countdown = 0 }
    }
    LaunchedEffect(front) {
        running = false; zoom = 1f; light = 0f; focus = null
        renderer.hush(true)
        try {
            front = camera.start(owner, front)
            hasFlash = camera.hasFlash
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Haluvox", "câmera", e)
            renderer.hush(false) // se a outra continua ligada, o visor volta com ela
            model.say(tr(R.string.camera_failed))
        }
    }
    // Abre quando a câmera dá a primeira imagem; ao virar, fecha até a outra chegar.
    LaunchedEffect(running) {
        if (running) { waiting = false; if (moving) blades.animateTo(1f, tween(620, easing = Tokens.Motion.easing)) else blades.snapTo(1f) }
        else { if (moving) blades.animateTo(0f, shut) else blades.snapTo(0f); delay(700); waiting = true }
    }
    val worn = remember { arrayOf(state.style) }
    LaunchedEffect(state.style, state.chance) {
        val fade = if (moving && running && worn[0] != state.style) (FADE * timeScale(context)).toLong() else 0
        val stock = model.stock(state.style)
        worn[0] = state.style
        renderer.setStyle(state.style, stock, state.chance, fade)
    }
    LaunchedEffect(state.ratio) {
        if (framing != state.ratio) {
            if (moving && running) blades.animateTo(0f, shut)
            framing = state.ratio
            if (moving && running) delay(90)
        }
        // Também quando o formato volta antes de o obturador fechar: ele não pode parar no meio.
        if (moving && running && blades.targetValue < 1f) blades.animateTo(1f, opening)
    }
    LaunchedEffect(focus) { if (focus != null) { aim.snapTo(1.7f); aim.animateTo(1f, Tokens.Motion.long()) } }
    // As miniaturas acompanham a cena, sem gastar bateria a cada quadro nem disputar a placa de vídeo com a gravação.
    LaunchedEffect(running, movie == null) {
        while (running && movie == null) {
            delay(700)
            renderer.snapshot()?.let { model.thumbs.show(it) }
            delay(4000)
        }
    }
    LaunchedEffect(focus, light) { if (focus != null) { delay(4000); focus = null } }
    LaunchedEffect(movie) { while (movie != null) { seconds = ((SystemClock.elapsedRealtime() - started) / 1000).toInt(); delay(250) } }

    fun roll(sound: Boolean) {
        if (output == IntSize.Zero || movie != null || starting) return
        starting = true
        scope.launch {
            var writer: MovieWriter? = null
            try {
                withContext(Dispatchers.IO) {
                    val (w, h) = MovieWriter.size(output.width, output.height, MOVIE_SIDE)
                    writer = MovieWriter(model.newFile("mp4"), w, h, 30, held, sound).also { renderer.record(it.surface, it.width, it.height) }
                }
                // Preparar a gravação leva um instante; se a pessoa saiu do app nesse meio-tempo, nada fica gravando.
                if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) { writer?.let { model.discard(it, renderer) }; return@launch }
                started = SystemClock.elapsedRealtime()
                seconds = 0
                movie = writer
                haptics.detent()
            } catch (e: CancellationException) {
                writer?.let { model.discard(it, renderer) }
                throw e
            } catch (e: Exception) {
                writer?.let { model.discard(it, renderer) }
                model.report(e, tr(R.string.record_failed))
            } finally {
                starting = false
            }
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) model.say(tr(R.string.no_sound))
        roll(granted)
    }

    fun shoot() {
        shooting?.let { if (countdown > 0) { it.cancel(); shooting = null; countdown = 0 }; return }
        shooting = scope.launch {
            try {
                for (left in timer downTo 1) { countdown = left; haptics.tick(); delay(1000) }
                countdown = 0
                if (filming) {
                    if (has(context, Manifest.permission.RECORD_AUDIO)) roll(true) else microphone.launch(Manifest.permission.RECORD_AUDIO)
                    return@launch
                }
                haptics.hold()
                launch { blades.animateTo(0f, tween(if (moving) 60 else 0, easing = LinearEasing)); blades.animateTo(1f, tween(if (moving) 260 else Tokens.Motion.NORMAL, easing = Tokens.Motion.easing)) }
                val taken = state
                model.develop(camera.shoot(model.newFile("jpg"), if (hasFlash) flash.mode else ImageCapture.FLASH_MODE_OFF), taken)
                model.change { it.copy(chance = Chance.random()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.report(e, tr(R.string.shot_failed))
            } finally {
                shooting = null
            }
        }
    }
    /** Sair logo depois do disparo espera a foto chegar da câmera, senão ela se perderia. */
    fun leave(then: () -> Unit) {
        val shot = shooting
        when {
            leaving -> return
            shot == null || countdown > 0 -> then()
            else -> {
                leaving = true
                scope.launch {
                    withTimeoutOrNull(5000) { shot.join() }
                    leaving = false
                    then()
                }
            }
        }
    }
    BackHandler { if (movie != null) stopMovie() else leave(onClose) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconTap(Icons.Close, tr(R.string.camera_close), enabled = movie == null) { leave(onClose) }
            if (movie != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(end = 8.dp).size(8.dp).background(c.danger, CircleShape))
                    Text("%02d:%02d".format(seconds / 60, seconds % 60), style = Tokens.Type.value, color = c.text)
                }
                Box(Modifier.size(48.dp))
            } else {
                IconTap(if (hasFlash) flash.icon else Icons.FlashOff, flash.label, enabled = hasFlash && !filming, tint = if (flash != Flash.OFF) c.accent else c.text, size = 20.dp) { flash = Flash.entries[(flash.ordinal + 1) % 3] }
                Row(
                    Modifier.height(48.dp).clip(CircleShape).clickable(role = Role.Button) { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } }.padding(horizontal = 12.dp)
                        .semantics { contentDescription = if (timer == 0) tr(R.string.timer_off) else tr(R.string.timer_seconds, timer) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Timer, null, Modifier.size(20.dp), tint = if (timer > 0) c.accent else c.text)
                    if (timer > 0) Text("$timer", Modifier.padding(start = 4.dp), style = Tokens.Type.code, color = c.accent)
                }
                IconTap(Icons.Grid, tr(R.string.grid), tint = if (grid) c.accent else c.text, size = 20.dp) { grid = !grid }
                Box(
                    Modifier.height(48.dp).clip(CircleShape).clickable(role = Role.Button) { model.change { it.copy(ratio = ShotRatio.entries[(it.ratio.ordinal + 1) % ShotRatio.entries.size]) } }
                        .padding(horizontal = 14.dp).semantics { contentDescription = tr(R.string.ratio, state.ratio.label) },
                    Alignment.Center,
                ) { Text(state.ratio.label, style = Tokens.Type.value, color = c.text) }
            }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val portrait = LocalView.current.resources.configuration.let { it.screenHeightDp >= it.screenWidthDp }
            val ratio = if (portrait) 1 / framing.value else framing.value
            val wide = minOf(maxWidth, maxHeight * ratio)
            val density = LocalDensity.current
            // Resolução de trabalho: nítida na tela sem pesar no processador gráfico.
            val pixels = with(density) {
                val w = wide.toPx()
                val h = w / ratio
                val scale = minOf(1f, side / max(w, h))
                IntSize((w * scale).roundToInt(), (h * scale).roundToInt())
            }
            LaunchedEffect(pixels) { output = pixels }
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
                                val line = c.text.copy(alpha = 0.3f)
                                drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
                                drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
                            }
                            focus?.let {
                                val r = 30.dp.toPx() * aim.value
                                drawRect(c.accent, it - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(1.5.dp.toPx()))
                            }
                            shutter(blades.value)
                        },
                )
                if (waiting && !running) ProgressLine(null, Modifier.align(Alignment.Center).size(120.dp, 2.dp))
                AnimatedContent(countdown, Modifier.align(Alignment.Center), { scaleIn(Tokens.Motion.long(), 1.7f) + fadeIn(Tokens.Motion.quick()) togetherWith scaleOut(Tokens.Motion.normal(), 0.6f) + fadeOut(Tokens.Motion.quick()) }, contentAlignment = Alignment.Center) { left ->
                    if (left > 0) Text("$left", style = Tokens.Type.value.copy(fontSize = 88.sp, lineHeight = 96.sp), color = c.text)
                }
                if (zoom > 1.01f || zoom < 0.99f) Engraved("%.1f×".format(Words.locale, zoom), Modifier.align(Alignment.TopCenter).padding(12.dp))
                if (state.analyzing) Engraved(tr(R.string.reading_scene), Modifier.align(Alignment.BottomCenter).padding(12.dp))
                LightRuler(focus != null, light, Modifier.align(Alignment.BottomCenter)) { light = it; camera.brightness(it) }
            }
        }

        StyleArea(model, state, filming) { scope.launch { renderer.snapshot()?.let(model::suggest) } }

        Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.Center) {
            TextTab(tr(R.string.photo), !filming) { if (movie == null && countdown == 0) filming = false }
            TextTab(tr(R.string.video), filming) { if (countdown == 0) filming = true }
        }
        val flipped by animateFloatAsState(if (front) 180f else 0f, Tokens.Motion.long())
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val last = state.lastShot
            Box(
                Modifier.size(52.dp).clip(Tokens.Radius.frame).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.frame)
                    .clickable(enabled = movie == null, role = Role.Button) {
                        if (last?.project != null) leave { onOpen(last.project) } else if (last?.movie != null) openMovie(context, last.movie) else leave(onGallery)
                    }.semantics { contentDescription = if (last == null) tr(R.string.gallery) else tr(R.string.last_shot) },
                Alignment.Center,
            ) {
                // O filme avança: a foto nova empurra a anterior.
                AnimatedContent(last, Modifier.fillMaxSize(), { slideInHorizontally(Tokens.Motion.long()) { it } togetherWith slideOutHorizontally(Tokens.Motion.long()) { -it } }, Alignment.Center) { shot ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        shot?.thumb?.let { Picture(it, Modifier.fillMaxSize()) }
                        if (shot?.thumb == null) Icon(Icons.Images, null, Modifier.size(20.dp), tint = c.secondary)
                        if (shot?.movie != null) Icon(Icons.Play, null, Modifier.size(18.dp), tint = c.text)
                    }
                }
                if (state.developing > 0) ProgressLine(null, Modifier.align(Alignment.BottomCenter))
            }
            Shutter(running, countdown > 0, filming, movie != null) { if (movie != null) stopMovie() else shoot() }
            IconTap(Icons.SwitchCamera, tr(R.string.camera_flip), Modifier.size(52.dp).graphicsLayer { rotationZ = flipped }, enabled = movie == null && countdown == 0) { front = !front }
        }
    }
}

@Composable
private fun LightRuler(visible: Boolean, value: Float, modifier: Modifier, onChange: (Float) -> Unit) =
    AnimatedVisibility(visible, modifier, enter = fadeIn(Tokens.Motion.quick()), exit = fadeOut(Tokens.Motion.quick())) {
        PrecisionRulerSlider(
            tr(R.string.light), value, onChange, {}, Modifier.background(Tokens.colors.glass).padding(top = 8.dp), min = -1f, step = 0.02f,
            format = { "%+.1f EV".format(Words.locale, it * 2).replace('-', '−') },
        )
    }

@Composable
private fun Shutter(ready: Boolean, waiting: Boolean, filming: Boolean, recording: Boolean, onClick: () -> Unit) {
    val c = Tokens.colors
    val inner by animateDpAsState(if (recording) 28.dp else 60.dp, Tokens.Motion.normal())
    val corner by animateDpAsState(if (recording) 6.dp else 30.dp, Tokens.Motion.normal())
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val squeeze by animateFloatAsState(if (pressed) 0.86f else 1f, tween(90))
    val fill by animateColorAsState(if (!ready) c.strong else if (filming || waiting) c.danger else c.text, Tokens.Motion.normal())
    Box(
        Modifier.size(76.dp).clip(CircleShape).border(2.dp, c.text, CircleShape).clickable(source, LocalIndication.current, enabled = ready, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (waiting) tr(R.string.cancel) else if (recording) tr(R.string.stop_recording) else if (filming) tr(R.string.record_video) else tr(R.string.take_photo) },
        Alignment.Center,
    ) {
        Box(Modifier.size(inner).graphicsLayer { scaleX = squeeze; scaleY = squeeze }.background(fill, RoundedCornerShape(corner)))
        if (!filming && ready && !waiting) Box(Modifier.align(Alignment.TopCenter).padding(top = 15.dp).size(4.dp).background(c.accent, CircleShape))
    }
}

@Composable
private fun StyleArea(model: CameraViewModel, state: CameraUi, filming: Boolean, onSuggest: () -> Unit) {
    val context = LocalContext.current
    val c = Tokens.colors
    val library = context.core.library
    val saved by library.state.collectAsStateWithLifecycle()
    val name = remember(state.style, saved) { library.nameOf(state.style) }
    Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Rolling(name.uppercase(), Modifier.weight(1f)) { Text(it, Modifier.fillMaxWidth(), style = Tokens.Type.code, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (library.filmOf(state.style.lut)?.mono == true) Glass.entries.drop(1).forEach { g ->
            val on = state.style.glass == g
            Box(
                Modifier.size(38.dp, 34.dp).clip(CircleShape).clickable(role = Role.Checkbox) { model.style(state.style.copy(glass = if (on) Glass.NONE else g)) }
                    .semantics { contentDescription = tr(R.string.glass_named, g.label.lowercase()); selected = on },
                Alignment.Center,
            ) {
                Box(Modifier.size(16.dp).background(Color(g.color), CircleShape))
                if (on) Box(Modifier.size(24.dp).border(1.5.dp, c.accent, CircleShape))
            }
        }
        val extras = listOfNotNull(tr(R.string.border).takeIf { state.style.frame != FrameStyle.NONE }, tr(R.string.date).takeIf { state.style.dateStamp })
        // Moldura e data são desenhadas na foto pronta; o vídeo leva só o filme.
        if (extras.isNotEmpty() && !filming) Text(
            tr(if (state.extras) R.string.with_extras else R.string.without_extras, extras.reduce { a, b -> tr(if (state.extras) R.string.and else R.string.nor, a, b) }).uppercase(),
            Modifier.clip(Tokens.Radius.frame).clickable(role = Role.Switch) { model.change { it.copy(extras = !it.extras) } }.padding(horizontal = 8.dp, vertical = 8.dp),
            style = Tokens.Type.micro, color = if (state.extras) c.accent else c.secondary,
        )
    }
    StylePicker(
        library.catalog, saved, state.suggestions, model.thumbs, { it.look.copy(glass = state.style.glass) == state.style }, { model.pick(it.look) }, start = Groups.CAMERAS,
        noneSelected = state.style.copy(glass = Glass.NONE) == Look(), onNone = { model.style(Look()) },
        leading = { group -> if (group == Groups.FOR_YOU) actionTile(tr(R.string.read_scene), tr(R.string.read_scene_about), Icons.Sparkles, onClick = onSuggest) },
        onGroup = { if (it == Groups.FOR_YOU) onSuggest() },
    )
}

/** Lado maior da imagem ao vivo; diminui sozinho em aparelhos lentos. */
private const val MAX_SIDE = 1280f
private const val MIN_SIDE = 480f
private const val MOVIE_SIDE = 1280

/** Posição do aparelho (graus no sentido horário) para a rotação que o CameraX espera. */
internal fun rotationFor(degrees: Int) = when (degrees) {
    in 45 until 135 -> Surface.ROTATION_270
    in 135 until 225 -> Surface.ROTATION_180
    in 225 until 315 -> Surface.ROTATION_90
    else -> Surface.ROTATION_0
}
