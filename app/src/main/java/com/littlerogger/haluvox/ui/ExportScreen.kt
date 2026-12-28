package com.littlerogger.haluvox.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.EditorUi
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.ExportUi
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Stage
import com.littlerogger.haluvox.data.ExportOptions
import com.littlerogger.haluvox.data.Format
import com.littlerogger.haluvox.data.Motion
import com.littlerogger.haluvox.data.Resolution
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.Hairline
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.PrecisionRulerSlider
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Segmented
import com.littlerogger.haluvox.ui.kit.ToggleRow
import com.littlerogger.haluvox.ui.kit.TopBar
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import com.littlerogger.haluvox.ui.kit.travels
import kotlin.math.roundToInt

/** Até o Android 9, gravar na galeria depende de permissão; depois dele, nunca. */
@Composable
internal fun rememberStorageGate(onDenied: () -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.invoke() else onDenied()
        pending = null
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) action()
        else { pending = action; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}

/** Prova final: foto na proporção real, opções que o motor realmente usa e os estados da exportação. */
@Composable
fun ExportScreen(model: EditorViewModel, ui: EditorUi, chosen: ExportOptions, onOptions: (ExportOptions) -> Unit, onBack: () -> Unit, onHome: () -> Unit, onMore: () -> Unit) {
    val context = LocalContext.current
    val c = Tokens.colors
    val proof by model.proof.collectAsStateWithLifecycle()
    val export by model.export.collectAsStateWithLifecycle()
    var enlarge by rememberSaveable(ui.project) { mutableIntStateOf(1) }
    val options = chosen.copy(enlarge = if (chosen.resolution == Resolution.ORIGINAL) enlarge.coerceAtMost(export.growth) else 1)
    var moving by rememberSaveable { mutableStateOf(false) }
    var motion by rememberSaveable { mutableStateOf(Motion.SUBTLE) }
    var frame by rememberSaveable { mutableStateOf(ui.edit.look.frame) }
    val gate = rememberStorageGate { model.message(tr(R.string.no_permission_save)) }
    val haptics = rememberHaptics()

    LaunchedEffect(Unit) { model.show(Stage.DEVELOP) }
    LaunchedEffect(options, ui.edit, proof) { if (proof?.stage == Stage.DEVELOP) model.plan(options) }
    LaunchedEffect(options, ui.edit, moving, motion) { model.resetExport() }
    LaunchedEffect(export.done) { if (export.done != null) haptics.success() }
    BackHandler(!export.running, onBack)
    BackHandler(export.running) { model.cancelExport() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr(R.string.export), { if (export.running) model.cancelExport() else onBack() }) {
            if (export.done != null) com.littlerogger.haluvox.ui.kit.TextTab(tr(R.string.home), false, onClick = onHome)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            val height = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
            Box(Modifier.fillMaxWidth().height(height), Alignment.Center) {
                val last = remember { arrayOfNulls<com.littlerogger.haluvox.Proof>(1) } // ao fechar, a revelação some antes da tela
                proof?.takeIf { it.stage == Stage.DEVELOP }?.let { last[0] = it }
                last[0]?.let {
                    FittedStage(it.image, Modifier.fillMaxSize(), 20.dp, Modifier.travels()) {
                        MarksLayer(model.marks, ui.edit.marks, model.photoDate)
                        Box(Modifier.fillMaxSize().border(1.dp, c.hairline))
                    }
                }
            }
            Text(summary(model, ui, export, options, motion.takeIf { moving }), Modifier.padding(horizontal = 16.dp), style = Tokens.Type.code, color = c.secondary, textAlign = TextAlign.Center)
            Column(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
                Segmented(listOf(false, true), moving, Modifier.padding(horizontal = 16.dp), !export.running, { if (it) tr(R.string.movement) else tr(R.string.photo) }) { moving = it }
                if (moving) MotionOptions(motion, ui.edit.look.frame == FrameStyle.INSTANT, !export.running) { motion = it }
                else {
                    Segmented(Format.entries, options.format, Modifier.padding(horizontal = 16.dp), !export.running, { it.name }) { onOptions(options.copy(format = it)) }
                    if (options.format.hasQuality) PrecisionRulerSlider(
                        tr(R.string.quality), options.quality.toFloat(), { onOptions(options.copy(quality = it.roundToInt())) }, {}, min = 60f, max = 100f, default = 95f, step = 1f,
                        snaps = listOf(85f), enabled = !export.running, format = { "${it.roundToInt()}%" },
                    )
                    Segmented(Resolution.entries, options.resolution, Modifier.padding(horizontal = 16.dp), !export.running, { it.label }) { onOptions(options.copy(resolution = it)) }
                    if (export.growth > 1 && options.resolution == Resolution.ORIGINAL) Column(Modifier.padding(horizontal = 16.dp)) {
                        Segmented(listOf(1, 2, 4).filter { it <= export.growth }, options.enlarge, enabled = !export.running, label = { if (it == 1) tr(R.string.enlarge_off) else "$it×" }) { enlarge = it }
                        Text(tr(R.string.enlarge_about), Modifier.padding(top = 8.dp), style = Tokens.Type.small, color = c.secondary)
                    }
                }
                Column(Modifier.fillMaxWidth()) {
                    Hairline()
                    if (!moving) {
                        ToggleRow(tr(R.string.keep_exif), options.exif, detail = tr(R.string.keep_exif_about), enabled = !export.running) { onOptions(options.copy(exif = it)) }
                        Hairline()
                    }
                    ToggleRow(tr(R.string.corner_date), ui.edit.look.dateStamp, enabled = !export.running) { on -> model.look { it.copy(dateStamp = on) } }
                    if (frame != FrameStyle.NONE) {
                        Hairline()
                        ToggleRow(tr(R.string.border), ui.edit.look.frame != FrameStyle.NONE, detail = frame.label, enabled = !export.running) { on -> model.look { it.copy(frame = if (on) frame else FrameStyle.NONE) } }
                    }
                    Hairline()
                }
            }
            Box(Modifier.height(16.dp))
        }
        Footer(
            export, moving,
            onSave = { gate { if (moving) model.saveMovie(motion) else model.save(options) } },
            onShare = { model.share(options) { share(context, listOf(it), options.format.mime) } },
            onShareDone = { export.done?.let { share(context, listOf(it), if (export.movie) "video/mp4" else options.format.mime) } },
            onPlay = { export.done?.let { openMovie(context, it) } }, onBack = onBack, onHome = onHome, onMore = onMore,
        )
    }
}

@Composable
private fun MotionOptions(motion: Motion, instant: Boolean, enabled: Boolean, onSelect: (Motion) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    Segmented(Motion.entries, motion, enabled = enabled, label = { it.label }, onSelect = onSelect)
    Text(
        tr(R.string.motion_length, if (motion == Motion.TRAY && instant) tr(R.string.motion_instant_about) else motion.detail, motion.seconds), Modifier.padding(top = 10.dp),
        style = Tokens.Type.small, color = Tokens.colors.secondary,
    )
}

@Composable
private fun summary(model: EditorViewModel, ui: EditorUi, export: ExportUi, options: ExportOptions, motion: Motion?): String {
    val film = styleName(model, ui).uppercase()
    if (motion != null) return tr(R.string.motion_facts, film, motion.seconds)
    val size = export.size?.let { (w, h) -> " · $w\u00A0×\u00A0$h" }.orEmpty()
    return film + size + " · ${options.format.name}" + export.bytes?.let { " · ~${weight(it)}" }.orEmpty()
}

@Composable
private fun Footer(export: ExportUi, moving: Boolean, onSave: () -> Unit, onShare: () -> Unit, onShareDone: () -> Unit, onPlay: () -> Unit, onBack: () -> Unit, onHome: () -> Unit, onMore: () -> Unit) {
    val c = Tokens.colors
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        if (export.running) ProgressLine(export.progress) else Hairline()
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) {
            when {
                export.running -> Text(
                    if (export.progress >= 0.93f) tr(R.string.saving) else tr(R.string.developing_percent, (export.progress * 100).roundToInt()), Modifier.fillMaxWidth().padding(vertical = 17.dp),
                    style = Tokens.Type.code, color = c.text, textAlign = TextAlign.Center,
                )
                export.done != null -> {
                    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                        Icon(Icons.Check, null, Modifier.padding(end = 8.dp).size(18.dp), tint = c.accent)
                        Text(if (export.movie) tr(R.string.saved_in_movies) else tr(R.string.saved_in_gallery), style = Tokens.Type.micro, color = c.text)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(tr(R.string.share), Modifier.weight(1f), side = 8.dp, onClick = onShareDone)
                        if (export.movie) SecondaryButton(tr(R.string.watch), Modifier.weight(1f), onClick = onPlay) else SecondaryButton(tr(R.string.new_photo), Modifier.weight(1f), onClick = onHome)
                    }
                    if (!export.movie) SecondaryButton(tr(R.string.develop_alike), Modifier.fillMaxWidth(), Icons.Layers, height = 44.dp, onClick = onMore)
                    SecondaryButton(tr(R.string.back_to_edit), Modifier.fillMaxWidth(), height = 44.dp, onClick = onBack)
                }
                else -> {
                    if (export.error != null) Text(export.error, style = Tokens.Type.small, color = c.danger)
                    PrimaryButton(if (export.error != null) tr(R.string.try_again) else if (moving) tr(R.string.save_video) else tr(R.string.save_to_gallery), Modifier.fillMaxWidth(), onClick = onSave)
                    if (!moving) SecondaryButton(tr(R.string.share), Modifier.fillMaxWidth(), Icons.Share, height = 46.dp, onClick = onShare)
                }
            }
        }
    }
}
