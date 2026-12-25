package app.chirl.phone

import app.chirl.look.*
import androidx.compose.ui.focus.onFocusChanged
import android.telecom.PhoneAccountHandle
import android.telecom.DisconnectCause
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import android.provider.CallLog.Calls
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.reminders.LocalReminders
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Outlives the call screen, which closes as soon as a choice is made. */
private val saving = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** [after] runs on the main thread once it is saved. */
internal fun save(context: Context, done: String?, after: () -> Unit = {}, work: suspend (Context) -> Unit) {
    val app = context.applicationContext
    saving.launch {
        val worked = runCatching { work(app) }.isSuccess
        val says = if (worked) done else "Couldn’t save this"
        withContext(Dispatchers.Main) {
            if (says != null) Toast.makeText(app, says, Toast.LENGTH_LONG).show()
            if (worked) after()
        }
    }
}

internal fun remind(context: Context, text: String, person: Person?, number: String, at: LocalDateTime) =
    save(context, "Chirl will remind you " + nextInline(at.toLocalDate()) + " at " + localTime(at.millis())) {
        LocalReminders(it)
            .put(
                Reminder(
                    UUID.randomUUID().toString(), text, at.millis(),
                    personId = person?.id.orEmpty(), number = number, kind = ReminderKind.Call,
                )
            )
    }

/** Soon, later, and once the day's work is over. Late in the day, that is the next morning. */
internal fun remindTimes(now: LocalDateTime): List<Pair<String, LocalDateTime>> {
    val evening = now.toLocalDate().atTime(18, 0)
    return listOf(
        "In 10 min" to now.plusMinutes(10),
        "In 1 hour" to now.plusHours(1),
        if (now.plusHours(1) < evening) "At 18:00" to evening else "Tomorrow" to now.toLocalDate().plusDays(1).atTime(9, 0),
    )
}

/** [remindTimes] for now, also when the page stays open for a while. */
@Composable
internal fun rememberRemindTimes(): List<Pair<String, LocalDateTime>> =
    produceState(remindTimes(LocalDateTime.now())) {
            while (true) {
                delay(15_000)
                value = remindTimes(LocalDateTime.now())
            }
        }
        .value

@Composable
private fun RemindTimes(choose: (LocalDateTime) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val times = rememberRemindTimes()
    Joined(
        times.map { (label, at) -> Part(label, says = if (label == "Tomorrow") "Tomorrow at 09:00" else label) { choose(at) } },
        quiet = colors.tertiaryContainer,
        ink = colors.onTertiaryContainer,
        main = -1,
        height = 56.dp,
    )
}

private val REPLIES = listOf("Can’t talk now. What’s up?", "I’ll call you back soon", "On my way")

/** Declines with words, or with a promise to yourself. Closing it keeps the phone ringing. */
@Composable
internal fun ReplySheet(who: Person?, name: String, number: String, close: () -> Unit, decline: (String?) -> Unit) {
    val context = LocalContext.current
    ChirlSheet(if (who == null) "Send a text and decline" else "Text ${shortName(name)} and decline", close, "One tap sends it and ends the ringing.") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            REPLIES.forEach { reply ->
                QuickRow(reply, Glyph.Send) { decline(reply) }
            }
        }
        var own by remember { mutableStateOf("") }
        OutlinedTextField(
            own,
            { own = it.take(300) },
            Modifier.fillMaxWidth().heightIn(min = 60.dp),
            placeholder = { Text("Write your own") },
            shape = Corners.Write,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
            trailingIcon =
                if (own.isBlank()) null
                else ({ SpringIconButton({ decline(own.trim()) }) { Icon(Glyph.Send, "Decline and send") } }),
        )
        if (number.isNotBlank()) {
            SectionHead("Decline, no text, and remind me")
            RemindTimes {
                remind(context, "Call ${shortName(name)} back", who, number, it)
                decline(null)
            }
        }
    }
}

/** What is left of a call when it is over. [seconds] is 0 when nobody answered. */
internal class Ended(
    val name: String,
    val person: Person?,
    val number: String,
    val line: String?,
    val seconds: Long,
    val account: PhoneAccountHandle? = null,
    /** Why it did not connect, or null when there is nothing to add. */
    val why: String? = null,
    /** When they answered, which is where the call note begins. */
    val started: Long = 0,
)

/** Says what went wrong, and nothing about a call that simply ended. */
internal fun endWords(cause: DisconnectCause?): String? =
    when (cause?.code) {
        DisconnectCause.BUSY -> "The line is busy"
        DisconnectCause.ERROR,
        DisconnectCause.RESTRICTED,
        DisconnectCause.CONNECTION_MANAGER_NOT_SUPPORTED ->
            listOfNotNull(cause.description, cause.label).map { it.toString().trim() }.firstOrNull { it.isNotEmpty() }
                ?: "The call couldn’t connect"
        else -> null
    }

/**
 * A finished talk stays for a moment, while what was said is still fresh. It closes by itself when
 * nobody touches it. A call that never connected, or one on a locked phone, only says that it ended.
 */
@Composable
internal fun CallEnded(call: Ended, unlocked: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val full = call.seconds > 0 && call.number.isNotBlank() && unlocked
    var touched by remember { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    // Not in saved state, because Android writes that to disk.
    var note by remember { mutableStateOf("") }
    LaunchedEffect(touched, full) {
        if (touched) return@LaunchedEffect
        delay(if (full) 20_000 else if (call.why != null) 4_000 else 1_200)
        close()
    }
    // Kept however the page closes, also when the next call takes its place.
    val written by rememberUpdatedState(note.trim())
    DisposableEffect(Unit) {
        onDispose {
            val text = written
            if (text.isNotEmpty() && call.person != null)
                save(context, null, { noteChanges++ }) {
                    deviceRepositories(it).notes.put(Note(UUID.randomUUID().toString(), call.person.id, text, System.currentTimeMillis()))
                }
        }
    }
    val short = if (call.person == null) displayNumber(call.name) else shortName(call.name)
    val about = call.person?.id.orEmpty()
    val notes = callNotes(if (full) about else "", call.started)
    val lines = notesOf(notes, about, call.started, call.started + call.seconds * 1000)
    val offer = rememberOffer(notes, about)
    fun keep() {
        val person = call.person ?: return
        val line = NoteDraft().apply { text = note }.note(person.id) ?: return
        note = ""
        save(context, null, { noteChanges++ }) { deviceRepositories(it).notes.put(line) }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(
            Modifier.windowInsetsPadding(callInsets.union(WindowInsets.ime)).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Row(
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 18.dp),
                    Arrangement.spacedBy(14.dp),
                    Alignment.CenterVertically,
                ) {
                    Portrait(call.person, 72.dp, false)
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        Text(
                            if (call.person == null) displayNumber(call.name) else call.name,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            if (call.seconds > 0) talkWords(Calls.INCOMING_TYPE, call.seconds) else call.why ?: "Call ended",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                if (full) {
                    if (offer == null)
                        MenuRow(Glyph.Bell, "Remind me about $short", "Pick a time", warm = true) {
                            touched = true
                            reminding = true
                        }
                    else {
                        SectionHead(if (offer.set) "Reminder set" else "Shall I remind you?")
                        MenuRow(if (offer.set) Glyph.Check else Glyph.Bell, offer.plan.text, "From your call note", warm = true)
                        if (!offer.set)
                            RowActions(
                                listOf(
                                    Part(offer.plan.label(), Glyph.Bell) {
                                        touched = true
                                        remind(context, offer.plan.text, call.person, call.number, offer.plan.time())
                                    },
                                    Part("Pick a time", Glyph.Clock) {
                                        touched = true
                                        reminding = true
                                    },
                                )
                            )
                    }
                    if (call.person != null) {
                        SectionHead("Call note")
                        NoteLines(lines)
                        LineBox(
                            note,
                            {
                                note = it
                                touched = true
                            },
                            // Someone who thinks before the first word must not lose the page.
                            Modifier.padding(top = 8.dp).onFocusChanged { if (it.isFocused) touched = true },
                            ::keep,
                        )
                    }
                }
            }
            if (full)
                Column(Modifier.widthIn(max = 520.dp).padding(bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
                    Joined(
                        listOf(
                            Part("Call again", Glyph.Phone) {
                                // From the same SIM as the call that ended.
                                if (placeVoiceCall(context, call.number, call.account?.takeIf { it in accounts(context) })) close()
                            },
                            Part("Message", Glyph.Message) {
                                openChat(context, call.number)
                                close()
                            },
                        ),
                        main = -1,
                    )
                    BigButton("Done", tap = close)
                }
        }
    }
    if (reminding)
        RemindSheet("Remind me about $short", offer?.plan?.time() ?: LocalDateTime.now().plusHours(1), { reminding = false }) {
            remind(context, offer?.plan?.text ?: note.trim().ifEmpty { "Follow up with $short" }, call.person, call.number, it)
            reminding = false
        }
}

/** One line to add. Its tail points at Send, which keeps the line. */
@Composable
private fun LineBox(text: String, change: (String) -> Unit, modifier: Modifier, keep: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val clear = androidx.compose.ui.graphics.Color.Transparent
    TextField(
        text,
        change,
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        placeholder = { Text("Add before you forget") },
        shape = Corners.Write,
        maxLines = 4,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        trailingIcon = {
            IconButton(keep, enabled = text.isNotBlank()) { Icon(Glyph.Send, "Save the line") }
        },
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainer,
                unfocusedContainerColor = colors.surfaceContainer,
                focusedIndicatorColor = clear,
                unfocusedIndicatorColor = clear,
                focusedTrailingIconColor = colors.primary,
                unfocusedTrailingIconColor = colors.primary,
            ),
    )
}
