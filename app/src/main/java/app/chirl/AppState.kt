package app.chirl

import app.chirl.reminders.Reminder
import app.chirl.sms.Conversation
import app.chirl.sms.TrashEntry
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
    /** Calls that did not ring, read together with [calls]. */
    val silenced: List<app.chirl.phone.SilencedCall> = emptyList(),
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
    val payments: List<app.chirl.smart.Payment> = emptyList(),
    /** The lane each conversation reads as, before the person's own choice. Built by [withActivity]. */
    val lanes: Map<String, app.chirl.smart.Lane> = emptyMap(),
    /** Parcels, trips and card bills read from texts. Built by [withActivity]. */
    val parcels: List<app.chirl.smart.Parcel> = emptyList(),
    val journeys: List<app.chirl.smart.Journey> = emptyList(),
    val dues: List<app.chirl.smart.Payment> = emptyList(),
    /** Coupons that still work, read from sales texts. Built by [withActivity]. */
    val offers: List<app.chirl.smart.Offer> = emptyList(),
    /** Texts with a login or payment code, newest first. Built by [withActivity]. */
    val codes: List<Interaction> = emptyList(),
    /** What each sender ID calls itself in its texts. Built by [withActivity]. */
    val names: Map<String, String> = emptyMap(),
    /** When the code of a text was copied, by [app.chirl.chat.starKey]. */
    val copied: Map<String, Long> = emptyMap(),
    val planned: Content<List<app.chirl.sms.Planned>> = Content.Loading,
    val recordings: Content<List<app.chirl.recording.Recording>> = Content.Loading,
    val trash: Content<List<TrashEntry>> = Content.Loading,
    /** Steps done and in total while messages move to Trash. */
    val moving: Pair<Int, Int>? = null,
    val restoring: Boolean = false,
    /** Numbers blocked in Android. Null when Connect may not manage them. */
    val blocked: List<String>? = null,
    val saving: Boolean = false,
    val error: String? = null,
    /**
     * The newest calls and texts, while the whole history is still being read. Only the lists that start with
     * the newest use it, through [glance]. Everything else waits for the whole, so nothing seems to be missing.
     */
    val early: AppState? = null,
)

/** This state, with the newest calls and texts in place of a history that is still being read. */
fun AppState.glance(): AppState =
    early?.let { copy(people = it.people, calls = it.calls, silenced = it.silenced, messages = it.messages).withLists(it) } ?: this

suspend fun <T> safeLoad(feed: Feed<T>): Content<List<T>> =
    try {
        feed.load()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        Content.Retry
    }
