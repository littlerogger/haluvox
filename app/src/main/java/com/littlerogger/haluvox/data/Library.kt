package com.littlerogger.haluvox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.core.content.edit
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.lut.FloatCube
import com.littlerogger.haluvox.lut.Grading
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.lut.Skin
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.LutStats
import com.littlerogger.haluvox.model.Variant
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.smart.Taste
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import com.littlerogger.haluvox.tr
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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

    /** Já nasce lida: um filtro próprio aberto antes disso perderia a informação de que é preto e branco. */
    private val current = MutableStateFlow(read())
    val state: StateFlow<LibraryState> = current

    fun update(change: (LibraryState) -> LibraryState) {
        current.update(change)
        save(current.value)
    }

    fun filmOf(lut: String?): Film? = catalog.ofLut(lut) ?: current.value.customFilms.find { it.id == lut }

    /** Nome curto do visual, para legendas: câmera, receita ou filme. [say] diz em que idioma. */
    fun nameOf(look: Look, style: Look = look, say: (Int) -> String = { tr(it) }): String {
        val camera = Cameras.all.find { style != Look() && it.look(catalog) == style }
        val recipe = current.value.recipes.find { style != Look() && it.look == style }
        val film = filmOf(look.lut)
        return when {
            camera != null && look.lut == style.lut -> say(camera.title)
            recipe != null && look.lut == style.lut -> recipe.name
            film != null -> film.shortName + (filmOf(look.lut2)?.let { " + ${it.shortName}" } ?: "")
            else -> say(R.string.no_film)
        }
    }

    /** Os nomes dados pelo app ficam guardados em português, como sempre foi; aqui voltam no idioma atual. */
    private val given by lazy { (Cameras.all.map { it.title } + R.string.no_film).associateBy(Words::stored) }

    /** Como mostrar o nome guardado com um negativo. */
    fun shown(name: String): String = given[name]?.let { tr(it) } ?: name

    /** Um filme puro não conta como receita: trocar por outro leva o corpo dele junto. */
    fun recipeOf(style: Look): Look {
        val film = filmOf(style.lut) ?: return style
        val bare = style.copy(glass = Glass.NONE)
        return if (film.variants.any { film.look(it) == bare }) Look() else style
    }

    internal fun file(id: String) = File(customDir, "$id.png")

    /** O que a pessoa costuma salvar. */
    val taste: Taste get() = tasted.value
    private val tasted = MutableStateFlow(prefs.getString("taste", null)?.let { try { Taste.fromJson(JSONObject(it)) } catch (_: JSONException) { null } } ?: Taste())
    val tasteState: StateFlow<Taste> get() = tasted

    /** Mais uma foto salva com [look], escolhido como [style]. Filtros importados não são sugeridos, então não contam. */
    fun learn(look: Look, style: Look) {
        val camera = Cameras.all.find { style != Look() && it.look(catalog) == style && look.lut == style.lut }
        tasted.update { it.after(camera?.let { c -> "camera_${c.id}" } ?: catalog.ofLut(look.lut)?.id ?: return) }
        prefs.edit { putString("taste", tasted.value.toJson().toString()) }
    }

    fun forget() {
        tasted.value = Taste()
        prefs.edit { remove("taste") }
    }

    /** Nome de um filme ou câmera guardado em [taste]. */
    fun nameOf(id: String): String? = catalog.byId(id)?.shortName ?: Cameras.all.find { "camera_${it.id}" == id }?.name

    /** Favoritos, receitas, filtros, o filme da câmera e o gosto, para o envelope. */
    internal fun pack(): JSONObject = JSONObject().put("favorites", JSONArray(current.value.favorites.toList())).put("recipes", JSONArray(prefs.getString("recipes", "[]")))
        .put("luts", JSONArray(prefs.getString("luts", "[]"))).put("camera", cameraStyle.toJson()).put("taste", taste.toJson())

    /** Soma o que veio de um envelope ao que já existe; [luts] é a pasta com os filtros dele. */
    internal fun unpack(o: JSONObject, luts: File) {
        fun list(key: String) = o.optJSONArray(key).let { a -> if (a == null) emptyList() else List(a.length()) { a.getJSONObject(it) } }
        val films = list("luts").mapNotNull { f ->
            val id = f.getString("id")
            val source = File(luts, "$id.png")
            if (!CUSTOM_ID.matches(id) || !file(id).exists() && !isStrip(source)) return@mapNotNull null
            customDir.mkdirs()
            if (!file(id).exists()) source.copyTo(file(id))
            customFilm(id, f.getString("name"), f.getBoolean("mono"))
        }
        val recipes = list("recipes").map { Recipe(it.getString("id"), it.getString("name"), Look.fromJson(it.getJSONObject("look"))) }
        val favorites = o.optJSONArray("favorites").let { a -> if (a == null) emptyList() else List(a.length()) { a.getString(it) } }
        update { s ->
            s.copy(
                favorites = s.favorites + favorites, recipes = s.recipes + recipes.filter { r -> s.recipes.none { it.id == r.id } },
                customFilms = s.customFilms + films.filter { f -> s.customFilms.none { it.id == f.id } },
            )
        }
        if (cameraStyle == Look()) o.optJSONObject("camera")?.let { cameraStyle = Look.fromJson(it) }
        if (taste.weights.isEmpty()) o.optJSONObject("taste")?.let { tasted.value = Taste.fromJson(it); prefs.edit { putString("taste", it.toString()) } }
    }

    private fun isStrip(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth == STRIP && bounds.outHeight == Lut.SIZE
    }

    private fun read(): LibraryState {
        val recipes = array("recipes") { Recipe(it.getString("id"), it.getString("name"), Look.fromJson(it.getJSONObject("look"))) }
        val films = array("luts") { customFilm(it.getString("id"), it.getString("name"), it.getBoolean("mono")) }
        return LibraryState(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet(), recipes, films)
    }

    private fun save(state: LibraryState) {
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

    private val stocks = LruCache<Any, Stock>(8)

    /** Filmes na pele protegida; [NONE] marca os que não têm o que proteger. */
    private val skins = LruCache<String, Lut>(48)

    private fun skin(key: String, film: Lut): Lut? {
        val made = skins.get(key) ?: (Skin.guard(film) ?: NONE).also { skins.put(key, it) }
        return made.takeIf { it !== NONE }
    }

    /** Há o que proteger no filme [key]; num preto e branco, não. */
    fun guards(key: String): Boolean = lut(key)?.let { skin(key, it) } != null

    /**
     * Filme pronto para o shader, com mistura, curvas e cores já embutidas quando houver. [people]: há pele na foto, então
     * prepara também o filme da pele, se [look] pede proteção.
     */
    fun stock(look: Look, people: Boolean = false): Stock {
        val back = look.backdrop.lut.takeIf { look.backdrop.mode == BackdropMode.FILM }
        val guard = people && look.guardsSkin
        if (look.grade.isFlat && look.lut2 == null && back == null) return lut(look.lut).let { Stock.plain(it, look.strength, if (guard && it != null) skin(look.lut!!, it) else null) }
        val key = listOf(look.lut, look.lut2, look.mix, look.strength, look.grade, back, guard)
        stocks.get(key)?.let { return it }
        val a = lut(look.lut)
        val b = lut(look.lut2)
        val mono = look.strength * ((if (a?.mono == true) 1 - (if (b == null) 0f else look.mix) else 0f) + if (b?.mono == true) look.mix else 0f)
        val main = if (look.grade.isFlat && b == null) a else Grading.bake(look.grade, a, b, look.mix, look.strength)
        val made = Stock(
            main, if (main == null) 0f else if (main === a) look.strength else 1f, mono,
            back?.let(::lut)?.let { Grading.bake(look.grade, it, null, 0f, 1f) },
            when {
                !guard || main == null || mono >= 1f -> null
                main === a -> skin(look.lut!!, main)
                else -> Skin.guard(main, if (look.grade.isFlat) null else Grading.bake(look.grade, null, null, 0f, 0f))
            },
        )
        stocks.put(key, made)
        return made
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
        if (bitmap.width != STRIP || bitmap.height != Lut.SIZE) return null // arquivo estragado
        val mono = (catalog.ofLut(key) ?: current.value.customFilms.find { it.id == key })?.mono == true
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
        skins.remove(film.id)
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
                ?: throw IllegalArgumentException(tr(R.string.not_hald))
            val bitmap = resolver.open(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) }
                ?: throw IOException(tr(R.string.image_failed))
            FloatCube.fromHald(Photos.pixels(bitmap), size)
        } else {
            resolver.open(uri).bufferedReader().useLines { FloatCube.parseCube(it) }
        }
        return store(cube.toLut(), name)
    }

    private fun android.content.ContentResolver.open(uri: Uri) = openInputStream(uri) ?: throw IOException(tr(R.string.file_unavailable))

    companion object {
        const val CUSTOM_PREFIX = "custom_"
        private const val STRIP = Lut.SIZE * Lut.SIZE
        private val NONE = Lut(ByteArray(Lut.BYTES))
        private val CUSTOM_ID = Regex("custom_[0-9a-f]{1,32}")
        private val NEUTRAL = LutStats(0f, 0f, 1f, 0f, 0f)

        private fun customFilm(id: String, name: String, mono: Boolean) =
            Film(id, Film.CUSTOM, name, mono, "custom", listOf(Variant("Normal", id, NEUTRAL)))
    }
}
