package app.chirl.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/* Rows with a small icon and one line. */

/** One thing to do, in a sheet about a person, a call or a text. */
@Composable
internal fun SheetRow(icon: ImageVector, title: String, danger: Boolean = false, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(tap, Modifier.fillMaxWidth(), shape = Corners.Tile, color = colors.surfaceContainer, contentColor = if (danger) colors.error else colors.onSurface) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** The same on the ground of a page, quieter than a [ChirlRow]: a place to look, or a question to ask. */
@Composable
internal fun LinkRow(icon: ImageVector, title: String, tap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().bleed().clip(Corners.Row).clickable(role = Role.Button, onClick = tap)
            .heightIn(min = 56.dp).padding(horizontal = 6.dp + Bleed, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

/** The grey tile of a row that is about a thing. For a number that nobody has saved it has the shape of a [face]. */
@Composable
internal fun QuietLead(icon: ImageVector, face: Boolean = false) =
    Lead(icon, MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant, if (face) Pebble else Corners.Tile)

/** A row that lights up across the whole page. Give [row] its modifier, so its words stay in line. */
@Composable
internal fun Wide(row: @Composable (Modifier) -> Unit) = Box(Modifier.bleed()) { row(Modifier.padding(horizontal = Bleed)) }
