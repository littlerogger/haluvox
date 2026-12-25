package com.littlerogger.lensphoto.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings.Secure
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Envelope de negativos: um .zip com as fotos originais, os ajustes, as receitas e os filtros próprios. A pessoa
 * escolhe onde guardar (Drive, computador, cartão); o app só escreve e lê o arquivo que ela apontar.
 */
class Envelope(private val context: Context, private val projects: Projects, private val library: Library) {
    class Restored(val added: Int, val known: Int)

    /** Muda quando o app vai para outro celular; é um resumo que não identifica o aparelho. */
    @SuppressLint("HardwareIds")
    private fun device(): String {
        val id = Secure.getString(context.contentResolver, Secure.ANDROID_ID).orEmpty()
        return MessageDigest.getInstance("SHA-256").digest("haluvox:$id".toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    suspend fun pack(to: Uri, onProgress: (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        try {
            // "wt" apaga o que houver no arquivo escolhido; nem todo lugar aceita.
            val out = try { context.contentResolver.openOutputStream(to, "wt") } catch (_: IllegalArgumentException) { context.contentResolver.openOutputStream(to) }
            (out ?: throw IOException("Não foi possível gravar neste lugar")).use { write(it, onProgress) }
        } catch (e: Exception) {
            // Um envelope pela metade não serve para nada.
            withContext(NonCancellable) {
                try { DocumentsContract.deleteDocument(context.contentResolver, to) } catch (x: Exception) { Log.w("Haluvox", "envelope", x) }
            }
            throw e
        }
    }

    internal suspend fun write(out: OutputStream, onProgress: (Float) -> Unit = {}): Int {
        val ids = projects.list.value.map { it.id }
        val negatives = ids.map { id -> id to FILES.map { File(projects.folder(id), it) }.filter { it.exists() } }.filter { (_, files) -> files.size > 1 }
        val luts = library.state.value.customFilms.map { library.file(it.id) }.filter { it.exists() }
        val total = (negatives.sumOf { (_, files) -> files.sumOf { it.length() } } + luts.sumOf { it.length() }).coerceAtLeast(1)
        var done = 0L
        ZipOutputStream(out.buffered(1 shl 16)).use { zip ->
            suspend fun add(name: String, file: File) {
                zip.setLevel(if (name.endsWith(".json")) Deflater.DEFAULT_COMPRESSION else Deflater.NO_COMPRESSION) // foto já vem comprimida
                zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                file.inputStream().use { input -> copy(input, zip) { done += it; onProgress((done / total.toFloat()).coerceAtMost(1f)) } }
                zip.closeEntry()
            }
            fun add(name: String, text: JSONObject) {
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toString().toByteArray())
                zip.closeEntry()
            }
            add(MANIFEST, JSONObject().put("version", VERSION).put("device", device()).put("negatives", negatives.size).put("bytes", total))
            add(LIBRARY, library.pack())
            for (file in luts) add("luts/${file.name}", file)
            for ((id, files) in negatives) for (file in files) add("negatives/$id/${file.name}", file)
        }
        return negatives.size
    }

    suspend fun unpack(from: Uri, onProgress: (Float) -> Unit): Restored = withContext(Dispatchers.IO) {
        (context.contentResolver.openInputStream(from) ?: throw IOException("Arquivo indisponível")).use { read(it, onProgress) }
    }

    /** Só mexe no que é do app depois de ler o envelope inteiro; o que já existe aqui nunca é trocado. */
    internal suspend fun read(input: InputStream, onProgress: (Float) -> Unit = {}): Restored {
        val stage = File(context.cacheDir, "envelope")
        stage.deleteRecursively()
        stage.mkdirs()
        try {
            var manifest: JSONObject? = null
            var packed: JSONObject? = null
            var done = 0L
            ZipInputStream(input.buffered(1 shl 16)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (manifest == null) {
                        if (name != MANIFEST) throw notEnvelope()
                        manifest = JSONObject(zip.readBytes().decodeToString())
                        if (manifest!!.getInt("version") > VERSION) throw IllegalArgumentException("Este envelope é de uma versão mais nova do Haluvox")
                    } else if (name == LIBRARY) packed = JSONObject(zip.readBytes().decodeToString())
                    else if (ALLOWED.matches(name)) { // qualquer outro nome é ignorado, inclusive os que tentam sair da pasta
                        val file = File(stage, name)
                        file.parentFile?.mkdirs()
                        val total = manifest!!.optLong("bytes", 1).coerceAtLeast(1)
                        file.outputStream().use { out -> copy(zip, out) { done += it; onProgress((done / total.toFloat()).coerceAtMost(1f)) } }
                        if (entry.time > 0) file.setLastModified(entry.time)
                    }
                }
            }
            val info = manifest ?: throw notEnvelope()
            return withContext(NonCancellable) {
                packed?.let { library.unpack(it, File(stage, "luts")) }
                var added = 0
                var known = 0
                val here = info.optString("device") == device()
                for (folder in File(stage, "negatives").listFiles().orEmpty()) if (projects.adopt(folder, keepOutputs = here)) added++ else known++
                projects.load()
                Restored(added, known)
            }
        } catch (e: ZipException) {
            throw IOException("O envelope está danificado", e)
        } catch (e: EOFException) {
            throw IOException("O envelope está incompleto", e)
        } catch (e: JSONException) {
            throw IOException("O envelope está danificado", e)
        } finally {
            stage.deleteRecursively()
        }
    }

    private suspend fun copy(from: InputStream, to: OutputStream, onBytes: (Int) -> Unit) {
        val buffer = ByteArray(1 shl 16)
        while (true) {
            coroutineContext.ensureActive()
            val n = from.read(buffer)
            if (n < 0) return
            to.write(buffer, 0, n)
            onBytes(n)
        }
    }

    private fun notEnvelope() = IllegalArgumentException("Este arquivo não é um envelope do Haluvox")

    companion object {
        private const val VERSION = 1
        private const val MANIFEST = "haluvox.json"
        private const val LIBRARY = "library.json"
        private val FILES = listOf("original", "edit.json", "thumb.jpg")
        internal val ALLOWED = Regex("negatives/[0-9]{1,20}/(original|edit\\.json|thumb\\.jpg)|luts/custom_[0-9a-f]{1,32}\\.png")
    }
}
