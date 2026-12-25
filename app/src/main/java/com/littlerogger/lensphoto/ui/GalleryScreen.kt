package com.littlerogger.lensphoto.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.GalleryViewModel
import com.littlerogger.lensphoto.data.Album
import com.littlerogger.lensphoto.data.Gallery
import com.littlerogger.lensphoto.data.GalleryAccess
import com.littlerogger.lensphoto.data.GalleryPhoto
import com.littlerogger.lensphoto.data.Project
import com.littlerogger.lensphoto.ui.kit.ConfirmSheet
import com.littlerogger.lensphoto.ui.kit.Hairline
import com.littlerogger.lensphoto.ui.kit.IconTap
import com.littlerogger.lensphoto.ui.kit.Icons
import com.littlerogger.lensphoto.ui.kit.Picture
import com.littlerogger.lensphoto.ui.kit.PrimaryButton
import com.littlerogger.lensphoto.ui.kit.ProgressLine
import com.littlerogger.lensphoto.ui.kit.SecondaryButton
import com.littlerogger.lensphoto.ui.kit.Sheet
import com.littlerogger.lensphoto.ui.kit.ViewfinderCorners
import com.littlerogger.lensphoto.ui.kit.rememberHaptics

private const val ALL = 0L
private const val FAVORITE = 1L

internal fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
internal fun GalleryThumb(model: GalleryViewModel, uri: Uri, modifier: Modifier) {
    val thumb by produceState(model.gallery.cached(uri), uri) { model.gallery.thumb(uri)?.let { value = it } }
    Box(modifier.background(Tokens.colors.elevated)) { thumb?.let { Picture(it, Modifier.fillMaxSize(), "Foto da galeria") } }
}

/** Pede para apagar com a tela do sistema (Android 10 em diante) ou com a nossa confirmação. */
@Composable
private fun rememberDelete(model: GalleryViewModel, ask: (List<GalleryPhoto>) -> Unit): (List<GalleryPhoto>) -> Unit {
    val ui by model.ui.collectAsStateWithLifecycle()
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { model.answered(it.resultCode == Activity.RESULT_OK) }
    LaunchedEffect(ui.consent) { model.takeConsent()?.let { system.launch(IntentSenderRequest.Builder(it).build()) } }
    return { photos -> if (Build.VERSION.SDK_INT >= 30) model.delete(photos) else ask(photos) }
}

@Composable
fun GalleryScreen(
    model: GalleryViewModel, startAt: String?, onClose: () -> Unit, onEdit: (Uri) -> Unit, onReopen: (Project) -> Unit,
    onBatch: (List<String>) -> Unit, onCollage: (List<String>) -> Unit, guided: Boolean = false,
) {
    val context = LocalContext.current
    val ui by model.ui.collectAsStateWithLifecycle()
    val settings by model.settings.state.collectAsStateWithLifecycle()
    var album by rememberSaveable { mutableStateOf(ALL) }
    var choosing by remember { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(listOf<String>()) }
    var viewing by rememberSaveable { mutableStateOf(startAt) }
    var removing by remember { mutableStateOf<List<GalleryPhoto>?>(null) }
    val grid = rememberLazyGridState()
    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    val delete = rememberDelete(model) { removing = it }
    val gate = rememberStorageGate { context.core.say("Sem permissão para apagar") }

    val photos = remember(ui.photos, album, settings.favorites) {
        when (album) { ALL -> ui.photos; FAVORITE -> ui.photos.filter { it.key in settings.favorites }; else -> ui.photos.filter { it.albumId == album } }
    }
    // Fotos apagadas fora do app saem da seleção.
    LaunchedEffect(ui.photos) { if (ui.photos.isNotEmpty()) selection = selection.filter { key -> ui.photos.any { it.key == key } } }
    val name = when (album) { ALL -> "Todas as fotos"; FAVORITE -> "Favoritas"; else -> ui.albums.find { it.id == album }?.name ?: "Todas as fotos" }
    BackHandler { if (selection.isNotEmpty()) selection = emptyList() else onClose() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val c = Tokens.colors
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp)) {
            IconTap(Icons.Close, if (selection.isEmpty()) "Fechar galeria" else "Cancelar seleção", Modifier.align(Alignment.CenterStart)) { if (selection.isEmpty()) onClose() else selection = emptyList() }
            if (selection.isNotEmpty()) Text("${selection.size} " + if (selection.size == 1) "SELECIONADA" else "SELECIONADAS", Modifier.align(Alignment.Center), style = Tokens.Type.code, color = c.text)
            else if (ui.access != GalleryAccess.NONE) Row(
                Modifier.align(Alignment.Center).height(40.dp).clip(Tokens.Radius.control).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.control)
                    .clickable(role = Role.Button, onClickLabel = "Escolher álbum") { choosing = true }.padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name.uppercase(), Modifier.padding(end = 6.dp), style = Tokens.Type.micro, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Down, null, Modifier.size(14.dp), tint = c.secondary)
            }
            if (ui.access != GalleryAccess.NONE && selection.isEmpty()) IconTap(if (settings.columns == 3) Icons.Grid else Icons.Grid4, "Mostrar ${if (settings.columns == 3) 4 else 3} colunas", Modifier.align(Alignment.CenterEnd), tint = c.secondary, size = 20.dp) {
                model.settings.update { it.copy(columns = if (it.columns == 3) 4 else 3) }
            }
        }
        if (ui.access == GalleryAccess.PARTIAL) LimitedNotice(context)
        if (guided && ui.access != GalleryAccess.NONE) Text("Escolha as fotos que vão acompanhar a guia.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), style = Tokens.Type.small, color = c.secondary, textAlign = TextAlign.Center)
        Box(Modifier.weight(1f)) {
            when {
                ui.access == GalleryAccess.NONE -> AskAccess(model, onEdit)
                ui.loading -> Skeletons(settings.columns)
                photos.isEmpty() -> Text(if (album == FAVORITE) "NENHUMA FAVORITA AINDA" else "NENHUMA FOTO NESTE ÁLBUM", Modifier.align(Alignment.Center), style = Tokens.Type.micro, color = c.secondary)
                else -> PhotoGrid(model, photos, settings.columns, settings.favorites, selection, grid, guided, { selection = it }) { viewing = it.key }
            }
        }
        if (selection.isNotEmpty()) {
            val chosen = selection.mapNotNull { key -> ui.photos.find { it.key == key } }
            Hairline()
            if (guided) Box(Modifier.background(c.surface).padding(16.dp)) {
                PrimaryButton(if (selection.size == 1) "Revelar 1 foto" else "Revelar ${selection.size} fotos", Modifier.fillMaxWidth()) { onBatch(selection) }
            } else Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 4.dp, vertical = 6.dp)) {
                val allFavorites = selection.all { it in settings.favorites }
                Act(if (allFavorites) Icons.HeartFull else Icons.Heart, "Favoritar") { model.favorite(selection, !allFavorites); selection = emptyList() }
                Act(Icons.Layers, "Revelar") { onBatch(selection) }
                Act(Icons.Collage, "Colagem", selection.size in 2..24) { onCollage(selection) }
                Act(Icons.Share, "Enviar") { share(context, chosen.map { it.uri }) }
                Act(Icons.Trash, "Apagar", color = c.danger) { delete(chosen) }
            }
        }
    }

    if (choosing) AlbumSheet(model, ui.albums, ui.photos, settings.favorites, album, { choosing = false }) { album = it; choosing = false }
    viewing?.let { key ->
        val list = photos.ifEmpty { ui.photos }
        val index = list.indexOfFirst { it.key == key }
        if (index >= 0) PhotoViewer(model, list, index, settings.favorites, { viewing = it.key }, { viewing = null }, delete, onEdit, onReopen)
        else if (!ui.loading) LaunchedEffect(key) { viewing = null }
    }
    removing?.let { list ->
        ConfirmSheet(if (list.size == 1) "Apagar esta foto?" else "Apagar ${list.size} fotos?", "Ela sai do celular. Neste Android não há lixeira.".takeIf { list.size == 1 } ?: "Elas saem do celular. Neste Android não há lixeira.", "Apagar", onClose = { removing = null }) {
            gate { model.delete(list) }
        }
    }
    LaunchedEffect(ui.photos.size) { if (selection.isNotEmpty() && ui.photos.none { it.key in selection }) selection = emptyList() }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Act(icon: ImageVector, label: String, enabled: Boolean = true, color: androidx.compose.ui.graphics.Color = Tokens.colors.text, onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(Tokens.Radius.control).alpha(if (enabled) 1f else 0.35f).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(vertical = 6.dp),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(20.dp), tint = color)
    Text(label.uppercase(), Modifier.padding(top = 4.dp), style = Tokens.Type.micro.copy(fontSize = Tokens.Type.micro.fontSize * 0.86f, letterSpacing = Tokens.Type.micro.letterSpacing * 0.5f), color = color, maxLines = 1, softWrap = false)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(
    model: GalleryViewModel, photos: List<GalleryPhoto>, columns: Int, favorites: Set<String>, selection: List<String>,
    state: androidx.compose.foundation.lazy.grid.LazyGridState, choosing: Boolean, onSelection: (List<String>) -> Unit, onView: (GalleryPhoto) -> Unit,
) {
    val c = Tokens.colors
    val haptics = rememberHaptics()
    val months = remember(photos) { photos.groupBy { dateOf(it.addedAt * 1000).month() }.toList() }
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), state, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        months.forEach { (month, list) ->
            stickyHeader(key = month) {
                Text(month, Modifier.fillMaxWidth().background(c.canvas).padding(horizontal = 16.dp, vertical = 9.dp), style = Tokens.Type.code, color = c.secondary)
            }
            items(list, key = { it.key }, contentType = { "photo" }) { p ->
                val at = selection.indexOf(p.key)
                val source = remember { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120))
                fun toggle() = onSelection(if (at >= 0) selection - p.key else selection + p.key)
                Box(
                    Modifier.aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale }
                        .combinedClickable(source, null, onLongClickLabel = "Selecionar", onLongClick = { haptics.hold(); toggle() }) { haptics.tick(); if (selection.isEmpty() && !choosing) onView(p) else toggle() }
                        .semantics { if (selection.isNotEmpty()) selected = at >= 0 },
                ) {
                    GalleryThumb(model, p.uri, Modifier.fillMaxSize())
                    if (p.raw) Engraved("RAW", Modifier.align(Alignment.BottomEnd).padding(4.dp))
                    if (p.key in favorites) Icon(Icons.HeartFull, "Favorita", Modifier.align(Alignment.BottomStart).padding(6.dp).size(12.dp), tint = DarkPalette.text)
                    if (at >= 0) {
                        Box(Modifier.fillMaxSize().background(DarkPalette.canvas.copy(alpha = 0.35f)).border(1.5.dp, c.accent))
                        Text(
                            "%02d".format(at + 1), Modifier.align(Alignment.TopEnd).padding(5.dp).background(c.accent, Tokens.Radius.frame).padding(horizontal = 5.dp, vertical = 2.dp),
                            style = Tokens.Type.code, color = DarkPalette.canvas,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Skeletons(columns: Int) {
    val alpha by rememberInfiniteTransition().animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse))
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().padding(top = 34.dp), userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        items(columns * 8) { Box(Modifier.aspectRatio(1f).graphicsLayer { this.alpha = alpha }.background(Tokens.colors.elevated)) }
    }
}

@Composable
private fun LimitedNotice(context: Context) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    Hairline()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Mostrando só as fotos que você liberou.", Modifier.weight(1f), style = Tokens.Type.small, color = Tokens.colors.secondary)
        Text("MUDAR", Modifier.clip(Tokens.Radius.frame).clickable { ask.launch(Gallery.PERMISSIONS) }.padding(horizontal = 10.dp, vertical = 14.dp), style = Tokens.Type.micro, color = Tokens.colors.text)
    }
    Hairline()
}

@Composable
private fun AskAccess(model: GalleryViewModel, onEdit: (Uri) -> Unit) {
    val context = LocalContext.current
    val c = Tokens.colors
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result -> refused = result.values.none { it }; model.refresh() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onEdit) }
    val activity = context.activity()
    val blocked = refused && activity != null && Gallery.PERMISSIONS.none { activity.shouldShowRequestPermissionRationale(it) }
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        ViewfinderCorners(Modifier.fillMaxWidth().height(360.dp)) {
            Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SUAS FOTOS", style = Tokens.Type.micro, color = c.text)
                Text(
                    if (blocked) "O acesso foi negado. Dá para liberar em Permissões, nas configurações do app."
                    else "Para mostrar sua galeria aqui, o Haluvox precisa ler as fotos. Nada sai do celular: o app nem tem acesso à internet.",
                    Modifier.padding(top = 10.dp, bottom = 22.dp), style = Tokens.Type.body, color = c.secondary, textAlign = TextAlign.Center,
                )
                if (blocked) PrimaryButton("Abrir configurações", Modifier.fillMaxWidth()) { openSettings(context) }
                else PrimaryButton("Permitir acesso", Modifier.fillMaxWidth()) { ask.launch(Gallery.PERMISSIONS) }
                SecondaryButton("Escolher uma foto", Modifier.padding(top = 10.dp).fillMaxWidth()) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
        }
    }
}

@Composable
private fun AlbumSheet(model: GalleryViewModel, albums: List<Album>, photos: List<GalleryPhoto>, favorites: Set<String>, selected: Long, onClose: () -> Unit, onSelect: (Long) -> Unit) = Sheet(onClose, "Álbuns") {
    val liked = remember(photos, favorites) { photos.filter { it.key in favorites } }
    val rows = listOf(Album(ALL, "Todas as fotos", photos.size, photos.firstOrNull()?.uri ?: Uri.EMPTY), Album(FAVORITE, "Favoritas", liked.size, liked.firstOrNull()?.uri ?: Uri.EMPTY)) + albums
    LazyColumn(Modifier.heightIn(max = 460.dp)) {
        items(rows.size, key = { rows[it].id }) { i ->
            val a = rows[i]
            Row(Modifier.fillMaxWidth().clickable { onSelect(a.id) }.semantics { this.selected = a.id == selected }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                val shape = Modifier.size(44.dp).clip(Tokens.Radius.frame)
                if (a.cover == Uri.EMPTY) Box(shape.background(Tokens.colors.surface)) else GalleryThumb(model, a.cover, shape)
                Text(a.name, Modifier.weight(1f).padding(horizontal = 14.dp), style = Tokens.Type.body, color = Tokens.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.id == selected) Icon(Icons.Check, null, Modifier.padding(end = 10.dp).size(16.dp), tint = Tokens.colors.accent)
                Text("${a.count}", style = Tokens.Type.code, color = Tokens.colors.secondary)
            }
        }
    }
}

/** Foto em tela cheia: deslize para passar, toque para esconder os botões, dois toques para aproximar. */
@Composable
private fun PhotoViewer(
    model: GalleryViewModel, photos: List<GalleryPhoto>, start: Int, favorites: Set<String>, onMove: (GalleryPhoto) -> Unit, onClose: () -> Unit,
    onDelete: (List<GalleryPhoto>) -> Unit, onEdit: (Uri) -> Unit, onReopen: (Project) -> Unit,
) {
    val context = LocalContext.current
    val projects by model.projects.list.collectAsStateWithLifecycle()
    val pager = rememberPagerState(start) { photos.size }
    var controls by rememberSaveable { mutableStateOf(true) }
    val move by androidx.compose.runtime.rememberUpdatedState(onMove)
    val current by androidx.compose.runtime.rememberUpdatedState(photos)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { page -> current.getOrNull(page)?.let(move) } }
    FullScreen(onClose) {
        val c = Tokens.colors
        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 12.dp, key = { photos.getOrNull(it)?.key ?: it }) { page ->
            val uri = photos.getOrNull(page)?.uri ?: return@HorizontalPager
            var failed by remember { mutableStateOf(false) }
            val image by produceState(model.gallery.cached(uri), uri) { model.gallery.large(uri)?.let { value = it } ?: run { failed = true } }
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                image?.let { ZoomableImage(it, Modifier.fillMaxSize(), doubleTap = true) { controls = !controls } }
                    ?: if (failed) Text("Não foi possível abrir esta foto", style = Tokens.Type.body, color = c.secondary) else ProgressLine(null, Modifier.size(120.dp, 2.dp))
            }
        }
        val photo = photos.getOrNull(pager.currentPage) ?: return@FullScreen
        val project = projects.firstOrNull { photo.key in it.outputs }
        AnimatedVisibility(controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(Tokens.Motion.quick()), exit = fadeOut(Tokens.Motion.quick())) {
            Row(Modifier.fillMaxWidth().background(c.glass).safeDrawingPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTap(Icons.Back, "Voltar", onClick = onClose)
                Text(project?.film?.uppercase() ?: dateOf(photo.addedAt * 1000).let { "${it.short()} ${it.year}" }, Modifier.weight(1f), style = Tokens.Type.code, color = c.text, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val liked = photo.key in favorites
                IconTap(if (liked) Icons.HeartFull else Icons.Heart, if (liked) "Tirar das favoritas" else "Favoritar", tint = if (liked) c.accent else c.text) { model.toggleFavorite(photo.key) }
                IconTap(Icons.Trash, "Apagar") { onDelete(listOf(photo)) }
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Tokens.Motion.quick()), exit = fadeOut(Tokens.Motion.quick())) {
            Column(Modifier.fillMaxWidth().background(c.glass).safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                if (project != null) PrimaryButton("Reabrir edição", Modifier.fillMaxWidth(), Icons.Reset) { onReopen(project) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Enviar", Modifier.weight(1f), Icons.Share) { share(context, listOf(photo.uri)) }
                    if (project != null) SecondaryButton("Do zero", Modifier.weight(1f), Icons.Film) { onEdit(photo.uri) }
                    else PrimaryButton("Revelar", Modifier.weight(1f), Icons.Film) { onEdit(photo.uri) }
                }
            }
        }
    }
}
