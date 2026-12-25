package app.chirl.look

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp

/** A piece of a question, as it was understood. A tap takes it away. */
@Composable
internal fun AskChip(label: String, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        remove,
        Modifier.semantics { contentDescription = "Remove $label" },
        shape = Corners.button(48.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(label, Modifier.silent(), style = MaterialTheme.typography.labelLarge)
            Icon(Glyph.Close, null, Modifier.size(18.dp))
        }
    }
}

/** Marks single letters the way a pen would. [places] are the letters that match. */
internal fun marked(text: String, places: Iterable<Int>, paper: Color, ink: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        places.forEach { if (it < text.length) addStyle(SpanStyle(ink, background = paper), it, it + 1) }
    }
