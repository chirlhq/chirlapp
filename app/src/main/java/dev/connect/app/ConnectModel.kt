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
        val remaining = old.filterNot { it.number == number }
        val next = if (body.isEmpty()) remaining else listOf(Draft(number, body)) + remaining
        state.update { it.copy(drafts = next) }
        changes.trySend(next)
    }

    private fun observe(grants: Map<Access, Grant>) {
        val allowed = grants.filterValues { it == Grant.Ready }.keys
        if (allowed == observed) return
        provider.unregisterContentObserver(observer)
        observed = allowed
        val sources =
            mapOf(
                Access.Contacts to android.provider.ContactsContract.Contacts.CONTENT_URI,
                Access.Sms to android.provider.Telephony.Sms.CONTENT_URI,
                Access.Phone to android.provider.CallLog.Calls.CONTENT_URI,
            )
        for ((access, uri) in sources) if (access in allowed) {
            try {
                provider.registerContentObserver(uri, true, observer)
            } catch (_: SecurityException) {
                /* revoked between check and registration */
            }
        }
    }

    override fun onCleared() {
        provider.unregisterContentObserver(observer)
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
                val (calls, messages) =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        bindPeople(safeLoad(repos.calls), rows) to
                            bindPeople(safeLoad(repos.messages), rows)
                    }
                val reminders = safeLoad {
                    repos.reminders.reconcile()
                    repos.reminders.load()
                }
                val activity =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        AppState(calls = calls, messages = messages).withActivity()
                    }
                state.update {
                    it.copy(
                        people = people,
                        notes = notes,
                        calls = calls,
                        messages = messages,
                        events = activity.events,
                        feed = activity.feed,
                        reminders = reminders,
                    )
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
