package com.littlerogger.lensphoto

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.lensphoto.data.Album
import com.littlerogger.lensphoto.data.Gallery
import com.littlerogger.lensphoto.data.GalleryAccess
import com.littlerogger.lensphoto.data.GalleryPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GalleryUi(
    val access: GalleryAccess = GalleryAccess.NONE,
    val loading: Boolean = true,
    val photos: List<GalleryPhoto> = emptyList(),
    val albums: List<Album> = emptyList(),
    /** Tela do sistema que precisa confirmar a exclusão. */
    val consent: IntentSender? = null,
)

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app as Haluvox
    val gallery = core.gallery
    val projects = core.projects
    val settings = core.settings
    private val _ui = MutableStateFlow(GalleryUi(access = gallery.access()))
    val ui: StateFlow<GalleryUi> = _ui
    private var watching: Job? = null
    private var deleting: List<Uri> = emptyList()

    /** A permissão pode mudar fora do app, então é conferida toda vez que a tela volta. */
    fun refresh() {
        val access = gallery.access()
        _ui.update { it.copy(access = access) }
        watching?.cancel()
        if (access == GalleryAccess.NONE) return
        watching = viewModelScope.launch {
            gallery.changes().collect {
                val photos = gallery.photos()
                _ui.update { it.copy(access = access, loading = false, photos = photos, albums = Gallery.albums(photos)) }
                delay(500) // várias mudanças seguidas viram uma leitura só
            }
        }
    }

    fun toggleFavorite(key: String) = settings.update { it.copy(favorites = if (key in it.favorites) it.favorites - key else it.favorites + key) }

    fun favorite(keys: Collection<String>, on: Boolean) = settings.update { it.copy(favorites = if (on) it.favorites + keys else it.favorites - keys.toSet()) }

    fun delete(photos: List<GalleryPhoto>) {
        deleting = photos.map { it.uri }
        proceed()
    }

    /** A tela do sistema que falta mostrar. Sai daqui ao ser entregue: girar o celular não pode abri-la duas vezes. */
    fun takeConsent(): IntentSender? = _ui.value.consent?.also { _ui.update { it.copy(consent = null) } }

    /** Resposta da tela do sistema. No Android 11 em diante ela mesma apaga; no 10, só dá licença. */
    fun answered(yes: Boolean) {
        if (!yes) { deleting = emptyList(); return }
        if (android.os.Build.VERSION.SDK_INT >= 30) done() else proceed()
    }

    private fun proceed() {
        viewModelScope.launch {
            try {
                val consent = gallery.delete(deleting)
                if (consent == null) done() else _ui.update { it.copy(consent = consent) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deleting = emptyList()
                core.say(core.explain(e, "Não foi possível apagar"))
            }
        }
    }

    private fun done() {
        val n = deleting.size
        if (n == 0) { refresh(); return } // o app foi fechado com a tela do sistema aberta
        favorite(deleting.map { it.toString() }, on = false)
        deleting = emptyList()
        core.say(if (n == 1) "Foto apagada" else "$n fotos apagadas")
        refresh()
    }
}
