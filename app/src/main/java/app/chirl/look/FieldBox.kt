package app.chirl.look

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A label and its value in one grey box. [modifier] is for the words, such as a focus requester. */
@Composable
internal fun FieldBox(
    icon: ImageVector,
    label: String,
    value: String,
    change: (String) -> Unit,
    modifier: Modifier = Modifier,
    problem: String? = null,
    options: KeyboardOptions = KeyboardOptions.Default,
    trail: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val touches = remember { MutableInteractionSource() }
    val writing by touches.collectIsFocusedAsState()
    Surface(Modifier.fillMaxWidth(), shape = Corners.Tile, color = colors.surfaceContainer, contentColor = colors.onSurface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value,
                change,
                modifier.weight(1f).semantics { problem?.let { error(it) } },
                textStyle = type.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = options,
                singleLine = true,
                interactionSource = touches,
            ) { field ->
                Row(
                    Modifier.heightIn(min = 64.dp).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                    Arrangement.spacedBy(14.dp),
                    Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(22.dp), colors.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        // The label stands in the place of the value until there is one.
                        val small = value.isNotEmpty() || writing
                        Text(label, style = if (small) type.bodySmall else type.bodyLarge, color = colors.onSurfaceVariant)
                        // The field itself is always there, so a tap finds it.
                        Box(if (small) Modifier else Modifier.height(0.dp)) { field() }
                        problem?.let { Text(it, style = type.bodyMedium, color = colors.error) }
                    }
                }
            }
            trail?.invoke()
        }
    }
}
