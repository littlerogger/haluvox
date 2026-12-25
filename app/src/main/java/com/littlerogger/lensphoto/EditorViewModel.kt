package com.littlerogger.lensphoto

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.littlerogger.lensphoto.data.Exporter
import com.littlerogger.lensphoto.data.Library
import com.littlerogger.lensphoto.data.LibraryState
import com.littlerogger.lensphoto.data.Recipe
import com.littlerogger.lensphoto.lut.StyleTransfer
import com.littlerogger.lensphoto.model.CameraPreset
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Geometry
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Mood
import com.littlerogger.lensphoto.model.Scene
import com.littlerogger.lensphoto.model.Variant
import com.littlerogger.lensphoto.render.Frames
import com.littlerogger.lensphoto.render.GlRenderer
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.Source
import com.littlerogger.lensphoto.render.shrinkTo
import com.littlerogger.lensphoto.smart.PhotoStats
import com.littlerogger.lensphoto.smart.Recommender
import com.littlerogger.lensphoto.smart.SceneDetector
import com.littlerogger.lensphoto.smart.Suggestion
import com.littlerogger.lensphoto.smart.Wish
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

data class EditorUi(
    val photo: File? = null,
    val edit: EditState = EditState(),
    val cropping: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val library: LibraryState = LibraryState(),
    val suggestions: List<Suggestion> = emptyList(),
    val scenes: List<Scene> = emptyList(),
    val analyzing: Boolean = false,
    val moods: Set<Mood> = emptySet(),
    val wishText: String = "",
    val busy: String? = null,
    val message: String? = null,
    val thumbVersion: Int = 0,
    val saved: Boolean = true,
)

class EditorViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val renderer = GlRenderer()
    private val library = Library(app)
    private val exporter = Exporter(app, renderer)
    private val detector = SceneDetector()
    private val recommender by lazy { Recommender(library.catalog) }
    val catalog: FilmCatalog get() = library.catalog

    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui

    /** Resultado atual e versão sem edição (mesmo enquadramento), para comparar. */
    val preview = MutableStateFlow<Bitmap?>(null)
    val original = MutableStateFlow<Bitmap?>(null)

    private val proxy = MutableStateFlow<Bitmap?>(null)
    private var photoDate: LocalDate = LocalDate.now()
    private var stats: PhotoStats? = null
    private var detected: Map<Scene, Float> = emptyMap()
    private val undo = ArrayDeque<EditState>()
    private val redo = ArrayDeque<EditState>()
    private var analysis: Job? = null

    private val thumbs = LruCache<Look, Bitmap>(160)
    @Volatile private var thumbSource: Source? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val state = library.load()
            library.catalog // aquece fora da thread principal
            _ui.update { it.copy(library = state) }
        }
        viewModelScope.launch(Dispatchers.Default) { renderLoop() }
        restore()
    }

    // region Foto

    fun open(uri: Uri) = task("Abrindo foto…") {
        val file = withContext(Dispatchers.IO) {
            val dir = File(getApplication<Application>().cacheDir, "work").apply { mkdirs() }
            val target = File(dir, "photo_${System.currentTimeMillis()}")
            val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException("Arquivo indisponível")
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
            target
        }
        load(file, EditState())
    }

    private fun restore() {
        val file = saved.get<String>("photo")?.let(::File)?.takeIf { it.exists() } ?: return
        val edit = saved.get<String>("edit")?.let { EditState.fromJson(JSONObject(it)) } ?: EditState()
        task("Abrindo foto…") { load(file, edit) }
    }

    private suspend fun load(file: File, edit: EditState) {
        val bitmap = withContext(Dispatchers.IO) { Photos.decode(file, PREVIEW_SIZE) }
        photoDate = withContext(Dispatchers.IO) { Exporter.photoDate(file) }
        undo.clear(); redo.clear()
        stats = null
        detected = emptyMap()
        preview.value = null
        original.value = null
        saved["photo"] = file.path
        _ui.update {
            EditorUi(photo = file, edit = edit, library = it.library, busy = it.busy, thumbVersion = it.thumbVersion, analyzing = true, saved = edit == EditState())
        }
        proxy.value = bitmap
        analyze(bitmap)
    }

    fun close() {
        analysis?.cancel()
        saved.remove<String>("photo")
        saved.remove<String>("edit")
        proxy.value = null
        preview.value = null
        original.value = null
        undo.clear(); redo.clear()
        _ui.update { EditorUi(library = it.library, thumbVersion = it.thumbVersion) }
    }

    // endregion

    // region Render

    private suspend fun renderLoop() {
        var source: Source? = null
        var key: Pair<Bitmap, Geometry>? = null
        combine(proxy, _ui.map { Triple(it.edit.look, it.edit.geometry, it.cropping) }.distinctUntilChanged()) { bitmap, state -> bitmap to state }
            .conflate()
            .collect { (bitmap, state) ->
                if (bitmap == null) return@collect
                val (look, geometry, cropping) = state
                val framing = if (cropping) Photos.uncropped(geometry) else geometry
                try {
                    var current = source
                    if (current == null || key != bitmap to framing) {
                        current?.let { renderer.release(it) }
                        val framed = Photos.transform(bitmap, framing)
                        current = Source(framed)
                        source = current
                        key = bitmap to framing
                        original.value = framed
                        if (!cropping) refreshThumbs(framed)
                    }
                    val rendered = renderer.render(current, look, library.lut(look.lut))
                    val result = if (cropping) rendered else Frames.apply(rendered, look, photoDate)
                    if (proxy.value === bitmap) preview.value = result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    report(e, "Não foi possível processar a foto")
                }
            }
    }

    private suspend fun refreshThumbs(bitmap: Bitmap) {
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 3, side, side)
        val old = thumbSource
        thumbSource = Source(square.shrinkTo(THUMB_SIZE))
        thumbs.evictAll()
        _ui.update { it.copy(thumbVersion = it.thumbVersion + 1) }
        old?.let { renderer.release(it) }
    }

    suspend fun thumb(look: Look): Bitmap? = withContext(Dispatchers.Default) {
        thumbs.get(look)?.let { return@withContext it }
        val source = thumbSource ?: return@withContext null
        try {
            renderer.render(source, look, library.lut(look.lut)).also { if (source === thumbSource) thumbs.put(look, it) }
        } catch (e: GlRenderer.GlException) {
            null
        }
    }

    // endregion

    // region Edição

    /** [commit] = false enquanto o dedo arrasta o controle; o passo só entra no histórico ao soltar. */
    private var beforeGesture: EditState? = null

    fun edit(commit: Boolean = true, change: (EditState) -> EditState) {
        val before = _ui.value.edit
        val after = change(before)
        if (!commit) {
            if (beforeGesture == null) beforeGesture = before
            _ui.update { it.copy(edit = after) }
            return
        }
        val origin = beforeGesture ?: before
        beforeGesture = null
        if (after == origin) return
        undo.addLast(origin)
        if (undo.size > 60) undo.removeFirst()
        redo.clear()
        apply(after)
    }

    private fun apply(state: EditState) {
        saved["edit"] = state.toJson().toString()
        _ui.update { it.copy(edit = state, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), saved = false) }
    }

    fun look(commit: Boolean = true, change: (Look) -> Look) = edit(commit) { it.copy(look = change(it.look)) }

    fun undo() {
        val state = undo.removeLastOrNull() ?: return
        redo.addLast(_ui.value.edit)
        apply(state)
    }

    fun redo() {
        val state = redo.removeLastOrNull() ?: return
        undo.addLast(_ui.value.edit)
        apply(state)
    }

    fun reset() = edit { EditState() }

    fun setCropping(on: Boolean) = _ui.update { it.copy(cropping = on) }

    fun chooseFilm(film: Film?, variant: Variant? = null) = look {
        it.copy(lut = film?.let { f -> (variant ?: f.normal).lut }, strength = if (film != null && filmOf(it.lut) == film) it.strength else film?.defaultStrength ?: 1f)
    }

    /** Aplica uma receita completa (câmera, sugestão ou receita salva), preservando os ajustes da pessoa. */
    fun chooseStyle(style: Look) = edit { it.copy(look = it.look.restyled(it.style, style), style = style) }

    fun chooseSuggestion(s: Suggestion) {
        val film = catalog.byId(s.id)
        if (film != null) chooseFilm(film) else chooseStyle(s.look)
    }

    fun chooseCamera(camera: CameraPreset) = chooseStyle(camera.look(catalog))

    fun surprise() {
        val suggestions = _ui.value.suggestions
        val current = _ui.value.edit.look.lut
        suggestions.filter { it.look.lut != current }.randomOrNull()?.let(::chooseSuggestion)
    }

    fun autoAdjust() {
        val s = stats ?: return
        look { s.autoAdjust(it) }
    }

    /** Um toque: corrige a luz e aplica a melhor sugestão. */
    fun chooseForMe() {
        val s = stats ?: return
        val ui = _ui.value
        // Sem um pedido explícito, prefere um filme: moldura e data são gosto pessoal.
        val asked = ui.moods.isNotEmpty() || !Recommender.understand(ui.wishText).isEmpty
        val best = (if (asked) null else ui.suggestions.firstOrNull { catalog.byId(it.id) != null }) ?: ui.suggestions.firstOrNull() ?: return
        edit {
            val film = catalog.byId(best.id)
            val style = if (film != null) Look() else best.look
            val adjusted = s.autoAdjust(Look())
            val look = adjusted.restyled(Look(), style)
            it.copy(look = if (film != null) look.copy(lut = best.look.lut, strength = best.look.strength) else look, style = style)
        }
    }

    fun filmOf(lut: String?): Film? = catalog.ofLut(lut) ?: _ui.value.library.customFilms.find { it.id == lut }

    // endregion

    // region Sugestões

    private fun analyze(bitmap: Bitmap) {
        analysis?.cancel()
        analysis = viewModelScope.launch(Dispatchers.Default) {
            stats = PhotoStats.of(Photos.pixels(bitmap.shrinkTo(128)))
            refreshSuggestions()
            detected = detector.detect(bitmap.shrinkTo(640))
            refreshSuggestions()
            _ui.update { it.copy(analyzing = false) }
        }
    }

    fun wish(moods: Set<Mood> = _ui.value.moods, text: String = _ui.value.wishText) {
        _ui.update { it.copy(moods = moods, wishText = text) }
        viewModelScope.launch(Dispatchers.Default) { refreshSuggestions() }
    }

    private fun refreshSuggestions() {
        val s = stats ?: return
        val scenes = (s.scenes().keys + detected.keys).toList()
        _ui.update {
            val written = Recommender.understand(it.wishText)
            val wish = Wish(it.moods + written.moods, written.scenes, written.film)
            it.copy(suggestions = recommender.suggest(s, detected, wish), scenes = scenes)
        }
    }

    // endregion

    // region Biblioteca

    private fun updateLibrary(change: (LibraryState) -> LibraryState) {
        _ui.update { it.copy(library = change(it.library)) }
        library.save(_ui.value.library)
    }

    fun toggleFavorite(id: String) = updateLibrary { it.copy(favorites = if (id in it.favorites) it.favorites - id else it.favorites + id) }

    fun saveRecipe(name: String) {
        updateLibrary { it.copy(recipes = it.recipes + Recipe(UUID.randomUUID().toString(), name.trim().ifEmpty { "Minha receita" }, _ui.value.edit.look)) }
        message("Receita salva em Câmeras › Minhas")
    }

    fun deleteRecipe(recipe: Recipe) = updateLibrary { it.copy(recipes = it.recipes - recipe) }

    fun importLut(uri: Uri, name: String) = task("Importando filtro…") {
        val film = withContext(Dispatchers.IO) { library.importLut(uri, name) }
        updateLibrary { it.copy(customFilms = it.customFilms + film) }
        chooseFilm(film)
        message("Filtro \"$name\" adicionado em Filmes › Meus")
    }

    fun copyStyle(uri: Uri) = task("Copiando estilo…") {
        val photo = proxy.value ?: return@task
        val film = withContext(Dispatchers.Default) {
            val temp = File(getApplication<Application>().cacheDir, "reference")
            val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException("Arquivo indisponível")
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            val reference = Photos.decode(temp, 160)
            temp.delete()
            val lut = StyleTransfer.build(Photos.pixels(photo.shrinkTo(160)), Photos.pixels(reference))
            val number = _ui.value.library.customFilms.count { it.name.startsWith("Estilo ") } + 1
            library.store(lut, "Estilo $number")
        }
        updateLibrary { it.copy(customFilms = it.customFilms + film) }
        chooseFilm(film)
        message("Estilo copiado! Ficou salvo em Filmes › Meus")
    }

    fun deleteFilm(film: Film) {
        look { if (it.lut == film.id) it.copy(lut = null) else it }
        updateLibrary { it.copy(customFilms = it.customFilms - film, favorites = it.favorites - film.id) }
        library.delete(film)
    }

    // endregion

    // region Salvar

    fun save() = task("Revelando em alta resolução…") {
        val state = _ui.value
        exporter.saveToGallery(state.photo ?: return@task, state.edit, library.lut(state.edit.look.lut))
        _ui.update { it.copy(saved = it.edit == state.edit) }
        message("Foto salva na galeria, em Pictures/LensPhoto")
    }

    fun share(onReady: (Uri) -> Unit) = task("Preparando para compartilhar…") {
        val state = _ui.value
        onReady(exporter.shareable(state.photo ?: return@task, state.edit, library.lut(state.edit.look.lut)))
    }

    // endregion

    fun message(text: String?) = _ui.update { it.copy(message = text) }

    private fun task(label: String, block: suspend () -> Unit) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = label) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e, "Algo deu errado")
            } finally {
                _ui.update { it.copy(busy = null) }
            }
        }
    }

    private fun report(e: Exception, fallback: String) {
        android.util.Log.e("LensPhoto", fallback, e)
        message(
            when (e) {
                is java.io.FileNotFoundException -> "Arquivo não encontrado"
                is SecurityException -> "Sem permissão para abrir esta foto"
                is IOException, is IllegalArgumentException -> e.message ?: fallback
                else -> fallback
            },
        )
    }

    companion object {
        private const val PREVIEW_SIZE = 1600
        private const val THUMB_SIZE = 180
    }
}
