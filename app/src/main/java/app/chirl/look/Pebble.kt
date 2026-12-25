package app.chirl.look

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A circle worn a little out of round. It marks what is about one person, and [turn] gives each
 * person their own.
 */
open class Pebble private constructor(private val turn: Double) : Shape {
    fun path(size: Size): Path =
        Path().apply {
            val steps = 90
            for (step in 0 until steps) {
                val angle = 2 * PI * step / steps
                val reach = .94 + .035 * cos(2 * (angle - turn) + .9) + .025 * cos(3 * (angle - turn) - .6)
                val x = size.width / 2 * (1 + reach * cos(angle)).toFloat()
                val y = size.height / 2 * (1 + reach * sin(angle)).toFloat()
                if (step == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(path(size))

    companion object : Pebble(0.0) {
        private const val TURNS = 9
        private val all = List(TURNS) { Pebble(2 * PI * it / TURNS) }

        /** Always the same one for the same name. */
        fun of(name: String): Pebble = all[name.hashCode().mod(TURNS)]
    }
}
