package com.littlerogger.haluvox.data

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
    connectTimeout = 15_000
    readTimeout = 30_000
    setRequestProperty("User-Agent", "Haluvox")
}

internal fun answer(c: HttpURLConnection): Int = try { c.responseCode } catch (e: IOException) { throw IOException(tr(R.string.offline), e) }

/** Baixa um arquivo grande. Se a conexão cair ou a pessoa parar, a próxima tentativa continua de onde esta ficou. */
internal class Download(private val connect: (String) -> HttpURLConnection, private val answer: (HttpURLConnection) -> Int) {
    class NoAnswer : IOException()
    class Cut(cause: Throwable? = null) : IOException(cause)

    /** Traz [url] para [to], conferindo o tamanho e a soma. O que já estiver em [to] é aproveitado. */
    suspend fun fetch(url: String, to: File, size: Long, sha256: String, onPercent: (Int) -> Unit) {
        val sum = MessageDigest.getInstance("SHA-256")
        var got = if (to.exists() && to.length() <= size) to.length() else 0L
        if (got > 0) read(to) { chunk, n -> sum.update(chunk, 0, n) }
        if (got < size) {
            val c = connect(url)
            try {
                if (got > 0) c.setRequestProperty("Range", "bytes=$got-")
                val code = answer(c)
                val goesOn = got > 0 && code == 206 && c.getHeaderField("Content-Range")?.startsWith("bytes $got-") == true
                if (code == 416) to.delete() // o que havia aqui não é um pedaço deste arquivo
                if (!goesOn && code != 200) throw NoAnswer()
                if (!goesOn) { got = 0; sum.reset() }
                var shown = -1
                FileOutputStream(to, goesOn).use { out ->
                    val chunk = ByteArray(CHUNK)
                    try {
                        c.inputStream.use { input ->
                            while (got <= size) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(chunk)
                                if (n < 0) break
                                got += n
                                sum.update(chunk, 0, n)
                                out.write(chunk, 0, n)
                                val percent = (got * 100 / size).toInt().coerceAtMost(99)
                                if (percent != shown) { shown = percent; onPercent(percent) }
                            }
                        }
                    } catch (e: java.net.SocketException) {
                        throw Cut(e)
                    } catch (e: java.net.SocketTimeoutException) {
                        throw Cut(e)
                    } catch (e: java.net.ProtocolException) {
                        throw Cut(e) // acabou antes da hora
                    } catch (e: java.io.EOFException) {
                        throw Cut(e)
                    }
                }
            } finally {
                c.disconnect()
            }
        }
        if (got < size) throw Cut()
        if (got > size || sum.digest().hex() != sha256) { to.delete(); throw Cut() }
    }

    companion object {
        private const val CHUNK = 64 * 1024

        fun hash(file: File): String = MessageDigest.getInstance("SHA-256").also { sum -> read(file) { chunk, n -> sum.update(chunk, 0, n) } }.digest().hex()

        private inline fun read(file: File, each: (ByteArray, Int) -> Unit) = file.inputStream().use { input ->
            val chunk = ByteArray(CHUNK)
            while (true) { val n = input.read(chunk); if (n < 0) break; each(chunk, n) }
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    }
}
