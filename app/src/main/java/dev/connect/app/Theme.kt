package dev.connect.app

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val day =
    lightColorScheme(
        primary = Color(0xFF006B4D),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD8EDE0),
        onPrimaryContainer = Color(0xFF123628),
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
    content: @Composable () -> Unit,
) {
    val dark =
        when (theme) {
            "Dark" -> true
            "Light" -> false
            else -> isSystemInDarkTheme()
        }
    MaterialTheme(colorScheme = if (dark) night else day) {
        CompositionLocalProvider(
            LocalReducedMotion provides reducedMotion,
            LocalIndication provides
                if (reducedMotion) LocalIndication.current else SquishIndication,
            content = content,
        )
    }
}
