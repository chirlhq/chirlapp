package app.chirl.look

import app.chirl.R
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.TextUnit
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

/** The title on top of a page: on a tab, on a page with a way back, above a second line, or beside a face. */
internal enum class TitleSize(private val size: Int, private val line: Int) {
    Tab(28, 36),
    Page(24, 32),
    TwoLines(24, 29),
    WithFace(20, 24);

    fun of(style: TextStyle) = style.copy(fontSize = size.sp, lineHeight = line.sp)
}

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

/** The tile at the start of a row that is not about a person. */
@Composable
internal fun Lead(
    icon: ImageVector,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    ink: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    shape: Shape = Corners.Tile,
) {
    Box(
        Modifier.size(52.dp).background(color, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), ink)
    }
}

/** Keeps what is left of a sideways flick, which would otherwise turn to the next tab. */
internal object KeepFlick : NestedScrollConnection {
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = chips,
    )
}

/** One of several choices in a row. The chosen one fills. */
@Composable
internal fun PickChip(label: String, on: Boolean, count: Int = 0, counted: String = "unread", inset: Dp = 17.dp, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = on,
        onClick = choose,
        modifier =
            Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = label + if (count > 0) ", $count $counted" else ""
            },
        shape = Corners.button(48.dp),
        color = if (on) colors.primary else colors.surfaceContainer,
        contentColor = if (on) colors.onPrimary else colors.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontSize = 14.sp)
            if (count > 0) Text("$count", maxLines = 1, style = MaterialTheme.typography.labelLarge, fontSize = 14.sp)
        }
    }
}

/** How large two letters are in a face of [size]. */
internal fun lettersIn(size: Dp): TextUnit = (size.value * .34f).sp
