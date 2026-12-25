package app.chirl

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.chat.editPlanned
import app.chirl.chat.rowWords
import app.chirl.chat.senderTitle
import app.chirl.look.*
import app.chirl.phone.displayNumber
import app.chirl.reminders.editReminder
import app.chirl.smart.show
import app.chirl.smart.times
import app.chirl.sms.copyCode

/** What came since the last time this was cleared. Clearing never touches the call, the text or the bill itself. */
@Composable
internal fun NotificationsScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val prefs = state.prefs ?: return
    val context = LocalContext.current
    val now = rememberNow()
    val news = remember(state.events, state.planned, state.payments, state.dues, state.reminders, state.lanes, prefs, now / 60_000) { news(state, now) }
    // Looking at the page is what makes it old news. The dot on the bell goes.
    LaunchedEffect(news.count) { model.change { it.copy(newsSeen = System.currentTimeMillis()) } }
    val events = news.missed.flatten() + news.texts.flatten()
    val clears = events.isNotEmpty() || news.bills.isNotEmpty()
    PageHead(
        detail = news.words(now, java.time.ZoneId.systemDefault()),
        end = if (!clears) null else ({
            QuietButton("Clear all") {
                if (events.isNotEmpty()) model.dismiss(events)
                model.change { it.copy(newsCleared = System.currentTimeMillis()) }
            }
        }),
    )
    var clearing by remember { mutableStateOf<List<Interaction>?>(null) }
    clearing?.let { events ->
        ChirlSheet("Take it off this list?", { clearing = null }, "The call or text itself stays.") {
            SheetRow(Glyph.Close, "Clear") {
                clearing = null
                model.dismiss(events)
            }
        }
    }
    var paying by remember { mutableStateOf<app.chirl.smart.Payment?>(null) }
    paying?.let { bill ->
        ChirlSheet(bill.title(), { paying = null }) {
            SheetRow(Glyph.Check, "Mark as paid") {
                paying = null
                model.paid(bill.id)
            }
        }
    }
    fun hold(events: List<Interaction>) {
        clearing = events
    }
    val failed = state.messages == Content.Retry || state.calls == Content.Retry || state.reminders == Content.Retry
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
        if (state.grants[Access.Notifications] != Grant.Ready)
            item(key = "off") { ThingRow(Glyph.BellOff, "Alerts are off", "Calls and texts arrive without a sound or banner.") { go(Screen(Page.Setup)) } }
        if (failed) item(key = "failed") { Failed("Couldn’t load everything", model::retry) }
        else if (news.count == 0) item(key = "none") { StateHead("You’re all caught up", "Missed calls, texts and bills show up here.") }
        if (news.missed.isNotEmpty()) {
            item(key = "calls") { SectionHead("Calls") }
            items(news.missed, { it.first().id }, { "call" }) { calls ->
                Column(moving()) { MissedRow(calls, calls === news.missed.first(), state, model, go) { hold(calls) } }
            }
        }
        if (news.held.isNotEmpty() || news.bills.isNotEmpty()) {
            item(key = "updates") { SectionHead("Updates") }
            items(news.held, { "held-" + it.id }) { plan ->
                val name = state.directory.owner(plan.number)?.name?.substringBefore(' ') ?: displayNumber(plan.number)
                val (title, why) = heldWords(plan.hold, name)
                Box(moving()) { ThingRow(Glyph.Clock, title, why, rowTime(plan.at)) { go(editPlanned(plan)) } }
            }
            items(news.bills, { "bill-" + it.id }) { bill ->
                Box(moving()) {
                    ThingRow(
                        bill.icon(),
                        bill.owed() + (bill.money.amount?.let { ", " + it.show() } ?: ""),
                        "Due " + nextInline(bill.money.due!!),
                        rowTime(bill.message.timestamp),
                        // Paid is what takes a bill off every list, so that is what is offered.
                        hold = { paying = bill },
                    ) {
                        go(Screen(Page.Transaction, bill.id))
                    }
                }
            }
        }
        if (news.texts.isNotEmpty()) {
            item(key = "texts") { SectionHead("Texts") }
            items(news.texts, { "text-" + it.first().id }, { "text" }) { texts ->
                val last = texts.first()
                val person = state.directory.person(last.personId)
                val payment = state.payments.find { it.id == last.id }
                val code = last.code
                Box(moving()) {
                    Wide {
                        ChirlRow(
                            AnnotatedString(person?.name ?: senderTitle(last.number, texts)),
                            it,
                            AnnotatedString(code?.let { "Code " + it.spaced + ", tap to copy" } ?: rowWords(last, payment)),
                            lead = { Face(person, number = last.number) },
                            trail = { NewAt(rowTime(last.timestamp), texts.size) },
                            hold = { hold(texts) },
                            holdLabel = "Clear",
                            lines = 1,
                            fresh = true,
                        ) {
                            when {
                                code != null -> copyCode(context, last)
                                payment != null -> go(Screen(Page.Transaction, payment.id))
                                else -> go(Screen(Page.Chat, last.number))
                            }
                        }
                    }
                }
            }
        }
        if (news.due.isNotEmpty()) {
            item(key = "due") { SectionHead("Reminders") }
            items(news.due, { "due-" + it.id }) { reminder ->
                val person = state.directory.person(reminder.personId)
                Box(moving()) {
                    Wide {
                        ChirlRow(
                            AnnotatedString(reminder.text),
                            it,
                            AnnotatedString("Due since " + dueSince(reminder.dueAt)),
                            lead = { if (person != null) Face(person) else QuietLead(Glyph.Bell) },
                            trail = { Onward() },
                        ) {
                            go(editReminder(reminder))
                        }
                    }
                }
            }
        }
        item(key = "more") {
            Column(Modifier.padding(top = 12.dp)) {
                LinkRow(Glyph.Bell, "All reminders") { go(Screen(Page.Reminders)) }
                LinkRow(Glyph.Sliders, "Alert settings") { go(Screen(Page.Alerts)) }
            }
        }
    }
}

/** A thing and not a person: a grey tile, what it is, and when it came. */
@Composable
private fun ThingRow(icon: ImageVector, title: String, detail: String, time: String? = null, hold: (() -> Unit)? = null, open: () -> Unit) {
    Wide {
        ChirlRow(
            AnnotatedString(title),
            it,
            AnnotatedString(detail),
            lead = { QuietLead(icon) },
            trail = { if (time != null) NewAt(time) else Onward() },
            hold = hold,
            holdLabel = "Show actions",
            click = open,
        )
    }
}

@Composable
private fun MissedRow(calls: List<Interaction>, first: Boolean, state: AppState, model: ConnectModel, go: (Screen) -> Unit, hold: () -> Unit) {
    val call = calls.first()
    val person = state.directory.person(call.personId)
    val known = call.number.isNotBlank()
    Wide {
        ChirlRow(
            AnnotatedString(person?.name ?: if (known) displayNumber(call.number) else "Private caller"),
            it,
            AnnotatedString(times(calls.size)?.let { "Missed $it" } ?: "Missed call"),
            lead = { Face(person, number = call.number) },
            trail = { NewAt(rowTime(call.timestamp)) },
            hold = hold,
            holdLabel = "Clear",
            click = if (known) ({ go(call.destination()) }) else null,
        )
    }
    if (first && known) Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) { CallBackActions(call, person, model, go) }
}

private class AlertKind(val id: String, val title: String, val icon: ImageVector)

private val alertKinds =
    listOf(
        AlertKind("voice_calls", "Incoming calls", Glyph.Phone),
        AlertKind("missed_calls", "Missed calls", Glyph.Missed),
        AlertKind("silenced_calls", "Silenced calls", Glyph.PhoneOff),
        AlertKind("messages", "Messages", Glyph.Message),
        AlertKind("codes", "Login codes", Glyph.Key),
        AlertKind("reminders", "Reminders", Glyph.Bell),
        AlertKind("scheduled", "Scheduled texts", Glyph.Clock),
    )

/** Android owns these choices, so Chirl shows the real state and opens the right page. */
private fun alertState(context: Context, id: String): String {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return "Off"
    return when (manager.getNotificationChannel(id)?.importance) {
        null -> "On, not used yet"
        NotificationManager.IMPORTANCE_NONE -> "Off"
        NotificationManager.IMPORTANCE_MIN,
        NotificationManager.IMPORTANCE_LOW -> "Silent"
        NotificationManager.IMPORTANCE_DEFAULT -> "Sound"
        else -> "Sound and pop-up"
    }
}

@Composable
internal fun AlertsScreen() {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose {}
    }
    fun open(id: String?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val known = id != null && manager.getNotificationChannel(id) != null
        launchExternal(
            context,
            Intent(
                    if (known) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                    else Settings.ACTION_APP_NOTIFICATION_SETTINGS
                )
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, id),
        )
    }
    PageColumn {
        key(round) {
            Column {
                alertKinds.forEach { kind ->
                    MenuRow(kind.icon, kind.title, alertState(context, kind.id)) { open(kind.id) }
                }
            }
        }
        Column {
            MenuRow(
                Glyph.Lock,
                "Lock screen",
                "Codes, notes and message text stay hidden there until you unlock.",
            ) {
                open(null)
            }
        }
        Footnote("To quiet one person, open their details or hold their conversation and choose Mute.")
    }
}
