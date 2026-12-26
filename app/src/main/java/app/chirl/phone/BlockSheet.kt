package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.chirl.look.ChirlSheet
import app.chirl.look.Glyph
import app.chirl.look.Joined
import app.chirl.look.Part

/**
 * Asks before blocking. Android throws a text from a blocked number away before any app sees it, so it is lost and
 * not only hidden, and this says so.
 */
@Composable
internal fun BlockSheet(name: String?, number: String, close: () -> Unit, block: () -> Unit) =
    ChirlSheet(if (name == null) "Block this number?" else "Block $name?", close, displayNumber(number).takeIf { name == null }) {
        Column {
            Line(Glyph.PhoneOff, "Their calls won’t ring")
            Line(Glyph.Message, "New texts from them are lost, also if you unblock later")
            Line(Glyph.Recent, "You can undo it in Spam and blocking")
        }
        Joined(
            listOf(Part("Cancel", tap = close), Part("Block", Glyph.Block, tap = block)),
            main = 1,
            height = 56.dp,
            strong = MaterialTheme.colorScheme.error,
            onStrong = MaterialTheme.colorScheme.onError,
        )
    }

@Composable
private fun Line(icon: ImageVector, words: String) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
