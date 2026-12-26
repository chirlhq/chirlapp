package app.chirl

import app.chirl.look.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

private val RAIL = 88.dp
/** The rail and the list. The open page takes the rest. */
private val LIST = RAIL + 392.dp

/** With a hinge between two screens, or half folded, the list ends where the first half does. */
@Composable
internal fun listWidth(): Dp {
    val fold = rememberFold()?.takeIf { it.upright && it.apart } ?: return LIST
    val half = if (LocalLayoutDirection.current == LayoutDirection.Rtl) LocalConfiguration.current.screenWidthDp - fold.to else fold.from
    return if (half >= LIST.value - 40) half.dp else LIST
}

/** A phone on its side. There the tabs stand at the side too, or they would take half of the height. */
@Composable
internal fun lying(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp > it.screenHeightDp }

/** The page that is open beside the list, so its row can stay lit. */
internal val LocalBeside = compositionLocalOf<Screen?> { null }

/** The colour of the row that opened the page beside it. */
@Composable
internal fun lit(on: Boolean): Color = if (on) MaterialTheme.colorScheme.primaryContainer else Color.Unspecified

/** The list lies on a quieter ground, so the open page stands out without a line between them. */
@Composable
internal fun ListGround(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ground = colors.surfaceContainerLow
    MaterialTheme(remember(colors) { colors.copy(background = ground, surface = ground) }, content = content)
}

/** The open page: a sheet of its own beside the list. */
@Composable
internal fun Modifier.pane(): Modifier =
    navigationBarsPadding()
        .padding(start = 8.dp, top = 8.dp, end = 16.dp, bottom = 8.dp)
        .clip(Corners.Pane)
        .background(MaterialTheme.colorScheme.background)

/** The tabs at the side of a wide or a low screen, with the button on top. */
@Composable
internal fun Rail(page: Page, badges: Map<Page, Int>, pop: () -> Float, go: (Screen) -> Unit, select: (Page) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val low = lying()
    Capped {
        Column(
            Modifier.width(RAIL).fillMaxHeight().background(colors.background).navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(vertical = if (low) 4.dp else 8.dp),
            Arrangement.spacedBy(if (low) 4.dp else 24.dp),
            Alignment.CenterHorizontally,
        ) {
            MakeButton(page, if (low) 56.dp else 64.dp, go)
            Column(Modifier.selectableGroup(), Arrangement.spacedBy(if (low) 0.dp else 10.dp)) {
                tabs.forEachIndexed { i, tab ->
                    val on = tab == page
                    val count = badges[tab] ?: 0
                    Column(
                        Modifier.width(80.dp).heightIn(min = 64.dp)
                            .clip(Corners.Tile)
                            .selectable(on, role = Role.Tab) { select(tab) }
                            .semantics { if (count > 0) stateDescription = "$count new" },
                        Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(60.dp, 40.dp).background(if (on) colors.primary else Color.Transparent, Corners.Row), Alignment.Center) {
                            BadgedBox({ if (count > 0 && !on) Badge(containerColor = colors.primary, contentColor = colors.onPrimary) { Text(if (count > 99) "99+" else "$count") } }) {
                                Icon(
                                    tabIcons[i],
                                    null,
                                    Modifier.graphicsLayer {
                                        val size = if (on) pop() else 1f
                                        scaleX = size
                                        scaleY = size
                                    },
                                    if (on) colors.onPrimary else colors.onSurfaceVariant,
                                )
                            }
                        }
                        // Large text must not cut "Messages" in a narrow rail.
                        val style = MaterialTheme.typography.labelMedium
                        Text(tabName(tab), Modifier.padding(horizontal = 6.dp), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(style.fontSize * .7f, style.fontSize), style = style)
                    }
                }
            }
        }
    }
}

/** An unfolded phone or a tablet. A phone on its side is wide too, but has no height to share. */
@Composable
internal fun twoPanes(): Boolean = LocalConfiguration.current.let { it.screenWidthDp >= 840 && it.screenHeightDp >= 480 }

/** True while a page stands beside the list instead of over it. */
internal val LocalPanes = staticCompositionLocalOf { false }

/** Whether a page took the bars away, to select messages or to dial. */
internal class Bars {
    var covered by mutableStateOf(false)
    var dialling by mutableStateOf(false)
}

/** What stands beside the list before anything is chosen. */
@Composable
internal fun NobodyYet() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Bird(Modifier.size(96.dp), Pose.Idle)
        Text("Choose someone to see your history", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Where each person's face was last seen, so it can travel from there to their page. */
internal class FaceTrail {
    private val seen = HashMap<String, LayoutCoordinates>()

    fun mark(id: String, at: LayoutCoordinates) {
        seen[id] = at
    }

    /** Null when the face is not in sight, because nothing should fly in from nowhere. */
    fun from(id: String): Rect? = seen[id]?.takeIf { it.isAttached }?.boundsInWindow()?.takeIf { it.width > 0f && it.height > 0f }
}

internal val LocalFaceTrail = staticCompositionLocalOf<FaceTrail?> { null }

/** Lets the face of [id] travel here from the row that was tapped. */
internal fun Modifier.arriving(id: String): Modifier = composed {
    val trail = LocalFaceTrail.current
    val still = LocalReducedMotion.current
    // Only the first time. Coming back from a page above must not replay it.
    var arrived by rememberSaveable { mutableStateOf(false) }
    val from = remember { if (arrived || still || Rebuilt.now) null else trail?.from(id) }
    val way = remember { Animatable(if (from == null) 1f else 0f) }
    var here by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(Unit) {
        arrived = true
        way.animateTo(1f, Springs.person())
    }
    if (from == null) return@composed this
    onPlaced { if (here == null) here = it.boundsInWindow() }
        .graphicsLayer {
            val end = here?.takeIf { it.width > 0f } ?: return@graphicsLayer
            translationX = (from.center.x - end.center.x) * (1 - way.value)
            translationY = (from.center.y - end.center.y) * (1 - way.value)
            scaleX = lerp(from.width / end.width, 1f, way.value)
            scaleY = scaleX
        }
}
