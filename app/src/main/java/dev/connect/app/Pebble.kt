package dev.connect.app

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A circle worn a little out of round. It marks the moments that are about one person. */
object Pebble : Shape {
    fun path(size: Size): Path =
        Path().apply {
            val steps = 90
            for (step in 0 until steps) {
                val angle = 2 * PI * step / steps
                val reach = .94 + .035 * cos(2 * angle + .9) + .025 * cos(3 * angle - .6)
                val x = size.width / 2 * (1 + reach * cos(angle)).toFloat()
                val y = size.height / 2 * (1 + reach * sin(angle)).toFloat()
                if (step == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(path(size))
}
