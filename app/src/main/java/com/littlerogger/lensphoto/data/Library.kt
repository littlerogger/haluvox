package com.littlerogger.lensphoto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.littlerogger.lensphoto.lut.FloatCube
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.LutStats
import com.littlerogger.lensphoto.model.Variant
import com.littlerogger.lensphoto.render.Photos
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class Recipe(val id: String, val name: String, val look: Look)

data class LibraryState(
    val favorites: Set<String> = emptySet(),
    val recipes: List<Recipe> = emptyList(),
    val customFilms: List<Film> = emptyList(),
)

/** Filmes embutidos mais o que a pessoa guardou no aparelho: favoritos, receitas e LUTs próprios. */
class Library(private val context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val customDir = File(context.filesDir, "luts")
    private val cache = object : LruCache<String, Lut>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Lut) = Lut.BYTES
    }

    val catalog: FilmCatalog by lazy {
        FilmCatalog.parse(context.assets.open("films.json").bufferedReader().use { it.readText() })
    }

    /** Último filme usado na câmera ao vivo. */
    var cameraStyle: Look
        get() = prefs.getString("camera", null)?.let { Look.fromJson(JSONObject(it)) } ?: Look()
        set(value) = prefs.edit().putString("camera", value.toJson().toString()).apply()

    fun load(): LibraryState {
        val recipes = array("recipes") { Recipe(it.getString("id"), it.getString("name"), Look.fromJson(it.getJSONObject("look"))) }
        val films = array("luts") { customFilm(it.getString("id"), it.getString("name"), it.getBoolean("mono")) }
        return LibraryState(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet(), recipes, films)
    }

    fun save(state: LibraryState) {
        prefs.edit()
            .putStringSet("favorites", state.favorites)
            .putString("recipes", JSONArray(state.recipes.map {
                JSONObject().put("id", it.id).put("name", it.name).put("look", it.look.toJson())
            }).toString())
            .putString("luts", JSONArray(state.customFilms.map {
                JSONObject().put("id", it.id).put("name", it.name).put("mono", it.mono)
            }).toString())
            .apply()
    }

    private fun <T> array(key: String, parse: (JSONObject) -> T): List<T> {
        val array = JSONArray(prefs.getString(key, "[]"))
        return List(array.length()) { parse(array.getJSONObject(it)) }
    }

    /** Devolve null se o LUT não existe mais (ex.: receita que usava um filme apagado). */
    fun lut(key: String?): Lut? {
        if (key == null) return null
        cache.get(key)?.let { return it }
        val stream = try {
            if (key.startsWith(CUSTOM_PREFIX)) File(customDir, "$key.png").inputStream() else context.assets.open("luts/$key.webp")
        } catch (_: IOException) {
            return null
        }
        val bitmap = stream.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) } ?: return null
        val mono = (catalog.ofLut(key) ?: load().customFilms.find { it.id == key })?.mono == true
        return Lut.fromStrip(Photos.pixels(bitmap), mono).also { cache.put(key, it) }
    }

    fun store(lut: Lut, name: String): Film {
        val id = CUSTOM_PREFIX + UUID.randomUUID().toString().take(8)
        customDir.mkdirs()
        val n = Lut.SIZE
        val bitmap = Bitmap.createBitmap(lut.toStrip(), n * n, n, Bitmap.Config.ARGB_8888)
        File(customDir, "$id.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache.put(id, lut)
        return customFilm(id, name, lut.mono)
    }

    fun delete(film: Film) {
        File(customDir, "${film.id}.png").delete()
        cache.remove(film.id)
    }

    /** Importa um arquivo .cube ou uma imagem HaldCLUT. */
    fun importLut(uri: Uri, name: String): Film {
        val resolver = context.contentResolver
        val head = resolver.open(uri).use { input -> ByteArray(16).also { input.read(it) } }
        val isImage = head[0] == 0x89.toByte() || head[0] == 0xFF.toByte() || String(head, Charsets.ISO_8859_1).startsWith("RIFF")
        val cube = if (isImage) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            val size = FloatCube.haldSize(bounds.outWidth, bounds.outHeight)
                ?: throw IllegalArgumentException("Esta imagem não é um HaldCLUT. Para copiar as cores de uma foto, use \"Copiar estilo\".")
            val bitmap = resolver.open(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) }
                ?: throw IOException("Não foi possível ler a imagem")
            FloatCube.fromHald(Photos.pixels(bitmap), size)
        } else {
            resolver.open(uri).bufferedReader().useLines { FloatCube.parseCube(it) }
        }
        return store(cube.toLut(), name)
    }

    private fun android.content.ContentResolver.open(uri: Uri) = openInputStream(uri) ?: throw IOException("Arquivo indisponível")

    companion object {
        const val CUSTOM_PREFIX = "custom_"
        private val NEUTRAL = LutStats(0f, 0f, 1f, 0f, 0f)

        private fun customFilm(id: String, name: String, mono: Boolean) =
            Film(id, Film.CUSTOM, name, mono, "custom", listOf(Variant("Normal", id, NEUTRAL)))
    }
}
