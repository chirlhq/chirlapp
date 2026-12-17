package dev.connect.app.phone

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import dev.connect.app.Pose
import dev.connect.app.pipEye

private val Ink = Color(0xff193c30)
private val Strap = Color(0xff235c48)
private val Leaf = Color(0xff66bd6b)
private val Down = Color(0xffffd968)
private val Wing = Color(0xffffc94f)
private val Belly = Color(0xffffeeb0)
private val Paper = Color(0xfffffdf0)
private val Beak = Color(0xffff9240)
private val Cheek = Color(0xfff79a6b)

private fun shape(data: String): Path = PathParser().parsePathString(data).toPath()

private class Parts {
    val leaves =
        listOf(
            shape("M43,21C44,8,54,2,64,2C65,12,58,21,48,21Z"),
            shape("M42,21C40,12,33,7,23,7C24,15,29,22,36,22Z"),
        )
    val far = shape("M84,74C94,69,100,56,99,44C98,37,90,37,88,45C87,51,82,55,77,58Z")
    val body =
        shape(
            "M44,20.5C58,20.5,72,28,75,42C77,55,86,64,86,79C86,93,66,99.5,44,99.5" +
                "C20,99.5,3,91,3,79C3,66,11,58,13,44C16,29,30,20.5,44,20.5Z"
        )
    val near = shape("M14,60C4,66,3,74,4,81C12,85,27,83,28,76C28,73,25,71,22,70")
    val beak = shape("M36,56.5C39,51,49,51,52,56.5C49,62,39,62,36,56.5Z")
    val legs = shape("M33,99L33,103L24,105M56,99L56,102.5L66,105")
    val flap = shape("M41,72L57,84L73,72")
    val phone = shape("M79,38C76,47,80,53,87,56")
    val ends = shape("M77,35L81,36M85,58L89,55")
}

/**
 * Pip with the satchel and a phone, 100 wide and 112 high. It is decoration: what its eyes say is
 * also in words on the screen.
 */
@Composable
internal fun PipOnCall(pose: Pose, modifier: Modifier = Modifier) {
    val parts = remember { Parts() }
    val colors = MaterialTheme.colorScheme
    // The thin parts stand on the page itself, where dark ink would vanish at night.
    val loose = if (colors.background.luminance() > .5f) Ink else colors.primary
    Canvas(modifier) {
        scale(size.width / 100f, Offset.Zero) {
            val line = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun part(path: Path, fill: Color) {
                drawPath(path, fill)
                drawPath(path, Ink, style = line)
            }
            drawOval(Ink.copy(alpha = .14f), Offset(8f, 101f), Size(76f, 10f))
            drawPath(parts.legs, loose, style = line)
            parts.leaves.forEach { part(it, Leaf) }
            part(parts.far, Wing)
            drawPath(parts.body, Down)
            clipPath(parts.body) {
                drawOval(Belly, Offset(16f, 70f), Size(56f, 40f))
                drawLine(Strap, Offset(11f, 41f), Offset(50f, 75f), 5.5f)
            }
            drawPath(parts.body, Ink, style = line)
            for (x in listOf(20.5f, 67f)) drawOval(Cheek, Offset(x - 5.5f, 55f), Size(11f, 6f))
            for (x in listOf(31f, 57.5f)) pipEye(pose, Offset(x, 48.5f), 82f)
            part(parts.beak, Beak)
            rotate(-10f, Offset(57f, 82f)) {
                val corner = CornerRadius(4f)
                drawRoundRect(Paper, Offset(40f, 70.5f), Size(34f, 23f), corner)
                drawPath(parts.flap, Ink, style = line)
                drawRoundRect(Ink, Offset(40f, 70.5f), Size(34f, 23f), corner, line)
            }
            part(parts.near, Wing)
            drawPath(parts.phone, loose, style = Stroke(6f, cap = StrokeCap.Round))
            drawPath(parts.ends, loose, style = Stroke(10f, cap = StrokeCap.Round))
        }
    }
}
