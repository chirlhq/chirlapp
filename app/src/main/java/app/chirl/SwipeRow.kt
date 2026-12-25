package app.chirl

import app.chirl.look.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a swipe does. [leaves] means the row goes away with it. */
internal class Swipe(val label: String, val icon: ImageVector, val leaves: Boolean = false, val act: () -> Unit)

/** How far a row has to move. Speed does not count, so a quick scroll never calls anyone. */
private val FAR = 104.dp

/**
 * A row that can be swiped to the [right] or to the [left]. A buzz and a stronger colour say that
 * letting go now will do it, and moving back cancels. Both are also reachable without a swipe, so
 * nothing here is told to a screen reader.
 */
@Composable
internal fun SwipeRow(right: Swipe?, left: Swipe?, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val far = with(LocalDensity.current) { FAR.toPx() }
    val shift = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableStateOf(false) }
    val toRight by rememberUpdatedState(right)
    val toLeft by rememberUpdatedState(left)
    val drag = rememberDraggableState { delta ->
        // Harder to pull past the point where it works, so that point can be felt.
        val pull = if (abs(shift.value) > far && delta * shift.value > 0) delta * .4f else delta
        val next = (shift.value + pull).coerceIn(if (toLeft == null) 0f else -width, if (toRight == null) 0f else width)
        scope.launch { shift.snapTo(next) }
        val now = abs(next) >= far
        if (now != armed) {
            armed = now
            haptics.performHapticFeedback(if (now) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentTick)
        }
    }
    Box(
        Modifier.fillMaxWidth()
            .onSizeChanged { width = it.width.toFloat() }
            .draggable(
                drag,
                Orientation.Horizontal,
                onDragStopped = {
                    val chosen = (if (shift.value > 0) toRight else toLeft).takeIf { armed }
                    armed = false
                    scope.launch {
                        if (chosen?.leaves == true) {
                            val end = if (shift.value > 0) width else -width
                            if (still) shift.snapTo(end) else shift.animateTo(end, tween(160))
                            chosen.act()
                            // The list drops this row. If it could not, the row comes back.
                            delay(2_500)
                        } else chosen?.act?.invoke()
                        if (still) shift.snapTo(0f) else shift.animateTo(0f, spring(.85f, 500f))
                    }
                },
            )
    ) {
        val side by remember { derivedStateOf { shift.value.compareTo(0f) } }
        (if (side > 0) right else if (side < 0) left else null)?.let { swipe ->
            // It stays strong while the row slides away.
            val on by remember { derivedStateOf { abs(shift.value) >= far } }
            val ink = if (on) colors.onPrimary else colors.onPrimaryContainer
            Row(
                Modifier.matchParentSize()
                    .drawBehind { drawRect(if (on) colors.primary else colors.primaryContainer) }
                    .padding(horizontal = 20.dp)
                    .silent(),
                Arrangement.spacedBy(10.dp, if (side > 0) Alignment.Start else Alignment.End),
                Alignment.CenterVertically,
            ) {
                Icon(swipe.icon, null, Modifier.size(24.dp), ink)
                // Earlier there is only room for a part of the word.
                if (on && !cramped()) Text(swipe.label, color = ink, style = MaterialTheme.typography.labelLarge)
            }
        }
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX = shift.value }.background(colors.surfaceContainer)) { content() }
    }
}
