package com.littlerogger.haluvox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.render.shrinkTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.littlerogger.haluvox.tr
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Um negativo guardado: a foto original e a edição, para poder mudar tudo depois. */
data class Project(
    val id: String,
    val updated: Long,
    val film: String,
    /** Há mudanças que ainda não foram salvas na galeria. */
    val draft: Boolean,
    val outputs: List<String>,
    /** Muda quando a miniatura é refeita. */
    val thumbAt: Long,
)

/** Pasta de negativos, dentro do espaço do app. Nada aqui aparece na galeria do celular. */
class Projects(private val context: Context) {
    private val dir = File(context.filesDir, "negatives")
    private val current = MutableStateFlow<List<Project>>(emptyList())
    val list: StateFlow<List<Project>> = current
    private val thumbs = LruCache<String, Bitmap>(60)

    /** Criados desde que o app abriu: a limpeza não mexe neles, mesmo ainda sem edição. */
    private val made = ConcurrentHashMap.newKeySet<String>()

    /** As gravações andam em fila: quem lê um negativo recebe o que já foi pedido para gravar antes. */
    private val turn = Mutex()

    /** Uma gravação que começou termina, mesmo que a tela feche. */
    private suspend fun <T> queued(block: () -> T): T = turn.withLock { withContext(NonCancellable + Dispatchers.IO) { block() } }

    internal fun folder(id: String) = File(dir, id)
    fun photo(id: String) = File(folder(id), "original")

    suspend fun load() = withContext(Dispatchers.IO) {
        val stored = dir.listFiles().orEmpty().mapNotNull { read(it.name) }
        // Uma foto recebida de outro app pode ser salva antes de a leitura terminar.
        current.update { now -> (now + stored.filter { s -> now.none { it.id == s.id } }).sortedByDescending { it.updated } }
    }

    private fun meta(id: String): JSONObject? = try {
        JSONObject(File(folder(id), "edit.json").readText())
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    private fun read(id: String): Project? {
        val o = meta(id) ?: return null
        if (!photo(id).exists()) return null
        val outputs = o.optJSONArray("outputs") ?: JSONArray()
        return Project(
            id, o.optLong("updated"), o.optString("film"), o.optBoolean("draft"),
            List(outputs.length()) { outputs.optString(it) }, File(folder(id), "thumb.jpg").lastModified(),
        )
    }

    /** Copia a foto para dentro do app. Só entra na lista quando houver uma edição ([save]). */
    suspend fun create(uri: Uri): String = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException(tr(R.string.file_unavailable))
        create { target ->
            input.use { from -> target.outputStream().use { from.copyTo(it) } }
            // Fotos sem data gravada (de mensagens, por exemplo) guardam aqui a da galeria.
            Exporter.taken(context, uri)?.let { target.setLastModified(it) }
        }
    }

    suspend fun create(photo: File): String = withContext(Dispatchers.IO) { create { target -> photo.copyTo(target) } }

    /** Leva a captura [photo] da câmera para um negativo. Mudar de pasta não gasta espaço, então funciona até com o celular cheio. */
    suspend fun take(photo: File): String = withContext(NonCancellable + Dispatchers.IO) {
        create { target -> if (!photo.renameTo(target)) { photo.copyTo(target); photo.delete() } }
    }

    private fun create(write: (File) -> Unit): String {
        val id = System.currentTimeMillis().let { now -> generateSequence(now) { it + 1 }.first { !folder(it.toString()).exists() } }.toString()
        made += id
        folder(id).mkdirs()
        try {
            write(photo(id))
        } catch (e: Exception) {
            folder(id).deleteRecursively()
            throw e
        }
        return id
    }

    private fun stored(id: String): EditState? = try {
        meta(id)?.optJSONObject("edit")?.let(EditState::fromJson)
    } catch (_: JSONException) {
        null
    }

    /** A última edição guardada; null se a foto ainda não tem nenhuma. */
    suspend fun edit(id: String): EditState? = queued { stored(id) }

    suspend fun save(id: String, edit: EditState, film: String, draft: Boolean, output: Uri? = null) = queued { write(id, edit, film, draft, output) }

    /**
     * A foto saiu para a galeria com a edição [edit]. Se o negativo mudou enquanto ela era revelada, a edição nova fica e
     * ele só ganha o endereço. Devolve se a edição guardada é mesmo [edit].
     */
    suspend fun deliver(id: String, edit: EditState, film: String, output: Uri): Boolean = queued {
        val now = stored(id)
        val same = now == null || now == EditState.fromJson(edit.toJson())
        if (same) write(id, edit, film, false, output)
        else meta(id)?.let { write(id, now!!, it.optString("film"), it.optBoolean("draft"), output) }
        same
    }

    private fun write(id: String, edit: EditState, film: String, draft: Boolean, output: Uri?) {
        if (!photo(id).exists()) return
        val old = meta(id)
        val outputs = (old?.optJSONArray("outputs")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty() + listOfNotNull(output?.toString())).distinct()
        val text = JSONObject().put("updated", System.currentTimeMillis()).put("film", film).put("draft", draft)
            .put("outputs", JSONArray(outputs)).put("edit", edit.toJson()).toString()
        // Grava ao lado e troca: se o app cair no meio, o arquivo antigo continua inteiro.
        val fresh = File(folder(id), "edit.new")
        fresh.writeText(text)
        if (!fresh.renameTo(File(folder(id), "edit.json"))) throw IOException(tr(R.string.edit_unsaved))
        show(id)
    }

    private fun show(id: String) {
        val project = read(id) ?: return
        current.update { all -> (listOf(project) + all.filter { it.id != id }).sortedByDescending { it.updated } }
    }

    /** Miniatura de [edit]. Se o negativo já mudou de novo, espera pela próxima. */
    suspend fun picture(id: String, edit: EditState, thumb: Bitmap) = queued {
        if (stored(id) != EditState.fromJson(edit.toJson())) return@queued
        val small = thumb.shrinkTo(THUMB)
        File(folder(id), "thumb.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        thumbs.remove(id)
        show(id)
    }

    /** Recebe de um envelope a pasta de um negativo. Falso se ele já está aqui ou veio incompleto. */
    internal fun adopt(from: File, keepOutputs: Boolean): Boolean {
        val id = from.name
        val sheet = File(from, "edit.json")
        if (meta(id) != null || !File(from, "original").exists() || !sheet.exists()) return false
        val content = try { JSONObject(sheet.readText()) } catch (_: JSONException) { return false }
        // Em outro celular, o mesmo endereço da galeria pode ser de outra foto.
        if (!keepOutputs) sheet.writeText(content.put("outputs", JSONArray()).toString())
        made += id
        folder(id).deleteRecursively()
        dir.mkdirs()
        return from.renameTo(folder(id)) || from.copyRecursively(folder(id), overwrite = true)
    }

    fun cached(p: Project): Bitmap? = thumbs.get(p.id)

    suspend fun thumb(p: Project): Bitmap? = thumbs.get(p.id) ?: withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(File(folder(p.id), "thumb.jpg").path)?.also { thumbs.put(p.id, it) }
    }

    fun ofOutput(uri: String): Project? = current.value.firstOrNull { uri in it.outputs }

    suspend fun delete(ids: Collection<String>) = queued {
        ids.forEach { folder(it).deleteRecursively(); thumbs.remove(it) }
        current.update { all -> all.filter { it.id !in ids } }
    }

    /** Sobras de fotos abertas e fechadas sem edição em outros usos do app. */
    suspend fun discardUnused(keep: String?) = withContext(Dispatchers.IO) {
        dir.listFiles()?.filter { it.name != keep && it.name !in made && !File(it, "edit.json").exists() }?.forEach { it.deleteRecursively() }
    }

    suspend fun bytes(): Long = withContext(Dispatchers.IO) { dir.walk().filter { it.isFile }.sumOf { it.length() } }

    private companion object { const val THUMB = 640 }
}
