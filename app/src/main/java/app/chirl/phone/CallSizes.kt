package app.chirl.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The screen that the call boards are drawn for. */
private const val BOARD_WIDTH = 412f
private const val BOARD_HEIGHT = 892f

/** How much larger than the boards this screen is. It never shrinks, so every button stays easy to hit. */
internal fun callScale(width: Int, height: Int): Float =
    // Lying down there is little height, and the page has its own layout for that.
    if (height < 480) 1f else minOf(width / BOARD_WIDTH, height / BOARD_HEIGHT).coerceIn(1f, 1.4f)

/**
 * The parts of a call page that follow the height of the screen. [room] is that height for the text
 * size in use, so large text takes from the buttons before anything is cut off.
 */
internal class CallSizes(val room: Float) {
    private fun share(part: Float, least: Float, most: Float): Dp = (room * part).coerceIn(least, most).dp

    /** A button that holds only its icon. The word stands under it. */
    val tile = share(.08f, 56f, 76f)
    /** A button that holds a word, such as Done. */
    val pill = share(.076f, 56f, 76f)
    /** Slide or tap to answer. */
    val answer = share(.104f, 72f, 104f)

    /** A picture takes only what the words and buttons leave, so it shrinks first on a short screen. */
    private fun picture(least: Float, most: Float, part: Float): Dp =
        (least + (room - 640f) * part).coerceIn(least, most).dp

    /** The caller, while nothing else matters. */
    val caller = picture(84f, 240f, .78f)
    /** The person being called, above the reasons to text. */
    val callee = picture(64f, 160f, .4f)
}

internal val LocalCallSizes = staticCompositionLocalOf { CallSizes(BOARD_HEIGHT) }

/** Draws a call page as large as its board would be on this screen. Everything inside grows alike. */
@Composable
internal fun CallFit(content: @Composable () -> Unit) {
    val screen = LocalConfiguration.current
    val own = LocalDensity.current
    val by = callScale(screen.screenWidthDp, screen.screenHeightDp)
    val sizes = remember(screen.screenHeightDp, by, own.fontScale) { CallSizes(screen.screenHeightDp / by / own.fontScale) }
    CompositionLocalProvider(
        LocalDensity provides Density(own.density * by, own.fontScale),
        LocalCallSizes provides sizes,
        content = content,
    )
}
