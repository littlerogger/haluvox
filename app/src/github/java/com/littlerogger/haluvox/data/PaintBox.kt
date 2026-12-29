package com.littlerogger.haluvox.data

import android.net.ConnectivityManager
import com.littlerogger.haluvox.BuildConfig
import com.littlerogger.haluvox.Haluvox
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.smart.Brain
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Traz a IA de colorir da página do Haluvox no GitHub, uma vez só e quando a pessoa pede. */
class PaintBox(private val app: Haluvox) {
    val supported get() = true
    val megabytes get() = (SIZE / 1_000_000).toInt()
    /** A pessoa pagaria por estes dados? */
    val metered get() = app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = app.engine.outside(Brain.PAINT)
    private var fetching: Job? = null
    private val ui = MutableStateFlow(PaintBoxState(ready = file.length() == SIZE))
    val state: StateFlow<PaintBoxState> = ui

    init { File(file.parentFile, "colorir.tflite").delete() } // a primeira IA de colorir, que só saiu num teste

    fun fetch() {
        if (ui.value.ready || fetching?.isActive == true) return
        fetching = scope.launch {
            ui.update { it.copy(progress = 0f) }
            try {
                withContext(Dispatchers.IO) { bring() }
                ui.update { it.copy(ready = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.say(app.explain(e, tr(R.string.paint_failed)))
            } finally {
                ui.update { it.copy(progress = null) }
            }
        }
    }

    private suspend fun bring() {
        val part = File(file.path + ".part") // o pedaço que já veio fica para a próxima tentativa
        file.parentFile?.mkdirs()
        if (file.parentFile!!.usableSpace < SIZE - part.length() + SPARE) throw IOException(tr(R.string.phone_full))
        try {
            Download(::connect, ::answer).fetch(BuildConfig.EXTRAS + NAME, part, SIZE, SHA256) { percent -> ui.update { it.copy(progress = percent / 100f) } }
        } catch (e: Download.NoAnswer) {
            throw IOException(tr(R.string.github_silent), e)
        } catch (e: Download.Cut) {
            throw IOException(tr(R.string.download_cut), e)
        }
        if (!part.renameTo(file)) throw IOException(tr(R.string.paint_failed))
    }

    fun stop() { fetching?.cancel() }

    fun remove() {
        scope.launch {
            app.engine.rest() // o arquivo pode estar aberto
            withContext(Dispatchers.IO) { file.delete(); File(file.path + ".part").delete() }
            ui.update { it.copy(ready = false) }
        }
    }

    private companion object {
        const val NAME = "colorir.tflite"
        const val SIZE = 64_192_176L
        const val SHA256 = "584f179529c36bf801bb0be0c45fb27fd096b7a13a7a732e483e4fb3dd2b2838"
        const val SPARE = 50L * 1024 * 1024
    }
}
