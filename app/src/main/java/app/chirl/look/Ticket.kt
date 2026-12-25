package app.chirl.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One small word and what it says. [alert] is for what went wrong, such as a cancelled journey. */
internal class Stub(val name: String, val value: String, val alert: Boolean = false)

/** A journey as a grey ticket: where it goes, and under the dashes what to look for on the way. */
@Composable
internal fun Ticket(day: String, name: String, from: String, to: String?, time: String?, stubs: List<Stub>) {
    val colors = MaterialTheme.colorScheme
    val place = MaterialTheme.typography.headlineLarge.copy(lineHeight = 41.sp)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer, contentColor = colors.onSurface) {
        Column {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp)) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(day, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(name, style = MaterialTheme.typography.bodyMedium)
                }
                Column {
                    if (to == null) Place(from, place)
                    else
                        BoxWithConstraints {
                            val measure = rememberTextMeasurer()
                            val words = with(LocalDensity.current) { listOf(from, to).sumOf { measure.measure(it, place, maxLines = 1).size.width }.toDp() }
                            // Two long names stand under each other, so neither is cut.
                            if (words + 56.dp <= maxWidth)
                                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                                    Text(from, maxLines = 1, style = place)
                                    Box(Modifier.weight(1f).padding(horizontal = 12.dp).height(2.dp).background(colors.outline))
                                    Text(to, maxLines = 1, style = place)
                                }
                            else
                                Column(Modifier.semantics(mergeDescendants = true) {}) {
                                    Place(from, place)
                                    Place("to $to", place)
                                }
                        }
                    time?.let { Text(it, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 22.sp)) }
                }
            }
            if (stubs.isNotEmpty()) {
                Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                    drawLine(
                        colors.outline,
                        Offset(0f, size.height / 2),
                        Offset(size.width, size.height / 2),
                        size.height,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                    )
                }
                FlowRow(
                    Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 20.dp),
                    Arrangement.SpaceBetween,
                    Arrangement.spacedBy(12.dp),
                ) {
                    stubs.forEachIndexed { i, it ->
                        Column(Modifier.padding(end = if (i == stubs.lastIndex) 0.dp else 10.dp).semantics(mergeDescendants = true) {}) {
                            Text(it.name, style = MaterialTheme.typography.bodySmall)
                            Text(
                                it.value,
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 29.sp),
                                color = if (it.alert) colors.error else colors.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The name of a place never breaks inside a word. It gets smaller first. */
@Composable
private fun Place(name: String, style: TextStyle) =
    Text(name, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(12.sp, style.fontSize), style = style)
