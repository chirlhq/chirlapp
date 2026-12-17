package dev.connect.app.phone

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.connect.app.Capped
import dev.connect.app.LocalReducedMotion
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One button for a ringing call: towards the end answers, towards the start declines. Only the
 * distance counts, so a brush in a pocket does nothing and sliding back cancels. A tap shows which
 * way to go. Screen readers get both choices as plain actions.
 */
@Composable
internal fun AnswerSlide(icon: ImageVector, answer: () -> Unit, decline: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val accept by rememberUpdatedState(answer)
    val refuse by rememberUpdatedState(decline)
    val way = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val at = remember { Animatable(0f) }
    // Counts finished slides, so the button comes back if the call is still ringing after one.
    var sent by remember { mutableIntStateOf(0) }
    LaunchedEffect(sent) {
        if (sent > 0) {
            delay(2_500)
            at.animateTo(0f)
        }
    }
    BoxWithConstraints(
        Modifier.widthIn(max = 340.dp).fillMaxWidth().height(76.dp),
        contentAlignment = Alignment.Center,
    ) {
        val far = with(LocalDensity.current) { ((maxWidth - 76.dp) / 2).toPx() }
        val needed = far * .62f
        Box(
            Modifier.fillMaxSize()
                .background(colors.primaryContainer, CircleShape)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = "Incoming call"
                    onClick("Answer") { accept(); true }
                    customActions =
                        listOf(
                            CustomAccessibilityAction("Answer") { accept(); true },
                            CustomAccessibilityAction("Decline") { refuse(); true },
                        )
                }
                .pointerInput(still) {
                    detectTapGestures {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        if (!still)
                            scope.launch {
                                at.animateTo(22.dp.toPx(), tween(130))
                                at.animateTo(-22.dp.toPx(), tween(220))
                                at.animateTo(0f, spring(.6f, 500f))
                            }
                    }
                }
                .pointerInput(far) {
                    var armed = false
                    fun back() {
                        scope.launch { if (still) at.snapTo(0f) else at.animateTo(0f, spring(.75f, 420f)) }
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { armed = false },
                        onDragCancel = { back() },
                        onDragEnd = {
                            val end = at.value
                            if (abs(end) < needed) back()
                            else {
                                scope.launch { at.animateTo(far * sign(end), tween(90)) }
                                sent++
                                if (end * way > 0) accept() else refuse()
                            }
                        },
                    ) { change, dx ->
                        change.consume()
                        val next = (at.value + dx).coerceIn(-far, far)
                        val now = abs(next) >= needed
                        if (now != armed) {
                            armed = now
                            haptics.performHapticFeedback(
                                if (now) HapticFeedbackType.GestureThresholdActivate
                                else HapticFeedbackType.ContextClick
                            )
                        }
                        scope.launch { at.snapTo(next) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // The word being slid over fades, and the other one steps back.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer {
                    alpha = 1f - (abs(at.value) / needed).coerceIn(0f, 1f) * .85f
                },
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Capped { Text("Decline", style = MaterialTheme.typography.titleMedium, color = colors.error) }
                Capped { Text("Answer", style = MaterialTheme.typography.titleMedium, color = colors.primary) }
            }
            val turn = { (at.value * way / needed).coerceIn(-1f, 1f) }
            val red = (-turn()).coerceAtLeast(0f)
            Box(
                Modifier.graphicsLayer { translationX = at.value }
                    .size(64.dp)
                    .background(lerp(colors.primary, colors.error, red), CircleShape),
                Alignment.Center,
            ) {
                Icon(
                    icon,
                    null,
                    // The receiver goes down as it moves towards Decline.
                    Modifier.size(30.dp).graphicsLayer { rotationZ = 135f * red },
                    tint = lerp(colors.onPrimary, colors.onError, red),
                )
            }
        }
    }
}
