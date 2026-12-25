package app.chirl

import app.chirl.look.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.reminders.editReminder
import app.chirl.smart.CallPlan
import app.chirl.smart.findNotes
import app.chirl.smart.fromCall
import app.chirl.smart.notePlan
import app.chirl.smart.notesByTime
import app.chirl.smart.reminderOf
import app.chirl.smart.rewritten
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal val AppState.allNotes
    get() = (notes as? Content.Ready)?.value.orEmpty()

/** Opens a note, whoever it is about. */
internal fun noteScreen(note: Note) = Screen(Page.Note, note.personId.ifEmpty { null }, note.id)

/** "Saturday, 09:00", for the middle of a sentence. */
internal fun CallPlan.moment(): String = nextInline(dayOf(remind)) + ", " + localTime(remind)

/** Who a note is about: their face, or a plain tile for a note about nobody. */
@Composable
internal fun NoteFace(note: Note, person: Person?, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val colors = MaterialTheme.colorScheme
    if (note.personId.isNotEmpty()) Face(person, size)
    else
        Surface(Modifier.size(size), shape = Corners.button(size), color = colors.surfaceContainer, contentColor = colors.onSurfaceVariant) {
            Box(contentAlignment = Alignment.Center) { Icon(Glyph.Note, null, Modifier.size(size / 2)) }
        }
}

/** Every note, the newest first. */
@Composable
internal fun NotesScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf(false) }
    val all = state.allNotes
    PageHead(
        detail = "Only you see these",
        end =
            if (all.isEmpty() || searching) null
            else ({ SpringIconButton({ searching = true }) { Icon(Glyph.Search, "Search notes") } }),
    )
    fun stop() {
        searching = false
        query = ""
    }
    BackHandler(searching) { stop() }
    if (asking)
        WhoSheet(state, "Who is it about?", { asking = false }, nobody = "Nobody, just a note") { person ->
            asking = false
            go(Screen(Page.Note, person?.id))
        }
    val today = LocalDate.now()
    val people = state.directory
    val groups = remember(state.notes, state.people, query, today) {
        notesByTime(findNotes(all, query) { people.person(it)?.name }, today, ZoneId.systemDefault())
    }
    val called = remember(state.calls, state.people) { state.events.filter { it.id.startsWith("call-") }.groupBy { it.personId } }
    ListWithPlus("New note", { asking = true }, Modifier.padding(horizontal = 16.dp)) { room ->
        when {
            state.notes == Content.Loading -> Loading()
            state.notes == Content.Retry -> Failed("Your notes couldn’t be opened", model::retry)
            all.isEmpty() ->
                QuietPage(Glyph.Note, "No notes yet", "Write down what you want to remember about someone, or just for yourself.", Modifier.padding(room))
            else ->
                Column {
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        SearchField(query, { query = it }, "Words or a name", Modifier.fillMaxWidth().padding(top = 6.dp).focusRequester(focus))
                    }
                    LazyColumn(Modifier.weight(1f), contentPadding = room) {
                        if (groups.isEmpty()) item { Footnote("No notes with these words.") }
                        groups.forEach { (title, notes) ->
                            item(key = title) { SectionHead(title, Modifier.padding(top = 6.dp)) }
                            items(notes, key = { it.id }) { note ->
                                val person = people.person(note.personId)
                                val call = remember(note, called) { note.personId.isNotEmpty() && fromCall(note, called[note.personId].orEmpty()) }
                                Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) {
                                    WordsRow(
                                        note.text.replace(Regex("\\s+"), " "),
                                        noteDetail(note, person, call, today),
                                        { NoteFace(note, person) },
                                    ) { go(noteScreen(note)) }
                                }
                            }
                        }
                    }
                }
        }
    }
}

/** "Priya, 12 December", or "Akash, from your call". Today is already said above the row. */
private fun noteDetail(note: Note, person: Person?, call: Boolean, today: LocalDate): String {
    val day = dayOf(note.timestamp)
    return listOfNotNull(
        person?.let { app.chirl.phone.shortName(it.name) } ?: if (note.personId.isNotEmpty()) "No longer in contacts" else null,
        "from your call".takeIf { call },
        // Very old notes have no date.
        if (note.timestamp == 0L || day == today) null else shortDay(day),
    )
        .joinToString(", ")
        .replaceFirstChar(Char::uppercase)
}

/**
 * One note. It saves by itself, so there is no button for that and nothing to lose on the way out.
 * [Screen.id] is the person, or null for a note about nobody. [Screen.item] is a note that exists.
 */
@Composable
fun NoteScreen(route: Screen, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
    // A sync can give the contact a new id while someone writes. The words must not go with the old one.
    val current = state.directory.person(route.id)
    var known by remember { mutableStateOf(current) }
    if (current != null) known = current
    val person = known?.let { old -> current ?: old.numbers.firstNotNullOfOrNull(state.directory::owner) ?: old }
    // One id for this page, so a new note stays the same one after the app was closed.
    val fresh = rememberSaveable { UUID.randomUUID().toString() }
    val begun = rememberSaveable { System.currentTimeMillis() }
    val id = route.item ?: fresh
    val stored = state.allNotes.find { it.id == id }
    // A deleted note stays on screen for the moment it takes to go back.
    var last by remember { mutableStateOf(stored) }
    if (stored != null) last = stored
    val note = stored ?: last ?: Note(id, person?.id.orEmpty(), "", begun)
    if (route.item != null && last == null || !route.id.isNullOrEmpty() && person == null && route.item == null) {
        when {
            state.notes == Content.Loading || state.people == Content.Loading -> Loading()
            state.notes == Content.Retry -> Failed("Your notes couldn’t be opened", model::retry)
            route.item != null -> CenterMessage("This note was deleted.", model::retry)
            else -> CenterMessage("This contact is no longer on your phone.", model::retry)
        }
        return
    }
    NotePage(note, stored != null, person, state, model, go, back)
}

@Composable
private fun NotePage(note: Note, kept: Boolean, person: Person?, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(note.text) }
    // The words from when the page opened. Undo swaps them with the ones on screen.
    var opened by rememberSaveable { mutableStateOf(note.text) }
    var said by rememberSaveable { mutableLongStateOf(note.said) }
    var changed by rememberSaveable { mutableStateOf(false) }
    val before = note.copy(text = opened, said = said)
    val waiting by model.noteWaiting.collectAsStateWithLifecycle()
    val failed by model.noteFailed.collectAsStateWithLifecycle()
    val unsaved = waiting[note.id] != null
    val now = System.currentTimeMillis()
    /** The note with the words on screen, as it is being saved. */
    val live = remember(text, opened, note.personId, note.timestamp) { before.rewritten(text, now) }
    fun change(next: String) {
        text = next
        changed = true
        model.writeNote(before, next)
    }
    // Closing the app gives it a moment more, which is enough for the last letters.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.keepNotes() }
    val empty = text.isBlank()
    fun drop() = model.dropNote(if (empty) before else before.copy(text = text), back)
    // Emptied on purpose, so going back deletes it. The notice still offers it back.
    BackHandler(empty && kept) { drop() }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val guard = LocalLeaveGuard.current
    UnsavedEdits(failed && unsaved) { leaving = true }
    if (leaving)
        ChirlDialog(
            "Leave without saving?",
            "Leave",
            "Stay",
            danger = true,
            cancel = {
                leaving = false
                guard.stay()
            },
            text = { Text("Your phone would not save this note.") },
        ) {
            leaving = false
            back()
        }
    PageHead(
        title = person?.name ?: if (note.personId.isEmpty()) "Just a note" else "No longer in contacts",
        detail =
            when {
                failed && unsaved -> "Not saved"
                empty && kept -> "An empty note is deleted"
                // Only what is on the phone is called saved.
                unsaved -> "Saving"
                // With Undo beside it there is no room for more.
                opened != text && opened.isNotBlank() -> "Saved"
                kept || changed && !empty -> "Saved. Only you see this."
                else -> "Only you see this"
            },
        lead = { NoteFace(note, person) },
        end = {
            if (opened != text && opened.isNotBlank())
                SpringIconButton({
                    val (words, since) = text to live.said
                    change(opened)
                    if (words.isNotBlank()) {
                        opened = words
                        said = since
                    }
                }) {
                    Icon(Glyph.Restore, "Undo, bring back the words from before")
                }
            if (kept) SpringIconButton(::drop) { Icon(Glyph.Bin, "Delete this note") }
        },
    )
    val focus = remember { FocusRequester() }
    var greeted by rememberSaveable { mutableStateOf(kept) }
    LaunchedEffect(Unit) {
        if (greeted) return@LaunchedEffect
        greeted = true
        focus.requestFocus()
    }
    val zone = ZoneId.systemDefault()
    val found = remember(live) { notePlan(live, now, zone) }
    val set = remember(found, state.reminders) { found?.let { reminderOf(live, it.plan, (state.reminders as? Content.Ready)?.value.orEmpty(), zone) } }
    Column(
        Modifier.fillMaxSize()
            // The empty part of the page is paper too.
            .pointerInput(Unit) { detectTapGestures { focus.requestFocus() } }
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 32.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Paper(
            text,
            ::change,
            Modifier.focusRequester(focus),
            mark = found?.mark,
            hint = "Write a note",
        )
        if (failed && unsaved)
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
                Text("Couldn’t save this note. Your words are still here.", color = MaterialTheme.colorScheme.error)
                QuietButton("Try again") { model.keepNotes() }
            }
        // The page it opens reads the note, so the last letters go first.
        fun remind() = model.keepNotes { if (it) go(Screen(Page.Reminder, note.personId.ifEmpty { null }, "note:" + note.id)) }
        when {
            empty -> Unit
            set != null && set.pending -> QuietButton("Reminder set, " + nextInline(dayOf(set.dueAt)) + ", " + localTime(set.dueAt), icon = Glyph.Check) { go(editReminder(set)) }
            found != null && set == null -> QuietButton("Remind me " + found.plan.on(), icon = Glyph.Bell) { remind() }
            else -> QuietButton("Remind me", icon = Glyph.Bell, says = "Remind me about this note") { remind() }
        }
    }
}

/** "on Saturday, 09:00", but "tomorrow, 09:00". */
private fun CallPlan.on(): String = moment().let { if (it.startsWith("today") || it.startsWith("tomorrow")) it else "on $it" }
