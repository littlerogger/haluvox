package com.littlerogger.haluvox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.littlerogger.haluvox.BatchViewModel
import com.littlerogger.haluvox.CameraViewModel
import com.littlerogger.haluvox.EditorUi
import com.littlerogger.haluvox.EditorViewModel
import com.littlerogger.haluvox.GalleryViewModel
import com.littlerogger.haluvox.VideoViewModel
import com.littlerogger.haluvox.ui.kit.ProgressLine
import com.littlerogger.haluvox.ui.kit.Screens
import com.littlerogger.haluvox.ui.kit.Toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class Models(val editor: EditorViewModel, val camera: CameraViewModel, val gallery: GalleryViewModel, val batch: BatchViewModel, val video: VideoViewModel)

private object Route {
    const val HOME = "home"
    const val GALLERY = "gallery"
    const val CAMERA = "camera"
    const val SETTINGS = "settings"
    const val GUIDE = "guide"
    const val BATCH = "batch"
    const val COLLAGE = "collage"
    const val EDITOR = "editor"
    const val EXPORT = "export"
    const val VIDEO = "video"
}

@Composable
fun App(models: Models, opening: OpeningState) {
    val editor = models.editor
    val core = LocalContext.current.core
    val scope = rememberCoroutineScope()
    val live by editor.ui.collectAsStateWithLifecycle()
    val settings by core.settings.state.collectAsStateWithLifecycle()
    var stack by rememberSaveable { mutableStateOf(listOf(Route.HOME)) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var startAt by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    /** Negativo que as próximas fotos escolhidas vão acompanhar. */
    var guide by rememberSaveable { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val screens = rememberSaveableStateHolder()
    LaunchedEffect(Unit) { core.messages.collectLatest { note = it; delay(2800); note = null } }
    // Só com a tela já à vista: o aviso de "atualizado" dura pouco e se perderia na abertura.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { delay(1500); core.updates.opened() } }
    // Um vídeo escolhido aqui ou enviado por outro app abre a tela dele, onde quer que a pessoa esteja.
    val film by models.video.ui.collectAsStateWithLifecycle()
    val filming = film.opening || film.clip != null
    LaunchedEffect(filming) { if (filming && Route.VIDEO !in stack) { editor.close(); stack = listOf(Route.HOME, Route.VIDEO) } }
    val editing = live.photo != null
    LaunchedEffect(editing) { if (!editing) exporting = false }

    // Enquanto o editor sai de cena, continua mostrando a última foto em vez de piscar vazio.
    var kept by remember { mutableStateOf<EditorUi?>(null) }
    LaunchedEffect(live) { if (live.photo != null) kept = live }
    val ui = if (editing) live else kept ?: live

    fun go(route: String) { stack = stack + route }
    fun back() { if (stack.size > 1) { if (stack.last() == Route.GALLERY) guide = null; screens.removeState(stack.last()); stack = stack.dropLast(1) } }
    /** Terminou o lote ou a colagem: a galeria volta sem a seleção antiga. */
    fun finished() { startAt = null; screens.removeState(Route.GALLERY); back(); if (guide != null) back() }
    fun lead(id: String) { editor.close(); guide = id; startAt = null; screens.removeState(Route.GALLERY); stack = listOf(Route.HOME, Route.GALLERY) }
    fun home() { editor.close(); guide = null; stack = listOf(Route.HOME) }
    BackHandler(stack.size > 1) { back() }

    val current = if (editing) (if (exporting) Route.EXPORT else Route.EDITOR) else stack.last()
    Box(Modifier.fillMaxSize().background(Tokens.colors.canvas)) {
        Screens(current, Modifier.fillMaxSize().graphicsLayer { if (opening.playing) { scaleX = opening.behind; scaleY = opening.behind } }, ::transition) { route ->
            Box(Modifier.fillMaxSize().background(Tokens.colors.canvas)) {
                when (route) {
                    Route.EDITOR -> EditorScreen(editor, ui, { editor.resetExport(); exporting = true }, editor::close)
                    Route.EXPORT -> ExportScreen(editor, ui, settings.export, { o -> core.settings.update { it.copy(export = o) } }, { exporting = false }, ::home) { ui.project?.let(::lead) }
                    Route.CAMERA -> DarkRoom { CameraScreen(models.camera, onClose = ::back, onOpen = editor::reopen, onGallery = { startAt = null; go(Route.GALLERY) }) }
                    Route.VIDEO -> VideoScreen(models.video, ::back)
                    Route.SETTINGS -> SettingsScreen(::back) { go(Route.GUIDE) }
                    Route.GUIDE -> GuideScreen(::back)
                    Route.BATCH -> BatchScreen(models.batch, picked, guide, ::finished, ::back)
                    Route.COLLAGE -> CollageScreen(models.batch, models.gallery, picked, ::finished, ::back)
                    // Guarda a posição da galeria enquanto a pessoa edita ou fotografa.
                    Route.GALLERY -> screens.SaveableStateProvider(Route.GALLERY) {
                        GalleryScreen(
                            models.gallery, startAt, ::back, editor::open, { editor.reopen(it.id) },
                            onBatch = { picked = it; go(Route.BATCH) }, onCollage = { picked = it; go(Route.COLLAGE) }, guided = guide != null,
                        )
                    }
                    else -> screens.SaveableStateProvider(Route.HOME) {
                        HomeScreen(
                            models.gallery, { editor.reopen(it.id) }, { p -> scope.launch { core.projects.delete(listOf(p.id)) } }, { lead(it.id) },
                            { startAt = it; go(Route.GALLERY) }, { go(Route.CAMERA) }, { go(Route.SETTINGS) }, { go(Route.GUIDE) }, { models.video.open(it) },
                        )
                    }
                }
            }
        }
        live.busy?.let { Busy(it) }
        Toast(note, 150.dp)
        if (opening.playing) Opening(opening)
    }
}

private fun transition(from: String, to: String) = when {
    // A superfície da câmera e a do vídeo não acompanham animações.
    from == Route.CAMERA || to == Route.CAMERA || from == Route.VIDEO || to == Route.VIDEO -> EnterTransition.None togetherWith ExitTransition.None
    to == Route.GALLERY && from == Route.HOME -> slideInVertically(Tokens.Motion.normal()) { it } + fadeIn(Tokens.Motion.quick()) togetherWith fadeOut(Tokens.Motion.normal())
    from == Route.GALLERY && to == Route.HOME -> fadeIn(Tokens.Motion.normal()) togetherWith slideOutVertically(Tokens.Motion.normal()) { it } + fadeOut(Tokens.Motion.normal())
    else -> fadeIn(Tokens.Motion.normal()) + scaleIn(Tokens.Motion.normal(), 0.98f) togetherWith fadeOut(Tokens.Motion.quick()) + scaleOut(Tokens.Motion.quick(), 1.01f)
}

/** Segura os toques na hora, mas só escurece se a espera for de verdade: num piscar, a tela apagaria e acenderia à toa. */
@Composable
private fun Busy(label: String) {
    val seen = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(350); seen.animateTo(1f, Tokens.Motion.normal()) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .graphicsLayer { alpha = seen.value }.background(Tokens.colors.canvas.copy(alpha = 0.86f)),
        Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label.uppercase(), Modifier.padding(bottom = 14.dp), style = Tokens.Type.micro, color = Tokens.colors.text)
            ProgressLine(null, Modifier.size(140.dp, 2.dp))
        }
    }
}
