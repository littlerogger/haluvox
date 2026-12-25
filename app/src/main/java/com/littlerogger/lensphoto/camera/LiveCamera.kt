package com.littlerogger.lensphoto.camera

import android.content.Context
import android.view.Display
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.littlerogger.lensphoto.render.LiveRenderer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

/** Sessão da câmera: liga o CameraX ao [renderer] e cuida de foco, zoom, luz e disparo. */
class LiveCamera(private val context: Context, private val renderer: LiveRenderer) {
    private val sensor = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
    private val preview = Preview.Builder().setResolutionSelector(sensor).build()
    private val capture = ImageCapture.Builder().setResolutionSelector(sensor).build()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var mirrored = false

    val hasFlash get() = camera?.cameraInfo?.hasFlashUnit() == true

    /** Liga a câmera pedida; se o aparelho só tiver a outra, usa a outra. Devolve true se ficou na frontal. */
    suspend fun start(owner: LifecycleOwner, front: Boolean): Boolean {
        val provider = ProcessCameraProvider.awaitInstance(context).also { provider = it }
        val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        val selector = listOf(wanted, other).firstOrNull(provider::hasCamera) ?: throw IllegalStateException("sem câmera")
        preview.setSurfaceProvider(renderer::provide)
        provider.unbind(preview, capture)
        camera = provider.bindToLifecycle(owner, selector, preview, capture)
        mirrored = selector == CameraSelector.DEFAULT_FRONT_CAMERA
        return mirrored
    }

    fun stop() {
        provider?.unbind(preview, capture)
        camera = null
    }

    /** Posição em que o celular está sendo segurado, para a foto sair em pé (Surface.ROTATION_*). */
    fun turnTo(rotation: Int) { capture.targetRotation = rotation }

    /** Amplia multiplicando o zoom atual por [factor]; devolve o zoom resultante. */
    fun zoomBy(factor: Float): Float? {
        val state = camera?.cameraInfo?.zoomState?.value ?: return null
        val ratio = (state.zoomRatio * factor).coerceIn(state.minZoomRatio, state.maxZoomRatio)
        camera?.cameraControl?.setZoomRatio(ratio)
        return ratio
    }

    /** Foca e mede a luz no ponto [at] de uma área [area] que mostra o centro da imagem 4:3 da câmera. */
    fun focus(at: Offset, area: Size, display: Display) {
        val c = camera ?: return
        val full = whole(area)
        val point = DisplayOrientedMeteringPointFactory(display, c.cameraInfo, full.width, full.height)
            .createPoint(at.x + (full.width - area.width) / 2, at.y + (full.height - area.height) / 2)
        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(5, TimeUnit.SECONDS).build())
    }

    /** Clareia ou escurece, de -1 a 1 (até 2 pontos de luz, se o aparelho permitir). */
    fun brightness(value: Float) {
        val c = camera ?: return
        val state = c.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val index = (value * 2 / state.exposureCompensationStep.toFloat()).roundToInt()
        c.cameraControl.setExposureCompensationIndex(index.coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper))
    }

    /** Fotografa em alta resolução, sem filme. A foto da câmera frontal sai espelhada, como na tela. */
    suspend fun shoot(file: File, flash: Int): File = suspendCancellableCoroutine { cont ->
        capture.flashMode = flash
        val asSeen = ImageCapture.Metadata().apply { isReversedHorizontal = mirrored }
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).setMetadata(asSeen).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) { cont.resume(file) }
                override fun onError(e: ImageCaptureException) { cont.resumeWithException(e) }
            },
        )
    }

    companion object {
        /** Tamanho da imagem 4:3 inteira cuja parte do meio aparece em [area]. Em pé ela é mais alta que larga, inclusive quando a área é quadrada. */
        internal fun whole(area: Size): Size {
            val ratio = if (area.width <= area.height) 3 / 4f else 4 / 3f
            return Size(max(area.width, area.height * ratio), max(area.height, area.width / ratio))
        }
    }
}
