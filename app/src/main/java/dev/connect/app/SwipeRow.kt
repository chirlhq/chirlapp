package dev.connect.app

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.connect.app.phone.placeVoiceCall
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a swipe does. [leaves] means the row goes away with it. */
internal class Swipe(
    val label: String,
    val icon: ImageVector,
    val danger: Boolean = false,
    val leaves: Boolean = false,
    val act: () -> Unit,
)

/** How far a row has to move. Speed doesn't count, so a quick scroll never calls anyone. */
private val FAR = 104.dp

/**
 * A row that can be swiped to the [right] or to the [left]. A buzz and a stronger colour say that
 * letting go now will do it, and moving back cancels. Everything here is also reachable without
 * swiping, so it adds nothing for a screen reader.
 */
@Composable
internal fun SwipeRow(
    right: Swipe?,
    left: Swipe?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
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
    val drag =
        rememberDraggableState { delta ->
            // Harder to pull past the point where it works, so that point can be felt.
            val pull = if (abs(shift.value) > far && delta * shift.value > 0) delta * .4f else delta
            val next =
                (shift.value + pull).coerceIn(
                    if (toLeft == null) 0f else -width,
                    if (toRight == null) 0f else width,
                )
            scope.launch { shift.snapTo(next) }
            val now = abs(next) >= far
            if (now != armed) {
                armed = now
                haptics.performHapticFeedback(
                    if (now) HapticFeedbackType.GestureThresholdActivate
                    else HapticFeedbackType.SegmentTick
                )
            }
        }
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width.toFloat() }
            .clip(RoundedCornerShape(20.dp))
            .draggable(
                drag,
                Orientation.Horizontal,
                enabled = right != null || left != null,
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
            val strong = if (swipe.danger) colors.error else colors.primary
            val onStrong = if (swipe.danger) colors.onError else colors.onPrimary
            val soft = if (swipe.danger) colors.error.copy(alpha = .16f) else colors.primaryContainer
            val size by
                animateFloatAsState(
                    if (armed) 1.15f else .9f,
                    if (still) snap() else spring(.5f, 700f),
                    label = "swipe",
                )
            // It stays strong while the row slides away.
            val on by remember { derivedStateOf { armed || abs(shift.value) >= far } }
            Row(
                Modifier.matchParentSize()
                    .drawBehind { drawRect(if (on) strong else soft) }
                    .padding(horizontal = 20.dp)
                    .clearAndSetSemantics {},
                Arrangement.spacedBy(
                    10.dp,
                    if (side > 0) Alignment.Start else Alignment.End,
                ),
                Alignment.CenterVertically,
            ) {
                val ink = if (on) onStrong else if (swipe.danger) colors.error else colors.primary
                Icon(
                    swipe.icon,
                    null,
                    Modifier.size(24.dp).graphicsLayer {
                        scaleX = size
                        scaleY = size
                    },
                    ink,
                )
                // Earlier there is only room for a part of the word.
                if (on && !cramped())
                    Text(swipe.label, color = ink, style = MaterialTheme.typography.labelLarge)
            }
        }
        Box(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationX = shift.value }
                .background(colors.background)
        ) {
            content()
        }
    }
}

/** Right calls and left writes, for every row about one person. */
@Composable
internal fun PersonSwipe(
    number: String,
    prefs: Preferences?,
    context: Context,
    go: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val on = prefs?.swipes == true && number.isNotBlank()
    // Banks and shops write under a name, and a group has no number to call.
    val callable = on && number.any(Char::isDigit) && number.none { it.isLetter() || it == ',' }
    SwipeRow(
        if (callable) Swipe("Call", Icons.Outlined.Phone) { placeVoiceCall(context, number) }
        else null,
        if (on)
            Swipe("Message", Icons.Outlined.ChatBubbleOutline) { go(Screen(Page.Chat, number)) }
        else null,
        modifier,
        content,
    )
}
