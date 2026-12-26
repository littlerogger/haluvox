package com.littlerogger.haluvox

import com.littlerogger.haluvox.data.newsIn
import com.littlerogger.haluvox.model.Mood
import com.littlerogger.haluvox.model.Scene
import com.littlerogger.haluvox.smart.Recommender
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Os três idiomas dizem as mesmas coisas. */
class LanguageTest {
    private val res = File("src/main/res")
    private val others = listOf("pt", "es")

    /** Cada texto pela chave; nos plurais, uma entrada por quantidade. */
    private fun words(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$folder/strings.xml")).documentElement
        fun Element.inner(tag: String) = getElementsByTagName(tag).let { l -> List(l.length) { l.item(it) as Element } }
        return root.inner("string").filter { it.getAttribute("translatable") != "false" }.associate { it.getAttribute("name") to it.textContent } +
            root.inner("plurals").flatMap { p -> p.inner("item").map { "${p.getAttribute("name")}/${it.getAttribute("quantity")}" to it.textContent } }
    }

    @Test fun `todo texto existe nos tres idiomas com os mesmos espacos para preencher`() {
        val gap = Regex("%(?:\\d\\$)?[ds]|%%")
        val english = words("values")
        assertTrue(english.size > 400)
        for (o in others) {
            val there = words("values-$o")
            assertEquals(english.keys, there.keys)
            for ((key, text) in english) {
                assertTrue("$key vazio em $o", there.getValue(key).isNotBlank())
                if (!key.endsWith("/one")) assertEquals("$key em $o", gap.findAll(text).map { it.value }.toList().sorted(), gap.findAll(there.getValue(key)).map { it.value }.toList().sorted())
            }
        }
    }

    @Test fun `guia dos filmes tem as mesmas paginas nos tres idiomas`() {
        fun guide(folder: String) = JSONObject(File(res, "$folder/guide.json").readText())
        fun pages(o: JSONObject) = o.getJSONArray("pages").let { a -> List(a.length()) { a.getJSONObject(it) } }
        val english = guide("raw")
        for (o in others) {
            val there = guide("raw-$o")
            assertEquals(english.getJSONObject("brands").keys().asSequence().toSet(), there.getJSONObject("brands").keys().asSequence().toSet())
            assertEquals(pages(english).map { it.getJSONArray("match").toString() }, pages(there).map { it.getJSONArray("match").toString() })
            for (p in pages(there)) for (k in listOf("kind", "years", "story", "use")) assertTrue(p.getString(k).isNotBlank())
        }
    }

    @Test fun `entende pedidos em ingles e espanhol`() {
        fun check(text: String, moods: Set<Mood>, scenes: Set<Scene>) = Recommender.understand(text).let {
            assertEquals(text, moods, it.moods)
            assertEquals(text, scenes, it.scenes)
        }
        check("A beach in the 70s, with WARM colors", setOf(Mood.NOSTALGIC, Mood.WARM), setOf(Scene.BEACH))
        check("Playa en los años 70, con colores cálidos", setOf(Mood.NOSTALGIC, Mood.WARM), setOf(Scene.BEACH))
        check("moody black and white portrait", setOf(Mood.DRAMATIC, Mood.MONO), setOf(Scene.PORTRAIT))
        check("retrato en blanco y negro", setOf(Mood.MONO), setOf(Scene.PORTRAIT))
        check("rainy city at night, movie look", setOf(Mood.CINEMATIC), setOf(Scene.CITY, Scene.NIGHT))
        check("my dog in the garden", emptySet(), setOf(Scene.PET, Scene.FLOWERS))
        check("ciudad de noche, como de cine", setOf(Mood.CINEMATIC), setOf(Scene.CITY, Scene.NIGHT))
        assertTrue(Recommender.understand("brown").isEmpty)
    }

    @Test fun `novidades aparecem no idioma do app`() {
        val notes = "- Abertura nova\n- Outra\n\n**English**\n- New opening\n\n**Español**\n- Apertura nueva\n"
        assertEquals("- Abertura nova\n- Outra", newsIn(notes, "pt"))
        assertEquals("- New opening", newsIn(notes, "en"))
        assertEquals("- Apertura nueva", newsIn(notes, "es"))
        assertEquals("- Só em português", newsIn("- Só em português", "en"))
        val real = File("../novidades.md").readText()
        assertEquals(3, listOf("pt", "en", "es").map { newsIn(real, it).lines().first() }.toSet().size)
    }
}
