package com.littlerogger.haluvox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.GalleryViewModel
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.data.Project
import com.littlerogger.haluvox.data.Projects
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.ActionRow
import com.littlerogger.haluvox.ui.kit.ConfirmSheet
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.LocalPassage
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Sheet
import com.littlerogger.haluvox.ui.kit.ViewfinderCorners
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import com.littlerogger.haluvox.ui.kit.travels

@Composable
internal fun rememberProjectThumb(projects: Projects, p: Project): Bitmap? {
    val thumb by produceState(projects.cached(p), p.id, p.thumbAt) { projects.thumb(p)?.let { value = it } }
    return thumb
}

private const val CARD = "card"

/** Mesa de luz: rascunho em andamento, últimas fotos do celular e os negativos guardados. */
@Composable
fun HomeScreen(
    gallery: GalleryViewModel, onOpen: (Project) -> Unit, onDelete: (Project) -> Unit, onLead: (Project) -> Unit, onGallery: (String?) -> Unit,
    onCamera: () -> Unit, onSettings: () -> Unit, onGuide: () -> Unit, onVideo: (Uri) -> Unit,
) {
    val c = Tokens.colors
    val projects by gallery.projects.list.collectAsStateWithLifecycle()
    val ui by gallery.ui.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    var held by remember { mutableStateOf<Project?>(null) }
    /** De onde a foto partiu para o editor: o cartão ([CARD]) ou o negativo com este id. O rascunho aparece nos dois. */
    var from by rememberSaveable { mutableStateOf("") }
    var removing by remember { mutableStateOf<Project?>(null) }
    val state = rememberLazyGridState()
    LifecycleResumeEffect(Unit) { gallery.refresh(); onPauseOrDispose { } }

    val draft = projects.firstOrNull { it.draft }
    // Na volta ela pousa de onde saiu; se veio da galeria, ou se o cartão sumiu, no negativo mais recente.
    val leaving = LocalPassage.current?.leaving == true
    val spot = if (leaving || from.isNotEmpty() && (from != CARD || draft != null)) from else if (draft != null) CARD else projects.firstOrNull()?.id
    val update by LocalContext.current.core.updates.state.collectAsStateWithLifecycle()
    // As fotos do celular e os negativos novos entram por cima: quem está no alto da tela continua no alto.
    val top = listOf(update.version, ui.photos.isNotEmpty(), draft?.id, projects.firstOrNull()?.id)
    val seen = remember { mutableStateOf(top) }
    if (seen.value != top) {
        seen.value = top
        Snapshot.withoutReadObservation { if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0) }
    }
    val columns = if (projects.size > 12) 3 else 2
    // O seletor do próprio Android: o app só enxerga o vídeo escolhido, sem pedir permissão.
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onVideo) }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("HALUVOX", Modifier.weight(1f), style = Tokens.Type.title.copy(fontSize = 16.sp, letterSpacing = 0.16.em), color = c.text)
            IconTap(Icons.Book, tr(R.string.film_guide), tint = c.secondary, size = 20.dp, onClick = onGuide)
            IconTap(Icons.Settings, tr(R.string.settings), tint = c.secondary, size = 20.dp, onClick = onSettings)
        }
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.weight(1f), state, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (update.version != null) item(key = "update", span = full) { UpdateCard(update) }
            if (draft != null) item(key = "draft", span = full) { DraftCard(gallery.projects, draft, spot == CARD) { from = CARD; onOpen(draft) } }
            if (ui.photos.isNotEmpty()) item(key = "recent", span = full) {
                Column(Modifier.padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(R.string.on_phone), Modifier.weight(1f), style = Tokens.Type.micro, color = c.secondary)
                        Text(
                            tr(R.string.see_all), Modifier.clip(Tokens.Radius.frame).clickable(role = Role.Button) { onGallery(null) }.padding(horizontal = 8.dp, vertical = 10.dp),
                            style = Tokens.Type.micro, color = c.text,
                        )
                    }
                    val strip = rememberLazyListState()
                    // Quem está no começo da faixa continua no começo: a foto recém-tirada entra à vista, não escondida à esquerda.
                    remember(ui.photos) { if (Snapshot.withoutReadObservation { strip.firstVisibleItemIndex } == 0) strip.requestScrollToItem(0) }
                    LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ui.photos.take(14), key = { it.key }) { p ->
                            GalleryThumb(gallery, p.uri, Modifier.size(76.dp).clip(Tokens.Radius.frame).border(1.dp, c.hairline, Tokens.Radius.frame).clickable { onGallery(p.key) })
                        }
                    }
                }
            }
            if (projects.isEmpty()) item(key = "empty", span = full) { EmptyTable { onGallery(null) } }
            else item(key = "title", span = full) {
                Row(Modifier.padding(top = 8.dp)) {
                    Text(tr(R.string.negatives).uppercase(), Modifier.weight(1f), style = Tokens.Type.micro, color = c.secondary)
                    Text("${projects.size}", style = Tokens.Type.code, color = c.secondary)
                }
            }
            itemsIndexed(projects, key = { _, p -> p.id }) { i, p ->
                Negative(gallery.projects, p, projects.size - i, spot == p.id, { haptics.hold(); held = p }) { from = p.id; onOpen(p) }
            }
        }
        Row(Modifier.fillMaxWidth().background(c.canvas).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SecondaryButton(tr(R.string.gallery), Modifier.weight(1f), Icons.Images, height = 56.dp, side = 6.dp) { onGallery(null) }
            Box(
                Modifier.size(68.dp).clip(CircleShape).border(1.5.dp, c.text, CircleShape).padding(6.dp).background(c.text, CircleShape)
                    .clickable(role = Role.Button, onClick = onCamera).semantics { contentDescription = tr(R.string.camera) },
                Alignment.Center,
            ) {
                Icon(Icons.Camera, null, Modifier.size(24.dp), tint = c.canvas)
                Box(Modifier.align(Alignment.TopCenter).padding(top = 7.dp).size(4.dp).background(c.accent, CircleShape))
            }
            SecondaryButton(tr(R.string.video), Modifier.weight(1f), Icons.Video, height = 56.dp, side = 6.dp) { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
        }
    }
    held?.let { p ->
        Sheet({ held = null }, p.title()) {
            ActionRow(Icons.Film, tr(R.string.open_with_edits)) { held = null; from = p.id; onOpen(p) }
            ActionRow(Icons.Layers, tr(R.string.use_as_guide), tr(R.string.use_as_guide_about)) { held = null; onLead(p) }
            ActionRow(Icons.Trash, tr(R.string.delete_negative), tr(R.string.delete_negative_about), c.danger) { held = null; removing = p }
        }
    }
    removing?.let { p ->
        ConfirmSheet(tr(R.string.delete_negative_q), if (p.draft) tr(R.string.draft_lost) else tr(R.string.saved_stays), tr(R.string.delete), onClose = { removing = null }) { onDelete(p) }
    }
}

@Composable
private fun DraftCard(projects: Projects, p: Project, travels: Boolean, onClick: () -> Unit) {
    val c = Tokens.colors
    Row(
        Modifier.fillMaxWidth().clip(Tokens.Radius.button).background(c.surface).border(1.dp, c.hairline, Tokens.Radius.button).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp).travels(travels).clip(Tokens.Radius.frame).background(c.elevated)) { rememberProjectThumb(projects, p)?.let { Picture(it, Modifier.fillMaxSize()) } }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 7.dp).size(4.dp).background(c.accent, CircleShape))
                Text(tr(R.string.continue_edit), style = Tokens.Type.micro, color = c.text)
            }
            Text(p.title(), Modifier.padding(top = 5.dp), style = Tokens.Type.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(dateOf(p.updated).short(), style = Tokens.Type.code, color = c.secondary)
        }
        Icon(Icons.Right, null, Modifier.padding(end = 6.dp).size(18.dp), tint = c.secondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Negative(projects: Projects, p: Project, number: Int, travels: Boolean, onHold: () -> Unit, onClick: () -> Unit) {
    val c = Tokens.colors
    Column(Modifier.combinedClickable(onLongClickLabel = tr(R.string.more_options), onLongClick = onHold, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.86f).travels(travels).clip(Tokens.Radius.frame).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.frame)) {
            rememberProjectThumb(projects, p)?.let { Picture(it, Modifier.fillMaxSize(), tr(R.string.photo_in, p.title())) }
            if (p.draft) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(6.dp).background(c.accent, CircleShape).semantics { contentDescription = tr(R.string.draft) })
        }
        Row(Modifier.padding(top = 6.dp)) {
            Text("%02dA".format(number), style = Tokens.Type.code, color = c.accent)
            Text(p.title().uppercase(), Modifier.weight(1f).padding(horizontal = 6.dp), style = Tokens.Type.code, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(dateOf(p.updated).short(), style = Tokens.Type.code, color = c.secondary)
    }
}

@Composable
private fun EmptyTable(onOpen: () -> Unit) = ViewfinderCorners(Modifier.padding(top = 24.dp).fillMaxWidth().height(300.dp)) {
    val c = Tokens.colors
    Column(Modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr(R.string.no_negatives), style = Tokens.Type.micro, color = c.text, textAlign = TextAlign.Center)
        Text(tr(R.string.no_negatives_about), Modifier.padding(top = 10.dp, bottom = 22.dp), style = Tokens.Type.body, color = c.secondary, textAlign = TextAlign.Center)
        PrimaryButton(tr(R.string.open_photo), onClick = onOpen)
    }
}
