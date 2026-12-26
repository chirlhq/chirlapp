package app.chirl

import app.chirl.look.*
import app.chirl.chat.thumbnails
import app.chirl.phone.BlockList
import app.chirl.widget.Widgets
import android.app.Application
import app.chirl.phone.MissedCalls
import app.chirl.phone.SilencedCalls
import app.chirl.model.Vault
import app.chirl.data.BackupPlan
import app.chirl.phone.CallSettings
import kotlinx.coroutines.flow.drop
import app.chirl.data.BackupPlans
import app.chirl.data.Merged
import app.chirl.data.ArchiveException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import app.chirl.model.Change
import app.chirl.model.Notices
import app.chirl.model.Places
import androidx.lifecycle.viewModelScope
import app.chirl.data.DeviceContacts
import app.chirl.model.AccountOptions
import app.chirl.model.AppGraph
import app.chirl.model.ContactTarget
import app.chirl.model.History
import app.chirl.model.prefKey
import app.chirl.model.LinkKeeper
import app.chirl.model.Lists
import app.chirl.model.Part
import app.chirl.model.Profile
import app.chirl.model.ProviderChanges
import app.chirl.model.Reloader
import app.chirl.model.TrashBin
import app.chirl.smart.rewritten
import app.chirl.reminders.RemindersRepository
import app.chirl.sms.CodeCleanup
import app.chirl.sms.Hold
import app.chirl.sms.MmsGateway
import app.chirl.sms.Planned
import app.chirl.sms.PlannedTexts
import app.chirl.sms.SmsGateway
import app.chirl.sms.Trash
import app.chirl.sms.hideMessages
import app.chirl.sms.photo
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
class ConnectModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val state = MutableStateFlow(AppState())
    val ui = state.asStateFlow()

    /** Short messages and their Undo, shown by the app above every screen. */
    val notices = Notices()

    /** Where the person was, kept when Android closes Chirl in the background. */
    val places = Places(handle)

    /** The long lists of Activity and Calls, worked out away from the screen. */
    internal val lists = Lists(viewModelScope, state, places.callFilter)

    private val repos = deviceRepositories(app)
    private val graph = AppGraph.of(app)
    private val trash = Trash(app)
    private val history =
        History(viewModelScope, state, repos.contacts, repos.calls, repos.messages, silenced = SilencedCalls(app)::load)
    private val profile =
        Profile(state, repos.settings, repos.notes, repos.contacts, { history.reload(Part.People) }, fail = notices::fail)
    private val bin =
        TrashBin(
            viewModelScope,
            state,
            trash,
            moved = { events ->
                // A new photo may reuse the number of a deleted one.
                if (events.any { it.photo }) thumbnails.evictAll()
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
    private val accountOptions = MutableStateFlow(AccountOptions())
    /** Writable synced accounts and system default discovered from Android's Contacts Provider. */
    val accounts = accountOptions.asStateFlow()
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
        viewModelScope.launch { notesRevision.drop(1).collect { profile.loadNotes() } }
        viewModelScope.launch { graph.copied.all.collect { copied -> state.update { it.copy(copied = copied) } } }
        viewModelScope.launch { graph.recordings.revision.collect { loadRecordings() } }
        viewModelScope.launch {
            // The composer keeps its own text, so the rest of the app only needs drafts once typing
            // pauses. Every screen redraws when the state changes, so this saves a redraw per letter.
            graph.drafts.all.collectLatest { drafts ->
                if (state.value.drafts != null) delay(DRAFTS_SETTLE)
                state.update { it.copy(drafts = drafts) }
            }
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
                    if (it.first !is Content.Loading) Widgets.refresh(app, state.value.contacts, state.value.prefs)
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
                        // Moving changes what is watched here, which would stop the move halfway.
                        withContext(kotlinx.coroutines.NonCancellable) {
                            links.settle(state.value).forEach { (old, now) ->
                                attempt { profile.move(old, now, repos.reminders::move) }
                            }
                        }
                    }
                }
        }
    }

    /** Clears the notices and their alerts. The calls and texts themselves stay as they are. */
    fun dismiss(events: List<Interaction>) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val shown = state.value.events
            profile.change {
                // Only notices that still exist are worth remembering, so the list stays small.
                val alive = shown.mapTo(HashSet(), Interaction::id)
                // Bills count too, so without the texts nothing can be said to be gone.
                val whole = state.value.calls is Content.Ready && state.value.messages is Content.Ready
                val kept = if (shown.isEmpty() || !whole) it.dismissed else it.dismissed.filterTo(HashSet()) { id -> id in alive }
                it.copy(dismissed = kept + events.map(Interaction::id))
            }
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

    private val plans = BackupPlans(app)
    private val backing = MutableStateFlow<BackupPlan?>(null)
    /** What the person chose about backups. Null until it is read. */
    val backup = backing.asStateFlow()

    init {
        viewModelScope.launch { attempt { plans.arm() } }
        // A tile changed a setting while Chirl was open, so the copy here would overwrite it.
        viewModelScope.launch { CallSettings.outside.drop(1).collect { attempt { profile.replace {} } } }
    }

    fun readBackupPlan() = planned { }

    /** Changes the plan, then shows what is really stored. */
    private fun planned(work: suspend () -> Unit): Job =
        viewModelScope.launch {
            attempt(work)
            backing.value = plans.load()
        }

    fun changeBackup(change: (BackupPlan) -> BackupPlan) =
        planned { plans.save(change(plans.load())) }

    /** [failed] runs when the place was not kept, so nothing goes on waiting for it. */
    fun chooseBackup(target: Uri, failed: () -> Unit) = planned {
        var kept = false
        attempt { kept = plans.choose(target) }
        if (!kept) {
            notices.fail("That place can’t be used. Choose another.")
            failed()
        }
    }

    fun lockBackup(passphrase: CharArray, failed: () -> Unit) = planned {
        if (!attempt { plans.lock(passphrase) }) {
            notices.fail("Couldn’t set the passphrase. Try again.")
            failed()
        }
    }

    fun backUpNow() {
        viewModelScope.launch {
            var saved = false
            attempt { saved = plans.run() }
            backing.value = plans.load()
            if (saved) notices.tell("Backup saved and checked")
            else notices.fail("Couldn’t save the backup. Nothing in Chirl changed.")
        }
    }

    /** What the Restore page shows. It lives here, so turning the phone does not lose it. */
    data class Restoring(
        val file: Uri? = null,
        val busy: String? = null,
        val problem: String? = null,
        val found: Merged? = null,
        val done: Boolean = false,
    )

    private val restoreNow = MutableStateFlow(Restoring())
    val restoring = restoreNow.asStateFlow()

    /** Set once the page is gone, so the end is told as a notice instead. */
    private var restoreLeft = false

    fun restoreFrom(file: Uri) = restoreNow.update { it.copy(file = file, problem = null) }

    fun restoreFresh() = restoreNow.update { it.copy(problem = null) }

    fun openRestore() {
        restoreLeft = false
    }

    fun leaveRestore() {
        restoreLeft = true
        if (restoreNow.value.busy == null) restoreNow.value = Restoring()
    }

    fun openBackup(passphrase: CharArray) {
        val source = restoreNow.value.file ?: return
        if (restoreNow.value.busy != null) return
        restoreNow.update { it.copy(busy = "Checking the backup", problem = null) }
        viewModelScope.launch {
            try {
                val found = vault.open(source, passphrase)
                restoreNow.update { it.copy(busy = null, found = found) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                restoreNow.update { it.copy(busy = null, problem = (e as? ArchiveException).words()) }
            } finally {
                passphrase.fill(' ')
            }
            if (restoreLeft) restoreNow.value = Restoring()
        }
    }

    fun restoreBackup() {
        val merged = restoreNow.value.found ?: return
        if (restoreNow.value.busy != null) return
        restoreNow.update { it.copy(busy = "Restoring", problem = null) }
        viewModelScope.launch {
            var restored = false
            profile.replace { restored = attempt { vault.restore(merged) } }
            history.reloadAll()
            profile.loadNotes()
            loadReminders()
            val problem = "Couldn’t restore. Everything is as it was before."
            restoreNow.update { it.copy(busy = null, done = restored, problem = problem.takeIf { !restored }) }
            if (restoreLeft) {
                if (restored) notices.tell("Your backup is restored") else notices.fail(problem)
                restoreNow.value = Restoring()
            }
        }
    }

    override fun onCleared() = changes.stop()

    // Keeping up to date

    private fun changed(change: Change) {
        when (val part = (change as? Change.Whole)?.part ?: Part.Messages) {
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
                history.changed(change)
                // An alert can delete a text while Connect is open.
                bin.changed()
            }
        }
    }

    /** Runs each time Chirl comes back and after access changes. */
    fun refresh(force: Boolean = false) {
        val grants = getApplication<Application>().grants()
        changes.watch(grants)
        var flipped = false
        state.update { old ->
            val next =
                old.copy(
                    grants = grants,
                    // What was read early is of no use once access changed. The whole is read again.
                    early = old.early.takeIf { old.grants == grants },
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
            flipped = next.calls != old.calls || next.messages != old.messages
            // Revoked history leaves the screen at once. The full rebuild follows off the main thread.
            if (!flipped) next
            else
                next.copy(
                    events = next.events.filter { it.allowedIn(next) },
                    feed = next.feed.map { (day, items) -> day to items.filter { it.allowedIn(next) } }.filter { it.second.isNotEmpty() },
                    conversations = if (next.messages is Content.Ready) next.conversations else emptyList(),
                    payments = if (next.messages is Content.Ready) next.payments else emptyList(),
                    dues = if (next.messages is Content.Ready) next.dues else emptyList(),
                    parcels = if (next.messages is Content.Ready) next.parcels else emptyList(),
                    journeys = if (next.messages is Content.Ready) next.journeys else emptyList(),
                    codes = if (next.messages is Content.Ready) next.codes else emptyList(),
                )
        }
        if (flipped)
            viewModelScope.launch {
                val shown = state.value
                val rebuilt = withContext(Dispatchers.Default) { shown.withActivity() }
                state.update {
                    if (it.calls !== shown.calls || it.messages !== shown.messages) it
                    else it.withLists(rebuilt)
                }
            }
        viewModelScope.launch {
            if (!profile.open()) return@launch
            // A second window, or a tile, may have changed a setting meanwhile.
            attempt { profile.replace {} }
            // While Chirl is away, [changes] still reports what changed. Coming back reads
            // everything only when access changed, after a long time away, or on Retry.
            val now = android.os.SystemClock.elapsedRealtime()
            if (force || loadedWith != grants || now - loadedAt > STALE) {
                loadedWith = grants
                loadedAt = now
                history.reloadAll()
                profile.loadNotes()
                loadBlocked()
                if (grants[Access.Contacts] == Grant.Ready) loadAccounts()
            }
            upkeep.changed(setOf(Unit))
            bin.changed()
        }
    }

    private fun Interaction.allowedIn(state: AppState) =
        if (id.startsWith("call-")) state.calls is Content.Ready else state.messages is Content.Ready

    /** Reads everything again, for a Retry button. */
    fun retry() = refresh(force = true)

    private var loadedWith: Map<Access, Grant>? = null
    private var loadedAt = 0L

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

    // Kept by Android too, so a share survives Chirl being closed in the background.
    private val handed =
        MutableStateFlow(
            handle.get<String>(SHARED_TEXT)?.let { text ->
                Shared(text, handle.get<Array<String>>(SHARED_FILES).orEmpty().map(::File).filter(File::exists))
            }
        )

    private fun hand(value: Shared?) {
        handed.value = value
        handle[SHARED_TEXT] = value?.text
        handle[SHARED_FILES] = value?.files?.map(File::getPath)?.toTypedArray()
    }

    /** Words and files that wait for the person to choose a recipient. */
    val shared = handed.asStateFlow()

    fun share(text: String, files: List<File>) = hand(Shared(text, files))

    /** Copies what another app shared, then opens New message. It runs here, so turning the phone meanwhile loses nothing. */
    fun receive(text: String, uris: List<Uri>, offered: Int, card: Boolean) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            val files =
                uris.take(app.chirl.sms.MAX_PHOTOS).mapNotNull {
                    if (card) keepCard(context, it) else app.chirl.sms.keepPhoto(context, it)
                }
            if (files.size < offered)
                notices.fail(
                    if (files.isEmpty()) "Chirl couldn’t read this file"
                    else "Chirl took ${files.size} of $offered files"
                )
            if (text.isBlank() && files.isEmpty()) {
                if (offered == 0) notices.fail("There was nothing in it that Chirl can send")
                return@launch
            }
            share(text, files)
            places.open(Screen(Page.NewMessage))
        }
    }

    fun dropShared() = hand(null)

    /** Puts what is shared into this conversation. Nothing is sent. */
    fun deliverShared(number: String) {
        val value = handed.value ?: return
        hand(null)
        addToDraft(number, value.text)
        if (value.files.isNotEmpty()) attach(number) { it + value.files.map(File::getPath) }
    }

    // Kept by Android too, so attachments survive Chirl being closed in the background.
    private val ready =
        MutableStateFlow(
            handle.get<Array<String>>(WAITING_FILES).orEmpty()
                .map { it.substringBefore('\n') to it.substringAfter('\n') }
                .filter { File(it.second).exists() }
                .groupBy({ it.first }, { it.second })
        )

    /** What waits to be sent in each conversation. It stays when the composer leaves the screen. */
    val files = ready.asStateFlow()

    /** Changes what waits in one conversation, up to what one message can carry. */
    fun attach(number: String, change: (List<String>) -> List<String>) {
        val key = addressKey(number)
        val wanted = change(ready.value[key].orEmpty()).distinct()
        val most = app.chirl.sms.MAX_PHOTOS
        if (wanted.size > most) notices.fail("One message can carry $most attachments. The rest were left out.")
        ready.update { if (wanted.isEmpty()) it - key else it + (key to wanted.take(most)) }
        handle[WAITING_FILES] =
            ready.value.flatMap { (chat, paths) -> paths.map { chat + "\n" + it } }.toTypedArray()
    }

    /** [clearDraft] when the words came from the composer, which now has nothing left to send. */
    fun plan(text: Planned, clearDraft: Boolean, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = attempt { planned.put(text) }
            if (saved && clearDraft) editDraft(text.number, "")
            done(saved)
        }
    }

    /** Saves a text that is already scheduled. [done] is true once nothing is left to do here. */
    fun editPlanned(text: Planned, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var waiting = true
            val saved = attempt { waiting = planned.edit(text) }
            if (saved && !waiting) notices.fail(GONE_OUT)
            done(saved)
        }
    }

    /** Sends a text that waited for the person. It goes through the same door, so it cannot go twice. */
    fun sendPlanned(text: Planned) {
        viewModelScope.launch {
            var waiting = true
            val saved = attempt {
                waiting = planned.edit(text.copy(at = System.currentTimeMillis(), hold = Hold.None, sending = false))
                if (waiting) planned.reconcile()
            }
            if (!saved) notices.fail("Couldn’t send this text. Try again.")
            else if (!waiting) notices.fail(GONE_OUT)
        }
    }

    fun cancelPlanned(text: Planned, done: () -> Unit) {
        viewModelScope.launch {
            var waiting = true
            if (!attempt { waiting = planned.delete(text.id) }) {
                notices.fail("Couldn’t cancel this text. Try again.")
                return@launch
            }
            done()
            if (waiting) notices.offer("Scheduled text cancelled", "Undo") { plan(text, clearDraft = false) {} }
            else notices.fail(GONE_OUT)
        }
    }

    fun suggestDraft(number: String, body: String) = graph.drafts.suggest(number, body)

    /** [done] receives false when nothing was saved, so the composer keeps its text. */
    fun sendMessage(
        number: String,
        body: String,
        photos: List<File>,
        line: Int,
        /** What stands in the composer, without the signature. */
        draft: String = body,
        done: (Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            val saved = graph.outbox.send(number, body, photos, line, draft) ?: return@launch
            if (saved && photos.isNotEmpty()) attach(number) { it - photos.map(File::getPath).toSet() }
            done(saved)
        }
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

    /** Moves to Trash at once. The notice offers Undo, even after leaving the screen. */
    fun moveToTrash(events: List<Interaction>) {
        viewModelScope.launch {
            val (text, undo) = bin.move(events) ?: return@launch
            if (undo.isEmpty()) notices.tell(text) else notices.offer(text, "Undo") { restoreTrash(undo) }
        }
    }

    fun restoreTrash(ids: List<String>) {
        viewModelScope.launch { notices.tell(bin.restore(ids)) }
    }

    fun deleteForever(ids: List<String>) {
        viewModelScope.launch { notices.tell(bin.deleteForever(ids)) }
    }

    // Calls

    private val blocking = BlockList(app)

    private suspend fun loadBlocked() {
        val blocked = blocking.load()
        state.update { it.copy(blocked = blocked) }
    }

    fun block(number: String, on: Boolean) = block(listOf(number), on)

    /** All numbers of one person together, so one Undo gives all of them back. */
    fun block(numbers: List<String>, on: Boolean) {
        viewModelScope.launch {
            // Undo leaves a number alone that was blocked, or free, before.
            val changing = numbers.filter { state.value.directory.blocked(it) != on }.ifEmpty { numbers }
            if (attempt { changing.forEach { if (on) blocking.block(it) else blocking.unblock(it) } })
                notices.offer(if (on) "Blocked" else "Unblocked", "Undo") { block(changing, !on) }
            else notices.fail("Couldn’t change the block list. Check phone access in Setup.")
            loadBlocked()
        }
    }

    /** Null [ids] clears the whole call history. [done] receives false when nothing changed. */
    fun deleteCalls(ids: List<String>?, done: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val rows = ids?.mapNotNull { it.removePrefix("call-").toLongOrNull() }
            val worked = app.chirl.phone.deleteCalls(getApplication(), rows)
            if (worked) history.changed(Part.Calls)
            done(worked)
        }
    }

    fun seenCalls() {
        viewModelScope.launch {
            attempt { app.chirl.phone.MissedCalls(getApplication()).seen() }
        }
    }

    // Reminders, notes, contacts and settings

    fun changeReminders(
        change: suspend RemindersRepository.() -> Unit,
        done: (saved: Boolean) -> Unit,
    ) {
        viewModelScope.launch { done(attempt { repos.reminders.change() }) }
    }

    /** Words of notes that are not saved yet, by note, and whether the last try failed. */
    val noteWaiting = graph.notes.waiting
    val noteFailed = graph.notes.failed

    /** Saves by itself, a moment after the last letter. [before] is the note as it was opened. */
    fun writeNote(before: Note, text: String) = graph.notes.write(before.rewritten(text, System.currentTimeMillis()))

    /** Saves what waits right now. [done] receives false when it could not. */
    fun keepNotes(done: (Boolean) -> Unit = {}) {
        // Asked before the screen goes, so it must not stop with it.
        graph.background {
            val saved = graph.notes.save()
            done(saved)
        }
    }

    /** Deletes at once. The notice brings the note back as it was. */
    fun dropNote(note: Note, done: () -> Unit) {
        viewModelScope.launch {
            if (!attempt { graph.notes.delete(note.id) }) {
                notices.fail("Couldn’t delete this note. Try again.")
                return@launch
            }
            done()
            if (note.text.isNotBlank()) notices.offer("Note deleted", "Undo") { saveNote(note, false) {} }
        }
    }

    fun saveNote(note: Note, delete: Boolean, done: () -> Unit) {
        viewModelScope.launch { if (profile.saveNote(note, delete)) done() }
    }

    fun loadAccounts() {
        viewModelScope.launch {
            accountOptions.value =
                withContext(Dispatchers.IO) {
                    runCatching { device.accounts() }.getOrDefault(AccountOptions())
                }
        }
    }

    fun add(
        person: Person,
        photo: ByteArray? = null,
        beside: Beside = Beside(),
        target: ContactTarget = ContactTarget.Chirl,
        rememberTarget: Boolean = false,
        done: (Person) -> Unit,
    ) {
        viewModelScope.launch {
            val saved = profile.add(person, photo, target) ?: return@launch
            if (rememberTarget) profile.change { it.copy(saveAccount = target.prefKey()) }
            if (beside.line.isNotEmpty())
                profile.change { it.copy(callLines = it.callLines + saved.numbers.map { n -> addressKey(n) to beside.line }) }
            if (beside.note.isNotEmpty()) {
                val note = Note(java.util.UUID.randomUUID().toString(), saved.id, beside.note, System.currentTimeMillis())
                // The contact is saved. Its note must not be lost in silence.
                if (!profile.saveNote(note, false)) notices.fail("The contact is saved, but its note is not.")
            }
            done(saved)
        }
    }

    fun addAll(
        people: List<Person>,
        photos: Map<String, ByteArray>,
        target: ContactTarget = ContactTarget.Chirl,
        done: (List<Person>) -> Unit,
    ) {
        viewModelScope.launch {
            val saved = profile.addAll(people, photos, target) ?: return@launch
            profile.change { it.copy(saveAccount = target.prefKey()) }
            done(saved)
        }
    }

    /** Moves one Chirl-only contact to a synced or device account without leaving a duplicate. */
    fun moveToAccount(person: Person, target: ContactTarget, done: (Person) -> Unit) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            val photo = person.photo?.let { withContext(Dispatchers.IO) { readPhoto(context, it) } }
            val moved = profile.moveToTarget(person, photo, target, repos.reminders::move) ?: return@launch
            profile.change { it.copy(saveAccount = target.prefKey()) }
            notices.tell("Moved to ${target.title()}")
            done(moved)
        }
    }

    /** Moves multiple Chirl-only contacts to a synced or device account. */
    fun moveAllToAccount(people: List<Person>, target: ContactTarget, done: () -> Unit = {}) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            var moved = 0
            for (person in people) {
                val photo = person.photo?.let { withContext(Dispatchers.IO) { readPhoto(context, it) } }
                if (profile.moveToTarget(person, photo, target, repos.reminders::move) != null) moved++
            }
            if (moved > 0) profile.change { it.copy(saveAccount = target.prefKey()) }
            when {
                moved == 0 -> notices.fail("Couldn’t move contacts. Try again.")
                moved == people.size ->
                    notices.tell(
                        if (moved == 1) "Moved 1 contact to ${target.title()}"
                        else "Moved $moved contacts to ${target.title()}"
                    )
                else -> notices.fail("Moved $moved of ${people.size} contacts to ${target.title()}")
            }
            done()
        }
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
        viewModelScope.launch {
            if (!attempt { profile.move(from, to, repos.reminders::move) }) notices.fail("Couldn’t move these notes. Try again.")
        }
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

    private companion object {
        /** Ten minutes away and Chirl reads everything again, in case a change was missed. */
        const val STALE = 10 * 60 * 1000L
        const val DRAFTS_SETTLE = 400L
        const val SHARED_TEXT = "shared.text"
        const val SHARED_FILES = "shared.files"
        const val WAITING_FILES = "waiting-files"
        const val GONE_OUT = "This text has already gone out"
    }
}
