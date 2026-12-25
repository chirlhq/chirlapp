package app.chirl

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Edits that are not saved yet. A link or a notification that would leave the screen asks first,
 * just as Back does, so tapping a notification never throws away what someone was writing.
 */
@Stable
class LeaveGuard {
    private var asker: Pair<Any, () -> Unit>? by mutableStateOf(null)

    /** Where a link wanted to go while the screen asked. */
    var waiting: Screen? by mutableStateOf(null)
        private set

    internal fun hold(token: Any, ask: () -> Unit) {
        asker = token to ask
    }

    internal fun release(token: Any) {
        if (asker?.first === token) asker = null
    }

    /** True when a screen with edits asked first. [target] opens once it lets go. */
    fun ask(target: Screen): Boolean {
        val ask = asker?.second ?: return false
        waiting = target
        ask()
        return true
    }

    /** The person chose to keep editing, so the link is dropped. */
    fun stay() {
        waiting = null
    }

    /** The link to open now that the screen let go, by Discard or Save. Only reads. */
    val ready: Screen?
        get() = waiting.takeIf { asker == null }

    /** Takes [ready], so it opens once. */
    fun take(): Screen? = ready?.also { waiting = null }
}

val LocalLeaveGuard = staticCompositionLocalOf { LeaveGuard() }

/**
 * Says this screen has edits that are not saved. Back and links from outside both call [ask],
 * which shows the screen's own Discard question. Its Keep editing calls [LeaveGuard.stay].
 */
@Composable
fun UnsavedEdits(dirty: Boolean, ask: () -> Unit) {
    BackHandler(dirty, ask)
    val guard = LocalLeaveGuard.current
    val current by rememberUpdatedState(ask)
    DisposableEffect(dirty, guard) {
        if (!dirty) return@DisposableEffect onDispose {}
        val token = Any()
        guard.hold(token) { current() }
        onDispose { guard.release(token) }
    }
}
