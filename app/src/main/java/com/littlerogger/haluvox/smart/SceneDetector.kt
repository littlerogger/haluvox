package com.littlerogger.haluvox.smart

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.littlerogger.haluvox.model.Scene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** O detector de rostos, um só para o app inteiro. */
internal object Faces {
    // O modo rápido deixa passar rostos frontais evidentes; como roda uma vez por foto, vale o modo preciso.
    val client by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build()) }
}

/** Detecção de cena com os modelos do ML Kit embutidos no APK: roda no aparelho, sem internet. */
class SceneDetector {
    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.35f).build())
    }

    /** Se um dos modelos falhar, o resto do app segue só com a análise de cor. */
    suspend fun detect(bitmap: Bitmap): Map<Scene, Float> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = HashMap<Scene, Float>()
        attempt {
            result += scenesFrom(labeler.process(image).await().associate { it.text to it.confidence })
        }
        attempt {
            val area = Faces.client.process(image).await().maxOfOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: 0
            val share = area / (bitmap.width * bitmap.height).toFloat()
            if (share > 0.01f) result.merge(Scene.PORTRAIT, if (share > 0.04f) 1.2f else 0.8f, ::maxOf)
        }
        return result
    }

    private inline fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("SceneDetector", "detecção indisponível", e)
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
    }

    internal companion object {
        /**
         * Soma as evidências: "Tableware" sozinho não prova que é comida, mas junto com "Cup" e "Cuisine" prova.
         * Ficam só as cenas com evidência suficiente e que não sejam muito mais fracas que a principal.
         */
        fun scenesFrom(labels: Map<String, Float>): Map<Scene, Float> {
            val score = HashMap<Scene, Float>()
            for ((text, confidence) in labels) {
                STRONG[text]?.let { score.merge(it, confidence, Float::plus) }
                WEAK[text]?.let { score.merge(it, confidence * 0.45f, Float::plus) }
            }
            val top = score.values.maxOrNull() ?: return emptyMap()
            return score.filterValues { it >= 0.6f && it >= top * 0.45f }.mapValues { minOf(it.value, 1.2f) }
        }

        private fun table(vararg rows: Pair<Scene, String>): Map<String, Scene> =
            rows.flatMap { (scene, names) -> names.split(", ").map { it to scene } }.toMap()

        private val STRONG = table(
            Scene.PORTRAIT to "Person, Selfie, Smile, Beard, Bride, Baby, Moustache, Bangs",
            Scene.SUNSET to "Sunset",
            Scene.BEACH to "Beach, Surfboard, Swimwear, Surfing, Lagoon, Swimming pool, Pool",
            Scene.NATURE to "Mountain, Forest, Waterfall, Lake, Jungle, River, Cliff, Rainbow, Canyon, Prairie, Desert, Farm",
            Scene.FLOWERS to "Flower, Petal, Bouquet",
            Scene.SNOW to "Snow, Glacier, Skiing, Snowboarding, Iceberg",
            Scene.CITY to "Skyscraper, Skyline, Street, Building, Bridge, Tower, Bus, Castle",
            Scene.NIGHT to "Fireworks, Nightclub, Aurora, Moon, Neon",
            Scene.PARTY to "Concert, Party, Carnival, Christmas, Stage",
            Scene.FOOD to "Food, Cuisine, Fast food, Cake, Pizza, Coffee, Meal, Bread, Sushi, Dessert, Lunch",
            Scene.PET to "Dog, Cat, Pet, Bird, Horse",
            Scene.INDOOR to "Room, Living room, Kitchen, Bathroom, Bed, Couch",
        )
        private val WEAK = table(
            Scene.PORTRAIT to "Skin, Hair, Eyelash, Gown, Tuxedo, Jacket, Jersey, Hat, Sunglasses, Dress, Fun",
            Scene.BEACH to "Boat, Pier, Lifeguard, Sand",
            Scene.NATURE to "Plant, Sky, Flora",
            Scene.FLOWERS to "Garden, Flora",
            Scene.SNOW to "Ice, Winter",
            Scene.CITY to "Road, Car, Vehicle, Train, Bicycle, Motorcycle",
            Scene.PARTY to "Event, Musical instrument, Balloon",
            Scene.FOOD to "Tableware, Cup, Fruit, Vegetable, Juice, Wine, Cutlery, Saucer",
            Scene.PET to "Fur, Herd",
            Scene.INDOOR to "Desk, Chair, Curtain, Shelf, Museum",
        )
    }
}
