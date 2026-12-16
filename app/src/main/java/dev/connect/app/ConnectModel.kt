package dev.connect.app

import android.app.Application
import dev.connect.app.phone.MissedCalls
import dev.connect.app.model.Vault
import dev.connect.app.data.Merged
import dev.connect.app.data.ArchiveException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.connect.app.data.DeviceContacts
import dev.connect.app.model.AppGraph
import dev.connect.app.model.History
import dev.connect.app.model.LinkKeeper
import dev.connect.app.model.Part
import dev.connect.app.model.Profile
import dev.connect.app.model.ProviderChanges
import dev.connect.app.model.Reloader
import dev.connect.app.model.TrashBin
import dev.connect.app.reminders.RemindersRepository
import dev.connect.app.sms.CodeCleanup
import dev.connect.app.sms.MmsGateway
import dev.connect.app.sms.Planned
import dev.connect.app.sms.PlannedTexts
import dev.connect.app.sms.SmsGateway
import dev.connect.app.sms.Trash
import dev.connect.app.sms.hideMessages
import dev.connect.app.sms.photo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something to send that came from another app or another conversation. */
data class Shared(val text: String, val files: List<File>)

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
    private val planned = PlannedTexts(app)
    private val device = DeviceContacts(app)
    private val links = LinkKeeper(app, device)
    private val vault = Vault(app, repos, planned, links)
    private var people: Job? = null

    init {
        initRegion(app)
        viewModelScope.launch {
            // Notification actions and alarms also change reminders while Connect is open.
            repos.reminders.revision.collect { loadReminders() }
        }
        viewModelScope.launch {
            planned.revision.collect {
                val loaded = safeLoad(planned)
                state.update { it.copy(planned = loaded) }
            }
        }
        viewModelScope.launch { graph.recordings.revision.collect { loadRecordings() } }
        viewModelScope.launch {
            graph.drafts.all.collect { drafts -> state.update { it.copy(drafts = drafts) } }
        }
        viewModelScope.launch {
            graph.drafts.failed.collect { failed -> state.update { it.copy(draftError = failed) } }
        }
        viewModelScope.launch {
            graph.outbox.sending.collect { busy -> state.update { it.copy(sending = busy) } }
        }
        viewModelScope.launch {
            state
                .map { Triple(it.people, it.prefs?.favourites, it.prefs?.preferred) }
                .distinctUntilChanged()
                .collectLatest {
                    delay(500)
                    if (it.first !is Content.Loading) dev.connect.app.widget.Widgets.refresh(app)
                }
        }
        viewModelScope.launch {
            state
                .map { listOf(it.people, it.notes, it.reminders, it.prefs?.favourites, it.prefs?.preferred) }
                .distinctUntilChanged()
                // A merge changes several of these in a row. Only the last one matters.
                .collectLatest {
                    delay(300)
                    attempt {
                        links.settle(state.value).forEach { (old, now) ->
                            profile.move(old, now, repos.reminders::move)
                        }
                    }
                }
        }
    }

    /** Clears the notices and their alerts. The calls and texts themselves stay as they are. */
    fun dismiss(events: List<Interaction>) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            profile.change { it.copy(dismissed = it.dismissed + events.map(Interaction::id)) }
            attempt {
                events.filter { it.missed }.map { it.number }.distinct().forEach {
                    MissedCalls(app).handled(it)
                }
                events.filter { !it.missed }.map { it.thread }.distinct().forEach {
                    hideMessages(app, it)
                }
            }
        }
    }

    fun saveBackup(target: Uri, passphrase: CharArray, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = attempt { vault.save(target, passphrase) }
            passphrase.fill(' ')
            done(saved)
        }
    }

    fun openBackup(
        source: Uri,
        passphrase: CharArray,
        done: (Merged?, ArchiveException?) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                done(vault.open(source, passphrase), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done(null, e as? ArchiveException)
            } finally {
                passphrase.fill(' ')
            }
        }
    }

    fun restoreBackup(merged: Merged, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var restored = false
            profile.replace { restored = attempt { vault.restore(merged) } }
            history.reloadAll()
            profile.loadNotes()
            loadReminders()
            done(restored)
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
                            forgetFaces()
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
        attempt { planned.reconcile() }
        loadReminders()
        bin.changed()
    }

    private suspend fun loadRecordings() {
        val loaded = safeLoad(graph.recordings)
        state.update { it.copy(recordings = loaded) }
    }

    fun retryRecordings() {
        viewModelScope.launch { loadRecordings() }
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

    /** Adds to what is already written, so a forwarded text never replaces it. */
    fun addToDraft(number: String, body: String) {
        val old = draft(number)
        if (body.isNotBlank()) editDraft(number, if (old.isBlank()) body else old + "\n" + body)
    }

    private val handed = MutableStateFlow<Shared?>(null)

    /** Words and files that wait for the person to choose a recipient. */
    val shared = handed.asStateFlow()

    fun share(text: String, files: List<File>) {
        handed.value = Shared(text, files)
    }

    fun dropShared() {
        handed.value = null
    }

    /** Puts what is shared into this conversation. Nothing is sent. */
    fun deliverShared(number: String) {
        val value = handed.value ?: return
        handed.value = null
        addToDraft(number, value.text)
        if (value.files.isNotEmpty())
            ready.update { it + (addressKey(number) to value.files.map(File::getPath)) }
    }

    private val ready = MutableStateFlow(emptyMap<String, List<String>>())

    /** Files for a conversation that its composer has not picked up yet. */
    val files = ready.asStateFlow()

    fun takeFiles(number: String) = ready.update { it - addressKey(number) }

    /** [clearDraft] when the words came from the composer, which now has nothing left to send. */
    fun plan(text: Planned, clearDraft: Boolean, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = attempt { planned.put(text) }
            if (saved && clearDraft) editDraft(text.number, "")
            done(saved)
        }
    }

    fun cancelPlanned(id: String, done: () -> Unit) {
        viewModelScope.launch { if (attempt { planned.delete(id) }) done() }
    }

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

    fun add(person: Person, photo: ByteArray? = null, done: () -> Unit) {
        viewModelScope.launch { if (profile.add(person, photo)) done() }
    }

    fun addAll(people: List<Person>, photos: Map<String, ByteArray>, done: () -> Unit) {
        viewModelScope.launch { if (profile.addAll(people, photos)) done() }
    }

    fun remove(person: Person, done: () -> Unit) {
        viewModelScope.launch { if (profile.remove(person)) done() }
    }

    /** Keeps [keep] and gives it everything that the [others] have. Stops at a failure. */
    fun merge(keep: Person, others: List<Person>, done: (Person) -> Unit) {
        viewModelScope.launch {
            for (gone in others) {
                // It has more numbers after each step.
                val now = state.value.contacts.find { it.id == keep.id } ?: keep
                val worked =
                    profile.merge(now, gone, repos.reminders::move) {
                        withContext(Dispatchers.IO) {
                            if (gone.lookupUri != null) device.join(now, gone)
                            else device.addNumbers(now, gone.numbers)
                        }
                    }
                if (!worked) return@launch
            }
            // Android can give a merged contact a new identity.
            val now = state.value.contacts
            done(
                now.find { it.id == keep.id }
                    ?: now.find { p -> p.numbers.any { matchNumber(it, keep.phone) } }
                    ?: keep
            )
        }
    }

    /** Gives the notes of a deleted contact to someone who still exists. */
    fun moveNotes(from: String, to: String) {
        viewModelScope.launch { attempt { profile.move(from, to, repos.reminders::move) } }
    }

    fun setRingtone(person: Person, sound: android.net.Uri?, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            done(attempt { withContext(Dispatchers.IO) { device.setRingtone(person, sound) } })
        }
    }

    fun change(transform: (Preferences) -> Preferences) {
        viewModelScope.launch { profile.change(transform) }
    }

    fun clearError() = state.update { it.copy(error = null) }
}
