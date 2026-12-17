package dev.connect.app.phone

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A camera of this phone, read through Camera2. [sizes] are the pictures it can draw on screen. */
internal class Lens(val id: String, val front: Boolean, val sizes: List<Pair<Int, Int>>)

internal object Lenses {
    /** Null until read. It takes a moment, so it never happens while a camera is being switched. */
    @Volatile
    var known: List<Lens>? = null
        private set

    suspend fun load(context: Context): List<Lens> =
        known
            ?: withContext(Dispatchers.IO) {
                try {
                    val manager = context.getSystemService(CameraManager::class.java)
                    manager.cameraIdList
                        .map { id ->
                            val about = manager.getCameraCharacteristics(id)
                            Lens(
                                id,
                                about[CameraCharacteristics.LENS_FACING] ==
                                    CameraCharacteristics.LENS_FACING_FRONT,
                                about[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
                                    ?.getOutputSizes(SurfaceTexture::class.java)
                                    ?.map { it.width to it.height }
                                    .orEmpty(),
                            )
                        }
                        .also { if (it.isNotEmpty()) known = it }
                } catch (_: Exception) {
                    emptyList()
                }
            }
}

/**
 * A sharp size with the shape that the network uses, so that our own picture shows what is sent.
 * Without one the camera picks whatever is nearest to the view, which is very small for a corner.
 */
internal fun previewSize(sizes: List<Pair<Int, Int>>, sent: Pair<Int, Int>): Pair<Int, Int> {
    val long = max(sent.first, sent.second)
    val short = min(sent.first, sent.second)
    val shape = long.toFloat() / short
    val fitting =
        sizes
            .filter { (w, h) -> w >= h && w in long..1280 && abs(w.toFloat() / h - shape) < .02f }
            .sortedBy { it.first }
    return fitting.firstOrNull { it.first >= 960 } ?: fitting.lastOrNull() ?: (long to short)
}

/** How to draw a picture that Android first stretches over the whole view. */
internal data class Placement(val x: Float, val y: Float, val degrees: Float, val width: Float, val height: Float)

/**
 * Keeps the shape of the picture. It fills the view if that hides only a little. Otherwise all of it
 * stays visible, because filling a tall screen would cut off nearly half of it and look zoomed in.
 * [turn] is the rotation of the display in quarter turns, for a picture that does not follow it.
 */
internal fun place(view: Pair<Int, Int>, picture: Pair<Int, Int>, turn: Int = 0, fill: Boolean = false): Placement {
    val (w, h) = picture
    val sideways = turn % 2 != 0
    val wide = view.first / (if (sideways) h else w).toFloat()
    val tall = view.second / (if (sideways) w else h).toFloat()
    val fills = fill || max(wide, tall) / min(wide, tall) < 1.25f
    val scale = if (fills) max(wide, tall) else min(wide, tall)
    return Placement(
        w * scale / view.first,
        h * scale / view.second,
        -90f * turn,
        (if (sideways) h else w) * scale,
        (if (sideways) w else h) * scale,
    )
}
