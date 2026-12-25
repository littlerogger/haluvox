package com.littlerogger.lensphoto

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.littlerogger.lensphoto.camera.LiveCamera
import com.littlerogger.lensphoto.data.Exporter
import com.littlerogger.lensphoto.lut.FloatCube
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.lut.StyleTransfer
import com.littlerogger.lensphoto.model.Backdrop
import com.littlerogger.lensphoto.model.BackdropMode
import com.littlerogger.lensphoto.model.Band
import com.littlerogger.lensphoto.model.Cameras
import com.littlerogger.lensphoto.model.Crop
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.FrameStyle
import com.littlerogger.lensphoto.model.Geometry
import com.littlerogger.lensphoto.model.Glass
import com.littlerogger.lensphoto.model.Grade
import com.littlerogger.lensphoto.model.Hue
import com.littlerogger.lensphoto.model.Light
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Mark
import com.littlerogger.lensphoto.model.MarkKind
import com.littlerogger.lensphoto.model.Mood
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.model.Scene
import com.littlerogger.lensphoto.render.tiles
import com.littlerogger.lensphoto.smart.PhotoStats
import com.littlerogger.lensphoto.smart.Recommender
import com.littlerogger.lensphoto.smart.SceneDetector
import com.littlerogger.lensphoto.smart.Wish
import com.littlerogger.lensphoto.ui.dragCrop
import com.littlerogger.lensphoto.ui.limitPan
import com.littlerogger.lensphoto.ui.rotationFor
import java.io.File
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private val assets = File("src/main/assets")
    private val catalog = FilmCatalog.parse(File(assets, "films.json").readText())
    private val recommender = Recommender(catalog)

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun flat(color: Int) = IntArray(1000) { color }
    private val grayPhoto = PhotoStats.of(IntArray(1000) { val v = 20 + it % 216; rgb(v, v, v) })

    // region Catálogo

    @Test fun `todo filme do catalogo tem arquivo e id unico`() {
        val files = File(assets, "luts").list()!!.toSet()
        val luts = catalog.films.flatMap { f -> f.variants.map { it.lut } }
        assertEquals(luts.size, luts.toSet().size)
        assertEquals(files, luts.map { "$it.webp" }.toSet())
        assertEquals(catalog.films.size, catalog.films.map { it.id }.toSet().size)
    }

    @Test fun `cameras e indicacoes apontam para filmes que existem`() {
        val used = Cameras.all.mapNotNull { it.film } + Recommender.CURATED.values.flatten() +
            Recommender.MOOD_FILMS.values.flatten() + Recommender.EXPERIMENTAL + Recommender.VERSATILE
        assertEquals(emptyList<String>(), used.filter { catalog.byId(it) == null })
        Cameras.all.forEach { c ->
            if (c.film != null) assertTrue("${c.id}: revelação ${c.variant}", catalog.byId(c.film!!)!!.variants.any { it.label == c.variant })
        }
        assertEquals(Scene.entries.toSet(), Recommender.CURATED.keys)
    }

    // endregion

    // region Look

    @Test fun `look sobrevive a ida e volta em json`() {
        val state = EditState(
            Look("kodak_x", 0.5f, mapOf(Param.GRAIN to 0.25f, Param.EXPOSURE to -0.5f), 3, FrameStyle.SLIDE, true),
            Geometry(3, true, -4.5f, Crop(0.1f, 0.2f, 0.9f, 0.8f)), Look("kodak_x"),
        )
        assertEquals(state, EditState.fromJson(state.toJson()))
    }

    @Test fun `trocar de camera preserva so os ajustes da pessoa`() {
        val a = Look("a", values = mapOf(Param.CONTRAST to 0.25f, Param.GRAIN to 0.5f))
        val b = Look("b", values = mapOf(Param.CONTRAST to 0.1f, Param.FADE to 0.3f))
        val mine = Look().with(Param.EXPOSURE, 0.2f).with(Param.CONTRAST, 0.1f)
        val withA = mine.restyled(Look(), a)
        assertEquals(0.35f, withA[Param.CONTRAST], 1e-4f)
        val withB = withA.restyled(a, b)
        assertEquals(0.2f, withB[Param.CONTRAST], 1e-4f)
        assertEquals(0.2f, withB[Param.EXPOSURE], 1e-4f)
        assertEquals(0f, withB[Param.GRAIN], 0f)
        assertEquals(mine, withB.restyled(b, Look()))
    }

    @Test fun `ajuste zerado nao vira o contrario ao trocar de estilo`() {
        val camera = Look("a", values = mapOf(Param.CONTRAST to 0.25f, Param.SHARPNESS to -0.35f), grade = Grade().with(Hue.RED, Band(0.2f)), backdrop = Backdrop(BackdropMode.BLUR))
        val zeroed = camera.copy(values = emptyMap(), grade = Grade(), backdrop = Backdrop())
        assertEquals(Look(), zeroed.restyled(camera, Look()))
        val other = Look("b", values = mapOf(Param.CONTRAST to 0.1f), grade = Grade().with(Hue.BLUE, Band(0.3f)))
        assertEquals(other, zeroed.restyled(camera, other))
    }

    @Test fun `o vidro so fica em filme preto e branco`() {
        val mono = catalog.films.first { it.mono }
        val color = catalog.films.first { !it.mono }
        val red = Look().loaded(mono, null, emptyMap()).copy(glass = Glass.RED)
        assertEquals(Glass.RED, red.loaded(catalog.films.last { it.mono }, null, emptyMap()).glass)
        assertEquals(Glass.NONE, red.loaded(color, null, emptyMap()).glass)
        assertEquals(Glass.NONE, red.loaded(null, null, emptyMap()).glass)
        assertEquals(red, red.onLens(mono))
    }

    @Test fun `arquivo estragado nao passa dos limites`() {
        fun edit(geometry: String, look: String = "{}", more: String = "") =
            EditState.fromJson(JSONObject("""{"look":$look,"style":{},"geometry":$geometry$more}"""))
        assertEquals(Crop.FULL, edit("""{"l":0.8,"r":0.2,"t":0,"b":1}""").geometry.crop)
        assertEquals(Crop(0f, 0f, 1f, 0.5f), edit("""{"l":-9,"r":9,"t":"NaN","b":0.5}""").geometry.crop)
        assertEquals(Geometry(3, false, 45f), edit("""{"turns":-1,"straighten":4000}""").geometry)
        val look = edit("{}", """{"strength":"NaN","mix":7,"values":{"EXPOSURE":"NaN","GRAIN":90},"grade":{"bands":{"RED":["NaN",0,0],"BLUE":[9,0,0]}}}""").look
        assertEquals(Look(mix = 1f, values = mapOf(Param.GRAIN to 1f), grade = Grade().with(Hue.BLUE, Band(1f))), look)
        val broken = edit("{}", more = ""","erased":[{"p":[0.1,0.2,0.3],"r":0}],"lights":[{"d":[0.1,0.2,-0.5,0.9],"r":80}],"marks":[{"id":"a","x":5,"size":1000,"angle":"NaN"}]""")
        assertEquals(listOf(0.1f, 0.2f), broken.erased.single().points)
        assertTrue(broken.erased.single().radius > 0)
        assertEquals(Light(listOf(0.1f, 0.2f, -0.5f), 1f), broken.lights.single())
        assertEquals(Mark("a", MarkKind.SANS, x = 1f, size = 0.6f), broken.marks.single())
    }

    @Test fun `foto cortada e aberta no tamanho que o corte precisa`() {
        fun out(w: Int, h: Int, g: Geometry, wanted: Int): Int {
            val scale = Exporter.neededSide(w to h, g, wanted) / maxOf(w, h).toDouble()
            val (tw, th) = if (g.quarterTurns % 2 != 0) h to w else w to h
            return (maxOf(tw * g.crop.width, th * g.crop.height) * scale).toInt()
        }
        for ((w, h) in listOf(3000 to 4000, 4000 to 3000, 2250 to 4000)) for (ratio in listOf(1f, 16 / 9f, 3 / 4f)) for (turns in 0..1) {
            val seen = if (turns == 1) h / w.toFloat() else w / h.toFloat()
            assertTrue("$w x $h, $ratio, giro $turns", out(w, h, Geometry(turns, crop = Crop.centered(ratio, seen)), 2048) in 2048..2050)
        }
        assertEquals(2048, Exporter.neededSide(3000 to 4000, Geometry(), 2048))
        assertEquals(Int.MAX_VALUE, Exporter.neededSide(4000 to 3000, Geometry(crop = Crop(0f, 0f, 0.5f, 0.5f)), Int.MAX_VALUE))
    }

    @Test fun `o foco acha o ponto tambem na camera quadrada`() {
        assertEquals(Size(900f, 1200f), LiveCamera.whole(Size(900f, 900f)))
        assertEquals(Size(900f, 1200f), LiveCamera.whole(Size(900f, 1200f)))
        assertEquals(Size(1200f, 1600f), LiveCamera.whole(Size(900f, 1600f)))
        assertEquals(Size(1600f, 1200f), LiveCamera.whole(Size(1600f, 900f)))
    }

    // endregion

    // region LUT

    @Test fun `faixa de imagem ida e volta`() {
        val lut = Lut.build { r, g, b, out -> out[0] = g; out[1] = b * 0.5f; out[2] = r }
        assertArrayEquals(lut.data, Lut.fromStrip(lut.toStrip(), false).data)
    }

    @Test fun `cube 3d importa com vermelho variando primeiro`() {
        val text = buildString {
            appendLine("# comentário"); appendLine("TITLE \"Teste\""); appendLine("LUT_3D_SIZE 2")
            for (b in 0..1) for (g in 0..1) for (r in 0..1) appendLine("$r ${g * 0.5} $b")
        }
        val out = FloatArray(3)
        FloatCube.parseCube(text.lineSequence()).sample(1f, 0.5f, 0.25f, out)
        assertArrayEquals(floatArrayOf(1f, 0.25f, 0.25f), out, 1e-5f)
    }

    @Test fun `cube 1d e dominio diferente`() {
        val out = FloatArray(3)
        FloatCube.parseCube("LUT_1D_SIZE 2\n1 1 1\n0 0 0".lineSequence()).sample(0.25f, 0.5f, 1f, out)
        assertArrayEquals(floatArrayOf(0.75f, 0.5f, 0f), out, 1e-4f)
        val wide = "LUT_3D_SIZE 2\nDOMAIN_MAX 2 2 2\n" + (0..7).joinToString("\n") { "${it and 1} ${(it shr 1) and 1} ${it shr 2}" }
        FloatCube.parseCube(wide.lineSequence()).sample(1f, 0.5f, 0f, out)
        assertArrayEquals(floatArrayOf(0.5f, 0.25f, 0f), out, 1e-4f)
    }

    @Test fun `cube invalido da erro claro em vez de quebrar`() {
        for (bad in listOf("", "oi", "LUT_3D_SIZE 2\n0 0 0", "LUT_3D_SIZE 999", "LUT_3D_SIZE 2\n" + "0 0 NaN\n".repeat(8), "LUT_3D_SIZE 2\n" + "0 0 0\n".repeat(9), "0 0 0\nLUT_3D_SIZE 2")) {
            assertThrows(bad, IllegalArgumentException::class.java) { FloatCube.parseCube(bad.lineSequence()) }
        }
    }

    @Test fun `reconhece haldclut`() {
        assertEquals(144, FloatCube.haldSize(1728, 1728))
        assertEquals(64, FloatCube.haldSize(512, 512))
        assertEquals(null, FloatCube.haldSize(1200, 1200))
        assertEquals(null, FloatCube.haldSize(4000, 3000))
    }

    @Test fun `copiar estilo aproxima a cor da referencia e e neutro com a propria foto`() {
        val photo = IntArray(4096) { val v = it % 256; rgb(v, v, v) }
        val warm = IntArray(4096) { val v = it % 256; rgb(minOf(255, v + 40), v, maxOf(0, v - 40)) }
        val mid = (16 * 33 * 33 + 16 * 33 + 16) * 3
        fun at(l: Lut, c: Int) = l.data[mid + c].toInt() and 0xFF
        val toWarm = StyleTransfer.build(photo, warm)
        assertTrue("vermelho ${at(toWarm, 0)} azul ${at(toWarm, 2)}", at(toWarm, 0) > at(toWarm, 2) + 20)
        val same = StyleTransfer.build(photo, photo)
        for (c in 0..2) assertTrue("canal $c = ${at(same, c)}", abs(at(same, c) - 128) <= 8)
    }

    // endregion

    // region Sugestões

    @Test fun `retrato sugere filmes de pele`() {
        val top = recommender.suggest(grayPhoto, mapOf(Scene.PORTRAIT to 1.2f)).take(4).map { it.id }
        assertTrue(top.toString(), "kodak_portra_400" in top)
    }

    @Test fun `sem cena reconhecida sugere classicos versateis`() {
        val top = recommender.suggest(grayPhoto, emptyMap()).take(5).map { it.id }
        assertTrue(top.toString(), top.all { it in Recommender.VERSATILE })
    }

    @Test fun `sempre traz variedade`() {
        for (scene in Scene.entries) {
            val s = recommender.suggest(grayPhoto, mapOf(scene to 1f))
            assertEquals(12, s.size)
            assertEquals(12, s.map { it.id }.toSet().size)
            assertTrue("$scene sem câmera", s.any { it.id.startsWith("camera_") })
            assertTrue("$scene sem P&B", s.any { it.title in setOf("Rua P&B", "Noir", "P&B fino", "Folha de contato") || catalog.byId(it.id)?.mono == true })
        }
    }

    @Test fun `pedir preto e branco traz so preto e branco`() {
        val s = recommender.suggest(grayPhoto, mapOf(Scene.PORTRAIT to 1.2f), Wish(setOf(Mood.MONO)))
        val monoCameras = Cameras.all.filter { Mood.MONO in it.moods }.map { "camera_${it.id}" }
        assertTrue(s.map { it.id }.toString(), s.all { catalog.byId(it.id)?.mono == true || it.id in monoCameras })
    }

    @Test fun `entende pedidos escritos`() {
        val wish = Recommender.understand("Praia nos anos 70, com cores QUENTES")
        assertEquals(setOf(Mood.NOSTALGIC, Mood.WARM), wish.moods)
        assertEquals(setOf(Scene.BEACH), wish.scenes)
        assertEquals(setOf(Mood.MONO, Mood.DRAMATIC), Recommender.understand("P&B dramático").moods)
        assertEquals("trix", Recommender.understand("quero Tri-X").film)
        assertTrue(Recommender.understand("marrom").isEmpty)
        val named = recommender.suggest(grayPhoto, emptyMap(), Recommender.understand("velvia"))
        assertTrue(named.take(2).map { it.title }.toString(), named.take(2).all { "Velvia" in it.title })
        assertTrue(recommender.suggest(grayPhoto, emptyMap(), Recommender.understand("tri-x")).first().title.contains("TRI-X"))
    }

    /** Rótulos reais devolvidos pelo modelo para fotos de teste. */
    @Test fun `cena sai da soma das evidencias`() {
        val astronaut = mapOf("Tableware" to .66f, "Jacket" to .65f, "Flag" to .63f, "Helmet" to .58f, "Wine" to .54f, "Jersey" to .54f, "Smile" to .46f, "Hat" to .35f)
        assertEquals(Scene.PORTRAIT, SceneDetector.scenesFrom(astronaut).maxBy { it.value }.key)
        assertTrue(Scene.FOOD !in SceneDetector.scenesFrom(astronaut))
        assertEquals(setOf(Scene.PET), SceneDetector.scenesFrom(mapOf("Cat" to 1f, "Pet" to .97f, "Eyelash" to .7f, "Fur" to .72f, "Dog" to .34f)).keys)
        assertEquals(setOf(Scene.FOOD), SceneDetector.scenesFrom(mapOf("Cup" to .97f, "Coffee" to .96f, "Tableware" to .95f, "Food" to .89f, "Cuisine" to .82f, "Flower" to .65f, "Plant" to .48f)).keys)
        assertTrue(SceneDetector.scenesFrom(mapOf("Tableware" to .7f)).isEmpty())
    }

    @Test fun `analise de cor`() {
        val dark = PhotoStats.of(flat(rgb(10, 12, 20)))
        assertTrue(dark.lowKey && Scene.NIGHT in dark.scenes())
        assertTrue(Scene.NATURE in PhotoStats.of(flat(rgb(60, 140, 50))).scenes())
        assertTrue(PhotoStats.of(flat(rgb(160, 130, 125))).castWarmth > 0.05f)
    }

    @Test fun `ajuste automatico corrige sem exagerar`() {
        val under = PhotoStats.of(flat(rgb(70, 70, 70))).autoAdjust(Look())
        assertTrue(under[Param.EXPOSURE] > 0.05f)
        val over = PhotoStats.of(flat(rgb(230, 230, 230))).autoAdjust(Look())
        assertTrue(over[Param.EXPOSURE] < -0.05f)
        val balanced = PhotoStats.of(IntArray(1024) { val v = it % 256; rgb(v, v, v) }).autoAdjust(Look())
        assertTrue(abs(balanced[Param.EXPOSURE]) < 0.1f && balanced[Param.TEMPERATURE] == 0f)
    }

    // endregion

    // region Geometria

    @Test fun `blocos cobrem a foto inteira sem sobrepor`() {
        for ((w, h) in listOf(2049 to 10, 6000 to 4000, 8192 to 6144, 1905 to 3809)) {
            val covered = tiles(w, h, 2048, 72)
            assertEquals(w.toLong() * h, covered.sumOf { it.w.toLong() * it.h })
            covered.forEach {
                assertTrue(it.srcW <= 2048 && it.srcH <= 2048 && it.srcX >= 0 && it.srcX + it.srcW <= w && it.srcY + it.srcH <= h)
                assertTrue(it.srcX <= it.x && it.srcX + it.srcW >= it.x + it.w)
            }
        }
    }

    @Test fun `recorte nunca sai da foto e respeita a proporcao`() {
        val random = java.util.Random(1)
        for (ratio in listOf(null, 0.4f, 1f, 2.5f)) {
            var c = if (ratio == null) Crop.FULL else Crop.centered(ratio, 1f)
            repeat(5000) {
                c = dragCrop(c, random.nextInt(3) - 1, random.nextInt(3) - 1, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, ratio)
                assertTrue("$ratio $c", c.left >= -1e-4 && c.top >= -1e-4 && c.right <= 1.0001 && c.bottom <= 1.0001 && c.width > 0.02 && c.height > 0.02)
                if (ratio != null) assertEquals(ratio, c.width / c.height, ratio * 0.02f)
            }
        }
    }

    // endregion

    // region Câmera e tela cheia

    @Test fun proporcaoDaCameraAcompanhaAPosicaoDoCelular() {
        for (ratio in ShotRatio.entries) for (photo in listOf(4 / 3f, 3 / 4f)) {
            val crop = ratio.crop(photo)
            val result = crop.width * photo / crop.height
            assertEquals(ratio.label, if (photo < 1) 1 / ratio.value else ratio.value, result, 1e-3f)
            assertTrue(crop.left >= -1e-6f && crop.top >= -1e-6f && crop.right <= 1.000001f && crop.bottom <= 1.000001f)
        }
    }

    @Test fun celularDeitadoGiraAFotoParaOLadoCerto() {
        assertEquals(listOf(0, 3, 2, 1, 0), listOf(0, 90, 180, 270, 359).map(::rotationFor)) // Surface.ROTATION_*
    }

    @Test fun fotoAmpliadaNaoSaiDaTela() {
        val size = Size(1000f, 2000f)
        assertEquals(Offset(500f, -1000f), limitPan(Offset(9000f, -9000f), 2f, size))
        assertEquals(Offset.Zero, limitPan(Offset(50f, 50f), 1f, size))
    }

    // endregion
}
