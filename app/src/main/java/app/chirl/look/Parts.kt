package app.chirl.look

import androidx.compose.ui.draw.clip
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * Cards, rows, buttons and sheets. With Look.kt and Joined.kt, this is everything a screen is
 * built from. A screen passes values in and gets taps back. Nothing here knows the app's state.
 */

/** Every outline in Chirl. A small corner, the tail, means that the card speaks. */
internal object Corners {
    /** A large message from Chirl: the one suggestion, a live code, a warning. */
    val Card = tail(32.dp, 8.dp)
    /** A smaller one: an offer, a note box, a tip. */
    val SmallCard = tail(26.dp, 8.dp)
    /** A kept text. */
    /** Who a call is with. */
    val Caller = tail(44.dp, 10.dp)
    val Kept = tail(24.dp, 6.dp)
    /** One line about something else that goes on, such as the call that waits. */
    val Bar = RoundedCornerShape(26.dp)
    /** The small tag that names a SIM. */
    val Line = tail(18.dp, 6.dp)
    val Mine = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 5.dp, bottomStart = 22.dp)
    val Theirs = tail(22.dp, 5.dp)
    /** The box you write in points at Send. */
    val Write = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomEnd = 8.dp, bottomStart = 30.dp)
    /** The same for a chat, as round as the bubbles above it. */
    val Text = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 8.dp, bottomStart = 22.dp)
    val Ask = tail(30.dp, 8.dp)
    val Note = RoundedCornerShape(22.dp)
    val Tile = RoundedCornerShape(18.dp)
    /** The mark behind the letter you are at, beside a long list. */
    val Letter = RoundedCornerShape(9.dp)
    /** A business is not a person, so it gets the square tile that other things get. */
    fun business(size: Dp) = RoundedCornerShape(size * .37f)
    val Dialog = RoundedCornerShape(28.dp)
    /** A page that stands beside the list. */
    val Pane = RoundedCornerShape(30.dp)
    /** A row that is pressed or selected. At rest it has no outline. */
    val Row = RoundedCornerShape(16.dp)
    val Sheet = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)
    /** The same sheet when it stands at the end of a wide screen. */
    val SideSheet = RoundedCornerShape(topStart = 36.dp, bottomStart = 36.dp)
    /** The top of a chat, open towards what was said. */
    val Head = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)
    val Who = RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp)

    private fun tail(round: Dp, tail: Dp) =
        RoundedCornerShape(topStart = round, topEnd = round, bottomEnd = round, bottomStart = tail)

    /** How round a button is, by its height, so that all of them look like one family. */
    fun round(height: Dp): Dp = if (height <= 48.dp) 16.dp else if (height <= 56.dp) 18.dp else 22.dp

    fun button(height: Dp): Shape = RoundedCornerShape(round(height))

    /** Part [i] of [count] things side by side: round outside and tight where they meet. */
    fun beside(i: Int, count: Int, round: Dp, meet: Dp = 8.dp): Shape {
        val start = if (i == 0) round else meet
        val end = if (i == count - 1) round else meet
        return RoundedCornerShape(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start)
    }
}

/** Every spring in Chirl, by what it moves. The Animations board names the same ones. */
internal object Springs {
    /** A chosen chip squares off, and Copy says that it did. */
    fun <T> chip(): FiniteAnimationSpec<T> = spring(.7f, 600f)
    /** The next tab, with its name leading. */
    fun <T> tab(): FiniteAnimationSpec<T> = spring(.85f, 420f)
    fun <T> person(): FiniteAnimationSpec<T> = spring(.7f, 380f)
    fun <T> sent(): FiniteAnimationSpec<T> = spring(.55f, 480f)
    /** A finished row folds, and a call's tray rises. */
    fun <T> fold(): FiniteAnimationSpec<T> = spring(.8f, 420f)
    fun <T> drop(): FiniteAnimationSpec<T> = spring(.7f, 400f)
    fun <T> shrink(): FiniteAnimationSpec<T> = spring(.85f, 300f)
}

/** The same spring, or a cut when things should stay still. */
@Composable
internal fun <T> FiniteAnimationSpec<T>.orCut(): FiniteAnimationSpec<T> =
    if (LocalReducedMotion.current) snap() else this

/** The name of a group of rows, with room for one quiet action. */
@Composable
internal fun SectionHead(text: String, modifier: Modifier = Modifier, action: String? = null, tap: () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null)
            TextButton(tap, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(action, style = MaterialTheme.typography.titleSmall)
            }
    }
}

/** A quiet sentence under a group. */
@Composable
internal fun Footnote(text: String, modifier: Modifier = Modifier) =
    Text(
        text,
        modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/**
 * One row, whatever it is about: something at the start, two lines, and something at the end. It
 * sits on the ground without a box. Only a [color], as for a selected row, gives it one.
 */
@Composable
internal fun ChirlRow(
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    detail: AnnotatedString? = null,
    /** A small picture before the detail, such as the arrow of a missed call. */
    mark: ImageVector? = null,
    markTint: Color = Color.Unspecified,
    lead: (@Composable () -> Unit)? = null,
    trail: (@Composable () -> Unit)? = null,
    hold: (() -> Unit)? = null,
    /** What a screen reader says a long press does. */
    holdLabel: String = "Select",
    /** Detail lines before the rest is cut. Large text always gets one more. */
    lines: Int = 2,
    /** New to the person, so the words are stronger. */
    fresh: Boolean = false,
    alert: Boolean = false,
    color: Color = Color.Unspecified,
    ink: Color = LocalContentColor.current,
    /** In place of the detail, for a line that is more than words. */
    below: (@Composable () -> Unit)? = null,
    /** Without a face or a tile at the start, a row needs less height. */
    low: Boolean = false,
    /** For the one row that a page is about. */
    large: Boolean = false,
    click: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(Corners.Row)
            .then(if (color == Color.Unspecified) Modifier else Modifier.background(color))
            .then(
                when {
                    hold != null -> Modifier.combinedClickable(onLongClickLabel = holdLabel, onLongClick = hold, onClick = click ?: {})
                    click != null -> Modifier.clickable(role = Role.Button, onClick = click)
                    else -> Modifier
                }
            )
            .then(modifier)
            .heightIn(min = if (low) 64.dp else 72.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                title,
                maxLines = if (cramped()) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (large) null else FontWeight.SemiBold,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                color = ink,
            )
            below?.invoke()
            if (!detail.isNullOrEmpty()) {
                val tint =
                    when {
                        alert -> colors.error
                        color != Color.Unspecified || fresh -> ink
                        else -> colors.onSurfaceVariant
                    }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mark != null) Icon(mark, null, Modifier.size(17.dp), markTint.takeOrElse { tint })
                    Text(
                        detail,
                        maxLines = if (cramped()) lines + 1 else lines,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (fresh) FontWeight.SemiBold else null,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tint,
                    )
                }
            }
        }
        trail?.invoke()
    }
}

/** How far a lit row reaches past its words, so a face or a tick never touches its edge. */
internal val Bleed = 8.dp

/** Reaches [Bleed] past both sides. Pad the content by the same, and it stays in line with the page. */
internal fun Modifier.bleed(): Modifier = layout { measurable, limits ->
    val side = Bleed.roundToPx()
    val width = limits.maxWidth + 2 * side
    val placed = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
    layout(limits.maxWidth, placed.height) { placed.place(-side, 0) }
}

/** The small arrow at the end of a row that opens a page. */
@Composable
internal fun Onward() = Icon(Glyph.Right, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)

/** A time at the end of a row. */
@Composable
internal fun When(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** An amount at the end of a row. Money that came in is in the main colour and has a plus. */
@Composable
internal fun Sum(text: String, came: Boolean = false) =
    Text(
        if (came) "+$text" else text,
        style = MaterialTheme.typography.titleMedium,
        color = if (came) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    )

/** Chirl says something: a grey card with a tail. Red only for a warning. */
@Composable
internal fun SpeakCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    shape: Shape = Corners.Card,
    padding: PaddingValues = PaddingValues(18.dp),
    gap: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = shape, color = color, contentColor = ink) {
        Column(Modifier.padding(padding), Arrangement.spacedBy(gap), content = content)
    }
}

/** The bird, or an [icon], beside one plain statement, on the ground at the top of a page. */
@Composable
internal fun StateHead(title: String, detail: String, pose: Pose = Pose.Idle, icon: ImageVector? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        if (icon == null) Bird(Modifier.size(44.dp), pose)
        else Box(Modifier.size(44.dp), Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One choice out of a few. The chosen one fills. */
@Composable
internal fun <T> Segments(
    options: List<Pair<T, String>>,
    chosen: T,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    quiet: Color = MaterialTheme.colorScheme.surfaceContainer,
    choose: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val body: @Composable (Pair<T, String>, Modifier) -> Unit = { (value, label), place ->
        val on = value == chosen
        Surface(
            selected = on,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                choose(value)
            },
            modifier = place.heightIn(min = height).semantics { contentDescription = label },
            shape = Corners.button(height),
            color = if (on) colors.primary else quiet,
            contentColor = if (on) colors.onPrimary else colors.onSurface,
        ) {
            Box(Modifier.padding(horizontal = 6.dp), Alignment.Center) {
                Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
            }
        }
    }
    if (cramped())
        Column(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(4.dp)) {
            options.forEach { body(it, Modifier.fillMaxWidth()) }
        }
    else
        Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(4.dp)) {
            options.forEach { body(it, Modifier.weight(1f)) }
        }
}

/** A row that asks one question and answers it in place. */
@Composable
internal fun <T> SegmentRow(title: String, detail: String, options: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
        Arrangement.spacedBy(11.dp),
    ) {
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Segments(options, chosen, choose = choose)
    }
}

/** On or off. The row around it takes the tap. */
@Composable
internal fun Toggle(on: Boolean, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val track by animateColorAsState(if (on) colors.primary else colors.surfaceContainerHighest, Springs.chip<Color>().orCut(), label = "track")
    val knob by animateDpAsState(if (on) 24.dp else 16.dp, Springs.chip<Dp>().orCut(), label = "knob")
    val place by animateDpAsState(if (on) 24.dp else 8.dp, Springs.chip<Dp>().orCut(), label = "place")
    Box(
        Modifier.size(52.dp, 32.dp)
            .background(if (enabled) track else track.copy(alpha = .5f), CircleShape)
            .border(2.dp, if (on) Color.Transparent else colors.outline, CircleShape),
        Alignment.CenterStart,
    ) {
        Box(Modifier.offset(x = place).size(knob).background(if (on) colors.onPrimary else colors.outline, CircleShape))
    }
}

/** What a call was, as a pill in the person's colour. A longer call is a longer pill. */
@Composable
internal fun SaidPill(
    icon: ImageVector,
    words: String,
    width: Float,
    color: Color,
    ink: Color,
    modifier: Modifier = Modifier,
    tap: (() -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth(width).then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier),
        shape = Corners.Note,
        color = color,
        contentColor = ink,
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(icon, null, Modifier.size(19.dp))
            Text(words, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** The bubble of a text, yours or theirs. */
@Composable
internal fun Said(
    mine: Boolean,
    modifier: Modifier = Modifier,
    /** Only the last of several texts in a row has the tail. */
    tail: Boolean = true,
    /** It did not go out. */
    failed: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.widthIn(max = 292.dp),
        shape = if (!tail) Corners.Note else if (mine) Corners.Mine else Corners.Theirs,
        color = if (failed) colors.errorContainer else if (mine) colors.primary else colors.surfaceContainer,
        contentColor = if (failed) colors.onErrorContainer else if (mine) colors.onPrimary else colors.onSurface,
        content = content,
    )
}

/** Copies and says so. No other message appears. */
@Composable
internal fun CopyButton(
    modifier: Modifier = Modifier,
    label: String = "Copy",
    height: Dp = 52.dp,
    copy: () -> Unit,
) {
    var done by remember { mutableIntStateOf(0) }
    LaunchedEffect(done) {
        if (done > 0) {
            delay(2_000)
            done = 0
        }
    }
    val touches = remember { MutableInteractionSource() }
    Surface(
        {
            copy()
            done++
        },
        modifier.squish(touches, .95f),
        shape = Corners.button(height),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = height).padding(horizontal = 20.dp),
            Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(if (done > 0) Glyph.Check else Glyph.Copy, null, Modifier.size(20.dp))
            Text(if (done > 0) "Copied" else label, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A small copy button at the end of a row, which answers with a tick. */
@Composable
internal fun CopyDot(says: String, color: Color = MaterialTheme.colorScheme.surfaceContainer, copy: () -> Unit) {
    var done by remember { mutableIntStateOf(0) }
    LaunchedEffect(done) {
        if (done > 0) {
            delay(2_000)
            done = 0
        }
    }
    val touches = remember { MutableInteractionSource() }
    Surface(
        {
            copy()
            done++
        },
        Modifier.size(48.dp).squish(touches, .85f),
        shape = Corners.button(48.dp),
        color = color,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (done > 0) Glyph.Check else Glyph.Copy, if (done > 0) "Copied" else says, Modifier.size(22.dp))
        }
    }
}

/** The one large button at the foot of a page. */
@Composable
internal fun BigButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    ink: Color = MaterialTheme.colorScheme.onPrimary,
    icon: ImageVector? = null,
    height: Dp = 60.dp,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.fillMaxWidth().squish(touches, .97f),
        enabled,
        Corners.button(height),
        if (enabled) color else color.copy(alpha = .38f),
        ink,
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = height).padding(horizontal = 20.dp),
            Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            icon?.let { Icon(it, null, Modifier.size(20.dp)) }
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = if (height >= 60.dp) 17.sp else 15.sp))
        }
    }
}

/** A question with choices. It rises from the bottom, where the thumb is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChirlSheet(
    title: String,
    close: () -> Unit,
    help: String? = null,
    /** One action beside the title, such as Save above a keyboard. */
    end: (@Composable () -> Unit)? = null,
    /** For a long list that scrolls by itself. The sheet is then tall and does not scroll. */
    list: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        close,
        sheetState = rememberModalBottomSheetState(true),
        shape = Corners.Sheet,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        dragHandle = null,
    ) {
        Column(
            (if (list) Modifier.fillMaxHeight(.85f).imePadding() else Modifier.verticalScroll(rememberScrollState()))
                .padding(start = 20.dp, end = 20.dp, bottom = if (list) 0.dp else 24.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            // Large enough to tap, for someone who cannot drag the sheet down.
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .size(72.dp, 28.dp)
                    .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = close)
                    .semantics { contentDescription = "Close" },
                Alignment.Center,
            ) {
                Box(Modifier.size(36.dp, 5.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    help?.let {
                        Text(
                            it,
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                end?.invoke()
            }
            content()
        }
    }
}

@Composable
internal fun CloseDot(close: () -> Unit, icon: ImageVector = Glyph.Close, says: String = "Close") {
    val touches = remember { MutableInteractionSource() }
    Surface(
        close,
        Modifier.size(48.dp).squish(touches, .8f),
        shape = Corners.button(48.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, says) }
    }
}

/** One tap that acts at once, in a sheet of quick choices. */
@Composable
internal fun QuickRow(title: String, icon: ImageVector, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(tap, Modifier.fillMaxWidth(), shape = Corners.Tile, color = colors.surfaceContainer) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(icon, null, Modifier.size(20.dp), colors.onSurfaceVariant)
        }
    }
}

/** One answer in a sheet. The chosen one fills and has a tick. */
@Composable
internal fun AnswerRow(title: String, detail: String = "", chosen: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = chosen,
        onClick = choose,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = Corners.Row,
        color = if (chosen) colors.primary else colors.surfaceContainer,
        contentColor = if (chosen) colors.onPrimary else colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = if (detail.isEmpty()) 58.dp else 66.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
                if (detail.isNotEmpty())
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (chosen) colors.onPrimary else colors.onSurfaceVariant)
            }
            if (chosen) Icon(Glyph.Check, null, Modifier.size(22.dp))
        }
    }
}

/** A short yes or no. Only for what needs a second thought. */
@Composable
internal fun ChirlDialog(
    title: String,
    yes: String,
    no: String = "Cancel",
    danger: Boolean = false,
    cancel: () -> Unit,
    text: @Composable (() -> Unit)? = null,
    act: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = cancel,
        shape = Corners.Dialog,
        containerColor = colors.background,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = text,
        confirmButton = {
            Button(
                act,
                Modifier.heightIn(min = 48.dp),
                shape = Corners.button(48.dp),
                colors = if (danger) ButtonDefaults.buttonColors(colors.error, colors.onError) else ButtonDefaults.buttonColors(),
            ) {
                Text(yes)
            }
        },
        dismissButton = { TextButton(cancel, Modifier.heightIn(min = 48.dp)) { Text(no) } },
    )
}

/** The bird says what just happened, with a way back. */
@Composable
internal fun NoticeBar(text: String, action: String?, act: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        shape = Corners.button(60.dp),
        color = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Bird(Modifier.size(28.dp), Pose.Done, colors.inversePrimary)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (action != null)
                TextButton(act, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = colors.inversePrimary)) {
                    Text(action, style = MaterialTheme.typography.labelLarge)
                }
        }
    }
}

/** What the open page puts in its header: another title, a line under it, a face, or one action at the end. */
internal class Head {
    var title by mutableStateOf<String?>(null)
    var detail by mutableStateOf<String?>(null)
    var lead by mutableStateOf<(@Composable () -> Unit)?>(null)
    var end by mutableStateOf<(@Composable () -> Unit)?>(null)
}

internal val LocalHead = staticCompositionLocalOf { Head() }

/** Fills the header of the page around it for as long as the page shows. */
@Composable
internal fun PageHead(title: String? = null, detail: String? = null, lead: (@Composable () -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    val head = LocalHead.current
    val current by rememberUpdatedState(end)
    val face by rememberUpdatedState(lead)
    DisposableEffect(head, title, detail, lead == null, end == null) {
        head.title = title
        head.detail = detail
        head.lead = if (lead == null) null else ({ face?.invoke() })
        head.end = if (end == null) null else ({ current?.invoke() })
        onDispose {}
    }
}

/** Struck out and said to be used, so the line is not the only sign. */
internal val Struck = TextDecoration.LineThrough

/** Only for the eye: the row around it already says this. */
internal fun Modifier.silent() = clearAndSetSemantics {}

/** The scrolling body of a page that is not a long list. */
@Composable
internal fun PageBody(gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
        Arrangement.spacedBy(gap),
        content = content,
    )
}
