package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

internal val tabIcons = listOf(Glyph.Recent, Glyph.Phone, Glyph.Message, Glyph.People)

internal fun tabName(page: Page) = if (page == Page.Activity) "Activity" else page.title

private val TALL = 64.dp
private val EDGE = 6.dp

/** How much tab [i] is the chosen one while the pill is at [place]: 1 on it, 0 a whole tab away. */
internal fun nearness(place: Float, i: Int) = (1f - abs(place - i)).coerceIn(0f, 1f)

/** Left edge and width of tab [i]. The room the chosen tab needs passes from one to the next. */
internal fun tabSpan(place: Float, i: Int, count: Int, quiet: Float, total: Float): Pair<Float, Float> {
    val extra = (total - quiet * count).coerceAtLeast(0f)
    val before = (0 until i).sumOf { nearness(place, it).toDouble() }.toFloat()
    return quiet * i + extra * before to quiet + extra * nearness(place, i)
}

/**
 * One green pill travels between the tabs. [place] is where it is, counted in tabs: 1.5 is halfway
 * from Calls to Messages. It is read only while laying out and drawing, so nothing is rebuilt as it
 * moves. The bar and the pill share one curve, with the same gap all the way round.
 *
 * The grey icons lie under the pill and the white ones are cut to its shape, so an icon changes
 * colour exactly where the edge passes over it and no name shows outside the green.
 */
@Composable
internal fun TabBar(
    page: Page,
    badges: Map<Page, Int>,
    place: () -> Float,
    go: (Screen) -> Unit,
    select: (Page) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    // On a narrow phone the icon gives way, so the name of the chosen tab always fits.
    val narrow = LocalConfiguration.current.screenWidthDp < 380
    val quiet = if (narrow) 48.dp else 56.dp
    val pill = remember { Path() }
    val at = { place().coerceIn(0f, tabs.lastIndex.toFloat()) }
    Capped {
        Row(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(Modifier.weight(1f).height(TALL), shape = CircleShape, color = colors.surfaceContainerHigh) {
                Box(Modifier.padding(EDGE)) {
                    Slots(at, quiet, Modifier.selectableGroup()) {
                        tabs.forEachIndexed { i, tab ->
                            Quiet(i, tab, page == tab, badges[tab] ?: 0, narrow, { nearness(at(), i) }) {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                select(tab)
                            }
                        }
                    }
                    Slots(
                        at,
                        quiet,
                        Modifier.drawWithContent {
                            // Every tab before the pill is a quiet one, so the pill moves evenly.
                            val step = quiet.toPx().coerceAtMost(size.width / tabs.size)
                            val long = size.width - step * tabs.lastIndex
                            val left = at() * step
                            val start = if (layoutDirection == LayoutDirection.Ltr) left else size.width - left - long
                            pill.rewind()
                            pill.addRoundRect(RoundRect(Rect(Offset(start, 0f), Size(long, size.height)), CornerRadius(size.height / 2)))
                            clipPath(pill) {
                                drawRect(colors.primary)
                                this@drawWithContent.drawContent()
                            }
                        }.clearAndSetSemantics {},
                    ) {
                        tabs.forEachIndexed { i, tab -> Face(i, tab, colors.onPrimary, narrow, { nearness(at(), i) }) }
                    }
                }
            }
            MakeButton(page, TALL, go)
        }
    }
}

/** The four places in the bar. The chosen one is wide, and its extra room moves with the pill. */
@Composable
private fun Slots(place: () -> Float, quiet: Dp, modifier: Modifier, faces: @Composable () -> Unit) =
    Layout(faces, modifier) { parts, room ->
        val width = room.maxWidth
        val height = room.maxHeight
        val small = quiet.toPx().coerceAtMost(width / tabs.size.toFloat())
        val spot = place()
        val placed =
            parts.mapIndexed { i, part ->
                val (left, wide) = tabSpan(spot, i, tabs.size, small, width.toFloat())
                left to part.measure(Constraints.fixed(wide.roundToInt(), height))
            }
        layout(width, height) { placed.forEach { (left, face) -> face.placeRelative(left.roundToInt(), 0) } }
    }

/** A tab as it looks when it is not chosen. This is also the part that takes the tap. */
@Composable
private fun Quiet(i: Int, tab: Page, on: Boolean, count: Int, narrow: Boolean, near: () -> Float, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.clip(CircleShape)
            .selectable(on, role = Role.Tab, onClick = choose)
            .clearAndSetSemantics {
                text = AnnotatedString(tabName(tab))
                selected = on
                role = Role.Tab
                onClick { choose(); true }
                if (count > 0) stateDescription = "$count new"
            },
        contentAlignment = Alignment.Center,
    ) {
        Face(i, tab, colors.onSurfaceVariant, narrow, near, false, count)
    }
}

/**
 * An icon and its name. The grey and the white one stand in exactly the same place, so together
 * they read as one icon while the edge of the pill crosses it.
 */
@Composable
private fun Face(
    i: Int,
    tab: Page,
    ink: Color,
    narrow: Boolean,
    near: () -> Float,
    named: Boolean = true,
    count: Int = 0,
) {
    val colors = MaterialTheme.colorScheme
    Layout(
        {
            BadgedBox(
                {
                    if (count > 0)
                        Badge(containerColor = colors.primary, contentColor = colors.onPrimary) {
                            Text(if (count > 99) "99+" else count.toString())
                        }
                },
                Modifier.graphicsLayer { alpha = if (narrow && named) 1f - near() else 1f },
            ) {
                Icon(tabIcons[i], null, tint = ink)
            }
            Text(
                tabName(tab),
                // It comes in over the last part of the way, once there is room for it.
                Modifier.graphicsLayer { alpha = if (named) ((near() - .6f) / .4f).coerceIn(0f, 1f) else 0f },
                color = ink,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    ) { (icon, name), room ->
        val mark = icon.measure(Constraints())
        val word = name.measure(Constraints())
        val gap = 8.dp.roundToPx()
        layout(room.maxWidth, room.maxHeight) {
            // Alone the icon stands in the middle. With its name, the two of them do.
            val shift = if (narrow) 0f else (gap + word.width) / 2f * near()
            val left = (room.maxWidth - mark.width) / 2f - shift
            val start = if (narrow) (room.maxWidth - word.width) / 2f else left + mark.width + gap
            mark.placeRelative(left.roundToInt(), (room.maxHeight - mark.height) / 2)
            word.placeRelative(start.roundToInt(), (room.maxHeight - word.height) / 2)
        }
    }
}

/** What this tab makes, always in the same place: a call, a text or a contact. */
@Composable
internal fun MakeButton(page: Page, size: Dp, go: (Screen) -> Unit) {
    val (label, icon, to) =
        when (page) {
            Page.Messages -> Triple("New message", Glyph.Plus, Page.NewMessage)
            Page.Contacts -> Triple("Add contact", Glyph.Plus, Page.AddContact)
            else -> Triple("Keypad", Glyph.Dial, Page.Dial)
        }
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        { go(Screen(to)) },
        Modifier.size(size).squish(touches, .92f).semantics { text = AnnotatedString(label) },
        // A rounded square, so it reads as a button of its own and not as one more tab.
        shape = RoundedCornerShape(if (size < 64.dp) 20.dp else 22.dp),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(26.dp)) }
    }
}
