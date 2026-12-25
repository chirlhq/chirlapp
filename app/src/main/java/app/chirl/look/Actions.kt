package app.chirl.look

import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Height of a button with text. Android keeps the area that reacts to touch at 48 dp. */
val ACTION = 44.dp

/** The main action of a list. It floats in the corner, so the list keeps the whole width. */
@Composable
fun FloatingAction(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.tertiaryContainer,
    /** The only action of its page. */
    tall: Boolean = false,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.squish(touches, .93f),
        shape = Corners.button(if (tall) 64.dp else 56.dp),
        color = color,
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = if (tall) 64.dp else 56.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Large text on a narrow screen. Buttons side by side would break inside their words there. */
@Composable
fun cramped(): Boolean =
    LocalConfiguration.current.let { it.screenWidthDp / LocalDensity.current.fontScale < 260 }

/** Short labels under icons in a tight row. They grow a little, but never break inside a word. */
@Composable
fun Capped(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val most = if (cramped()) 1.1f else 1.3f
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, minOf(density.fontScale, most)),
        content = content,
    )
}

/** Calls the person in a list row. */
@Composable
fun RowCall(label: String, tap: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        Modifier.size(48.dp).squish(touches, .85f),
        shape = Corners.button(48.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Glyph.Phone, label, Modifier.size(22.dp)) }
    }
}

/** A list with its action. [list] must use the padding, so its last row is never covered. */
@Composable
fun ColumnScope.ListWithAction(
    text: String,
    icon: ImageVector,
    tap: () -> Unit,
    show: Boolean = true,
    /** Space beside the action, for a list that reaches the screen edge. */
    side: Dp = 0.dp,
    tall: Boolean = false,
    /** A quieter action beside it. */
    also: @Composable () -> Unit = {},
    list: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val still = LocalReducedMotion.current
    Box(Modifier.weight(1f).fillMaxWidth()) {
        list(PaddingValues(bottom = if (show) (if (cramped()) 152.dp else 96.dp) else 28.dp))
        if (show) {
            // The list fades out behind the action. Taps still reach it.
            val page = MaterialTheme.colorScheme.background
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (cramped()) 160.dp else 104.dp)
                    .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), .4f to page))
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            show,
            Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = 24.dp),
            enter =
                if (still) EnterTransition.None
                else fadeIn(tween(160)) + scaleIn(spring(.7f, 420f), .8f),
            exit =
                if (still) ExitTransition.None else fadeOut(tween(100)) + scaleOut(tween(100), .8f),
        ) {
            if (cramped())
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    also()
                    FloatingAction(text, icon, tall = tall, tap = tap)
                }
            else
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    also()
                    FloatingAction(text, icon, tall = tall, tap = tap)
                }
        }
    }
}
