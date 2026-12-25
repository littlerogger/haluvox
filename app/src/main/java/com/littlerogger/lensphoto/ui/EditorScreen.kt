package com.littlerogger.lensphoto.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
    var full by rememberSaveable { mutableStateOf(false) }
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
                model.share { sharePhoto(context, it) }
            }) { Icon(Icons.Outlined.Share, "Compartilhar") }
            Button(onClick = ::save, Modifier.padding(end = 8.dp)) { Text("Salvar") }
        }

        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            val image = preview
            if (image == null) CircularProgressIndicator(color = Amber)
            else if (tab == Tab.CROP) CropView(image, ui, ratio, model)
            else ZoomableImage(image, Modifier.fillMaxSize(), original, padding = 8.dp) { full = true }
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
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Tab.entries.forEach { t ->
                    val color = if (t == tab) Amber else Muted
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { tab = t }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(t.icon, null, Modifier.size(22.dp), tint = color)
                        Text(t.label, Modifier.padding(top = 3.dp), color = color, fontSize = 10.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    if (allFilms) AllFilmsScreen(model, ui) { allFilms = false }
    preview?.takeIf { full }?.let { image ->
        FullScreen(onClose = { full = false }) {
            ZoomableImage(image, Modifier.fillMaxSize(), original, doubleTap = true) { full = false }
            FadingHint("Toque para voltar · segure para ver o original", Modifier.align(Alignment.BottomCenter))
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Sair sem salvar?") },
        text = { Text("A edição desta foto será perdida. A foto original não muda.") },
        confirmButton = { TextButton(onClick = { leaving = false; model.close() }) { Text("Descartar") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Continuar editando") } },
    )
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
