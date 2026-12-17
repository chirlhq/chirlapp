package dev.connect.app

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView

private val day =
    lightColorScheme(
        primary = Color(0xFF006B4D),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD8EDE0),
        onPrimaryContainer = Color(0xFF123628),
        // Set every role Connect shows. Unset ones use Material's violet defaults.
        secondary = Color(0xFF3F6552),
        onSecondary = Color.White,
        tertiary = Color(0xFF006B4D),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD8EDE0),
        onTertiaryContainer = Color(0xFF123628),
        surfaceTint = Color(0xFF006B4D),
        inverseSurface = Color(0xFF26302B),
        inverseOnSurface = Color(0xFFEFF3EF),
        inversePrimary = Color(0xFFA5E6C9),
        surfaceContainerLow = Color(0xFFF1F3F0),
        surfaceContainerHigh = Color(0xFFE9ECE8),
        surfaceContainerHighest = Color(0xFFE3E7E2),
        outlineVariant = Color(0xFFC5CDC7),
        secondaryContainer = Color(0xFFC5E6D5),
        onSecondaryContainer = Color(0xFF114832),
        background = Color(0xFFF7F8F6),
        surface = Color(0xFFF7F8F6),
        surfaceContainer = Color(0xFFE9ECE8),
        surfaceContainerLowest = Color.White,
        surfaceVariant = Color(0xFFE9ECE8),
        onSurfaceVariant = Color(0xFF515B55),
        onSurface = Color(0xFF181C19),
        onBackground = Color(0xFF181C19),
        outline = Color(0xFF66736A),
        error = Color(0xFFB52636),
    )
private val night =
    darkColorScheme(
        primary = Color(0xFFA5E6C9),
        onPrimary = Color(0xFF063725),
        primaryContainer = Color(0xFF264738),
        onPrimaryContainer = Color(0xFFDBF6E6),
        secondary = Color(0xFFB3D3C1),
        onSecondary = Color(0xFF1D3629),
        tertiary = Color(0xFFA5E6C9),
        onTertiary = Color(0xFF063725),
        tertiaryContainer = Color(0xFF264738),
        onTertiaryContainer = Color(0xFFDBF6E6),
        surfaceTint = Color(0xFFA5E6C9),
        inverseSurface = Color(0xFFE3E7E2),
        inverseOnSurface = Color(0xFF26302B),
        inversePrimary = Color(0xFF006B4D),
        surfaceContainerLow = Color(0xFF1B1F1C),
        surfaceContainerHigh = Color(0xFF292F2B),
        surfaceContainerHighest = Color(0xFF303834),
        outlineVariant = Color(0xFF434C46),
        secondaryContainer = Color(0xFF335946),
        onSecondaryContainer = Color(0xFFD5F2E2),
        background = Color(0xFF141715),
        surface = Color(0xFF141715),
        surfaceContainer = Color(0xFF292F2B),
        surfaceContainerLowest = Color(0xFF202522),
        surfaceVariant = Color(0xFF303834),
        onSurfaceVariant = Color(0xFFC3CDC6),
        onSurface = Color(0xFFEAF0EB),
        onBackground = Color(0xFFEAF0EB),
        outline = Color(0xFF89968D),
        error = Color(0xFFFFB2B6),
    )

@Composable
fun ConnectTheme(
    theme: String = "System",
    reducedMotion: Boolean = false,
    haptics: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark =
        when (theme) {
            "Dark" -> true
            "Light" -> false
            else -> isSystemInDarkTheme()
        }
    val view = LocalView.current
    MaterialTheme(colorScheme = if (dark) night else day) {
        CompositionLocalProvider(
            LocalHapticFeedback provides remember(view, haptics) { Feel(view, haptics) },
            LocalReducedMotion provides reducedMotion,
            LocalIndication provides
                if (reducedMotion) LocalIndication.current else SquishIndication,
            content = content,
        )
    }
}
