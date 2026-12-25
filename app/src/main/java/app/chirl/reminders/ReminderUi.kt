package app.chirl.reminders

import app.chirl.look.*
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
import app.chirl.*
import app.chirl.art.Art
import app.chirl.chat.scheduled
import app.chirl.smart.show
import app.chirl.art.EmptyState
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import app.chirl.chat.owner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val AppState.pendingReminders
    get() = (reminders as? Content.Ready)?.value.orEmpty().filter { it.pending }

fun birthdayReminder(state: AppState, person: Person) =
    state.pendingReminders.find { it.kind == ReminderKind.Birthday && it.personId == person.id }

fun editReminder(reminder: Reminder) =
    Screen(Page.Reminder, reminder.personId.ifEmpty { reminder.number }, "edit:" + reminder.id)

fun dueLabel(context: Context, reminder: Reminder): String =
    momentLabel(context, reminder.dueAt) + if (reminder.yearly != null) ", every year" else ""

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
                Glyph.BellOff,
                "Notifications are off",
                quiet,
            ) {
                go(Screen(Page.Setup))
            }
        !exact && Build.VERSION.SDK_INT >= 31 ->
            MenuRow(
                Glyph.Clock,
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
    // Told at the bottom of the app, so Undo still works after leaving this screen.
    fun act(before: Reminder, message: String, change: suspend RemindersRepository.() -> Unit) {
        model.changeReminders(change) { saved ->
            if (!saved) model.notices.fail("Couldn’t update this reminder.")
            else model.notices.offer(message, "Undo") { model.changeReminders({ put(before) }) {} }
        }
    }
    PageHead { SpringIconButton({ go(Screen(Page.Upcoming)) }) { Icon(Glyph.Clock, "Coming up") } }
    val now = System.currentTimeMillis()
    val today = LocalDate.now()
    val groups =
        remember(state.reminders, today) {
            state.pendingReminders
                .sortedBy { it.dueAt }
                .groupBy {
                    val day = dayOf(it.dueAt)
                    when {
                        it.dueAt <= now -> "Due"
                        day == today -> "Today"
                        day == today.plusDays(1) -> "Tomorrow"
                        else -> "Later"
                    }
                }
                .toList()
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ListWithAction("Reminder", Glyph.Plus, { go(Screen(Page.Reminder)) }, tall = true) { room ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                item { ReliabilityNotice(state, go) }
                when (state.reminders) {
                    Content.Loading -> item { Loading() }
                    Content.Retry -> item { Failed("Couldn’t load reminders", model::retry) }
                    else ->
                        if (groups.isEmpty())
                            item { EmptyState(Art.Bell, "No reminders yet", "Set one from a call, a note or a bill, or add your own.") }
                }
                groups.forEach { (title, group) ->
                    item(key = title) { SectionHead(title) }
                    itemsIndexed(group, key = { _, it -> it.id }) { i, reminder ->
                        val still = LocalReducedMotion.current
                        // The gap folds shut when a reminder is done or put off.
                        ListRow(i, group.size, if (still) Modifier else Modifier.animateItem(tween(120), Springs.fold(), tween(120))) {
                            ReminderRow(
                                reminder,
                                state,
                                due = title == "Due",
                                edit = { go(editReminder(reminder)) },
                                done = { act(reminder, "Marked done") { complete(reminder.id) } },
                                snooze = { act(reminder, "Again in 1 hour") { snooze(reminder.id, System.currentTimeMillis() + HOUR) } },
                            )
                        }
                    }
                }
                val texts = state.scheduled
                if (texts.isNotEmpty()) {
                    item(key = "texts") {
                        SectionHead("Scheduled texts", action = "See all") { go(Screen(Page.Scheduled)) }
                        Group {
                            texts.take(3).forEach { text ->
                                val held = text.hold != app.chirl.sms.Hold.None
                                ChirlRow(
                                    AnnotatedString(text.body),
                                    detail =
                                        AnnotatedString(
                                            if (held) text.hold.why
                                            else "To " + (state.owner(text.number)?.name ?: text.number) + ", " + nextInline(dayOf(text.at)) + " at " + localTime(text.at)
                                        ),
                                    alert = held,
                                    lead = { Face(state.owner(text.number), number = text.number) },
                                    trail = { Onward() },
                                ) {
                                    go(app.chirl.chat.editPlanned(text))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A ring to finish it, the words to change it. One that is due has the reminder colour. */
@Composable
private fun ReminderRow(reminder: Reminder, state: AppState, due: Boolean, edit: () -> Unit, done: () -> Unit, snooze: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val person = state.directory.person(reminder.personId)?.name?.substringBefore(' ')
    val day = dayOf(reminder.dueAt)
    val today = LocalDate.now()
    Row(
        Modifier.fillMaxWidth()
            .background(if (due) colors.tertiaryContainer else colors.surfaceContainer)
            .clickable(onClickLabel = "Edit reminder", onClick = edit)
            .heightIn(min = 78.dp)
            .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        val ink = if (due) colors.onTertiaryContainer else colors.onSurface
        DoneRing("Mark done: " + reminder.text, if (due) ink else colors.primary, done)
        Column(Modifier.weight(1f)) {
            Text(
                reminder.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                color = ink,
            )
            Text(
                when {
                    due -> "Since " + if (day == today) localTime(reminder.dueAt) else inline(day) + ", " + localTime(reminder.dueAt)
                    reminder.yearly != null -> dueLabel(context, reminder)
                    day <= today.plusDays(1) -> listOfNotNull(person, localTime(reminder.dueAt)).joinToString(", ")
                    day < today.plusDays(300) -> listOfNotNull(person, fullDay(day), localTime(reminder.dueAt)).joinToString(", ")
                    else -> dueLabel(context, reminder)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (due) ink else colors.onSurfaceVariant,
            )
        }
        if (due) SpringIconButton(snooze) { Icon(Glyph.Clock, "Snooze 1 hour", tint = ink) }
        else Box(Modifier.size(48.dp), Alignment.Center) { Onward() }
    }
}

/** The same soft outline as a face. It fills for a moment, then the row folds away. */
@Composable
private fun DoneRing(says: String, color: androidx.compose.ui.graphics.Color, done: () -> Unit) {
    var filled by remember { mutableStateOf(false) }
    val still = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(filled) {
        if (!filled) return@LaunchedEffect
        // Leaving meanwhile must not undo a tap that was already confirmed.
        try {
            if (!still) delay(260)
        } finally {
            done()
        }
        // Still here a moment later means that saving failed, so the ring opens again.
        delay(1_500)
        filled = false
    }
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).squish(touches, .8f).clickable(touches, null, !filled, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            filled = true
        }
            .semantics { contentDescription = says },
        Alignment.Center,
    ) {
        val shape = remember(says) { Pebble.of(says) }
        Box(
            Modifier.size(32.dp).border(2.2.dp, color, shape).background(if (filled) color else androidx.compose.ui.graphics.Color.Transparent, shape),
            Alignment.Center,
        ) {
            if (filled) Icon(Glyph.Check, null, Modifier.size(20.dp), MaterialTheme.colorScheme.surface)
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
        Loading()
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
    val person = state.directory.person(route.id)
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
                    if (bill?.money?.channel == app.chirl.smart.Channel.Card) "Pay card bill"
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

    fun submit(then: () -> Unit = {}, change: suspend RemindersRepository.() -> Unit) {
        if (submitted) return
        submitted = true
        model.changeReminders(change) { saved ->
            submitted = false
            if (saved) {
                back()
                then()
            } else dialog = "Failed"
        }
    }

    /** Cancelling can be undone, so it happens at once, as it does in the list. */
    fun cancel() {
        val before = existing ?: return
        submit({ model.notices.offer("Reminder cancelled", "Undo") { model.changeReminders({ put(before) }) {} } }) {
            delete(id)
        }
    }
    val guard = LocalLeaveGuard.current
    UnsavedEdits(dirty) { dialog = "Discard" }

    when (dialog) {
        "Discard",
        "Cancel" ->
            AlertDialog(
                onDismissRequest = {
                    dialog = ""
                    guard.stay()
                },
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
                    TextButton({
                        dialog = ""
                        guard.stay()
                    }) {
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
                    Glyph.Bank,
                    listOfNotNull(bill.sender, bill.money.amount?.show()).joinToString(", "),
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
                SpringIconButton(::cancel) {
                    Icon(Glyph.Bin, "Cancel reminder")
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
                Icon(Glyph.Bell, null)
                Spacer(Modifier.width(8.dp))
                Text("Save reminder")
            }
        }
    }
}
