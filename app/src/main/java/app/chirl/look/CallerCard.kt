package app.chirl.look

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Who a call is with: one grey card with a tail, the face at the end and the name large at the
 * bottom. It fills the least height it is given, and the [face] takes what the words leave.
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
    Surface(modifier.fillMaxWidth(), shape = Corners.Caller, color = MaterialTheme.colorScheme.surfaceContainer) {
        SubcomposeLayout(Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 24.dp)) { space ->
            val width = space.maxWidth
            val loose = Constraints(minWidth = width, maxWidth = width)
            val words = subcompose("words") {
                Column {
                    BigName(name)
                    content()
                }
            }.map { it.measure(loose) }
            val used = words.maxOf { it.height }
            val gap = 16.dp.roundToPx()
            val room = space.minHeight - used - gap
            // On a very short screen the name matters more than the face.
            val size = minOf(room, (width * .72f).toInt(), most.roundToPx()).takeIf { it >= 48.dp.roundToPx() } ?: 0
            val picture = if (size == 0) emptyList()
                else subcompose("face") { Box { face(size.toDp()) } }.map { it.measure(Constraints(maxWidth = width)) }
            val height = maxOf(space.minHeight, used + if (size == 0) 0 else size + gap)
            layout(width, height) {
                picture.forEach { it.placeRelative(width - it.width, ((height - used - gap - it.height) / 2).coerceAtLeast(0)) }
                words.forEach { it.placeRelative(0, height - used) }
            }
        }
    }
}

/** A name as large as it can be without breaking a word. */
@Composable
internal fun BigName(name: String, modifier: Modifier = Modifier) {
    val type = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.CenterStart) {
        val width = constraints.maxWidth
        val style: TextStyle =
            remember(name, width, type, measurer) {
                val sizes = listOf(type.displayMedium, type.displaySmall, type.headlineLarge, type.headlineMedium, type.headlineSmall)
                // A number has no words to break at, so it stays on one line.
                val parts = if (name.any(Char::isLetter)) name.split(' ') else listOf(name)
                sizes.firstOrNull { style ->
                    parts.all { measurer.measure(it, style, softWrap = false).size.width <= width } &&
                        measurer.measure(name, style, constraints = Constraints(maxWidth = width)).lineCount <= 2
                } ?: sizes.last()
            }
        Text(name, Modifier.semantics { heading() }, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
