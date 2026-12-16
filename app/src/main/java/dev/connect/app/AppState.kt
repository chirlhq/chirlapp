package dev.connect.app

import dev.connect.app.reminders.Reminder
import dev.connect.app.sms.Conversation
import dev.connect.app.sms.TrashEntry
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable data class Draft(val number: String, val body: String)

data class AppState(
    val drafts: List<Draft>? = null,
    val draftError: Boolean = false,
    /** Addresses with a message on its way to storage. */
    val sending: Set<String> = emptySet(),
    val prefs: Preferences? = null,
    val grants: Map<Access, Grant> = emptyMap(),
    val people: Content<List<Person>> = Content.Loading,
    val calls: Content<List<Interaction>> = Content.Loading,
    val messages: Content<List<Interaction>> = Content.Loading,
    val notes: Content<List<Note>> = Content.Loading,
    val reminders: Content<List<Reminder>> = Content.Loading,
    /** All calls and messages, newest first. Built by [withActivity]. */
    val events: List<Interaction> = emptyList(),
    /** The latest event per person, grouped by day. Built by [withActivity]. */
    val feed: List<Pair<LocalDate, List<Interaction>>> = emptyList(),
    /** Conversations with the newest first. Built by [withActivity]. */
    val conversations: List<Conversation> = emptyList(),
    /** What bank texts say about money, newest first. Built by [withActivity]. */
    val payments: List<dev.connect.app.smart.Payment> = emptyList(),
    val planned: Content<List<dev.connect.app.sms.Planned>> = Content.Loading,
    val recordings: Content<List<dev.connect.app.recording.Recording>> = Content.Loading,
    /** Null until loaded, or when it cannot be read. */
    val trash: List<TrashEntry>? = null,
    /** Steps done and in total while messages move to Trash. */
    val moving: Pair<Int, Int>? = null,
    val restoring: Boolean = false,
    /** Numbers blocked in Android. Null when Connect may not manage them. */
    val blocked: List<String>? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

suspend fun <T> safeLoad(feed: Feed<T>): Content<List<T>> =
    try {
        feed.load()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        Content.Retry
    }
