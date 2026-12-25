package app.chirl.look

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Who a call is with: one grey card with a tail, the face at the end and the name large at the
 * bottom. The [face] takes what the words leave.
 */
@Composable
internal fun CallerCard(
    name: String,
    modifier: Modifier = Modifier,
    /** The largest face, for a card with a lot of room. */
    most: Dp = 240.dp,
    face: @Composable (Dp) -> Unit,
    /** Goes under the name. */
    content: @Composable ColumnScope.() -> Unit = {},
) {
    PictureCard(modifier, most = most, picture = face) {
        BigName(name)
        content()
    }
}

/** A name as large as it can be without breaking a word. */
@Composable
internal fun BigName(name: String, modifier: Modifier = Modifier) {
    val type = MaterialTheme.typography
    BigWords(name, listOf(type.displayMedium, type.displaySmall, type.headlineLarge, type.headlineMedium, type.headlineSmall), 2, modifier)
}
