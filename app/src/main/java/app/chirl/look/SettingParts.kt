package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/* What the settings pages are made of. */

/** One setting: a plain icon, its name, and how it is set now. It lights up across the whole page. */
@Composable
internal fun SettingRow(
    icon: ImageVector?,
    title: String,
    detail: String = "",
    trail: (@Composable () -> Unit)? = null,
    click: (() -> Unit)? = null,
) =
    Box(Modifier.bleed()) {
        ChirlRow(
            AnnotatedString(title),
            Modifier.padding(horizontal = Bleed),
            detail = AnnotatedString(detail),
            lead = icon?.let { { PlainLead(it) } },
            trail = trail ?: if (click != null) ({ Onward() }) else null,
            lines = 3,
            low = true,
            click = click,
        )
    }

/** An icon without a tile, for a row that is a setting or a fact. */
@Composable
internal fun PlainLead(icon: ImageVector, tint: Color = Color.Unspecified) =
    Icon(icon, null, Modifier.size(24.dp), tint.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant })

/** A grey pebble with an icon, for a number that nobody has saved. */
@Composable
internal fun QuietFace(icon: ImageVector) =
    Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainer, Pebble), Alignment.Center) { PlainLead(icon) }

/** Nothing left to do here. */
@Composable
internal fun Tick() = Icon(Glyph.Check, null, Modifier.size(22.dp), MaterialTheme.colorScheme.primary)

/** It is allowed already. As wide as the button that stood here. */
@Composable
internal fun OnMark() =
    Row(Modifier.padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(Glyph.Check, null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        Text("On", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }

/** A row with one button of its own. With large text the button moves under the words. */
@Composable
internal fun OfferRow(
    title: String,
    detail: String,
    lead: (@Composable () -> Unit)? = null,
    low: Boolean = false,
    open: (() -> Unit)? = null,
    button: (@Composable (Modifier) -> Unit)? = null,
) {
    val tight = cramped()
    Column {
        Box(Modifier.bleed()) {
            ChirlRow(
                AnnotatedString(title),
                Modifier.padding(horizontal = Bleed),
                detail = AnnotatedString(detail),
                lead = lead,
                trail = button?.takeIf { !tight }?.let { { it(Modifier) } },
                lines = 3,
                low = low,
                click = open,
            )
        }
        if (tight) button?.invoke(Modifier.fillMaxWidth().padding(bottom = 8.dp))
    }
}

/** A warning or a promise in one quiet line, with its icon. */
@Composable
internal fun IconLine(icon: ImageVector, words: String, modifier: Modifier = Modifier, tint: Color = Color.Unspecified, ink: Color = MaterialTheme.colorScheme.onSurface) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint.takeOrElse { ink })
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ink)
    }

/** Words that nobody else should read. They stay dots until the eye is pressed. */
@Composable
internal fun SecretField(label: String, value: String, change: (String) -> Unit, modifier: Modifier = Modifier, problem: String? = null, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth(), shape = Corners.Tile, color = colors.surfaceContainer) {
        Row(Modifier.heightIn(min = 64.dp).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value,
                change,
                Modifier.weight(1f).semantics {
                    contentDescription = label
                    problem?.let { error(it) }
                },
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal, color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            ) { field ->
                Column {
                    Text(problem ?: label, Modifier.silent(), style = MaterialTheme.typography.bodySmall, color = if (problem != null) colors.error else colors.onSurfaceVariant)
                    field()
                }
            }
            SpringIconButton({ visible = !visible }) {
                Icon(if (visible) Glyph.EyeOff else Glyph.Eye, (if (visible) "Hide " else "Show ") + label.replaceFirstChar(Char::lowercase))
            }
        }
    }
}

/** Three colours that stand for a whole look, with its name under them. */
@Composable
internal fun ColourTile(title: String, detail: String, sample: List<Color>, chosen: Boolean, modifier: Modifier = Modifier, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        selected = chosen,
        onClick = choose,
        modifier = modifier.squish(touches, .97f),
        shape = Corners.Note,
        color = if (chosen) colors.primary else colors.surfaceContainer,
        contentColor = if (chosen) colors.onPrimary else colors.onSurface,
        interactionSource = touches,
    ) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                sample.forEach { Box(Modifier.size(30.dp).background(colors.background, CircleShape).padding(2.dp).background(it, CircleShape)) }
            }
            Column {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** One key of the keypad and who is behind it. Without a [tap] it only says so. */
@Composable
internal fun KeyTile(key: String, name: String?, says: String, modifier: Modifier = Modifier, mark: @Composable () -> Unit, tap: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    val body: @Composable () -> Unit = {
        Column(Modifier.heightIn(min = if (cramped()) 88.dp else 104.dp).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(key, style = MaterialTheme.typography.titleLarge)
                mark()
            }
            Text(
                name ?: "Not set",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (name != null) FontWeight.SemiBold else null,
                style = MaterialTheme.typography.bodyMedium,
                color = if (name != null) colors.onSurface else colors.onSurfaceVariant,
            )
        }
    }
    val color = if (name != null) colors.surfaceContainer else colors.surfaceContainerLow
    val place = modifier.semantics(mergeDescendants = true) { contentDescription = says }
    if (tap == null) Surface(place, Corners.Note, color, content = body)
    else Surface(tap, place.squish(touches, .96f), shape = Corners.Note, color = color, interactionSource = touches, content = body)
}

/** Stands for the wallpaper that a widget is on, so the widget can be seen before it is added. */
@Composable
internal fun WidgetStage(widget: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth(), Corners.Dialog, MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 22.dp).silent()) {
            Surface(Modifier.fillMaxWidth(), Corners.Bar, MaterialTheme.colorScheme.background, content = widget)
        }
    }

/** A share of something as a bar with its number. It is always wide enough for its words. */
@Composable
internal fun CountBar(name: String, count: String, part: Float, first: Boolean) {
    val colors = MaterialTheme.colorScheme
    val ink = if (first) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier.fillMaxWidth(part.coerceIn(.02f, 1f))
            .heightIn(min = 64.dp)
            .background(if (first) colors.secondaryContainer else colors.surfaceContainer, Corners.Tile)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 18.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), ink, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
        Text(count, color = ink, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize * .91f, fontFeatureSettings = "tnum"))
    }
}
