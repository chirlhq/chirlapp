package app.chirl.look

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* What words are written in, and how written words look in a list. */

private val Sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

/** A grey box with its question on top and large words. For the one thing a page asks for. */
@Composable
internal fun WordsBox(
    label: String,
    text: String,
    change: (String) -> Unit,
    modifier: Modifier = Modifier,
    problem: String? = null,
    /** A quiet line under the words, such as how long they are. */
    foot: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val large = MaterialTheme.typography.titleLarge
    Surface(Modifier.fillMaxWidth(), shape = Corners.Note, color = colors.surfaceContainer) {
        BasicTextField(
            text,
            change,
            modifier.fillMaxWidth().semantics {
                contentDescription = label
                problem?.let { error(it) }
            },
            textStyle = large.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = Sentences,
        ) { field ->
            Column(Modifier.heightIn(min = 112.dp).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp)) {
                Text(problem ?: label, Modifier.silent(), style = MaterialTheme.typography.bodyMedium, color = if (problem != null) colors.error else colors.onSurfaceVariant)
                field()
                if (foot != null)
                    Text(foot, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** A page of plain words without a box. [mark] is lit, like a line with a marker. */
@Composable
internal fun Paper(text: String, change: (String) -> Unit, modifier: Modifier = Modifier, mark: IntRange? = null, hint: String = "", says: String = "Note") {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 28.sp, color = colors.onSurface)
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ink = colors.onTertiaryContainer
    // Only the colour of the words. The box behind them is drawn below, because a span has no corners.
    val lit =
        remember(mark, ink) {
            VisualTransformation { words ->
                val shown =
                    if (mark == null || mark.last >= words.length) words
                    else AnnotatedString.Builder(words).apply { addStyle(SpanStyle(color = ink), mark.first, mark.last + 1) }.toAnnotatedString()
                TransformedText(shown, OffsetMapping.Identity)
            }
        }
    BasicTextField(
        text,
        change,
        modifier.fillMaxWidth()
            .semantics { contentDescription = says }
            .drawBehind {
                val page = laid ?: return@drawBehind
                if (mark == null || mark.last >= page.layoutInput.text.length) return@drawBehind
                val first = page.getLineForOffset(mark.first)
                val last = page.getLineForOffset(mark.last)
                val side = 2.dp.toPx()
                for (line in first..last) {
                    val from = if (line == first) page.getHorizontalPosition(mark.first, true) else page.getLineLeft(line)
                    val to = if (line == last) page.getBoundingBox(mark.last).let { if (it.left < from) it.left else it.right } else page.getLineRight(line)
                    val top = page.getLineTop(line) + 1.dp.toPx()
                    drawRoundRect(
                        colors.tertiaryContainer,
                        Offset(minOf(from, to) - side, top),
                        Size(kotlin.math.abs(to - from) + 2 * side, page.getLineBottom(line) - 1.dp.toPx() - top),
                        CornerRadius(7.dp.toPx()),
                    )
                }
            },
        textStyle = style,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = Sentences,
        visualTransformation = lit,
        onTextLayout = { laid = it },
    ) { field ->
        Box {
            if (text.isEmpty()) Text(hint, Modifier.silent(), style = style, color = colors.onSurfaceVariant)
            field()
        }
    }
}

/** Something you wrote, in a list: two lines of it, and who and when under them. */
@Composable
internal fun WordsRow(words: String, detail: String, lead: @Composable () -> Unit, modifier: Modifier = Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(open, modifier.fillMaxWidth(), shape = Corners.Row, color = androidx.compose.ui.graphics.Color.Transparent, contentColor = colors.onSurface) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 13.dp), Arrangement.spacedBy(14.dp)) {
            lead()
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(words, maxLines = if (cramped()) 3 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** A small grey button, for something that can be left alone. [ink] is red for what deletes. */
@Composable
internal fun QuietButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    says: String? = null,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.squish(touches, .95f).semantics { says?.let { contentDescription = it } },
        enabled,
        Corners.button(48.dp),
        MaterialTheme.colorScheme.surfaceContainer,
        ink.copy(alpha = if (enabled) 1f else .45f),
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            icon?.let { Icon(it, null, Modifier.size(20.dp)) }
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
