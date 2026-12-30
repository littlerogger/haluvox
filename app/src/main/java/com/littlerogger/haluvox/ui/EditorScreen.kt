package com.littlerogger.haluvox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.EditorUi
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.Person
import com.littlerogger.haluvox.Proof
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Stage
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.ActionRow
import com.littlerogger.haluvox.ui.kit.Dot
import com.littlerogger.haluvox.ui.kit.Hairline
import com.littlerogger.haluvox.ui.kit.IconTap
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.LocalPassage
import com.littlerogger.haluvox.ui.kit.PrimaryButton
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.Rolling
import com.littlerogger.haluvox.ui.kit.Sheet
import com.littlerogger.haluvox.ui.kit.rememberChange
import com.littlerogger.haluvox.ui.kit.rememberHaptics
import com.littlerogger.haluvox.ui.kit.travels
import kotlinx.coroutines.delay

enum class Tab(private val word: Int, val icon: ImageVector) {
    FILMS(R.string.tab_films, Icons.Film), ADJUST(R.string.tab_adjust, Icons.Sliders), TEXTURE(R.string.tab_texture, Icons.Texture),
    FRAME(R.string.tab_frame, Icons.Crop), RETOUCH(R.string.tab_retouch, Icons.Brush);

    val label get() = tr(word)
}

enum class FrameTab(private val word: Int) {
    CROP(R.string.crop), BORDER(R.string.border), TEXT(R.string.text), STAMPS(R.string.stamps);

    val label get() = tr(word)
}

enum class RetouchTab(private val word: Int) {
    ERASE(R.string.erase), RESTORE(R.string.restore), LIGHT(R.string.light), BACKDROP(R.string.backdrop);

    val label get() = tr(word)
}

/** Lâmpada do ampliador: [size] em fração do lado maior; segurar clareia, queimar escurece. */
data class Lamp(val dodge: Boolean = false, val size: Float = 0.12f)

/** Nome do visual atual, para a barra de cima e legendas. */
@Composable
internal fun styleName(model: EditorViewModel, ui: EditorUi): String =
    remember(ui.edit.look, ui.edit.style, ui.library) { model.nameOf(ui.edit) }

@Composable
fun EditorScreen(model: EditorViewModel, ui: EditorUi, onExport: () -> Unit, onBack: () -> Unit) {
    val live by model.proof.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf<Proof?>(null) }
    LaunchedEffect(live) { if (live != null) last = live }
    val proof = live ?: last
    val original by model.original.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.FILMS) }
    var frameTab by rememberSaveable { mutableStateOf(FrameTab.CROP) }
    var retouchTab by rememberSaveable { mutableStateOf(RetouchTab.ERASE) }
    var ratio by rememberSaveable { mutableStateOf<Float?>(null) }
    var cornering by rememberSaveable { mutableStateOf(false) }
    var brush by rememberSaveable { mutableFloatStateOf(0.03f) }
    var touching by rememberSaveable { mutableStateOf(true) }
    var lamp by remember { mutableStateOf(Lamp()) }
    var group by rememberSaveable { mutableStateOf(Groups.FOR_YOU) }
    var strip by remember { mutableStateOf(false) }
    var mark by rememberSaveable { mutableStateOf<String?>(null) }
    var full by rememberSaveable { mutableStateOf(false) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }

    val stage = when {
        tab == Tab.FRAME && frameTab == FrameTab.CROP -> if (cornering) Stage.SHEET else Stage.CROP
        tab == Tab.RETOUCH && (retouchTab == RetouchTab.ERASE || retouchTab == RetouchTab.LIGHT || retouchTab == RetouchTab.BACKDROP && ui.edit.lens != null) -> Stage.RETOUCH
        else -> Stage.DEVELOP
    }
    val marking = tab == Tab.FRAME && (frameTab == FrameTab.TEXT || frameTab == FrameTab.STAMPS)
    LaunchedEffect(stage) { model.show(stage) }
    LaunchedEffect(marking) { if (!marking) mark = null }
    LaunchedEffect(tab) { strip = false }
    LaunchedEffect(tab, frameTab) { if (tab != Tab.FRAME || frameTab != FrameTab.CROP) cornering = false }
    BackHandler { if (cornering) cornering = false else if (tab != Tab.FILMS) tab = Tab.FILMS else onBack() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        EditorBar(model, ui, onBack, onExport) { menu = true }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            Photo(model, ui, proof, original, marking, ratio, brush.takeIf { !touching }, lamp.takeIf { retouchTab == RetouchTab.LIGHT }, retouchTab == RetouchTab.BACKDROP, mark, { mark = it }) { full = true }
            if (strip) TestStrip(model, ui.edit.look) { strip = false }
            val waiting = when {
                ui.restoring -> tr(R.string.restoring)
                ui.healing -> tr(R.string.rebuilding)
                ui.measuring -> tr(R.string.measuring)
                ui.person == Person.LOOKING -> tr(R.string.looking_person)
                proof == null && LocalPassage.current?.leaving != true -> tr(R.string.developing)
                else -> null
            }
            if (waiting != null) Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(waiting.uppercase(), Modifier.padding(bottom = 6.dp).clip(Tokens.Radius.frame).background(Tokens.colors.glass).padding(horizontal = 8.dp, vertical = 3.dp), style = Tokens.Type.micro, color = Tokens.colors.text)
                ProgressLine(null)
            }
        }
        Hairline()
        Column(Modifier.fillMaxWidth().background(Tokens.colors.surface)) {
            AnimatedContent(tab, transitionSpec = { aside(targetState.ordinal - initialState.ordinal) }, label = "painel") { shown -> Column { when (shown) {
                Tab.FILMS -> FilmsPanel(model, ui, group, { group = it }, onBrowse = { browsing = true }, onCompare = { model.startComparing(); comparing = true }, onGuide = { page = it }, onSaveRecipe = { naming = true })
                Tab.ADJUST -> AdjustPanel(model, ui) { model.startComparing(); strip = true }
                Tab.TEXTURE -> TexturePanel(model, ui)
                Tab.FRAME -> FramePanel(model, ui, frameTab, { frameTab = it }, original, ratio, { ratio = it }, cornering, { cornering = it }, mark) { mark = it }
                Tab.RETOUCH -> RetouchPanel(model, ui, retouchTab, { retouchTab = it }, touching, { touching = it }, brush, { brush = it }, lamp) { lamp = it }
            } } }
            Hairline()
            Dock(tab, { ui.edit.touches(it, model.catalog) }) { tab = it }
        }
    }

    if (browsing) FilmBrowser(model.catalog, ui.library, model.thumbs, tr(R.string.all_films), Icons.Close, { it == model.filmOf(ui.edit.look.lut) }, { browsing = false }) { model.chooseFilm(it); browsing = false }
    if (comparing) CompareScreen(model, ui, group) { comparing = false }
    page?.let { id ->
        val film = remember(id, ui.library) { model.catalog.byId(id) ?: ui.library.customFilms.find { it.id == id } }
        if (film == null) page = null
        else FilmPageScreen(film, ui.library, model.compare, { page = null }, use = { model.chooseFilm(film); page = null })
        LaunchedEffect(id) { model.startComparing() }
    }
    if (full) proof?.takeIf { it.stage == Stage.DEVELOP }?.let { FullPhoto(model, ui, group, it, original) { full = false } }
    if (menu) EditSheet(model, ui, { menu = false }, { naming = true }) { page = it }
    if (naming) RecipeSheet({ naming = false }, model::saveRecipe)
}

@Composable
private fun EditorBar(model: EditorViewModel, ui: EditorUi, onBack: () -> Unit, onExport: () -> Unit, onTitle: () -> Unit) {
    val c = Tokens.colors
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(Icons.Back, tr(R.string.back_home), onClick = onBack)
        Column(
            Modifier.weight(1f).clip(Tokens.Radius.frame).clickable(onClickLabel = tr(R.string.edit_options), onClick = onTitle).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Rolling(styleName(model, ui).uppercase(), alignment = Alignment.Center) {
                Text(
                    it, style = Tokens.Type.micro, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(8.sp, Tokens.Type.micro.fontSize, 0.5.sp),
                )
            }
            Text(
                if (ui.edit.isBlank) "ORIGINAL" else if (ui.saved) tr(R.string.status_saved) else tr(R.string.status_editing), Modifier.padding(top = 1.dp),
                style = Tokens.Type.code.copy(fontSize = Tokens.Type.code.fontSize * 0.86f), color = c.secondary, maxLines = 1,
            )
        }
        IconTap(Icons.Undo, tr(R.string.undo), enabled = ui.canUndo, onClick = model::undo)
        IconTap(Icons.Redo, tr(R.string.redo), enabled = ui.canRedo, onClick = model::redo)
        PrimaryButton(tr(R.string.export), Modifier.padding(start = 4.dp), height = 38.dp, side = 12.dp, onClick = onExport)
    }
}

@Composable
private fun Photo(
    model: EditorViewModel, ui: EditorUi, proof: Proof?, original: android.graphics.Bitmap?, marking: Boolean, ratio: Float?, brush: Float?, lamp: Lamp?, focusing: Boolean,
    mark: String?, onMark: (String?) -> Unit, onFull: () -> Unit,
) {
    val space = Modifier.fillMaxSize()
    // Enquanto a primeira revelação não fica pronta, aparece a miniatura do negativo, que já tem o filme, ou a foto original.
    val projects = LocalContext.current.core.projects
    val small = remember(ui.project) { projects.list.value.find { it.id == ui.project }?.let(projects::cached) }
    // Ao fechar, a revelação some antes da tela: a última fica à vista até a foto pousar.
    val last = remember(ui.project) { arrayOfNulls<android.graphics.Bitmap>(1) }
    proof?.let { last[0] = it.image }
    val image = last[0] ?: small ?: original ?: return
    when {
        proof?.stage == Stage.CROP -> FittedStage(image, space, 24.dp) {
            CropOverlay(
                ui.edit.geometry.crop, ratio?.let { it * image.height / image.width }, Modifier.fillMaxSize(),
                onChange = { c -> model.edit(commit = false) { it.copy(geometry = it.geometry.copy(crop = c)) } }, onDone = model::settle,
            )
        }
        proof?.stage == Stage.SHEET -> FittedStage(image, space, 24.dp) {
            SheetOverlay(image, ui.edit.geometry.sheet ?: LOOSE_SHEET, Modifier.fillMaxSize(), { model.sheet(it, commit = false) }, model::settle)
        }
        proof?.stage == Stage.RETOUCH && lamp != null -> LightStage(image, lamp, space, 16.dp, model::shine, model::settle)
        proof?.stage == Stage.RETOUCH && focusing -> FocusStage(image, original, space, 16.dp, model::focus)
        proof?.stage == Stage.RETOUCH -> EraseStage(image, brush, !ui.healing, ui.picked, space, 16.dp) { points, radius -> if (brush == null) model.eraseObject(points) else model.erase(points, radius) }
        marking && proof != null -> FittedStage(image, space, 16.dp) {
            MarksEditor(model.marks, ui.edit.marks, mark, model.photoDate, onMark, { model.mark(it, commit = false) }, model::settle)
        }
        else -> ZoomableImage(
            image, space, original.takeIf { proof != null }, padding = 16.dp, change = proof?.let { rememberChange(it, Proof::image, model::fades) }, photo = Modifier.travels(),
            overlay = { if (proof != null) MarksLayer(model.marks, ui.edit.marks, model.photoDate) }, onTap = { if (proof != null && !(focusing && ui.edit.lens != null)) onFull() }, // enquanto mede, o toque ainda não foca
        )
    }
}

/** Painéis lado a lado: o novo entra pelo lado da aba tocada, e a altura acompanha. */
private fun AnimatedContentTransitionScope<Tab>.aside(way: Int): ContentTransform {
    val step = if (way > 0) 1 else -1
    return (slideInHorizontally(Tokens.Motion.long()) { step * it / 4 } + fadeIn(tween(200, 60)) togetherWith slideOutHorizontally(Tokens.Motion.long()) { -step * it / 4 } + fadeOut(tween(120)))
        .using(SizeTransform { _, _ -> Tokens.Motion.long() })
}

@Composable
private fun Dock(tab: Tab, touched: (Tab) -> Boolean, onSelect: (Tab) -> Unit) {
    val c = Tokens.colors
    // A luz desliza até a aba escolhida: a ponta da frente chega antes, e ela estica no caminho.
    val head by animateFloatAsState(tab.ordinal.toFloat(), tween(220, easing = Tokens.Motion.easing))
    val tail by animateFloatAsState(tab.ordinal.toFloat(), tween(400, easing = Tokens.Motion.easing))
    Box(Modifier.fillMaxWidth().height(58.dp)) {
        Row(Modifier.fillMaxSize()) {
            Tab.entries.forEach { t ->
                val on = t == tab
                val color by animateColorAsState(if (on) c.text else c.secondary, Tokens.Motion.normal())
                val lift by animateFloatAsState(if (on) 1f else 0f, Tokens.Motion.long())
                Column(
                    Modifier.weight(1f).fillMaxSize().clickable(role = Role.Tab) { onSelect(t) }.semantics { selected = on },
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, null, Modifier.size(20.dp).graphicsLayer { (1f + 0.12f * lift).let { scaleX = it; scaleY = it }; translationY = -1.dp.toPx() * lift }, tint = color)
                    Text(t.label.uppercase(), Modifier.padding(top = 3.dp), style = Tokens.Type.micro.copy(fontSize = Tokens.Type.micro.fontSize * 0.9f), color = color, maxLines = 1, softWrap = false)
                    Dot(false, Modifier.padding(top = 3.dp), marked = touched(t) && !on)
                }
            }
        }
        // Fica sobre a linha dos pontos: os mesmos 20 + 3 + letra + 3 dp de cima.
        val label = with(LocalDensity.current) { Tokens.Type.micro.lineHeight.toDp() }
        Canvas(Modifier.fillMaxWidth().padding(top = (58.dp - 30.dp - label) / 2 + 26.dp + label).height(4.dp)) {
            val cell = size.width / Tab.entries.size
            val a = (minOf(head, tail) + 0.5f) * cell - size.height / 2
            val b = (maxOf(head, tail) + 0.5f) * cell + size.height / 2
            drawRoundRect(c.accent, Offset(a, 0f), Size(b - a, size.height), CornerRadius(size.height / 2))
        }
    }
}

/** A categoria já mudou algo nesta foto? */
private fun EditState.touches(t: Tab, catalog: FilmCatalog): Boolean = when (t) {
    Tab.FILMS -> look.lut != null
    Tab.ADJUST -> !look.grade.isFlat || look.values.keys.any { it.group == com.littlerogger.haluvox.model.ParamGroup.ADJUST }
    // O corpo que vem com o filme não conta como mudança.
    Tab.TEXTURE -> catalog.body(look).let { body -> look.values.any { (p, v) -> p.group == com.littlerogger.haluvox.model.ParamGroup.EFFECT && v != body[p] } }
    Tab.FRAME -> geometry != com.littlerogger.haluvox.model.Geometry() || look.frame != com.littlerogger.haluvox.model.FrameStyle.NONE || look.dateStamp || marks.isNotEmpty()
    Tab.RETOUCH -> erased.isNotEmpty() || restored != null || lens != null || lights.isNotEmpty() || look.backdrop.mode != BackdropMode.NONE
}

/** Foto em tela cheia: deslizar passa pelos filmes da aba [group] que está aberta. */
@Composable
private fun FullPhoto(model: EditorViewModel, ui: EditorUi, group: String, proof: Proof, original: android.graphics.Bitmap?, onClose: () -> Unit) = FullScreen(onClose) {
    var turned by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val haptics = rememberHaptics()
    val from = if (optionsOf(group, model.catalog, ui.library, ui.suggestions).isEmpty()) Groups.FOR_YOU else group
    val options = remember(from, ui.library, ui.suggestions) { optionsOf(from, model.catalog, ui.library, ui.suggestions) }
    val shown by animateFloatAsState(if (turned != null) 1f else 0f, Tokens.Motion.normal())
    LaunchedEffect(turned) { if (turned != null) { delay(1600); turned = null } }
    ZoomableImage(
        proof.image, Modifier.fillMaxSize(), original, doubleTap = true,
        change = rememberChange(proof, Proof::image, model::fades),
        overlay = { MarksLayer(model.marks, ui.edit.marks, model.photoDate) },
        onSwipe = { step ->
            val at = options.indexOfFirst { isActive(it, model.ui.value.edit) }
            val next = if (at < 0) (if (step > 0) 0 else options.lastIndex) else (at + step + options.size) % options.size
            options.getOrNull(next)?.let { o ->
                if (o.film != null) model.chooseFilm(o.film) else model.chooseStyle(o.look)
                haptics.detent()
                turned = (turned?.first ?: 0) + 1 to "${o.title} · ${next + 1}/${options.size}"
            }
        },
        onTap = onClose,
    )
    val kept = remember { mutableStateOf("") }
    turned?.let { kept.value = it.second }
    Engraved(kept.value.uppercase(), Modifier.align(Alignment.TopCenter).padding(top = 28.dp).alpha(shown))
    FadingHint(tr(R.string.swipe_hint, Groups.label(from)), Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 40.dp))
    AnimatedVisibility(options.isEmpty() && ui.analyzing, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) { ProgressLine(null, Modifier.navigationBarsPadding()) }
}

@Composable
private fun EditSheet(model: EditorViewModel, ui: EditorUi, onClose: () -> Unit, onSave: () -> Unit, onGuide: (String) -> Unit) = Sheet(onClose, styleName(model, ui)) {
    val film = model.filmOf(ui.edit.look.lut)
    ActionRow(Icons.Book, tr(R.string.about_film), film?.fullName ?: tr(R.string.pick_film_first), enabled = film != null) { onClose(); film?.let { onGuide(it.id) } }
    ActionRow(Icons.Save, tr(R.string.save_as_recipe), tr(R.string.save_as_recipe_about)) { onClose(); onSave() }
    ActionRow(Icons.Reset, tr(R.string.revert), tr(R.string.revert_about), enabled = !ui.edit.isBlank) { onClose(); model.reset() }
}

@Composable
private fun RecipeSheet(onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    Sheet(onClose, tr(R.string.save_recipe)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            com.littlerogger.haluvox.ui.kit.Input(name, { name = it.take(30) }, tr(R.string.recipe_name), focus = true, onAction = { onSave(name); onClose() })
            PrimaryButton(tr(R.string.save), Modifier.padding(top = 14.dp).fillMaxWidth()) { onSave(name); onClose() }
        }
    }
}
