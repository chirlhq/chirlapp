package app.chirl.look

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One of a few people side by side. [does] is what a tap does, for a screen reader. */
internal class Someone(val name: String, val does: String, val face: @Composable (Dp) -> Unit, val hold: () -> Unit, val tap: () -> Unit)

/** The people closest to you on one quiet ground, each one tap away. */
@Composable
internal fun FacePanel(people: List<Someone>, holdLabel: String) {
    Surface(Modifier.fillMaxWidth(), shape = Corners.Bar, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            people.forEach { one ->
                val touches = remember { MutableInteractionSource() }
                Column(
                    Modifier.weight(1f)
                        .squish(touches, .92f)
                        .combinedClickable(touches, null, role = Role.Button, onClickLabel = one.does, onLongClickLabel = holdLabel, onLongClick = one.hold, onClick = one.tap)
                        .heightIn(min = 96.dp),
                    Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    one.face(64.dp)
                    // Four names side by side have no room to grow far.
                    Capped { Text(one.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall) }
                }
            }
        }
    }
}
