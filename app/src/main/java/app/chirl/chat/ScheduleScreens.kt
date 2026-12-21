package app.chirl.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.reminders.ReliabilityNotice
import app.chirl.reminders.When
import app.chirl.reminders.WhenPicker
import app.chirl.reminders.momentLabel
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
        AlertDialog(
            onDismissRequest = {
                dialog = ""
                guard.stay()
            },
            title = { Text(if (dialog == "Discard") "Discard changes?" else "Cancel this text?") },
            text =
                if (dialog == "Discard") null
                else ({ Text("It won’t be sent. The words are deleted too.") }),
            confirmButton = {
                TextButton({
                    val discard = dialog == "Discard"
                    dialog = ""
                    if (discard) back() else model.cancelPlanned(existing!!.id) { back() }
                }) {
                    Text(if (dialog == "Discard") "Discard" else "Cancel text")
                }
            },
            dismissButton = {
                TextButton({
                    dialog = ""
                    guard.stay()
                }) {
                    Text(if (dialog == "Discard") "Keep editing" else "Keep it")
                }
            },
        )
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PersonLine(
                        person ?: Person("", number, number, hue = 3),
                        "SMS / " + (lines.find { it.id == line }?.label ?: "Choose a SIM"),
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
                shape = RoundedCornerShape(16.dp),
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
        if (existing != null)
            TextButton({
                // Cancelling can be undone, so it happens at once with Undo.
                val before = existing ?: return@TextButton
                model.cancelPlanned(before.id) {
                    back()
                    model.notices.offer("Scheduled text cancelled", "Undo") { model.plan(before, clearDraft = false) {} }
                }
            }, Modifier.align(Alignment.CenterHorizontally)) {
                Text("Cancel this text", color = MaterialTheme.colorScheme.error)
            }
        SpringButton(
            {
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
                    model.plan(plan, clearDraft = existing == null) { done ->
                        busy = false
                        if (done) back() else problem = "Couldn’t save this text. Try again."
                    }
                }
            },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
            enabled = !busy,
        ) {
            Icon(Icons.AutoMirrored.Outlined.Send, null)
            Spacer(Modifier.width(8.dp))
            Text(if (existing == null) "Schedule SMS" else "Save changes")
        }
    }
}

@Composable
internal fun ScheduledList(state: AppState, go: (Screen) -> Unit, retry: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    if (choosing)
        PersonPicker(state, "Schedule a text to", { choosing = false }) { _, number ->
            choosing = false
            go(Screen(Page.Schedule, number))
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ListWithAction("Schedule", Icons.Outlined.Schedule, { choosing = true }) { room ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = room,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (state.planned) {
                    Content.Loading -> item { Loading() }
                    Content.Retry -> item { Failed("Couldn’t read your scheduled texts", retry) }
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
                for ((title, group) in listOf("Needs you" to waiting, "Coming up" to coming)) {
                    if (group.isEmpty()) continue
                    item(key = title) { Heading(title) }
                    items(group, key = { it.id }) { plan ->
                        Group { PlannedRow(plan, state) { go(editPlanned(plan)) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlannedRow(plan: Planned, state: AppState, open: () -> Unit) {
    val context = LocalContext.current
    val held = plan.hold != Hold.None
    Row(
        Modifier.fillMaxWidth().clickableRow(open).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val person = state.owner(plan.number)
        Face(person)
        Column(Modifier.weight(1f)) {
            Text(
                person?.name ?: plan.number,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            )
            Text(
                plan.body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (held) plan.hold.why else momentLabel(context, plan.at),
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (held) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Shown above the composer, so a scheduled text is not written twice. */
@Composable
internal fun PlannedHint(plans: List<Planned>, go: (Screen) -> Unit) {
    val first = plans.firstOrNull() ?: return
    val context = LocalContext.current
    TextButton({
        go(if (plans.size == 1) editPlanned(first) else Screen(Page.Scheduled))
    }) {
        Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                plans.any { it.hold != Hold.None } -> "A scheduled text needs you"
                plans.size == 1 -> "Scheduled: " + momentLabel(context, first.at)
                else -> "${plans.size} scheduled texts"
            }
        )
    }
}
