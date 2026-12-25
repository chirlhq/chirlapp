package app.chirl.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* What a day and a time are chosen with. */

/** One of a few answers in a grid, in two lines. The chosen one fills. */
@Composable
internal fun ChoiceTile(title: String, detail: String, chosen: Boolean, modifier: Modifier = Modifier, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        selected = chosen,
        onClick = choose,
        modifier = modifier.squish(touches, .96f),
        shape = Corners.button(68.dp),
        color = if (chosen) colors.primary else colors.surfaceContainer,
        contentColor = if (chosen) colors.onPrimary else colors.onSurface,
        interactionSource = touches,
    ) {
        Column(Modifier.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.Center) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A day by its short name and number, or a picture that opens all days. */
@Composable
internal fun DayTile(name: String, number: String, says: String, chosen: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        selected = chosen,
        onClick = choose,
        modifier = modifier.squish(touches, .94f).semantics { contentDescription = says },
        shape = Corners.button(68.dp),
        color = if (chosen) colors.primary else colors.surfaceContainer,
        contentColor = if (chosen) colors.onPrimary else colors.onSurface,
        interactionSource = touches,
    ) {
        Column(
            Modifier.heightIn(min = 68.dp).padding(horizontal = 2.dp, vertical = 8.dp),
            Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(24.dp))
            else {
                Text(name, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                Text(number, Modifier.silent(), maxLines = 1, style = MaterialTheme.typography.titleLarge.copy(lineHeight = 26.sp))
            }
        }
    }
}

/** A large time with a step to each side. A tap on the time sets it exactly. */
@Composable
internal fun TimeStepper(time: String, earlier: () -> Unit, later: () -> Unit, exact: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Step(Glyph.Minus, "15 minutes earlier", earlier)
        Text(
            time,
            Modifier.weight(1f)
                .clip(Corners.Note)
                .clickable(onClickLabel = "Set the exact time", onClick = exact)
                .semantics { liveRegion = LiveRegionMode.Polite },
            textAlign = TextAlign.Center,
            maxLines = 1,
            // "12:30 PM" and large text shrink to the room there is.
            autoSize = TextAutoSize.StepBased(28.sp, 62.sp),
            style = MaterialTheme.typography.displayLarge.copy(fontSize = 62.sp, lineHeight = 74.sp, fontFeatureSettings = "tnum"),
        )
        Step(Glyph.Plus, "15 minutes later", later)
    }
}

@Composable
private fun Step(icon: ImageVector, says: String, tap: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        Modifier.size(60.dp).squish(touches, .9f),
        shape = Corners.button(60.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, says, Modifier.size(24.dp)) }
    }
}
