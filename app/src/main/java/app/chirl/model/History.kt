package app.chirl.model

import app.chirl.Access
import app.chirl.AppState
import app.chirl.Content
import app.chirl.Feed
import app.chirl.Grant
import app.chirl.Interaction
import app.chirl.NewestFeed
import app.chirl.Person
import app.chirl.RowFeed
import app.chirl.bindPeople
import app.chirl.contacts
import app.chirl.phone.SilencedCall
import app.chirl.content
import app.chirl.safeLoad
import app.chirl.withActivity
import app.chirl.withLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal enum class Part {
    People,
    Calls,
    Messages,
}

/** Keeps people, calls and messages in [state] up to date, reading only what changed. */
internal class History(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppState>,
    private val people: Feed<Person>,
    private val calls: Feed<Interaction>,
    private val messages: Feed<Interaction>,
    private val silenced: suspend () -> List<SilencedCall> = { emptyList() },
    private val bind:
        (Content<List<Interaction>>, List<Person>) -> Content<List<Interaction>> = ::bindPeople,
) {
    private val reloader = Reloader(scope, wait = 60, load = ::load)

    fun changed(vararg parts: Part) = reloader.changed(parts.mapTo(HashSet(), Change::Whole))

    @Volatile private var lastRow = Long.MIN_VALUE / 2
    private var hinted: Job? = null

    fun changed(change: Change) {
        when (change) {
            is Change.Row -> {
                lastRow = System.nanoTime()
                reloader.changed(setOf(change))
            }
            // Android says "something changed" around each text it names. Only when no text is
            // named close by, as when a whole chat is deleted, is everything read.
            Change.Hint ->
                if (hinted?.isActive != true)
                    hinted =
                        scope.launch {
                            val at = System.nanoTime()
                            delay(HINT_WAIT)
                            if (lastRow < at - HINT_WAIT * 1_000_000) changed(Part.Messages)
                        }
            is Change.Whole -> reloader.changed(setOf(change))
        }
    }

    fun reloadAll() = reloader.changed(Part.entries.mapTo(HashSet(), Change::Whole), soon = true)

    suspend fun reload(vararg parts: Part) = reloader.now(parts.mapTo(HashSet(), Change::Whole))

    /**
     * Reads only [ids] and puts them in place. Then the phone's count of texts must match, or a
     * change went unreported (a whole chat deleted, say), and everything is read.
     */
    private suspend fun rows(ids: Set<Long>, shown: Content<List<Interaction>>): Content<List<Interaction>> {
        val feed = messages as? RowFeed<Interaction> ?: return safeLoad(messages)
        val list =
            when (shown) {
                is Content.Ready -> shown.value
                Content.Empty -> emptyList()
                else -> return safeLoad(messages)
            }
        val fresh = runCatching { feed.rows(ids) }.getOrNull() ?: return safeLoad(messages)
        val merged = mergeRows(list, ids, fresh)
        val count = runCatching { feed.count() }.getOrNull()
        return if (count == merged.count { it.id.startsWith("sms-") }) merged.content() else safeLoad(messages)
    }

    /** Null when the list could not be read. The calls themselves are in the history either way. */
    private suspend fun quiet(): List<SilencedCall>? =
        try {
            silenced()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    /**
     * The newest calls and texts, before the whole history is read. A long one takes seconds, and the first
     * screen needs only this much. Null when nothing is waited for, or when a feed cannot do it.
     */
    private suspend fun early(before: AppState, parts: Set<Part>, people: suspend () -> Content<List<Person>>): AppState? = coroutineScope {
        val waiting = Part.Calls in parts && before.calls == Content.Loading || Part.Messages in parts && before.messages == Content.Loading
        if (!waiting || calls !is NewestFeed || messages !is NewestFeed) return@coroutineScope null
        fun read(feed: NewestFeed<Interaction>, old: Content<List<Interaction>>) = async {
            if (old != Content.Loading) old else runCatching { feed.newest(FIRST) }.getOrDefault(Content.Loading)
        }
        val calls = read(calls, before.calls)
        val messages = read(messages, before.messages)
        val known = AppState(people = people(), silenced = quiet() ?: before.silenced)
        known.copy(calls = bind(calls.await(), known.contacts), messages = bind(messages.await(), known.contacts)).withActivity()
    }

    private suspend fun load(changes: Set<Change>) {
        val parts = changes.filterIsInstance<Change.Whole>().mapTo(HashSet()) { it.part }
        val ids = changes.filterIsInstance<Change.Row>().mapTo(HashSet()) { it.id }
        val before = state.value
        val next =
            withContext(Dispatchers.Default) {
                coroutineScope {
                    fun <T> read(part: Part, feed: Feed<T>, old: Content<List<T>>) = async {
                        if (part in parts) safeLoad(feed) else old
                    }
                    val people = read(Part.People, people, before.people)
                    // First on its own. Side by side with the whole read, both would be slow.
                    early(before, parts, people::await)?.let { found ->
                        // Access that changed since makes the next load start over.
                        state.update { if (it.grants == before.grants) it.copy(early = found) else it }
                    }
                    val calls = read(Part.Calls, calls, before.calls)
                    val messages =
                        if (Part.Messages !in parts && ids.isNotEmpty()) async { rows(ids, before.messages) }
                        else read(Part.Messages, messages, before.messages)
                    // Read with the calls, so a silenced one never shows up as missed first.
                    val quiet = if (Part.Calls in parts) quiet() ?: before.silenced else before.silenced
                    val known = AppState(people = people.await(), silenced = quiet)
                    // A new contact also names history that has not changed. Without one, it is left as it was,
                    // so a call does not make every text be looked through again.
                    val renamed = Part.People in parts || before.people !is Content.Ready
                    known
                        .copy(
                            calls = if (renamed || Part.Calls in parts) bind(calls.await(), known.contacts) else before.calls,
                            messages = if (renamed || Part.Messages in parts || ids.isNotEmpty()) bind(messages.await(), known.contacts) else before.messages,
                        )
                        .withActivity(before)
                }
            }
        // Access may have been taken away while this was loading. Then the lists are built again
        // without that part, off the main thread, before anything is shown.
        fun allowed(now: AppState, access: Access, read: Content<List<Interaction>>) =
            if (now.grants[access] == Grant.Ready) read else Content.Denied(access)
        var all = next
        while (true) {
            val now = state.value
            val calls = allowed(now, Access.Phone, all.calls)
            val messages = allowed(now, Access.Sms, all.messages)
            if (calls != all.calls || messages != all.messages)
                all = withContext(Dispatchers.Default) { all.copy(calls = calls, messages = messages).withActivity() }
            // Contacts set back to loading since this began, after access changed, wait for the next load.
            else if (state.compareAndSet(now, now.copy(people = if (now.people !== before.people) now.people else all.people, calls = calls, silenced = all.silenced, messages = messages, early = null).withLists(all)))
                return
        }
    }

    private companion object {
        const val HINT_WAIT = 400L
        /** Enough calls, and enough texts, to fill the first screens of Activity and Calls. */
        const val FIRST = 200
    }
}
