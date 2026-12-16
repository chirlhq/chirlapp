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

private fun clock(context: Context, epoch: Long): String =
    DateFormat.getTimeFormat(context).format(Date(epoch))

private fun dayLabel(date: LocalDate): String =
    when (date) {
        LocalDate.now().minusDays(1) -> "Yesterday"
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }

fun dueLabel(context: Context, reminder: Reminder): String {
    val date = Instant.ofEpochMilli(reminder.dueAt).atZone(ZoneId.systemDefault()).toLocalDate()
    return listOfNotNull(
            dayLabel(date),
            clock(context, reminder.dueAt),
            "Every year".takeIf { reminder.yearly != null },
        )
        .joinToString(" / ")
}

/** Shows the most important thing that could stop a reminder arriving on time. */
@Composable
private fun ReliabilityNotice(state: AppState, go: (Screen) -> Unit) {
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
                "Reminders will only appear in this list.",
            ) {
                go(Screen(Page.Setup))
            }
        !exact && Build.VERSION.SDK_INT >= 31 ->
            MenuRow(
                Icons.Outlined.Schedule,
                "Reminders may arrive late",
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
                    person.copy(name = reminder.text),
                    dueLabel(context, reminder),
                    initials = initials(person.name),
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
                else -> ReminderKind.Personal
            }
    val birthday = person?.birthday?.let { parseBirthday(it) }
    val initialText =
        existing?.text
            ?: when {
                name.isEmpty() -> ""
                kind == ReminderKind.Birthday -> "Wish $name a happy birthday"
                kind == ReminderKind.Note -> "Follow up with $name"
                kind == ReminderKind.Call -> "Call $name back"
                else -> "Call $name"
            }
    val initialTime = rememberSaveable {
        val default = LocalDate.now().plusDays(1).atTime(MORNING)
        val start =
            when {
                existing != null ->
                    Instant.ofEpochMilli(existing.dueAt).atZone(zone).toLocalDateTime()
                kind == ReminderKind.Birthday && birthday != null ->
                    YearlyRule(birthday.monthValue, birthday.dayOfMonth, 9 * 60)
                        .after(LocalDateTime.now())
                else -> default
            }
        start.toString()
    }
    val start = LocalDateTime.parse(initialTime)
    val initialYearly = existing?.yearly != null || existing == null && kind == ReminderKind.Birthday
    val initialExact = existing?.takeIf { it.wall == null }?.dueAt ?: 0L

    val id = rememberSaveable { existing?.id ?: UUID.randomUUID().toString() }
    var text by rememberSaveable { mutableStateOf(initialText) }
    var day by rememberSaveable { mutableLongStateOf(start.toLocalDate().toEpochDay()) }
    var minute by rememberSaveable { mutableIntStateOf(start.hour * 60 + start.minute) }
    var exactAt by rememberSaveable { mutableLongStateOf(initialExact) }
    var preset by rememberSaveable {
        mutableStateOf(if (existing == null && kind != ReminderKind.Birthday) "Tomorrow" else "")
    }
    var yearly by rememberSaveable { mutableStateOf(initialYearly) }
    var textError by rememberSaveable { mutableStateOf(false) }
    var timeError by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }

    val date = LocalDate.ofEpochDay(day)
    val chosen = date.atTime(LocalTime.of(minute / 60, minute % 60))
    val dirty =
        text != initialText || chosen != start || yearly != initialYearly || exactAt != initialExact

    fun choose(time: LocalDateTime, label: String = "", instant: Long = 0) {
        day = time.toLocalDate().toEpochDay()
        minute = time.hour * 60 + time.minute
        exactAt = instant
        preset = label
        timeError = false
    }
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
        "Date" -> {
            val picker =
                rememberDatePickerState(
                    initialSelectedDateMillis = date.atStartOfDay().epoch(ZoneOffset.UTC),
                    selectableDates =
                        object : SelectableDates {
                            override fun isSelectableDate(utcTimeMillis: Long) =
                                utcTimeMillis >=
                                    LocalDate.now().atStartOfDay().epoch(ZoneOffset.UTC)
                        },
                )
            DatePickerDialog(
                onDismissRequest = { dialog = "" },
                confirmButton = {
                    TextButton({
                        picker.selectedDateMillis?.let {
                            val picked =
                                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                            choose(picked.atTime(chosen.toLocalTime()))
                        }
                        dialog = ""
                    }) {
                        Text("Set date")
                    }
                },
                dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
            ) {
                DatePicker(picker)
            }
        }
        "Time" -> {
            val picker =
                rememberTimePickerState(
                    minute / 60,
                    minute % 60,
                    DateFormat.is24HourFormat(context),
                )
            AlertDialog(
                onDismissRequest = { dialog = "" },
                text = {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TimePicker(picker)
                    }
                },
                confirmButton = {
                    TextButton({
                        choose(date.atTime(picker.hour, picker.minute))
                        dialog = ""
                    }) {
                        Text("Set time")
                    }
                },
                dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
            )
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (person != null) PersonLine(person, kind.label)
            else if (number.isNotEmpty())
                PersonLine(Person("", number, number, hue = 3), kind.label, initials = "?")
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
            Text("Remind me at", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val evening = LocalDate.now().atTime(EVENING)
                Preset("In 1 hour", Icons.Outlined.Schedule, preset, Modifier.weight(1f)) {
                    val at = System.currentTimeMillis() + HOUR
                    choose(Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime(), it, at)
                }
                Preset(
                    "Evening",
                    Icons.Outlined.WbTwilight,
                    preset,
                    Modifier.weight(1f),
                    clock(context, evening.epoch(zone)),
                    LocalDateTime.now() < evening,
                ) {
                    choose(evening, it)
                }
                Preset("Tomorrow", Icons.Outlined.WbSunny, preset, Modifier.weight(1f)) {
                    choose(LocalDate.now().plusDays(1).atTime(MORNING), it)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField("Date", dayLabel(date), timeError, Modifier.weight(1f)) {
                    dialog = "Date"
                }
                PickerField("Time", clock(context, chosen.epoch(zone)), timeError, Modifier.weight(1f)) {
                    dialog = "Time"
                }
            }
            if (timeError)
                Text("Choose a time in the future", color = MaterialTheme.colorScheme.error)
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
                    val dueAt = if (exactAt > 0) exactAt else chosen.epoch(zone)
                    textError = text.isBlank()
                    timeError = dueAt <= System.currentTimeMillis()
                    if (!textError && !timeError)
                        submit {
                            put(
                                Reminder(
                                    id = id,
                                    text = text.trim(),
                                    dueAt = dueAt,
                                    personId = existing?.personId ?: person?.id.orEmpty(),
                                    number = number,
                                    kind = kind,
                                    sourceId =
                                        existing?.sourceId ?: source.substringAfter(':', ""),
                                    wall = if (exactAt > 0) null else chosen.toString(),
                                    yearly =
                                        when {
                                            !yearly -> null
                                            // A snoozed birthday keeps its original date.
                                            existing?.yearly != null && chosen == start ->
                                                existing.yearly
                                            else -> yearlyRule(date, minute, birthday)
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

@Composable
private fun Preset(
    label: String,
    icon: ImageVector,
    current: String,
    modifier: Modifier,
    text: String = label,
    enabled: Boolean = true,
    choose: (String) -> Unit,
) {
    val active = current == label
    val touches = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { choose(label) },
        interactionSource = touches,
        modifier =
            modifier.fillMaxHeight().squish(touches).semantics {
                role = Role.RadioButton
                selected = active
            },
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (active) colors.primary else colors.surfaceContainer,
        contentColor =
            when {
                active -> colors.onPrimary
                enabled -> colors.onSurface
                else -> colors.onSurface.copy(alpha = .38f)
            },
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(icon, null)
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    error: Boolean,
    modifier: Modifier,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(
        onClick = open,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        border =
            androidx.compose.foundation.BorderStroke(1.dp, if (error) colors.error else colors.outline),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colors.error else colors.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
