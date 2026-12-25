package app.chirl

import app.chirl.look.*
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.chat.copyText
import app.chirl.reminders.Reminder
import app.chirl.smart.Trip
import app.chirl.smart.TripKind
import app.chirl.sms.LineChoice
import app.chirl.sms.smsLine
import java.time.format.DateTimeFormatter

/** Indian Railways answers a text with a PNR at this number. */
private const val RAILWAY = "139"

/** "412 555 8890". Easier to read out at a counter. */
private fun spacedPnr(pnr: String) =
    if (pnr.length == 10 && pnr.all(Char::isDigit)) pnr.take(3) + " " + pnr.substring(3, 6) + " " + pnr.drop(6) else pnr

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
    fun send() {
        model.share(trip.words(), emptyList())
        go(Screen(Page.NewMessage))
    }
    PageHead {
        SpringIconButton({
            launchExternal(
                context,
                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, trip.words()), null),
            )
        }) {
            Icon(Glyph.Share, "Share this trip")
        }
    }
    PageBody {
        Ticket(trip)
        Row(
            Modifier.fillMaxWidth().framed().padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Faint("PNR", 13)
                Text(spacedPnr(pnr), style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontFeatureSettings = "tnum"))
            }
            CopyDot("Copy PNR") { copyText(context, pnr) }
        }
        if (trip.kind == TripKind.Train && !trip.cancelled && pnr.length == 10 && pnr.all(Char::isDigit)) SeatStatus(pnr, state, model, go)
        // Two hours is enough to reach most stations and airports.
        val leaves = trip.day?.let { day -> trip.time?.let { day.atTime(it) } }
        val warn = leaves?.minusHours(2)?.takeIf { it.millis() > System.currentTimeMillis() }
        val source = "trip:$pnr"
        val set = (state.reminders as? Content.Ready)?.value?.any { it.pending && it.sourceId == source } == true
        Joined(
            buildList {
                if (warn != null) {
                    val at = warn.format(CLOCK)
                    add(
                        Part(if (set) "Reminder set" else at, Glyph.Bell, if (set) "Reminder set" else "Remind me at $at", enabled = !set) {
                            val reminder =
                                Reminder(
                                    // The trip names it, so two quick taps make one reminder.
                                    source,
                                    "Leave for " + (trip.route() ?: ("your " + trip.kind.title.lowercase())),
                                    warn.millis(),
                                    sourceId = source,
                                )
                            model.changeReminders({ put(reminder) }) { saved ->
                                if (saved)
                                    model.notices.offer("Reminder set for $at", "Undo") { model.changeReminders({ delete(reminder.id) }) {} }
                                else model.notices.fail("Couldn’t save the reminder. Try again.")
                            }
                        }
                    )
                }
                if (trip.day != null)
                    add(
                        Part("Calendar", Glyph.Calendar, "Add to calendar") {
                            // Android counts whole days in UTC, wherever the phone is.
                            val start =
                                leaves?.millis() ?: trip.day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                            launchExternal(
                                context,
                                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                                    .putExtra(CalendarContract.Events.TITLE, trip.route() ?: trip.kind.title)
                                    .putExtra(CalendarContract.Events.DESCRIPTION, trip.words())
                                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                                    .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, leaves == null),
                            )
                        }
                    )
                add(Part("Send to", Glyph.Forward) { send() })
            },
            main = -1,
            tall = true,
        )
        val message = journey.message
        Original(message.number, lastDay(dayOf(message.timestamp)), message.label) { go(Screen(Page.Chat, message.number, message.id)) }
    }
}

@Composable
private fun Ticket(trip: Trip) {
    val colors = MaterialTheme.colorScheme
    val (coach, seat) = trip.place()
    val facts =
        listOfNotNull(
            trip.time?.let { "Leaves" to it.format(CLOCK) },
            coach?.let { "Coach" to it },
            seat?.let { "Seat" to it },
            (if (trip.cancelled) "Cancelled" else trip.status)?.let { "Status" to it },
        )
    SpeakCard(
        Modifier.padding(top = 4.dp),
        color = if (trip.cancelled) colors.errorContainer else colors.primary,
        ink = if (trip.cancelled) colors.onErrorContainer else colors.onPrimary,
        shape = RoundedTicket,
        padding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 22.dp),
        gap = 20.dp,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(trip.day?.let(::fullDay) ?: "No day in the text", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(trip.kind.title, trip.number).joinToString(" "), style = MaterialTheme.typography.titleSmall)
        }
        Text(
            if (trip.from != null && trip.to != null) trip.from + "\nto " + trip.to else trip.kind.title,
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 43.sp, letterSpacing = (-.03).em),
        )
        if (facts.isNotEmpty())
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp)) {
                facts.forEach { (name, value) ->
                    Column(Modifier.padding(end = 10.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
                        Text(name, style = MaterialTheme.typography.bodySmall)
                        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 26.sp))
                    }
                }
            }
    }
}

private val RoundedTicket = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp, bottomEnd = 34.dp, bottomStart = 8.dp)

/** Asks the railway by text, and only after a tap. Its answer is read like any other text. */
@Composable
private fun SeatStatus(pnr: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val asked =
        state.events.firstOrNull {
            !it.id.startsWith("call-") && !it.incoming && it.address == RAILWAY && it.label.contains(pnr) && System.currentTimeMillis() - it.timestamp < 15 * 60_000
        }
    var sending by remember { mutableStateOf(false) }
    SpeakCard(shape = Corners.SmallCard, padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp), gap = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Is my seat confirmed?", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp))
            Text(
                if (asked != null) "You asked 139 at " + asked.time + ". The answer shows on the ticket when it comes."
                else "Chirl can text 139 and read the answer. Works with no internet. Your carrier may charge.",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Normal, lineHeight = 21.sp),
            )
        }
        val ask = "PNR $pnr"
        SpringButton(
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
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = !sending && asked == null,
        ) {
            Icon(Glyph.Message, null, Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Text("Text 139 for the status")
        }
    }
}
