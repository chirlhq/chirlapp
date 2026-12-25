package app.chirl

import app.chirl.look.*
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

/** The one search box: only its ground, like every other field in a list. */
@Composable
fun SearchField(query: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, back: (() -> Unit)? = null) {
    TextField(
        query,
        change,
        modifier.heightIn(min = 60.dp),
        singleLine = true,
        shape = Corners.Note,
        colors = bare(MaterialTheme.colorScheme.surfaceContainer),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (back != null) SpringIconButton(back) { Icon(Glyph.Back, "Back") } else Icon(Glyph.Search, "Search")
        },
        trailingIcon = {
            if (query.isNotEmpty()) SpringIconButton({ change("") }) { Icon(Glyph.Close, "Clear search") }
        },
    )
}
