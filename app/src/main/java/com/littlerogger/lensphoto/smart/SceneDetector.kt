package com.littlerogger.lensphoto.smart

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.littlerogger.lensphoto.model.Scene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Detecção de cena com os modelos do ML Kit embutidos no APK: roda no aparelho, sem internet. */
class SceneDetector {
    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.55f).build())
    }
    private val faces by lazy { FaceDetection.getClient() }

    /** Se um dos modelos falhar, o resto do app segue só com a análise de cor. */
    suspend fun detect(bitmap: Bitmap): Map<Scene, Float> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = HashMap<Scene, Float>()
        attempt {
            for (label in labeler.process(image).await()) {
                LABELS[label.text]?.let { result.merge(it, label.confidence, ::maxOf) }
            }
        }
        attempt {
            val area = faces.process(image).await().maxOfOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: 0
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

    private companion object {
        val LABELS: Map<String, Scene> = buildMap {
            fun map(scene: Scene, vararg names: String) = names.forEach { put(it, scene) }
            map(Scene.PORTRAIT, "Person", "Selfie", "Smile", "Beard", "Eyelash", "Bride", "Baby", "Skin", "Moustache", "Hair", "Tuxedo", "Gown", "Bangs")
            map(Scene.SUNSET, "Sunset")
            map(Scene.BEACH, "Beach", "Surfboard", "Swimwear", "Lifeguard", "Pier", "Surfing", "Lagoon", "Swimming pool", "Pool", "Boat")
            map(Scene.NATURE, "Mountain", "Forest", "Waterfall", "Lake", "Jungle", "River", "Cliff", "Rainbow", "Canyon", "Plant", "Prairie", "Desert", "Sky", "Farm")
            map(Scene.FLOWERS, "Flower", "Petal", "Garden", "Flora", "Bouquet")
            map(Scene.SNOW, "Snow", "Glacier", "Skiing", "Snowboarding", "Ice", "Iceberg", "Winter")
            map(Scene.CITY, "Skyscraper", "Road", "Building", "Bridge", "Tower", "Car", "Bus", "Skyline", "Street", "Vehicle", "Train", "Castle", "Bicycle", "Motorcycle")
            map(Scene.NIGHT, "Fireworks", "Nightclub", "Aurora", "Moon", "Neon", "Star", "Space")
            map(Scene.PARTY, "Concert", "Party", "Event", "Musical instrument", "Christmas", "Carnival", "Stage")
            map(Scene.FOOD, "Food", "Cuisine", "Fast food", "Cake", "Fruit", "Vegetable", "Pizza", "Coffee", "Cup", "Meal", "Bread", "Sushi", "Dessert", "Lunch", "Tableware", "Juice")
            map(Scene.PET, "Dog", "Cat", "Pet", "Cat food", "Bird", "Horse", "Herd")
            map(Scene.INDOOR, "Room", "Couch", "Bed", "Desk", "Chair", "Curtain", "Bathroom", "Kitchen", "Living room", "Museum", "Interior")
        }
    }
}
