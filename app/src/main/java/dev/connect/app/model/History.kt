package dev.connect.app.model

import dev.connect.app.Access
import dev.connect.app.AppState
import dev.connect.app.Content
import dev.connect.app.Feed
import dev.connect.app.Grant
import dev.connect.app.Interaction
import dev.connect.app.Person
import dev.connect.app.bindPeople
import dev.connect.app.contacts
import dev.connect.app.safeLoad
import dev.connect.app.withActivity
import kotlinx.coroutines.CoroutineScope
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
    scope: CoroutineScope,
    private val state: MutableStateFlow<AppState>,
    private val people: Feed<Person>,
    private val calls: Feed<Interaction>,
    private val messages: Feed<Interaction>,
    private val bind:
        (Content<List<Interaction>>, List<Person>) -> Content<List<Interaction>> = ::bindPeople,
) {
    private val reloader = Reloader(scope, wait = 60, load = ::load)

    fun changed(vararg parts: Part) = reloader.changed(parts.toSet())

    fun reloadAll() = reloader.changed(Part.entries.toSet(), soon = true)

    suspend fun reload(vararg parts: Part) = reloader.now(parts.toSet())

    private suspend fun load(parts: Set<Part>) {
        val before = state.value
        val next =
            withContext(Dispatchers.Default) {
                coroutineScope {
                    fun <T> read(part: Part, feed: Feed<T>, old: Content<List<T>>) = async {
                        if (part in parts) safeLoad(feed) else old
                    }
                    val people = read(Part.People, people, before.people)
                    val calls = read(Part.Calls, calls, before.calls)
                    val messages = read(Part.Messages, messages, before.messages)
                    val known = AppState(people = people.await())
                    known
                        .copy(
                            // A new contact also names history that has not changed.
                            calls = bind(calls.await(), known.contacts),
                            messages = bind(messages.await(), known.contacts),
                        )
                        .withActivity()
                }
            }
        state.update { now ->
            // Access may have been taken away while this was loading.
            fun allowed(access: Access, read: Content<List<Interaction>>) =
                if (now.grants[access] == Grant.Ready) read else Content.Denied(access)
            val calls = allowed(Access.Phone, next.calls)
            val messages = allowed(Access.Sms, next.messages)
            val all =
                if (calls == next.calls && messages == next.messages) next
                else next.copy(calls = calls, messages = messages).withActivity()
            now.copy(
                people = all.people,
                calls = all.calls,
                messages = all.messages,
                events = all.events,
                feed = all.feed,
                conversations = all.conversations,
                payments = all.payments,
            )
        }
    }
}
