package app.chirl.chat

import app.chirl.look.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.reminders.ReliabilityNotice
import app.chirl.reminders.When
import app.chirl.reminders.WhenPicker
import app.chirl.reminders.rememberWhen
import app.chirl.reminders.tomorrow
import app.chirl.sms.Hold
import app.chirl.sms.LineChoice
import app.chirl.sms.Planned
import app.chirl.sms.smsLine
import app.chirl.sms.smsLines
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

internal val AppState.scheduled
    get() = (planned as? Content.Ready)?.value.orEmpty()

internal fun editPlanned(plan: Planned) = Screen(Page.Schedule, plan.number, "edit:" + plan.id)

/** [Screen.id] is the number. [Screen.item] is "edit:ID" for a text that is already scheduled. */
@Composable
internal fun ScheduleScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    if (state.planned == Content.Loading) {
        Loading()
        return
    }
    val context = LocalContext.current
    val number = route.id.orEmpty()
    val key = route.item?.removePrefix("edit:")
    val existing = remember { state.scheduled.find { it.id == key } }
    if (key != null && existing == null) {
        EmptyState(Art.Post, "This text is no longer scheduled")
        return
    }
    val person = state.owner(number)
    val original = remember { existing?.body ?: model.draft(number) }
    var text by rememberSaveable { mutableStateOf(original) }
    val start = remember {
        existing?.takeIf { it.at > System.currentTimeMillis() }
            ?.let { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDateTime() }
    }
    val chosen = rememberWhen { if (start != null) When(start) else When(tomorrow(), preset = "Tomorrow") }
    val lines = remember { smsLines(context) }
    val saved = existing?.line ?: state.prefs?.lines?.get(addressKey(number))
    var line by rememberSaveable {
        mutableStateOf((smsLine(context, saved) as? LineChoice.Ready)?.id)
    }
    var choosing by remember { mutableStateOf(false) }
    var empty by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // A new text counts as changed once its words or its time change.
    val dirty = text != original || chosen.time != start
    val guard = LocalLeaveGuard.current
    UnsavedEdits(dirty) { dialog = "Discard" }
    if (dialog.isNotEmpty())
        ChirlDialog(
            "Discard changes?",
            "Discard",
            "Keep editing",
            danger = true,
            cancel = {
                dialog = ""
                guard.stay()
            },
        ) {
            dialog = ""
            back()
        }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PersonLine(
                        person ?: Person("", number, number, hue = 3),
                        lines.find { it.id == line }?.label?.let { "On $it" } ?: "Choose a SIM",
                    )
                }
                if (lines.size > 1 || line == null)
                    Box {
                        TextButton({ choosing = true }, enabled = lines.isNotEmpty()) {
                            Text(if (lines.isEmpty()) "No SIM" else "Change SIM")
                        }
                        DropdownMenu(choosing, { choosing = false }) {
                            lines.forEach {
                                DropdownMenuItem(
                                    { Text(it.label) },
                                    {
                                        line = it.id
                                        choosing = false
                                    },
                                )
                            }
                        }
                    }
            }
            if (existing != null && existing.hold != Hold.None)
                Text(existing.hold.why, color = MaterialTheme.colorScheme.error)
            val parts =
                remember(text) {
                    if (text.isEmpty()) 0
                    else android.telephony.SmsMessage.calculateLength(text, false)[0]
                }
            OutlinedTextField(
                text,
                {
                    text = it
                    empty = false
                },
                Modifier.fillMaxWidth(),
                label = { Text("Message") },
                minLines = 3,
                maxLines = 8,
                isError = empty,
                supportingText = {
                    Text(
                        when {
                            empty -> "Write a message"
                            parts > 1 -> "${text.length} characters, sends as $parts texts"
                            else -> "${text.length} characters"
                        }
                    )
                },
                shape = Corners.button(56.dp),
            )
            WhenPicker(chosen, "Send at")
            ReliabilityNotice(
                state,
                go,
                quiet = "Chirl can’t tell you when a scheduled text needs you.",
                late = "This text may go out late",
            )
            Text(
                "If the phone is off at that time, Chirl asks you before sending late.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        BigButton(
            if (existing == null) "Schedule" else "Save changes",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            enabled = !busy,
            icon = Glyph.Clock,
        ) {
                empty = text.isBlank()
                val sim = line
                problem = if (sim == null) "Choose a SIM first." else null
                if (chosen.ready() && !empty && sim != null) {
                    busy = true
                    val plan =
                        Planned(
                            existing?.id ?: UUID.randomUUID().toString(),
                            number,
                            text.trim(),
                            chosen.epoch,
                            sim,
                        )
                    val finish = { done: Boolean ->
                        busy = false
                        if (done) back() else problem = "Couldn’t save this text. Try again."
                    }
                    if (existing == null) model.plan(plan, clearDraft = true, finish)
                    else model.editPlanned(plan, finish)
                }
        }
        if (existing != null)
            // Cancelling can be undone, so it happens at once with Undo.
            QuietButton("Cancel this text", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), ink = MaterialTheme.colorScheme.error) {
                model.cancelPlanned(existing, back)
            }
    }
}

@Composable
internal fun ScheduledList(state: AppState, go: (Screen) -> Unit, model: ConnectModel) {
    var choosing by remember { mutableStateOf(false) }
    if (choosing)
        PersonPicker(state, "Schedule a text to", { choosing = false }) { _, number ->
            choosing = false
            go(Screen(Page.Schedule, number))
        }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 112.dp)) {
            when (state.planned) {
                Content.Loading -> item { Loading() }
                Content.Retry -> item { Failed("Couldn’t read your scheduled texts", model::retry) }
                else ->
                    if (state.scheduled.isEmpty())
                        item {
                            EmptyState(
                                Art.Post,
                                "No scheduled texts",
                                "Write a text now and choose when it goes out.",
                            )
                        }
            }
            val (waiting, coming) = state.scheduled.partition { it.hold != Hold.None }
            // One that missed its time comes first, with everything to do about it beside it.
            if (waiting.isNotEmpty()) item(key = "needs") { SectionHead("Needs you") }
            items(waiting, key = { it.id }) { plan -> HeldRow(plan, state, model, go) }
            if (coming.isNotEmpty()) item(key = "coming") { SectionHead("Coming up") }
            items(coming, key = { it.id }) { plan ->
                val at = dayOf(plan.at)
                PlannedLine(plan, state, listOf(nextDay(at), localTime(plan.at)).joinToString(", "), { Onward() }) { go(editPlanned(plan)) }
            }
            if (state.scheduled.isNotEmpty())
                item(key = "how") { Footnote("Your phone must be on. If it was off, Chirl asks before it sends late.") }
        }
        PlusButton("Schedule a text", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { choosing = true }
    }
}

@Composable
private fun AppState.plannedTo(plan: Planned) =
    app.chirl.sms.groupMembers(plan.number)?.let { groupName(it) } ?: owner(plan.number)?.first ?: app.chirl.phone.displayNumber(plan.number)

/** The words as you wrote them, then to whom and when. */
@Composable
private fun PlannedLine(plan: Planned, state: AppState, detail: String, trail: (@Composable () -> Unit)?, open: () -> Unit) {
    val alone = plan.hold == Hold.None
    ChirlRow(
        AnnotatedString("“${plan.body}”"),
        detail = AnnotatedString(if (alone) detail + ", to " + state.plannedTo(plan) else detail),
        lead = { Face(state.owner(plan.number), 48.dp, number = plan.number) },
        trail = trail,
        lines = 3,
        click = open,
    )
}

/** Why it waits, in the past, with the time it missed. */
private fun Planned.missed(): String {
    val then = localTime(at)
    return when (hold) {
        Hold.None -> ""
        Hold.Late -> "Your phone was off at $then"
        Hold.Line -> "Its SIM was missing at $then"
        Hold.App -> "Chirl was not your SMS app at $then"
        Hold.Failed -> "It couldn’t be sent at $then"
        Hold.Unsure -> "It may have gone out. Look at the chat first"
        Hold.Restored -> "It came from a backup. Check it before it goes out"
    }
}

@Composable
private fun HeldRow(plan: Planned, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val edit = { go(editPlanned(plan)) }
    Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        PlannedLine(plan, state, "To ${state.plannedTo(plan)}. ${plan.missed()}", null, edit)
        val first =
            when (plan.hold) {
                // It may be with them already, so sending again needs a look first.
                Hold.Unsure -> Part("Open chat", Glyph.Message) { go(Screen(Page.Chat, plan.number)) }
                Hold.Line -> Part("Choose SIM", Glyph.Sim, tap = edit)
                Hold.App -> Part("Set up", Glyph.Message) { go(Screen(Page.Setup)) }
                else -> Part("Send now", Glyph.Send) { model.sendPlanned(plan) }
            }
        RowActions(
            listOf(
                first,
                Part("New time", Glyph.Clock, tap = edit),
                Part("Cancel", Glyph.Close, says = "Cancel this text") { model.cancelPlanned(plan) {} },
            )
        )
    }
}

/** Shown above the message box, so a scheduled text is not written twice. */
@Composable
internal fun PlannedHint(plans: List<Planned>, go: (Screen) -> Unit) {
    val first = plans.firstOrNull() ?: return
    val held = plans.any { it.hold != Hold.None }
    val day = nextInline(dayOf(first.at))
    NextStrip(
        if (held) Glyph.Warn else Glyph.Clock,
        when {
            held -> "A scheduled text needs you"
            plans.size == 1 -> "“${first.body}”"
            else -> "${plans.size} scheduled texts"
        },
        if (held) "" else if (plans.size == 1) ", $day ${localTime(first.at)}" else ", next $day",
        quiet = true,
    ) {
        go(if (plans.size == 1 && !held) editPlanned(first) else Screen(Page.Scheduled))
    }
}
