package dev.connect.app

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.times
import kotlin.math.ceil

/**
 * The letters of a long list at its edge. Touch or slide to jump. [starts] is the place of each
 * heading in the list. Screen readers move by heading instead, so it is hidden from them.
 */
@Composable
internal fun LetterStrip(
    titles: List<String>,
    starts: List<Int>,
    list: LazyListState,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf<Int?>(null) }
    val here by
        remember(starts, list) {
            derivedStateOf {
                (starts.indexOfLast { it <= list.firstVisibleItemIndex }).coerceIn(titles.indices)
            }
        }
    BoxWithConstraints(modifier.fillMaxHeight().clearAndSetSemantics {}) {
        val step = min(maxHeight / titles.size, 22.dp)
        // With little height some letters are left out, but sliding still reaches every one.
        val every = ceil(13.dp / step).toInt().coerceAtLeast(1)
        Column(
            Modifier.align(Alignment.CenterEnd).width(32.dp).pointerInput(titles, starts) {
                awaitEachGesture {
                    val touch = awaitFirstDown()
                    fun jump(y: Float) {
                        val next = (y / size.height * titles.size).toInt().coerceIn(titles.indices)
                        if (next == held) return
                        held = next
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        list.requestScrollToItem(starts[next])
                    }
                    jump(touch.position.y)
                    touch.consume()
                    do {
                        val change = awaitPointerEvent().changes.first()
                        jump(change.position.y)
                        change.consume()
                    } while (change.pressed)
                    held = null
                }
            }
        ) {
            titles.forEachIndexed { index, title ->
                val on = index == (held ?: here)
                Box(Modifier.fillMaxWidth().height(step), Alignment.Center) {
                    if (index % every == 0 || on) {
                        if (on) Box(Modifier.size(16.dp).background(colors.primary, CircleShape))
                        Letter(title, 10, if (on) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
        held?.let { index ->
            val top = (maxHeight - titles.size * step) / 2
            Box(
                Modifier.align(Alignment.TopEnd)
                    .offset(
                        (-44).dp,
                        (top + (index + .5f) * step - 32.dp).coerceIn(0.dp, maxHeight - 64.dp),
                    )
                    .size(64.dp)
                    .background(colors.primary, Pebble),
                Alignment.Center,
            ) {
                Letter(titles[index], 26, colors.onPrimary)
            }
        }
    }
}

/** Drawn at a fixed size, because the strip has no room to grow. */
@Composable
private fun Letter(title: String, size: Int, color: androidx.compose.ui.graphics.Color) {
    when (title) {
        "Favourites" -> Icon(Icons.Filled.Star, null, Modifier.size((size + 2).dp), color)
        else ->
            Text(
                if (title == "Numbers") "#" else title,
                color = color,
                fontSize = with(LocalDensity.current) { size.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
    }
}
