package app.chirl.model

import androidx.lifecycle.SavedStateHandle
import app.chirl.Page
import app.chirl.Screen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * Where the person was: the Messages lane, the Calls filter, how far each list was scrolled and a
 * link that has not been opened yet. Android keeps these when it closes Chirl in the background,
 * so coming back finds everything where it was left.
 */
class Places(private val handle: SavedStateHandle) {
    val lane: StateFlow<String> = handle.getStateFlow(LANE, "Personal")

    fun lane(name: String) {
        handle[FIRST] = true
        handle[LANE] = name
    }

    /** Messages shows only conversations with something unread. */
    /** The lane the person wants first, until they turn to another one. */
    fun firstLane(name: String) {
        if (!handle.contains(FIRST)) {
            handle[FIRST] = true
            handle[LANE] = name
        }
    }

    val unread: StateFlow<Boolean> = handle.getStateFlow(UNREAD, false)

    fun unread(only: Boolean) {
        handle[UNREAD] = only
    }

    /** Empty for all calls, "missed", or a SIM. */
    val callFilter: StateFlow<String> = handle.getStateFlow(CALLS, "")

    fun callFilter(key: String) {
        handle[CALLS] = key
    }

    /** The first row shown and how far into it, or null when the list was never scrolled. */
    fun scroll(list: String): IntArray? = handle["$SCROLL$list"]

    fun scroll(list: String, index: Int, offset: Int) {
        handle["$SCROLL$list"] = intArrayOf(index, offset)
    }

    private val page = handle.getStateFlow<String?>(LINK_PAGE, null)

    /** A page that a notification, a link or another app asked for. */
    fun link() =
        combine(page, handle.getStateFlow<String?>(LINK_ID, null), handle.getStateFlow<String?>(LINK_ITEM, null)) {
            page, id, item ->
            page?.let { name -> Page.entries.find { it.name == name } }?.let { Screen(it, id, item) }
        }

    fun open(screen: Screen) {
        // The newest request wins: it is what the person tapped last.
        handle[LINK_ID] = screen.id
        handle[LINK_ITEM] = screen.item
        handle[LINK_PAGE] = screen.page.name
    }

    fun opened() {
        handle[LINK_PAGE] = null
        handle[LINK_ID] = null
        handle[LINK_ITEM] = null
    }

    private companion object {
        const val LANE = "lane"
        const val FIRST = "lane.first"
        const val UNREAD = "unread"
        const val CALLS = "callFilter"
        const val SCROLL = "scroll."
        const val LINK_PAGE = "link.page"
        const val LINK_ID = "link.id"
        const val LINK_ITEM = "link.item"
    }
}
