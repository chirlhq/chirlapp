package app.chirl.look

import android.app.UiModeManager
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView

private val day =
    lightColorScheme(
        primary = Color(0xFF006B4D),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD0EBDC),
        onPrimaryContainer = Color(0xFF123628),
        // Set every role Connect shows. Unset ones use Material's violet defaults.
        secondary = Color(0xFF3F6552),
        onSecondary = Color.White,
        tertiary = Color(0xFF75302B),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF6E08E),
        onTertiaryContainer = Color(0xFF3D3000),
        surfaceTint = Color(0xFF006B4D),
        inverseSurface = Color(0xFF2D312F),
        inverseOnSurface = Color(0xFFEEF2ED),
        inversePrimary = Color(0xFFA5E6C9),
        surfaceContainerLow = Color(0xFFF1F3F0),
        surfaceContainerHigh = Color(0xFFE3E7E2),
        surfaceContainerHighest = Color(0xFFDBE0DA),
        outlineVariant = Color(0xFFC5CDC7),
        secondaryContainer = Color(0xFFC5E6D5),
        onSecondaryContainer = Color(0xFF114832),
        background = Color(0xFFF7F8F6),
        surface = Color(0xFFF7F8F6),
        surfaceContainer = Color(0xFFE9ECE8),
        surfaceContainerLowest = Color.White,
        // Not quite surfaceContainer. If the two are equal, Material gives cards the quieter text colour.
        surfaceVariant = Color(0xFFE8ECE8),
        onSurfaceVariant = Color(0xFF48524C),
        onSurface = Color(0xFF181C19),
        onBackground = Color(0xFF181C19),
        outline = Color(0xFF66736A),
        error = Color(0xFFB52636),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF93000A),
    )
private val night =
    darkColorScheme(
        primary = Color(0xFFA5E6C9),
        onPrimary = Color(0xFF063725),
        primaryContainer = Color(0xFF264738),
        onPrimaryContainer = Color(0xFFDBF6E6),
        secondary = Color(0xFFB3D3C1),
        onSecondary = Color(0xFF1D3629),
        tertiary = Color(0xFFFFB4AB),
        onTertiary = Color(0xFF690005),
        tertiaryContainer = Color(0xFF514400),
        onTertiaryContainer = Color(0xFFF6E08E),
        surfaceTint = Color(0xFFA5E6C9),
        inverseSurface = Color(0xFFE0E3DF),
        inverseOnSurface = Color(0xFF2D312F),
        inversePrimary = Color(0xFF006B4D),
        surfaceContainerLow = Color(0xFF1B1F1C),
        surfaceContainerHigh = Color(0xFF292F2B),
        surfaceContainerHighest = Color(0xFF343B37),
        outlineVariant = Color(0xFF434C46),
        secondaryContainer = Color(0xFF335946),
        onSecondaryContainer = Color(0xFFD5F2E2),
        background = Color(0xFF141715),
        surface = Color(0xFF141715),
        surfaceContainer = Color(0xFF222825),
        surfaceContainerLowest = Color(0xFF0F1210),
        surfaceVariant = Color(0xFF303834),
        onSurfaceVariant = Color(0xFFC3CDC6),
        onSurface = Color(0xFFEAF0EB),
        onBackground = Color(0xFFEAF0EB),
        outline = Color(0xFF89968D),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
    )

// For people who ask Android for more contrast.
private val dayHigh =
    day.copy(
        primary = Color(0xFF003323),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFF00543C),
        onPrimaryContainer = Color(0xFFFFFFFF),
        secondary = Color(0xFF003323),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFF314F42),
        onSecondaryContainer = Color(0xFFFFFFFF),
        tertiary = Color(0xFF541713),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFF79332D),
        onTertiaryContainer = Color(0xFFFFFFFF),
        surfaceTint = Color(0xFF003323),
        inverseSurface = Color(0xFF2D312F),
        inverseOnSurface = Color(0xFFFFFFFF),
        background = Color(0xFFF7FAF6),
        surface = Color(0xFFF7FAF6),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEEF2ED),
        surfaceContainer = Color(0xFFE0E3DF),
        surfaceContainerHigh = Color(0xFFD1D5D1),
        surfaceContainerHighest = Color(0xFFC3C8C3),
        surfaceVariant = Color(0xFFD1D5D1),
        onSurface = Color(0xFF000000),
        onBackground = Color(0xFF000000),
        onSurfaceVariant = Color(0xFF000000),
        outline = Color(0xFF242E29),
        outlineVariant = Color(0xFF414C46),
        error = Color(0xFF600004),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFF98000A),
        onErrorContainer = Color(0xFFFFFFFF),
        inversePrimary = Color(0xFFB8FFDE),
    )
private val nightHigh =
    night.copy(
        primary = Color(0xFFB8FFDE),
        onPrimary = Color(0xFF000000),
        primaryContainer = Color(0xFF7ED3AE),
        onPrimaryContainer = Color(0xFF000E08),
        secondary = Color(0xFFB8FFDE),
        onSecondary = Color(0xFF000000),
        secondaryContainer = Color(0xFFA9CAB9),
        onSecondaryContainer = Color(0xFF000E08),
        tertiary = Color(0xFFFFECE9),
        onTertiary = Color(0xFF000000),
        tertiaryContainer = Color(0xFFFFAEA5),
        onTertiaryContainer = Color(0xFF220001),
        surfaceTint = Color(0xFFB8FFDE),
        inverseSurface = Color(0xFFE0E3DF),
        inverseOnSurface = Color(0xFF000000),
        background = Color(0xFF101412),
        surface = Color(0xFF101412),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF1C211E),
        surfaceContainer = Color(0xFF2D312F),
        surfaceContainerHigh = Color(0xFF383C39),
        surfaceContainerHighest = Color(0xFF434845),
        surfaceVariant = Color(0xFF383C39),
        onSurface = Color(0xFFFFFFFF),
        onBackground = Color(0xFFFFFFFF),
        onSurfaceVariant = Color(0xFFFFFFFF),
        outline = Color(0xFFE7F3EA),
        outlineVariant = Color(0xFFBAC5BE),
        error = Color(0xFFFFECE9),
        onError = Color(0xFF000000),
        errorContainer = Color(0xFFFFAEA4),
        onErrorContainer = Color(0xFF220001),
        inversePrimary = Color(0xFF003323),
    )

/** Whether this phone can give apps the colours of its wallpaper. */
@androidx.annotation.ChecksSdkIntAtLeast(api = 31)
internal val WALLPAPER = android.os.Build.VERSION.SDK_INT >= 31

/** Three colours that stand for the wallpaper's look, or for Chirl's own. */
@Composable
internal fun sampleOf(wallpaper: Boolean): List<Color> {
    val context = LocalContext.current
    return remember(context, wallpaper, LocalConfiguration.current) {
        val scheme = if (wallpaper && WALLPAPER) dynamicLightColorScheme(context) else day
        listOf(scheme.primary, scheme.tertiaryContainer, scheme.primaryContainer)
    }
}

@Composable
fun ConnectTheme(
    theme: String = "System",
    reducedMotion: Boolean = false,
    haptics: Boolean = true,
    wallpaper: Boolean = false,
    black: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark =
        when (theme) {
            "Dark" -> true
            "Light" -> false
            else -> isSystemInDarkTheme()
        }
    val view = LocalView.current
    val context = LocalContext.current
    val strong = highContrast()
    val still = reducedMotion || remember { animationsOff(context) }
    val scheme =
        // Read again when the phone's colours change.
        remember(dark, wallpaper, black, strong, context, LocalConfiguration.current) {
            val base =
                if (wallpaper && WALLPAPER)
                    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                else if (dark) if (strong) nightHigh else night
                else if (strong) dayHigh else day
            if (dark && black) base.copy(background = Color.Black, surface = Color.Black) else base
        }
    val people =
        remember(scheme, dark, strong) {
            huesFor(dark, strong).let { all ->
                if (wallpaper && WALLPAPER) all.map { it.towards(scheme.primary) } else all
            }
        }
    MaterialTheme(colorScheme = scheme, typography = ChirlType) {
        CompositionLocalProvider(
            LocalHapticFeedback provides remember(view, haptics) { Feel(view, haptics) },
            LocalReducedMotion provides still,
            LocalHues provides people,
            LocalIndication provides
                if (still) LocalIndication.current else SquishIndication,
            content = content,
        )
    }
}

/** Whether Android asks apps for more contrast. The wallpaper's colours already follow it. */
@Composable
private fun highContrast(): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 34) return false
    val context = LocalContext.current
    val modes = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var contrast by remember(modes) { mutableFloatStateOf(modes.contrast) }
    DisposableEffect(modes) {
        val heard = UiModeManager.ContrastChangeListener { contrast = it }
        modes.addContrastChangeListener(context.mainExecutor, heard)
        onDispose { modes.removeContrastChangeListener(heard) }
    }
    return contrast >= .5f
}

/** Android's own switch for people who want things to stay still. */
private fun animationsOff(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
