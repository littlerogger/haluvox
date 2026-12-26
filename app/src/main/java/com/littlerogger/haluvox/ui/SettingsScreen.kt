package com.littlerogger.haluvox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.data.ThemeMode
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
    val settings by core.settings.state.collectAsStateWithLifecycle()
    val projects by core.projects.list.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(0L) }
    var clearing by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val library by core.library.state.collectAsStateWithLifecycle()
    val moving by core.envelopeProgress.collectAsStateWithLifecycle()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(core::packNegatives) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(core::unpackNegatives) }
    LaunchedEffect(projects.size) { bytes = core.projects.bytes() }
    val finished = projects.filter { !it.draft }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Preferências", onClose)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Label("Tema")
            Segmented(ThemeMode.entries, settings.theme, Modifier.padding(horizontal = 16.dp), label = { it.label }) { mode -> core.settings.update { it.copy(theme = mode) } }
            ToggleRow("Animações", settings.motion, Modifier.padding(top = 10.dp), "Abertura, trocas de filme e de câmera, passagem entre telas") { on -> core.settings.update { it.copy(motion = on) } }
            Label("Negativos")
            Text(
                "${projects.size} guardados · ${weight(bytes).takeIf { bytes > 0 } ?: "0 KB"}", Modifier.padding(horizontal = 16.dp), style = Tokens.Type.value, color = c.text,
            )
            Text(
                "O app guarda uma cópia da foto original para você reabrir a edição quando quiser. Essas cópias não aparecem na galeria.",
                Modifier.padding(16.dp, 6.dp), style = Tokens.Type.small, color = c.secondary,
            )
            ActionRow(Icons.Trash, "Liberar espaço", if (finished.isEmpty()) "Nada para apagar" else if (finished.size == 1) "Apaga 1 negativo já salvo na galeria" else "Apaga ${finished.size} negativos já salvos na galeria", enabled = finished.isNotEmpty()) { clearing = true }
            val progress = moving
            if (progress == null) {
                ActionRow(Icons.Pack, "Guardar em um envelope", "Um arquivo com fotos originais, ajustes, receitas e filtros, para o Drive ou o computador", enabled = projects.isNotEmpty() || library.recipes.isNotEmpty() || library.customFilms.isNotEmpty()) {
                    save.launch("Haluvox ${java.time.LocalDate.now()}.zip")
                }
                ActionRow(Icons.Unpack, "Abrir um envelope", "Traz tudo de volta sem mexer no que já está aqui") { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
            } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("ENVELOPE ${(progress * 100).roundToInt()}%", Modifier.padding(bottom = 10.dp), style = Tokens.Type.code, color = c.text)
                    ProgressLine(progress)
                }
                SecondaryButton("Parar", height = 44.dp) { core.stopEnvelope() }
            }
            if (core.updates.supported) {
                Label("Atualização")
                UpdateRows("Haluvox $version")
            }
            Hairline(Modifier.padding(top = 8.dp))
            ActionRow(Icons.Book, "Guia dos filmes", "História e uso de cada filme", onClick = onGuide)
            ActionRow(Icons.Info, "Créditos e licenças", "Haluvox $version") { credits = true }
        }
    }
    if (clearing) ConfirmSheet("Apagar ${finished.size} negativos?", "As fotos salvas continuam na galeria, mas não poderão ser reabertas com os ajustes. Rascunhos ficam.", "Apagar", onClose = { clearing = false }) {
        scope.launch { core.projects.delete(finished.map { it.id }); bytes = core.projects.bytes() }
    }
    if (credits) Sheet({ credits = false }, "Créditos e licenças") {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { Text(CREDITS + if (core.updates.supported) " A internet só é usada para procurar versões novas do app no GitHub: suas fotos não saem do celular." else " O app não tem acesso à internet: suas fotos não saem do celular.", style = Tokens.Type.body, color = c.secondary) }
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
        if (state.progress!! < 1f) SecondaryButton("Parar", height = 44.dp) { updates.stop() }
    } else if (state.version != null) ActionRow(Icons.Download, "Atualizar para a ${state.version}", state.notes.ifBlank { "Baixa e instala por cima, sem perder nada" }, onClick = install)
    else ActionRow(Icons.Download, "Procurar atualização", if (state.checking) "Procurando…" else installed, enabled = !state.checking) { updates.check() }
    if (updates.canBeAutomatic) ToggleRow("Atualizar sozinho", state.automatic && allowed, detail = "De madrugada, no Wi-Fi, com o celular parado") { on -> if (on) turnOn() else updates.automatic(false) }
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
    FilmBrowser(core.library.catalog, library, core.guideThumbs, "Guia dos filmes", { false }, onClose) { open = it.id }
    open?.let { id ->
        val film = core.library.catalog.byId(id) ?: library.customFilms.find { it.id == id }
        if (film != null) FilmPageScreen(film, library, core.guideLarge, { open = null }, use = null)
    }
}

private const val CREDITS =
    "As simulações de filme são obras da comunidade de fotografia livre, sob licença Creative Commons Atribuição-CompartilhaIgual 4.0 (CC BY-SA 4.0). " +
        "Foram convertidas para cubos de 33 pontos para uso no celular.\n\n" +
        "RawTherapee Film Simulation Collection: Pat David, Pavlov Dmitry e Michael Ezra\n" +
        "PictureFX: Marc Roovers\n" +
        "Cópias de cinema (2383, 2393, 3510, 3513): Juan Melara\n" +
        "Coleção Vintage: repositório cyangraphics/clut\n\n" +
        "creativecommons.org/licenses/by-sa/4.0\n\n" +
        "Ícones: Lucide (licença ISC). Letras: Inter, JetBrains Mono, Reenie Beanie e Anybody (SIL Open Font License 1.1) e Special Elite (Apache 2.0). " +
        "Foto de exemplo do guia: Chelsea, de Stéfan van der Walt (CC0).\n\n" +
        "Os nomes de marcas e filmes servem apenas para indicar qual película cada simulação procura imitar. O Haluvox não tem vínculo com Kodak, Fujifilm, " +
        "Polaroid, Ilford, Agfa, Rollei ou Lomography, nem é endossado por elas.\n\n" +
        "A sugestão automática e o recorte de pessoas usam o ML Kit do Google direto no aparelho."
