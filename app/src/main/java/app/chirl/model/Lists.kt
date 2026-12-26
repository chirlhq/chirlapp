package app.chirl.model

import app.chirl.AppState
import app.chirl.Content
import app.chirl.Interaction
import app.chirl.News
import app.chirl.Nudge
import app.chirl.contacts
import app.chirl.favorite
import app.chirl.glance
import app.chirl.needs
import app.chirl.news
import app.chirl.phone.CallBook
import app.chirl.phone.callBook
import app.chirl.smart.closest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What Activity shows, ready to draw. */
internal class ActivityList(
    /** What needs the person. Empty when they turned that off. */
    val needs: List<Nudge>,
    val news: News,
    /** The last thing between you and each person, without what [needs] shows at the top already. */
    val people: List<Interaction>,
    /** Unread texts by address. */
    val unread: Map<String, Int>,
)

/** What Calls shows, ready to draw. The keypad always stands over [all]. */
internal class CallList(
    val all: CallBook,
    val chosen: CallBook,
    /** The people you call most. */
    val closest: List<String>,
    /** False while only the newest calls are read. */
    val whole: Boolean,
)

/** How many things that need you stand on Activity. The rest is one tap away. */
internal const val MOST = 4

internal fun activityList(state: AppState, now: Long): ActivityList {
    val needs = if (state.prefs?.suggestions == true) needs(state, now) else emptyList()
    val asked = needs.take(MOST).mapNotNullTo(HashSet()) { (it as? Nudge.CallBack)?.call?.id ?: (it as? Nudge.Reply)?.message?.id }
    return ActivityList(
        needs,
        news(state, now),
        state.feed.flatMap { it.second }.filterNot { it.id in asked },
        state.conversations.associate { it.address to it.unread },
    )
}

internal fun callList(state: AppState, filter: String, now: Long): CallList {
    val calls = (state.calls as? Content.Ready)?.value.orEmpty()
    val all = callBook(calls, state.silenced, "", now)
    val starred = state.contacts.filter { it.favorite(state.prefs) }.mapTo(HashSet()) { it.id }
    return CallList(all, if (filter.isEmpty()) all else callBook(calls, state.silenced, filter, now), closest(calls, now, starred), whole = state.early == null && state.calls is Content.Ready)
}

/**
 * Works out the long lists away from the screen, and only when something they are made of changed. While a
 * page is not shown nothing runs, and coming back finds the last lists at once.
 */
internal class Lists(scope: CoroutineScope, state: Flow<AppState>, filter: Flow<String>, work: CoroutineDispatcher = Dispatchers.Default) {
    /** The time, again each half minute, so that a page left open stays true. */
    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    val activity: StateFlow<ActivityList?> =
        combine(
                state.map { it.glance() }.distinctUntilChanged { a, b ->
                    a.events === b.events && a.feed === b.feed && a.silenced === b.silenced && a.reminders === b.reminders && a.prefs === b.prefs &&
                        a.payments === b.payments && a.dues === b.dues && a.conversations === b.conversations && a.planned === b.planned && a.lanes === b.lanes
                },
                clock,
            ) { now, time -> now to time }
            .conflate()
            .map { (now, time) -> activityList(now, time) }
            .flowOn(work)
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    val calls: StateFlow<CallList?> =
        combine(
                state.map { it.glance() }.distinctUntilChanged { a, b ->
                    a.early === b.early && a.calls === b.calls && a.silenced === b.silenced && a.people === b.people && a.prefs?.favourites === b.prefs?.favourites
                },
                filter,
            ) { now, chosen -> now to chosen }
            .conflate()
            .map { (now, chosen) -> callList(now, chosen, System.currentTimeMillis()) }
            .flowOn(work)
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)
}
