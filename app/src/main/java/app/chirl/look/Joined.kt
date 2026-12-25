package app.chirl.look

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One button of a [Joined] row. [says] is for a screen reader, when the label alone is not enough. */
internal class Part(
    val label: String,
    val icon: ImageVector? = null,
    val says: String? = null,
    /** How much of the width it takes. 0 is a narrow button with only an icon. */
    val share: Float = 1f,
    val enabled: Boolean = true,
    /** Null for an action that happens at once. */
    val chosen: Boolean? = null,
    /** Red words, for what is hard to take back. */
    val danger: Boolean = false,
    val tap: () -> Unit,
)

/**
 * Two or three actions that belong together, joined into one bar. [main] is the one that fills
 * with the main colour, or -1 for none. With large text they stand under each other, so no word
 * breaks. A [tall] bar has its icons on top.
 */
@Composable
internal fun Joined(
    parts: List<Part>,
    quiet: Color = MaterialTheme.colorScheme.surfaceContainer,
    main: Int = 0,
    height: Dp = 52.dp,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    strong: Color = MaterialTheme.colorScheme.primary,
    onStrong: Color = MaterialTheme.colorScheme.onPrimary,
    tall: Boolean = false,
) {
    val tight = cramped()
    val tallest = if (tall) 84.dp else height
    @Composable
    fun Piece(i: Int, part: Part, modifier: Modifier) {
        val touches = remember { MutableInteractionSource() }
        Surface(
            part.tap,
            modifier
                .squish(touches, .96f)
                .alpha(if (part.enabled) 1f else .45f)
                .semantics {
                    part.says?.let { contentDescription = it }
                    part.chosen?.let { selected = it }
                },
            part.enabled,
            if (tight) Corners.button(tallest) else Corners.beside(i, parts.size, Corners.round(tallest)),
            if (i == main) strong else quiet,
            if (i == main) onStrong else if (part.danger) MaterialTheme.colorScheme.error else ink,
            interactionSource = touches,
        ) {
            val icon: @Composable () -> Unit = {
                part.icon?.let {
                    Icon(
                        it,
                        if (part.label.isEmpty()) part.says else null,
                        Modifier.size(if (part.label.isEmpty() || tall) 24.dp else 20.dp),
                    )
                }
            }
            if (tall && !tight)
                Column(
                    Modifier.heightIn(min = 84.dp).padding(horizontal = 4.dp, vertical = 10.dp),
                    Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    icon()
                    Text(part.label, maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                }
            else
                Row(
                    Modifier.heightIn(min = height).padding(horizontal = 8.dp),
                    Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                    Alignment.CenterVertically,
                ) {
                    icon()
                    if (part.label.isNotEmpty())
                        Text(part.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
        }
    }
    if (tight)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEachIndexed { i, part -> Piece(i, part, Modifier.fillMaxWidth()) }
        }
    else
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEachIndexed { i, part ->
                Piece(i, part, if (part.share == 0f) Modifier.width(64.dp) else Modifier.weight(part.share))
            }
        }
}

/**
 * What can be done about the row above: the same width and height for each, and an icon on each.
 * The first one is the likely one, so it is light green.
 */
@Composable
internal fun RowActions(parts: List<Part>) =
    Joined(
        parts,
        height = 48.dp,
        strong = MaterialTheme.colorScheme.secondaryContainer,
        onStrong = MaterialTheme.colorScheme.onSecondaryContainer,
    )
