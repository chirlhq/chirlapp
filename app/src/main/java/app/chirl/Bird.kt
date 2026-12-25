package app.chirl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser

/** How the bird looks at you. It is decoration: the same thing is always in words nearby. */
enum class Pose { Idle, Attentive, Quiet, Sleeping, Done }

/** The bird of the app icon in parts, 100 wide and 94 high, so that it can blink and lift a wing. */
private class BirdParts {
    private fun shape(data: String): Path = PathParser().parsePathString(data).toPath()

    val body =
        shape(
            "M14,65C10,58,8,51,9,43 10,21,27,6,49,6 68,6,82,16,86,32 87,34,94,36,97,38 99,39,99,41,97,42" +
                " 94,44,87,46,86,48 82,70,64,84,44,83 38,83,33,82,29,81 26,80,16,85,10,86 7,87,6,85,7,82" +
                " 9,76,15,67,14,65Z"
        )
    val wing =
        shape("M21,54C28,58,39,55,47,47 54,40,62,43,61,51 60,63,42,73,28,66 24,64,21,59,21,54Z")
}

private val EYE = Offset(66f, 30f)

/** The eye and the wing are holes, so the bird needs one colour on any background. */
private fun DrawScope.bird(parts: BirdParts, pose: Pose, color: Color, lift: Float) {
    drawPath(parts.body, color)
    rotate(-16f * lift, Offset(56f, 47f)) { drawPath(parts.wing, Color.Black, blendMode = BlendMode.Clear) }
    val line = Stroke(3.6f, cap = StrokeCap.Round)
    fun lid(start: Float, drop: Float) =
        drawArc(
            Color.Black,
            start,
            180f,
            false,
            EYE + Offset(-6f, drop),
            Size(12f, 9f),
            style = line,
            blendMode = BlendMode.Clear,
        )
    when (pose) {
        Pose.Idle -> drawCircle(Color.Black, 5.5f, EYE, blendMode = BlendMode.Clear)
        Pose.Attentive -> drawCircle(Color.Black, 6.8f, EYE, blendMode = BlendMode.Clear)
        Pose.Quiet ->
            drawLine(
                Color.Black,
                EYE - Offset(6f, 0f),
                EYE + Offset(6f, 0f),
                3.6f,
                StrokeCap.Round,
                blendMode = BlendMode.Clear,
            )
        Pose.Sleeping -> lid(0f, -5f)
        Pose.Done -> lid(180f, -3f)
    }
}

@Composable
fun Bird(
    modifier: Modifier = Modifier,
    pose: Pose = Pose.Idle,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val parts = remember { BirdParts() }
    val still = LocalReducedMotion.current
    val hop = remember { Animatable(0f) }
    // One small hop when something changed, then still again.
    LaunchedEffect(pose) {
        if (!still && pose in setOf(Pose.Attentive, Pose.Done)) {
            hop.snapTo(1f)
            hop.animateTo(0f, spring(.45f, 380f))
        }
    }
    Canvas(
        modifier.aspectRatio(100f / 94f).graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            translationY = -hop.value * size.height * .08f
        }
    ) {
        scale(size.width / 100f, Offset.Zero) { bird(parts, pose, color, hop.value) }
    }
}
