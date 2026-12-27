package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.util.LruCache
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Miniaturas de uma mesma cena em vários filmes. [version] muda quando a cena muda. */
class ThumbLab(private val renderer: GlRenderer, private val library: Library, private val side: Int = 180, private val square: Boolean = true) {
    private val done = LruCache<Look, Bitmap>(if (square) 160 else 24)
    private val turn = Mutex()
    @Volatile private var scene: Source? = null
    private var tick = Tick.STILL
    private var light: LightMap? = null
    /** Os filmes da tira aparecem como vão entrar na foto: com a pele protegida ou não. */
    @Volatile var shield = false
        set(on) { if (field != on) { field = on; current.update { it + 1 } } }
    private val current = MutableStateFlow(0)
    val version: StateFlow<Int> = current
    val isEmpty get() = scene == null

    /** [chance] põe os defeitos no mesmo lugar da foto que está sendo editada; [skin] diz onde há pele nela. */
    suspend fun show(photo: Bitmap, chance: Chance = Chance(), light: LightMap? = null, skin: Bitmap? = null) = withContext(Dispatchers.Default) {
        turn.withLock {
            fun part(of: Bitmap) = if (!square) of else minOf(of.width, of.height).let { s -> Bitmap.createBitmap(of, (of.width - s) / 2, (of.height - s) / 3, s, s) }
            val old = scene
            scene = Source(part(photo).shrinkTo(side), skin = skin?.let { part(it).shrinkTo(side) })
            tick = Tick(chance)
            this@ThumbLab.light = light
            done.evictAll()
            current.update { it + 1 }
            old?.let { renderer.release(it) }
        }
    }

    /** A foto foi fechada: a próxima não pode aparecer com as miniaturas desta. */
    suspend fun clear() = turn.withLock {
        val old = scene ?: return@withLock
        scene = null
        done.evictAll()
        current.update { it + 1 }
        renderer.release(old)
    }

    suspend fun get(style: Look): Bitmap? = withContext(Dispatchers.Default) {
        val look = if (shield) style.shielded(Look(), true) else style
        done.get(look)?.let { return@withContext it }
        val source = scene ?: return@withContext null
        try {
            renderer.render(source, look, library.stock(look, source.skin != null), tick, light).also { if (source === scene) done.put(look, it) }
        } catch (e: GlRenderer.GlException) {
            null
        }
    }
}
