package app.chirl.look

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/* Small marks and the one yellow button. These are the only places where yellow is used. */

/** Something is due: a yellow dot and strong words. The words say it too, not only the colour. */
@Composable
internal fun DueLine(words: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Box(
            Modifier.size(9.dp)
                .background(colors.tertiaryContainer, Pebble)
                .border(1.dp, colors.onTertiaryContainer, Pebble)
        )
        Text(words, fontWeight = FontWeight.SemiBold, style = style, color = colors.onSurface)
    }
}

/** What a page makes. It stands beside the tabs, or alone in the corner. */
@Composable
internal fun PlusButton(label: String, modifier: Modifier = Modifier, icon: ImageVector = Glyph.Plus, size: Dp = 64.dp, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.size(size).squish(touches, .92f).semantics { text = AnnotatedString(label) },
        // A rounded square, so it reads as a button of its own and not as one more tab.
        shape = Corners.button(size),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(26.dp)) }
    }
}

/** An empty square that fills when chosen. The row around it carries the meaning for TalkBack. */
@Composable
internal fun CheckBox(chosen: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val box = RoundedCornerShape(10.dp)
    val fill by
        animateFloatAsState(
            if (chosen) 1f else 0f,
            if (LocalReducedMotion.current) snap() else spring(.5f, 700f),
            label = "chosen",
        )
    Box(
        modifier.size(28.dp).border(2.dp, if (chosen) colors.primary else colors.outline, box),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = fill
                    scaleY = fill
                    alpha = fill.coerceIn(0f, 1f)
                }
                .background(colors.primary, box),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyph.Check, null, Modifier.size(18.dp), tint = colors.onPrimary)
        }
    }
}

/** The same soft outline as a face. It fills for a moment, then the row folds away. */
@Composable
internal fun DoneRing(says: String, color: Color = MaterialTheme.colorScheme.primary, done: () -> Unit) {
    var filled by remember { mutableStateOf(false) }
    val still = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(filled) {
        if (!filled) return@LaunchedEffect
        // Leaving meanwhile must not undo a tap that was already confirmed.
        try {
            if (!still) delay(260)
        } finally {
            done()
        }
        // Still here a moment later means that saving failed, so the ring opens again.
        delay(1_500)
        filled = false
    }
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).squish(touches, .8f).clickable(touches, null, !filled, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            filled = true
        }
            .semantics { contentDescription = says },
        Alignment.Center,
    ) {
        val shape = remember(says) { Pebble.of(says) }
        val full = MaterialTheme.colorScheme.primary
        Box(
            // Grey while it waits, and always the main colour once it is done.
            Modifier.size(32.dp).border(2.2.dp, if (filled) full else color, shape).background(if (filled) full else Color.Transparent, shape),
            Alignment.Center,
        ) {
            // The tick is there from the start, so the ring reads as "done" and not as a choice.
            Icon(Glyph.Check, null, Modifier.size(18.dp), if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
        }
    }
}
