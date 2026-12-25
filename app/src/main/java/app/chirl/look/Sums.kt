package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Money as words on the page. A sum never sits in a card. */

/** A sum or a code as large words. A long one shrinks, so it stays on one line. */
@Composable
internal fun HugeSum(text: String, modifier: Modifier = Modifier, size: Int = 62) = Capped {
    Text(
        text,
        modifier,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(24.sp, size.sp),
        style = MaterialTheme.typography.displayLarge.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontFeatureSettings = "tnum"),
    )
}

/** A quiet line above or below something large. */
@Composable
internal fun Faint(text: String, size: Int = 15, modifier: Modifier = Modifier) =
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, lineHeight = (size + 6).sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** What it is called and what it is, side by side, so that all answers start on one line. */
@Composable
internal fun Fact(name: String, value: String) {
    val label = @Composable { place: Modifier -> Faint(name, 15, place) }
    val answer =
        @Composable { place: Modifier ->
            Text(value, place, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
        }
    val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 6.dp)
    if (cramped())
        Column(row, Arrangement.Center) {
            label(Modifier)
            answer(Modifier)
        }
    else
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            label(Modifier.width(112.dp))
            answer(Modifier.weight(1f))
        }
}

/** One bar: [part] is how much of the tallest it is, from 0 to 1. */
internal class Bar(val name: String, val sum: String, val part: Float, val now: Boolean = false)

private val Standing = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 4.dp, bottomStart = 4.dp)

/** Sums side by side. The one that still goes on is in the main colour. With large text the bars lie down. */
@Composable
internal fun SumBars(bars: List<Bar>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    fun fill(bar: Bar) = if (bar.now) colors.primary else if (bar.part > 0) colors.secondaryContainer else colors.surfaceContainerHigh
    fun Modifier.says(bar: Bar) = semantics(mergeDescendants = true) { contentDescription = bar.name + ": " + bar.sum }
    val sum = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
    if (cramped())
        Column(modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp)) {
            bars.forEach { bar ->
                Column(Modifier.fillMaxWidth().says(bar), Arrangement.spacedBy(4.dp)) {
                    FlowRow(Modifier.fillMaxWidth().silent(), Arrangement.SpaceBetween) {
                        Text(bar.name, style = MaterialTheme.typography.bodySmall)
                        Text(bar.sum, style = sum)
                    }
                    Box(Modifier.fillMaxWidth(bar.part.coerceIn(.02f, 1f)).height(20.dp).background(fill(bar), RoundedCornerShape(8.dp)))
                }
            }
        }
    else
        Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            bars.forEach { bar ->
                Column(Modifier.weight(1f).says(bar), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    val weight = if (bar.now) FontWeight.Bold else FontWeight.Medium
                    Text(
                        bar.sum,
                        Modifier.silent(),
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = weight,
                        textAlign = TextAlign.Center,
                        autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
                        style = sum,
                    )
                    Box(Modifier.fillMaxWidth().height((110 * bar.part).dp.coerceAtLeast(6.dp)).background(fill(bar), Standing))
                    Capped {
                        Text(
                            bar.name,
                            Modifier.silent(),
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (bar.now) FontWeight.SemiBold else null,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bar.now) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
}
