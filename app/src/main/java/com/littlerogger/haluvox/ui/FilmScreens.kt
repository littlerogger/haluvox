package com.littlerogger.haluvox.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.EditorUi
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.data.LibraryState
import com.littlerogger.haluvox.data.Trait
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.FrameTile
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.Input
import com.littlerogger.haluvox.ui.kit.Picture
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.Segmented
import com.littlerogger.haluvox.ui.kit.TextTab
import com.littlerogger.haluvox.ui.kit.TopBar
import com.littlerogger.haluvox.ui.kit.arriving
import com.littlerogger.haluvox.ui.kit.rememberHaptics

/** Fundo opaco para telas que cobrem outra. */
@Composable
internal fun Modifier.cover(color: androidx.compose.ui.graphics.Color) =
    fillMaxSize().arriving().background(color).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }

/** Todos os filmes, com busca. Serve para escolher um filme no editor e para abrir as páginas do guia. */
@Composable
fun FilmBrowser(catalog: FilmCatalog, library: LibraryState, lab: ThumbLab, title: String, back: ImageVector, isSelected: (Film) -> Boolean, onClose: () -> Unit, onPick: (Film) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val films = remember(query, library.customFilms) {
        val q = searchable(query)
        (library.customFilms + catalog.films).filter { q in searchable(Groups.label(it.brand) + it.fullName) || q in searchable(it.name) }
            .groupBy { it.brand }.toList().sortedBy { (b, _) -> catalog.brands.indexOf(b) }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.cover(Tokens.colors.canvas).safeDrawingPadding()) {
        TopBar(title, onClose, back = back)
        Input(query, { query = it }, tr(R.string.search_films), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), Icons.Search)
        if (films.isEmpty()) Text(tr(R.string.no_match), Modifier.padding(16.dp), style = Tokens.Type.body, color = Tokens.colors.secondary)
        LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            films.forEach { (brand, group) ->
                item(key = brand, span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 10.dp)) {
                        Text(Groups.label(brand).uppercase(), Modifier.weight(1f), style = Tokens.Type.micro, color = Tokens.colors.secondary)
                        Text("${group.size}", style = Tokens.Type.code, color = Tokens.colors.muted)
                    }
                }
                items(group, key = { it.id }) { f ->
                    FrameTile(f.name, isSelected(f), rememberThumb(lab, f.look()), Modifier.fillMaxWidth(), favorite = f.id in library.favorites) { onPick(f) }
                }
            }
        }
    }
}

/** Página do guia: a foto no filme, história, quando usar e o temperamento medido. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilmPageScreen(film: Film, library: LibraryState, lab: ThumbLab, onClose: () -> Unit, use: (() -> Unit)?) {
    val core = LocalContext.current.core
    val c = Tokens.colors
    val page = remember(film) { core.guide.page(film) }
    val shot = rememberThumb(lab, film.look())
    val plain = rememberThumb(lab, Look())
    var before by remember { mutableStateOf(false) }
    val favorite = film.id in library.favorites
    BackHandler(onBack = onClose)
    Column(Modifier.cover(c.canvas).safeDrawingPadding()) {
        TopBar(Groups.label(film.brand), onClose) {
            IconTap(if (favorite) Icons.HeartFull else Icons.Heart, if (favorite) tr(R.string.unfavorite_film) else tr(R.string.make_favorite), tint = if (favorite) c.accent else c.text) {
                core.library.update { it.copy(favorites = if (favorite) it.favorites - film.id else it.favorites + film.id) }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp).clip(Tokens.Radius.frame).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.frame)
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); before = true; waitForUpOrCancellation(); before = false } }
                    .semantics { contentDescription = tr(R.string.film_example, film.fullName) },
                Alignment.Center,
            ) {
                (if (before) plain else shot)?.let { Picture(it, Modifier.fillMaxWidth(), scale = ContentScale.Fit) }
                Engraved(if (before) tr(R.string.no_film).uppercase() else tr(R.string.hold_to_compare), Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
            Text(film.fullName, Modifier.padding(top = 18.dp), style = Tokens.Type.title, color = c.text)
            page.kind?.let { Text(it, Modifier.padding(top = 4.dp), style = Tokens.Type.code, color = c.secondary) }
            page.years?.let { Text(it, Modifier.padding(top = 2.dp), style = Tokens.Type.code, color = c.secondary) }
            if (page.story.isNotEmpty()) Section(tr(R.string.history), page.story)
            page.use?.let { Section(tr(R.string.when_to_use), it) }
            if (page.scenes.isNotEmpty()) Section(tr(R.string.good_for), page.scenes.joinToString(" · ") { it.label })
            if (page.traits.isNotEmpty()) {
                Text(tr(R.string.temperament), Modifier.padding(top = 20.dp, bottom = 6.dp), style = Tokens.Type.micro, color = c.secondary)
                page.traits.forEach { TraitLine(it) }
                Text(tr(R.string.temperament_about), Modifier.padding(top = 8.dp), style = Tokens.Type.small, color = c.secondary)
            }
            Box(Modifier.height(24.dp))
        }
        if (use != null) PrimaryButton(tr(R.string.use_film), Modifier.fillMaxWidth().padding(16.dp), onClick = use)
    }
}

@Composable
private fun Section(title: String, text: String) {
    Text(title.uppercase(), Modifier.padding(top = 20.dp, bottom = 6.dp), style = Tokens.Type.micro, color = Tokens.colors.secondary)
    Text(text, style = Tokens.Type.body, color = Tokens.colors.text)
}

@Composable
private fun TraitLine(t: Trait) {
    val c = Tokens.colors
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t.low, Modifier.width(76.dp), style = Tokens.Type.small, color = c.secondary)
        Canvas(Modifier.weight(1f).height(14.dp)) {
            val y = size.height / 2
            drawLine(c.strong, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            drawLine(c.strong, Offset(size.width / 2, y - 3.dp.toPx()), Offset(size.width / 2, y + 3.dp.toPx()), 1.dp.toPx())
            val x = size.width * (t.value + 1) / 2
            drawLine(c.accent, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
        }
        Text(t.high, Modifier.width(86.dp).padding(start = 10.dp), style = Tokens.Type.small, color = c.secondary)
    }
}

/** Quatro ou nove filmes na mesma foto; tocar em um escolhe. */
@Composable
fun CompareScreen(model: EditorViewModel, ui: EditorUi, start: String, onClose: () -> Unit) {
    val c = Tokens.colors
    val haptics = rememberHaptics()
    var many by rememberSaveable { mutableStateOf(false) }
    var group by rememberSaveable { mutableStateOf(if (optionsOf(start, model.catalog, ui.library, ui.suggestions).isEmpty()) Groups.CAMERAS else start) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val count = if (many) 9 else 4
    val options = remember(group, ui.library, ui.suggestions) { optionsOf(group, model.catalog, ui.library, ui.suggestions) }
    val pages = ((options.size + count - 1) / count).coerceAtLeast(1)
    val shown = options.drop(page.coerceAtMost(pages - 1) * count).take(count)
    BackHandler(onBack = onClose)
    Column(Modifier.cover(c.canvas).safeDrawingPadding()) {
        TopBar(tr(R.string.compare), onClose, back = Icons.Close)
        val side = if (many) 3 else 2
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            repeat(side) { row ->
                Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                    repeat(side) { col ->
                        val o = shown.getOrNull(row * side + col)
                        if (o == null) Box(Modifier.weight(1f)) else CompareCell(o, rememberCompare(model, ui, o), isActive(o, ui.edit), Modifier.weight(1f)) {
                            haptics.detent()
                            if (o.film != null) model.chooseFilm(o.film) else model.chooseStyle(o.look)
                            onClose()
                        }
                    }
                }
            }
            if (options.isEmpty()) Text(tr(R.string.empty_group), Modifier.padding(16.dp), style = Tokens.Type.body, color = c.secondary)
        }
        androidx.compose.foundation.lazy.LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
            items(Groups.all(model.catalog).size, key = { it }) { i -> Groups.all(model.catalog)[i].let { g -> TextTab(Groups.label(g), g == group) { group = g; page = 0 } } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Segmented(listOf(false, true), many, Modifier.width(140.dp), label = { tr(R.string.films_count, if (it) 9 else 4) }) { many = it; page = 0 }
            Text("${page.coerceAtMost(pages - 1) + 1}/$pages", Modifier.weight(1f), style = Tokens.Type.code, color = c.secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconTap(Icons.Back, tr(R.string.previous_films), enabled = page > 0) { page-- }
            IconTap(Icons.Right, tr(R.string.next_films), enabled = page < pages - 1) { page++ }
        }
    }
}

/** Mesmo visual que ficaria no editor: os ajustes da pessoa continuam. */
@Composable
private fun rememberCompare(model: EditorViewModel, ui: EditorUi, o: StyleOption): Bitmap? {
    val look = remember(o.id, ui.edit) {
        (if (o.film != null) model.withFilm(ui.edit, o.film) else model.withStyle(ui.edit, o.look)).look
    }
    return rememberThumb(model.compare, look.copy(backdrop = com.littlerogger.haluvox.model.Backdrop()))
}

@Composable
private fun CompareCell(o: StyleOption, picture: Bitmap?, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Tokens.colors
    Box(
        modifier.fillMaxSize().clip(Tokens.Radius.frame).background(c.elevated)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.hairline, Tokens.Radius.frame).clickable(onClick = onClick),
    ) {
        picture?.let { Picture(it, Modifier.fillMaxSize().padding(1.dp).clip(Tokens.Radius.frame), o.title) }
        Text(
            o.title.uppercase(), Modifier.align(Alignment.BottomStart).padding(6.dp).clip(Tokens.Radius.frame).background(DarkPalette.glass).padding(horizontal = 6.dp, vertical = 3.dp),
            style = Tokens.Type.micro.copy(fontSize = Tokens.Type.micro.fontSize * 0.9f), color = DarkPalette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
