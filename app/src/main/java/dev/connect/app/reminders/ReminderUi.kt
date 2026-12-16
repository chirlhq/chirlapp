package dev.connect.app.reminders

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.chat.scheduled
import dev.connect.app.smart.show
import dev.connect.app.art.EmptyState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.launch

val AppState.pendingReminders
    get() = (reminders as? Content.Ready)?.value.orEmpty().filter { it.pending }

fun birthdayReminder(state: AppState, person: Person) =
    state.pendingReminders.find { it.kind == ReminderKind.Birthday && it.personId == person.id }

fun editReminder(reminder: Reminder) =
    Screen(Page.Reminder, reminder.personId.ifEmpty { reminder.number }, "edit:" + reminder.id)

fun dueLabel(context: Context, reminder: Reminder): String =
    momentLabel(context, reminder.dueAt) + if (reminder.yearly != null) " / Every year" else ""

/** Shows the most important thing that could stop a reminder or text going out on time. */
@Composable
internal fun ReliabilityNotice(
    state: AppState,
    go: (Screen) -> Unit,
    quiet: String = "Reminders will only appear in this list.",
    late: String = "Reminders may arrive late",
) {
    val context = LocalContext.current
    var exact by remember { mutableStateOf(context.canScheduleExactly()) }
    LifecycleResumeEffect(Unit) {
        exact = context.canScheduleExactly()
        onPauseOrDispose {}
    }
    when {
        state.grants[Access.Notifications] != Grant.Ready ->
            MenuRow(
                Icons.Outlined.NotificationsOff,
                "Notifications are off",
                quiet,
            ) {
                go(Screen(Page.Setup))
            }
        !exact && Build.VERSION.SDK_INT >= 31 ->
            MenuRow(
                Icons.Outlined.Schedule,
                late,
                "Allow alarms & reminders for exact timing.",
            ) {
                launchExternal(
                    context,
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        ("package:" + context.packageName).toUri(),
                    ),
                )
            }
    }
}

@Composable
fun RemindersScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun act(before: Reminder, message: String, change: suspend RemindersRepository.() -> Unit) {
        model.changeReminders(change) { saved ->
            scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                if (!saved) snackbars.showSnackbar("Couldn’t update this reminder.")
                else if (
                    snackbars.showSnackbar(message, "Undo", duration = SnackbarDuration.Long) ==
                        SnackbarResult.ActionPerformed
                )
                    model.changeReminders({ put(before) }) {}
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            ListWithAction("Reminder", Icons.Outlined.Add, { go(Screen(Page.Reminder)) }) { room ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = room,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { ReliabilityNotice(state, go) }
                val texts = state.scheduled
                if (texts.isNotEmpty())
                    item {
                        Group {
                            MenuRow(
                                Icons.Outlined.Schedule,
                                "Scheduled texts",
                                if (texts.any { it.hold != dev.connect.app.sms.Hold.None })
                                    "One of them needs you"
                                else if (texts.size == 1) "1 text" else "${texts.size} texts",
                            ) {
                                go(Screen(Page.Scheduled))
                            }
                        }
                    }
                when (state.reminders) {
                    Content.Loading -> item { CircularProgressIndicator() }
                    Content.Retry ->
                        item {
                            EmptyState(Art.Unplugged, "Couldn’t load reminders") {
                                SpringButton(model::refresh) { Text("Retry") }
                            }
                        }
                    else ->
                        if (state.pendingReminders.isEmpty())
                            item { EmptyState(Art.Bell, "No reminders yet") }
                }
                val now = System.currentTimeMillis()
                val (due, upcoming) = state.pendingReminders.partition { it.dueAt <= now }
                for ((title, group) in listOf("Due" to due, "Upcoming" to upcoming)) {
                    if (group.isEmpty()) continue
                    item(key = title) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                    }
                    items(group, key = { it.id }) { reminder ->
                        val still = state.prefs?.reducedMotion == true
                        // Closes the gap smoothly when a reminder is done, snoozed or cancelled.
                        Box(
                            if (still) Modifier
                            else Modifier.animateItem(tween(120), spring(.6f, 420f), tween(120))
                        ) {
                            Group {
                                ReminderRow(
                                    reminder,
                                    state,
                                    { go(editReminder(reminder)) },
                                    { act(reminder, "Marked done") { complete(reminder.id) } },
                                    { until ->
                                        act(reminder, "Snoozed") { snooze(reminder.id, until) }
                                    },
                                    { act(reminder, "Reminder cancelled") { delete(reminder.id) } },
                                )
                            }
                        }
                    }
                }
            }
            }
        }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
    }
}

@Composable
private fun ReminderRow(
    reminder: Reminder,
    state: AppState,
    edit: () -> Unit,
    done: () -> Unit,
    snooze: (Long) -> Unit,
    cancel: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val person = state.contacts.find { it.id == reminder.personId }
    Row(
        Modifier.padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (person != null)
                PersonLine(
                    person,
                    dueLabel(context, reminder),
                    title = reminder.text,
                    click = edit,
                )
            else MenuRow(Icons.Outlined.Notifications, reminder.text, dueLabel(context, reminder), edit)
        }
        SpringIconButton(done) {
            Icon(
                Icons.Outlined.CheckCircle,
                "Mark done: " + reminder.text,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Box {
            SpringIconButton({ menu = true }) {
                Icon(Icons.Outlined.MoreVert, "More for " + reminder.text)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    { Text("Snooze 1 hour") },
                    {
                        menu = false
                        snooze(System.currentTimeMillis() + HOUR)
                    },
                )
                DropdownMenuItem(
                    { Text("Snooze to tomorrow") },
                    {
                        menu = false
                        snooze(
                            LocalDate.now().plusDays(1).atTime(MORNING).epoch(ZoneId.systemDefault())
                        )
                    },
                )
                DropdownMenuItem(
                    { Text("Cancel reminder") },
                    {
                        menu = false
                        cancel()
                    },
                )
            }
        }
    }
}

/**
 * [Screen.id] is a person id or an unsaved number. [Screen.item] is the source: "birthday",
 * "note:ID", "call:ID" or "edit:ID".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderEditor(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    val source = route.item.orEmpty()
    val loading =
        state.reminders == Content.Loading ||
            (!route.id.isNullOrEmpty() && state.people == Content.Loading)
    if (loading) {
        CircularProgressIndicator(Modifier.padding(16.dp))
        return
    }
    val existing =
        source
            .takeIf { it.startsWith("edit:") }
            ?.let { key ->
                (state.reminders as? Content.Ready)?.value?.find {
                    it.id == key.removePrefix("edit:")
                }
            }
    if (source.startsWith("edit:") && existing == null) {
        Text("Reminder unavailable", Modifier.padding(16.dp))
        return
    }
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val person = state.contacts.find { it.id == route.id }
    val number = existing?.number ?: if (person == null) route.id.orEmpty() else ""
    val name = person?.name ?: number
    val kind =
        existing?.kind
            ?: when {
                source == "birthday" -> ReminderKind.Birthday
                source.startsWith("note:") -> ReminderKind.Note
                source.startsWith("call:") -> ReminderKind.Call
                source.startsWith("bill:") -> ReminderKind.Bill
                else -> ReminderKind.Personal
            }
    val bill =
        (existing?.sourceId ?: source.substringAfter(':', "")).let { key ->
            state.money.find { kind == ReminderKind.Bill && it.id == key }
        }
    // A plan from a summary: "plan:TIME:words". It is only filled in here and waits for Save.
    val plan = source.takeIf { it.startsWith("plan:") }?.removePrefix("plan:")
    val birthday = person?.birthday?.let { parseBirthday(it) }
    val initialText =
        existing?.text
            ?: when {
                kind == ReminderKind.Bill ->
                    if (bill?.money?.channel == dev.connect.app.smart.Channel.Card) "Pay card bill"
                    else "Pay " + (bill?.sender ?: "bill")
                plan != null -> plan.substringAfter(':')
                name.isEmpty() -> ""
                kind == ReminderKind.Birthday -> "Wish $name a happy birthday"
                kind == ReminderKind.Note -> "Follow up with $name"
                kind == ReminderKind.Call -> "Call $name back"
                else -> "Call $name"
            }
    val start = rememberSaveable {
        when {
            existing != null ->
                Instant.ofEpochMilli(existing.dueAt).atZone(zone).toLocalDateTime()
            kind == ReminderKind.Birthday && birthday != null ->
                YearlyRule(birthday.monthValue, birthday.dayOfMonth, 9 * 60)
                    .after(LocalDateTime.now())
            bill?.money?.due != null -> {
                val due = bill.money.due.atTime(MORNING)
                listOf(due.minusDays(1), due).find { it > LocalDateTime.now() } ?: tomorrow()
            }
            plan != null ->
                plan.substringBefore(':').toLongOrNull()
                    ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
                    ?.takeIf { it > LocalDateTime.now() } ?: tomorrow()
            else -> tomorrow()
        }
    }
    val initialYearly = existing?.yearly != null || existing == null && kind == ReminderKind.Birthday
    val initialExact = existing?.takeIf { it.wall == null }?.dueAt ?: 0L

    val id = rememberSaveable { existing?.id ?: UUID.randomUUID().toString() }
    var text by rememberSaveable { mutableStateOf(initialText) }
    val chosen = rememberWhen {
        val fresh = existing == null && kind != ReminderKind.Birthday
        When(start, initialExact, if (fresh && start == tomorrow()) "Tomorrow" else "")
    }
    var yearly by rememberSaveable { mutableStateOf(initialYearly) }
    var textError by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val dirty =
        text != initialText ||
            chosen.time != start ||
            yearly != initialYearly ||
            chosen.exact != initialExact

    fun submit(change: suspend RemindersRepository.() -> Unit) {
        if (submitted) return
        submitted = true
        model.changeReminders(change) { saved ->
            submitted = false
            if (saved) back() else dialog = "Failed"
        }
    }
    BackHandler(dirty) { dialog = "Discard" }

    when (dialog) {
        "Discard",
        "Cancel" ->
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = {
                    Text(if (dialog == "Discard") "Discard changes?" else "Cancel this reminder?")
                },
                confirmButton = {
                    TextButton({
                        val discard = dialog == "Discard"
                        dialog = ""
                        if (discard) back() else submit { delete(id) }
                    }) {
                        Text(if (dialog == "Discard") "Discard" else "Cancel reminder")
                    }
                },
                dismissButton = {
                    TextButton({ dialog = "" }) {
                        Text(if (dialog == "Discard") "Keep editing" else "Keep reminder")
                    }
                },
            )
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (bill != null)
                MenuRow(
                    Icons.Outlined.AccountBalance,
                    listOfNotNull(bill.sender, bill.money.amount?.show()).joinToString(" / "),
                    bill.money.due?.let { "Due " + shortDay(it) } ?: "No due date in the text",
                ) {
                    go(Screen(Page.Transaction, bill.id))
                }
            else if (person != null) PersonLine(person, kind.label)
            else if (number.isNotEmpty())
                PersonLine(Person("", number, number, hue = 3), kind.label)
            OutlinedTextField(
                text,
                {
                    text = it
                    textError = false
                },
                Modifier.fillMaxWidth(),
                label = { Text("Reminder") },
                minLines = 2,
                maxLines = 5,
                isError = textError,
                supportingText = if (textError) ({ Text("Enter a reminder") }) else null,
                shape = RoundedCornerShape(16.dp),
            )
            WhenPicker(chosen, "Remind me at")
            if (kind == ReminderKind.Birthday) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Every year", Modifier.weight(1f))
                    Switch(yearly, { yearly = it })
                }
                if (birthday == null)
                    Text(
                        "Couldn’t read a date from this contact’s birthday. Choose it above.",
                        style = MaterialTheme.typography.bodySmall,
                    )
            }
            ReliabilityNotice(state, go)
            if (dialog == "Failed")
                Text(
                    "Couldn’t save this reminder. Try again.",
                    color = MaterialTheme.colorScheme.error,
                )
        }
        ActionTray {
            if (existing != null)
                SpringIconButton({ dialog = "Cancel" }) {
                    Icon(Icons.Outlined.Delete, "Cancel reminder")
                }
            SpringButton(
                {
                    textError = text.isBlank()
                    if (chosen.ready() && !textError)
                        submit {
                            put(
                                Reminder(
                                    id = id,
                                    text = text.trim(),
                                    dueAt = chosen.epoch,
                                    personId = existing?.personId ?: person?.id.orEmpty(),
                                    number = number,
                                    kind = kind,
                                    sourceId =
                                        existing?.sourceId ?: source.substringAfter(':', ""),
                                    wall = if (chosen.exact > 0) null else chosen.time.toString(),
                                    yearly =
                                        when {
                                            !yearly -> null
                                            // A snoozed birthday keeps its original date.
                                            existing?.yearly != null && chosen.time == start ->
                                                existing.yearly
                                            else ->
                                                yearlyRule(
                                                    chosen.time.toLocalDate(),
                                                    chosen.time.hour * 60 + chosen.time.minute,
                                                    birthday,
                                                )
                                        },
                                )
                            )
                        }
                },
                Modifier.heightIn(min = ACTION),
                enabled = !submitted,
            ) {
                Icon(Icons.Outlined.Notifications, null)
                Spacer(Modifier.width(8.dp))
                Text("Save reminder")
            }
        }
    }
}
