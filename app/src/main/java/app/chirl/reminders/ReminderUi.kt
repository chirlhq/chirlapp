package app.chirl.reminders

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.*
import app.chirl.chat.owner
import app.chirl.chat.scheduled
import app.chirl.look.*
import app.chirl.phone.placeVoiceCall
import app.chirl.smart.WeekDay
import app.chirl.smart.notePlan
import app.chirl.smart.notesAhead
import app.chirl.smart.show
import app.chirl.smart.weekFrom
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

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

/** What waits, with the week on top. Another day on the strip shows only that day. */
@Composable
fun RemindersScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    // Told at the bottom of the app, so Undo still works after leaving this screen.
    fun act(before: Reminder, message: String, change: suspend RemindersRepository.() -> Unit) {
        model.changeReminders(change) { saved ->
            if (!saved) model.notices.fail("Couldn’t update this reminder.")
            else model.notices.offer(message, "Undo") { model.changeReminders({ put(before) }) {} }
        }
    }
    PageHead {
        SpringIconButton({ go(Screen(Page.Upcoming)) }) { Icon(Glyph.Clock, "Coming up") }
        SpringIconButton({ go(Screen(Page.Notes)) }) { Icon(Glyph.Note, "Notes") }
    }
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val today = LocalDate.now()
    val pending = remember(state.reminders) { state.pendingReminders }
    val week = remember(pending, today) { weekFrom(today, pending.sortedBy { it.dueAt }) { dayOf(it.dueAt) } }
    var picked by rememberSaveable { mutableStateOf("") }
    // Today stands for everything. The day before may still be picked after midnight.
    val day = week.find { it.date.toString() == picked && it.date != today }
    BackHandler(day != null) { picked = "" }
    val due = pending.count { it.dueAt <= now }
    val groups =
        remember(pending, today, day, due) {
            if (day == null) pending.byWhen(now, zone)
            else if (day.items.isEmpty()) emptyList()
            else listOf(fullDay(day.date) to day.items)
        }
    val ahead = remember(state.notes, state.reminders, today) { notesAhead(state.allNotes, (state.reminders as? Content.Ready)?.value.orEmpty(), now, zone) }
    val texts = state.scheduled
    val nothing = pending.isEmpty() && ahead.isEmpty() && texts.isEmpty()

    fun LazyListScope.group(title: String, group: List<Reminder>) {
        item(key = title) { Slide { SectionHead(title) } }
        itemsIndexed(group, key = { _, it -> it.id }) { i, reminder ->
            Slide {
                ReminderRow(
                    reminder,
                    state,
                    due = reminder.dueAt <= now,
                    dated = day == null,
                    // Only the first one has buttons. The next one gets them when it is done.
                    first = title == "Now" && i == 0,
                    go = go,
                    done = { act(reminder, "Done: " + reminder.text) { complete(reminder.id) } },
                    later = { until, words -> act(reminder, words) { snooze(reminder.id, until) } },
                )
            }
        }
    }
    ListWithPlus("New reminder", { go(Screen(Page.Reminder, item = day?.let { "on:" + it.date })) }, Modifier.padding(horizontal = 16.dp)) { room ->
        when (state.reminders) {
            Content.Loading -> Loading()
            Content.Retry -> Failed("Couldn’t load reminders", model::retry)
            else ->
                if (nothing)
                    Column {
                        ReliabilityNotice(state, go)
                        QuietPage(Glyph.Bell, "Nothing to remember", "Set a reminder here, or from a call, a note or a bill.", Modifier.padding(room))
                    }
                else
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                        item(key = "week") { Week(week, day?.date ?: today, state) { picked = if (it == today) "" else it.toString() } }
                        if (day == null) item(key = "notice") { ReliabilityNotice(state, go) }
                        groups.filter { it.first != "Later" }.forEach { (title, group) -> group(title, group) }
                        if (day != null && day.items.isEmpty())
                            item(key = "free") {
                                QuietPage(Glyph.Calendar, "A free day", "Nothing on " + fullDay(day.date) + " yet.", Modifier.fillParentMaxHeight(.72f))
                            }
                        if (day == null && ahead.isNotEmpty()) {
                            item(key = "From your notes") { Slide { SectionHead("From your notes") } }
                            items(ahead.take(3), key = { "note-" + it.first.id }) { (note, found) ->
                                Slide {
                                    ChirlRow(
                                        AnnotatedString(found.plan.text),
                                        detail =
                                            AnnotatedString(
                                                listOfNotNull(
                                                    state.directory.person(note.personId)?.let { app.chirl.phone.shortName(it.name) },
                                                    inline(dayOf(maxOf(note.timestamp, note.said))),
                                                ).joinToString(", ").replaceFirstChar(Char::uppercase)
                                            ),
                                        lead = { NoteFace(note, state.directory.person(note.personId), 48.dp) },
                                        trail = {
                                            QuietButton("Remind me", says = "Remind me " + found.plan.moment() + ", " + found.plan.text) {
                                                go(Screen(Page.Reminder, note.personId.ifEmpty { null }, "note:" + note.id))
                                            }
                                        },
                                    ) {
                                        go(noteScreen(note))
                                    }
                                }
                            }
                        }
                        groups.filter { it.first == "Later" }.forEach { (title, group) -> group(title, group) }
                        if (day == null && texts.isNotEmpty())
                            item(key = "texts") {
                                SectionHead("Texts waiting to send", action = "See all") { go(Screen(Page.Scheduled)) }
                                Column {
                                    texts.take(3).forEach { text ->
                                        val held = text.hold != app.chirl.sms.Hold.None
                                        ChirlRow(
                                            AnnotatedString("“" + text.body + "”"),
                                            detail =
                                                AnnotatedString(
                                                    if (held) text.hold.why
                                                    else "To " + (state.owner(text.number)?.let { app.chirl.phone.shortName(it.name) } ?: text.number) + ", " + nextInline(dayOf(text.at)) + " at " + localTime(text.at)
                                                ),
                                            alert = held,
                                            lead = { Face(state.owner(text.number), 48.dp, number = text.number) },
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

/** The gap folds shut when a reminder is done or put off. */
@Composable
private fun LazyItemScope.Slide(content: @Composable () -> Unit) =
    Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem(tween(120), Springs.fold(), tween(120))) { content() }

/** The strip with who each day is about. */
@Composable
private fun Week(week: List<WeekDay<Reminder>>, chosen: LocalDate, state: AppState, choose: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    WeekStrip(
        week.map { (date, items) ->
            val count = if (items.isEmpty()) "nothing" else if (items.size == 1) "1 reminder" else "${items.size} reminders"
            StripDay(date.format(DateTimeFormatter.ofPattern("EEE")), "${date.dayOfMonth}", (if (date == today) "Today, " else "") + fullDay(date) + ", " + count)
        },
        week.indexOfFirst { it.date == chosen },
        choose = { choose(week[it].date) },
    ) { i ->
        val items = week[i].items
        // One face for each person, and a number when there are more than two.
        val faces = items.distinctBy { it.personId.ifEmpty { it.number } }
        faces.take(if (faces.size > 2) 1 else 2).forEach { About(it, state, 24.dp) }
        if (faces.size > 2)
            Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, Pebble), Alignment.Center) {
                Text("+${faces.size - 1}", style = MaterialTheme.typography.labelSmall)
            }
    }
}

/** Who a reminder is about, or a bell when it is about nobody. */
@Composable
private fun About(reminder: Reminder, state: AppState, size: Dp) {
    val person = state.directory.person(reminder.personId)
    if (person != null || reminder.number.isNotBlank())
        // The words seldom say who it is, and a face says nothing to a screen reader.
        Face(person ?: state.owner(reminder.number), size, number = reminder.number, modifier = Modifier.semantics { person?.let { contentDescription = it.name } })
    else
        Surface(Modifier.size(size), shape = Corners.button(size), color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
            Box(contentAlignment = Alignment.Center) { Icon(if (reminder.kind == ReminderKind.Bill) Glyph.Receipt else Glyph.Bell, null, Modifier.size(size / 2)) }
        }
}

/** The words to change it, and a ring to finish it. One that is due has a yellow dot. */
@Composable
private fun ReminderRow(
    reminder: Reminder,
    state: AppState,
    due: Boolean,
    /** False under a heading that names the day already. */
    dated: Boolean,
    first: Boolean,
    go: (Screen) -> Unit,
    done: () -> Unit,
    later: (Long, String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val day = dayOf(reminder.dueAt)
    val today = LocalDate.now()
    val time = localTime(reminder.dueAt)
    Column {
        ChirlRow(
            AnnotatedString(reminder.text),
            detail =
                if (due) null
                else AnnotatedString(
                    listOfNotNull(
                        when {
                            !dated || day <= today.plusDays(1) -> null
                            day < today.plusDays(300) -> fullDay(day)
                            else -> shortDay(day)
                        },
                        time,
                        "every year".takeIf { reminder.yearly != null },
                    )
                        .joinToString(", ")
                ),
            lead = { About(reminder, state, 48.dp) },
            trail = { DoneRing("Done: " + reminder.text, colors.outline, done) },
            below = if (due) ({ DueLine("Due since " + if (day == today) time else inline(day) + ", " + time) }) else null,
        ) {
            go(editReminder(reminder))
        }
        if (first) {
            // The number a person has now, not the one from when this was set.
            val number = state.directory.person(reminder.personId)?.preferred(state.prefs) ?: reminder.number
            val context = LocalContext.current
            val quick = quickTimes(LocalDateTime.now())
            Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
                RowActions(
                    buildList {
                        if (number.isNotBlank()) add(Part("Call", Glyph.Phone) { placeVoiceCall(context, number) })
                        add(Part("In 1 hour", Glyph.Clock) { later(System.currentTimeMillis() + HOUR, "Again in 1 hour") })
                        val evening = quick[1].takeIf { it.label == "Tonight" }
                        if (evening != null) add(Part("Tonight", Glyph.Moon) { later(evening.time.millis(), "Again tonight") })
                        if (evening == null || number.isBlank()) add(Part("Tomorrow", Glyph.Sun) { later(quick[2].time.millis(), "Again tomorrow") })
                    }
                )
            }
        }
    }
}

/**
 * [Screen.id] is a person id or an unsaved number. [Screen.item] is the source: "birthday",
 * "note:ID", "call:ID", "bill:ID", "plan:TIME:words", "edit:ID", or "on:DAY" for an empty day.
 */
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
            (!route.id.isNullOrEmpty() && state.people == Content.Loading) ||
            source.startsWith("note:") && state.notes == Content.Loading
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
        CenterMessage("This reminder is gone.", model::retry)
        return
    }
    val zone = ZoneId.systemDefault()
    // A person's id, or a number that is not saved. Empty for a reminder about nobody.
    val asked = existing?.let { it.personId.ifEmpty { it.number } } ?: route.id.orEmpty()
    var about by rememberSaveable { mutableStateOf(asked) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val person = state.directory.person(about)
    val number = if (person != null) person.preferred(state.prefs) else if (about == existing?.personId) existing.number else about
    val name = person?.name ?: app.chirl.phone.displayNumber(number)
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
    // A day that the note names, with the words around it.
    val noted = remember {
        val note = state.allNotes.find { source == "note:" + it.id }
        note?.let { notePlan(it, System.currentTimeMillis(), zone) }?.plan
    }
    val birthday = person?.birthday?.let { parseBirthday(it) }
    val initialText = rememberSaveable {
        existing?.text
            ?: when {
                kind == ReminderKind.Bill ->
                    if (bill?.money?.channel == app.chirl.smart.Channel.Card) "Pay card bill"
                    else "Pay " + (bill?.sender ?: "bill")
                plan != null -> plan.substringAfter(':')
                noted != null -> noted.text
                name.isEmpty() -> ""
                kind == ReminderKind.Birthday -> "Wish $name a happy birthday"
                kind == ReminderKind.Note -> "Follow up with $name"
                kind == ReminderKind.Call -> "Call $name back"
                else -> "Call $name"
            }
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
            noted != null -> Instant.ofEpochMilli(noted.remind).atZone(zone).toLocalDateTime()
            source.startsWith("on:") ->
                runCatching { LocalDate.parse(source.removePrefix("on:")).atTime(MORNING) }.getOrNull()
                    ?.takeIf { it > LocalDateTime.now() } ?: tomorrow()
            else -> tomorrow()
        }
    }
    val initialYearly = existing?.yearly != null || existing == null && kind == ReminderKind.Birthday
    val initialExact = existing?.takeIf { it.wall == null }?.dueAt ?: 0L

    val id = rememberSaveable { existing?.id ?: UUID.randomUUID().toString() }
    var text by rememberSaveable { mutableStateOf(initialText) }
    val chosen = rememberWhen { When(start, initialExact) }
    var yearly by rememberSaveable { mutableStateOf(initialYearly) }
    var textError by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val dirty =
        text != initialText ||
            about != asked ||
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

    fun save() {
        textError = text.isBlank()
        if (!chosen.ready() || textError) return
        val alone = person == null && number.isEmpty()
        submit {
            put(
                Reminder(
                    id = id,
                    text = text.trim(),
                    dueAt = chosen.epoch,
                    // Someone whose contact is out of reach right now keeps their reminder.
                    personId = person?.id ?: existing?.personId?.takeIf { it == about }.orEmpty(),
                    number = number,
                    // Without its person, a birthday is a reminder like any other.
                    kind = if (kind == ReminderKind.Birthday && (alone || about != asked)) ReminderKind.Personal else kind,
                    sourceId = existing?.sourceId ?: source.takeIf { !it.startsWith("on:") }?.substringAfter(':', "").orEmpty(),
                    wall = if (chosen.exact > 0 && !yearly) null else chosen.time.toString(),
                    yearly =
                        when {
                            !yearly -> null
                            // A snoozed birthday keeps its original date.
                            existing?.yearly != null && chosen.time == start -> existing.yearly
                            else ->
                                yearlyRule(
                                    chosen.time.toLocalDate(),
                                    chosen.time.hour * 60 + chosen.time.minute,
                                    birthday.takeIf { kind == ReminderKind.Birthday },
                                )
                        },
                )
            )
        }
    }

    if (dialog == "Discard")
        ChirlDialog(
            "Discard changes?",
            "Discard",
            "Keep editing",
            cancel = {
                dialog = ""
                guard.stay()
            },
        ) {
            dialog = ""
            back()
        }
    if (choosing)
        WhoSheet(state, "Who is it about?", { choosing = false }) {
            about = it?.id.orEmpty()
            choosing = false
        }

    PageHead(
        if (existing == null) "New reminder" else "Reminder",
        end = if (existing == null) null else ({ SpringIconButton(::cancel) { Icon(Glyph.Bin, "Cancel reminder") } }),
    )
    val focus = remember { FocusRequester() }
    // Nothing is filled in, so the words are the first thing to do.
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
            WordsBox(
                "Remind me to",
                text,
                {
                    text = it
                    textError = false
                },
                Modifier.focusRequester(focus),
                problem = if (textError) "Say what to remind you of" else null,
            )
            if (bill != null) {
                SectionHead("The bill")
                MenuRow(
                    Glyph.Bank,
                    listOfNotNull(bill.sender, bill.money.amount?.show()).joinToString(", "),
                    bill.money.due?.let { "Due " + shortDay(it) } ?: "No due date in the text",
                ) {
                    go(Screen(Page.Transaction, bill.id))
                }
            } else {
                SectionHead("Who it’s about")
                if (about.isEmpty())
                    ChirlRow(
                        AnnotatedString("Nobody"),
                        detail = AnnotatedString("Choose someone to call or text"),
                        lead = { Lead(Glyph.AddPerson, MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant) },
                    ) {
                        choosing = true
                    }
                else
                    ChirlRow(
                        AnnotatedString(name.ifBlank { "No longer in contacts" }),
                        detail = AnnotatedString(if (kind == ReminderKind.Personal) "Call or text from the reminder" else kind.label),
                        lead = { Face(person, number = number) },
                        trail = { SpringIconButton({ about = "" }) { Icon(Glyph.Close, "No person") } },
                    ) {
                        choosing = true
                    }
            }
            WhenPicker(chosen, "When")
            Spacer(Modifier.height(8.dp))
            ChirlRow(
                AnnotatedString("Every year"),
                Modifier.toggleable(yearly, role = Role.Switch, onValueChange = { yearly = it }),
                lead = { Icon(Glyph.Repeat, null, Modifier.padding(horizontal = 8.dp).size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant) },
                trail = { Toggle(yearly) },
            )
            if (kind == ReminderKind.Birthday && birthday == null)
                Footnote("Couldn’t read a date from this contact’s birthday. Choose it above.", Modifier.padding(bottom = 12.dp))
            ReliabilityNotice(state, go)
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp)) {
            if (dialog == "Failed") Text("Couldn’t save this reminder. Try again.", color = MaterialTheme.colorScheme.error)
            BigButton("Save reminder", enabled = !submitted, icon = Glyph.AddBell, tap = ::save)
        }
    }
}
