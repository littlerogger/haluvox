package com.littlerogger.haluvox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.Backing
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Recolor
import com.littlerogger.haluvox.smart.Brain
import com.littlerogger.haluvox.smart.Engine
import com.littlerogger.haluvox.smart.Enlarger
import com.littlerogger.haluvox.smart.Eraser
import com.littlerogger.haluvox.smart.ObjectFinder
import com.littlerogger.haluvox.smart.Painter
import com.littlerogger.haluvox.smart.Restorer
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** As IAs que vêm no app, rodando de verdade no aparelho. */
@RunWith(AndroidJUnit4::class)
class SmartTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val engine = Engine(context)

    /** Areia, com grão de verdade. */
    private fun sand(w: Int, h: Int): Bitmap {
        val random = Random(4)
        return Bitmap.createBitmap(IntArray(w * h) { i -> val n = random.nextInt(-16, 17); val d = i / w * 40 / h; Color.rgb(200 - d + n, 175 - d + n, 130 - d + n) }, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
    }

    /** Uma bola vermelha sobre a areia, para ver se o grão volta quando ela some. */
    private fun beach(w: Int, h: Int): Bitmap {
        val out = sand(w, h)
        Canvas(out).drawCircle(w * 0.6f, h * 0.45f, w * BALL, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(205, 30, 35) })
        return out
    }

    private fun reddest(photo: Bitmap) = Photos.pixels(photo).maxOf { Color.red(it) - Color.green(it) }

    /** Quanto os vizinhos diferem entre si em volta da bola: o grão. */
    private fun grain(photo: Bitmap, cx: Float): Double {
        val x0 = (photo.width * cx).toInt(); val y0 = (photo.height * 0.45f).toInt()
        var sum = 0.0
        for (y in 0 until 60) for (x in 0 until 60) sum += abs(Color.green(photo.getPixel(x0 + x - 30, y0 + y - 30)) - Color.green(photo.getPixel(x0 + x - 29, y0 + y - 30)))
        return sum / 3600
    }

    private fun ball(w: Int, h: Int) = Silhouette.of(BooleanArray(w * h) { i -> hypot(i % w + 0.5f - w * 0.6f, i / w + 0.5f - h * 0.45f) < w * BALL }, w, h)

    /** Um arquivo trocado ou uma entrada fora de ordem só apareceria como um resultado ruim: aqui aparece na hora. */
    @Test fun cadaIAAceitaOQueOAppManda() = runBlocking<Unit> {
        val seen = ObjectFinder.SIDE * ObjectFinder.SIDE * 3
        val features = listOf(384 * 384 * 16, 192 * 192 * 24, 96 * 96 * 40, 48 * 48 * 80, 24 * 24 * 192)
        val square = Backing.SIZE * Backing.SIZE
        assertEquals(listOf(seen) to features, engine.sizes(Brain.LOOK))
        assertEquals(listOf(seen) + features to listOf(seen / 3), engine.sizes(Brain.TOUCH))
        assertEquals(listOf(Enlarger.TILE * Enlarger.TILE * 3) to listOf(Enlarger.TILE * Enlarger.TILE * 48), engine.sizes(Brain.ENLARGE))
        assertEquals("a foto e o buraco, nessa ordem", listOf(square * 3, square) to listOf(square * 3), engine.sizes(Brain.REBUILD))
        assertEquals("o mapa do estrago e a grade de cor, nessa ordem", listOf(Restorer.TILE * Restorer.TILE * 3) to listOf(Restorer.TILE * Restorer.TILE, Recolor.SIZE), engine.sizes(Brain.RESTORE))
        engine.rest()
        assertTrue("a grande sai da memória", !engine.awake(Brain.REBUILD))
    }

    @Test fun oRiscoSomeEORestoFica() = runBlocking<Unit> {
        val w = 480; val h = 360
        val clean = sand(w, h)
        val old = clean.copy(Bitmap.Config.ARGB_8888, true)
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 3f }
        Canvas(old).run { drawLine(60f, 0f, 110f, 360f, white); drawLine(0f, 300f, 480f, 250f, white) }
        val restorer = Restorer(context, engine, Eraser(context, engine))
        val name = "teste-" + SystemClock.elapsedRealtime()
        val (large, small) = restorer.mend(old, old, name)
        assertTrue("sem foto grande, as duas são a mesma", large === small)
        fun apart(a: Bitmap, x: Int, y: Int) = abs(Color.blue(a.getPixel(x, y)) - Color.blue(clean.getPixel(x, y)))
        val line = (10 until 350 step 5).map { y -> 60 + y * 50 / 360 to y }
        val before = line.map { (x, y) -> apart(old, x, y) }.average(); val after = line.map { (x, y) -> apart(large, x, y) }.average()
        assertTrue("o risco: $before -> $after", after < before * 0.5)
        val still = Photos.pixels(large).zip(Photos.pixels(old)).count { (a, b) -> a == b } / (w * h).toFloat()
        assertTrue("mudou a foto além do risco: $still", still > 0.85f)
        // A cor é uma conta suave: não cria borda onde não havia.
        val tinted = restorer.tint(large, old, name, 1f)
        val step = (1 until w).maxOf { x -> abs((Color.green(tinted.getPixel(x, 20)) - Color.green(large.getPixel(x, 20))) - (Color.green(tinted.getPixel(x - 1, 20)) - Color.green(large.getPixel(x - 1, 20)))) }
        assertTrue("degrau de $step", step <= 24)
    }

    @Test fun semABaixarOColorirAvisaEmVezDeFalhar() = runBlocking<Unit> {
        if (engine.has(Brain.PAINT)) return@runBlocking
        val photo = beach(64, 48)
        val said = try { Painter(context, engine).paint(photo, photo, "teste-" + SystemClock.elapsedRealtime(), 1f); null } catch (e: Painter.Unable) { e.message }
        assertEquals(context.getString(R.string.paint_missing), said)
    }

    @Test fun umToqueAchaOObjetoInteiro() = runBlocking<Unit> {
        val shape = ObjectFinder(engine).find(beach(1200, 900), listOf(0.6f, 0.45f))
        assertNotNull("não achou a bola", shape)
        val real = ball(shape!!.w, shape.h).toBits()
        val found = shape.toBits()
        val both = real.indices.count { real[it] && found[it] }; val any = real.indices.count { real[it] || found[it] }
        assertTrue("silhueta ${both / any.toFloat()}", both > any * 0.9)
    }

    @Test fun oFundoVoltaComOGraoDaFoto() = runBlocking<Unit> {
        val big = beach(2400, 1800)
        val guide = Bitmap.createScaledBitmap(big, 1600, 1200, true)
        val shelf = File(context.cacheDir, "fundos").apply { deleteRecursively() }
        val eraser = Eraser(context, engine)
        val stroke = Stroke(emptyList(), 0.03f, ball(640, 480), rebuilt = true)
        assertTrue("a bola estava lá", reddest(big) > 150)
        val out = eraser.erase(big, guide, listOf(stroke), "teste")
        assertEquals(2400, out.width)
        assertTrue("sobrou vermelho: ${reddest(out)}", reddest(out) < 95)
        assertEquals("longe da bola nada muda", big.getPixel(100, 1700), out.getPixel(100, 1700))
        val near = grain(out, 0.6f); val far = grain(big, 0.25f)
        assertTrue("o grão não voltou: $near contra $far", near > far * 0.6)
        assertEquals("o fundo fica guardado", 1, shelf.list()!!.size)
        engine.rest()

        val start = SystemClock.elapsedRealtime()
        assertTrue("igual da segunda vez", eraser.erase(big, guide, listOf(stroke), "teste").sameAs(out))
        assertTrue("a IA foi chamada de novo", !engine.awake(Brain.REBUILD))
        Log.i("Haluvox", "de novo em ${SystemClock.elapsedRealtime() - start} ms")
    }

    @Test fun aumentarGuardaAFotoEOTamanho() = runBlocking<Unit> {
        val small = Bitmap.createScaledBitmap(beach(400, 300), 100, 76, true)
        var last = 0f
        val big = Enlarger(engine).enlarge(small, 4) { last = it }
        assertEquals(400 to 304, big.width to big.height)
        assertEquals(1f, last, 0f)
        val back = Bitmap.createScaledBitmap(big, 100, 76, true)
        val off = Photos.pixels(small).zip(Photos.pixels(back)) { a, b -> abs(Color.green(a) - Color.green(b)) }.average()
        assertTrue("a foto mudou: $off", off < 9)
    }

    private companion object { const val BALL = 0.11f }
}
