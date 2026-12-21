package app.chirl.model

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * One short message at the bottom of the app. The rule for the whole app: an action that can be
 * reversed happens at once and offers [action], and a failure says what went wrong.
 */
data class Notice(
    val text: String,
    val action: String? = null,
    val act: (() -> Unit)? = null,
    /** A failure stays a little longer than a confirmation. */
    val long: Boolean = act != null,
)

/** The app shows these, so a notice and its Undo outlive the screen that started them. */
class Notices {
    private val flow =
        MutableSharedFlow<Notice>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val all: SharedFlow<Notice> = flow.asSharedFlow()

    fun tell(text: String) {
        flow.tryEmit(Notice(text))
    }

    fun offer(text: String, action: String, act: () -> Unit) {
        flow.tryEmit(Notice(text, action, act))
    }

    fun fail(text: String) {
        flow.tryEmit(Notice(text, long = true))
    }
}
