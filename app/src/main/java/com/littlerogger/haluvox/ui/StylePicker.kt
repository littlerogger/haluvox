package com.littlerogger.haluvox.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.data.LibraryState
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.smart.Suggestion
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.FrameTile
import com.littlerogger.haluvox.ui.kit.LocalMoving
import com.littlerogger.haluvox.ui.kit.RowEdge
import com.littlerogger.haluvox.ui.kit.RowGap
import com.littlerogger.haluvox.ui.kit.TextTab
import com.littlerogger.haluvox.ui.kit.rememberHaptics

/** Um visual oferecido na tira: filme do catálogo, câmera, receita ou filtro da pessoa. */
class StyleOption(val id: String, val title: String, val look: Look, val film: Film? = null, val recipe: Boolean = false)

object Groups {
    // Identificam o grupo (ficam guardados com a tela); o nome mostrado vem de label.
    const val FOR_YOU = "Para você"
    const val CAMERAS = "Câmeras"
    const val FAVORITES = "Favoritos"
    const val MINE = "Minhas"
    const val MONO = "P&B"

    fun all(catalog: FilmCatalog) = listOf(FOR_YOU, CAMERAS, FAVORITES, MINE) + catalog.brands.take(2) + MONO + catalog.brands.drop(2)

    /** Nome mostrado do grupo; marcas de filme são nomes próprios e ficam como são. */
    fun label(group: String): String = when (group) {
        FOR_YOU -> tr(R.string.group_for_you)
        CAMERAS -> tr(R.string.group_cameras)
        FAVORITES -> tr(R.string.group_favorites)
        MINE, Film.CUSTOM -> tr(R.string.group_mine)
        MONO -> tr(R.string.group_mono)
        Film.CINEMA -> tr(R.string.group_cinema)
        Film.LAB -> tr(R.string.group_lab)
        else -> group
    }
}

internal fun Film.option() = StyleOption(id, name, look(), this)

internal fun optionsOf(group: String, catalog: FilmCatalog, library: LibraryState, suggestions: List<Suggestion>): List<StyleOption> = when (group) {
    Groups.FOR_YOU -> suggestions.map { StyleOption(it.id, it.title, it.look, catalog.byId(it.id)) }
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
    // O grupo novo entra como filme puxado: um fotograma depois do outro.
    val moving = LocalMoving.current
    val pull = remember(group) { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(pull) { pull.animateTo(1f, tween(PULL, easing = LinearEasing)) }
    fun Modifier.pulled(index: Int) = graphicsLayer {
        if (pull.value >= 1f) return@graphicsLayer
        val place = (index - strip.firstVisibleItemIndex).coerceIn(0, 7)
        val t = Tokens.Motion.easing.transform(((pull.value * PULL - place * 45) / (PULL - 7 * 45)).coerceIn(0f, 1f))
        alpha = t
        translationX = (1 - t) * 72.dp.toPx()
    }
    LaunchedEffect(group, if (group == Groups.FOR_YOU) suggestions else null) {
        val at = options.indexOfFirst(isSelected)
        strip.requestScrollToItem(if (group == Groups.FOR_YOU || at < 0) 0 else at)
    }
    // Trocado por fora (tela cheia, busca): a tira vai até ele.
    val active = options.indexOfFirst(isSelected)
    LaunchedEffect(active) {
        val shown = strip.layoutInfo.visibleItemsInfo
        if (active < 0 || shown.isEmpty()) return@LaunchedEffect
        val at = shown.find { it.key == options[active].id }
        if (at == null) { strip.requestScrollToItem(active); return@LaunchedEffect }
        // Escolhido na beirada: a tira anda só o bastante para o vizinho aparecer.
        val view = strip.layoutInfo
        val room = at.size * 2 / 3
        val over = at.offset + at.size + room - (view.viewportEndOffset - view.afterContentPadding)
        val under = at.offset - room
        if (over > 0) strip.animateScrollBy(over.toFloat(), Tokens.Motion.long()) else if (under < 0) strip.animateScrollBy(under.toFloat(), Tokens.Motion.long())
    }
    // Um item novo no começo da tira ([first]) entraria escondido à esquerda.
    LaunchedEffect(first) { if (first != null) strip.requestScrollToItem(0) }
    Column(modifier) {
        // Altura fixa: os ícones de busca são mais altos que as abas e saem da tela ao rolar.
        LazyRow(Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            beforeGroups()
            items(groups, key = { it }) { g -> TextTab(Groups.label(g), g == group) { group = g; onGroup(g) } }
        }
        LazyRow(Modifier.padding(top = 4.dp).height(102.dp), strip, contentPadding = RowEdge, horizontalArrangement = RowGap) {
            leading(group)
            if (onNone != null && group != Groups.MINE) item(key = "none") { FrameTile(tr(R.string.no_film), noneSelected, rememberThumb(lab, Look()), Modifier.pulled(0), onClick = { haptics.tick(); onNone() }) }
            itemsIndexed(options, key = { _, o -> o.id }) { i, o ->
                FrameTile(
                    o.title, isSelected(o), rememberThumb(lab, o.look), Modifier.pulled(i + 1), favorite = o.film?.id in library.favorites,
                    onLongClick = onLongPress?.let { press -> { haptics.hold(); press(o) } },
                ) { haptics.tick(); onPick(o) }
            }
            if (options.isEmpty() && (group == Groups.FAVORITES || group == Groups.MINE)) item(key = "empty") {
                Text(
                    if (group == Groups.FAVORITES) tr(R.string.empty_favorites) else tr(R.string.empty_mine),
                    Modifier.padding(horizontal = 8.dp, vertical = 16.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
                )
            }
        }
    }
}

/** Milissegundos para o grupo inteiro entrar. */
private const val PULL = 620

/** Ladrilho de ação na tira, com ícone em vez de foto. */
internal fun LazyListScope.actionTile(label: String, description: String, icon: ImageVector, holdLabel: String? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit) =
    item(key = label) {
        val haptics = rememberHaptics()
        FrameTile(label, false, null, icon = icon, description = description, onLongClick = onHold?.let { { haptics.hold(); it() } }, longClickLabel = holdLabel, onClick = onClick)
    }
