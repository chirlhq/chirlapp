package app.chirl

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.phone.displayNumber
import app.chirl.phone.placeVoiceCall
import app.chirl.phone.rememberRemindTimes
import app.chirl.phone.shortName
import app.chirl.reminders.HOUR
import app.chirl.reminders.Reminder
import app.chirl.reminders.RemindersRepository
import app.chirl.reminders.editReminder
import app.chirl.smart.callSaid
import app.chirl.smart.show
import app.chirl.smart.unanswered
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

/** People under "People" before what is coming up. The rest stand below it. */
private const val NEAREST = 4

/** Rows under "Needs you". More of them would hide the people. */
private const val MOST = 4

/** The time now, a little later each half minute, so that a page left open stays true. */
@Composable
internal fun rememberNow(): Long =
    produceState(System.currentTimeMillis()) {
            while (true) {
                delay(30_000)
                value = System.currentTimeMillis()
            }
        }
        .value

/** Changes a reminder and says so. Undo puts [back] what was there, or removes a new one. */
internal fun ConnectModel.remindAndTell(message: String, back: Reminder, new: Boolean = false, change: suspend RemindersRepository.() -> Unit) =
    changeReminders(change) { saved ->
        if (!saved) notices.fail("Couldn’t save this reminder. Try again.")
        else notices.offer(message, "Undo") { changeReminders({ if (new) delete(back.id) else put(back) }) {} }
    }

/** Call, Message and one later time. The same three wherever a missed call waits. */
@Composable
internal fun CallBackActions(event: Interaction, person: Person?, model: ConnectModel, go: (Screen) -> Unit, call: String = "Call") {
    val context = LocalContext.current
    val name = person?.let { shortName(it.name) } ?: displayNumber(event.number)
    val (label, at) = rememberRemindTimes().last()
    val write = Part(if (event.missed) "Message" else "Reply", Glyph.Message) { go(Screen(Page.Chat, event.number)) }
    val ring = Part(call, Glyph.Phone, says = "Call $name") { placeVoiceCall(context, event.number) }
    RowActions(
        (if (event.missed) listOf(ring, write) else listOf(write, ring)) +
            Part(label.removePrefix("At "), Glyph.Bell, says = "Remind me " + label.replaceFirstChar(Char::lowercase)) {
                val reminder = laterReminder(event, name, at)
                model.remindAndTell("Reminder set for " + label.removePrefix("At ").replaceFirstChar(Char::lowercase), reminder, new = true) { put(reminder) }
            }
    )
}

/** What needs you, the people you were last in touch with, and what is coming up. */
@Composable
internal fun ActivityFeed(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val now = rememberNow()
    val today = LocalDate.now()
    val loading = state.calls == Content.Loading || state.messages == Content.Loading
    val failed = state.calls == Content.Retry || state.messages == Content.Retry
    val wanted = state.prefs?.suggestions == true
    val needs =
        remember(state.events, state.silenced, state.reminders, state.prefs, state.payments, state.dues, state.conversations, now) { if (wanted) needs(state, now) else emptyList() }
    val shown = needs.take(MOST)
    val coming = comingUp(state)
    // Nothing stands on the page twice.
    val ahead = remember(coming, shown) { coming.filterNot { c -> shown.any { it.key == c.id } } }
    val people =
        remember(state.feed, shown) {
            val asked =
                shown.mapNotNull {
                    when (it) {
                        is Nudge.CallBack -> it.call.id
                        is Nudge.Reply -> it.message.id
                        else -> null
                    }
                }
            state.feed.flatMap { it.second }.filterNot { it.id in asked }
        }
    val unread = remember(state.conversations) { state.conversations.associate { it.address to it.unread } }
    val fresh = remember(state, now) { news(state, now) }
    PageHead { NewsBell(fresh.since(state.prefs?.newsSeen ?: 0), "What’s new" + if (fresh.count > 0) ", " + (if (fresh.count == 1) "1 thing" else "${fresh.count} things") else "") { go(Screen(Page.Notifications)) } }
    var asking by remember { mutableStateOf<Nudge?>(null) }
    asking?.let { NeedSheet(it, state, model, go) { asking = null } }
    val quiet = wanted && !loading && !failed && needs.isEmpty() && state.reminders != Content.Loading && state.feed.isNotEmpty()
    val row: @Composable LazyItemScope.(Interaction) -> Unit = { event ->
        Box(moving()) { TouchRow(event, state, unread[event.address] ?: 0, today, go) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
        // Says why texts are missing, which would otherwise look like an empty or lost history.
        if (state.grants[Access.Sms] == Grant.Ask)
            item(key = "access") {
                Wide {
                    ChirlRow(
                        AnnotatedString("Turn on SMS access"),
                        it,
                        AnnotatedString("Your texts aren’t shown here until you do."),
                        lead = { QuietLead(Glyph.Message) },
                        trail = { Onward() },
                    ) {
                        go(Screen(Page.Setup))
                    }
                }
            }
        if (loading) {
            item { Loading() }
            return@LazyColumn
        }
        if (failed) item { Failed("Couldn’t load activity", model::retry) }
        if (shown.isNotEmpty()) {
            item(key = "needs") {
                Box(moving()) { SectionHead("Needs you", action = if (needs.size > MOST) "See all" else null) { go(Screen(Page.Notifications)) } }
            }
            items(shown, { "need-" + it.key }, { "need" }) { nudge ->
                NeedRow(nudge, nudge == shown.first(), state, model, go) { asking = nudge }
            }
        }
        if (quiet)
            item(key = "quiet") {
                Box(moving()) {
                    StateHead("Nothing needs you", ahead.firstOrNull()?.let { "Next is ${it.said} ${it.moment()}." } ?: "Missed calls, bills and reminders show up here.")
                }
            }
        // The page has already said what is next, so here is only what follows.
        val rest = if (quiet) ahead.drop(1) else ahead
        if (people.isNotEmpty()) {
            item(key = "people") { Box(moving()) { SectionHead("People") } }
            items(people.take(NEAREST), { it.id }, { "event" }, row)
        }
        if (rest.isNotEmpty()) item(key = "coming") { Box(moving()) { ComingPanel(rest, go) } }
        if (people.size > NEAREST) {
            if (rest.isNotEmpty()) item(key = "earlier") { Box(moving()) { SectionHead("Earlier") } }
            items(people.drop(NEAREST), { it.id }, { "event" }, row)
        }
        if (!failed && state.feed.isEmpty()) item(key = "empty") { NoActivity(state, go) }
    }
}

/** One person and the last thing between you. */
@Composable
private fun TouchRow(event: Interaction, state: AppState, unread: Int, today: LocalDate, go: (Screen) -> Unit) {
    val person = state.directory.person(event.personId)
    val known = event.number.isNotBlank() || person != null
    val fresh = if (event.id.startsWith("call-")) 0 else unread
    Wide {
        ChirlRow(
            AnnotatedString(person?.name ?: if (known) displayNumber(event.number) else "Private caller"),
            it,
            AnnotatedString(eventWords(event)),
            lead = { Face(person, number = event.number) },
            trail = { NewAt(rowTime(event.timestamp, today), fresh) },
            lines = 1,
            fresh = fresh > 0,
            alert = event.missed,
            color = lit(LocalBeside.current == event.destination()),
            click = if (known) ({ go(event.destination()) }) else null,
        )
    }
}

/** One thing to do. The first has its buttons under it, and the next one gets them when it leaves. */
@Composable
private fun LazyItemScope.NeedRow(nudge: Nudge, first: Boolean, state: AppState, model: ConnectModel, go: (Screen) -> Unit, more: () -> Unit) {
    val context = LocalContext.current
    val still = LocalReducedMotion.current
    val event = nudge.event
    val person = state.directory.person(event?.personId ?: (nudge as? Nudge.Remind)?.reminder?.personId)
    val open = {
        when (nudge) {
            is Nudge.CallBack -> go(nudge.call.destination())
            is Nudge.Reply -> go(Screen(Page.Chat, nudge.message.number))
            is Nudge.Bill -> go(Screen(Page.Transaction, nudge.payment.id))
            is Nudge.Remind -> go(editReminder(nudge.reminder))
        }
    }
    val (title, detail) = nudgeWords(nudge, state, person)
    Column(if (still) Modifier else Modifier.animateItem(tween(120), Springs.fold(), tween(120))) {
        Wide {
            ChirlRow(
                AnnotatedString(title),
                it,
                detail?.let(::AnnotatedString),
                lead = {
                    when (nudge) {
                        is Nudge.CallBack, is Nudge.Reply -> Face(person, number = event?.number.orEmpty())
                        is Nudge.Bill -> QuietLead(if (nudge.payment.money.channel == app.chirl.smart.Channel.Card) Glyph.Card else Glyph.Receipt)
                        is Nudge.Remind -> if (person != null) Face(person) else QuietLead(Glyph.Bell)
                    }
                },
                trail =
                    if (first) null
                    else if (nudge is Nudge.CallBack) ({ RowCall("Call " + (person?.name ?: displayNumber(nudge.call.number))) { placeVoiceCall(context, nudge.call.number) } })
                    else ({ Onward() }),
                below = if (nudge is Nudge.Remind && nudge.due) ({ DueLine("Due since " + dueSince(nudge.reminder.dueAt)) }) else null,
                hold = more,
                holdLabel = "Show actions",
                click = open,
            )
        }
        AnimatedVisibility(
            first,
            enter = if (still) EnterTransition.None else expandVertically(Springs.fold()) + fadeIn(tween(120)),
            exit = ExitTransition.None,
        ) {
            Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
                when (nudge) {
                    is Nudge.CallBack, is Nudge.Reply -> event?.let { CallBackActions(it, person, model, go) }
                    is Nudge.Bill -> RowActions(listOf(Part("Open", nudge.payment.icon(), tap = open), Part("Paid", Glyph.Check, says = "Mark as paid") { model.paid(nudge.payment.id) }, Part("Remind me", Glyph.Bell) { go(billReminder(nudge.payment)) }))
                    is Nudge.Remind -> RemindActions(nudge.reminder, person, state, model)
                }
            }
        }
    }
}

private val Nudge.event
    get() =
        when (this) {
            is Nudge.CallBack -> call
            is Nudge.Reply -> message
            else -> null
        }

/** The two lines of a row. A due reminder has a yellow dot in place of the second one. */
@Composable
private fun nudgeWords(nudge: Nudge, state: AppState, person: Person?): Pair<String, String?> {
    val today = LocalDate.now()
    fun name(number: String) = person?.let { shortName(it.name) } ?: number
    return when (nudge) {
        is Nudge.CallBack ->
            "Call ${name(displayNumber(nudge.call.number))} back?" to
                remember(nudge, state.events, today) {
                    val calls = unanswered(app.chirl.phone.heard(state.events, state.silenced), System.currentTimeMillis()).find { it.first().id == nudge.call.id } ?: listOf(nudge.call)
                    callSaid(calls, ZoneId.systemDefault(), today).words + afterWords(nudge.call, state.events)
                }
        is Nudge.Reply -> "Reply to ${name(displayNumber(nudge.message.number))}?" to "They wrote " + whenLabel(nudge.message.timestamp)
        is Nudge.Bill ->
            nudge.payment.owed() to
                listOfNotNull(nudge.payment.money.amount?.show(), "due " + nextInline(nudge.payment.money.due!!, today)).joinToString(", ").replaceFirstChar(Char::uppercase)
        is Nudge.Remind ->
            nudge.reminder.text to if (nudge.due) null else shortDay(dayOf(nudge.reminder.dueAt), today) + ", " + localTime(nudge.reminder.dueAt)
    }
}

/** "14:01", or "yesterday, 14:01". */
internal fun dueSince(at: Long): String = if (dayOf(at) == LocalDate.now()) localTime(at) else inline(dayOf(at)) + ", " + localTime(at)

/** Finish a reminder, call who it is about, or hear about it later. */
@Composable
private fun RemindActions(reminder: Reminder, person: Person?, state: AppState, model: ConnectModel) {
    val context = LocalContext.current
    val number = person?.preferred(state.prefs) ?: reminder.number
    RowActions(
        listOfNotNull(
            Part("Done", Glyph.Check, says = "Done: " + reminder.text) { model.remindAndTell("Done: " + reminder.text, reminder) { complete(reminder.id) } },
            if (number.isBlank()) null else Part("Call", Glyph.Phone) { placeVoiceCall(context, number) },
            Part("In 1 hour", Glyph.Clock) { model.remindAndTell("Again in 1 hour", reminder) { snooze(reminder.id, System.currentTimeMillis() + HOUR) } },
        )
    )
}

/** The bill leaves every list of what is due. */
internal fun ConnectModel.paid(id: String) {
    change { it.copy(dismissed = it.dismissed + id) }
    notices.offer("Marked as paid", "Undo") { change { it.copy(dismissed = it.dismissed - id) } }
}

/** What a long press on a row offers: to put it away, and more that Chirl can do. */
@Composable
private fun NeedSheet(nudge: Nudge, state: AppState, model: ConnectModel, go: (Screen) -> Unit, close: () -> Unit) {
    val person = state.directory.person(nudge.event?.personId ?: (nudge as? Nudge.Remind)?.reminder?.personId)
    val (title, detail) = nudgeWords(nudge, state, person)
    ChirlSheet(title, close, help = detail) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (nudge) {
                is Nudge.CallBack, is Nudge.Reply ->
                    SheetRow(Glyph.Close, "Not needed") {
                        close()
                        val id = nudge.key
                        model.change { it.copy(dismissed = it.dismissed + id) }
                        model.notices.offer("Taken off the list", "Undo") { model.change { it.copy(dismissed = it.dismissed - id) } }
                    }
                is Nudge.Bill -> {
                    SheetRow(Glyph.Check, "Mark as paid") {
                        close()
                        model.paid(nudge.payment.id)
                    }
                    SheetRow(Glyph.Bell, "Remind me") {
                        close()
                        go(billReminder(nudge.payment))
                    }
                }
                is Nudge.Remind -> {
                    SheetRow(Glyph.Check, "Done") {
                        close()
                        model.remindAndTell("Done: " + nudge.reminder.text, nudge.reminder) { complete(nudge.reminder.id) }
                    }
                    SheetRow(Glyph.Edit, "Change") {
                        close()
                        go(editReminder(nudge.reminder))
                    }
                }
            }
            SheetRow(Glyph.Sliders, "What Chirl suggests") {
                close()
                go(Screen(Page.Suggestions))
            }
        }
    }
}

@Composable
private fun NoActivity(state: AppState, go: (Screen) -> Unit) {
    Column {
        EmptyState(Art.Cradle, "No recent activity", "Your calls and texts show up here.")
        LinkRow(Glyph.Phone, "Call someone") { go(Screen(Page.Dial)) }
        LinkRow(Glyph.Message, "Write a message") { go(Screen(Page.NewMessage)) }
        if (state.contacts.isEmpty()) LinkRow(Glyph.AddPerson, "Add a contact") { go(Screen(Page.AddContact)) }
    }
}
