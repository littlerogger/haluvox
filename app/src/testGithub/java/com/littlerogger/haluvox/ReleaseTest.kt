package com.littlerogger.haluvox

import com.littlerogger.haluvox.data.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val hash = "a".repeat(64)
    private fun asset(name: String, digest: String = "\"sha256:$hash\"") = """{"name":"$name","size":10,"digest":$digest,"browser_download_url":"https://x/$name"}"""
    private fun json(tag: String, vararg assets: String) = """{"tag_name":"$tag","body":"- Novo","assets":[${assets.joinToString(",")}]}"""

    @Test fun comparaVersoes() {
        assertTrue(Release.newer("3.10", "3.9"))
        assertTrue(Release.newer("3.2.1", "3.2"))
        assertTrue(Release.newer("4.0", "3.9.9"))
        assertFalse(Release.newer("3.2.0", "3.2"))
        assertFalse(Release.newer("3.1.1", "3.2"))
    }

    @Test fun escolheOArquivoDoProcessador() {
        val all = json("v3.3", asset("Haluvox-3.3-armeabi-v7a.apk"), asset("Haluvox-3.3-arm64-v8a.apk"))
        assertEquals(Release("3.3", "- Novo", "https://x/Haluvox-3.3-arm64-v8a.apk", 10, hash), Release.parse(all, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("https://x/Haluvox-3.3-armeabi-v7a.apk", Release.parse(all, listOf("armeabi-v7a"))!!.url)
        assertNull(Release.parse(all, listOf("x86_64")))
    }

    @Test fun recusaRespostaSemGarantia() {
        val abi = listOf("arm64-v8a")
        assertNull("sem resumo", Release.parse(json("v3.3", asset("a-arm64-v8a.apk", "null")), abi))
        assertNull("versão estranha", Release.parse(json("v../../x", asset("a-arm64-v8a.apk")), abi))
        assertNull("sem arquivos", Release.parse(json("v3.3"), abi))
        assertNull("não é resposta do GitHub", Release.parse("<html>", abi))
    }
}
