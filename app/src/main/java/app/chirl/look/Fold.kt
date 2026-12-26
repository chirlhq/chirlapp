package app.chirl.look

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch

/* Where the screen folds, and which half of it the buttons go to. */

/** A fold or a hinge across the window, in dp. */
internal data class Fold(
    /** It runs from top to bottom, as on a phone that opens like a book. */
    val upright: Boolean,
    /** Where it begins and ends, from the left or from the top. Both are the same for a crease. */
    val from: Float,
    val to: Float,
    /** Half folded, or two screens with a hinge between them. */
    val apart: Boolean,
)

/** How a call page stands around a fold, in dp. */
internal sealed interface Halves {
    /** Who it is on one side, the buttons on the other. */
    data class Beside(val left: Float, val gap: Float, val right: Float) : Halves

    /** Who it is above, the buttons on the half that lies on the table. */
    data class Above(val top: Float, val gap: Float, val bottom: Float) : Halves
}

/** A half that is narrower than this breaks the words under the buttons. */
private const val NARROW = 300f
/** The least that the caller needs, and the least that the buttons need. */
private const val LOW_CALLER = 180f
private const val LOW_BUTTONS = 280f

/** Null when the page should stand as it does without a fold. All values are in dp. */
internal fun halves(fold: Fold?, width: Float, height: Float): Halves? =
    when {
        fold == null || fold.from < 0f || fold.to < fold.from -> null
        // A thumb cannot press well on a crease, so the buttons leave an upright one also when it lies flat.
        fold.upright ->
            Halves.Beside(fold.from, fold.to - fold.from, width - fold.to).takeIf { it.left >= NARROW && it.right >= NARROW }
        // Lying flat, the tray stands below the middle on its own.
        fold.apart ->
            Halves.Above(fold.from, fold.to - fold.from, height - fold.to).takeIf { it.top >= LOW_CALLER && it.bottom >= LOW_BUTTONS }
        else -> null
    }

/** Set by a picture, because the emulator does not fold. */
internal val LocalFold = compositionLocalOf<Fold?> { null }

private tailrec fun Context.activity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

/** The fold in this window in dp of the current density, or null. It changes while the phone is folded. */
@Composable
internal fun rememberFold(): Fold? {
    LocalFold.current?.let { return it }
    val activity = LocalContext.current.activity() ?: return null
    val density = LocalDensity.current.density
    val found =
        produceState<FoldingFeature?>(null, activity) {
            try {
                WindowInfoTracker.getOrCreate(activity)
                    .windowLayoutInfo(activity)
                    .catch { emit(WindowLayoutInfo(emptyList())) }
                    .collect { value = it.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Some makers ship a broken fold service. A call page must open all the same.
                value = null
            }
        }
    val feature = found.value ?: return null
    val upright = feature.orientation == FoldingFeature.Orientation.VERTICAL
    val bounds = feature.bounds
    return Fold(
        upright,
        (if (upright) bounds.left else bounds.top) / density,
        (if (upright) bounds.right else bounds.bottom) / density,
        feature.isSeparating,
    )
}
