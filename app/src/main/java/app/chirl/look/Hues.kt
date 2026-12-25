package app.chirl.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils

/** The colour of a person's shape, of the initials on it, and a strong one for plain ground. */
internal data class Hue(val shape: Color, val ink: Color, val strong: Color)

/**
 * By the number saved with each person. Every pair keeps the initials easy to read. The order is saved with people, so
 * a new colour goes last.
 */
internal val dayHues =
    listOf(
        Hue(Color(0xFFA5F3CA), Color(0xFF002F1D), Color(0xFF006C4A)),
        Hue(Color(0xFFFFDDB3), Color(0xFF392300), Color(0xFF825500)),
        Hue(Color(0xFFE4DFFF), Color(0xFF200088), Color(0xFF594CC3)),
        Hue(Color(0xFFFFDADA), Color(0xFF580013), Color(0xFFA83541)),
        Hue(Color(0xFFCDE5FF), Color(0xFF002A45), Color(0xFF00639A)),
        Hue(Color(0xFFE3E98D), Color(0xFF272A00), Color(0xFF5D6300)),
    )
private val nightHues =
    listOf(
        Hue(Color(0xFF005236), Color(0xFF8EFEC8), Color(0xFF6BDBA8)),
        Hue(Color(0xFF624000), Color(0xFFFFE4C3), Color(0xFFFFB94F)),
        Hue(Color(0xFF453F7B), Color(0xFFEAE5FF), Color(0xFFC6BFFF)),
        Hue(Color(0xFF743136), Color(0xFFFFE1E1), Color(0xFFFFB3B5)),
        Hue(Color(0xFF004A75), Color(0xFFD8EAFF), Color(0xFF95CCFF)),
        Hue(Color(0xFF464A00), Color(0xFFE8F069), Color(0xFFC6CE4A)),
    )
private val dayHuesHigh =
    listOf(
        Hue(Color(0xFF005236), Color(0xFFFFFFFF), Color(0xFF006C4A)),
        Hue(Color(0xFF624000), Color(0xFFFFFFFF), Color(0xFF825500)),
        Hue(Color(0xFF453F7B), Color(0xFFFFFFFF), Color(0xFF594CC3)),
        Hue(Color(0xFF743136), Color(0xFFFFFFFF), Color(0xFFA83541)),
        Hue(Color(0xFF004A75), Color(0xFFFFFFFF), Color(0xFF00639A)),
        Hue(Color(0xFF464A00), Color(0xFFFFFFFF), Color(0xFF5D6300)),
    )
private val nightHuesHigh =
    listOf(
        Hue(Color(0xFF8AD6AF), Color(0xFF00150B), Color(0xFF6BDBA8)),
        Hue(Color(0xFFF6BC69), Color(0xFF1B0E00), Color(0xFFFFB94F)),
        Hue(Color(0xFFC6BFFF), Color(0xFF0D0048), Color(0xFFC6BFFF)),
        Hue(Color(0xFFFFB3B5), Color(0xFF2C0006), Color(0xFFFFB3B5)),
        Hue(Color(0xFF96CCFE), Color(0xFF001222), Color(0xFF95CCFF)),
        Hue(Color(0xFFC7CC74), Color(0xFF111200), Color(0xFFC6CE4A)),
    )

internal fun huesFor(dark: Boolean, strong: Boolean) =
    if (dark) if (strong) nightHuesHigh else nightHues else if (strong) dayHuesHigh else dayHues

/** Leans towards the wallpaper's colour, never so far that two people start to look alike. */
internal fun Hue.towards(main: Color): Hue {
    val target = FloatArray(3).also { ColorUtils.colorToHSL(main.toArgb(), it) }
    if (target[1] < .08f) return this
    fun lean(color: Color): Color {
        val own = FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }
        val apart = (target[0] - own[0] + 540f) % 360f - 180f
        own[0] = (own[0] + (apart / 2).coerceIn(-15f, 15f) + 360f) % 360f
        return Color(ColorUtils.HSLToColor(own))
    }
    return Hue(lean(shape), lean(ink), lean(strong))
}

internal val LocalHues = staticCompositionLocalOf { dayHues }

@Composable internal fun hues(): List<Hue> = LocalHues.current
