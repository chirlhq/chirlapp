package app.chirl.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Something to pay: the yellow dot with its day, and the amount where the eye runs down. */
@Composable
internal fun DueItem(icon: ImageVector, title: String, due: String, amount: String, late: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().bleed().clip(Corners.Row).clickable(role = Role.Button, onClick = open)
            .heightIn(min = 72.dp).padding(horizontal = 4.dp + Bleed, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Lead(icon, colors.surfaceContainer, colors.onSurface)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            if (late) Text(due, style = MaterialTheme.typography.labelLarge, color = colors.error) else DueLine(due)
            // Beside large words there is no room for it.
            if (cramped()) Sum(amount)
        }
        if (!cramped()) Sum(amount)
    }
}

/** One large sum that opens more about it. */
@Composable
internal fun BigSum(title: String, amount: String, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().bleed().clip(Corners.Row).clickable(role = Role.Button, onClick = open)
            .heightIn(min = 88.dp).padding(horizontal = 4.dp + Bleed, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(amount, style = MaterialTheme.typography.headlineMedium)
        }
        Onward()
    }
}
