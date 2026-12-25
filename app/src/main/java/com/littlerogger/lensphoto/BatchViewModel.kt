package com.littlerogger.lensphoto

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.lensphoto.data.Exporter
import com.littlerogger.lensphoto.data.LibraryState
import com.littlerogger.lensphoto.model.BackdropMode
import com.littlerogger.lensphoto.model.Chance
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.render.CollageLayout
import com.littlerogger.lensphoto.render.Collages
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.Source
import com.littlerogger.lensphoto.render.ThumbLab
import com.littlerogger.lensphoto.render.Tick
import com.littlerogger.lensphoto.render.shrinkTo
import com.littlerogger.lensphoto.smart.PhotoStats
import java.io.IOException
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Correção de uma foto só, por cima do visual comum: luz (Exposição) e cor (Temperatura). */
data class Tweak(val light: Float = 0f, val color: Float = 0f)

/** Foto pronta que as outras acompanham. [key] é a dela no lote; null se veio de um negativo já guardado. */
class Master(val key: String?, val look: Look, val style: Look, val stats: PhotoStats, val thumb: Bitmap?)

data class BatchUi(
    val keys: List<String> = emptyList(),
    val pictures: Map<String, Bitmap> = emptyMap(),
    val style: Look = Look(),
    val master: Master? = null,
    /** O visual vem da foto-guia, e não de [style]. */
    val guided: Boolean = false,
    /** Corrige a luz de cada foto antes do filme; com guia, aproxima da luz dela. */
    val balance: Boolean = true,
    val tweaks: Map<String, Tweak> = emptyMap(),
    /** Todas as fotos que abrem já estão aqui. */
    val loaded: Boolean = false,
    val done: Int = 0,
    val running: Boolean = false,
    val finished: Boolean = false,
)

data class CollageUi(
    val keys: List<String> = emptyList(), val layout: CollageLayout = CollageLayout.GRID, val style: Look = Look(),
    val page: Bitmap? = null, val busy: Boolean = false, val saved: Uri? = null,
    /** Nenhuma das fotos abriu. */
    val broken: Boolean = false,
)

/** Várias fotos de uma vez: revelar todas com o mesmo filme ou montar uma colagem. */
class BatchViewModel(app: Application) : AndroidViewModel(app) {
    private class Item(val key: String, var source: Source, val stats: PhotoStats, val date: LocalDate) {
        val chance = Chance.random()
        /** Quem está na foto; só é procurado quando o visual muda o fundo. */
        var person: Bitmap? = null
        var searched = false
        /** Último visual aplicado: evita refazer o que não mudou. */
        var shown: Look? = null
    }

    private val core = app as Haluvox
    private val renderer = core.renderer
    val catalog: FilmCatalog get() = core.library.catalog
    val library: StateFlow<LibraryState> = core.library.state
    val thumbs = ThumbLab(core.renderer, core.library)
    val batch = MutableStateFlow(BatchUi())
    val collage = MutableStateFlow(CollageUi())
    private var items: List<Item> = emptyList()
    private var work: Job? = null
    private var saving: Job? = null
    private var started: String? = null

    // region Lote

    /** [guide] é um negativo já editado que as fotos devem acompanhar. */
    fun startBatch(keys: List<String>, guide: String? = null) {
        if (batch.value.keys == keys && batch.value.pictures.isNotEmpty() && guide == started) return
        started = guide
        batch.value = BatchUi(keys)
        work?.cancel()
        work = viewModelScope.launch(Dispatchers.Default) {
            try {
                guide?.let { load(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.say(core.explain(e, "Não foi possível abrir a foto guia"))
            }
            load(keys)
            batch.update { it.copy(loaded = true) }
            batch.map { listOf(it.style, it.master, it.guided, it.balance, it.tweaks) }.distinctUntilChanged().collectLatest { renderBatch() }
        }
    }

    private suspend fun load(guide: String) {
        val edit = core.projects.edit(guide) ?: throw IOException("A foto guia não está mais nos negativos")
        val stats = withContext(Dispatchers.IO) { PhotoStats.of(Photos.pixels(Photos.decode(core.projects.photo(guide), 128))) }
        val thumb = core.projects.list.value.find { it.id == guide }?.let { core.projects.thumb(it) }
        batch.update { it.copy(master = Master(null, edit.look, edit.style, stats, thumb), guided = true) }
    }

    private suspend fun load(keys: List<String>) {
        items.forEach { renderer.release(it.source) }
        items = emptyList()
        for (key in keys) {
            val uri = Uri.parse(key)
            val picture = core.gallery.picture(uri, 520) ?: continue
            val date = withContext(Dispatchers.IO) { Exporter.photoDate(core, uri) }
            items = items + Item(key, Source(picture), PhotoStats.of(Photos.pixels(picture.shrinkTo(128))), date)
            batch.update { it.copy(pictures = it.pictures + (key to picture)) }
            if (items.size == 1) thumbs.show(picture)
        }
    }

    private fun change(block: (BatchUi) -> BatchUi) { if (!batch.value.running) batch.update { block(it).copy(finished = false) } }

    fun style(style: Look) = change { it.copy(style = style, guided = false) }
    fun balance(on: Boolean) = change { it.copy(balance = on) }
    fun follow() = change { it.copy(guided = it.master != null) }
    fun tweak(key: String, tweak: Tweak) = change { it.copy(tweaks = if (tweak == Tweak()) it.tweaks - key else it.tweaks + (key to tweak)) }

    /** A foto [key], como está agora, vira a guia. As que já foram corrigidas à mão ficam como estão. */
    fun lead(key: String) {
        val item = items.find { it.key == key } ?: return
        change { now ->
            val master = Master(key, look(item, now), if (now.guided) now.master!!.style else core.library.recipeOf(now.style), item.stats, now.pictures[key])
            val next = now.copy(master = master, guided = true, tweaks = emptyMap())
            next.copy(tweaks = now.tweaks.keys.filter { it != key }.mapNotNull { k -> items.find { it.key == k } }.associate { other ->
                val before = look(other, now)
                val after = look(other, next)
                other.key to Tweak(before[Param.EXPOSURE] - after[Param.EXPOSURE], before[Param.TEMPERATURE] - after[Param.TEMPERATURE])
            })
        }
    }

    private suspend fun renderBatch() {
        for (item in items) {
            val look = look(item, batch.value)
            if (look == item.shown) continue
            try {
                val rendered = develop(item.source.showing(look, item).also { item.source = it }, look, item)
                batch.update { it.copy(pictures = it.pictures + (item.key to rendered)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.explain(e, "prévia do lote") // as outras fotos seguem
            }
            item.shown = look
        }
    }

    private val searching = Mutex()

    /** Esta foto com a máscara da pessoa, se [look] muda o fundo: a prévia tem que sair igual à foto salva. */
    private suspend fun Source.showing(look: Look, item: Item): Source {
        if (mask != null || look.backdrop.mode == BackdropMode.NONE) return this
        val person = searching.withLock {
            if (!item.searched) { item.person = core.darkroom.person(bitmap); item.searched = true }
            item.person
        } ?: return this
        renderer.release(this)
        return Source(bitmap, person)
    }

    private suspend fun develop(source: Source, look: Look, item: Item) =
        core.darkroom.finish(renderer.render(source, look, core.library.stock(look), Tick(item.chance)), look, emptyList(), item.date, item.chance)

    private fun look(item: Item, state: BatchUi): Look {
        val master = state.master
        val base = when {
            state.guided && master != null -> if (!state.balance || item.key == master.key) master.look else item.stats.matching(master.stats, master.look)
            state.balance -> item.stats.autoAdjust(Look()).restyled(Look(), state.style)
            else -> state.style
        }
        val t = state.tweaks[item.key] ?: return base
        fun Look.plus(p: Param, v: Float) = with(p, (Math.round((this[p] + v) * 1000) / 1000f).coerceIn(p.min, 1f))
        return base.plus(Param.EXPOSURE, t.light).plus(Param.TEMPERATURE, t.color)
    }

    /** Foto aberta sozinha para corrigir, em tamanho de tela. */
    private val open = MutableStateFlow<String?>(null)
    val print = MutableStateFlow<Pair<String, Bitmap>?>(null)
    private var printing: Job? = null

    fun view(key: String?) {
        open.value = key
        if (printing?.isActive == true) return
        printing = viewModelScope.launch(Dispatchers.Default) {
            var held: Pair<String, Source>? = null
            var shown: Look? = null
            // Sem cancelar no meio: enquanto a régua anda, cada foto que fica pronta aparece.
            combine(open, batch) { k, state -> k to state }.conflate().collect { (k, state) ->
                if (held != null && held?.first != k) { held?.let { renderer.release(it.second) }; held = null; shown = null }
                val item = items.find { it.key == k }
                if (k == null || item == null) return@collect
                val look = look(item, state)
                if (look == shown) return@collect
                try {
                    val source = (held?.second ?: Source(core.gallery.picture(Uri.parse(k), PRINT) ?: return@collect)).showing(look, item)
                    held = k to source
                    print.value = k to develop(source, look, item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    core.explain(e, "foto do lote") // fica a versão menor, que já está na tela
                }
                shown = look
            }
        }
    }

    fun saveBatch() {
        if (batch.value.running) return
        batch.update { it.copy(running = true, done = 0) }
        saving = viewModelScope.launch {
            try {
                val state = batch.first { it.loaded } // quem toca em Salvar logo ao entrar também leva todas
                var failed = state.keys.size - items.size
                for (item in items) {
                    var unsaved: String? = null
                    try {
                        val id = core.projects.create(Uri.parse(item.key))
                        unsaved = id
                        val style = if (state.guided && state.master != null) state.master.style else core.library.recipeOf(state.style)
                        val edit = EditState(look(item, state), style = style, chance = item.chance)
                        val uri = core.exporter.saveToGallery(core.projects.photo(id), edit, core.settings.state.value.export)
                        unsaved = null
                        withContext(NonCancellable) { core.deliver(id, edit, uri) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        core.explain(e, "lote")
                        failed++
                    } finally {
                        // Parou ou falhou antes de salvar: a cópia não fica ocupando espaço.
                        unsaved?.let { id -> withContext(NonCancellable) { core.projects.delete(listOf(id)) } }
                    }
                    batch.update { it.copy(done = it.done + 1) }
                }
                batch.update { it.copy(finished = true) }
                val good = state.keys.size - failed
                core.say(if (failed > 0) "$good salvas, $failed não abriram" else if (good == 1) "1 foto salva na galeria" else "$good fotos salvas na galeria")
            } finally {
                batch.update { it.copy(running = false) }
            }
        }
    }

    fun cancelBatch() { saving?.cancel() }
    fun message(text: String) = core.say(text)

    fun leave() {
        work?.cancel()
        saving?.cancel()
        printing?.cancel()
        open.value = null
        print.value = null
        batch.value = BatchUi()
        collage.value = CollageUi()
    }

    // endregion

    // region Colagem

    fun startCollage(keys: List<String>) {
        if (collage.value.keys == keys) return
        val layout = CollageLayout.entries.firstOrNull { keys.size in it.min..it.max && it != CollageLayout.CONTACT } ?: CollageLayout.CONTACT
        collage.value = CollageUi(keys, layout)
        viewModelScope.launch { keys.firstOrNull()?.let { core.gallery.picture(Uri.parse(it), 400) }?.let { thumbs.show(it) } }
        compose()
    }

    fun changeCollage(change: (CollageUi) -> CollageUi) {
        collage.update { change(it).copy(saved = null) }
        compose()
    }

    private fun compose() {
        work?.cancel()
        work = viewModelScope.launch(Dispatchers.Default) {
            delay(60)
            try {
                val page = build(collage.value, 1400)
                collage.update { it.copy(page = page, broken = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.say(core.explain(e, UNBUILT))
                collage.update { it.copy(page = null, broken = true) }
            }
        }
    }

    /** Cada foto entra só com a resolução que ocupa na página. */
    private suspend fun build(state: CollageUi, side: Int): Bitmap {
        val each = (side / ceil(sqrt(state.keys.size.coerceAtLeast(1).toDouble())) * 1.2).toInt().coerceIn(200, 2400)
        val photos = state.keys.mapNotNull { key ->
            val photo = core.gallery.picture(Uri.parse(key), each) ?: return@mapNotNull null
            if (state.style == Look()) return@mapNotNull photo
            val source = Source(photo)
            try { renderer.render(source, state.style, core.library.stock(state.style), Tick(Chance(1 + key.hashCode().mod(8999)))) } finally { renderer.release(source) }
        }
        if (photos.isEmpty()) throw IOException("Nenhuma das fotos pôde ser aberta")
        return Collages.render(state.layout, photos, side)
    }

    fun saveCollage(onReady: ((Uri) -> Unit)? = null) {
        if (collage.value.busy) return
        collage.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val options = core.settings.state.value.export
                val page = withContext(Dispatchers.Default) { build(collage.value, 3600) }
                if (onReady != null) onReady(core.exporter.shareable(page, options))
                else {
                    val uri = core.exporter.saveToGallery(page, options)
                    collage.update { it.copy(saved = uri) }
                    core.say("Colagem salva na galeria")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.say(core.explain(e, UNBUILT))
            } finally {
                collage.update { it.copy(busy = false) }
            }
        }
    }

    // endregion

    private companion object {
        /** Lado maior da foto aberta sozinha. */
        const val PRINT = 1400
        const val UNBUILT = "Não foi possível montar a colagem"
    }
}
