package dev.connect.app

import androidx.activity.BackEventCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.Interaction as Touch
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale as drawScaled
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** True when Connect's Reduce motion setting is on. Compose handles the system setting itself. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Pages bubble up over a still, opaque screen and drop back down. Springs carry the movement and
 * the short fades only soften the edge.
 */
class ScreenMotion(private val reduced: Boolean) {
    fun enter(target: Page): EnterTransition =
        when {
            reduced -> EnterTransition.None
            target in tabs -> fadeIn(tween(90))
            else ->
                fadeIn(tween(90)) +
                    scaleIn(spring(.6f, 450f), initialScale = .86f) +
                    slideInVertically(spring(.7f, 450f, IntOffset(1, 1))) { it / 10 }
        }

    /** Holds the covered screen until the new one has settled over it. */
    fun exit(target: Page): ExitTransition =
        if (reduced) ExitTransition.None
        else fadeOut(snap(delayMillis = if (target in tabs) 100 else 280))

    fun popExit(leaving: Page): ExitTransition =
        when {
            reduced -> ExitTransition.None
            leaving in tabs -> fadeOut(tween(90))
            else ->
                // Fixed and short. A settling spring would leave an invisible page taking taps.
                fadeOut(tween(CLOSE)) +
                    scaleOut(tween(CLOSE), targetScale = .88f) +
                    slideOutVertically(tween(CLOSE)) { it / 12 }
        }

    /** Follows the finger. The page stays visible until late so the gesture never looks dead. */
    fun swipeExit(edge: Int): ExitTransition {
        if (reduced) return ExitTransition.None
        val side = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1
        return scaleOut(tween(SWIPE, easing = LinearEasing), targetScale = .84f) +
            slideOutHorizontally(tween(SWIPE, easing = LinearEasing)) { side * it / 5 } +
            fadeOut(tween(SWIPE / 2, SWIPE / 2, LinearEasing))
    }

    private companion object {
        const val CLOSE = 140
        const val SWIPE = 200
    }
}

/** Runs from 0 to 1 with overshoot when [play] is true on first composition. */
@Composable
fun rememberPop(play: Boolean): Animatable<Float, *> {
    val pop = remember { Animatable(if (play) 0f else 1f) }
    // Starts after the first frame, so a slow first frame cannot swallow the movement.
    LaunchedEffect(pop) { if (pop.value != 1f) pop.animateTo(1f, spring(.45f, 420f)) }
    return pop
}

/** A small settle for a screen that is shown again after the page above it closes. */
@Composable
fun rememberReveal(enabled: Boolean): Animatable<Float, *> {
    var seen by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { Animatable(if (seen && enabled) .965f else 1f) }
    LaunchedEffect(reveal) {
        seen = true
        if (reveal.value != 1f) reveal.animateTo(1f, spring(.5f, 420f))
    }
    return reveal
}

private suspend fun Animatable<Float, *>.follow(touches: InteractionSource, pressed: Float) {
    touches.interactions.collectLatest { touch: Touch ->
        when (touch) {
            is PressInteraction.Press -> animateTo(pressed, spring(stiffness = 1800f))
            is PressInteraction.Release -> {
                // A quick tap still squishes before it springs back.
                animateTo(pressed, spring(stiffness = 4000f))
                animateTo(1f, spring(.38f, 480f))
            }
            is PressInteraction.Cancel -> animateTo(1f, spring(.6f, 480f))
        }
    }
}

@Composable
fun Modifier.squish(
    touches: InteractionSource,
    pressed: Float = .92f,
    /** What a tap feels like. Null when the control answers in its own way. */
    feel: HapticFeedbackType? = HapticFeedbackType.ContextClick,
): Modifier {
    val haptics = LocalHapticFeedback.current
    if (feel != null)
        LaunchedEffect(touches, haptics) {
            touches.interactions.collect {
                if (it is PressInteraction.Release) haptics.performHapticFeedback(feel)
            }
        }
    if (LocalReducedMotion.current) return this
    val scale = remember { Animatable(1f) }
    LaunchedEffect(touches) { scale.follow(touches, pressed) }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Press feedback for plain clickable rows. */
data object SquishIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        SquishNode(interactionSource)
}

private class SquishNode(private val touches: InteractionSource) :
    Modifier.Node(), DrawModifierNode {
    private val grow = Animatable(1f)

    override fun onAttach() {
        coroutineScope.launch { grow.follow(touches, PRESSED) }
    }

    override fun ContentDrawScope.draw() {
        val shade = ((1f - grow.value) / (1f - PRESSED)).coerceIn(0f, 1f)
        if (shade > 0f) drawRect(Color.Gray, alpha = .12f * shade)
        drawScaled(grow.value) { this@draw.drawContent() }
    }

    private companion object {
        const val PRESSED = .96f
    }
}

@Composable
fun SpringButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Button(
        onClick,
        modifier.squish(touches, .95f),
        enabled,
        shape,
        contentPadding = contentPadding,
        interactionSource = touches,
        content = content,
    )
}

@Composable
fun SpringTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick,
        modifier.squish(touches, .93f),
        enabled,
        shape,
        contentPadding = contentPadding,
        interactionSource = touches,
        content = content,
    )
}

@Composable
fun SpringIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    IconButton(
        onClick,
        modifier.squish(touches, .8f),
        enabled,
        interactionSource = touches,
        content = content,
    )
}

@Composable
fun SpringFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    FilledIconButton(
        onClick,
        modifier.squish(touches, .82f),
        enabled,
        interactionSource = touches,
        content = content,
    )
}
