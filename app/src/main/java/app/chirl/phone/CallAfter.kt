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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

internal fun save(context: Context, done: String?, work: suspend (Context) -> Unit) {
    val app = context.applicationContext
    saving.launch {
        val worked = runCatching { work(app) }.isSuccess
        val says = if (worked) done else "Couldn’t save this"
        if (says != null) withContext(Dispatchers.Main) { Toast.makeText(app, says, Toast.LENGTH_LONG).show() }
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
    ChirlSheet("Decline and send", close) {
        Column {
            REPLIES.forEach { reply ->
                ChirlRow(AnnotatedString(reply), trail = { Icon(Glyph.Send, null, Modifier.size(24.dp)) }) { decline(reply) }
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
            SectionHead("Decline and remind me")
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
                save(context, null) {
                    deviceRepositories(it).notes.put(Note(UUID.randomUUID().toString(), call.person.id, text, System.currentTimeMillis()))
                }
        }
    }
    val short = shortName(call.name)
    CallPage(
        who = { CallWho(call.person, call.name, call.line?.let { "On $it" }) },
        body = {
            if (full)
                Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
                    if (call.person != null)
                        SpeakCard(
                            color = colors.tertiaryContainer,
                            ink = colors.onTertiaryContainer,
                            shape = Corners.SmallCard,
                            padding = PaddingValues(horizontal = 4.dp, vertical = 14.dp),
                            gap = 0.dp,
                        ) {
                            Text("Anything to remember?", Modifier.padding(horizontal = 14.dp), fontWeight = FontWeight.SemiBold)
                            TextField(
                                note,
                                {
                                    note = it
                                    touched = true
                                },
                                // Someone who thinks before the first word must not lose the page.
                                Modifier.fillMaxWidth().heightIn(min = 72.dp).onFocusChanged { if (it.isFocused) touched = true },
                                placeholder = { Text("Only you see this note", color = colors.onTertiaryContainer.copy(alpha = .75f)) },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                colors = bareField(colors.onTertiaryContainer),
                            )
                        }
                    Column {
                        MenuRow(Glyph.Bell, "Remind me about $short", "Pick a time") {
                            touched = true
                            reminding = true
                        }
                        MenuRow(Glyph.Message, "Send a text", "What you agreed, an address") {
                            openChat(context, call.number)
                            close()
                        }
                        MenuRow(Glyph.Phone, "Call again", call.line?.let { "On $it" } ?: displayNumber(call.number)) {
                            // From the same SIM, as the line below the words says.
                            if (placeVoiceCall(context, call.number, call.account?.takeIf { it in accounts(context) })) close()
                        }
                    }
                }
        },
        tray = {
            TrayTitle("Call ended", if (call.seconds > 0) "You talked for " + callTime(call.seconds) else call.why)
            if (full) TrayButton("Done", close)
        },
    )
    if (reminding)
        ChirlSheet("Remind me about $short", { reminding = false }) {
            RemindTimes {
                remind(context, note.trim().ifEmpty { "Follow up with $short" }, call.person, call.number, it)
                reminding = false
            }
        }
}

/** A field that is only its words, for a card that is already a box. */
@Composable
private fun bareField(ink: androidx.compose.ui.graphics.Color) =
    androidx.compose.ui.graphics.Color.Transparent.let {
        TextFieldDefaults.colors(
            focusedTextColor = ink,
            unfocusedTextColor = ink,
            cursorColor = ink,
            focusedContainerColor = it,
            unfocusedContainerColor = it,
            focusedIndicatorColor = it,
            unfocusedIndicatorColor = it,
        )
    }

/** The person above, what matters in the middle, the tray under the thumb. */
@Composable
internal fun CallPage(
    who: @Composable ColumnScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    tray: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.windowInsetsPadding(callInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                who()
                body()
            }
            CallCard(Modifier, insets = callInsets.union(WindowInsets.ime), content = tray)
        }
    }
}

@Composable
internal fun CallWho(person: Person?, name: String, under: String?) {
    Face(person, 76.dp, shape = if (person?.photo != null) androidx.compose.foundation.shape.CircleShape else null)
    CallName(if (person == null) displayNumber(name) else name, Modifier.padding(top = 12.dp))
    if (under != null)
        Text(under, fontSize = 16.sp, lineHeight = 25.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
