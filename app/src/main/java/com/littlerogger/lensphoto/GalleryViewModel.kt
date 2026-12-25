package com.littlerogger.lensphoto

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.lensphoto.data.Album
import com.littlerogger.lensphoto.data.Gallery
import com.littlerogger.lensphoto.data.GalleryAccess
import com.littlerogger.lensphoto.data.GalleryPhoto
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

data class GalleryUi(
    val access: GalleryAccess = GalleryAccess.NONE,
    val loading: Boolean = true,
    val photos: List<GalleryPhoto> = emptyList(),
    val albums: List<Album> = emptyList(),
)

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    val gallery = Gallery(app)
    private val _ui = MutableStateFlow(GalleryUi(access = gallery.access()))
    val ui: StateFlow<GalleryUi> = _ui
    private var watching: Job? = null

    /** A permissão pode mudar fora do app, então é conferida toda vez que a tela volta. */
    fun refresh() {
        val access = gallery.access()
        _ui.value = _ui.value.copy(access = access)
        watching?.cancel()
        if (access == GalleryAccess.NONE) return
        watching = viewModelScope.launch {
            gallery.changes().onStart { emit(Unit) }.collect {
                val photos = gallery.photos()
                _ui.value = GalleryUi(access, loading = false, photos, Gallery.albums(photos))
                delay(500) // várias mudanças seguidas viram uma leitura só
            }
        }
    }
}
