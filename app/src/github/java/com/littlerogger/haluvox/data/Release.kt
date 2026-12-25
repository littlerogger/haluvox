package com.littlerogger.haluvox.data

import org.json.JSONException
import org.json.JSONObject

/** Uma versão publicada no GitHub, já com o arquivo certo para este celular. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String) {
    companion object {
        private val HASH = Regex("sha256:([0-9a-f]{64})")
        private val VERSION = Regex("""\d+(\.\d+){0,3}""")

        /** Lê a resposta do GitHub. Null se ela não traz um APK para nenhuma das [abis], na ordem de preferência do aparelho. */
        fun parse(json: String, abis: List<String>): Release? = try {
            val o = JSONObject(json)
            val version = o.getString("tag_name").removePrefix("v")
            val assets = o.getJSONArray("assets").let { a -> List(a.length()) { a.getJSONObject(it) } }
            val asset = abis.firstNotNullOfOrNull { abi -> assets.find { it.getString("name").endsWith("-$abi.apk") } }
            val hash = asset?.optString("digest")?.let(HASH::matchEntire)?.groupValues?.get(1)
            if (asset == null || hash == null || !VERSION.matches(version)) null
            else Release(version, if (o.isNull("body")) "" else o.optString("body").trim(), asset.getString("browser_download_url"), asset.getLong("size"), hash)
        } catch (_: JSONException) {
            null
        }

        /** 3.10 é mais nova que 3.9; 3.2 e 3.2.0 são a mesma. */
        fun newer(version: String, than: String): Boolean {
            val a = numbers(version); val b = numbers(than)
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (d != 0) return d > 0
            }
            return false
        }

        private fun numbers(v: String) = v.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
