package app.chirl.look

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The card about a caller: [words] at the bottom, a [picture] at the end above them, and perhaps a
 * [head] at the top. It fills the least height it is given. The picture takes what the words leave.
 */
@Composable
internal fun PictureCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    most: Dp = 240.dp,
    picture: @Composable (Dp) -> Unit,
    head: @Composable ColumnScope.() -> Unit = {},
    words: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = Corners.Caller, color = color, contentColor = ink) {
        SubcomposeLayout(Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 24.dp)) { space ->
            val width = space.maxWidth
            val loose = Constraints(minWidth = width, maxWidth = width)
            val above = subcompose("head") { Column(content = head) }.map { it.measure(loose) }
            val below = subcompose("words") { Column(content = words) }.map { it.measure(loose) }
            val top = above.maxOf { it.height }
            val used = below.maxOf { it.height }
            val gap = 16.dp.roundToPx()
            val room = space.minHeight - top - used - gap
            // On a very short screen the words matter more than the picture.
            val size = minOf(room, (width * .72f).toInt(), most.roundToPx()).takeIf { it >= 72.dp.roundToPx() } ?: 0
            val drawn = if (size == 0) emptyList()
                else subcompose("picture") { Box { picture(size.toDp()) } }.map { it.measure(Constraints(maxWidth = width)) }
            val height = maxOf(space.minHeight, top + used + if (top == 0 && size == 0) 0 else gap)
            layout(width, height) {
                above.forEach { it.placeRelative(0, 0) }
                drawn.forEach { it.placeRelative(width - it.width, top + ((height - top - used - gap - it.height) / 2).coerceAtLeast(0)) }
                below.forEach { it.placeRelative(0, height - used) }
            }
        }
    }
}

/**
 * A caller who is not saved. The number stands on top with what is known [about] it, and the large
 * [words] say what matters now. Red only for a warning.
 */
@Composable
internal fun SayCard(
    number: String,
    about: String?,
    words: String,
    modifier: Modifier = Modifier,
    under: String? = null,
    warn: Boolean = false,
    /** Words of our own, which are short. What someone else wrote starts smaller. */
    short: Boolean = false,
    most: Dp = 236.dp,
    picture: @Composable (Dp) -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    PictureCard(
        modifier,
        // In the dark the warning red is strong, and a whole card of it would glare.
        color = if (warn && colors.surface.luminance() < .5f) lerp(colors.surfaceContainer, colors.errorContainer, .4f)
            else if (warn) colors.errorContainer else colors.surfaceContainer,
        ink = if (warn) colors.onErrorContainer else colors.onSurface,
        most = most,
        picture = picture,
        head = {
            Capped { BigWords(number, listOf(type.headlineSmall, type.titleLarge), 2, heading = false) }
            if (about != null) Text(about, style = type.bodyLarge)
        },
    ) {
        val sizes = listOf(type.displayMedium, type.displaySmall, type.headlineLarge, type.headlineMedium, type.headlineSmall)
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            BigWords(words, if (short) listOf(type.displayLarge.copy(fontSize = 64.sp, lineHeight = 67.sp), type.displayLarge) + sizes else sizes, 4)
            if (under != null) Text(under, Modifier.padding(top = 10.dp), style = type.bodyLarge)
        }
        content()
    }
}

/** Words as large as they can be without breaking one, in at most [lines]. */
@Composable
internal fun BigWords(words: String, sizes: List<TextStyle>, lines: Int, modifier: Modifier = Modifier, heading: Boolean = true) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.CenterStart) {
        val width = constraints.maxWidth
        val style =
            remember(words, width, sizes, lines, measurer) {
                // A number has no words to break at, so it stays on one line.
                val parts = if (words.any(Char::isLetter)) words.split(' ') else listOf(words)
                val even = sizes.map { it.copy(lineBreak = LineBreak.Heading) }
                even.firstOrNull { style ->
                    parts.all { measurer.measure(it, style, softWrap = false).size.width <= width } &&
                        measurer.measure(words, style, constraints = Constraints(maxWidth = width)).lineCount <= lines
                } ?: even.last()
            }
        Text(words, if (heading) Modifier.semantics { heading() } else Modifier, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}
