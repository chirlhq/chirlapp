package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/* Pieces above and inside a list. */

/** Chips that fill the width and share what is left over. With large text the row scrolls instead. */
@Composable
internal fun ChipBar(modifier: Modifier = Modifier, gap: Dp = 4.dp, chosen: Int = 0, chips: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    // The chosen chip is never half outside the edge. Only this row moves, not the pages around it.
    var middle by remember { mutableIntStateOf(0) }
    LaunchedEffect(middle, scroll.maxValue, scroll.viewportSize) {
        if (scroll.maxValue in 1..<Int.MAX_VALUE) scroll.scrollTo(middle - scroll.viewportSize / 2)
    }
    val keep = if (scroll.maxValue in 1..<Int.MAX_VALUE) Modifier.nestedScroll(KeepFlick) else Modifier
    BoxWithConstraints(modifier.fillMaxWidth().then(keep)) {
        val room = constraints.maxWidth
        Layout(chips, Modifier.horizontalScroll(scroll)) { parts, limits ->
            val between = gap.roundToPx()
            val own = parts.map { it.maxIntrinsicWidth(limits.maxHeight) }
            val left = (room - own.sum() - between * (parts.size - 1)).coerceAtLeast(0)
            val placed = parts.mapIndexed { i, part ->
                val width = own[i] + left / parts.size + if (i < left % parts.size) 1 else 0
                part.measure(limits.copy(minWidth = width, maxWidth = width))
            }
            middle = placed.take(chosen).sumOf { it.width + between } + (placed.getOrNull(chosen)?.width ?: 0) / 2
            layout(placed.sumOf { it.width } + between * (parts.size - 1), placed.maxOf { it.height }) {
                var x = 0
                placed.forEach {
                    it.placeRelative(x, 0)
                    x += it.width + between
                }
            }
        }
    }
}

/** A grey button with a word, as large as the round buttons beside it. */
@Composable
internal fun QuietButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, says: String = label, ink: Color = MaterialTheme.colorScheme.onSurface, tap: () -> Unit) {
    Surface(
        tap,
        modifier.semantics { contentDescription = says },
        enabled,
        Corners.button(48.dp),
        MaterialTheme.colorScheme.surfaceContainer,
        ink.copy(alpha = if (enabled) 1f else .45f),
    ) {
        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), Alignment.Center) {
            Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A code that works right now, thin enough to stand above a list. [left] counts down. */
@Composable
internal fun CodeStrip(title: String, code: String, says: String, left: String, copy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = Corners.Note, color = colors.surfaceContainer, contentColor = colors.onSurface) {
        val words: @Composable (Modifier) -> Unit = {
            Column(it) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                Text(code, Modifier.semantics { contentDescription = says }, maxLines = 1, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
            }
        }
        val time: @Composable () -> Unit = {
            Text(left, maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
        }
        if (cramped())
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                words(Modifier)
                time()
                CopyButton(Modifier.fillMaxWidth(), height = 48.dp, copy = copy)
            }
        else
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(Glyph.Key, null, Modifier.size(22.dp))
                words(Modifier.weight(1f))
                time()
                CopyButton(height = 48.dp, copy = copy)
            }
    }
}

/** How far something has come. [says] is the same in words. */
@Composable
internal fun Steps(done: Int, of: Int, says: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().semantics { contentDescription = says }, Arrangement.spacedBy(4.dp)) {
        repeat(of) { Box(Modifier.weight(1f).height(6.dp).background(if (it < done) colors.primary else colors.secondaryContainer, CircleShape)) }
    }
}

/** A day in the place of a picture: "26" over "Sat". */
@Composable
internal fun DayTile(number: String, word: String, says: String, width: Dp = 52.dp) {
    Capped {
        Column(
            Modifier.width(width).semantics(mergeDescendants = true) { contentDescription = says },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(number, Modifier.silent(), style = MaterialTheme.typography.headlineSmall)
            Text(word, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One coupon. The dashed edge is where scissors would cut, and a tap copies the code. */
@Composable
internal fun CouponCard(sender: String, title: String, ends: String?, soon: Boolean, code: String?, open: () -> Unit, copy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(open, Modifier.fillMaxWidth(), shape = Corners.SmallCard, color = colors.surfaceContainerLow, contentColor = colors.onSurface) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(sender, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    ends?.let {
                        Text(it, style = if (soon) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium, color = if (soon) colors.error else colors.onSurfaceVariant)
                    }
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            if (code != null) DashedCode(code, copy)
        }
    }
}

@Composable
private fun DashedCode(code: String, copy: () -> Unit) {
    var done by remember { mutableIntStateOf(0) }
    LaunchedEffect(done) {
        if (done > 0) {
            kotlinx.coroutines.delay(2_000)
            done = 0
        }
    }
    val line = MaterialTheme.colorScheme.outline
    Surface(
        {
            copy()
            done++
        },
        Modifier.semantics { contentDescription = if (done > 0) "Copied" else "Copy $code" }
            .drawBehind {
                val width = 1.5.dp.toPx()
                drawRoundRect(
                    line,
                    Offset(width / 2, width / 2),
                    Size(size.width - width, size.height - width),
                    CornerRadius(Corners.round(48.dp).toPx()),
                    Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
            },
        shape = Corners.button(48.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 17.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(code, style = MaterialTheme.typography.labelLarge.copy(letterSpacing = .04.em))
            Icon(if (done > 0) Glyph.Check else Glyph.Copy, null, Modifier.size(18.dp))
        }
    }
}

/** Where rows will be. It stands still, so waiting does not look like work. */
@Composable
internal fun WaitingRows(count: Int = 6) {
    val grey = MaterialTheme.colorScheme.surfaceContainer
    Column(Modifier.silent()) {
        repeat(count) { i ->
            Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).background(grey, CircleShape))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) .4f else .5f).height(14.dp).background(grey, CircleShape))
                    Box(Modifier.fillMaxWidth(if (i % 3 == 0) .85f else .7f).height(12.dp).background(grey, CircleShape))
                }
            }
        }
    }
}

/** Looks something up. A grey box without a line around it, as in every list. */
@Composable
internal fun FindField(value: String, hint: String, modifier: Modifier = Modifier, options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextField(
        value,
        change,
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Glyph.Search, null, Modifier.size(22.dp)) },
        trailingIcon = if (value.isEmpty()) null else ({ SpringIconButton({ change("") }) { Icon(Glyph.Close, "Clear") } }),
        singleLine = true,
        keyboardOptions = options,
        keyboardActions = actions,
        shape = Corners.Note,
        colors = bare(colors.surfaceContainer),
    )
}

/** A text field that is only its ground. */
@Composable
internal fun bare(ground: Color) =
    TextFieldDefaults.colors(
        focusedContainerColor = ground,
        unfocusedContainerColor = ground,
        disabledContainerColor = ground,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
    )
