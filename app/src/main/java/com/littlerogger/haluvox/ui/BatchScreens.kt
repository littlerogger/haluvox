package com.littlerogger.haluvox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.BatchUi
import com.littlerogger.haluvox.BatchViewModel
import com.littlerogger.haluvox.CollageUi
import com.littlerogger.haluvox.GalleryViewModel
import com.littlerogger.haluvox.Montage
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Tweak
import com.littlerogger.haluvox.many
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.CollageLayout
import com.littlerogger.haluvox.render.Print
import com.littlerogger.haluvox.render.Reel
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.FrameTile
import com.littlerogger.haluvox.ui.kit.Hairline
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.Pill
import com.littlerogger.haluvox.ui.kit.PrecisionRulerSlider
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.RowEdge
import com.littlerogger.haluvox.ui.kit.RowGap
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Segmented
import com.littlerogger.haluvox.ui.kit.ToggleRow
import com.littlerogger.haluvox.ui.kit.TopBar
import com.littlerogger.haluvox.ui.kit.rememberHaptics

/** Várias fotos com o mesmo filme, salvas de uma vez. */
@Composable
fun BatchScreen(model: BatchViewModel, keys: List<String>, guide: String?, onDone: () -> Unit, onClose: () -> Unit) {
    val ui by model.batch.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val gate = rememberStorageGate { model.message(tr(R.string.no_permission_save)) }
    LaunchedEffect(keys) { model.startBatch(keys, guide) }
    var printing by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(ui.finished) { if (ui.finished) haptics.success() }
    fun leave() { if (ui.running) model.cancelBatch() else { model.leave(); if (ui.finished) onDone() else onClose() } }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr(R.string.develop_together), ::leave)
        LazyVerticalGrid(
            GridCells.Fixed(if (keys.size <= 4) 2 else 3), Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(keys, key = { it }) { key ->
                Box(
                    Modifier.aspectRatio(1f).clip(Tokens.Radius.frame).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.frame)
                        .clickable(enabled = !ui.running && key in ui.pictures, onClickLabel = tr(R.string.fix_only_this)) { printing = keys.indexOf(key) },
                ) {
                    ui.pictures[key]?.let { Picture(it, Modifier.fillMaxSize(), tr(R.string.photo_number, keys.indexOf(key) + 1)) }
                    if (ui.guided && ui.master?.key == key) Engraved(tr(R.string.guide).uppercase(), Modifier.align(Alignment.TopStart).padding(5.dp))
                    if (key in ui.tweaks) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(6.dp).background(c.accent, CircleShape).semantics { contentDescription = tr(R.string.fixed_by_hand) })
                }
            }
        }
        Hairline()
        Column(Modifier.background(c.surface)) {
            StylePicker(
                model.catalog, library, emptyList(), model.thumbs, { !ui.guided && it.look == ui.style }, { model.style(it.look) }, Modifier.padding(top = 2.dp, bottom = 4.dp),
                noneSelected = !ui.guided && ui.style == Look(), onNone = { model.style(Look()) }, leading = { ui.master?.let { m -> item(key = "guide") { FrameTile(tr(R.string.guide), ui.guided, m.thumb, onClick = model::follow) } } }, start = Groups.CAMERAS, groups = remember { Groups.all(model.catalog) - Groups.FOR_YOU }, first = ui.master,
            )
            Hairline()
            ToggleRow(if (ui.guided) tr(R.string.match_guide) else tr(R.string.fix_each), ui.balance, detail = tr(R.string.tap_to_fix), enabled = !ui.running, onChange = model::balance)
            if (ui.running) ProgressLine(ui.done / keys.size.toFloat()) else Hairline()
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                when {
                    ui.running -> {
                        Text(if (ui.done < keys.size) tr(R.string.developing_of, ui.done + 1, keys.size) else tr(R.string.saving), Modifier.weight(1f), style = Tokens.Type.code, color = c.text)
                        SecondaryButton(tr(R.string.stop)) { model.cancelBatch() }
                    }
                    ui.finished -> {
                        Icon(Icons.Check, null, Modifier.size(18.dp), tint = c.accent)
                        Text(tr(R.string.all_saved), Modifier.weight(1f), style = Tokens.Type.micro, color = c.text)
                        PrimaryButton(tr(R.string.finish)) { model.leave(); onDone() }
                    }
                    else -> PrimaryButton(many(R.plurals.save_photos, keys.size), Modifier.fillMaxWidth()) { gate(model::saveBatch) }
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
            IconTap(Icons.Reset, tr(R.string.undo_fix), enabled = tweak != Tweak(), tint = c.secondary, size = 20.dp) { model.tweak(key, Tweak()) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 12.dp, key = { keys[it] }) { page ->
            val image = print?.takeIf { it.first == keys[page] }?.second ?: ui.pictures[keys[page]]
            Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) { image?.let { Picture(it, Modifier.fillMaxSize(), tr(R.string.photo_number, page + 1), ContentScale.Fit) } }
        }
        Hairline()
        Column(Modifier.background(c.surface).padding(top = 12.dp)) {
            // Cada foto tem as suas réguas, para uma não herdar o movimento da outra.
            key(key) {
                PrecisionRulerSlider(tr(R.string.light), tweak.light, { model.tweak(key, tweak.copy(light = it)) }, {}, min = -0.5f, max = 0.5f, format = ::signed)
                PrecisionRulerSlider(tr(R.string.color), tweak.color, { model.tweak(key, tweak.copy(color = it)) }, {}, min = -0.5f, max = 0.5f, toneGradient = Tokens.Swatch.temperature, format = ::signed)
            }
            val leads = ui.guided && ui.master?.key == key && tweak == Tweak()
            SecondaryButton(if (leads) tr(R.string.is_guide) else tr(R.string.make_guide), Modifier.padding(16.dp).fillMaxWidth(), if (leads) Icons.Check else null, !leads, 46.dp) { model.lead(key) }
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
    val gate = rememberStorageGate { model.message(tr(R.string.no_permission_save)) }
    LaunchedEffect(Unit) { model.startCollage(keys) }
    fun leave() { model.leave(); if (ui.saved.isNotEmpty()) onDone() else onClose() }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr(R.string.montages), ::leave) {
            if (keys.size > 1) IconTap(Icons.Shuffle, tr(R.string.shuffle), tint = c.secondary, size = 20.dp) { lifted = null; model.changeCollage { it.copy(keys = it.keys.shuffled()) } }
        }
        // Com uma foto só não há o que emendar.
        Segmented(Montage.entries.filter { it != Montage.CAROUSEL || keys.size > 1 }, ui.kind, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), enabled = !ui.busy, label = { it.label }) { k -> model.changeCollage { it.copy(kind = k) } }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (ui.pages.isNotEmpty()) Pages(ui)
            else if (ui.broken) Text(tr(R.string.photos_failed), style = Tokens.Type.micro, color = c.secondary) else ProgressLine(null, Modifier.size(120.dp, 2.dp))
        }
        Hairline()
        Column(Modifier.background(c.surface)) {
            if (keys.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = RowEdge, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(ui.keys, key = { _, k -> k }) { i, key ->
                    GalleryThumb(
                        gallery, android.net.Uri.parse(key),
                        Modifier.size(44.dp).clip(Tokens.Radius.frame).border(if (lifted == i) 1.5.dp else 1.dp, if (lifted == i) c.accent else c.hairline, Tokens.Radius.frame).clickable {
                            val from = lifted
                            lifted = when (from) { null -> i; i -> null; else -> { model.changeCollage { s -> s.copy(keys = s.keys.toMutableList().apply { this[i] = set(from, this[i]) }) }; null } }
                        }.semantics { contentDescription = tr(R.string.collage_cell, i + 1) },
                    )
                }
            }
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
                when (ui.kind) {
                    Montage.COLLAGE -> items(CollageLayout.entries.filter { keys.size in it.min..it.max }) { l -> Pill(l.label, l == ui.layout) { model.changeCollage { it.copy(layout = l) } } }
                    Montage.CAROUSEL -> items(Reel.entries) { r -> Pill(r.label, r == ui.reel) { model.changeCollage { it.copy(reel = r) } } }
                    Montage.PRINT -> items(Print.entries) { p -> Pill(p.label, p == ui.print) { model.changeCollage { it.copy(print = p) } } }
                }
            }
            if (ui.kind != Montage.COLLAGE) Text(
                tr(when { ui.kind == Montage.PRINT -> R.string.print_about; ui.cut && ui.shown == Montage.CAROUSEL -> R.string.carousel_limit; else -> R.string.carousel_about }),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), style = Tokens.Type.small, color = c.secondary,
            )
            StylePicker(
                model.catalog, library, emptyList(), model.thumbs, { it.look == ui.style }, { o -> model.changeCollage { it.copy(style = o.look) } }, Modifier.padding(top = 4.dp, bottom = 4.dp),
                noneSelected = ui.style == Look(), onNone = { model.changeCollage { it.copy(style = Look()) } }, start = Groups.CAMERAS, groups = remember { Groups.all(model.catalog) - Groups.FOR_YOU },
            )
            if (ui.busy) ProgressLine(ui.progress.takeIf { ui.pages.size > 1 }) else Hairline()
            val saved = ui.saved.isNotEmpty()
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                SecondaryButton(tr(R.string.send), Modifier.weight(1f), Icons.Share, !ui.busy && !ui.broken) { if (saved) share(context, ui.saved) else model.saveCollage { share(context, it) } }
                PrimaryButton(tr(if (ui.busy) R.string.building else if (saved) R.string.saved_done else R.string.save), Modifier.weight(1f), if (saved) Icons.Check else null, !ui.busy && !ui.broken && !saved) { gate { model.saveCollage() } }
            }
        }
    }
}

/** As páginas prontas. As do carrossel ficam coladas, para a tira passar de uma à outra como no Instagram. */
@Composable
private fun Pages(ui: CollageUi) {
    val c = Tokens.colors
    if (ui.pages.size == 1) {
        FittedStage(ui.pages[0], Modifier.fillMaxSize(), 16.dp) { Box(Modifier.fillMaxSize().border(1.dp, c.hairline)) }
        return
    }
    val pager = rememberPagerState { ui.pages.size }
    LaunchedEffect(ui.kind, ui.reel, ui.print) { pager.scrollToPage(0) }
    val joined = ui.shown == Montage.CAROUSEL
    val at = pager.currentPage.coerceIn(ui.pages.indices)
    Column(Modifier.fillMaxSize().padding(top = 14.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), Alignment.Center) {
            val frame = if (joined) fitted(ui.pages[0], maxWidth, maxHeight) else DpSize(maxWidth, maxHeight)
            HorizontalPager(pager, Modifier.size(frame).clipToBounds(), pageSpacing = if (joined) 0.dp else 16.dp) { i ->
                val page = ui.pages.getOrNull(i) ?: return@HorizontalPager
                if (joined) Picture(page, Modifier.fillMaxSize(), tr(R.string.page_of, i + 1, ui.pages.size))
                else FittedStage(page, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().border(1.dp, c.hairline)) }
            }
        }
        Text("${at + 1}/${ui.pages.size}", Modifier.padding(top = 8.dp).semantics { contentDescription = tr(R.string.page_of, at + 1, ui.pages.size) }, style = Tokens.Type.code, color = c.secondary)
    }
}
