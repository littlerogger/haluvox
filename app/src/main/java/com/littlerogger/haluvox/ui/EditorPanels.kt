package com.littlerogger.haluvox.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.EditorUi
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.Person
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.data.Recipe
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Channel
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.Curve
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Hue
import com.littlerogger.haluvox.model.LEAKS
import com.littlerogger.haluvox.model.Lens
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Mark
import com.littlerogger.haluvox.model.MarkKind
import com.littlerogger.haluvox.model.Mood
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.model.ParamGroup
import com.littlerogger.haluvox.model.Restored
import com.littlerogger.haluvox.render.Marks
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.ActionRow
import com.littlerogger.haluvox.ui.kit.ConfirmSheet
import com.littlerogger.haluvox.ui.kit.FrameTile
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.Input
import com.littlerogger.haluvox.ui.kit.Pill
import com.littlerogger.haluvox.ui.kit.PrecisionRulerSlider
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.RowEdge
import com.littlerogger.haluvox.ui.kit.RowGap
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Sheet
import com.littlerogger.haluvox.ui.kit.TextTab
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import java.util.UUID
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// region Filmes

internal fun isActive(o: StyleOption, edit: EditState): Boolean =
    if (o.film == null) o.look != Look() && edit.style == o.look && edit.look.lut == o.look.lut
    // Nas fotos da câmera ao vivo da versão 3.0, o filme sozinho ficou guardado como se fosse uma receita.
    else o.film.variants.any { it.lut == edit.look.lut } && (edit.style.lut != edit.look.lut || edit.style.copy(strength = 1f) == Look(lut = edit.style.lut))

@Composable
fun FilmsPanel(model: EditorViewModel, ui: EditorUi, group: String, onGroup: (String) -> Unit, onBrowse: () -> Unit, onCompare: () -> Unit, onGuide: (String) -> Unit, onSaveRecipe: () -> Unit) {
    val context = LocalContext.current
    val look = ui.edit.look
    val film = model.filmOf(look.lut)
    var detail by rememberSaveable { mutableStateOf(false) }
    var mixing by rememberSaveable { mutableStateOf(false) }
    var wishing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<StyleOption?>(null) }
    val importLut = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.importLut(it, displayName(context, it)) } }
    val copyStyle = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(model::copyStyle) }
    if (film == null) { detail = false; mixing = false }

    AnimatedVisibility(detail && film != null, enter = expandVertically(Tokens.Motion.normal()) + fadeIn(Tokens.Motion.normal()), exit = shrinkVertically(Tokens.Motion.quick()) + fadeOut(Tokens.Motion.quick())) {
        if (film != null) FilmDetail(model, ui, film, mixing, { mixing = it }) { onGuide(film.id) }
    }
    val groups = remember(mixing) { Groups.all(model.catalog).filter { !mixing || it != Groups.CAMERAS } }
    key(mixing) {
        StylePicker(
            model.catalog, ui.library, if (mixing) ui.suggestions.filter { model.catalog.byId(it.id) != null } else ui.suggestions, model.thumbs,
            isSelected = { o -> if (mixing) o.film != null && o.look.lut == look.lut2 else isActive(o, ui.edit) },
            onPick = { o ->
                when {
                    mixing -> if (o.film != null && o.film != film) model.mixWith(o.film) else model.message(tr(R.string.blend_other))
                    isActive(o, ui.edit) -> detail = !detail
                    o.film != null -> model.chooseFilm(o.film)
                    else -> model.chooseStyle(o.look)
                }
            },
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp), groups = groups, start = if (mixing) model.catalog.brands.first() else group, onGroup = { if (!mixing) onGroup(it) },
            noneSelected = if (mixing) look.lut2 == null else look.lut == null && ui.edit.style == Look(),
            onNone = { if (mixing) model.mixWith(null) else model.chooseStyle(Look()) },
            beforeGroups = {
                if (!mixing) {
                    item(key = "browse") { IconTap(Icons.Search, tr(R.string.search_all), tint = Tokens.colors.secondary, size = 19.dp, onClick = onBrowse) }
                    item(key = "compare") { IconTap(Icons.Compare, tr(R.string.compare_films), tint = Tokens.colors.secondary, size = 19.dp, onClick = onCompare) }
                } else item(key = "mixing") { Text(tr(R.string.blend_with), Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp), style = Tokens.Type.micro, color = Tokens.colors.accent) }
            },
            leading = { group ->
                if (group == Groups.FOR_YOU && !mixing) {
                    actionTile(tr(R.string.auto), tr(R.string.auto_about), Icons.Wand, tr(R.string.draw_film), model::surprise, model::chooseForMe)
                    actionTile(tr(R.string.mood), tr(R.string.mood_about), Icons.Sparkles) { wishing = true }
                }
                if (group == Groups.MINE && !mixing) {
                    actionTile(tr(R.string.recipe), tr(R.string.recipe_about), Icons.Save, onClick = onSaveRecipe)
                    actionTile(tr(R.string.copy), tr(R.string.copy_about), Icons.Palette) { copyStyle.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    // Arquivos .cube não têm um tipo MIME padrão, por isso aceita qualquer um e o conteúdo é validado depois.
                    actionTile(tr(R.string.import_filter), tr(R.string.import_about), Icons.Plus) { importLut.launch(arrayOf("*/*")) }
                }
            },
            onLongPress = { o ->
                when {
                    o.recipe || o.film?.brand == Film.CUSTOM -> removing = o
                    o.film != null -> {
                        model.message(tr(if (o.film.id in ui.library.favorites) R.string.left_favorites else R.string.in_favorites, o.film.name))
                        model.toggleFavorite(o.film.id)
                    }
                }
            },
        )
    }

    if (wishing) WishSheet(model, ui) { wishing = false }
    removing?.let { o ->
        val custom = o.film
        ConfirmSheet(tr(R.string.delete_named_q, o.title), if (custom != null) tr(R.string.delete_filter_about) else tr(R.string.delete_recipe_about), tr(R.string.delete), onClose = { removing = null }) {
            if (custom != null) model.deleteFilm(custom) else ui.library.recipes.find { it.id == o.id }?.let<Recipe, Unit>(model::deleteRecipe)
        }
    }
}

@Composable
private fun FilmDetail(model: EditorViewModel, ui: EditorUi, film: Film, mixing: Boolean, onMixing: (Boolean) -> Unit, onGuide: () -> Unit) {
    val look = ui.edit.look
    val second = model.filmOf(look.lut2)
    val spoils by produceState(false, look.lut) { value = look.lut?.let { model.spoilsSkin(it) } == true }
    Column(Modifier.padding(top = 10.dp)) {
        AnimatedContent(mixing && second != null, transitionSpec = { swap() }) { mix ->
            if (mix) PrecisionRulerSlider(
                "${film.name} + ${second?.name.orEmpty()}", look.mix, { v -> model.look(commit = false) { it.copy(mix = v) } }, model::settle, default = 0.5f, format = ::percent,
            ) else PrecisionRulerSlider(
                tr(R.string.strength), look.strength, { v -> model.look(commit = false) { it.copy(strength = v) } }, model::settle, default = film.defaultStrength, format = ::percent,
            )
        }
        LazyRow(Modifier.padding(top = 2.dp, bottom = 4.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
            if (mixing) {
                item { Pill(tr(R.string.done), true, icon = Icons.Check) { onMixing(false) } }
                if (second != null) item { Pill(tr(R.string.blend_undo), false) { model.mixWith(null); onMixing(false) } }
            } else {
                // O vidro só faz diferença em filme preto e branco, que transforma cor em tom de cinza.
                if (film.mono) items(Glass.entries.drop(1), key = { it.name }) { g ->
                    Pill(g.label, look.glass == g, dot = Color(g.color)) { model.look { it.copy(glass = if (it.glass == g) Glass.NONE else g) } }
                }
                if (ui.skin && spoils) item(key = "skin") { Pill(tr(R.string.param_skin), look.guardsSkin, icon = Icons.Person) { model.guardSkin(!look.guardsSkin) } }
                item { Pill(if (second != null) tr(R.string.blend_named, second.name) else tr(R.string.blend), second != null, icon = Icons.Mix) { onMixing(true) } }
                val fav = film.id in ui.library.favorites
                item { Pill(tr(R.string.favorite), fav, icon = if (fav) Icons.HeartFull else Icons.Heart) { model.toggleFavorite(film.id) } }
                item { Pill(tr(R.string.about), false, icon = Icons.Book, onClick = onGuide) }
                if (film.variants.size > 1) items(film.variants, key = { it.lut }) { v -> Pill(v.title, v.lut == look.lut) { model.chooseFilm(film, v) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WishSheet(model: EditorViewModel, ui: EditorUi, onClose: () -> Unit) = Sheet(onClose, tr(R.string.mood_q)) {
    var text by remember { mutableStateOf(ui.wishText) }
    var moods by remember { mutableStateOf(ui.moods) }
    Column(Modifier.imePadding().padding(horizontal = 16.dp)) {
        Input(text, { text = it }, tr(R.string.mood_example), icon = Icons.Search, onAction = { model.wish(moods, text); onClose() })
        FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            Mood.entries.forEach { m -> Pill(m.label, m in moods) { moods = if (m in moods) moods - m else moods + m } }
        }
        if (ui.scenes.isNotEmpty()) Text(
            tr(R.string.in_photo, ui.scenes.joinToString(", ") { it.label.lowercase() }), Modifier.padding(top = 14.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
        )
        PrimaryButton(tr(R.string.see_suggestions), Modifier.padding(top = 18.dp).fillMaxWidth()) { model.wish(moods, text); onClose() }
    }
}

// endregion

/** Troca de parâmetro: some e reaparece subindo 8 dp. */
private fun swap() = (fadeIn(Tokens.Motion.normal()) + slideInVertically(Tokens.Motion.normal()) { it / 9 }) togetherWith fadeOut(Tokens.Motion.quick())

@Composable
private fun <T> SubTabs(options: List<T>, selected: T, label: (T) -> String, marked: (T) -> Boolean = { false }, onSelect: (T) -> Unit, actions: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)) { options.forEach { o -> TextTab(label(o), o == selected, marked = marked(o)) { onSelect(o) } } }
        actions()
    }

// region Ajustes

private enum class AdjustTab(private val word: Int) {
    LIGHT(R.string.light_and_color), CURVES(R.string.curves), COLORS(R.string.colors);

    val label get() = tr(word)
}

@Composable
fun AdjustPanel(model: EditorViewModel, ui: EditorUi, onStrip: () -> Unit) {
    LaunchedEffect(Unit) { model.hint("tira", tr(R.string.hint_strip)) }
    var tab by rememberSaveable { mutableStateOf(AdjustTab.LIGHT) }
    val look = ui.edit.look
    Column(Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        SubTabs(
            AdjustTab.entries, tab, { it.label },
            { t -> when (t) { AdjustTab.LIGHT -> look.values.keys.any { it.group == ParamGroup.ADJUST }; AdjustTab.CURVES -> look.grade.curves.isNotEmpty(); AdjustTab.COLORS -> look.grade.bands.isNotEmpty() } },
            { tab = it },
        ) {
            val touched = !look.grade.isFlat || look.values.keys.any { it.group == ParamGroup.ADJUST }
            IconTap(Icons.Reset, tr(R.string.reset_adjustments), enabled = touched, tint = Tokens.colors.secondary, size = 18.dp, onClick = model::resetAdjustments)
        }
        when (tab) {
            AdjustTab.LIGHT -> ParamPicker(model, look, ADJUSTMENTS, leading = { item(key = "auto") { Pill(tr(R.string.fix_light), false, icon = Icons.Wand, onClick = model::autoAdjust) } }, onStrip = onStrip)
            AdjustTab.CURVES -> CurvePanel(model, look)
            AdjustTab.COLORS -> ColorPanel(model, look)
        }
    }
}

@Composable
private fun ParamPicker(
    model: EditorViewModel, look: Look, params: List<Param>, leading: LazyListScope.() -> Unit = {}, onStrip: (() -> Unit)? = null, extra: @Composable (Param) -> Unit = {},
) {
    var param by rememberSaveable(params.first()) { mutableStateOf(params.first()) }
    val haptics = rememberHaptics()
    val body = remember(look.lut) { model.catalog.body(look) }
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        leading()
        items(params, key = { it.name }) { p ->
            // Tocar de novo em um defeito ligado sorteia outro desenho dele.
            val redraws = p == param && p in Chance.DRAWN && look[p] > 0
            Pill(p.label, p == param, icon = if (redraws) Icons.Dice else if (look[p] != p.default && p != param) Icons.Check else null) {
                if (redraws) { haptics.detent(); model.redraw(p) } else param = p
            }
        }
    }
    extra(param)
    AnimatedContent(param, Modifier.padding(top = 8.dp), transitionSpec = { swap() }) { p ->
        PrecisionRulerSlider(
            p.label, look[p], { v -> model.look(commit = false) { it.with(p, v) } }, model::settle, min = p.min, default = body[p] ?: p.default,
            toneGradient = when (p) { Param.TEMPERATURE -> Tokens.Swatch.temperature; Param.TINT -> Tokens.Swatch.tint; else -> null },
            onHold = onStrip.takeIf { p == Param.EXPOSURE }, holdLabel = tr(R.string.see_strip),
            format = { if (p.min < 0) signed(it) else "${(it * 100).roundToInt()}" },
        )
    }
}

@Composable
private fun CurvePanel(model: EditorViewModel, look: Look) {
    var channel by rememberSaveable { mutableStateOf(Channel.ALL) }
    val c = Tokens.colors
    val ink = when (channel) { Channel.ALL -> c.text; Channel.RED -> Tokens.Swatch.red; Channel.GREEN -> Tokens.Swatch.green; Channel.BLUE -> Tokens.Swatch.blue }
    val curve = look.grade[channel]
    val current by rememberUpdatedState(curve)
    val haptics = rememberHaptics()
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        items(Channel.entries) { ch -> Pill(ch.label, ch == channel, icon = if (ch in look.grade.curves && ch != channel) Icons.Check else null) { channel = ch } }
        if (curve != Curve()) item { Pill(tr(R.string.straight), false, icon = Icons.Reset) { model.look { it.copy(grade = it.grade.with(channel, Curve())) } } }
    }
    Canvas(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp).fillMaxWidth().height(140.dp).background(c.canvas, Tokens.Radius.frame).border(1.dp, c.hairline, Tokens.Radius.frame)
            .semantics { contentDescription = tr(R.string.curve_about, channel.label.lowercase()) }
            .pointerInput(channel) {
                var last = 0L
                var lastPoint = -1
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val i = (down.position.x / size.width * 4).roundToInt().coerceIn(0, 4)
                    var y = current.y[i]
                    var moved = false
                    drag(down.id) { change ->
                        val step = change.position.y - change.previousPosition.y
                        y = (y - step / size.height).coerceIn(0f, 1f)
                        moved = true
                        change.consume()
                        val snapped = if (abs(y - Curve.FLAT[i]) < 0.012f) Curve.FLAT[i] else y
                        if (snapped == Curve.FLAT[i] && current.y[i] != snapped) haptics.detent()
                        model.look(commit = false) { it.copy(grade = it.grade.with(channel, it.grade[channel].with(i, snapped))) }
                    }
                    if (moved) model.settle()
                    else {
                        // Dois toques no mesmo ponto: volta ao lugar
                        if (down.uptimeMillis - last < 320 && lastPoint == i) model.look { it.copy(grade = it.grade.with(channel, it.grade[channel].with(i, Curve.FLAT[i]))) }
                        last = down.uptimeMillis
                        lastPoint = i
                    }
                }
            },
    ) {
        val line = 1.dp.toPx()
        for (i in 1..3) {
            drawLine(c.hairline, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height), line)
            drawLine(c.hairline, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4), line)
        }
        drawLine(c.strong, Offset(0f, size.height), Offset(size.width, 0f), line)
        val path = Path()
        for (k in 0..80) {
            val x = k / 80f
            val y = size.height * (1 - curve.at(x))
            if (k == 0) path.moveTo(0f, y) else path.lineTo(size.width * x, y)
        }
        drawPath(path, ink, style = Stroke(1.75.dp.toPx()))
        curve.y.forEachIndexed { i, v ->
            val at = Offset((size.width * i / 4).coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), (size.height * (1 - v)).coerceIn(5.dp.toPx(), size.height - 5.dp.toPx()))
            drawCircle(c.canvas, 5.dp.toPx(), at)
            drawCircle(if (abs(v - Curve.FLAT[i]) > 0.004f) c.accent else ink, 4.5.dp.toPx(), at, style = Stroke(1.75.dp.toPx()))
        }
    }
}

private enum class BandPart(private val word: Int) {
    HUE(R.string.hue), SATURATION(R.string.param_saturation), LIGHT(R.string.light);

    val label get() = tr(word)
}

@Composable
private fun ColorPanel(model: EditorViewModel, look: Look) {
    var hue by rememberSaveable { mutableStateOf(Hue.ORANGE) }
    var part by rememberSaveable { mutableStateOf(BandPart.SATURATION) }
    val c = Tokens.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Hue.entries.forEach { h ->
            Box(
                Modifier.weight(1f).height(44.dp).clip(CircleShape).clickable { hue = h }.semantics { contentDescription = h.label; selected = h == hue },
                Alignment.Center,
            ) {
                if (h == hue) Box(Modifier.size(32.dp).border(1.5.dp, c.accent, CircleShape))
                Box(Modifier.size(22.dp).background(Tokens.Swatch.hue(h.center), CircleShape))
                if (h in look.grade.bands) Box(Modifier.align(Alignment.BottomCenter).size(4.dp).background(c.accent, CircleShape))
            }
        }
    }
    SubTabs(BandPart.entries, part, { it.label }, { p -> look.grade[hue].let { b -> when (p) { BandPart.HUE -> b.hue; BandPart.SATURATION -> b.saturation; BandPart.LIGHT -> b.light } } != 0f }, { part = it })
    AnimatedContent(hue to part, transitionSpec = { swap() }) { (h, p) ->
        val band = look.grade[h]
        val next = Hue.entries[(h.ordinal + 1) % Hue.entries.size].center + if (h == Hue.entries.last()) 360f else 0f
        val before = Hue.entries[(h.ordinal + Hue.entries.size - 1) % Hue.entries.size].center - if (h.ordinal == 0) 360f else 0f
        PrecisionRulerSlider(
            h.label, when (p) { BandPart.HUE -> band.hue; BandPart.SATURATION -> band.saturation; BandPart.LIGHT -> band.light },
            { v ->
                model.look(commit = false) {
                    val b = it.grade[h]
                    it.copy(grade = it.grade.with(h, when (p) { BandPart.HUE -> b.copy(hue = v); BandPart.SATURATION -> b.copy(saturation = v); BandPart.LIGHT -> b.copy(light = v) }))
                }
            },
            model::settle, min = -1f,
            toneGradient = when (p) {
                BandPart.HUE -> listOf(Tokens.Swatch.hue((h.center + before) / 2), Tokens.Swatch.hue(h.center), Tokens.Swatch.hue((h.center + next) / 2))
                BandPart.SATURATION -> listOf(Tokens.Swatch.hue(h.center, 0f), Tokens.Swatch.hue(h.center), Tokens.Swatch.hue(h.center, 0.95f))
                BandPart.LIGHT -> Tokens.Swatch.light
            },
            format = ::signed,
        )
    }
}

// endregion

// region Textura

private val ADJUSTMENTS = Param.entries.filter { it.group == ParamGroup.ADJUST }

internal enum class TextureTab(private val word: Int, val params: List<Param>) {
    FILM(R.string.film, listOf(Param.GRAIN, Param.GRAIN_SIZE, Param.HALATION, Param.EXPIRED)),
    LENS(R.string.lens, listOf(Param.BLOOM, Param.VIGNETTE, Param.ABERRATION)),
    FLAWS(R.string.flaws, listOf(Param.LIGHT_LEAK, Param.DUST, Param.PAPER, Param.BURN, Param.VHS));

    val label get() = tr(word)
}

@Composable
fun TexturePanel(model: EditorViewModel, ui: EditorUi) = Column(Modifier.padding(top = 2.dp, bottom = 8.dp)) {
    var tab by rememberSaveable { mutableStateOf(TextureTab.FILM) }
    val look = ui.edit.look
    val haptics = rememberHaptics()
    val body = remember(look.lut) { model.catalog.body(look) }
    SubTabs(TextureTab.entries, tab, { it.label }, { t -> t.params.any { look[it] != (body[it] ?: it.default) } }, { tab = it })
    // Uma régua por aba, para cada uma lembrar do controle que estava aberto.
    key(tab) { ParamPicker(model, look, tab.params) { p ->
        AnimatedVisibility(p == Param.LIGHT_LEAK) {
            LazyRow(Modifier.padding(top = 8.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
                items(LEAKS.indices.toList()) { i ->
                    val on = look.leakStyle == i && look[Param.LIGHT_LEAK] > 0
                    Pill(tr(LEAKS[i]), on) {
                        if (on) { haptics.detent(); model.redraw(Param.LIGHT_LEAK) }
                        else model.look { it.copy(leakStyle = i).with(Param.LIGHT_LEAK, if (it[Param.LIGHT_LEAK] > 0) it[Param.LIGHT_LEAK] else 0.6f) }
                    }
                }
            }
        }
    } }
}

// endregion

// region Quadro

@Composable
fun FramePanel(
    model: EditorViewModel, ui: EditorUi, tab: FrameTab, onTab: (FrameTab) -> Unit, image: Bitmap?, ratio: Float?, onRatio: (Float?) -> Unit,
    cornering: Boolean, onCornering: (Boolean) -> Unit, mark: String?, onMark: (String?) -> Unit,
) = Column(Modifier.padding(top = 2.dp, bottom = 8.dp)) {
    val edit = ui.edit
    SubTabs(FrameTab.entries, tab, { it.label }, { t ->
        when (t) {
            FrameTab.CROP -> edit.geometry != com.littlerogger.haluvox.model.Geometry()
            FrameTab.BORDER -> edit.look.frame != FrameStyle.NONE || edit.look.dateStamp
            FrameTab.TEXT -> edit.marks.any { it.kind.isText }
            FrameTab.STAMPS -> edit.marks.any { !it.kind.isText }
        }
    }, onTab)
    when (tab) {
        FrameTab.CROP -> if (cornering) SheetPanel(model, ui) { onCornering(false) } else CropPanel(model, ui, image, ratio, onRatio) { onCornering(true) }
        FrameTab.BORDER -> BorderPanel(model, edit.look)
        FrameTab.TEXT, FrameTab.STAMPS -> MarksPanel(model, edit, tab == FrameTab.TEXT, mark, onMark)
    }
}

/** Os cantos da foto de papel, quando o app não os achou sozinho ou a pessoa quer acertar. */
@Composable
private fun SheetPanel(model: EditorViewModel, ui: EditorUi, onDone: () -> Unit) {
    val sheet = ui.edit.geometry.sheet
    Text(tr(R.string.sheet_about), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary)
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        item { Pill(tr(R.string.done), true, icon = Icons.Check) { if (sheet == null) model.sheet(LOOSE_SHEET); onDone() } }
        item { Pill(tr(R.string.sheet_find), false, icon = Icons.Sparkles) { model.flatten {} } }
        item { Pill(tr(R.string.sheet_off), false, icon = Icons.Reset) { model.sheet(null); onDone() } }
    }
}

@Composable
private fun CropPanel(model: EditorViewModel, ui: EditorUi, image: Bitmap?, ratio: Float?, onRatio: (Float?) -> Unit, onCorners: () -> Unit) {
    val g = ui.edit.geometry
    val photoRatio = image?.let { it.width / it.height.toFloat() } ?: 1f
    fun choose(value: Float?) {
        onRatio(value)
        val crop = if (value == null) Crop.FULL else Crop.centered(value, photoRatio)
        model.edit { it.copy(geometry = it.geometry.copy(crop = crop)) }
    }
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        item { Pill(tr(R.string.sheet), g.sheet != null, icon = Icons.Photo) { onRatio(null); if (g.sheet == null) model.flatten(onCorners) else onCorners() } }
        item {
            Pill(tr(R.string.rotate), false, icon = Icons.Rotate) {
                onRatio(null)
                // O espelhamento vem depois do giro na foto; por isso, espelhada, ela gira ao contrário.
                model.edit {
                    val turn = if (it.geometry.flip) 3 else 1
                    it.copy(geometry = it.geometry.copy(quarterTurns = (it.geometry.quarterTurns + turn) % 4, crop = Crop.FULL))
                }
            }
        }
        item {
            Pill(tr(R.string.mirror), g.flip, icon = Icons.Flip) {
                model.edit {
                    val c = it.geometry.crop
                    it.copy(geometry = it.geometry.copy(flip = !it.geometry.flip, straighten = -it.geometry.straighten, crop = Crop(1 - c.right, c.top, 1 - c.left, c.bottom)))
                }
            }
        }
        item { Pill(tr(R.string.free), ratio == null) { choose(null) } }
        items(listOf("1:1" to 1f, "4:5" to 4 / 5f, "9:16" to 9 / 16f, "2:3" to 2 / 3f, "3:2" to 3 / 2f, "4:3" to 4 / 3f, "16:9" to 16 / 9f)) { (name, value) ->
            Pill(name, ratio == value) { choose(value) }
        }
    }
    PrecisionRulerSlider(
        tr(R.string.straighten), g.straighten, { v -> model.edit(commit = false) { it.copy(geometry = it.geometry.copy(straighten = v)) } }, model::settle,
        Modifier.padding(top = 8.dp), min = -20f, max = 20f, step = 0.1f,
        format = { v -> (if (v > 0.04f) "+" else if (v < -0.04f) "−" else "") + "%.1f°".format(Words.locale, abs(v)) },
    )
}

@Composable
private fun BorderPanel(model: EditorViewModel, look: Look) {
    val thumb = rememberThumb(model.thumbs, look.copy(frame = FrameStyle.NONE))
    LazyRow(Modifier.height(102.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
        item(key = "date") { FrameTile(tr(R.string.date), look.dateStamp, null, icon = Icons.Timer, code = null) { model.look { it.copy(dateStamp = !it.dateStamp) } } }
        items(FrameStyle.entries, key = { it.name }) { f ->
            val framed by produceState<Bitmap?>(null, thumb) {
                val base = thumb ?: return@produceState
                value = withContext(Dispatchers.Default) { model.framed(base, f) }
            }
            FrameTile(f.label, look.frame == f, framed) { model.look { it.copy(frame = f) } }
        }
    }
}

@Composable
private fun MarksPanel(model: EditorViewModel, edit: EditState, texts: Boolean, selected: String?, onSelect: (String?) -> Unit) {
    var writing by remember { mutableStateOf<Mark?>(null) }
    var turning by rememberSaveable { mutableStateOf(false) }
    val mark = edit.marks.find { it.id == selected && it.kind.isText == texts }
    LaunchedEffect(texts) { if (edit.marks.none { it.id == selected && it.kind.isText == texts }) onSelect(null) }
    if (mark == null) LazyRow(Modifier.height(if (texts) 40.dp else 102.dp), contentPadding = RowEdge, horizontalArrangement = RowGap) {
        items(MarkKind.entries.filter { it.isText == texts }, key = { it.name }) { kind ->
            val fresh = {
                val y = if (texts) 0.85f else 0.5f
                val ink = if (texts && kind != MarkKind.LABEL) model.proof.value?.let { Marks.contrast(it.image, 0.5f, y) } else null
                Mark(UUID.randomUUID().toString(), kind, color = ink ?: Marks.ink(kind), y = y, size = if (texts) 0.045f else 0.08f)
            }
            if (texts) Pill(kind.label, false, icon = Icons.Plus) { writing = fresh() }
            else StampTile(model, kind) { fresh().let { model.mark(it); onSelect(it.id) } }
        }
    }
    if (mark == null) Text(
        if (texts) tr(R.string.text_about) else tr(R.string.stamp_about),
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
    )
    else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val c = Tokens.colors
            Marks.INKS.forEachIndexed { i, ink ->
                Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).clickable { model.mark(mark.copy(color = ink)) }.semantics { contentDescription = tr(R.string.color_number, i + 1); this.selected = ink == mark.color }, Alignment.Center) {
                    Box(Modifier.size(24.dp).background(Color(ink), CircleShape).border(if (ink == mark.color) 2.dp else 1.dp, if (ink == mark.color) c.accent else c.strong, CircleShape))
                }
            }
            if (mark.kind.isText || mark.kind == MarkKind.POSTMARK) IconTap(Icons.Text, tr(R.string.change_text), size = 19.dp) { writing = mark }
            IconTap(Icons.Copy, tr(R.string.duplicate), size = 19.dp) {
                mark.copy(id = UUID.randomUUID().toString(), x = (mark.x + 0.06f).coerceAtMost(0.95f), y = (mark.y + 0.06f).coerceAtMost(0.95f)).let { model.mark(it); onSelect(it.id) }
            }
            IconTap(Icons.Trash, tr(R.string.delete), size = 19.dp, tint = c.danger) { model.unmark(mark.id); onSelect(null) }
        }
        SubTabs(listOf(false, true), turning, { if (it) tr(R.string.turn) else tr(R.string.size) }, onSelect = { turning = it }) { TextTab(tr(R.string.done), false) { onSelect(null) } }
        key(mark.id, turning) {
            if (turning) PrecisionRulerSlider(
                tr(R.string.turn), mark.angle.let { a -> ((a + 180) % 360 + 360) % 360 - 180 }, { v -> model.mark(mark.copy(angle = v), commit = false) }, model::settle, min = -180f, max = 180f, step = 1f,
                snaps = listOf(-90f, 90f), format = { "${it.roundToInt()}°" },
            ) else PrecisionRulerSlider(
                tr(R.string.size), sizeToScale(mark.size), { v -> model.mark(mark.copy(size = scaleToSize(v)), commit = false) }, model::settle, default = sizeToScale(if (texts) 0.045f else 0.08f),
                format = { "${(it * 100).roundToInt()}" },
            )
        }
    }
    writing?.let { m ->
        TextSheet(m, onClose = { writing = null }) { text ->
            if (text.isBlank() && m.kind.isText) model.unmark(m.id) else { model.mark(m.copy(text = text)); onSelect(m.id) }
        }
    }
}

private const val SMALLEST = 0.012f
private const val LARGEST = 0.45f
private fun sizeToScale(size: Float) = (ln(size / SMALLEST) / ln(LARGEST / SMALLEST)).coerceIn(0f, 1f)
private fun scaleToSize(v: Float) = SMALLEST * exp(v * ln(LARGEST / SMALLEST))

@Composable
private fun StampTile(model: EditorViewModel, kind: MarkKind, onClick: () -> Unit) = Box {
    FrameTile(kind.label, false, null, onClick = onClick)
    Canvas(Modifier.size(68.dp)) {
        val size = if (kind == MarkKind.TAPE) 0.17f else if (kind == MarkKind.POSTMARK) 0.21f else if (kind == MarkKind.REC) 0.2f else 0.26f
        drawIntoCanvas { model.marks.draw(it.nativeCanvas, listOf(Mark("amostra", kind, color = Marks.ink(kind), size = size)), this.size.width, this.size.height, model.photoDate) }
    }
}

@Composable
private fun TextSheet(mark: Mark, onClose: () -> Unit, onDone: (String) -> Unit) = Sheet(onClose, mark.kind.label) {
    var text by remember { mutableStateOf(mark.text) }
    Column(Modifier.imePadding().padding(horizontal = 16.dp)) {
        Input(text, { text = it.take(160) }, if (mark.kind == MarkKind.POSTMARK) tr(R.string.postmark_place) else tr(R.string.write_here), singleLine = false, focus = true)
        PrimaryButton(tr(R.string.put_on_photo), Modifier.padding(top = 14.dp).fillMaxWidth(), enabled = text.isNotBlank() || mark.text.isNotEmpty() || !mark.kind.isText) { onDone(text.trimEnd()); onClose() }
    }
}

// endregion

// region Retoque

/** A abertura escrita como nas lentes: f/1.2 é toda aberta, f/16 quase não desfoca. */
private fun stop(open: Float) = "f/" + (16 * (1.2 / 16).pow(open.toDouble())).let { if (it < 10) "%.1f".format(Words.locale, it) else "%.0f".format(Words.locale, it) }

/** Quanta cor o Colorir põe de saída: um pouco menos que tudo, para não parecer pintura. */
private const val PAINTED = 0.85f

/** Foto antiga: cada conserto se liga por si. O colorir, na primeira vez, precisa ser baixado. */
@Composable
private fun RestorePanel(model: EditorViewModel, old: Restored) {
    val box = LocalContext.current.core.paintBox
    val paints by box.state.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    var wanted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(paints.ready) { if (wanted && paints.ready) { wanted = false; model.restore(old.copy(paint = PAINTED)) } }
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        item { Pill(tr(R.string.restore_mend), old.mend) { model.restore(old.copy(mend = !old.mend).orNull()) } }
        item { Pill(tr(R.string.restore_tint), old.color > 0) { model.restore(old.copy(color = if (old.color > 0) 0f else 1f).orNull()) } }
        if (box.supported) item {
            Pill(tr(R.string.restore_paint), old.paint > 0) {
                when {
                    old.paint > 0 -> model.restore(old.copy(paint = 0f).orNull())
                    paints.ready -> model.restore(old.copy(paint = PAINTED))
                    paints.progress == null -> asking = true
                }
            }
        }
    }
    val progress = paints.progress
    if (progress != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(tr(R.string.downloading_percent, (progress * 100).roundToInt()), Modifier.padding(bottom = 10.dp), style = Tokens.Type.code, color = Tokens.colors.text)
            ProgressLine(progress)
        }
        SecondaryButton(tr(R.string.stop), height = 44.dp) { wanted = false; box.stop() }
    } else Text(tr(if (old.paint > 0) R.string.paint_guess else R.string.restore_about), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary)
    // Um controle de cada vez: a cor imaginada fica por cima da recuperada.
    if (old.paint > 0) PrecisionRulerSlider(tr(R.string.paint_amount), old.paint, { model.restore(old.copy(paint = it), commit = false) }, model::settle, min = 0.05f, default = PAINTED, step = 0.01f, format = ::percent)
    else if (old.color > 0) PrecisionRulerSlider(tr(R.string.restore_amount), old.color, { model.restore(old.copy(color = it), commit = false) }, model::settle, min = 0.05f, default = 1f, step = 0.01f, format = ::percent)
    if (asking) ConfirmSheet(
        tr(R.string.paint_q), tr(R.string.paint_about, box.megabytes) + if (box.metered) " " + tr(R.string.paint_metered) else "", tr(R.string.paint_get), danger = false, onClose = { asking = false },
    ) { wanted = true; box.fetch() }
}

@Composable
fun RetouchPanel(model: EditorViewModel, ui: EditorUi, tab: RetouchTab, onTab: (RetouchTab) -> Unit, touching: Boolean, onTouching: (Boolean) -> Unit, brush: Float, onBrush: (Float) -> Unit, lamp: Lamp, onLamp: (Lamp) -> Unit) = Column(Modifier.padding(top = 2.dp, bottom = 8.dp)) {
    val back = ui.edit.look.backdrop
    SubTabs(RetouchTab.entries, tab, { it.label }, { t -> when (t) { RetouchTab.ERASE -> ui.edit.erased.isNotEmpty(); RetouchTab.RESTORE -> ui.edit.restored != null; RetouchTab.LIGHT -> ui.edit.lights.isNotEmpty(); RetouchTab.BACKDROP -> back.mode != BackdropMode.NONE || ui.edit.lens != null } }, onTab)
    if (tab == RetouchTab.ERASE) {
        LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
            item { Pill(tr(R.string.erase_touch), touching) { onTouching(true) } }
            item { Pill(tr(R.string.brush), !touching) { onTouching(false) } }
        }
        Text(
            tr(if (touching) R.string.erase_touch_about else R.string.erase_about),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
        )
        if (!touching) PrecisionRulerSlider(tr(R.string.brush), brush, onBrush, {}, Modifier.padding(top = 4.dp), min = 0.01f, max = 0.1f, default = 0.03f, step = 0.001f, format = { "%.1f%%".format(Words.locale, it * 200) })
        return@Column
    }
    if (tab == RetouchTab.RESTORE) {
        RestorePanel(model, ui.edit.restored ?: Restored())
        return@Column
    }
    if (tab == RetouchTab.LIGHT) {
        LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
            item { Pill(tr(R.string.burn), !lamp.dodge) { onLamp(lamp.copy(dodge = false)) } }
            item { Pill(tr(R.string.dodge), lamp.dodge) { onLamp(lamp.copy(dodge = true)) } }
            if (ui.edit.lights.isNotEmpty()) item { Pill(tr(R.string.remove_all), false, icon = Icons.Reset, onClick = model::clearLight) }
        }
        Text(
            if (lamp.dodge) tr(R.string.dodge_about) else tr(R.string.burn_about),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
        )
        PrecisionRulerSlider(tr(R.string.size), lamp.size, { onLamp(lamp.copy(size = it)) }, {}, min = 0.04f, max = 0.4f, default = 0.12f, step = 0.005f, format = { "${(it * 200).roundToInt()}%" })
        return@Column
    }
    val lens = ui.edit.lens
    LazyRow(contentPadding = RowEdge, horizontalArrangement = RowGap) {
        items(BackdropMode.entries) { m ->
            if (m == BackdropMode.BLUR) Pill(tr(R.string.backdrop_lens), lens != null, Modifier.padding(end = 8.dp)) { model.lens(if (lens == null) Lens() else null) }
            Pill(m.label, back.mode == m && (m != BackdropMode.NONE || lens == null)) { if (m == BackdropMode.NONE || m == BackdropMode.BLUR) model.lens(null); model.backdrop({ it.copy(mode = m, lut = if (m == BackdropMode.FILM) it.lut ?: "kodak_tri_x_400".let { id -> model.catalog.byId(id)?.normal?.lut } else it.lut) }) }
        }
    }
    if (lens != null) {
        Text(tr(R.string.lens_about), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.small, color = Tokens.colors.secondary)
        PrecisionRulerSlider(tr(R.string.lens_open), lens.open, { v -> model.lens(lens.copy(open = v), commit = false) }, model::settle, min = 0.05f, default = 0.6f, step = 0.01f, format = ::stop)
        if (back.mode == BackdropMode.NONE) return@Column
    }
    when {
        ui.person == Person.NONE && back.mode != BackdropMode.NONE -> Text(
            tr(R.string.no_person), Modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
        )
        back.mode == BackdropMode.NONE -> Text(
            tr(R.string.backdrop_about), Modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = Tokens.Type.small, color = Tokens.colors.secondary,
        )
        else -> {
            PrecisionRulerSlider(
                if (back.mode == BackdropMode.BLUR) tr(R.string.blur) else tr(R.string.amount), back.amount, { v -> model.backdrop({ it.copy(amount = v) }, commit = false) }, model::settle,
                Modifier.padding(top = 8.dp), default = 0.6f, format = ::percent,
            )
            if (back.mode == BackdropMode.FILM) StylePicker(
                model.catalog, ui.library, emptyList(), model.thumbs, { it.film?.variants?.any { v -> v.lut == back.lut } == true }, { o -> model.backdrop({ it.copy(lut = o.look.lut) }) },
                groups = remember { listOf(Groups.MONO, Groups.FAVORITES) + model.catalog.brands }, start = Groups.MONO, noneSelected = false, onNone = null,
            )
        }
    }
}

// endregion
