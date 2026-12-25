package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import app.chirl.chat.nameOf
import app.chirl.reminders.editReminder
import app.chirl.reminders.pendingReminders
import app.chirl.smart.Stage
import app.chirl.smart.handover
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
    /** What it is in a sentence: "your train". */
    val said: String,
    /** The person asked for this one, so it has the reminder colour. */
    val asked: Boolean = false,
    /** What to tell the driver. Only the page shows it, never the first screen. */
    val code: String? = null,
)

private fun Coming.clock() = time?.format(DateTimeFormatter.ofPattern("HH:mm"))

/** "Saturday 07:15, coach C2", or "2 January 07:15" when it is more than a week away. */
internal fun Coming.line(): String =
    listOf(listOfNotNull(nextDay(day), clock()).joinToString(" "), detail).filter { it.isNotEmpty() }.joinToString(", ")

/** The end of a sentence: "on Saturday, 07:15", "tomorrow", "on 2 January". */
internal fun Coming.moment(): String =
    listOfNotNull(nextInline(day).let { if (it == "today" || it == "tomorrow") it else "on $it" }, clock()).joinToString(", ")

/** The same without the day, for a list that has the day beside it. */
internal fun Coming.inDay(): String =
    listOfNotNull(clock(), detail.ifEmpty { null }, code?.let { "code $it" }).joinToString(", ").replaceFirstChar(Char::uppercase)

/** What the texts and your own reminders say is ahead, soonest first. */
@Composable
internal fun comingUp(state: AppState): List<Coming> {
    val context = LocalContext.current
    return remember(state.journeys, state.parcels, state.codes, state.payments, state.reminders, state.prefs) {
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
                        "your " + t.kind.title.lowercase(),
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
                        (d.item ?: "Parcel").replaceFirstChar(Char::uppercase) + " arrives",
                        "from " + state.nameOf(parcel.message),
                        Screen(Page.Chat, parcel.message.number),
                        "a parcel",
                        code = parcel.handover(state.codes)?.spaced,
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
                        bill.owed(),
                        listOfNotNull((bill.money.amount?.show() ?: "amount unknown") + " due", bill.money.minimumDue?.let { "or at least " + it.show() }).joinToString(", "),
                        Screen(Page.Transaction, bill.id),
                        "the bill for " + bill.owedInline(),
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
                        "“" + reminder.text + "”",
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
    val next = coming.first()
    Column {
        SectionHead("Coming up", action = "See all") { go(Screen(Page.Upcoming)) }
        Wide {
            ChirlRow(
                AnnotatedString(next.title),
                it,
                // The code for a parcel stays on its own page.
                AnnotatedString(next.copy(code = null).inDay()),
                lead = { DayMark(next.day) },
                trail = { Onward() },
            ) {
                go(next.target)
            }
        }
    }
}

/** "26" over "Sat", or over "Jan" when it is more than a week away. */
@Composable
internal fun DayMark(day: LocalDate) {
    val today = LocalDate.now()
    DateMark(
        "${day.dayOfMonth}",
        if (day == today) "Today" else day.format(DateTimeFormatter.ofPattern(if (day < today.plusDays(7)) "EEE" else "MMM")),
        nextDay(day),
    )
}
