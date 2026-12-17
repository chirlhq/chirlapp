package dev.connect.app.phone

import androidx.compose.material.icons.outlined.Person
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.connect.app.*
import kotlin.math.*

private class Petals(private val phase: Double) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(Path().apply {
            repeat(160) { i ->
                val a = i * PI / 80
                val r = size.minDimension * (.46 + .034 * sin(8 * a + phase))
                val x = size.width / 2 + (r * cos(a)).toFloat()
                val y = size.height / 2 + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        })
}

private val outer = Petals(0.0)
private val middle = Petals(2.1)
private val core = Petals(4.2)

@Composable
internal fun BloomPortrait(person: Person?, size: Dp, waiting: Boolean) {
    val colors = MaterialTheme.colorScheme
    val pulse = if (waiting && !LocalReducedMotion.current)
        rememberInfiniteTransition(label = "Ringing").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1450, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "Opening petals",
        )
    else null
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Spacer(Modifier.fillMaxSize().graphicsLayer {
            val t = pulse?.value ?: .6f
            scaleX = .91f + .09f * t
            scaleY = scaleX
            rotationZ = 12f * t
        }.background(colors.primaryContainer, outer))
        Spacer(Modifier.fillMaxSize(.82f).graphicsLayer {
            rotationZ = -9f * (pulse?.value ?: .6f)
        }.background(lerp(colors.primaryContainer, colors.primary, .28f), middle))
        if (person?.photo != null) Face(person, size * .66f, shape = core)
        else Box(Modifier.fillMaxSize(.66f).background(colors.primary, core), Alignment.Center) {
            if (person != null && person.name.any(Char::isLetter))
                Capped {
                    Text(initials(person.name), color = colors.onPrimary,
                        fontWeight = FontWeight.Medium, fontSize = (size.value * .21f).sp,
                        lineHeight = (size.value * .25f).sp, maxLines = 1)
                }
            else {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Outlined.Person,
                    null, Modifier.size(size * .3f), tint = colors.onPrimary,
                )
            }
        }
    }
}
