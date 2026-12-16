package dev.connect.app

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Height of a button with text. Android keeps the area that reacts to touch at 48 dp. */
val ACTION = 44.dp

/** The main action of a list. It floats in the corner, so the list keeps the whole width. */
@Composable
fun FloatingAction(text: String, icon: ImageVector, modifier: Modifier = Modifier, tap: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.squish(touches, .93f),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        shadowElevation = 3.dp,
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Calls the person in a list row. Plain, so a long list stays calm. */
@Composable
fun RowCall(label: String, tap: () -> Unit) {
    SpringIconButton(tap) {
        Icon(
            Icons.Outlined.Phone,
            label,
            Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** A list with its action. [list] must use the padding, so its last row is never covered. */
@Composable
fun ColumnScope.ListWithAction(
    text: String,
    icon: ImageVector,
    tap: () -> Unit,
    show: Boolean = true,
    /** A quieter action beside it. */
    also: @Composable () -> Unit = {},
    list: @Composable (PaddingValues) -> Unit,
) {
    val still = LocalReducedMotion.current
    Box(Modifier.weight(1f).fillMaxWidth()) {
        list(PaddingValues(bottom = if (show) 76.dp else 12.dp))
        androidx.compose.animation.AnimatedVisibility(
            show,
            Modifier.align(Alignment.BottomEnd).padding(bottom = 12.dp),
            enter =
                if (still) EnterTransition.None
                else fadeIn(tween(160)) + scaleIn(spring(.7f, 420f), .8f),
            exit =
                if (still) ExitTransition.None else fadeOut(tween(100)) + scaleOut(tween(100), .8f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                also()
                FloatingAction(text, icon, tap = tap)
            }
        }
    }
}
