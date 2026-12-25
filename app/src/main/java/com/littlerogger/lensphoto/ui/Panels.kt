package com.littlerogger.lensphoto.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlerogger.lensphoto.EditorUi
import com.littlerogger.lensphoto.EditorViewModel
import com.littlerogger.lensphoto.data.Recipe
import com.littlerogger.lensphoto.model.Cameras
import com.littlerogger.lensphoto.model.Crop
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FrameStyle
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Mood
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.model.ParamGroup
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

private val Edge = PaddingValues(horizontal = 12.dp)
private val Gap = Arrangement.spacedBy(8.dp)

// region Peças comuns

@Composable
private fun rememberThumb(model: EditorViewModel, ui: EditorUi, look: Look): Bitmap? =
    produceState<Bitmap?>(null, look, ui.thumbVersion) { value = model.thumb(look) }.value

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LookCard(
    model: EditorViewModel, ui: EditorUi, look: Look, title: String, selected: Boolean,
    modifier: Modifier = Modifier, subtitle: String? = null, favorite: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val thumb = rememberThumb(model, ui, look)
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.width(84.dp).clip(shape).combinedClickable(onLongClick = onLongClick, onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().height(84.dp).clip(shape).background(PanelHigh)
                .border(if (selected) 2.5.dp else 0.dp, if (selected) Amber else PanelHigh, shape),
        ) {
            thumb?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize().padding(if (selected) 2.5.dp else 0.dp).clip(shape), contentScale = ContentScale.Crop) }
            if (favorite) Icon(Icons.Filled.Favorite, "Favorito", Modifier.align(Alignment.TopEnd).padding(5.dp).size(14.dp), tint = Cream)
        }
        Text(
            title, Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, minLines = if (subtitle == null) 2 else 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = if (selected) Amber else Cream,
        )
        if (subtitle != null) Text(
            subtitle, Modifier.fillMaxWidth(), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, minLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = Muted,
        )
    }
}

@Composable
private fun ActionCard(icon: ImageVector, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(84.dp).clip(shape).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(shape).background(PanelHigh), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Amber) }
        Text(label, Modifier.padding(top = 4.dp), fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) =
    FilterChip(
        selected, onClick, label = { Text(label, fontSize = 13.sp) }, shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Amber, selectedLabelColor = Ink),
    )

/** Controle deslizante com valor de -100 a 100; toque no número para voltar ao padrão. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ValueSlider(label: String, value: Float, min: Float, default: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(104.dp), fontSize = 13.sp, lineHeight = 15.sp, maxLines = 2)
        Slider(
            value, onChange, Modifier.weight(1f), valueRange = min..1f, onValueChangeFinished = onDone,
            track = { SliderTrack(it.value, min) },
        )
        val shown = (value * 100).roundToInt()
        Text(
            if (min < 0 && shown > 0) "+$shown" else "$shown",
            Modifier.width(48.dp).clip(RoundedCornerShape(8.dp)).clickable { onChange(default); onDone() }.padding(vertical = 8.dp),
            style = EdgePrint, color = if (abs(value - default) > 0.005f) Amber else Muted, textAlign = TextAlign.End,
        )
    }
}

/** Trilho preenchido a partir do zero, para dar para ver de relance se o ajuste é positivo ou negativo. */
@Composable
private fun SliderTrack(value: Float, min: Float) = Canvas(Modifier.fillMaxWidth().height(4.dp)) {
    fun x(v: Float) = (v - min) / (1f - min) * size.width
    val radius = CornerRadius(size.height / 2)
    drawRoundRect(PanelHigh, cornerRadius = radius)
    val from = minOf(x(0f), x(value))
    drawRoundRect(Amber, Offset(from, 0f), Size(maxOf(x(0f), x(value)) - from, size.height), radius)
    if (min < 0) drawCircle(Muted, size.height * 0.75f, Offset(x(0f), center.y))
}

@Composable
private fun ParamSlider(model: EditorViewModel, look: Look, p: Param) = ValueSlider(
    p.label, look[p], p.min, p.default,
    onChange = { v -> model.look(commit = false) { it.with(p, if (p.min < 0 && abs(v) < 0.02f) 0f else v) } },
    onDone = { model.look { it } },
)

// endregion

// region Para você

@Composable
fun ForYouPanel(model: EditorViewModel, ui: EditorUi) {
    val look = ui.edit.look
    var text by remember(ui.photo) { mutableStateOf(ui.wishText) }
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    LaunchedEffect(ui.suggestions) { list.requestScrollToItem(0) }
    val copy = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(model::copyStyle) }

    Column(Modifier.padding(top = 10.dp)) {
        val found = when {
            ui.analyzing -> "Analisando a foto…"
            ui.scenes.isEmpty() -> "Sugestões pela luz e pelas cores da foto"
            else -> "Detectado: " + ui.scenes.take(3).joinToString(" · ") { it.label.lowercase() }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(found, Modifier.weight(1f), color = Amber, style = EdgePrint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Button(onClick = model::chooseForMe, enabled = ui.suggestions.isNotEmpty() && !ui.analyzing, contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.height(36.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp))
                Text("Escolher por mim", Modifier.padding(start = 6.dp), fontSize = 13.sp)
            }
        }
        OutlinedTextField(
            text, { text = it; if (it.isEmpty()) model.wish(text = "") },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Que estilo? Ex.: praia anos 70", fontSize = 14.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true, shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
            trailingIcon = if (text.isEmpty()) null else ({ IconButton(onClick = { text = ""; model.wish(text = "") }) { Icon(Icons.Outlined.Close, "Limpar") } }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.wish(text = text); keyboard?.hide() }),
        )
        LazyRow(contentPadding = Edge, horizontalArrangement = Gap) {
            items(Mood.entries) { m ->
                Chip(m.label, m in ui.moods) { model.wish(moods = if (m in ui.moods) ui.moods - m else ui.moods + m) }
            }
        }
        LazyRow(Modifier.padding(vertical = 8.dp), list, contentPadding = Edge, horizontalArrangement = Gap) {
            items(ui.suggestions, key = { it.id }) { s ->
                val selected = if (s.id.startsWith("camera_")) ui.edit.style == s.look else look.lut != null && look.lut == s.look.lut && ui.edit.style.lut != look.lut
                LookCard(model, ui, s.look, s.title, selected, subtitle = s.reason) { model.chooseSuggestion(s) }
            }
            item { ActionCard(Icons.Outlined.Casino, "Surpreenda-me", model::surprise) }
            item {
                ActionCard(Icons.Outlined.Palette, "Copiar estilo de outra foto") {
                    copy.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
    }
}

// endregion

// region Filmes

private const val FAVORITES = "Favoritos"
private const val MONO = "P&B"

@Composable
fun FilmsPanel(model: EditorViewModel, ui: EditorUi, onAll: () -> Unit) {
    val look = ui.edit.look
    val current = remember(look.lut, ui.library.customFilms) { model.filmOf(look.lut) }
    var brand by rememberSaveable { mutableStateOf(current?.brand ?: "Kodak") }
    val films = remember(brand, ui.library) {
        when (brand) {
            FAVORITES -> (model.catalog.films + ui.library.customFilms).filter { it.id in ui.library.favorites }
            Film.CUSTOM -> ui.library.customFilms
            MONO -> model.catalog.films.filter { it.mono }
            else -> model.catalog.films.filter { it.brand == brand }
        }
    }
    // Filme escolhido em outra tela (grade ou importação): mostra a marca dele.
    LaunchedEffect(current?.id) { if (current != null && current !in films) brand = current.brand }
    val picker = rememberLutPicker(model)
    var deleting by remember { mutableStateOf<Film?>(null) }

    Column(Modifier.padding(top = 6.dp)) {
        if (current != null) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(current.fullName, Modifier.weight(1f), style = EdgePrint, color = Amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val loved = current.id in ui.library.favorites
                IconButton(onClick = { model.toggleFavorite(current.id) }) {
                    Icon(if (loved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, if (loved) "Tirar dos favoritos" else "Favoritar", tint = if (loved) Red else Muted)
                }
            }
            ValueSlider("Intensidade", look.strength, 0f, 1f, { v -> model.look(commit = false) { it.copy(strength = v) } }, { model.look { it } })
            if (current.variants.size > 1) LazyRow(contentPadding = Edge, horizontalArrangement = Gap) {
                items(current.variants) { v -> Chip(v.label, v.lut == look.lut) { model.chooseFilm(current, v) } }
            }
        }
        LazyRow(contentPadding = Edge, horizontalArrangement = Gap) {
            item { Chip(FAVORITES, brand == FAVORITES) { brand = FAVORITES } }
            items(model.catalog.brands.take(2)) { b -> Chip(b, brand == b) { brand = b } }
            item { Chip(MONO, brand == MONO) { brand = MONO } }
            items(model.catalog.brands.drop(2)) { b -> Chip(b, brand == b) { brand = b } }
            item { Chip(Film.CUSTOM, brand == Film.CUSTOM) { brand = Film.CUSTOM } }
        }
        LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = Edge, horizontalArrangement = Gap) {
            item { ActionCard(Icons.Outlined.GridView, "Ver todos", onAll) }
            item { LookCard(model, ui, Look(), "Sem filme", look.lut == null) { model.chooseFilm(null) } }
            if (brand == Film.CUSTOM) item { ActionCard(Icons.Outlined.Add, "Importar .cube ou HaldCLUT", picker) }
            filmCards(model, ui, films, look, onLongClick = { if (it.brand == Film.CUSTOM) deleting = it else model.toggleFavorite(it.id) })
        }
        if (brand == FAVORITES && films.isEmpty()) Hint("Segure um filme para favoritar.")
    }
    deleting?.let { film ->
        ConfirmDelete(film.name, { deleting = null }) { model.deleteFilm(film) }
    }
}

private fun LazyListScope.filmCards(model: EditorViewModel, ui: EditorUi, films: List<Film>, look: Look, onLongClick: (Film) -> Unit) =
    items(films, key = { it.id }) { f ->
        LookCard(
            model, ui, Look(lut = f.normal.lut, strength = f.defaultStrength), f.name, f.variants.any { it.lut == look.lut },
            favorite = f.id in ui.library.favorites, onLongClick = { onLongClick(f) },
        ) { model.chooseFilm(f) }
    }

@Composable
private fun rememberLutPicker(model: EditorViewModel): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.importLut(it, displayName(context, it)) }
    }
    // Arquivos .cube não têm um tipo MIME padrão, por isso aceita qualquer um e o conteúdo é validado depois.
    return { launcher.launch(arrayOf("*/*")) }
}

private fun displayName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    return (name ?: "Filtro importado").substringBeforeLast('.').replace('_', ' ').trim().take(40).ifEmpty { "Filtro importado" }
}

private fun searchable(s: String) =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+|[^a-z0-9]"), "")

@Composable
fun AllFilmsScreen(model: EditorViewModel, ui: EditorUi, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val films = remember(query, ui.library.customFilms) {
        val q = searchable(query)
        (ui.library.customFilms + model.catalog.films).filter { q in searchable(it.brand + it.fullName) || q in searchable(it.name) }
            .groupBy { it.brand }.toList().sortedBy { (b, _) -> model.catalog.brands.indexOf(b) }
    }
    Column(Modifier.fillMaxSize().background(Ink).clickable(enabled = false) {}.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") }
            OutlinedTextField(
                query, { query = it }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp),
                placeholder = { Text("Buscar filme: portra, velvia, tri-x…", color = Muted, fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
            )
        }
        if (films.isEmpty()) Hint("Nenhum filme com esse nome.")
        LazyVerticalGrid(
            GridCells.Adaptive(84.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Gap, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            films.forEach { (brand, group) ->
                item(key = brand, span = { GridItemSpan(maxLineSpan) }) {
                    Text("$brand  ${group.size}", Modifier.padding(top = 8.dp), style = EdgePrint, color = Amber)
                }
                items(group, key = { it.id }) { f ->
                    LookCard(
                        model, ui, Look(lut = f.normal.lut, strength = f.defaultStrength), f.name, f.variants.any { it.lut == ui.edit.look.lut },
                        Modifier.fillMaxWidth(), favorite = f.id in ui.library.favorites, onLongClick = { model.toggleFavorite(f.id) },
                    ) { model.chooseFilm(f); onClose() }
                }
            }
        }
    }
}

// endregion

// region Câmeras

@Composable
fun CamerasPanel(model: EditorViewModel, ui: EditorUi) {
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Recipe?>(null) }
    var mine by rememberSaveable { mutableStateOf(false) }
    val style = ui.edit.style
    val active = Cameras.all.find { style != Look() && it.look(model.catalog) == style }
    Column(Modifier.padding(top = 10.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Gap) {
            Chip("Câmeras", !mine) { mine = false }
            Chip("Minhas receitas", mine) { mine = true }
        }
        Hint(
            when {
                mine && ui.library.recipes.isEmpty() -> "Salve a combinação atual para usar em outras fotos."
                mine -> "Segure uma receita para apagar."
                active != null -> active.description
                else -> "Filme, lente, grão e moldura de uma vez só"
            },
        )
        LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = Edge, horizontalArrangement = Gap) {
            if (mine) {
                item { ActionCard(Icons.Outlined.Add, "Salvar edição atual") { naming = true } }
                items(ui.library.recipes, key = { it.id }) { r ->
                    LookCard(model, ui, r.look, r.name, style == r.look, onLongClick = { deleting = r }) { model.chooseStyle(r.look) }
                }
            } else {
                item { LookCard(model, ui, Look(), "Nenhuma", style == Look()) { model.chooseStyle(Look()) } }
                items(Cameras.all, key = { it.id }) { c ->
                    LookCard(model, ui, c.look(model.catalog), c.name, c == active) { model.chooseCamera(c) }
                }
            }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Nova receita") },
            text = { OutlinedTextField(name, { name = it.take(30) }, singleLine = true, label = { Text("Nome") }) },
            confirmButton = { TextButton(onClick = { model.saveRecipe(name); naming = false }) { Text("Salvar") } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancelar") } },
        )
    }
    deleting?.let { r -> ConfirmDelete(r.name, { deleting = null }) { model.deleteRecipe(r) } }
}

@Composable
private fun ConfirmDelete(name: String, onClose: () -> Unit, onDelete: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("Apagar \"$name\"?") },
    confirmButton = { TextButton(onClick = { onDelete(); onClose() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Apagar") } },
    dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } },
)

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Muted, fontSize = 13.sp)

// endregion

// region Ajustes, efeitos, moldura

@Composable
fun AdjustPanel(model: EditorViewModel, ui: EditorUi) {
    var selected by rememberSaveable { mutableStateOf(Param.EXPOSURE) }
    val look = ui.edit.look
    Column(Modifier.padding(top = 10.dp)) {
        ParamSlider(model, look, selected)
        ParamChips(look, ParamGroup.ADJUST, selected, { selected = it }) {
            item { ActionChip(Icons.Outlined.AutoFixHigh, "Automático", model::autoAdjust) }
        }
        TextButton(onClick = model::reset, Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Outlined.RestartAlt, null, Modifier.size(18.dp))
            Text("Voltar à foto original", Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun ActionChip(icon: ImageVector, label: String, onClick: () -> Unit) =
    FilterChip(false, onClick, label = { Text(label, fontSize = 13.sp) }, leadingIcon = { Icon(icon, null, Modifier.size(16.dp), tint = Amber) }, shape = CircleShape)

/** Chips dos controles; um ponto marca os que foram alterados. */
@Composable
private fun ParamChips(look: Look, group: ParamGroup, selected: Param, onSelect: (Param) -> Unit, before: LazyListScope.() -> Unit = {}) =
    LazyRow(Modifier.padding(vertical = 6.dp), contentPadding = Edge, horizontalArrangement = Gap) {
        before()
        items(Param.entries.filter { it.group == group }) { p ->
            Chip(if (look[p] != p.default) "${p.label} •" else p.label, p == selected) { onSelect(p) }
        }
    }

@Composable
fun EffectsPanel(model: EditorViewModel, ui: EditorUi) {
    var selected by rememberSaveable { mutableStateOf(Param.GRAIN) }
    val look = ui.edit.look
    Column(Modifier.padding(top = 10.dp, bottom = 8.dp)) {
        ParamSlider(model, look, selected)
        ParamChips(look, ParamGroup.EFFECT, selected, { selected = it })
        if (selected == Param.LIGHT_LEAK) LazyRow(contentPadding = Edge, horizontalArrangement = Gap) {
            items(listOf("Lateral", "Canto", "Base", "Faixa", "Duplo").withIndex().toList()) { (i, name) ->
                Chip(name, look.leakStyle == i) { model.look { it.copy(leakStyle = i).let { l -> if (l[Param.LIGHT_LEAK] == 0f) l.with(Param.LIGHT_LEAK, 0.6f) else l } } }
            }
        }
        Hint(
            when (selected) {
                Param.GRAIN, Param.GRAIN_SIZE -> "Textura dos cristais de prata, mais visível nos tons médios."
                Param.HALATION -> "Halo avermelhado em volta das luzes, típico de filme de cinema."
                Param.BLOOM -> "Espalha os realces como um filtro de névoa."
                Param.VIGNETTE -> "Escurece os cantos, como em lentes antigas."
                Param.LIGHT_LEAK -> "Luz entrando pela tampa da câmera."
                Param.ABERRATION -> "Franjas coloridas nas bordas, de lente barata."
                else -> "Ciscos, fiapos e riscos do negativo."
            },
        )
    }
}

@Composable
fun FramesPanel(model: EditorViewModel, ui: EditorUi) {
    val look = ui.edit.look
    Column(Modifier.padding(vertical = 10.dp)) {
        LazyRow(contentPadding = Edge, horizontalArrangement = Gap) {
            items(FrameStyle.entries) { f -> Chip(f.label, look.frame == f) { model.look { it.copy(frame = f) } } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Data no canto", fontWeight = FontWeight.Medium)
                Text("Carimbo laranja com o dia em que a foto foi tirada", color = Muted, fontSize = 12.sp)
            }
            Switch(look.dateStamp, { on -> model.look { it.copy(dateStamp = on) } })
        }
    }
}

// endregion

// region Cortar

@Composable
fun CropPanel(model: EditorViewModel, ui: EditorUi, image: Bitmap?, ratio: Float?, onRatio: (Float?) -> Unit) {
    val g = ui.edit.geometry
    val photoRatio = image?.let { it.width / it.height.toFloat() } ?: 1f
    fun choose(value: Float?) {
        onRatio(value)
        val crop = if (value == null) Crop.FULL else Crop.centered(value, photoRatio)
        model.edit { it.copy(geometry = it.geometry.copy(crop = crop)) }
    }
    Column(Modifier.padding(top = 10.dp)) {
        ValueSlider(
            "Endireitar", g.straighten / 20f, -1f, 0f,
            { v -> model.edit(commit = false) { it.copy(geometry = it.geometry.copy(straighten = if (abs(v) < 0.02f) 0f else v * 20f)) } },
            { model.edit { it } },
        )
        LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = Edge, horizontalArrangement = Gap) {
            item {
                ActionChip(Icons.AutoMirrored.Outlined.RotateRight, "Girar") {
                    onRatio(null)
                    // O espelhamento vem depois do giro na foto; por isso, espelhada, ela gira ao contrário.
                    model.edit {
                        val turn = if (it.geometry.flip) 3 else 1
                        it.copy(geometry = it.geometry.copy(quarterTurns = (it.geometry.quarterTurns + turn) % 4, crop = Crop.FULL))
                    }
                }
            }
            item {
                ActionChip(Icons.Outlined.Flip, "Espelhar") {
                    model.edit {
                        val c = it.geometry.crop
                        it.copy(geometry = it.geometry.copy(flip = !it.geometry.flip, straighten = -it.geometry.straighten, crop = Crop(1 - c.right, c.top, 1 - c.left, c.bottom)))
                    }
                }
            }
            item { Chip("Livre", ratio == null) { choose(null) } }
            items(listOf("1:1" to 1f, "4:5" to 4 / 5f, "9:16" to 9 / 16f, "2:3" to 2 / 3f, "3:2" to 3 / 2f, "4:3" to 4 / 3f, "16:9" to 16 / 9f)) { (name, value) ->
                Chip(name, ratio == value) { choose(value) }
            }
        }
    }
}

// endregion
