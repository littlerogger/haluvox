package com.littlerogger.haluvox.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.Cut
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.VideoUi
import com.littlerogger.haluvox.VideoViewModel
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.Clip
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.MovieWriter
import com.littlerogger.haluvox.render.Rhythm
import com.littlerogger.haluvox.render.Sound
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.Hairline
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.LocalMoving
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.Pill
import com.littlerogger.haluvox.ui.kit.PrecisionRulerSlider
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Segmented
import com.littlerogger.haluvox.ui.kit.TopBar
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import com.littlerogger.haluvox.ui.kit.timeScale
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Vídeo da galeria: em cima ele tocando já com o filme; embaixo o pedaço, o filme e, por fim, como salvar. */
@Composable
fun VideoScreen(model: VideoViewModel, onClose: () -> Unit) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val c = Tokens.colors
    val clip = ui.clip
    // Outro vídeo, enviado enquanto este estava para ser salvo, começa pelo corte.
    var saving by rememberSaveable(clip?.uri) { mutableStateOf(false) }
    fun leave() { model.close(); onClose() }
    // O vídeo não abriu: quem avisa é o aviso do app; aqui não há o que mostrar.
    LaunchedEffect(clip, ui.opening) { if (clip == null && !ui.opening) onClose() }
    BackHandler { if (ui.running) model.cancel() else if (saving) saving = false else leave() }
    KeepAwake(ui.running)

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr(if (saving) R.string.save_video else R.string.video), { if (ui.running) model.cancel() else if (saving) saving = false else leave() }) {
            if (clip != null && !saving) PrimaryButton(tr(R.string.save), Modifier.padding(end = 8.dp), height = 36.dp) { saving = true }
        }
        if (clip == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { ProgressLine(null, Modifier.size(140.dp, 2.dp)) }
            return@Column
        }
        val renderer = remember { LiveRenderer() }
        val context = LocalContext.current
        val player = remember(clip) { Projector(context, clip) { model.broken(it) } }
        DisposableEffect(player) { onDispose { player.close() } }
        DisposableEffect(renderer) { onDispose { renderer.close() } }
        LaunchedEffect(player) { renderer.play(clip.width, clip.height, clip.transfer)?.let(player::start) ?: model.broken(null) }
        LaunchedEffect(player, ui.cut) { player.cut = ui.cut }
        LaunchedEffect(player, ui.sound) { player.mute(!ui.sound) }
        LifecycleResumeEffect(player) { player.away = false; onPauseOrDispose { player.away = true; player.pause() } }
        // A placa de vídeo é uma só: enquanto o filme é copiado, a tela descansa.
        LaunchedEffect(player, ui.running) { if (ui.running) player.pause() }
        LaunchedEffect(player) { while (true) withFrameMillis { player.tick() } }
        val moving = LocalMoving.current
        val worn = remember { arrayOf(ui.style) }
        LaunchedEffect(ui.style, ui.rhythm, ui.chance) {
            val fade = if (moving && worn[0].lut != ui.style.lut) (FADE * timeScale(context)).toLong() else 0
            worn[0] = ui.style
            renderer.setStyle(ui.rhythm.dress(ui.style), model.stock(ui.style), ui.chance, fade, ui.rhythm)
        }

        Stage(clip, renderer, player, Modifier.weight(1f).fillMaxWidth(), !ui.running)
        Hairline()
        Column(Modifier.fillMaxWidth().background(c.surface)) {
            AnimatedContent(saving, transitionSpec = { fadeIn(Tokens.Motion.normal()) togetherWith fadeOut(Tokens.Motion.quick()) }, label = "painel") { last ->
                if (last) SavePanel(model, ui, clip) { model.close(); onClose() } else CutPanel(model, ui, clip, player)
            }
        }
    }
}

private const val FADE = 260

@Composable
private fun Stage(clip: Clip, renderer: LiveRenderer, player: Projector, modifier: Modifier, enabled: Boolean) = BoxWithConstraints(modifier.padding(12.dp), Alignment.Center) {
    val wide = minOf(maxWidth, maxHeight * clip.ratio)
    val pixels = with(LocalDensity.current) {
        val w = wide.toPx(); val h = w / clip.ratio
        val scale = minOf(1f, 1280 / maxOf(w, h))
        IntSize((w * scale).roundToInt().coerceAtLeast(2), (h * scale).roundToInt().coerceAtLeast(2))
    }
    val label = tr(if (player.playing) R.string.pause else R.string.play)
    Box(Modifier.size(wide, wide / clip.ratio), Alignment.Center) {
        AndroidExternalSurface(Modifier.fillMaxSize().clipToBounds(), surfaceSize = pixels) {
            onSurface { surface, width, height ->
                renderer.setOutput(surface, width, height)
                surface.onChanged { w, h -> renderer.setOutput(surface, w, h) }
                surface.onDestroyed { renderer.setOutput(null) }
            }
        }
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled, label, Role.Button) { player.toggle() }.semantics { contentDescription = label },
            Alignment.Center,
        ) {
            if (!player.ready) ProgressLine(null, Modifier.size(120.dp, 2.dp))
            else if (!player.playing && enabled) Box(Modifier.size(64.dp).background(Tokens.colors.glass, CircleShape), Alignment.Center) { Icon(Icons.Play, null, Modifier.size(24.dp), tint = Tokens.colors.text) }
        }
    }
}

/** Qual das pontas a régua está acertando. */
private enum class End { START, FINISH }

@Composable
private fun CutPanel(model: VideoViewModel, ui: VideoUi, clip: Clip, player: Projector) = Column {
    val c = Tokens.colors
    val library by model.library.collectAsStateWithLifecycle()
    var fine by rememberSaveable { mutableStateOf<End?>(null) }
    var detail by rememberSaveable { mutableStateOf(false) }
    fun trim(cut: Cut, at: Long) { model.change { it.copy(cut = cut) }; player.show(at) }

    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TimeTap(tr(R.string.cut_start), ui.cut.start, fine == End.START) { fine = if (fine == End.START) null else End.START }
        Text("–", Modifier.padding(horizontal = 2.dp), style = Tokens.Type.code, color = c.muted)
        TimeTap(tr(R.string.cut_end), ui.cut.end, fine == End.FINISH) { fine = if (fine == End.FINISH) null else End.FINISH }
        Text(clock(ui.cut.length), Modifier.weight(1f).padding(horizontal = 8.dp), style = Tokens.Type.code, color = c.secondary, textAlign = TextAlign.End)
        if (clip.sound != Sound.NONE) IconTap(if (ui.sound) Icons.Speaker else Icons.SpeakerOff, tr(if (ui.sound) R.string.sound_on else R.string.sound_off), tint = if (ui.sound) c.text else c.secondary, size = 20.dp) {
            model.change { it.copy(sound = !it.sound) }
        }
    }
    Timeline(ui, clip, player) { cut, at -> trim(cut, at) }
    AnimatedVisibility(fine != null, enter = expandVertically(Tokens.Motion.normal()) + fadeIn(Tokens.Motion.normal()), exit = shrinkVertically(Tokens.Motion.quick()) + fadeOut(Tokens.Motion.quick())) {
        // Num vídeo de dez minutos, um milímetro da linha do tempo são segundos: a régua anda de décimo em décimo.
        AnimatedContent(fine ?: End.START, transitionSpec = { fadeIn(Tokens.Motion.normal()) togetherWith fadeOut(Tokens.Motion.quick()) }, label = "ponta") { end ->
            val total = clip.millis / 1000f
            if (end == End.START) PrecisionRulerSlider(
                tr(R.string.cut_start), ui.cut.start / 1000f, { v -> ui.cut.startAt(v.millis()).let { trim(it, it.start) } }, player::resume, Modifier.padding(top = 8.dp), max = total, step = 0.1f, format = { clock(it.millis()) },
            ) else PrecisionRulerSlider(
                tr(R.string.cut_end), ui.cut.end / 1000f, { v -> ui.cut.endAt(v.millis(), clip.millis).let { trim(it, it.end) } }, player::resume, Modifier.padding(top = 8.dp), max = total, default = total, step = 0.1f, format = { clock(it.millis()) },
            )
        }
    }
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) {
        Rhythm.entries.forEach { r -> Pill(r.label, ui.rhythm == r) { model.change { it.copy(rhythm = r) } } }
    }
    val film = model.filmOf(ui.style.lut)
    AnimatedVisibility(detail && film != null, enter = expandVertically(Tokens.Motion.normal()) + fadeIn(Tokens.Motion.normal()), exit = shrinkVertically(Tokens.Motion.quick()) + fadeOut(Tokens.Motion.quick())) {
        PrecisionRulerSlider(
            tr(R.string.strength), ui.style.strength, { v -> model.change { it.copy(style = it.style.copy(strength = v)) } }, {}, Modifier.padding(top = 10.dp), default = film?.defaultStrength ?: 1f, format = ::percent,
        )
    }
    fun worn(look: Look) = look.lut == ui.style.lut && look.copy(frame = ui.style.frame, dateStamp = false, strength = ui.style.strength) == ui.style
    StylePicker(
        model.catalog, library, ui.suggestions, model.thumbs, { worn(it.look) }, { if (worn(it.look) && it.look.lut != null) detail = !detail else model.style(it.look) },
        Modifier.padding(top = 2.dp, bottom = 8.dp), noneSelected = ui.style == Look(), onNone = { model.style(Look()) },
    )
}

@Composable
private fun TimeTap(label: String, millis: Long, on: Boolean, onClick: () -> Unit) = Text(
    clock(millis), Modifier.clip(Tokens.Radius.frame).clickable(role = Role.Button, onClickLabel = tr(R.string.fine_tune), onClick = onClick).semantics { selected = on; contentDescription = "$label ${clock(millis)}" }.padding(horizontal = 6.dp, vertical = 12.dp),
    style = Tokens.Type.value, color = if (on) Tokens.colors.accent else Tokens.colors.text,
)

private enum class Grip { START, FINISH, WHOLE }

/** Os quadros do vídeo em fila. As pontas cortam; arrastar o meio leva o mesmo pedaço para outro lugar. */
@Composable
private fun Timeline(ui: VideoUi, clip: Clip, player: Projector, onCut: (Cut, Long) -> Unit) {
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val now by rememberUpdatedState(ui)
    val change by rememberUpdatedState(onCut)
    val total = clip.millis.toFloat()
    Box(
        // Sente o dedo também na margem, onde fica metade de cada ponta, e ali o gesto de voltar do Android não vale.
        Modifier.fillMaxWidth().height(54.dp).systemGestureExclusion().pointerInput(clip) {
            val edge = 26.dp.toPx(); val margin = 16.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val wide = size.width - 2 * margin
                fun x(millis: Long) = margin + millis / total * wide
                val cut = now.cut
                val fromStart = abs(down.position.x - x(cut.start)); val fromEnd = abs(down.position.x - x(cut.end))
                val grip = when {
                    minOf(fromStart, fromEnd) > edge -> Grip.WHOLE
                    // Pontas quase juntas: vale o lado de fora em que o dedo está.
                    fromStart < fromEnd || fromStart == fromEnd && down.position.x < x(cut.start) -> Grip.START
                    else -> Grip.FINISH
                }
                if (grip == Grip.WHOLE && down.position.x !in x(cut.start)..x(cut.end)) {
                    // Um toque fora traz o pedaço para lá.
                    cut.moved(((down.position.x - margin) / wide * total).roundToLong() - cut.length / 2, clip.millis).let { change(it, it.start) }
                }
                haptics.tick()
                val origin = now.cut
                horizontalDrag(down.id) { event ->
                    val by = ((event.position.x - down.position.x) / wide * total).roundToLong()
                    when (grip) {
                        Grip.START -> origin.startAt(origin.start + by).let { change(it, it.start) }
                        Grip.FINISH -> origin.endAt(origin.end + by, clip.millis).let { change(it, it.end) }
                        Grip.WHOLE -> origin.moved(origin.start + by, clip.millis).let { change(it, it.start) }
                    }
                    event.consume()
                }
                player.resume()
            }
        }.semantics { contentDescription = tr(R.string.timeline, clock(ui.cut.start), clock(ui.cut.end)) }.padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxSize().padding(vertical = 3.dp).clip(Tokens.Radius.frame).background(c.elevated)) {
            ui.strip.forEach { Picture(it, Modifier.weight(1f).fillMaxHeight()) }
            repeat((9 - ui.strip.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
        }
        Box(Modifier.fillMaxSize().drawWithContent {
            val left = ui.cut.start / total * size.width
            val right = ui.cut.end / total * size.width
            val shade = c.canvas.copy(alpha = 0.72f)
            val top = 3.dp.toPx(); val tall = size.height - 2 * top
            drawRect(shade, Offset(0f, top), Size(left, tall))
            drawRect(shade, Offset(right, top), Size(size.width - right, tall))
            val line = 2.dp.toPx()
            drawRoundRect(c.accent, Offset(left, top), Size((right - left).coerceAtLeast(line), tall), CornerRadius(3.dp.toPx()), Stroke(line))
            val grip = Size(6.dp.toPx(), 22.dp.toPx())
            for (x in listOf(left, right)) drawRoundRect(c.accent, Offset(x - grip.width / 2, (size.height - grip.height) / 2), grip, CornerRadius(grip.width / 2))
            val at = player.position / total * size.width
            if (at in left..right) drawRect(c.text, Offset(at - line / 2, 0f), Size(line, size.height))
        })
    }
}

@Composable
private fun SavePanel(model: VideoViewModel, ui: VideoUi, clip: Clip, onHome: () -> Unit) {
    val context = LocalContext.current
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val gate = rememberStorageGate { context.core.say(tr(R.string.no_permission_save)) }
    LaunchedEffect(ui.done) { if (ui.done != null) haptics.success() }
    val (w, h) = MovieWriter.size(clip.width, clip.height, ui.side)
    Column(Modifier.fillMaxWidth()) {
        if (ui.running) ProgressLine(ui.progress)
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) {
            when {
                ui.running -> {
                    Text(tr(R.string.developing_percent, (ui.progress * 100).roundToInt()), Modifier.fillMaxWidth().padding(top = 10.dp), style = Tokens.Type.code, color = c.text, textAlign = TextAlign.Center)
                    Text(tr(R.string.video_wait), Modifier.fillMaxWidth(), style = Tokens.Type.small, color = c.secondary, textAlign = TextAlign.Center)
                    SecondaryButton(tr(R.string.stop), Modifier.fillMaxWidth(), height = 46.dp, onClick = model::cancel)
                }
                ui.done != null -> {
                    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                        Icon(Icons.Check, null, Modifier.padding(end = 8.dp).size(18.dp), tint = c.accent)
                        Text(tr(R.string.saved_in_movies), style = Tokens.Type.micro, color = c.text)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(tr(R.string.share), Modifier.weight(1f), side = 8.dp) { share(context, listOf(ui.done), "video/mp4") }
                        SecondaryButton(tr(R.string.watch), Modifier.weight(1f)) { openMovie(context, ui.done) }
                    }
                    SecondaryButton(tr(R.string.home), Modifier.fillMaxWidth(), height = 44.dp, onClick = onHome)
                }
                else -> {
                    // Aumentar um vídeo pequeno só gasta espaço.
                    if (maxOf(clip.width, clip.height) > 1280) Segmented(listOf(1920, 1280), ui.side, label = { if (it == 1920) "1080p" else "720p" }) { side -> model.change { it.copy(side = side) } }
                    Text("${clock(ui.cut.length)} · $w\u00A0×\u00A0$h", Modifier.fillMaxWidth(), style = Tokens.Type.code, color = c.secondary, textAlign = TextAlign.Center)
                    if (clip.sound == Sound.UNKNOWN && ui.sound) Text(tr(R.string.video_mute), style = Tokens.Type.small, color = c.secondary)
                    if (ui.error != null) Text(ui.error, style = Tokens.Type.small, color = c.danger)
                    PrimaryButton(tr(if (ui.error != null) R.string.try_again else R.string.save_to_gallery), Modifier.fillMaxWidth()) { gate { model.save() } }
                    SecondaryButton(tr(R.string.share), Modifier.fillMaxWidth(), Icons.Share, height = 46.dp) { model.save { share(context, listOf(it), "video/mp4") } }
                }
            }
        }
    }
}

/** Copiar um vídeo leva um tempo: a tela não pode apagar no meio. */
@Composable
private fun KeepAwake(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, on) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (on) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

private fun Float.millis() = (this * 1000).roundToLong()

/** 1:04,3 */
internal fun clock(millis: Long): String { val tenths = (millis + 50) / 100; return "%d:%04.1f".format(Words.locale, tenths / 600, tenths % 600 / 10.0) }

/** Toca o pedaço escolhido, em volta. Tudo aqui acontece na thread da tela. */
private class Projector(private val context: Context, private val clip: Clip, private val onError: (Exception?) -> Unit) {
    private val player = MediaPlayer()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sounds = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sounds)
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause() }.build()

    var ready by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var cut = Cut(0, clip.millis)
    /** A pessoa saiu do app: um vídeo que termina de carregar agora não pode começar a tocar sozinho. */
    var away = false
    private var muted = false
    private var closed = false
    /** Estava tocando quando a pessoa pegou uma ponta do corte. */
    private var held = false
    private var seeking = false
    private var wanted: Long? = null

    fun start(surface: Surface) {
        if (closed) return
        try {
            player.setAudioAttributes(sounds)
            player.setDataSource(context, clip.uri)
            player.setSurface(surface)
        } catch (e: IOException) { onError(e); return } catch (e: SecurityException) { onError(e); return }
        player.setOnPreparedListener { ready = true; volume(); seek(cut.start); if (!away) play() }
        player.setOnSeekCompleteListener { seeking = false; wanted?.let { wanted = null; seek(it) } }
        player.setOnCompletionListener { if (playing) { seek(cut.start); player.start() } }
        player.setOnErrorListener { _, _, _ -> if (!closed) onError(null); true }
        player.prepareAsync()
    }

    /** A cada quadro da tela: acompanha a posição e volta ao começo do pedaço quando ele acaba. */
    fun tick() {
        if (!ready || closed || seeking || !playing) return
        position = player.currentPosition.toLong()
        if (position >= cut.end || position < cut.start - 300) seek(cut.start)
    }

    fun toggle() { if (playing) pause() else play() }

    private fun play() {
        if (!ready || closed) return
        if (!muted) audio.requestAudioFocus(focus)
        if (position >= cut.end || position < cut.start) seek(cut.start)
        player.start()
        playing = true
    }

    fun pause() {
        held = false
        if (!ready || closed || !playing) return
        player.pause()
        playing = false
        audio.abandonAudioFocusRequest(focus)
    }

    /** Para no instante [millis], enquanto a ponta do corte anda. */
    fun show(millis: Long) {
        if (!ready || closed) return
        if (playing) { pause(); held = true }
        seek(millis.coerceAtMost(clip.millis - 1))
    }

    /** A ponta foi solta: continua de onde o pedaço começa, se estava tocando. */
    fun resume() { if (held) { held = false; seek(cut.start); play() } }

    fun mute(on: Boolean) { muted = on; if (ready && !closed) { volume(); if (playing) if (on) audio.abandonAudioFocusRequest(focus) else audio.requestAudioFocus(focus) } }
    private fun volume() = (if (muted) 0f else 1f).let { player.setVolume(it, it) }

    /** Um pedido de cada vez: arrastando, só o último lugar interessa. */
    private fun seek(millis: Long) {
        position = millis
        if (seeking) { wanted = millis; return }
        seeking = true
        player.seekTo(millis, MediaPlayer.SEEK_CLOSEST)
    }

    fun close() {
        closed = true
        audio.abandonAudioFocusRequest(focus)
        player.release()
    }
}
