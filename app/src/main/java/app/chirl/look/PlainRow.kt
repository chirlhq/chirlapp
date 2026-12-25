package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A row whose icon has no tile, for facts and quiet actions. A page with tiles above gives it their width. */
@Composable
internal fun PlainRow(
    icon: ImageVector,
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    detail: String = "",
    tint: Color = Color.Unspecified,
    lead: Dp = 36.dp,
    trail: (@Composable () -> Unit)? = null,
    click: (() -> Unit)? = null,
) =
    ChirlRow(
        title,
        modifier,
        detail = AnnotatedString(detail),
        lead = {
            Box(Modifier.width(lead), Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant })
            }
        },
        trail = trail,
        lines = 3,
        click = click,
    )

/** A quiet action as one line of green words. */
@Composable
internal fun WordLink(label: String, icon: ImageVector, modifier: Modifier = Modifier, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(Corners.Row).clickable(role = Role.Button, onClick = tap).heightIn(min = 48.dp).padding(start = 4.dp, end = 12.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), colors.primary)
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), color = colors.primary)
    }
}

/** The text that something was read from, as it came, with who sent it and when. */
@Composable
internal fun TheText(body: String, from: String, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column {
        Surface(
            Modifier.widthIn(max = 340.dp).clip(Corners.Theirs).clickable(onClickLabel = "Open conversation", onClick = open),
            shape = Corners.Theirs,
            color = colors.surfaceContainer,
        ) {
            Text(body, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
        }
        Text(from, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** The same text, folded away until someone wants to check it. */
@Composable
internal fun TextFold(body: String, from: String, open: () -> Unit) {
    var shown by rememberSaveable { mutableStateOf(false) }
    Column {
        WordLink(if (shown) "Hide the original text" else "Show the original text", if (shown) Glyph.Down else Glyph.Right) { shown = !shown }
        if (shown) Box(Modifier.padding(bottom = 8.dp)) { TheText(body, from, open) }
    }
}

/** The tile of the thing a whole page is about. */
@Composable
internal fun LargeLead(icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(64.dp).background(colors.surfaceContainer, Corners.button(64.dp)), Alignment.Center) {
        Icon(icon, null, Modifier.size(28.dp), colors.onSurface)
    }
}
