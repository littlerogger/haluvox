package com.littlerogger.haluvox

import com.littlerogger.haluvox.data.Download
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** O app baixa a própria atualização, que é grande: cair no meio não pode custar tudo de novo. */
class DownloadTest {
    private val whole = Random(1).nextBytes(900_000)
    private val server = ServerSocket(0)
    private val asked = ArrayList<String?>()
    /** Quantos bytes entregar antes de derrubar a conexão, em cada visita; null entrega tudo. */
    private val cuts = ArrayDeque<Int?>()
    private var resumes = true
    private val file = File.createTempFile("haluvox", ".part").apply { delete() }

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { s ->
                    val lines = generateSequence { s.getInputStream().readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    val range = lines.find { it.startsWith("Range:") }?.substringAfter("bytes=")
                    asked += range
                    val from = if (resumes) range?.removeSuffix("-")?.toInt() ?: 0 else 0
                    val head = if (from > 0) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $from-${whole.size - 1}/${whole.size}\r\n" else "HTTP/1.1 200 OK\r\n"
                    s.getOutputStream().run {
                        write("${head}Content-Length: ${whole.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(whole, from, minOf(cuts.removeFirstOrNull() ?: Int.MAX_VALUE, whole.size - from)); flush()
                    }
                }
            } catch (_: java.io.IOException) { }
        }
    }

    private fun java.io.InputStream.readLine(): String { val b = StringBuilder(); while (true) { val c = read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }; return b.toString() }

    @After fun close() { server.close(); file.delete() }

    private val sum = java.security.MessageDigest.getInstance("SHA-256").digest(whole).joinToString("") { "%02x".format(it) }
    private fun get(sha: String = sum, onPercent: (Int) -> Unit = {}) = runBlocking {
        Download({ (URL(it).openConnection() as HttpURLConnection).apply { readTimeout = 5000 } }, { it.responseCode }).fetch("http://127.0.0.1:${server.localPort}/app", file, whole.size.toLong(), sha, onPercent)
    }

    @Test fun `quando a internet cai, a proxima tentativa continua de onde parou`() {
        cuts += listOf(400_000, 200_000, null)
        repeat(2) { try { get(); fail("devia ter caído") } catch (_: Download.Cut) { } }
        val kept = file.length()
        assertTrue("$kept", kept in 500_000..600_000)
        var first = -1
        get { if (first < 0) first = it }
        assertArrayEquals(whole, file.readBytes())
        assertEquals("$kept-", asked.last())
        assertTrue("a barra continua do mesmo lugar: $first", first >= kept * 100 / whole.size)
    }

    @Test fun `se o servidor nao souber continuar, comeca de novo sem estragar nada`() {
        resumes = false
        cuts += listOf(300_000, null)
        try { get(); fail("devia ter caído") } catch (_: Download.Cut) { }
        get()
        assertArrayEquals(whole, file.readBytes())
    }

    @Test fun `arquivo que nao confere e jogado fora`() {
        try { get(sha = "0".repeat(64)); fail("passou") } catch (_: Download.Cut) { }
        assertFalse(file.exists())
    }

    @Test fun `o que ja veio inteiro nao e baixado de novo`() {
        file.writeBytes(whole)
        get()
        assertTrue(asked.isEmpty())
    }
}
