package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A whole page with nothing on it yet: one grey pebble, what it is for, and where things come from. */
@Composable
internal fun QuietPage(
    icon: ImageVector,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    /** What to do about it, and a quiet line under that. */
    action: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp).background(colors.surfaceContainer, Pebble), Alignment.Center) {
            Icon(icon, null, Modifier.size(54.dp), colors.onSurfaceVariant)
        }
        Text(title, Modifier.padding(top = 14.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
        Text(
            detail,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
            color = colors.onSurfaceVariant,
        )
        action?.invoke()
    }
}
