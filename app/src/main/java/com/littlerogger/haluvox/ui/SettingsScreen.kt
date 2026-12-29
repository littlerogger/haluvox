package com.littlerogger.haluvox.ui

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.Language
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.data.ThemeMode
import com.littlerogger.haluvox.many
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.kit.ActionRow
import com.littlerogger.haluvox.ui.kit.ConfirmSheet
import com.littlerogger.haluvox.ui.kit.Hairline
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.SecondaryButton
import com.littlerogger.haluvox.ui.kit.Segmented
import com.littlerogger.haluvox.ui.kit.Sheet
import com.littlerogger.haluvox.ui.kit.ToggleRow
import com.littlerogger.haluvox.ui.kit.TopBar
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onClose: () -> Unit, onGuide: () -> Unit) {
    val context = LocalContext.current
    val core = context.core
    val c = Tokens.colors
    val taste by core.library.tasteState.collectAsStateWithLifecycle()
    val settings by core.settings.state.collectAsStateWithLifecycle()
    val projects by core.projects.list.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(0L) }
    var clearing by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    val screen = LocalActivity.current
    val language = remember { Words.chosen(context) }
    val library by core.library.state.collectAsStateWithLifecycle()
    val moving by core.envelopeProgress.collectAsStateWithLifecycle()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(core::packNegatives) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(core::unpackNegatives) }
    LaunchedEffect(projects.size) { bytes = core.projects.bytes() }
    val finished = projects.filter { !it.draft }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr(R.string.settings), onClose)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Label(tr(R.string.theme))
            Segmented(ThemeMode.entries, settings.theme, Modifier.padding(horizontal = 16.dp), label = { it.label }) { mode -> core.settings.update { it.copy(theme = mode) } }
            Box(Modifier.height(10.dp))
            ActionRow(Icons.Globe, tr(R.string.language), language.label) { speaking = true }
            ToggleRow(tr(R.string.animations), settings.motion, Modifier, tr(R.string.animations_about)) { on -> core.settings.update { it.copy(motion = on) } }
            ToggleRow(tr(R.string.param_skin), settings.skin, Modifier, tr(R.string.guard_skin_about)) { on -> core.settings.update { it.copy(skin = on) } }
            ToggleRow(tr(R.string.taste), settings.taste, Modifier, tr(R.string.taste_about)) { on -> core.settings.update { it.copy(taste = on) } }
            val favorites = taste.ranking.mapNotNull(core.library::nameOf).take(3)
            if (favorites.isNotEmpty()) ActionRow(Icons.Heart, tr(R.string.taste_forget), tr(R.string.taste_known, favorites.joinToString(", "))) { core.library.forget(); core.say(tr(R.string.taste_forgotten)) }
            Label(tr(R.string.negatives))
            Text(
                many(R.plurals.kept, projects.size, weight(bytes).takeIf { bytes > 0 } ?: "0 KB"), Modifier.padding(horizontal = 16.dp), style = Tokens.Type.value, color = c.text,
            )
            Text(
                tr(R.string.kept_about),
                Modifier.padding(16.dp, 6.dp), style = Tokens.Type.small, color = c.secondary,
            )
            ActionRow(Icons.Trash, tr(R.string.free_space), if (finished.isEmpty()) tr(R.string.nothing_to_delete) else many(R.plurals.deletes_saved, finished.size), enabled = finished.isNotEmpty()) { clearing = true }
            val progress = moving
            if (progress == null) {
                ActionRow(Icons.Pack, tr(R.string.pack), tr(R.string.pack_about), enabled = projects.isNotEmpty() || library.recipes.isNotEmpty() || library.customFilms.isNotEmpty()) {
                    save.launch("Haluvox ${java.time.LocalDate.now()}.zip")
                }
                ActionRow(Icons.Unpack, tr(R.string.unpack), tr(R.string.unpack_about)) { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
            } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(tr(R.string.envelope_percent, (progress * 100).roundToInt()), Modifier.padding(bottom = 10.dp), style = Tokens.Type.code, color = c.text)
                    ProgressLine(progress)
                }
                SecondaryButton(tr(R.string.stop), height = 44.dp) { core.stopEnvelope() }
            }
            val paints by core.paintBox.state.collectAsStateWithLifecycle()
            if (paints.ready) ActionRow(Icons.Trash, tr(R.string.paint_remove), tr(R.string.paint_remove_about, core.paintBox.megabytes)) { core.paintBox.remove() }
            if (core.updates.supported) {
                Label(tr(R.string.update_section))
                UpdateRows("Haluvox $version")
            }
            Hairline(Modifier.padding(top = 8.dp))
            ActionRow(Icons.Book, tr(R.string.film_guide), tr(R.string.film_guide_about), onClick = onGuide)
            ActionRow(Icons.Info, tr(R.string.credits), "Haluvox $version") { credits = true }
        }
    }
    if (clearing) ConfirmSheet(many(R.plurals.delete_negatives_q, finished.size), tr(R.string.delete_negatives_about), tr(R.string.delete), onClose = { clearing = false }) {
        scope.launch { core.projects.delete(finished.map { it.id }); bytes = core.projects.bytes() }
    }
    if (speaking) Sheet({ speaking = false }, tr(R.string.language)) {
        Language.entries.forEach { l ->
            Row(
                Modifier.fillMaxWidth().selectable(l == language, role = Role.RadioButton) { speaking = false; if (l != language && screen != null) Words.choose(screen, l) }
                    .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(l.label, style = Tokens.Type.body, color = c.text)
                    if (l == Language.SYSTEM) Text(tr(R.string.language_phone), style = Tokens.Type.small, color = c.secondary)
                }
                if (l == language) Icon(Icons.Check, null, Modifier.size(20.dp), tint = c.accent)
            }
        }
    }
    if (credits) Sheet({ credits = false }, tr(R.string.credits)) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { Text(tr(R.string.credits_text) + " " + tr(if (core.updates.supported) R.string.internet_updates else R.string.internet_none), style = Tokens.Type.body, color = c.secondary) }
    }
}

@Composable
private fun UpdateRows(installed: String) {
    val updates = LocalContext.current.core.updates
    val state by updates.state.collectAsStateWithLifecycle()
    val install = rememberInstallPermission(updates::install)
    val turnOn = rememberInstallPermission { updates.automatic(true) }
    val step = state.step()
    // A permissão muda numa tela do Android: confere de novo na volta.
    var allowed by remember { mutableStateOf(updates.allowed()) }
    LifecycleResumeEffect(Unit) { allowed = updates.allowed(); onPauseOrDispose { } }
    if (step != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(step, Modifier.padding(bottom = 10.dp), style = Tokens.Type.code, color = Tokens.colors.text)
            ProgressLine(state.progress?.takeIf { it < 1f })
        }
        if (state.progress!! < 1f) SecondaryButton(tr(R.string.stop), height = 44.dp) { updates.stop() }
    } else if (state.version != null) ActionRow(Icons.Download, tr(R.string.update_to, state.version), state.news.ifBlank { tr(R.string.installs_over) }, onClick = install)
    else ActionRow(Icons.Download, tr(R.string.check_updates), if (state.checking) tr(R.string.checking) else installed, enabled = !state.checking) { updates.check() }
    if (updates.canBeAutomatic) ToggleRow(tr(R.string.update_alone), state.automatic && allowed, detail = tr(R.string.update_overnight)) { on -> if (on) turnOn() else updates.automatic(false) }
}

@Composable
private fun Label(text: String) = Text(text.uppercase(), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp), style = Tokens.Type.micro, color = Tokens.colors.secondary)

/** Guia aberto pelo início: lista de filmes e a página de cada um, com a sua última foto como exemplo. */
@Composable
fun GuideScreen(onClose: () -> Unit) {
    val core = LocalContext.current.core
    val library by core.library.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { core.prepareGuide() }
    FilmBrowser(core.library.catalog, library, core.guideThumbs, tr(R.string.film_guide), Icons.Back, { false }, onClose) { open = it.id }
    open?.let { id ->
        val film = core.library.catalog.byId(id) ?: library.customFilms.find { it.id == id }
        if (film != null) FilmPageScreen(film, library, core.guideLarge, { open = null }, use = null)
    }
}
