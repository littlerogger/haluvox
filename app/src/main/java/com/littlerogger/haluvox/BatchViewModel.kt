package com.littlerogger.haluvox

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.haluvox.data.ExportOptions
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.LibraryState
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.CollageLayout
import com.littlerogger.haluvox.render.Collages
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Print
import com.littlerogger.haluvox.render.Reel
import com.littlerogger.haluvox.render.Sheets
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.render.Tick
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.smart.People
import com.littlerogger.haluvox.smart.PhotoStats
import java.io.IOException
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max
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

/** O que se monta com várias fotos: uma página só, um carrossel ou folhas para imprimir. */
enum class Montage(private val word: Int) {
    COLLAGE(R.string.collage), CAROUSEL(R.string.carousel), PRINT(R.string.print);

    val label get() = tr(word)
}

data class CollageUi(
    val keys: List<String> = emptyList(), val layout: CollageLayout = CollageLayout.GRID, val style: Look = Look(),
    val kind: Montage = Montage.COLLAGE, val reel: Reel = Reel.FLOW, val print: Print = Print.MARGIN,
    val pages: List<Bitmap> = emptyList(),
    /** De que montagem são as páginas na tela, enquanto a nova não fica pronta. */
    val shown: Montage = Montage.COLLAGE,
    /** Nem todas as fotos couberam. */
    val cut: Boolean = false,
    val busy: Boolean = false, val progress: Float = 0f, val saved: List<Uri> = emptyList(),
    /** Nenhuma das fotos abriu. */
    val broken: Boolean = false,
)

/** Várias fotos de uma vez: revelar todas com o mesmo filme ou juntá-las em uma montagem. */
class BatchViewModel(app: Application) : AndroidViewModel(app) {
    private class Item(val key: String, var source: Source, val stats: PhotoStats, val date: LocalDate) {
        val chance = Chance.random()
        /** Quem está na foto, quando já foi procurado; [whole] = com o recorte inteiro, que só a troca de fundo usa. */
        var people: People? = null
        var whole = false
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
                core.say(core.explain(e, tr(R.string.guide_failed)))
            }
            load(keys)
            batch.update { it.copy(loaded = true) }
            batch.map { listOf(it.style, it.master, it.guided, it.balance, it.tweaks) }.distinctUntilChanged().collectLatest { renderBatch() }
        }
    }

    private suspend fun load(guide: String) {
        val edit = core.projects.edit(guide) ?: throw IOException(tr(R.string.guide_gone))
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
            if (items.size == 1) { thumbs.shield = shielding; thumbs.show(picture); thumbs.show(picture, skin = core.darkroom.people(picture).skin ?: continue) }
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
    private val shielding get() = core.settings.state.value.skin

    /** Esta foto com quem está nela, se [look] muda o fundo ou protege a pele: a prévia tem que sair igual à foto salva. */
    private suspend fun Source.showing(look: Look, item: Item): Source {
        val whole = look.backdrop.mode != BackdropMode.NONE
        if (!look.seeksPeople || (if (whole) mask else skin) != null) return this
        val people = searching.withLock {
            item.people?.takeIf { item.whole || !whole } ?: core.darkroom.people(bitmap).let { found ->
                // Um lote pode ter cem fotos: a pele, que é macia, fica guardada bem menor.
                People(found.mask.takeIf { whole }, found.skin?.shrinkTo(SKIN)).also { item.people = it; item.whole = whole }
            }
        }
        if (people.mask == null && people.skin == null) return this
        renderer.release(this)
        return Source(bitmap, people.mask, people.skin)
    }

    private suspend fun develop(source: Source, look: Look, item: Item) =
        core.darkroom.finish(renderer.render(source, look, core.library.stock(look, source.skin != null), Tick(item.chance)), look, emptyList(), item.date, item.chance)

    private fun look(item: Item, state: BatchUi): Look {
        val master = state.master
        val base = when {
            // O visual da guia já vem com a escolha dela sobre a pele.
            state.guided && master != null -> if (!state.balance || item.key == master.key) master.look else item.stats.matching(master.stats, master.look)
            state.balance -> item.stats.autoAdjust(Look()).restyled(Look(), state.style).shielded(Look(), shielding)
            else -> state.style.shielded(Look(), shielding)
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
                // O lote todo é uma escolha só.
                if (good > 0) if (state.guided && state.master != null) core.learn(state.master.look, state.master.style) else core.learn(state.style)
                core.say(if (failed > 0) tr(R.string.batch_partial, good, failed) else many(R.plurals.photos_saved, good))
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
        proofs.clear()
        crowd.clear()
    }

    // endregion

    // region Montagens

    /** Fotos já reveladas para a prévia, para trocar de montagem sem revelar tudo outra vez. */
    private class Proof(val look: Look, val photo: Bitmap)
    private val proofs = HashMap<String, Proof>()
    private val crowd = HashMap<String, People>()

    fun startCollage(keys: List<String>) {
        if (collage.value.keys == keys) return
        proofs.clear()
        crowd.clear()
        val layout = CollageLayout.entries.firstOrNull { keys.size in it.min..it.max && it != CollageLayout.CONTACT } ?: CollageLayout.CONTACT
        collage.value = CollageUi(keys, layout)
        viewModelScope.launch {
            val first = keys.firstNotNullOfOrNull { core.gallery.picture(Uri.parse(it), PROOF) } ?: return@launch
            thumbs.shield = shielding
            thumbs.show(first)
            thumbs.show(first, skin = core.darkroom.people(first).skin ?: return@launch)
        }
        compose()
    }

    fun changeCollage(change: (CollageUi) -> CollageUi) {
        if (collage.value.busy) return
        collage.update { change(it).copy(saved = emptyList()) }
        compose()
    }

    private fun compose() {
        work?.cancel()
        work = viewModelScope.launch(Dispatchers.Default) {
            delay(60)
            try {
                val state = collage.value
                val made = build(state, false) { _, _ -> }
                collage.update { it.copy(pages = made.pages, shown = state.kind, cut = made.cut, broken = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.say(core.explain(e, UNBUILT))
                collage.update { it.copy(pages = emptyList(), broken = true) }
            }
        }
    }

    private class Built(val pages: List<Bitmap>, val cut: Boolean = false)

    /**
     * Monta as páginas, cada foto só com a resolução que ocupa nelas. Na versão final ([full]) uma página fica pronta e já sai
     * por [onPage], sem esperar as outras na memória; na prévia todas voltam juntas. A última página sai antes: a galeria mostra
     * primeiro o que é mais novo, e assim a página 1 aparece na frente na hora de escolher o que postar.
     */
    private suspend fun build(state: CollageUi, full: Boolean, onPage: suspend (Bitmap, Int) -> Unit): Built {
        val look = state.style.shielded(Look(), shielding)
        if (state.kind == Montage.COLLAGE) {
            val side = if (full) 3600 else 1400
            val each = (side / ceil(sqrt(state.keys.size.coerceAtLeast(1).toDouble())) * 1.2).toInt().coerceIn(200, 2400)
            val photos = state.keys.mapNotNull { photo(it, look, if (full) each else PROOF, full) }
            if (photos.isEmpty()) throw IOException(tr(R.string.none_opened))
            val page = Collages.render(state.layout, photos, side)
            if (full) onPage(page, 1)
            return Built(if (full) emptyList() else listOf(page))
        }
        // As fotos que não abrem ficam de fora antes de a tira ser medida.
        val ratios = state.keys.mapNotNull { key -> (proofs[key]?.photo ?: core.gallery.picture(Uri.parse(key), PROOF))?.let { key to it.width / it.height.toFloat() } }
        if (ratios.isEmpty()) throw IOException(tr(R.string.none_opened))
        val shapes = ratios.map { it.second }
        val sheets = if (state.kind == Montage.CAROUSEL) Sheets.carousel(shapes, state.reel) else Sheets.print(shapes, state.print)
        val pages = ArrayList<Bitmap>()
        var near = emptyMap<Int, Bitmap>()
        for (sheet in if (full) sheets.asReversed() else sheets) {
            val wide = if (state.kind == Montage.CAROUSEL) Sheets.SLIDE else if (sheet.width > sheet.height) Sheets.PAPER * 3 / 2 else Sheets.PAPER
            // Uma foto cortada entre duas páginas serve para as duas.
            near = sheet.spots.groupBy { it.photo }.mapNotNull { (i, spots) ->
                val side = if (full) spots.maxOf { sheet.side(it, shapes[i], wide) } else PROOF
                (near[i]?.takeIf { !full || max(it.width, it.height) >= side } ?: photo(ratios[i].first, look, side, full))?.let { i to it }
            }.toMap()
            val page = sheet.draw(near, if (full) wide else wide / 2)
            if (full) { onPage(page, sheets.size); page.recycle() } else pages += page
        }
        return Built(pages, cut = sheets.flatMap { s -> s.spots.map { it.photo } }.toSet().size < shapes.size)
    }

    private suspend fun photo(key: String, look: Look, side: Int, full: Boolean): Bitmap? {
        if (!full) proofs[key]?.takeIf { it.look == look }?.let { return it.photo }
        val photo = core.gallery.picture(Uri.parse(key), side) ?: return null
        if (look == Look()) return photo.also { if (!full) proofs[key] = Proof(look, it) }
        val people = if (!look.seeksPeople) null else crowd[key] ?: core.darkroom.people(photo.shrinkTo(PROOF)).also { crowd[key] = it }
        val source = Source(photo, people?.mask.takeIf { look.backdrop.mode != BackdropMode.NONE }, people?.skin)
        // O grão e a poeira são os mesmos na prévia e no arquivo.
        val tick = Tick(Chance(1 + key.hashCode().mod(8999)))
        return try { renderer.render(source, look, core.library.stock(look, source.skin != null), tick) } finally { renderer.release(source) }
            .also { if (!full) proofs[key] = Proof(look, it) }
    }

    fun saveCollage(onReady: ((List<Uri>) -> Unit)? = null) {
        if (collage.value.busy) return
        collage.update { it.copy(busy = true, progress = 0f) }
        viewModelScope.launch {
            try {
                val state = collage.value
                val chosen = core.settings.state.value.export
                // O Instagram e as lojas de impressão querem JPG.
                val options = if (state.kind == Montage.COLLAGE) chosen else ExportOptions(quality = 96)
                val dpi = if (state.kind == Montage.PRINT) Sheets.DPI else null
                val out = ArrayList<Uri>()
                withContext(Dispatchers.Default) {
                    build(state, true) { page, total ->
                        out += if (onReady != null) core.exporter.shareable(page, options, dpi) else core.exporter.saveToGallery(page, options, dpi)
                        collage.update { it.copy(progress = out.size / total.toFloat()) }
                    }
                }
                out.reverse()
                core.learn(state.style)
                if (onReady != null) onReady(out)
                else {
                    collage.update { it.copy(saved = out) }
                    core.say(if (state.kind == Montage.COLLAGE) tr(R.string.collage_saved) else many(R.plurals.pages_saved, out.size))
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
        /** Lado maior das fotos na prévia de uma montagem. */
        const val PROOF = 700
        /** Lado maior da máscara de pele que fica guardada com cada foto do lote. */
        const val SKIN = 256
        val UNBUILT get() = tr(R.string.collage_failed)
    }
}
