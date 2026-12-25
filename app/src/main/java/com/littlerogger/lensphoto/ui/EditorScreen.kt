package com.littlerogger.lensphoto.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraRoll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropOriginal
import androidx.compose.material.icons.outlined.Flare
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.EditorUi
import com.littlerogger.lensphoto.EditorViewModel

enum class Tab(val label: String, val icon: ImageVector) {
    FOR_YOU("Para você", Icons.Outlined.AutoAwesome),
    FILMS("Filmes", Icons.Outlined.CameraRoll),
    CAMERAS("Câmeras", Icons.Outlined.PhotoCamera),
    ADJUST("Ajustes", Icons.Outlined.Tune),
    EFFECTS("Efeitos", Icons.Outlined.Flare),
    FRAMES("Moldura", Icons.Outlined.CropOriginal),
    CROP("Cortar", Icons.Outlined.Crop),
}

@Composable
fun EditorScreen(model: EditorViewModel, ui: EditorUi) {
    val preview by model.preview.collectAsStateWithLifecycle()
    val original by model.original.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.FOR_YOU) }
    var leaving by remember { mutableStateOf(false) }
    var allFilms by rememberSaveable { mutableStateOf(false) }
    var ratio by rememberSaveable { mutableStateOf<Float?>(null) }
    val context = LocalContext.current

    LaunchedEffect(tab) { model.setCropping(tab == Tab.CROP) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.save() else model.message("Sem permissão para gravar na galeria")
    }
    fun save() {
        val needs = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else model.save()
    }
    fun leave() { if (ui.saved) model.close() else leaving = true }

    BackHandler {
        when {
            allFilms -> allFilms = false
            tab == Tab.CROP -> tab = Tab.FOR_YOU
            else -> leave()
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::leave) { Icon(Icons.Outlined.Close, "Fechar") }
            IconButton(onClick = model::undo, enabled = ui.canUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, "Desfazer") }
            IconButton(onClick = model::redo, enabled = ui.canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, "Refazer") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                model.share { uri ->
                    val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = ClipData.newRawUri(null, uri)
                    context.startActivity(Intent.createChooser(send, "Compartilhar foto"))
                }
            }) { Icon(Icons.Outlined.Share, "Compartilhar") }
            Button(onClick = ::save, Modifier.padding(end = 8.dp)) { Text("Salvar") }
        }

        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            val image = preview
            if (image == null) CircularProgressIndicator(color = Amber)
            else if (tab == Tab.CROP) CropView(image, ui, ratio, model)
            else Preview(image, original)
        }

        Column(Modifier.fillMaxWidth().background(Panel)) {
            when (tab) {
                Tab.FOR_YOU -> ForYouPanel(model, ui)
                Tab.FILMS -> FilmsPanel(model, ui) { allFilms = true }
                Tab.CAMERAS -> CamerasPanel(model, ui)
                Tab.ADJUST -> AdjustPanel(model, ui)
                Tab.EFFECTS -> EffectsPanel(model, ui)
                Tab.FRAMES -> FramesPanel(model, ui)
                Tab.CROP -> CropPanel(model, ui, original, ratio) { ratio = it }
            }
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceAround) {
                items(Tab.entries) { t ->
                    val color = if (t == tab) Amber else Muted
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable { tab = t }.widthIn(min = 64.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(t.icon, null, Modifier.size(22.dp), tint = color)
                        Text(t.label, Modifier.padding(top = 3.dp), color = color, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }

    if (allFilms) AllFilmsScreen(model, ui) { allFilms = false }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Sair sem salvar?") },
        text = { Text("A edição desta foto será perdida. A foto original não muda.") },
        confirmButton = { TextButton(onClick = { leaving = false; model.close() }) { Text("Descartar") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Continuar editando") } },
    )
}

/** Segure para ver o original; use dois dedos para ampliar. */
@Composable
private fun Preview(image: Bitmap, original: Bitmap?) {
    var comparing by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                try {
                    // Espera curta: se o dedo se mexer ou entrar um segundo dedo, é zoom e não comparação.
                    withTimeout(180) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) return@withTimeout
                            if (event.changes.count { it.pressed } > 1 || event.calculatePan().getDistance() > 6f) break
                        }
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    comparing = true
                }
                do {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    if (fingers > 1) comparing = false
                    if (!comparing && fingers > 0 && (fingers > 1 || zoom > 1f)) {
                        val old = zoom
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val focus = event.calculateCentroid() - center
                        val moved = (pan - focus) * (zoom / old) + focus + event.calculatePan()
                        val limit = (zoom - 1) / 2
                        pan = Offset(
                            moved.x.coerceIn(-size.width * limit, size.width * limit),
                            moved.y.coerceIn(-size.height * limit, size.height * limit),
                        )
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                comparing = false
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val shown = if (comparing && original != null) original else image
        Image(
            remember(shown) { shown.asImageBitmap() }, if (comparing) "Foto original" else "Foto editada",
            Modifier.fillMaxSize().padding(horizontal = 8.dp).graphicsLayer {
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

@Composable
private fun CropView(image: Bitmap, ui: EditorUi, ratio: Float?, model: EditorViewModel) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth.value / image.width, maxHeight.value / image.height)
        val frame = Modifier.size((image.width * scale).dp, (image.height * scale).dp)
        Image(remember(image) { image.asImageBitmap() }, "Foto", frame, contentScale = ContentScale.FillBounds)
        val normalized = ratio?.let { it * image.height / image.width }
        CropOverlay(
            ui.edit.geometry.crop, normalized, frame,
            onChange = { c -> model.edit(commit = false) { it.copy(geometry = it.geometry.copy(crop = c)) } },
            onDone = { model.edit { it } },
        )
    }
}
