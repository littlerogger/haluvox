package com.littlerogger.lensphoto.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.BatchUi
import com.littlerogger.lensphoto.BatchViewModel
import com.littlerogger.lensphoto.GalleryViewModel
import com.littlerogger.lensphoto.Tweak
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.render.CollageLayout
import com.littlerogger.lensphoto.ui.kit.FrameTile
import com.littlerogger.lensphoto.ui.kit.Hairline
import com.littlerogger.lensphoto.ui.kit.IconTap
import com.littlerogger.lensphoto.ui.kit.Icons
import com.littlerogger.lensphoto.ui.kit.Picture
import com.littlerogger.lensphoto.ui.kit.Pill
import com.littlerogger.lensphoto.ui.kit.PrecisionRulerSlider
import com.littlerogger.lensphoto.ui.kit.PrimaryButton
import com.littlerogger.lensphoto.ui.kit.ProgressLine
import com.littlerogger.lensphoto.ui.kit.RowEdge
import com.littlerogger.lensphoto.ui.kit.RowGap
import com.littlerogger.lensphoto.ui.kit.SecondaryButton
import com.littlerogger.lensphoto.ui.kit.ToggleRow
import com.littlerogger.lensphoto.ui.kit.TopBar
import com.littlerogger.lensphoto.ui.kit.rememberHaptics

/** Várias fotos com o mesmo filme, salvas de uma vez. */
@Composable
fun BatchScreen(model: BatchViewModel, keys: List<String>, guide: String?, onDone: () -> Unit, onClose: () -> Unit) {
    val ui by model.batch.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val gate = rememberStorageGate { model.message("Sem permissão para gravar na galeria") }
    LaunchedEffect(keys) { model.startBatch(keys, guide) }
    var printing by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(ui.finished) { if (ui.finished) haptics.success() }
    fun leave() { if (ui.running) model.cancelBatch() else { model.leave(); if (ui.finished) onDone() else onClose() } }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Revelar juntas", ::leave)
        LazyVerticalGrid(
            GridCells.Fixed(if (keys.size <= 4) 2 else 3), Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(keys, key = { it }) { key ->
                Box(
                    Modifier.aspectRatio(1f).clip(Tokens.Radius.frame).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.frame)
                        .clickable(enabled = !ui.running && key in ui.pictures, onClickLabel = "Corrigir só esta foto") { printing = keys.indexOf(key) },
                ) {
                    ui.pictures[key]?.let { Picture(it, Modifier.fillMaxSize(), "Foto ${keys.indexOf(key) + 1}") }
                    if (ui.guided && ui.master?.key == key) Engraved("GUIA", Modifier.align(Alignment.TopStart).padding(5.dp))
                    if (key in ui.tweaks) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(6.dp).background(c.accent, CircleShape).semantics { contentDescription = "Corrigida à mão" })
                }
            }
        }
        Hairline()
        Column(Modifier.background(c.surface)) {
            StylePicker(
                model.catalog, library, emptyList(), model.thumbs, { !ui.guided && it.look == ui.style }, { model.style(it.look) }, Modifier.padding(top = 2.dp, bottom = 4.dp),
                noneSelected = !ui.guided && ui.style == Look(), onNone = { model.style(Look()) }, leading = { ui.master?.let { m -> item(key = "guide") { FrameTile("Guia", ui.guided, m.thumb, onClick = model::follow) } } }, start = Groups.CAMERAS, groups = remember { Groups.all(model.catalog) - Groups.FOR_YOU }, first = ui.master,
            )
            Hairline()
            ToggleRow(if (ui.guided) "Igualar luz e cor à guia" else "Acertar a luz de cada foto", ui.balance, detail = "Toque em uma foto para corrigir só ela", enabled = !ui.running, onChange = model::balance)
            if (ui.running) ProgressLine(ui.done / keys.size.toFloat()) else Hairline()
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                when {
                    ui.running -> {
                        Text("REVELANDO ${ui.done + 1}/${keys.size}".takeIf { ui.done < keys.size } ?: "SALVANDO", Modifier.weight(1f), style = Tokens.Type.code, color = c.text)
                        SecondaryButton("Parar") { model.cancelBatch() }
                    }
                    ui.finished -> {
                        Icon(Icons.Check, null, Modifier.size(18.dp), tint = c.accent)
                        Text("SALVAS NA GALERIA", Modifier.weight(1f), style = Tokens.Type.micro, color = c.text)
                        PrimaryButton("Concluir") { model.leave(); onDone() }
                    }
                    else -> PrimaryButton(if (keys.size == 1) "Salvar 1 foto" else "Salvar ${keys.size} fotos", Modifier.fillMaxWidth()) { gate(model::saveBatch) }
                }
            }
        }
    }
    printing?.let { PrintDesk(model, ui, it) { printing = null } }
}

/** Uma foto do lote por vez, só com luz e cor: o resto é igual em todas. */
@Composable
private fun PrintDesk(model: BatchViewModel, ui: BatchUi, start: Int, onClose: () -> Unit) {
    val c = Tokens.colors
    val print by model.print.collectAsStateWithLifecycle()
    val keys = ui.keys
    val pager = rememberPagerState(start) { keys.size }
    BackHandler(onBack = onClose)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { page -> model.view(keys.getOrNull(page)) } }
    DisposableEffect(Unit) { onDispose { model.view(null) } }
    val key = keys.getOrNull(pager.settledPage) ?: return
    val tweak by rememberUpdatedState(ui.tweaks[key] ?: Tweak())
    Column(Modifier.fillMaxSize().background(c.canvas).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }.safeDrawingPadding()) {
        TopBar("${pager.settledPage + 1}/${keys.size}", onClose) {
            IconTap(Icons.Reset, "Desfazer a correção desta foto", enabled = tweak != Tweak(), tint = c.secondary, size = 20.dp) { model.tweak(key, Tweak()) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 12.dp, key = { keys[it] }) { page ->
            val image = print?.takeIf { it.first == keys[page] }?.second ?: ui.pictures[keys[page]]
            Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) { image?.let { Picture(it, Modifier.fillMaxSize(), "Foto ${page + 1}", ContentScale.Fit) } }
        }
        Hairline()
        Column(Modifier.background(c.surface).padding(top = 12.dp)) {
            // Cada foto tem as suas réguas, para uma não herdar o movimento da outra.
            key(key) {
                PrecisionRulerSlider("Luz", tweak.light, { model.tweak(key, tweak.copy(light = it)) }, {}, min = -0.5f, max = 0.5f, format = ::signed)
                PrecisionRulerSlider("Cor", tweak.color, { model.tweak(key, tweak.copy(color = it)) }, {}, min = -0.5f, max = 0.5f, toneGradient = Tokens.Swatch.temperature, format = ::signed)
            }
            val leads = ui.guided && ui.master?.key == key && tweak == Tweak()
            SecondaryButton(if (leads) "Esta é a guia das outras" else "Usar como guia das outras", Modifier.padding(16.dp).fillMaxWidth(), if (leads) Icons.Check else null, !leads, 46.dp) { model.lead(key) }
        }
    }
}

/** Folha de contato, cabine, díptico, álbum ou grade com as fotos escolhidas. */
@Composable
fun CollageScreen(model: BatchViewModel, gallery: GalleryViewModel, keys: List<String>, onDone: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val ui by model.collage.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val c = Tokens.colors
    var lifted by remember { mutableStateOf<Int?>(null) }
    val gate = rememberStorageGate { model.message("Sem permissão para gravar na galeria") }
    LaunchedEffect(Unit) { model.startCollage(keys) }
    fun leave() { model.leave(); if (ui.saved != null) onDone() else onClose() }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Colagem", ::leave) {
            IconTap(Icons.Shuffle, "Embaralhar", tint = c.secondary, size = 20.dp) { lifted = null; model.changeCollage { it.copy(keys = it.keys.shuffled()) } }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            ui.page?.let { FittedStage(it, Modifier.fillMaxSize(), 16.dp) { Box(Modifier.fillMaxSize().border(1.dp, c.hairline)) } }
                ?: if (ui.broken) Text("AS FOTOS NÃO ABRIRAM", style = Tokens.Type.micro, color = c.secondary) else ProgressLine(null, Modifier.size(120.dp, 2.dp))
        }
        Hairline()
        Column(Modifier.background(c.surface)) {
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = RowEdge, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(ui.keys, key = { _, k -> k }) { i, key ->
                    GalleryThumb(
                        gallery, android.net.Uri.parse(key),
                        Modifier.size(44.dp).clip(Tokens.Radius.frame).border(if (lifted == i) 1.5.dp else 1.dp, if (lifted == i) c.accent else c.hairline, Tokens.Radius.frame).clickable {
                            val from = lifted
                            lifted = when (from) { null -> i; i -> null; else -> { model.changeCollage { s -> s.copy(keys = s.keys.toMutableList().apply { this[i] = set(from, this[i]) }) }; null } }
                        }.semantics { contentDescription = "Posição ${i + 1}. Toque em duas fotos para trocá-las de lugar." },
                    )
                }
            }
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
                items(CollageLayout.entries.filter { keys.size in it.min..it.max }) { l -> Pill(l.label, l == ui.layout) { model.changeCollage { it.copy(layout = l) } } }
            }
            StylePicker(
                model.catalog, library, emptyList(), model.thumbs, { it.look == ui.style }, { o -> model.changeCollage { it.copy(style = o.look) } }, Modifier.padding(top = 4.dp, bottom = 4.dp),
                noneSelected = ui.style == Look(), onNone = { model.changeCollage { it.copy(style = Look()) } }, start = Groups.CAMERAS, groups = remember { Groups.all(model.catalog) - Groups.FOR_YOU },
            )
            if (ui.busy) ProgressLine(null) else Hairline()
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Enviar", Modifier.weight(1f), Icons.Share, !ui.busy && !ui.broken) { model.saveCollage { share(context, listOf(it)) } }
                PrimaryButton(if (ui.busy) "Montando" else if (ui.saved != null) "Salva" else "Salvar", Modifier.weight(1f), if (ui.saved != null) Icons.Check else null, !ui.busy && !ui.broken && ui.saved == null) { gate { model.saveCollage() } }
            }
        }
    }
}
