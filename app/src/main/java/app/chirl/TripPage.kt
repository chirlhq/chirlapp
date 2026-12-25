package app.chirl

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.chat.copyText
import app.chirl.look.*
import app.chirl.reminders.Reminder
import app.chirl.smart.Trip
import app.chirl.smart.TripKind
import app.chirl.sms.LineChoice
import app.chirl.sms.smsLine
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** Indian Railways answers a text with a PNR at this number. */
private const val RAILWAY = "139"

/** Coach "C2" and seat "41". A plain seat has no coach. */
internal fun Trip.place(): Pair<String?, String?> =
    seat?.split(' ')?.let { if (it.size == 2) it[0] to it[1] else null to seat } ?: (null to null)

internal fun Trip.route() = if (from != null && to != null) "$from to $to" else null

internal fun TripKind.icon() =
    when (this) {
        TripKind.Train -> Glyph.Train
        TripKind.Flight -> Glyph.Plane
        TripKind.Bus -> Glyph.Bus
    }

private fun Trip.words(): String {
    val (coach, seat) = place()
    return listOfNotNull(
            route() ?: kind.title,
            day?.let(::fullDay),
            time?.let { "leaves " + it.format(CLOCK) },
            number?.let { kind.title + " " + it },
            coach?.let { "coach $it" },
            seat?.let { "seat $it" },
            "PNR $pnr",
        )
        .joinToString(", ")
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

/** The ticket, read from its texts. Works with no internet, on the platform too. */
@Composable
internal fun TripScreen(pnr: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val journey = state.journeys.find { it.trip.pnr == pnr }
    if (journey == null) {
        if (state.messages !is Content.Ready && state.messages !is Content.Empty) TextsMissing(state, model::retry)
        else EmptyState(Art.Trays, "This trip is over", "Its texts are still in Messages.")
        return
    }
    val trip = journey.trip
    PageHead("Your " + trip.kind.title.lowercase()) {
        SpringIconButton({ shareWords(context, trip.words()) }) { Icon(Glyph.Share, "Send the trip to someone") }
    }
    PageBody(0.dp) {
        val (coach, seat) = trip.place()
        Ticket(
            trip.day?.let(::fullDay) ?: "No day in the text",
            listOfNotNull(trip.kind.title, trip.number).joinToString(" "),
            trip.from?.takeIf { trip.to != null } ?: trip.kind.title,
            trip.to?.takeIf { trip.from != null },
            trip.time?.format(CLOCK),
            listOfNotNull(
                coach?.let { Stub("Coach", it) },
                seat?.let { Stub("Seat", it) },
                (if (trip.cancelled) "Cancelled" else trip.status)?.let { Stub("Status", it, trip.cancelled) },
            ),
        )
        Spacer(Modifier.height(6.dp))
        CopyRow(inGroups(pnr), "PNR, tap to copy") { copyText(context, pnr) }
        val leaves = trip.day?.let { day -> trip.time?.let { day.atTime(it) } }
        if (!trip.cancelled) LeaveReminder(trip, leaves, state, model)
        if (trip.day != null && !trip.cancelled)
            PlainRow(Glyph.Calendar, AnnotatedString("Add to calendar")) {
                // Android counts whole days in UTC, wherever the phone is.
                val start = leaves?.millis() ?: trip.day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                launchExternal(
                    context,
                    Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, trip.route() ?: trip.kind.title)
                        .putExtra(CalendarContract.Events.DESCRIPTION, trip.words())
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, leaves == null),
                )
            }
        if (trip.kind == TripKind.Train && !trip.cancelled && pnr.length == 10 && pnr.all(Char::isDigit)) SeatStatus(pnr, state, model, go)
        val message = journey.message
        TextFold(message.label, message.number + ", " + lastDay(dayOf(message.timestamp))) { go(Screen(Page.Chat, message.number, message.id)) }
    }
}

/** Something to copy with one tap. Its own line says that it did. */
@Composable
private fun CopyRow(words: String, detail: String, copy: () -> Unit) {
    var done by remember { mutableIntStateOf(0) }
    LaunchedEffect(done) {
        if (done > 0) {
            delay(2_000)
            done = 0
        }
    }
    PlainRow(
        if (done > 0) Glyph.Check else Glyph.Copy,
        AnnotatedString(words),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        detail = if (done > 0) "Copied" else detail,
    ) {
        copy()
        done++
    }
}

/** Two hours is enough to reach most stations and airports. A reminder with another time keeps it. */
@Composable
private fun LeaveReminder(trip: Trip, leaves: LocalDateTime?, state: AppState, model: ConnectModel) {
    val source = "trip:" + trip.pnr
    val set = (state.reminders as? Content.Ready)?.value.orEmpty().filter { it.pending && it.sourceId == source }
    val warn = leaves?.minusHours(2)?.takeIf { it.millis() > System.currentTimeMillis() }
    val at = set.minOfOrNull { it.dueAt } ?: warn?.millis() ?: return
    val time = localTime(at)
    PlainRow(
        Glyph.Bell,
        AnnotatedString("Reminder at $time"),
        Modifier.toggleable(set.isNotEmpty(), role = Role.Switch) { on ->
            if (!on) model.changeReminders({ set.forEach { delete(it.id) } }) { if (!it) model.notices.fail("Couldn’t change the reminder. Try again.") }
            else {
                val reminder =
                    Reminder(
                        // The trip names it, so two quick taps make one reminder.
                        source,
                        "Leave for " + (trip.route() ?: ("your " + trip.kind.title.lowercase())),
                        at,
                        sourceId = source,
                    )
                model.changeReminders({ put(reminder) }) { if (!it) model.notices.fail("Couldn’t save the reminder. Try again.") }
            }
        },
        detail = if (at == leaves?.minusHours(2)?.millis()) "2 hours before it leaves" else fullDay(dayOf(at)),
        trail = { Toggle(set.isNotEmpty()) },
    )
}

/** Asks the railway by text, and only after a tap. Its answer is read like any other text. */
@Composable
private fun SeatStatus(pnr: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val asked =
        state.events.firstOrNull {
            !it.id.startsWith("call-") && !it.incoming && it.address == RAILWAY && it.label.contains(pnr) && System.currentTimeMillis() - it.timestamp < 15 * 60_000
        }
    var sending by remember { mutableStateOf(false) }
    val ask = "PNR $pnr"
    val button: @Composable (Modifier) -> Unit = { place ->
        SpringTonalButton(
            {
                when (val line = smsLine(context, state.prefs?.lines?.get(RAILWAY))) {
                    is LineChoice.Ready -> {
                        sending = true
                        model.sendMessage(RAILWAY, ask, emptyList(), line.id) { saved ->
                            sending = false
                            if (!saved) model.notices.fail("Couldn’t send the text. Try again.")
                        }
                    }
                    // Two SIMs and no choice yet: the conversation asks which one to use.
                    else -> {
                        model.suggestDraft(RAILWAY, ask)
                        go(Screen(Page.Chat, RAILWAY))
                    }
                }
            },
            place.heightIn(min = 48.dp),
            enabled = !sending,
            shape = Corners.button(48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Text("Text 139", style = MaterialTheme.typography.labelLarge)
        }
    }
    SectionHead("Is my seat confirmed?")
    PlainRow(
        Glyph.Message,
        AnnotatedString(if (asked != null) "You asked at " + asked.time else "Ask by text"),
        detail =
            if (asked != null) "The answer shows on the ticket when it comes"
            else "Chirl reads you the answer. Your carrier may charge",
        trail = if (asked != null || cramped()) null else ({ button(Modifier) }),
    )
    if (asked == null && cramped()) button(Modifier.fillMaxWidth())
}
