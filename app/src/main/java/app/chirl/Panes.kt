package app.chirl

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** The rail and the list. The open page takes the rest. */
internal val LIST = 508.dp

/** An unfolded phone or a tablet. A phone on its side is wide too, but has no height to share. */
@Composable
internal fun twoPanes(): Boolean = LocalConfiguration.current.let { it.screenWidthDp >= 840 && it.screenHeightDp >= 480 }

/** True while a page stands beside the list instead of over it. */
internal val LocalPanes = staticCompositionLocalOf { false }

/** The first page beside the list. The list is still there, so this page needs no Back button. */
internal val LocalPaneRoot = compositionLocalOf { false }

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
