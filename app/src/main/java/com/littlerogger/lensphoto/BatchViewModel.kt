package com.littlerogger.lensphoto

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.lensphoto.data.LibraryState
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.render.CollageLayout
import com.littlerogger.lensphoto.render.Collages
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.Source
import com.littlerogger.lensphoto.render.ThumbLab
import com.littlerogger.lensphoto.render.shrinkTo
import com.littlerogger.lensphoto.smart.PhotoStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.sqrt

data class BatchUi(
    val keys: List<String> = emptyList(),
    val pictures: Map<String, Bitmap> = emptyMap(),
    val style: Look = Look(),
    /** Corrige a luz de cada foto antes do filme. */
    val balance: Boolean = true,
    val done: Int = 0,
    val running: Boolean = false,
    val finished: Boolean = false,
)

data class CollageUi(
    val keys: List<String> = emptyList(), val layout: CollageLayout = CollageLayout.GRID, val style: Look = Look(),
    val page: Bitmap? = null, val busy: Boolean = false, val saved: Uri? = null,
)

/** Várias fotos de uma vez: revelar todas com o mesmo filme ou montar uma colagem. */
class BatchViewModel(app: Application) : AndroidViewModel(app) {
    private class Item(val key: String, val source: Source, val stats: PhotoStats)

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

    // region Lote

    fun startBatch(keys: List<String>) {
        if (batch.value.keys == keys && batch.value.pictures.isNotEmpty()) return
        batch.value = BatchUi(keys)
        work?.cancel()
        work = viewModelScope.launch(Dispatchers.Default) {
            load(keys)
            renderBatch()
        }
    }

    private suspend fun load(keys: List<String>) {
        items.forEach { renderer.release(it.source) }
        items = emptyList()
        for (key in keys) {
            val picture = core.gallery.picture(Uri.parse(key), 520) ?: continue
            items = items + Item(key, Source(picture), PhotoStats.of(Photos.pixels(picture.shrinkTo(128))))
            batch.update { it.copy(pictures = it.pictures + (key to picture)) }
            if (items.size == 1) thumbs.show(picture)
        }
    }

    fun styleBatch(style: Look = batch.value.style, balance: Boolean = batch.value.balance) {
        if (batch.value.running) return
        batch.update { it.copy(style = style, balance = balance, finished = false) }
        val loading = work
        work = viewModelScope.launch(Dispatchers.Default) { loading?.join(); renderBatch() }
    }

    private suspend fun renderBatch() {
        for (item in items) {
            val state = batch.value
            val look = look(item.stats, state)
            val rendered = core.darkroom.finish(renderer.render(item.source, look, core.library.stock(look)), look, emptyList(), java.time.LocalDate.now())
            batch.update { it.copy(pictures = it.pictures + (item.key to rendered)) }
        }
    }

    private fun look(stats: PhotoStats, state: BatchUi) = if (state.balance) stats.autoAdjust(Look()).restyled(Look(), state.style) else state.style

    fun saveBatch() {
        if (batch.value.running) return
        val state = batch.value
        batch.update { it.copy(running = true, done = 0) }
        saving = viewModelScope.launch {
            var failed = 0
            try {
                for (item in items) {
                    try {
                        val id = core.projects.create(Uri.parse(item.key))
                        val edit = EditState(look(item.stats, state), style = state.style)
                        val uri = core.exporter.saveToGallery(core.projects.photo(id), edit, core.settings.state.value.export)
                        core.keep(id, edit, draft = false, output = uri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        core.explain(e, "lote")
                        failed++
                    }
                    batch.update { it.copy(done = it.done + 1) }
                }
                batch.update { it.copy(finished = true) }
                val good = items.size - failed
                core.say(if (failed == 0) "$good fotos salvas na galeria" else "$good salvas, $failed não abriram")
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
        batch.value = BatchUi()
        collage.value = CollageUi()
    }

    // endregion

    // region Colagem

    fun startCollage(keys: List<String>) {
        if (collage.value.keys == keys) return
        val layout = CollageLayout.entries.firstOrNull { keys.size in it.min..it.max && it != CollageLayout.CONTACT } ?: CollageLayout.CONTACT
        collage.value = CollageUi(keys, layout)
        viewModelScope.launch { core.gallery.picture(Uri.parse(keys.first()), 400)?.let { thumbs.show(it) } }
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
            val page = build(collage.value, 1400)
            collage.update { it.copy(page = page) }
        }
    }

    /** Cada foto entra só com a resolução que ocupa na página. */
    private suspend fun build(state: CollageUi, side: Int): Bitmap {
        val each = (side / ceil(sqrt(state.keys.size.toDouble())) * 1.2).toInt().coerceIn(200, 2400)
        val photos = state.keys.mapNotNull { key ->
            val photo = core.gallery.picture(Uri.parse(key), each) ?: return@mapNotNull null
            if (state.style == Look()) return@mapNotNull photo
            val source = Source(photo)
            try { renderer.render(source, state.style, core.library.stock(state.style)) } finally { renderer.release(source) }
        }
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
                core.say(core.explain(e, "Não foi possível montar a colagem"))
            } finally {
                collage.update { it.copy(busy = false) }
            }
        }
    }

    // endregion
}
