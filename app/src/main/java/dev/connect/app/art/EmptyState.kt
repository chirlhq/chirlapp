package dev.connect.app.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.connect.app.ConnectTheme

/** A line drawing in the theme's colours. It is decoration: the text beside it says what it means. */
@Composable
fun Illustration(art: Art, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val marks = remember(art) { art.marks.map { it to PathParser().parsePathString(it.path).toPath() } }
    val bright = if (art == Art.Unplugged) colors.error else colors.primary
    Canvas(modifier) {
        val scale = minOf(size.width / art.width, size.height / art.height)
        val line = Stroke(1.2.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        withTransform({
            translate((size.width - art.width * scale) / 2, (size.height - art.height * scale) / 2)
            scale(scale, scale, androidx.compose.ui.geometry.Offset.Zero)
            translate(-art.left, -art.top)
        }) {
            for ((mark, path) in marks) {
                if (mark.ink == Ink.Dot) {
                    drawPath(path, colors.outlineVariant)
                    continue
                }
                // Filled with the page colour, so a near part hides what is behind it.
                if (mark.solid) drawPath(path, colors.background)
                val color =
                    when (mark.ink) {
                        Ink.Bright -> bright
                        Ink.Edge -> colors.outline
                        Ink.Mid -> colors.outline.copy(alpha = .75f)
                        Ink.Dim -> colors.outlineVariant
                        Ink.Dot,
                        Ink.Mask -> continue
                    }
                drawPath(path, color, style = line)
            }
        }
    }
}

/** What a screen shows when it has nothing to list, or could not load it. */
@Composable
fun EmptyState(
    art: Art,
    title: String,
    detail: String = "",
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Illustration(art, Modifier.size(200.dp, 152.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        if (detail.isNotEmpty())
            Text(
                detail,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        action()
    }
}

@Preview(showBackground = true, widthDp = 720)
@Composable
private fun ArtPreview() {
    ConnectTheme {
        Column {
            Art.entries.chunked(3).forEach { row ->
                Row { row.forEach { EmptyState(it, it.name, modifier = Modifier.weight(1f)) } }
            }
        }
    }
}
