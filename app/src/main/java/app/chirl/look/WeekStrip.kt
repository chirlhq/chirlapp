package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One day of a [WeekStrip]. [says] is the whole day for a screen reader, with what is on it. */
internal class StripDay(val name: String, val number: String, val says: String)

/** Seven days side by side, with small faces under each. One of them is lit. */
@Composable
internal fun WeekStrip(
    days: List<StripDay>,
    chosen: Int,
    modifier: Modifier = Modifier,
    choose: (Int) -> Unit,
    /** At most two small faces, 24 high. */
    faces: @Composable RowScope.(Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Seven columns have no room to grow with large text.
    Capped {
        Row(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp).selectableGroup(), Arrangement.spacedBy(2.dp)) {
            days.forEachIndexed { i, day ->
                Column(
                    Modifier.weight(1f)
                        .clip(Corners.Tile)
                        .background(if (i == chosen) colors.surfaceContainer else Color.Transparent)
                        .selectable(i == chosen, role = Role.Tab) { choose(i) }
                        .semantics(mergeDescendants = true) { contentDescription = day.says }
                        .padding(vertical = 9.dp),
                    Arrangement.spacedBy(3.dp),
                    Alignment.CenterHorizontally,
                ) {
                    Text(day.name, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(day.number, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.silent().height(24.dp), Arrangement.spacedBy((-7).dp), Alignment.CenterVertically) { faces(i) }
                }
            }
        }
    }
}
