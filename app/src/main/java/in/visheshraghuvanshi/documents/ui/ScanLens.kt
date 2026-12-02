package `in`.visheshraghuvanshi.documents.ui

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import `in`.visheshraghuvanshi.documents.R
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One choice in the lens picker. [default] is the camera the scanner starts with (the main, 1× one). */
data class Lens(val key: String, val label: String, val description: Int, val selector: CameraSelector, val zoom: Float?, val default: Boolean)

suspend fun awaitCameraProvider(ctx: Context): ProcessCameraProvider = suspendCancellableCoroutine { c ->
    val f = ProcessCameraProvider.getInstance(ctx)
    f.addListener({ c.resume(f.get()) }, ContextCompat.getMainExecutor(ctx))
}

private fun times(v: Float): String = if (v % 1f == 0f) "${v.toInt()}×" else "$v×"

private fun descriptionFor(ratio: Float): Int = when {
    ratio < 0.8f -> R.string.lens_ultrawide
    ratio < 1.7f -> R.string.lens_main
    else -> R.string.lens_tele
}

/**
 * The lenses of the back camera. Phones that expose their physical back cameras to apps (ultra-wide, main, telephoto) give one choice per
 * distinct focal length; phones that only expose one "logical" camera give zoom stops across its range, which switch lens on their own on
 * multi-camera devices (0.5× is the ultra-wide one). Returns an empty list when there is nothing to choose.
 */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])   // a Java opt-in marker: Kotlin's @OptIn has no effect on it
fun describeLenses(provider: ProcessCameraProvider, bound: Camera): List<Lens> {
    class Cam(val id: String, val equivalentMm: Float)
    val cams = runCatching {
        provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }.mapNotNull { info ->
            val c2 = Camera2CameraInfo.from(info)
            val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
            val sensor = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (focal == null || sensor == null || sensor.width <= 0f || sensor.height <= 0f) null
            else Cam(c2.cameraId, focal * 43.27f / hypot(sensor.width, sensor.height))   // 35 mm equivalent focal length
        }.sortedBy { it.equivalentMm }
    }.getOrDefault(emptyList())
    val distinct = ArrayList<Cam>()
    for (c in cams) if (distinct.none { abs(it.equivalentMm - c.equivalentMm) / it.equivalentMm < 0.08f }) distinct += c
    if (distinct.size >= 2) {
        val main = distinct.minBy { abs(it.equivalentMm - 26f) }
        return distinct.map { c ->
            val ratio = c.equivalentMm / main.equivalentMm
            val shown = if (ratio < 0.95f) (ratio * 10).roundToInt() / 10f else (ratio * 2).roundToInt() / 2f
            val selector = CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == c.id } }.build()
            Lens(c.id, times(shown), descriptionFor(ratio), selector, null, c === main)
        }
    }
    val zoom = bound.cameraInfo.zoomState.value
    val min = zoom?.minZoomRatio ?: 1f
    val max = zoom?.maxZoomRatio ?: 1f
    val stops = buildList {
        if (min < 0.95f) add((min * 10).roundToInt() / 10f)
        add(1f)
        listOf(2f, 3f, 5f).filter { it <= max + 0.01f }.forEach { add(it) }
    }.distinct().take(5)
    if (stops.size < 2) return emptyList()
    return stops.map { z -> Lens("z$z", times(z), descriptionFor(z), CameraSelector.DEFAULT_BACK_CAMERA, z, z == 1f) }
}
