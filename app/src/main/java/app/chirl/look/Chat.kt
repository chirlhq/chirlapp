package app.chirl.look

import androidx.compose.foundation.background

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/* What stands between the bubbles of a conversation. */

/** A call between texts: which way it went in the person's colour, how long, and when. */
@Composable
internal fun TalkPill(icon: ImageVector, words: String, detail: String, color: Color, ink: Color, alert: Boolean = false, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        tap,
        shape = Corners.Tile,
        color = colors.background,
        contentColor = colors.onSurface,
        border = androidx.compose.foundation.BorderStroke(1.5.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).background(color, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), ink) }
            Column(Modifier.weight(1f, fill = false)) {
                Text(words, style = MaterialTheme.typography.titleSmall, color = if (alert) colors.error else colors.onSurface)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** Your own words about someone. They stand apart from the bubbles, because the other side never sees them. */
@Composable
internal fun OnlyYou(words: String, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(open, Modifier.fillMaxWidth(), shape = Corners.Note, color = colors.surfaceContainer, contentColor = colors.onSurface) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(colors.tertiaryContainer, Corners.button(40.dp)), Alignment.Center) {
                Icon(Glyph.Note, null, Modifier.size(20.dp), colors.onTertiaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text("Only you see this", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(words, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall.copy(fontWeight = null))
            }
        }
    }
}

/** One thing you can add or do, with what it means under it. */
@Composable
internal fun AskRow(icon: ImageVector, title: String, detail: String, enabled: Boolean = true, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        tap,
        Modifier.fillMaxWidth(),
        enabled,
        Corners.Tile,
        colors.surfaceContainer,
        colors.onSurface.copy(alpha = if (enabled) 1f else .45f),
    ) {
        Row(
            Modifier.heightIn(min = 66.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** A quiet line in the header of a chat or a person: what comes next with them. */
@Composable
internal fun NextStrip(icon: ImageVector, strong: String, rest: String, quiet: Boolean = false, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(open, Modifier.fillMaxWidth(), shape = Corners.Tile, color = if (quiet) colors.surfaceContainerLow else colors.surfaceContainerLowest, contentColor = colors.onSurface) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                    append(strong)
                    pop()
                    append(rest)
                },
                Modifier.weight(1f),
                maxLines = if (cramped()) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Onward()
        }
    }
}
