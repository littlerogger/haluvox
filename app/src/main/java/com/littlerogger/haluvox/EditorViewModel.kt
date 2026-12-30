package com.littlerogger.haluvox

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.littlerogger.haluvox.data.Darkroom
import com.littlerogger.haluvox.data.ExportOptions
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.LibraryState
import com.littlerogger.haluvox.data.Motion
import com.littlerogger.haluvox.data.Recipe
import com.littlerogger.haluvox.lut.StyleTransfer
import com.littlerogger.haluvox.model.Backdrop
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.CameraPreset
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Grade
import com.littlerogger.haluvox.model.Lens
import com.littlerogger.haluvox.model.Light
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Mark
import com.littlerogger.haluvox.model.Mood
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.model.ParamGroup
import com.littlerogger.haluvox.model.Restored
import com.littlerogger.haluvox.model.Scene
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.model.Variant
import com.littlerogger.haluvox.render.LightMap
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.render.Tick
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.smart.ObjectFinder
import com.littlerogger.haluvox.smart.Painter
import com.littlerogger.haluvox.smart.People
import com.littlerogger.haluvox.smart.PhotoStats
import com.littlerogger.haluvox.smart.Recommender
import com.littlerogger.haluvox.smart.SceneDetector
import com.littlerogger.haluvox.smart.SheetFinder
import com.littlerogger.haluvox.smart.Suggestion
import com.littlerogger.haluvox.smart.Wish
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

/** O que a tela mostra: a foto pronta, a foto inteira para cortar, a original para marcar os cantos de uma folha ou a foto sem moldura para retocar. */
enum class Stage { DEVELOP, CROP, SHEET, RETOUCH }

/** Resultado da busca por alguém na foto. */
enum class Person { UNKNOWN, LOOKING, FOUND, NONE }

data class EditorUi(
    val project: String? = null,
    val photo: File? = null,
    val edit: EditState = EditState(),
    val stage: Stage = Stage.DEVELOP,
    /** Um controle está sendo arrastado: o preview usa resolução menor até soltar. */
    val dragging: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val library: LibraryState = LibraryState(),
    val suggestions: List<Suggestion> = emptyList(),
    val scenes: List<Scene> = emptyList(),
    val analyzing: Boolean = false,
    val moods: Set<Mood> = emptySet(),
    val wishText: String = "",
    val busy: String? = null,
    val saved: Boolean = true,
    val person: Person = Person.UNKNOWN,
    /** Há gente na foto, mesmo ao longe: faz sentido proteger a pele. */
    val skin: Boolean = false,
    /** Reconstruindo o que foi apagado. */
    val healing: Boolean = false,
    /** A foto antiga está sendo examinada e consertada. */
    val restoring: Boolean = false,
    /** A distância de cada coisa da foto está sendo medida. */
    val measuring: Boolean = false,
    /** O objeto tocado, em branco sobre transparente e já no enquadramento da tela, enquanto ele é apagado. */
    val picked: Bitmap? = null,
)

/** Imagem na tela, a etapa em que ela foi feita e o visual que está nela. */
class Proof(val image: Bitmap, val stage: Stage, val look: Look, val style: Look)

/** [progress] de 0 a 1; [done] e [error] são o desfecho da última tentativa. */
data class ExportUi(
    val running: Boolean = false, val progress: Float = 0f, val done: Uri? = null, val movie: Boolean = false, val error: String? = null,
    val size: Pair<Int, Int>? = null, val bytes: Long? = null,
    /** Quantas vezes esta foto pode ser aumentada; 1 se ela já é grande. */
    val growth: Int = 1,
)

class EditorViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val core = app as Haluvox
    private val renderer = core.renderer
    private val library = core.library
    private val darkroom = core.darkroom
    private val projects = core.projects
    private val detector = SceneDetector()
    private val recommender by lazy { Recommender(library.catalog) }
    val catalog: FilmCatalog get() = library.catalog
    val marks get() = darkroom.marks

    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui

    /** Resultado atual (sem os carimbos, que a tela desenha por cima) e a foto sem edição, para comparar. */
    val proof = MutableStateFlow<Proof?>(null)
    val original = MutableStateFlow<Bitmap?>(null)
    val export = MutableStateFlow(ExportUi())

    /** Miniaturas da tira e, maiores, da comparação lado a lado. */
    val thumbs = ThumbLab(renderer, library)
    val compare = ThumbLab(renderer, library, side = 720, square = false)

    private val proxy = MutableStateFlow<Bitmap?>(null)
    var photoDate: LocalDate = LocalDate.now()
        private set
    /** Quem está na foto aberta, quando já se sabe. */
    private val crowd = MutableStateFlow<Pair<Bitmap, People>?>(null)
    private var seeking: Job? = null
    private val shielding get() = core.settings.state.value.skin
    private var stats: PhotoStats? = null
    private var detected: Map<Scene, Float> = emptyMap()
    private val undo = ArrayDeque<EditState>()
    private val redo = ArrayDeque<EditState>()
    private var opened = EditState()
    private var analysis: Job? = null
    private var autosave: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            library.catalog // aquece fora da thread principal
            projects.load()
            projects.discardUnused(saved["project"])
            // O app foi fechado antes de a miniatura ficar pronta.
            for (p in projects.list.value) if (p.thumbAt == 0L) projects.edit(p.id)?.let { core.picture(p.id, it) }
        }
        viewModelScope.launch { library.state.collect { state -> _ui.update { it.copy(library = state) } } }
        viewModelScope.launch(Dispatchers.Default) { renderLoop() }
        // O sistema fechou o app em segundo plano: a edição está no negativo, gravada a cada passo.
        saved.get<String>("project")?.let { id ->
            if (projects.photo(id).exists()) task(tr(R.string.opening_photo)) { load(id, projects.edit(id) ?: EditState(chance = Chance.random()), saved["clean"] ?: false) }
        }
    }

    // region Foto

    fun open(uri: Uri) = task(tr(R.string.opening_photo)) {
        leave()
        load(projects.create(uri), EditState(chance = Chance.random()), clean = true)
    }

    /** Volta a um negativo guardado, com os ajustes de antes. */
    fun reopen(id: String) = task(tr(R.string.opening_negative)) {
        leave()
        load(id, projects.edit(id) ?: EditState(), projects.list.value.find { it.id == id }?.draft != true)
    }

    private suspend fun load(id: String, edit: EditState, clean: Boolean) {
        val file = projects.photo(id)
        val bitmap = withContext(Dispatchers.IO) { Photos.decode(file, Darkroom.PREVIEW) }
        photoDate = withContext(Dispatchers.IO) { Exporter.photoDate(file) }
        undo.clear(); redo.clear()
        opened = edit
        stats = null
        detected = emptyMap()
        proof.value = null
        original.value = null
        export.value = ExportUi()
        saved["project"] = id
        saved["clean"] = clean
        _ui.update { EditorUi(project = id, photo = file, edit = edit, library = it.library, busy = it.busy, analyzing = true, saved = clean) }
        proxy.value = bitmap
        analyze(bitmap)
    }

    /** Fecha guardando: uma edição sem salvar vira rascunho e aparece no início. */
    fun close() = leave()

    private fun leave() {
        val state = _ui.value
        val id = state.project ?: return
        analysis?.cancel()
        seeking?.cancel()
        autosave?.cancel()
        planning?.cancel()
        // Uma foto que está indo para a galeria continua; só deixa de mandar notícias para a tela.
        val leaving = exporting?.isActive == true
        exporting = null
        saved.remove<String>("project")
        proxy.value = null
        crowd.value = null
        finding?.cancel()
        finder.forget()
        cleaned = null
        proof.value = null
        original.value = null
        undo.clear(); redo.clear()
        _ui.update { EditorUi(library = it.library, busy = it.busy) }
        val known = projects.list.value.find { it.id == id }
        when {
            // Nada a guardar, a não ser que ela esteja a caminho da galeria: aí é a própria exportação que a põe na lista.
            state.edit.isBlank && known?.outputs.isNullOrEmpty() -> if (!leaving) core.finish(tr(R.string.leftover_failed)) { projects.delete(listOf(id)) }
            state.edit != opened -> core.finish(UNSAVED) { core.keep(id, state.edit, !state.saved) }
        }
    }

    // endregion

    // region Render

    private data class Key(val look: Look, val geometry: Geometry, val erased: List<Stroke>, val lights: List<Light>, val chance: Chance, val stage: Stage, val draft: Boolean, val style: Look, val restored: Restored?, val lens: Lens?)

    private fun keyOf(s: EditorUi) = Key(s.edit.look, s.edit.geometry, s.edit.erased, s.edit.lights, s.edit.chance, s.stage, s.dragging, s.edit.style, s.edit.restored, s.edit.lens)

    private suspend fun renderLoop() {
        var mended: Pair<Bitmap, Bitmap>? = null
        var healed: Triple<Bitmap, List<Stroke>, Bitmap>? = null
        var tinted: Triple<Bitmap, Float, Bitmap>? = null
        var painted: Triple<Bitmap, Float, Bitmap>? = null
        var focused: Triple<Bitmap, Lens, Bitmap>? = null
        var framed: Triple<Bitmap, Geometry, People?>? = null
        var lit: Triple<List<Light>, Geometry, LightMap?>? = null
        var full: Source? = null
        var draft: Source? = null
        var done: Triple<Bitmap, Key, People?>? = null
        combine(proxy, _ui.map(::keyOf).distinctUntilChanged(), crowd) { bitmap, _, _ -> bitmap }
            .conflate()
            .collect { bitmap ->
                if (bitmap == null) { mended = null; healed = null; tinted = null; painted = null; focused = null; framed = null; full?.let { renderer.release(it) }; draft?.let { renderer.release(it) }; full = null; draft = null; done = null; thumbs.clear(); return@collect }
                // O aviso pode chegar com a foto nova e a edição da anterior; a edição de agora é sempre a certa.
                val key = keyOf(_ui.value)
                // Mudar o fundo só faz sentido com a pessoa recortada; a pele protegida entra assim que ela é achada.
                val people = (if (key.look.backdrop.mode != BackdropMode.NONE) people(bitmap) else crowd.value?.takeIf { it.first === bitmap }?.second)?.takeIf { it.mask != null || it.skin != null }
                if (people == null && key.look.guardsSkin) seek(bitmap)
                thumbs.shield = if (key.look.lut == null) shielding else key.look.guardsSkin
                if (done?.first === bitmap && done?.second == key && done?.third === people) return@collect
                val geometry = when (key.stage) { Stage.CROP -> Photos.uncropped(key.geometry); Stage.SHEET -> Geometry(); else -> key.geometry }
                try {
                    val path = _ui.value.photo?.path.orEmpty()
                    // Foto antiga: primeiro o conserto, depois o que a pessoa apagou, e por último a cor, que não faz pensar de novo.
                    val aged = key.restored
                    val whole = if (aged?.mend != true) bitmap else mended?.takeIf { it.first === bitmap }?.second ?: run {
                        _ui.update { it.copy(restoring = true) }
                        core.restorer.mend(bitmap, bitmap, path, ::simply).second.also { mended = bitmap to it }
                    }
                    // Apagar: aproveita o que já foi apagado antes e só refaz o traço novo.
                    val before = healed
                    val heals = key.erased.isNotEmpty() && (before == null || before.first !== whole || before.second != key.erased)
                    if (heals) _ui.update { it.copy(healing = true) }
                    val negative = EditState(restored = aged).negative(path)
                    val clear = when {
                        key.erased.isEmpty() -> whole
                        before != null && before.first === whole && before.second == key.erased -> before.third
                        before != null && before.first === whole && key.erased.size > before.second.size && key.erased.subList(0, before.second.size) == before.second ->
                            core.eraser.erase(before.third, before.third, key.erased.drop(before.second.size), negative, before.second, onSimple = ::simply)
                        else -> core.eraser.erase(whole, whole, key.erased, negative, onSimple = ::simply)
                    }
                    healed = if (key.erased.isEmpty()) null else Triple(whole, key.erased, clear)
                    val color = aged?.color ?: 0f
                    val toned = if (color == 0f) clear else tinted?.takeIf { it.first === clear && it.second == color }?.third ?: run {
                        if (aged?.mend != true) _ui.update { it.copy(restoring = true) }
                        core.restorer.tint(clear, bitmap, path, color).also { tinted = Triple(clear, color, it) }
                    }
                    val paint = aged?.paint ?: 0f
                    if (paint == 0f) painted = null // ligar de novo tenta de novo
                    val flat = if (paint == 0f) toned else painted?.takeIf { it.first === toned && it.second == paint }?.third ?: run {
                        _ui.update { it.copy(restoring = true) }
                        // Sem a IA ou sem memória a foto segue sem as cores, com um aviso só.
                        val done = try { core.painter.paint(toned, whole, negative, paint) } catch (e: Painter.Unable) { report(e, tr(R.string.process_failed)); toned }
                        done.also { painted = Triple(toned, paint, it) }
                    }
                    val base = key.lens?.let { lens ->
                        focused?.takeIf { it.first === flat && it.second == lens }?.third ?: run {
                            if (focused == null) _ui.update { it.copy(measuring = true) }
                            darkroom.focus(flat, whole, lens, negative).also { focused = Triple(flat, lens, it) }
                        }
                    } ?: flat.also { focused = null }
                    if (_ui.value.measuring) _ui.update { it.copy(measuring = false) }
                    cleaned = bitmap to base
                    if (heals) _ui.update { it.copy(healing = false, picked = null) }
                    if (_ui.value.restoring) _ui.update { it.copy(restoring = false) }

                    val old = framed
                    if (full == null || old == null || old.first !== base || old.second != geometry || old.third !== people) {
                        full?.let { renderer.release(it) }; draft?.let { renderer.release(it) }
                        draft = null
                        val shown = Photos.transform(base, geometry)
                        val mask = people?.mask?.let { Photos.transform(it, geometry) }
                        val skin = if (people?.skin === people?.mask) mask else people?.skin?.let { Photos.transform(it, geometry) }
                        full = Source(shown, mask, skin)
                        framed = Triple(base, geometry, people)
                        // Numa restauração, comparar é ver a foto como ela chegou; com a lente aberta, é vê-la toda nítida.
                        original.value = if (aged != null) Photos.transform(bitmap, geometry) else if (key.lens != null) Photos.transform(flat, geometry) else shown
                        if (key.stage != Stage.CROP && key.stage != Stage.SHEET) thumbs.show(shown, skin = skin)
                    }
                    val source = if (!key.draft) full!! else draft ?: Source(full!!.bitmap.shrinkTo(DRAFT), full!!.mask, full!!.skin).also { draft = it }
                    val light = lit?.takeIf { it.first == key.lights && it.second == geometry }
                        ?: Triple(key.lights, geometry, LightMap.of(key.lights, bitmap.width, bitmap.height, geometry)).also { lit = it }
                    val rendered = renderer.render(source, key.look, library.stock(key.look, source.skin != null), Tick(key.chance), light.third)
                    val result = if (key.stage == Stage.DEVELOP) darkroom.frame(rendered, key.look, photoDate, key.chance) else rendered
                    if (proxy.value === bitmap) proof.value = Proof(result, key.stage, key.look, key.style)
                    done = Triple(bitmap, key, people)
                    if (source.skin != null && key.look.guardsSkin && library.guards(key.look.lut!!)) hint("pele", tr(R.string.hint_skin))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _ui.update { it.copy(healing = false, restoring = false, measuring = false, picked = null) }
                    report(e, tr(R.string.process_failed))
                }
            }
    }

    private fun simply() = core.say(tr(R.string.erased_simply))

    /** Procura quem está na foto, com aviso na tela: sem isso não há o que mostrar. */
    private suspend fun people(bitmap: Bitmap): People? {
        crowd.value?.let { (photo, people) -> if (photo === bitmap) return people }
        val photo = _ui.value.photo ?: return null
        _ui.update { if (it.person == Person.UNKNOWN) it.copy(person = Person.LOOKING) else it }
        return try { found(bitmap, darkroom.people(photo) { bitmap }) } finally { _ui.update { if (it.person == Person.LOOKING) it.copy(person = Person.UNKNOWN) else it } }
    }

    private fun found(bitmap: Bitmap, people: People): People {
        if (proxy.value !== bitmap) return people
        _ui.update { it.copy(person = if (people.mask == null) Person.NONE else Person.FOUND, skin = people.skin != null) }
        crowd.value = bitmap to people
        return people
    }

    /** O mesmo, em segundo plano: a foto já aparece, e a pele fica protegida um instante depois. */
    private fun seek(bitmap: Bitmap) {
        val photo = _ui.value.photo ?: return
        if (crowd.value?.first === bitmap || seeking?.isActive == true) return
        seeking = viewModelScope.launch(Dispatchers.Default) {
            try { found(bitmap, darkroom.people(photo) { bitmap }) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                core.explain(e, "pele") // sem saber onde há gente, o filme vale para a foto toda
                crowd.value = bitmap to People.NOBODY
            }
        }
    }

    /** Prepara a comparação lado a lado com o enquadramento atual. */
    fun startComparing() {
        val base = original.value ?: return
        viewModelScope.launch { 
            val edit = _ui.value.edit
            val light = proxy.value?.let { LightMap.of(edit.lights, it.width, it.height, edit.geometry) }
            val skin = crowd.value?.takeIf { it.first === proxy.value }?.second?.skin?.let { withContext(Dispatchers.Default) { Photos.transform(it, edit.geometry) } }
            compare.show(base, edit.chance, light, skin)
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
            _ui.update { it.copy(edit = after, dragging = true) }
            return
        }
        val origin = beforeGesture ?: before
        beforeGesture = null
        if (after == origin) { _ui.update { it.copy(dragging = false) }; return }
        undo.addLast(origin)
        if (undo.size > 60) undo.removeFirst()
        redo.clear()
        apply(after)
    }

    private fun apply(state: EditState) {
        saved["clean"] = false
        _ui.update { it.copy(edit = state, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), saved = false, dragging = false) }
        val id = _ui.value.project ?: return
        core.finish(UNSAVED) { core.note(id, state, draft = true) }
        autosave?.cancel()
        autosave = viewModelScope.launch {
            delay(1500)
            core.picture(id, state)
        }
    }

    fun look(commit: Boolean = true, change: (Look) -> Look) = edit(commit) { it.copy(look = change(it.look)) }

    /** A troca de [old] por [new] merece uma fusão? Só quando muda o filme ou a câmera: um ajuste tem de responder na hora. */
    fun fades(old: Proof, new: Proof) = old.stage == Stage.DEVELOP && new.stage == Stage.DEVELOP && old.look != new.look &&
        (old.look.lut != new.look.lut || old.look.lut2 != new.look.lut2 || old.style != new.style)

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

    fun reset() = edit { EditState(chance = it.chance) }

    /** Outro desenho para a poeira, o vazamento, as manchas... sem mexer na quantidade. */
    fun redraw(p: Param) = edit { it.copy(chance = it.chance.turned(p)) }

    /** Encerra um arraste sem mudar o valor atual. */
    fun settle() = edit { it }

    fun show(stage: Stage) = _ui.update { it.copy(stage = stage) }

    fun chooseFilm(film: Film?, variant: Variant? = null) = edit { withFilm(it, film, variant) }

    /** A edição [e] com outro filme na câmera. */
    fun withFilm(e: EditState, film: Film?, variant: Variant? = null): EditState {
        val now = e.look
        // Sem corpo do filme anterior para comparar: o visual veio de uma câmera, ou de uma edição de antes de o filme ter corpo.
        val bare = e.style.lut == now.lut || e.chance.base == 0 && Film.BODY.all { now[it] == it.default }
        val next = now.loaded(film, variant, if (bare) emptyMap() else catalog.body(now))
        // O filme foi escolhido à mão: a câmera ou receita de antes deixa de ser o que está em uso, mesmo que tenha este filme.
        val held = if (film != null && filmOf(now.lut) == film) next.copy(strength = now.strength) else next
        return e.copy(look = held.shielded(now, shielding), style = e.style.copy(lut = null))
    }

    /** Segundo filme da mistura; null desfaz. */
    fun mixWith(film: Film?) = look { it.copy(lut2 = film?.normal?.lut, mix = if (film == null || it.lut2 == null) 0.5f else it.mix) }

    fun backdrop(change: (Backdrop) -> Backdrop, commit: Boolean = true) = look(commit) { it.copy(backdrop = change(it.backdrop)) }

    /**
     * Apaga o que está sob o traço. Os pontos vêm em 0..1 da foto enquadrada e são guardados nas coordenadas da foto
     * original, para continuarem no lugar se o corte mudar depois.
     */
    fun erase(points: List<Offset>, radius: Float) {
        val (fixed, r) = onNegative(points, radius) ?: return
        edit { it.copy(erased = it.erased + Stroke(fixed, r, rebuilt = !Stroke.isSpot(fixed, r))) }
    }

    /** A foto sem o que já foi apagado: um toque no lugar de algo que sumiu não pode achar o que não está mais lá. */
    @Volatile private var cleaned: Pair<Bitmap, Bitmap>? = null
    private val finder = ObjectFinder(core.engine)
    private var finding: Job? = null

    /** Apaga o objeto inteiro que está sob [points], em 0..1 da foto enquadrada. */
    fun eraseObject(points: List<Offset>) {
        if (finding?.isActive == true || _ui.value.healing) return
        val (fixed, _) = onNegative(points, 0f) ?: return
        val photo = proxy.value ?: return
        val seen = cleaned?.takeIf { it.first === photo }?.second ?: photo
        val geometry = _ui.value.edit.geometry
        _ui.update { it.copy(healing = true) }
        finding = viewModelScope.launch {
            var found = false
            try {
                val shape = finder.find(seen, fixed)
                if (proxy.value !== photo) return@launch
                when {
                    shape == null -> core.say(tr(R.string.nothing_there))
                    shape.area > LARGEST_OBJECT -> core.say(tr(R.string.object_too_big))
                    else -> {
                        found = true
                        val picture = withContext(Dispatchers.Default) { Photos.transform(shape.toBitmap(), geometry) }
                        _ui.update { it.copy(picked = picture) }
                        edit { it.copy(erased = it.erased + Stroke(emptyList(), 0.03f, shape, rebuilt = true)) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e, tr(R.string.process_failed))
            } finally {
                // Achado, quem apaga o aviso é a revelação, quando o fundo ficar pronto.
                if (!found) _ui.update { it.copy(healing = false) }
            }
        }
    }

    private fun Silhouette.toBitmap(): Bitmap = toBits().let { bits -> Bitmap.createBitmap(IntArray(w * h) { if (bits[it]) -1 else 0 }, w, h, Bitmap.Config.ARGB_8888) }

    /** Acha as bordas de uma foto de papel e a endireita. Sem certeza, chama [onUnsure] para a pessoa marcar os cantos. */
    fun flatten(onUnsure: () -> Unit) {
        val photo = proxy.value ?: return
        viewModelScope.launch {
            val found = withContext(Dispatchers.Default) { SheetFinder.find(photo) }
            if (proxy.value !== photo) return@launch
            if (found != null && found.trust >= SURE && Geometry.isSheet(found.corners)) sheet(found.corners)
            else { core.say(tr(R.string.sheet_unsure)); onUnsure() }
        }
    }

    /** Os cantos da folha; null volta à foto inteira. O corte recomeça, porque era sobre outro enquadramento. */
    fun sheet(corners: List<Float>?, commit: Boolean = true) = edit(commit) { it.copy(geometry = it.geometry.copy(sheet = corners, straighten = 0f, crop = Crop.FULL)) }

    /** Da foto enquadrada para a original: pontos x, y em sequência e o raio. */
    private fun onNegative(points: List<Offset>, radius: Float): Pair<List<Float>, Float>? {
        val photo = proxy.value ?: return null
        val geometry = _ui.value.edit.geometry
        val (w, h) = Photos.outputSize(photo.width, photo.height, geometry)
        val forward = Photos.matrix(photo.width, photo.height, geometry)
        val back = Matrix().also { forward.invert(it) }
        val flat = FloatArray(points.size * 2) { i -> points[i / 2].let { if (i % 2 == 0) it.x * w else it.y * h } }
        back.mapPoints(flat)
        return flat.mapIndexed { i, v -> v / if (i % 2 == 0) photo.width else photo.height } to back.mapRadius(radius * maxOf(w, h)) / maxOf(photo.width, photo.height)
    }

    /**
     * Mais um instante de luz do ampliador em [at]: [stops] negativo queima, positivo segura. [first] abre uma passada
     * nova; [settle] a encerra. Com o dedo parado a luz se acumula no mesmo ponto. Devolve quanto já há ali.
     */
    fun shine(at: Offset, stops: Float, radius: Float, first: Boolean): Float {
        val photo = proxy.value ?: return 0f
        val (p, r) = onNegative(listOf(at), radius) ?: return 0f
        val now = LightMap.at(_ui.value.edit.lights, p[0], p[1], photo.width, photo.height)
        if (kotlin.math.abs(now + stops) > Light.LIMIT) return now
        edit(commit = false) { e ->
            val open = if (first) null else e.lights.lastOrNull()
            val dabs = open?.dabs.orEmpty()
            val n = dabs.size
            val near = n > 0 && kotlin.math.hypot(dabs[n - 3] - p[0], dabs[n - 2] - p[1]) < r * 0.15f
            val more = if (near) dabs.dropLast(1) + (dabs.last() + stops) else dabs + listOf(p[0], p[1], stops)
            e.copy(lights = (if (open == null) e.lights else e.lights.dropLast(1)) + Light(more, open?.radius ?: r))
        }
        return now + stops
    }

    /** Liga ou desliga a proteção da pele nesta foto. */
    fun guardSkin(on: Boolean) = look { it.with(Param.SKIN, if (on) Look.SHIELD else 0f) }

    /** [film] desvia a cor da pele, e dá para trazê-la de volta. */
    suspend fun spoilsSkin(lut: String): Boolean = withContext(Dispatchers.Default) { library.guards(lut) }

    /** Liga, muda ou, com null, fecha a lente do desfoque por distância. As duas formas de desfocar o fundo não se somam. */
    fun lens(how: Lens?, commit: Boolean = true) = edit(commit) { e ->
        e.copy(lens = how, look = if (how != null && e.look.backdrop.mode == BackdropMode.BLUR) e.look.copy(backdrop = e.look.backdrop.copy(mode = BackdropMode.NONE)) else e.look)
    }

    /** Foca no ponto tocado, de 0 a 1 da foto enquadrada. */
    fun focus(at: Offset) {
        val lens = _ui.value.edit.lens ?: return
        val (p, _) = onNegative(listOf(at), 0f) ?: return
        lens(lens.copy(x = p[0].coerceIn(0f, 1f), y = p[1].coerceIn(0f, 1f)))
    }

    /** Liga, muda ou, com null, desfaz a restauração da foto antiga. */
    fun restore(how: Restored?, commit: Boolean = true) = edit(commit) { it.copy(restored = how) }

    fun clearLight() = edit { it.copy(lights = emptyList()) }

    /** Zera luz, curvas e cores; filme, textura e quadro ficam. */
    fun resetAdjustments() = look { l -> l.copy(values = l.values.filterKeys { it.group != ParamGroup.ADJUST }, grade = Grade()) }

    fun mark(mark: Mark, commit: Boolean = true) = edit(commit) { e ->
        e.copy(marks = if (e.marks.any { it.id == mark.id }) e.marks.map { if (it.id == mark.id) mark else it } else e.marks + mark)
    }

    fun unmark(id: String) = edit { e -> e.copy(marks = e.marks.filter { it.id != id }) }

    /** Aplica uma receita completa (câmera, sugestão ou receita salva), preservando os ajustes da pessoa. */
    fun chooseStyle(style: Look) = edit { withStyle(it, style) }

    /** A edição [e] com outra receita. */
    fun withStyle(e: EditState, style: Look) = e.copy(look = e.look.restyled(e.style, style).let { it.onLens(filmOf(it.lut)) }.shielded(e.look, shielding), style = style)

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
            it.copy(look = (if (film != null) look.loaded(film, null, emptyMap()) else look).shielded(Look(), shielding), style = style)
        }
        hint("surpresa", tr(R.string.hint_auto))
    }

    fun filmOf(lut: String?): Film? = library.filmOf(lut)
    fun nameOf(edit: EditState): String = library.nameOf(edit.look, edit.style)

    // endregion

    // region Sugestões

    private fun analyze(bitmap: Bitmap) {
        analysis?.cancel()
        analysis = viewModelScope.launch(Dispatchers.Default) {
            stats = PhotoStats.of(Photos.pixels(bitmap.shrinkTo(128)))
            refreshSuggestions()
            seek(bitmap)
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
            it.copy(suggestions = recommender.suggest(s, detected, wish, taste = core.taste), scenes = scenes)
        }
    }

    // endregion

    // region Biblioteca

    private fun updateLibrary(change: (LibraryState) -> LibraryState) = library.update(change)

    fun toggleFavorite(id: String) = updateLibrary { it.copy(favorites = if (id in it.favorites) it.favorites - id else it.favorites + id) }

    fun saveRecipe(name: String) {
        updateLibrary { it.copy(recipes = it.recipes + Recipe(UUID.randomUUID().toString(), name.trim().ifEmpty { tr(R.string.my_recipe) }, _ui.value.edit.look)) }
        message(tr(R.string.recipe_saved))
    }

    fun deleteRecipe(recipe: Recipe) = updateLibrary { it.copy(recipes = it.recipes - recipe) }

    fun importLut(uri: Uri, name: String) = task(tr(R.string.importing_filter)) {
        val film = withContext(Dispatchers.IO) { library.importLut(uri, name) }
        updateLibrary { it.copy(customFilms = it.customFilms + film) }
        chooseFilm(film)
        message(tr(R.string.filter_added, name))
    }

    fun copyStyle(uri: Uri) = task(tr(R.string.copying_style)) {
        val photo = proxy.value ?: return@task
        val film = withContext(Dispatchers.Default) {
            val temp = File(getApplication<Application>().cacheDir, "reference")
            val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException(tr(R.string.file_unavailable))
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            val reference = Photos.decode(temp, 160)
            temp.delete()
            val lut = StyleTransfer.build(Photos.pixels(photo.shrinkTo(160)), Photos.pixels(reference))
            val number = _ui.value.library.customFilms.count { it.name.startsWith(tr(R.string.style_number, 0).substringBefore("0")) } + 1
            library.store(lut, tr(R.string.style_number, number))
        }
        updateLibrary { it.copy(customFilms = it.customFilms + film) }
        chooseFilm(film)
        message(tr(R.string.style_copied))
    }

    fun deleteFilm(film: Film) {
        look { l -> l.copy(lut = l.lut.takeIf { it != film.id }, lut2 = l.lut2.takeIf { it != film.id }).let { it.onLens(filmOf(it.lut)) } }
        updateLibrary { it.copy(customFilms = it.customFilms - film, favorites = it.favorites - film.id) }
        library.delete(film)
    }

    // endregion

    // region Exportar

    private var exporting: Job? = null
    private var planning: Job? = null

    /** Dimensões exatas e tamanho aproximado do arquivo, sem processar a foto inteira. */
    fun plan(options: ExportOptions) {
        val state = _ui.value
        val photo = state.photo ?: return
        planning?.cancel()
        planning = viewModelScope.launch(Dispatchers.Default) {
            val size = core.exporter.plannedSize(photo, state.edit, options)
            val growth = core.exporter.roomToGrow(photo, state.edit)
            export.update { it.copy(size = size, growth = growth) }
            delay(120)
            val sample = proof.value?.image ?: return@launch
            val counter = object : java.io.OutputStream() {
                var count = 0L
                override fun write(b: Int) { count++ }
                override fun write(b: ByteArray, off: Int, len: Int) { count += len }
            }
            sample.compress(options.format.codec(), options.quality, counter)
            val scale = size.first.toDouble() * size.second / (sample.width.toDouble() * sample.height)
            export.update { it.copy(bytes = (counter.count * scale).toLong()) }
        }
    }

    fun save(options: ExportOptions) = export { id, photo, edit ->
        val uri = core.exporter.saveToGallery(photo, edit, options) { progress(id, it) }
        finished(id, edit, uri, movie = false)
    }

    fun saveMovie(motion: Motion) = export { id, photo, edit ->
        finished(id, edit, core.exporter.saveMovie(photo, edit, motion) { progress(id, it) }, movie = true)
    }

    fun share(options: ExportOptions, onReady: (Uri) -> Unit) = export { id, photo, edit ->
        val uri = core.exporter.shareable(photo, edit, options) { progress(id, it) }
        core.learn(edit.look, edit.style)
        if (!isOpen(id)) return@export
        export.update { it.copy(running = false) }
        onReady(uri)
    }

    /** A exportação pertence ao negativo de onde saiu, que pode não estar mais na tela quando ela termina. */
    private fun isOpen(id: String) = _ui.value.project == id

    private fun progress(id: String, value: Float) { if (isOpen(id)) export.update { it.copy(progress = value) } }

    private suspend fun finished(id: String, edit: EditState, uri: Uri, movie: Boolean) {
        // A foto já está na galeria: cancelar agora não pode deixar o negativo sem saber disso.
        withContext(NonCancellable) { core.deliver(id, edit, uri) }
        core.learn(edit.look, edit.style)
        if (!isOpen(id)) { core.say(if (movie) tr(R.string.previous_video_saved) else tr(R.string.previous_photo_saved)); return }
        val same = _ui.value.edit == edit
        if (same) autosave?.cancel()
        saved["clean"] = same
        opened = edit
        _ui.update { it.copy(saved = same) }
        export.update { it.copy(running = false, progress = 1f, done = uri, movie = movie) }
    }

    private fun export(block: suspend (String, File, EditState) -> Unit) {
        val state = _ui.value
        val id = state.project ?: return
        val photo = state.photo ?: return
        if (exporting?.isActive == true) return
        export.update { it.copy(running = true, progress = 0f, done = null, error = null) }
        exporting = viewModelScope.launch {
            try {
                block(id, photo, state.edit)
            } catch (e: CancellationException) {
                if (isOpen(id)) export.update { it.copy(running = false) }
                throw e
            } catch (e: Exception) {
                val why = core.explain(e, tr(R.string.save_failed))
                if (isOpen(id)) export.update { it.copy(running = false, error = why) } else core.say(tr(R.string.previous_failed, why))
            }
        }
    }

    fun cancelExport() { exporting?.cancel() }

    fun resetExport() = export.update { it.copy(done = null, error = null, progress = 0f) }

    // endregion

    fun message(text: String) = core.say(text)

    /** Dica que aparece uma vez na vida do app. */
    fun hint(key: String, text: String) { if (core.settings.once(key)) core.say(text) }

    /** [base] com a moldura [style], como sairia desta edição. */
    fun framed(base: Bitmap, style: com.littlerogger.haluvox.model.FrameStyle): Bitmap =
        _ui.value.edit.let { darkroom.frame(base, it.look.copy(frame = style, dateStamp = false), photoDate, it.chance) }

    private fun task(label: String, block: suspend () -> Unit) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = label) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e, tr(R.string.something_wrong))
            } finally {
                _ui.update { it.copy(busy = null) }
            }
        }
    }

    private fun report(e: Exception, fallback: String) = core.say(core.explain(e, fallback))

    companion object {
        /** Lado maior enquanto um controle é arrastado. */
        private const val DRAFT = 900
        private const val SURE = 0.7f
        private const val LARGEST_OBJECT = 0.45f // mais que isto é o céu, a parede, o chão
        private val UNSAVED get() = tr(R.string.edit_unsaved)
    }
}
