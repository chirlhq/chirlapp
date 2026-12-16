package dev.connect.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.connect.app.reminders.Reminder
import dev.connect.app.reminders.RemindersRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@kotlinx.serialization.Serializable data class Draft(val number: String, val body: String)

data class AppState(
    val drafts: List<Draft>? = null,
    val draftError: Boolean = false,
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
    val feed: List<Pair<java.time.LocalDate, List<Interaction>>> = emptyList(),
    /** Conversations with the newest first. Built by [withActivity]. */
    val conversations: List<dev.connect.app.sms.Conversation> = emptyList(),
    /** Null until loaded, or when it cannot be read. */
    val trash: List<dev.connect.app.sms.TrashEntry>? = null,
    /** Steps done and in total while messages move to Trash. */
    val moving: Pair<Int, Int>? = null,
    val restoring: Boolean = false,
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

class ConnectModel(app: Application) : AndroidViewModel(app) {
    private val repos = deviceRepositories(app)
    private val state = MutableStateFlow(AppState())
    val ui = state.asStateFlow()
    private var refreshJob: Job? = null
    private val prefLock = Mutex()

    private val observer =
        object :
            android.database.ContentObserver(
                android.os.Handler(android.os.Looper.getMainLooper())
            ) {
            override fun onChange(selfChange: Boolean) {
                refresh()
            }
        }
    private val messageObserver =
        object :
            android.database.ContentObserver(
                android.os.Handler(android.os.Looper.getMainLooper())
            ) {
            override fun onChange(selfChange: Boolean) {
                refreshMessages()
            }
        }
    private val sms = dev.connect.app.sms.SmsGateway(app)
    private val mms = dev.connect.app.sms.MmsGateway(app)
    private val trash = dev.connect.app.sms.Trash(app)
    private var messagesJob: Job? = null
    // A slow full refresh must not replace messages that were read after it started.
    private var messageLoads = 0
    private var messagesShown = 0
    private val provider = app.contentResolver
    private var observed = emptySet<Access>()
    private val draftsStore = dev.connect.app.data.PrivateStore(app)
    private val changes =
        kotlinx.coroutines.channels.Channel<List<Draft>>(
            kotlinx.coroutines.channels.Channel.CONFLATED
        )

    init {
        initRegion(app)
        viewModelScope.launch {
            // Notification actions and alarms also change reminders while Connect is open.
            repos.reminders.revision.collect {
                val reminders = safeLoad(repos.reminders)
                state.update { it.copy(reminders = reminders) }
            }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val drafts =
                    draftsStore
                        .read("drafts.v1")
                        ?.let { kotlinx.serialization.json.Json.decodeFromString<List<Draft>>(it) }
                        .orEmpty()
                state.update { it.copy(drafts = drafts) }
            } catch (_: Exception) {
                state.update { it.copy(draftError = true) }
            }
            for (snapshot in changes) {
                val failed =
                    runCatching {
                            if (snapshot.isEmpty()) draftsStore.remove("drafts.v1")
                            else
                                draftsStore.write(
                                    "drafts.v1",
                                    kotlinx.serialization.json.Json.encodeToString(snapshot),
                                )
                        }
                        .isFailure
                state.update { it.copy(draftError = failed) }
            }
        }
    }

    fun changeReminders(
        change: suspend RemindersRepository.() -> Unit,
        done: (saved: Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            val saved =
                try {
                    repos.reminders.change()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            done(saved)
        }
    }

    fun editDraft(number: String, body: String) {
        val old = state.value.drafts ?: return
        val remaining = old.filterNot { it.number == number || matchNumber(it.number, number) }
        val next = if (body.isEmpty()) remaining else listOf(Draft(number, body)) + remaining
        state.update { it.copy(drafts = next) }
        changes.trySend(next)
    }

    /** Fills an empty composer from another app. It never replaces text or sends anything. */
    fun suggestDraft(number: String, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            val drafts = ui.first { it.drafts != null || it.draftError }.drafts ?: return@launch
            if (drafts.none { matchNumber(it.number, number) }) editDraft(number, body)
        }
    }

    /** [done] receives false when nothing was saved, so the composer keeps its text. */
    fun sendMessage(
        number: String,
        body: String,
        photos: List<java.io.File>,
        line: Int,
        done: (Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            done(
                attempt {
                    if (photos.isEmpty()) sms.send(number, body, line)
                    else mms.send(number, body, photos, line)
                }
            )
        }
    }

    fun downloadPhoto(event: Interaction) {
        viewModelScope.launch { attempt { mms.download(rowId(event)) } }
    }

    /** The newest draft, which may be ahead of the one on screen. */
    fun draft(number: String) =
        state.value.drafts?.find { matchNumber(it.number, number) }?.body.orEmpty()

    fun retryMessage(event: Interaction, line: Int, done: (Boolean) -> Unit) {
        viewModelScope.launch { 
            done(
                attempt {
                    if (event.photo) mms.retry(rowId(event), line)
                    else sms.retry(rowId(event), line)
                }
            )
         }
    }

    fun markRead(events: List<Interaction>) {
        viewModelScope.launch {
            attempt {
                val (photos, texts) = events.partition { it.photo }
                sms.markRead(texts.map(::rowId))
                mms.markRead(photos.map(::rowId))
                true
            }
            events.map { it.thread }.distinct().forEach {
                dev.connect.app.sms.hideMessages(getApplication(), it)
            }
        }
    }

    private suspend fun loadTrash() {
        val entries =
            try {
                trash.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        state.update { it.copy(trash = entries) }
    }

    /** [done] receives the text to show, and the entries that Undo can restore. */
    fun moveToTrash(events: List<Interaction>, done: (String, List<String>) -> Unit) {
        if (state.value.moving != null || events.isEmpty()) return
        state.update { it.copy(moving = 0 to events.size * 2) }
        viewModelScope.launch {
            var undo = emptyList<String>()
            val message =
                try {
                    val result =
                        trash.move(events) { step, total ->
                            state.update { it.copy(moving = step to total) }
                        }
                    undo = if (result.moved > 0) result.entries else emptyList()
                    // A new photo may reuse the number of a deleted one.
                    if (events.any { it.photo }) dev.connect.app.chat.thumbnails.evictAll()
                    events.filter { it.unread }.map { it.thread }.distinct().forEach {
                        dev.connect.app.sms.hideMessages(getApplication(), it)
                    }
                    when {
                        result.moved == 0 && result.waiting > 0 ->
                            "Still sending or downloading. Try again in a moment."
                        result.moved == 0 -> "Already deleted"
                        result.waiting > 0 ->
                            "Moved ${result.moved} to Trash. ${result.waiting} still here."
                        result.moved == 1 -> "Moved to Trash"
                        else -> "Moved ${result.moved} to Trash"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: dev.connect.app.sms.NoSpaceForTrash) {
                    "Not enough space for Trash. Nothing was deleted."
                } catch (_: Exception) {
                    "Couldn’t finish. Check your messages and Trash."
                } finally {
                    state.update { it.copy(moving = null) }
                }
            loadTrash()
            refreshMessages()
            done(message, undo)
        }
    }

    fun restoreTrash(ids: List<String>, done: (String) -> Unit) {
        if (state.value.restoring) return
        state.update { it.copy(restoring = true) }
        viewModelScope.launch {
            val message =
                try {
                    val left = trash.restore(ids)
                    if (left == 0) "Restored" else "$left couldn’t be restored and stay in Trash."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    "Couldn’t restore. Connect must be your SMS app."
                } finally {
                    state.update { it.copy(restoring = false) }
                }
            loadTrash()
            refreshMessages()
            done(message)
        }
    }

    fun deleteForever(ids: List<String>, done: (String) -> Unit) {
        viewModelScope.launch {
            val gone = attempt {
                trash.deleteForever(ids)
                true
            }
            loadTrash()
            done(if (gone) "Deleted" else "Couldn’t delete. Try again.")
        }
    }

    private val Interaction.photo
        get() = id.startsWith("mms-")

    private fun rowId(event: Interaction) = event.id.substringAfter('-').toLong()

    private suspend fun attempt(work: suspend () -> Boolean): Boolean =
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    private fun refreshMessages() {
        messagesJob?.cancel()
        messagesJob =
            viewModelScope.launch {
                // Several rows often change together.
                kotlinx.coroutines.delay(60)
                val load = ++messageLoads
                val messages =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        bindPeople(safeLoad(repos.messages), state.value.contacts)
                    }
                val calls = state.value.calls
                val built =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        AppState(calls = calls, messages = messages).withActivity()
                    }
                messagesShown = load
                state.update {
                    if (it.calls === calls)
                        it.copy(
                            messages = messages,
                            events = built.events,
                            feed = built.feed,
                            conversations = built.conversations,
                        )
                    else it.copy(messages = messages).withActivity()
                }
                // An alert can delete a text while Connect is open.
                loadTrash()
            }
    }

    private fun observe(grants: Map<Access, Grant>) {
        val allowed = grants.filterValues { it == Grant.Ready }.keys
        if (allowed == observed) return
        provider.unregisterContentObserver(observer)
        provider.unregisterContentObserver(messageObserver)
        observed = allowed
        val sources =
            listOf(
                Access.Contacts to android.provider.ContactsContract.Contacts.CONTENT_URI,
                Access.Sms to android.provider.Telephony.Sms.CONTENT_URI,
                Access.Sms to android.provider.Telephony.Mms.CONTENT_URI,
                Access.Sms to android.provider.Telephony.MmsSms.CONTENT_URI,
                Access.Phone to android.provider.CallLog.Calls.CONTENT_URI,
            )
        for ((access, uri) in sources) if (access in allowed) {
            try {
                provider.registerContentObserver(
                    uri,
                    true,
                    if (access == Access.Sms) messageObserver else observer,
                )
            } catch (_: SecurityException) {
                /* revoked between check and registration */
            }
        }
    }

    override fun onCleared() {
        provider.unregisterContentObserver(observer)
        provider.unregisterContentObserver(messageObserver)
    }

    fun saveNote(note: Note, delete: Boolean, done: () -> Unit) {
        if (state.value.saving) return
        state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                if (delete) repos.notes.delete(note.id) else repos.notes.put(note)
                val notes = safeLoad(repos.notes)
                state.update { it.copy(notes = notes) }
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update { it.copy(error = "Couldn’t update this note.") }
            } finally {
                state.update { it.copy(saving = false) }
            }
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        val grants = getApplication<Application>().grants()
        observe(grants)
        state.update { old ->
            val next = old.copy(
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
        refreshJob =
            viewModelScope.launch {
                if (state.value.prefs == null) {
                    try {
                        val prefs = repos.settings.preferences()
                        state.update { it.copy(prefs = prefs, error = null) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        state.update {
                            it.copy(
                                error =
                                    "Couldn’t open encrypted settings. Unlock your device and retry."
                            )
                        }
                        return@launch
                    }
                }
                val people = safeLoad(repos.contacts)
                val notes = safeLoad(repos.notes)
                val rows = (people as? Content.Ready)?.value.orEmpty()
                attempt {
                    sms.reconcile(restarted = false)
                    mms.reconcile(restarted = false)
                    true
                }
                attempt {
                    trash.reconcile()
                    true
                }
                attempt {
                    dev.connect.app.sms.CodeCleanup(getApplication()).run()
                    true
                }
                loadTrash()
                val load = ++messageLoads
                val (calls, read) =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        bindPeople(safeLoad(repos.calls), rows) to
                            bindPeople(safeLoad(repos.messages), rows)
                    }
                val reminders = safeLoad {
                    repos.reminders.reconcile()
                    repos.reminders.load()
                }
                val messages = if (load > messagesShown) read else state.value.messages
                val activity =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        AppState(calls = calls, messages = messages).withActivity()
                    }
                val current = load > messagesShown || messages === state.value.messages
                if (load > messagesShown) messagesShown = load
                state.update {
                    val next = it.copy(people = people, notes = notes, reminders = reminders)
                    if (current)
                        next.copy(
                            calls = calls,
                            messages = messages,
                            events = activity.events,
                            feed = activity.feed,
                            conversations = activity.conversations,
                        )
                    else next.copy(calls = calls).withActivity()
                }
            }
    }

    fun change(transform: (Preferences) -> Preferences) {
        viewModelScope.launch {
            prefLock.withLock {
                val prefs = transform(state.value.prefs ?: return@withLock)
                try {
                    repos.settings.update(prefs)
                    state.update { it.copy(prefs = prefs, error = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    state.update { it.copy(error = "Couldn’t save settings. Try again.") }
                }
            }
        }
    }

    fun clearError() = state.update { it.copy(error = null) }

    fun add(person: Person, done: () -> Unit) {
        if (state.value.saving) return
        state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val contacts = (state.value.people as? Content.Ready)?.value.orEmpty()
                if (
                    contacts.any {
                        it.id != person.id && it.numbers.any { n -> matchNumber(n, person.phone) }
                    }
                ) {
                    state.update { it.copy(error = "That number is already saved.") }
                    return@launch
                }
                repos.contacts.add(person)
                // The next screen looks this person up, so they must be in the list first.
                val people = safeLoad(repos.contacts)
                state.update { it.copy(people = people) }
                refresh()
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update { it.copy(error = "Couldn’t save this contact. Try again.") }
            } finally {
                state.update { it.copy(saving = false) }
            }
        }
    }
}
