package app.chirl.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/* What sound is played with. */

/**
 * A sound as bars, from 0 to 100 each. What was heard is in the main colour. A tap or a drag jumps
 * there. Without [bars] a plain line shows the place.
 */
@Composable
internal fun SoundWave(bars: List<Int>, part: Float, says: String, modifier: Modifier = Modifier, seek: (Float) -> Unit) {
    val heard = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    val jump by rememberUpdatedState(seek)
    fun at(x: Float, width: Int) = jump((x / width).coerceIn(0f, 1f))
    Canvas(
        modifier.fillMaxWidth()
            .height(96.dp)
            .semantics {
                contentDescription = "Position"
                stateDescription = says
                progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
                setProgress {
                    jump(it)
                    true
                }
            }
            .pointerInput(Unit) { detectTapGestures { at(it.x, size.width) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> at(change.position.x, size.width) } }
    ) {
        val round = CornerRadius(3.dp.toPx())
        val middle = size.height / 2
        if (bars.isEmpty()) {
            val thick = 4.dp.toPx()
            drawRoundRect(rest, Offset(0f, middle - thick / 2), Size(size.width, thick), round)
            drawRoundRect(heard, Offset(0f, middle - thick / 2), Size(size.width * part, thick), round)
            return@Canvas
        }
        val step = size.width / bars.size
        val gap = minOf(4.dp.toPx(), step * .4f)
        bars.forEachIndexed { i, loud ->
            val height = maxOf(8.dp.toPx(), size.height * loud / 100f)
            drawRoundRect(if ((i + .5f) / bars.size <= part) heard else rest, Offset(step * i + gap / 2, middle - height / 2), Size(step - gap, height), round)
        }
    }
}

/** Back a little, play or pause, and how fast. */
@Composable
internal fun PlayKeys(playing: Boolean, speed: String, speedSays: String, back: () -> Unit, play: () -> Unit, faster: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    @Composable
    fun Key(tap: () -> Unit, main: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
        val touches = remember { MutableInteractionSource() }
        Surface(
            tap,
            modifier.squish(touches, .93f),
            shape = Corners.button(60.dp),
            color = if (main) colors.primary else colors.surfaceContainer,
            contentColor = if (main) colors.onPrimary else colors.onSurface,
            interactionSource = touches,
        ) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        // The outer two have the same width, so Play stands in the middle.
        Key(back, false, Modifier.size(68.dp, 60.dp)) { Icon(Glyph.Restore, "Back 10 seconds", Modifier.size(24.dp)) }
        Key(play, true, Modifier.size(104.dp, 72.dp)) { Icon(if (playing) Glyph.Pause else Glyph.Play, if (playing) "Pause" else "Play", Modifier.size(30.dp)) }
        Key(faster, false, Modifier.size(68.dp, 60.dp).semantics(mergeDescendants = true) { contentDescription = speedSays }) {
            Capped { Text(speed, Modifier.silent(), maxLines = 1, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Words that were written at a moment of the sound. A tap plays from there. */
@Composable
internal fun MomentLine(time: String, words: String, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Play from here", onClick = tap).heightIn(min = 48.dp).padding(vertical = 12.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Text(time, color = colors.primary, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}
