package app.chirl.look

import app.chirl.R
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * The pieces every screen is made of. A screen should not draw its own rows, chips or tiles, so
 * that all of them look alike and change together.
 */

// Type. Roboto Flex, wide for names and titles and plain for everything that is read.

@OptIn(ExperimentalTextApi::class)
private fun flex(weight: FontWeight, drawn: Int, width: Float) =
    Font(
        R.font.roboto_flex,
        weight,
        variationSettings =
            FontVariation.Settings(FontVariation.weight(drawn), FontVariation.width(width)),
    )

private fun family(width: Float) =
    FontFamily(
        flex(FontWeight.Normal, 400, width),
        flex(FontWeight.Medium, 540, width),
        flex(FontWeight.SemiBold, 640, width),
        flex(FontWeight.Bold, 700, width),
    )

private val Plain = family(100f)
// Titles are large already, so they need less weight.
private val Wide =
    FontFamily(
        flex(FontWeight.Normal, 400, 118f),
        flex(FontWeight.Medium, 480, 118f),
        flex(FontWeight.SemiBold, 540, 118f),
        flex(FontWeight.Bold, 620, 118f),
    )

private fun wide(size: Int, line: Int) =
    TextStyle(
        fontFamily = Wide,
        fontWeight = FontWeight.SemiBold,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = (-.02).em,
    )

private fun plain(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = Plain,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = 0.sp,
    )

internal val ChirlType =
    Typography(
        displayLarge = wide(56, 58),
        displayMedium = wide(46, 48),
        displaySmall = wide(40, 42),
        headlineLarge = wide(34, 40),
        headlineMedium = wide(30, 36),
        headlineSmall = wide(26, 32),
        titleLarge = wide(22, 28),
        titleMedium = plain(17, 23, FontWeight.SemiBold),
        titleSmall = plain(15, 20, FontWeight.SemiBold),
        bodyLarge = plain(16, 23),
        bodyMedium = plain(14, 20),
        bodySmall = plain(13, 18),
        labelLarge = plain(15, 20, FontWeight.SemiBold),
        labelMedium = plain(13, 18, FontWeight.SemiBold),
        labelSmall = plain(12, 16, FontWeight.SemiBold),
    )

// Shape. Large corners outside, small ones where two rows meet.

private val OUTER = 24.dp
private val INNER = 6.dp
private val GAP = 2.dp

/** Three large corners and one small: something that speaks to the person. */
internal val Speaks = RoundedCornerShape(26.dp, 26.dp, 26.dp, 8.dp)

/** The outline of row [index] in a list of [count]. */
internal fun rowShape(index: Int, count: Int): Shape {
    val top = if (index == 0) OUTER else INNER
    val bottom = if (index == count - 1) OUTER else INNER
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** True inside [Group] and [ListRow], which draw the background for the row. */
private val LocalFramed = compositionLocalOf { false }

/** A row on its own draws its own background. */
@Composable
internal fun Modifier.framed(): Modifier =
    if (LocalFramed.current) this
    else
        padding(vertical = GAP / 2)
            .clip(RoundedCornerShape(OUTER))
            .background(MaterialTheme.colorScheme.surfaceContainer)

/** One row of a long list, where the rows cannot share a [Group]. */
@Composable
internal fun ListRow(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(bottom = if (index == count - 1) 0.dp else GAP)
            .clip(rowShape(index, count))
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        CompositionLocalProvider(LocalFramed provides true, content)
    }
}

/** Rows that belong together. Each one gets its own background, whatever it is. */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.surfaceContainer
    var rows by remember { mutableStateOf(emptyList<Rect>()) }
    Layout(
        { CompositionLocalProvider(LocalFramed provides true, content) },
        modifier.clip(RoundedCornerShape(OUTER)).drawBehind {
            rows.forEach {
                drawRoundRect(color, it.topLeft, it.size, CornerRadius(INNER.toPx()))
            }
        },
    ) { parts, limits ->
        val gap = GAP.roundToPx()
        val placed = parts.map { it.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity)) }
        val width = maxOf(limits.minWidth, placed.maxOfOrNull { it.width } ?: 0)
        var y = 0
        // A row that is hidden for now takes no gap.
        val tops =
            placed.map { row ->
                if (row.height > 0 && y > 0) y += gap
                y.also { y += row.height }
            }
        val next =
            placed.indices
                .filter { placed[it].height > 0 }
                .map { Rect(Offset(0f, tops[it].toFloat()), Size(width.toFloat(), placed[it].height.toFloat())) }
        if (next != rows) rows = next
        layout(width, maxOf(y, limits.minHeight)) {
            placed.forEachIndexed { i, row -> row.placeRelative(0, tops[i]) }
        }
    }
}

/** The tile at the start of a row that is not about a person. */
@Composable
internal fun Lead(
    icon: ImageVector,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    ink: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(
        Modifier.size(48.dp).background(color, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), ink)
    }
}

/** Keeps what is left of a sideways flick, which would otherwise turn to the next tab. */
private object KeepFlick : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(available.x, 0f)
}

/** Choices side by side. The row scrolls when large text or a narrow screen needs more room. */
@Composable
internal fun PickRow(modifier: Modifier = Modifier, chips: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    // A row that fits leaves the swipe to the tabs.
    val keep = if (scroll.maxValue in 1..<Int.MAX_VALUE) Modifier.nestedScroll(KeepFlick) else Modifier
    Row(
        modifier.fillMaxWidth().then(keep).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = chips,
    )
}

/** One of several choices in a row. The chosen one fills and squares off. */
@Composable
internal fun PickChip(label: String, on: Boolean, count: Int = 0, counted: String = "unread", choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val corner: Dp by
        animateDpAsState(
            if (on) 16.dp else 24.dp,
            if (LocalReducedMotion.current) snap() else spring(.7f, 600f),
            label = "chip",
        )
    Surface(
        selected = on,
        onClick = choose,
        modifier =
            Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = label + if (count > 0) ", $count $counted" else ""
            },
        shape = RoundedCornerShape(corner),
        color = if (on) colors.primary else colors.surfaceContainer,
        contentColor = if (on) colors.onPrimary else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = 17.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontSize = 14.sp)
            if (count > 0) Text("$count", maxLines = 1, style = MaterialTheme.typography.labelLarge, fontSize = 14.sp)
        }
    }
}
