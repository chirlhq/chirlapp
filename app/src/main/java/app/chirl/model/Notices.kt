package app.chirl.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One short message at the bottom of the app. The rule for the whole app: an action that can be
 * reversed happens at once and offers [action], and a failure says what went wrong.
 */
class Notice(
    val text: String,
    val action: String? = null,
    val act: (() -> Unit)? = null,
    /** A failure stays a little longer than a confirmation. */
    val long: Boolean = act != null,
)

/**
 * The app shows these, so a notice and its Undo outlive the screen that started them. The newest
 * one stays here until it was seen, so turning the phone doesn't take the Undo away.
 */
class Notices {
    private val flow = MutableStateFlow<Notice?>(null)

    val current: StateFlow<Notice?> = flow.asStateFlow()

    fun tell(text: String) = show(Notice(text))

    fun offer(text: String, action: String, act: () -> Unit) = show(Notice(text, action, act))

    fun fail(text: String) = show(Notice(text, long = true))

    private fun show(notice: Notice) {
        flow.value = notice
    }

    /** [notice] was on the screen for its time, or was answered. A newer one stays. */
    fun seen(notice: Notice) {
        flow.compareAndSet(notice, null)
    }
}
