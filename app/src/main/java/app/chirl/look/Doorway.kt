package app.chirl.look

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import kotlinx.coroutines.delay

// The night behind the door, and what the light shows.
private val Dark = Color(0xFF0B2A1F)
private val Light = Color(0xFFFFE9A3)
private val Knob = Color(0xFFF6E08E)
private val Step = Color(0xFFF6C94C)
private val Parcel = Color(0xFFC98A4B)
private val Tape = Color(0xFFF3D3A8)

private class DoorParts {
    private fun shape(data: String): Path = PathParser().parsePathString(data).toPath()

    val leaf = shape("M172 24 226 4c5-2 10 1 10 7v228c0 6-5 9-10 7l-54-16Z")
    val someone = shape("M60 236v-66c0-28 18-44 44-44s44 16 44 44v66Z")
    val smile = shape("M94 96c5 7 15 7 20 0")
}

/**
 * Who stands at the door. Closed to us, only two eyes show in the dark. [lit] when they said who
 * they are. It is decoration: the words beside it say the same.
 */
@Composable
internal fun Doorway(lit: Boolean, modifier: Modifier = Modifier) {
    val parts = remember { DoorParts() }
    val leaf = MaterialTheme.colorScheme.primary
    val open = remember { Animatable(1f) }
    val still = LocalReducedMotion.current
    LaunchedEffect(lit, still) {
        if (lit || still) return@LaunchedEffect
        // A few blinks, then the eyes only look.
        repeat(4) {
            delay(2_600)
            open.animateTo(.08f, tween(70))
            open.animateTo(1f, tween(110))
        }
    }
    Canvas(modifier) {
        scale(size.minDimension / 250f, Offset.Zero) {
            drawRoundRect(if (lit) Light else Dark, Offset(36f, 16f), Size(136f, 220f), CornerRadius(16f))
            if (lit) {
                drawPath(parts.someone, Dark)
                drawCircle(Dark, 29f, Offset(104f, 88f))
                drawRoundRect(Parcel, Offset(70f, 164f), Size(68f, 50f), CornerRadius(8f))
                drawRect(Tape, Offset(98f, 164f), Size(12f, 18f))
                drawPath(parts.smile, Light, style = Stroke(5f, cap = StrokeCap.Round))
            } else
                for (x in listOf(84f, 122f)) {
                    val tall = 16f * open.value
                    drawOval(Color.White, Offset(x - 13f, 104f - tall), Size(26f, tall * 2))
                    drawOval(Dark, Offset(x - 3f, 106f - 7f * open.value), Size(14f, 14f * open.value))
                }
            drawPath(parts.leaf, leaf)
            drawCircle(Knob, 8f, Offset(190f, 134f))
            drawRoundRect(Step, Offset(20f, 234f), Size(168f, 12f), CornerRadius(6f))
        }
    }
}

/** An icon drawn as large as a picture, with a thinner line so that it does not look heavy. */
@Composable
internal fun BigGlyph(icon: ImageVector, color: Color, modifier: Modifier = Modifier) {
    val paths =
        remember(icon) { icon.root.filterIsInstance<VectorPath>().map { PathParser().addPathNodes(it.pathData).toPath() } }
    Canvas(modifier) {
        scale(size.minDimension / icon.viewportWidth, Offset.Zero) {
            paths.forEach { drawPath(it, color, style = Stroke(1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}
