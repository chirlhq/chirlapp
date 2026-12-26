package app.chirl

import app.chirl.phone.heard
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.reminders.pendingReminders
import app.chirl.sms.Hold
import app.chirl.sms.Planned
import app.chirl.sms.canReply
import app.chirl.smart.Lane
import app.chirl.smart.Payment
import app.chirl.smart.WEEK
import app.chirl.smart.bills
import app.chirl.smart.brief
import app.chirl.smart.unanswered
import app.chirl.smart.wordsBefore
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/* What needs the person, and what is new. Plain rules over the state. The screens only draw them. */

/** Something worth doing next. */
internal sealed interface Nudge {
    /** Keeps its row the same while the list around it changes. */
    val key: String

    /** [calls] are all the missed ones that wait for the same answer, the newest first. */
    data class CallBack(val call: Interaction, val calls: List<Interaction> = listOf(call)) : Nudge {
        override val key
            get() = call.id
    }

    data class Reply(val message: Interaction) : Nudge {
        override val key
            get() = message.id
    }

    data class Bill(val payment: Payment) : Nudge {
        override val key
            get() = "bill-" + payment.id
    }

    /** A reminder that is due, or comes today or tomorrow. */
    data class Remind(val reminder: Reminder, val due: Boolean) : Nudge {
        override val key
            get() = "reminder-" + reminder.id
    }
}

private const val TWO_DAYS = 2 * 24 * 3_600_000L

/** How many days ahead a bill starts to need you. */
private const val BILL_DAYS = 4L

/**
 * What needs the person, the most important first: missed calls that rang, reminders that are due, bills, and what comes
 * today or tomorrow. A missed call ends when the two of you are in touch again.
 */
internal fun needs(state: AppState, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Nudge> {
    val pending = state.pendingReminders.sortedBy { it.dueAt }
    val covered = pending.map { it.sourceId }.toSet()
    val dismissed = state.prefs?.dismissed.orEmpty()
    fun open(event: Interaction) = event.id !in covered && event.id !in dismissed && event.number.isNotBlank()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    // Older ones no longer wait, and the history can be long.
    val waiting = unanswered(heard(state.events.takeWhile { now - it.timestamp <= WEEK }, state.silenced), now)
    val missed = waiting.map { it.first() }
    val calls = waiting.filter { open(it.first()) }.map { Nudge.CallBack(it.first(), it) }
    val due = pending.filter { it.dueAt <= now }.map { Nudge.Remind(it, true) }
    val bills = state.toPay(today).filter { it.money.due!! <= today.plusDays(BILL_DAYS) && it.id !in covered }.map { Nudge.Bill(it) }
    val ahead =
        pending
            // A call that was just put off is out of the way until its time.
            .filter { it.dueAt > now && it.kind != ReminderKind.Call && Instant.ofEpochMilli(it.dueAt).atZone(zone).toLocalDate() <= today.plusDays(1) }
            .map { Nudge.Remind(it, false) }
    // It stands in the list from the start, so that finishing a call never makes something new jump in.
    // Nor does a call that was put off turn into a question about an older text.
    val callers = missed.map { it.personId }.toSet()
    val reply = unanswered(state, now) { open(it) && it.personId !in callers }
    return calls + due + listOfNotNull(reply) + bills + ahead
}

/** The latest text from someone you know that you read but did not answer. A new one has a badge of its own. */
private fun unanswered(state: AppState, now: Long, open: (Interaction) -> Boolean): Nudge.Reply? =
    state.conversations
        .firstOrNull {
            val last = it.latest
            last.incoming && !last.unread && last.personId.isNotEmpty() && last.members.isEmpty() && last.code == null &&
                now - last.timestamp < TWO_DAYS && canReply(last.number) &&
                it.address !in state.prefs?.muted.orEmpty() && open(last)
        }
        ?.let { Nudge.Reply(it.latest) }

/** The one thing worth doing next. */
internal fun nudge(state: AppState, now: Long): Nudge? = needs(state, now).firstOrNull()

/** ", after “Call me later”", when their words came shortly before the call. */
internal fun afterWords(call: Interaction, events: List<Interaction>): String =
    wordsBefore(call, events)?.let { ", after “" + brief(it.summary, 26) + "”" }.orEmpty()

/** Call them back, or answer them, at [at]. It keeps its clock time in another time zone. */
internal fun laterReminder(event: Interaction, name: String, at: LocalDateTime): Reminder =
    Reminder(
        UUID.randomUUID().toString(),
        if (event.missed) "Call $name back" else "Reply to $name",
        at.millis(),
        event.personId,
        if (event.personId.isEmpty()) event.number else "",
        if (event.missed) ReminderKind.Call else ReminderKind.Personal,
        event.id,
        wall = at.toString(),
    )

/** What came since the person last cleared it. Each list has its newest first. */
internal class News(
    val missed: List<List<Interaction>>,
    val held: List<Planned>,
    val bills: List<Payment>,
    val texts: List<List<Interaction>>,
    val due: List<Reminder>,
) {
    val count
        get() = missed.size + held.size + bills.size + texts.size + due.size

    private val times: List<Long>
        get() =
            missed.map { it.first().timestamp } + held.map { it.at } + bills.map { it.message.timestamp } +
                texts.map { it.first().timestamp } + due.map { it.dueAt }

    /** True when something came after [seen], the last look at this page. */
    fun since(seen: Long) = times.any { it > seen }

    /** "5 things since this morning". Null when there is nothing. */
    fun words(now: Long, zone: ZoneId): String? {
        val first = times.minOrNull() ?: return null
        val at = Instant.ofEpochMilli(first).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = at.toLocalDate()
        val from = if (day == today) (if (at.hour < 12) "this morning" else "today") else dayWords(day, today).removePrefix("on ")
        return (if (count == 1) "1 thing" else "$count things") + (if (from == "today") " today" else " since $from")
    }
}

/** Calls, texts, bills, reminders and texts that did not go out. Only the last week counts as new. */
internal fun news(state: AppState, now: Long, today: LocalDate = LocalDate.now()): News {
    val dismissed = state.prefs?.dismissed.orEmpty()
    // What Chirl kept quiet is listed in Calls. It is not news.
    val open = heard(state.events.takeWhile { now - it.timestamp < WEEK }, state.silenced).filter { (it.missed || it.unread) && it.id !in dismissed }
    return News(
        open.filter { it.missed }.groupBy { it.personId.ifEmpty { it.address.ifEmpty { it.number } } }.values.toList(),
        (state.planned as? Content.Ready)?.value.orEmpty().filter { it.hold != Hold.None }.sortedByDescending { it.at },
        state.money.bills(today, dismissed).filter { it.money.due!! <= today.plusDays(7) && it.message.timestamp > (state.prefs?.newsCleared ?: 0) },
        // Offers never ask for attention. They wait in Messages.
        open.filter { !it.missed && !it.id.startsWith("call-") && state.lanes[it.address] != Lane.Offers }.groupBy { it.address }.values.toList(),
        state.pendingReminders.filter { it.dueAt <= now }.sortedByDescending { it.dueAt },
    )
}

/** What became of a text that was planned, and why. */
internal fun heldWords(hold: Hold, name: String): Pair<String, String> =
    when (hold) {
        Hold.Unsure -> "A text to $name may have been sent" to "Look in the conversation first."
        Hold.Restored -> "A text to $name waits for you" to "It came from a backup. Look at it before it goes out."
        else -> "A text to $name wasn’t sent" to hold.why.removePrefix("Not sent. ")
    }
