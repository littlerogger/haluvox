package com.littlerogger.lensphoto.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.littlerogger.lensphoto.data.LibraryState
import com.littlerogger.lensphoto.model.Cameras
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.render.ThumbLab
import com.littlerogger.lensphoto.smart.Suggestion
import com.littlerogger.lensphoto.ui.kit.FrameTile
import com.littlerogger.lensphoto.ui.kit.RowEdge
import com.littlerogger.lensphoto.ui.kit.RowGap
import com.littlerogger.lensphoto.ui.kit.TextTab
import com.littlerogger.lensphoto.ui.kit.rememberHaptics

/** Um visual oferecido na tira: filme do catálogo, câmera, receita ou filtro da pessoa. */
class StyleOption(val id: String, val title: String, val look: Look, val film: Film? = null, val recipe: Boolean = false, val why: String = "")

object Groups {
    const val FOR_YOU = "Para você"
    const val CAMERAS = "Câmeras"
    const val FAVORITES = "Favoritos"
    const val MINE = "Minhas"
    const val MONO = "P&B"

    fun all(catalog: FilmCatalog) = listOf(FOR_YOU, CAMERAS, FAVORITES, MINE) + catalog.brands.take(2) + MONO + catalog.brands.drop(2)
}

internal fun Film.option() = StyleOption(id, name, look(), this)

internal fun optionsOf(group: String, catalog: FilmCatalog, library: LibraryState, suggestions: List<Suggestion>): List<StyleOption> = when (group) {
    Groups.FOR_YOU -> suggestions.map { StyleOption(it.id, it.title, it.look, catalog.byId(it.id), why = it.reason) }
    Groups.CAMERAS -> Cameras.all.map { StyleOption(it.id, it.name, it.look(catalog)) }
    Groups.FAVORITES -> (catalog.films + library.customFilms).filter { it.id in library.favorites }.map { it.option() }
    Groups.MINE -> library.recipes.map { StyleOption(it.id, it.name, it.look, recipe = true) } + library.customFilms.map { it.option() }
    Groups.MONO -> catalog.films.filter { it.mono }.map { it.option() }
    else -> catalog.films.filter { it.brand == group }.map { it.option() }
}

/** Grupos em abas de texto e, embaixo, a tira de fotogramas. Serve ao editor, à câmera, ao lote e à colagem. */
@Composable
fun StylePicker(
    catalog: FilmCatalog, library: LibraryState, suggestions: List<Suggestion>, lab: ThumbLab,
    isSelected: (StyleOption) -> Boolean, onPick: (StyleOption) -> Unit, modifier: Modifier = Modifier,
    noneSelected: Boolean, onNone: (() -> Unit)?, start: String = Groups.FOR_YOU, groups: List<String> = remember { Groups.all(catalog) },
    beforeGroups: LazyListScope.() -> Unit = {}, leading: LazyListScope.(String) -> Unit = {},
    onGroup: (String) -> Unit = {}, onLongPress: ((StyleOption) -> Unit)? = null, first: Any? = null,
) {
    var group by rememberSaveable { mutableStateOf(if (start in groups) start else groups.first()) }
    val options = remember(group, library, suggestions) { optionsOf(group, catalog, library, suggestions) }
    val haptics = rememberHaptics()
    val strip = rememberLazyListState()
    LaunchedEffect(group, if (group == Groups.FOR_YOU) suggestions else null) {
        val at = options.indexOfFirst(isSelected)
        strip.requestScrollToItem(if (group == Groups.FOR_YOU || at < 0) 0 else at)
    }
    // Trocado por fora (tela cheia, busca): a tira vai até ele.
    val active = options.indexOfFirst(isSelected)
    LaunchedEffect(active) {
        val shown = strip.layoutInfo.visibleItemsInfo
        if (active >= 0 && shown.isNotEmpty() && shown.none { it.key == options[active].id }) strip.requestScrollToItem(active)
    }
    // Um item novo no começo da tira ([first]) entraria escondido à esquerda.
    LaunchedEffect(first) { if (first != null) strip.requestScrollToItem(0) }
    Column(modifier) {
        // Altura fixa: os ícones de busca são mais altos que as abas e saem da tela ao rolar.
        LazyRow(Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            beforeGroups()
            items(groups, key = { it }) { g -> TextTab(g, g == group) { group = g; onGroup(g) } }
        }
        LazyRow(Modifier.padding(top = 4.dp).height(102.dp), strip, contentPadding = RowEdge, horizontalArrangement = RowGap) {
            leading(group)
            if (onNone != null && group != Groups.MINE) item(key = "none") { FrameTile("Sem filme", noneSelected, rememberThumb(lab, Look()), onClick = onNone) }
            items(options, key = { it.id }) { o ->
                FrameTile(
                    o.title, isSelected(o), rememberThumb(lab, o.look), favorite = o.film?.id in library.favorites,
                    onLongClick = onLongPress?.let { press -> { haptics.hold(); press(o) } },
                ) { onPick(o) }
            }
            if (options.isEmpty() && (group == Groups.FAVORITES || group == Groups.MINE)) item(key = "empty") {
                Text(
                    if (group == Groups.FAVORITES) "Segure um filme no editor\npara guardar aqui." else "Suas receitas e filtros\nimportados ficam aqui.",
                    Modifier.padding(horizontal = 8.dp, vertical = 16.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
                )
            }
        }
    }
}

/** Ladrilho de ação na tira, com ícone em vez de foto. */
internal fun LazyListScope.actionTile(label: String, description: String, icon: ImageVector, holdLabel: String? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit) =
    item(key = label) {
        val haptics = rememberHaptics()
        FrameTile(label, false, null, icon = icon, description = description, onLongClick = onHold?.let { { haptics.hold(); it() } }, longClickLabel = holdLabel, onClick = onClick)
    }
