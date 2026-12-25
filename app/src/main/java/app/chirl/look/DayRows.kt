package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Rows that hang on something: on a day, or on an account. */

/** A date beside everything that happens on it. Only today is filled. */
@Composable
internal fun DayGroup(number: String, name: String, says: String, now: Boolean, rows: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = if (now) colors.onPrimary else colors.onSurface
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
        Capped {
            Column(
                Modifier.width(60.dp)
                    .heightIn(min = 64.dp)
                    .background(if (now) colors.primary else Color.Transparent, Corners.button(64.dp))
                    .semantics(mergeDescendants = true) {
                        heading()
                        contentDescription = says
                    },
                Arrangement.Center,
                Alignment.CenterHorizontally,
            ) {
                Text(number, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.headlineSmall.copy(lineHeight = 28.sp), color = ink)
                Text(name, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp), color = ink)
            }
        }
        Column(Modifier.weight(1f), content = rows)
    }
}

/** One thing on a day, with a small picture of what it is at the end. */
@Composable
internal fun DayRow(title: String, detail: String, icon: ImageVector, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(Corners.Row).clickable(role = Role.Button, onClick = open).heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Two(title, detail, Modifier.weight(1f))
        Icon(icon, null, Modifier.size(22.dp), colors.onSurfaceVariant)
    }
}

@Composable
private fun Two(title: String, detail: String, modifier: Modifier) =
    Column(modifier) {
        Text(
            title,
            maxLines = if (cramped()) 3 else 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
        )
        if (detail.isNotEmpty())
            Text(
                detail,
                maxLines = if (cramped()) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }

/** A row that hangs on the row above by a line, as payments hang on their account. */
@Composable
internal fun HangingRow(title: String, detail: String, trail: @Composable () -> Unit, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth()
            .drawBehind {
                // Under the middle of the tile above.
                val x = 30.dp.toPx().let { if (mirrored) size.width - it else it }
                drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
            .padding(start = 62.dp)
            .clip(Corners.Row)
            .clickable(role = Role.Button, onClick = open)
            .heightIn(min = 60.dp)
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Two(title, detail, Modifier.weight(1f))
        trail()
    }
}
