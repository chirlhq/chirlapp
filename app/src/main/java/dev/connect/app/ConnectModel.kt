package dev.connect.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.connect.app.model.AppGraph
import dev.connect.app.model.History
import dev.connect.app.model.Part
import dev.connect.app.model.Profile
import dev.connect.app.model.ProviderChanges
import dev.connect.app.model.Reloader
import dev.connect.app.model.TrashBin
import dev.connect.app.reminders.RemindersRepository
import dev.connect.app.sms.CodeCleanup
import dev.connect.app.sms.MmsGateway
import dev.connect.app.sms.SmsGateway
import dev.connect.app.sms.Trash
import dev.connect.app.sms.hideMessages
import dev.connect.app.sms.photo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Connects the screens to the parts in the model package. The rules live in those parts. */
class ConnectModel(app: Application) : AndroidViewModel(app) {
    private val state = MutableStateFlow(AppState())
    val ui = state.asStateFlow()

    private val repos = deviceRepositories(app)
    private val graph = AppGraph.of(app)
    private val trash = Trash(app)
    private val history =
        History(viewModelScope, state, repos.contacts, repos.calls, repos.messages)
    private val profile =
        Profile(state, repos.settings, repos.notes, repos.contacts, { history.reload(Part.People) })
    private val bin =
        TrashBin(
            viewModelScope,
            state,
            trash,
            moved = { events ->
                // A new photo may reuse the number of a deleted one.
                if (events.any { it.photo }) dev.connect.app.chat.thumbnails.evictAll()
                events.filter { it.unread }.map { it.thread }.distinct().forEach {
                    hideMessages(app, it)
                }
            },
            messagesChanged = { history.changed(Part.Messages) },
        )
    private val upkeep = Reloader<Unit>(viewModelScope, wait = 0) { tidy() }
    private val changes = ProviderChanges(app.contentResolver, ::changed)
    private var people: Job? = null

    init {
        initRegion(app)
        viewModelScope.launch {
            // Notification actions and alarms also change reminders while Connect is open.
            repos.reminders.revision.collect { loadReminders() }
        }
        viewModelScope.launch {
            graph.drafts.all.collect { drafts -> state.update { it.copy(drafts = drafts) } }
        }
        viewModelScope.launch {
            graph.drafts.failed.collect { failed -> state.update { it.copy(draftError = failed) } }
        }
        viewModelScope.launch {
            graph.outbox.sending.collect { busy -> state.update { it.copy(sending = busy) } }
        }
    }

    override fun onCleared() = changes.stop()

    // Keeping up to date

    private fun changed(part: Part) {
        when (part) {
            Part.People ->
                // A contacts sync changes many rows over several seconds.
                if (people?.isActive != true)
                    people =
                        viewModelScope.launch {
                            delay(500)
                            history.changed(Part.People)
                        }
            Part.Calls -> history.changed(Part.Calls)
            Part.Messages -> {
                history.changed(Part.Messages)
                // An alert can delete a text while Connect is open.
                bin.changed()
            }
        }
    }

    fun refresh() {
        val grants = getApplication<Application>().grants()
        changes.watch(grants)
        state.update { old ->
            val next =
                old.copy(
                    grants = grants,
                    people =
                        if (old.grants[Access.Contacts] != grants[Access.Contacts]) Content.Loading
                        else old.people,
                    calls =
                        if (grants[Access.Phone] != Grant.Ready) Content.Denied(Access.Phone)
                        else old.calls,
                    messages =
                        if (grants[Access.Sms] != Grant.Ready) Content.Denied(Access.Sms)
                        else old.messages,
                )
            // Revoked history must leave the screen at once, so this rare case runs here.
            if (next.calls == old.calls && next.messages == old.messages) next
            else next.withActivity()
        }
        viewModelScope.launch {
            if (!profile.open()) return@launch
            history.reloadAll()
            upkeep.changed(setOf(Unit))
            bin.changed()
            profile.loadNotes()
            loadBlocked()
        }
    }

    /** Settles work that was interrupted. Anything it changes is reported by [changes]. */
    private suspend fun tidy() {
        val app = getApplication<Application>()
        attempt { SmsGateway(app).reconcile(restarted = false) }
        attempt { MmsGateway(app).reconcile(restarted = false) }
        attempt { trash.reconcile() }
        attempt { CodeCleanup(app).run() }
        attempt { repos.reminders.reconcile() }
        loadReminders()
        bin.changed()
    }

    private suspend fun loadReminders() {
        val reminders = safeLoad(repos.reminders)
        state.update { it.copy(reminders = reminders) }
    }

    private suspend fun attempt(work: suspend () -> Unit): Boolean =
        try {
            work()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    // Messages

    /** The newest draft, which may be ahead of the one on screen. */
    fun draft(number: String) = graph.drafts.text(number)

    fun editDraft(number: String, body: String) = graph.drafts.edit(number, body)

    fun suggestDraft(number: String, body: String) = graph.drafts.suggest(number, body)

    /** [done] receives false when nothing was saved, so the composer keeps its text. */
    fun sendMessage(
        number: String,
        body: String,
        photos: List<File>,
        line: Int,
        done: (Boolean) -> Unit,
    ) {
        viewModelScope.launch { graph.outbox.send(number, body, photos, line)?.let(done) }
    }

    fun retryMessage(event: Interaction, line: Int, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var retried = false
            attempt { retried = graph.messages.retry(event, line) }
            done(retried)
        }
    }

    /** [failed] runs when the download could not start. */
    fun downloadPhoto(event: Interaction, failed: () -> Unit) {
        viewModelScope.launch { if (!attempt { graph.messages.download(event) }) failed() }
    }

    fun markRead(events: List<Interaction>) {
        viewModelScope.launch { attempt { graph.messages.markRead(events) } }
    }

    /** [done] receives the text to show, and the entries that Undo can restore. */
    fun moveToTrash(events: List<Interaction>, done: (String, List<String>) -> Unit) {
        viewModelScope.launch { bin.move(events)?.let { (text, undo) -> done(text, undo) } }
    }

    fun restoreTrash(ids: List<String>, done: (String) -> Unit) {
        viewModelScope.launch { bin.restore(ids)?.let(done) }
    }

    fun deleteForever(ids: List<String>, done: (String) -> Unit) {
        viewModelScope.launch { done(bin.deleteForever(ids)) }
    }

    // Calls

    private val blocking = dev.connect.app.phone.BlockList(app)

    private suspend fun loadBlocked() {
        val blocked = blocking.load()
        state.update { it.copy(blocked = blocked) }
    }

    fun block(number: String, on: Boolean) {
        viewModelScope.launch {
            if (!attempt { if (on) blocking.block(number) else blocking.unblock(number) })
                state.update {
                    it.copy(error = "Couldn’t change the block list. Check phone access in Setup.")
                }
            loadBlocked()
        }
    }

    /** Null [ids] clears the whole call history. [done] receives false when nothing changed. */
    fun deleteCalls(ids: List<String>?, done: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val rows = ids?.mapNotNull { it.removePrefix("call-").toLongOrNull() }
            val worked = dev.connect.app.phone.deleteCalls(getApplication(), rows)
            if (worked) history.changed(Part.Calls)
            done(worked)
        }
    }

    fun seenCalls() {
        viewModelScope.launch {
            attempt { dev.connect.app.phone.MissedCalls(getApplication()).seen() }
        }
    }

    // Reminders, notes, contacts and settings

    fun changeReminders(
        change: suspend RemindersRepository.() -> Unit,
        done: (saved: Boolean) -> Unit,
    ) {
        viewModelScope.launch { done(attempt { repos.reminders.change() }) }
    }

    fun saveNote(note: Note, delete: Boolean, done: () -> Unit) {
        viewModelScope.launch { if (profile.saveNote(note, delete)) done() }
    }

    fun add(person: Person, done: () -> Unit) {
        viewModelScope.launch { if (profile.add(person)) done() }
    }

    fun change(transform: (Preferences) -> Preferences) {
        viewModelScope.launch { profile.change(transform) }
    }

    fun clearError() = state.update { it.copy(error = null) }
}
