package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.reminders.editReminder
import app.chirl.reminders.pendingReminders
import app.chirl.smart.Stage
import app.chirl.smart.show
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** One thing ahead: a journey, a parcel, a bill or a reminder. [target] is where it came from. */
internal data class Coming(
    val id: String,
    val day: LocalDate,
    val time: LocalTime?,
    val icon: ImageVector,
    val title: String,
    /** The part after the time, such as the seat. */
    val detail: String,
    val target: Screen,
    /** The person asked for this one, so it has the reminder colour. */
    val asked: Boolean = false,
)

private fun Coming.clock() = time?.format(DateTimeFormatter.ofPattern("HH:mm"))

/** "Saturday 07:15, coach C2", or "2 January 07:15" when it is more than a week away. */
internal fun Coming.line(): String =
    listOf(listOfNotNull(nextDay(day), clock()).joinToString(" "), detail).filter { it.isNotEmpty() }.joinToString(", ")

/** The same without the day, for a list that has the day beside it. */
private fun Coming.inDay(): String =
    listOfNotNull(clock(), detail.ifEmpty { null }).joinToString(", ").replaceFirstChar(Char::uppercase)

/** What the texts and your own reminders say is ahead, soonest first. */
@Composable
internal fun comingUp(state: AppState): List<Coming> {
    val context = LocalContext.current
    return remember(state.journeys, state.parcels, state.payments, state.reminders, state.prefs) {
        val today = LocalDate.now()
        buildList {
            state.journeys.filter { !it.trip.cancelled }.forEach { journey ->
                val t = journey.trip
                val day = t.day ?: return@forEach
                add(
                    Coming(
                        "trip-" + t.pnr,
                        day,
                        t.time,
                        t.kind.icon(),
                        t.route() ?: t.kind.title,
                        t.place().let { (coach, seat) ->
                            listOfNotNull(coach?.let { "coach $it" }, seat?.let { "seat $it" }).joinToString(", ")
                        }.ifEmpty { "PNR " + t.pnr },
                        Screen(Page.Trip, t.pnr),
                    )
                )
            }
            state.parcels.forEach { parcel ->
                val d = parcel.delivery
                val day = if (d.stage == Stage.OutForDelivery) today else d.expected
                if (day == null || day < today || d.stage == Stage.Delivered || d.stage == Stage.Missed) return@forEach
                add(
                    Coming(
                        "parcel-" + parcel.message.id,
                        day,
                        null,
                        Glyph.Box,
                        (d.item ?: "Parcel").replaceFirstChar(Char::uppercase),
                        "arriving, " + parcel.message.number,
                        Screen(Page.Chat, parcel.message.number),
                    )
                )
            }
            state.toPay(today).filter { it.money.due!! >= today }.forEach { bill ->
                add(
                    Coming(
                        "bill-" + bill.id,
                        bill.money.due!!,
                        null,
                        if (bill.money.channel == app.chirl.smart.Channel.Card) Glyph.Card else Glyph.Receipt,
                        bill.title(),
                        listOfNotNull("bill due", bill.money.minimumDue?.let { "minimum " + it.show() }).joinToString(", "),
                        Screen(Page.Transaction, bill.id),
                    )
                )
            }
            val now = System.currentTimeMillis()
            state.pendingReminders.filter { it.dueAt > now }.forEach { reminder ->
                add(
                    Coming(
                        "reminder-" + reminder.id,
                        dayOf(reminder.dueAt),
                        java.time.Instant.ofEpochMilli(reminder.dueAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime(),
                        Glyph.Bell,
                        reminder.text,
                        state.directory.person(reminder.personId)?.name.orEmpty(),
                        editReminder(reminder),
                        asked = true,
                    )
                )
            }
        }
            .sortedWith(compareBy<Coming> { it.day }.thenBy(nullsLast()) { it.time })
    }
}

/** The next thing ahead, on Activity. */
@Composable
internal fun ComingPanel(coming: List<Coming>, go: (Screen) -> Unit) {
    Column {
        SectionHead("Coming up", action = "See all") { go(Screen(Page.Upcoming)) }
        val next = coming.first()
        Column { MenuRow(next.icon, next.title, next.line(), warm = next.asked) { go(next.target) } }
    }
}

/** Everything ahead, day by day, with the date standing beside its rows. */
@Composable
internal fun UpcomingScreen(state: AppState, go: (Screen) -> Unit) {
    val coming = comingUp(state)
    val days = remember(coming) { coming.groupBy { it.day }.toList() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (days.isEmpty() && (state.messages == Content.Loading || state.reminders == Content.Loading)) item { Loading() }
        else if (days.isEmpty())
            item {
                EmptyState(
                    Art.Bell,
                    "Nothing coming up",
                    "Trips, parcels and bills from your texts appear here, with your reminders.",
                )
            }
        else
            item {
                Text(
                    "Found in your texts and reminders. Chirl reminds you without being asked.",
                    Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        days.forEach { (day, list) ->
            item(key = day.toString()) {
                Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp)) {
                    DayMark(day)
                    Column(Modifier.weight(1f)) {
                        list.forEach { MenuRow(it.icon, it.title, it.inDay(), warm = it.asked, trail = {}) { go(it.target) } }
                    }
                }
            }
        }
    }
}

/** "26" over "Sat", or over "Jan" when it is more than a week away. */
@Composable
private fun DayMark(day: LocalDate) {
    val today = LocalDate.now()
    Capped {
        Column(
            Modifier.width(46.dp).padding(top = 12.dp).semantics(mergeDescendants = true) {
                heading()
                contentDescription = nextDay(day)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("${day.dayOfMonth}", Modifier.silent(), style = MaterialTheme.typography.titleLarge.copy(fontSize = 27.sp, lineHeight = 30.sp))
            Text(
                if (day == today) "Today" else day.format(DateTimeFormatter.ofPattern(if (day < today.plusDays(7)) "EEE" else "MMM")),
                Modifier.silent(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
