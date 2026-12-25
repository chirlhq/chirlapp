package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/* What is new, small and green. */

/** The bell of a header. Its dot says that something came since the last look, and [says] says it in words. */
@Composable
internal fun NewsBell(fresh: Boolean, says: String, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SpringIconButton(open) {
        Box {
            Icon(Glyph.Bell, says)
            if (fresh)
                Box(
                    Modifier.align(Alignment.TopEnd).offset(3.dp, (-2).dp).size(13.dp)
                        .background(colors.background, CircleShape).padding(2.dp).background(colors.primary, CircleShape)
                )
        }
    }
}

/**
 * When, at the end of a row, level with its name. Under it is how many are new, and then both are green.
 */
@Composable
internal fun NewAt(time: String, count: Int = 0) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.clearAndSetSemantics { contentDescription = time + if (count > 0) ", $count new" else "" },
        Arrangement.spacedBy(2.dp),
        Alignment.End,
    ) {
        Text(time, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = if (count > 0) colors.primary else colors.onSurfaceVariant)
        // The empty place keeps every time in line.
        Box(
            if (count > 0) Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).background(colors.primary, CircleShape).padding(horizontal = 6.dp)
            else Modifier.size(22.dp),
            Alignment.Center,
        ) {
            if (count > 0) Text(if (count > 99) "99+" else "$count", maxLines = 1, style = MaterialTheme.typography.labelSmall, color = colors.onPrimary)
        }
    }
}
