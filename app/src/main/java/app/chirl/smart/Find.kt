package app.chirl.smart

import app.chirl.Interaction
import app.chirl.Note
import app.chirl.Person
import app.chirl.matches
import app.chirl.numbers
import app.chirl.talkSeconds
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import java.time.Month
import java.time.ZoneId

data class Found(
    val people: List<Person> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val notes: List<Note> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val events: List<Interaction> = emptyList(),
) {
    val empty
        get() = people.isEmpty() && payments.isEmpty() && notes.isEmpty() && reminders.isEmpty() && events.isEmpty()
}

data class Library(
    val people: List<Person>,
    val payments: List<Payment>,
    val notes: List<Note>,
    val reminders: List<Reminder>,
    val events: List<Interaction>,
)

/** A long call, in seconds: ten minutes. */
private const val LONG = 600

private val Interaction.call
    get() = id.startsWith("call-")

private val Interaction.outgoing
    get() = call && label.startsWith("Outgoing")

/**
 * Understands plain phrases such as "missed calls" or "UPI payments today". Everything else is an
 * ordinary word search. A person called "April" is still found, because names use the raw text.
 */
fun find(text: String, all: Library, now: Long, zone: ZoneId): Found {
    val raw = text.trim()
    if (raw.isEmpty()) return Found()
    // "Calls from April" is about the person when there is one. "Calls in April" is the month.
    val tokens = raw.split(Regex("\\s+"))
    val named =
        tokens.filterIndexed { i, word ->
            tokens.getOrNull(i - 1)?.equals("in", true) != true &&
                Month.entries.any { it.name.equals(word, true) } &&
                all.people.any { p -> p.name.split(' ').any { it.equals(word, true) } }
        }
    val query =
        readQuery((tokens - named.toSet()).joinToString(" "), now, zone)
            .let { it.copy(words = it.words + named) }
    val people = all.people.filter { it.matches(raw) }
    val names = all.people.associateBy { it.id }
    fun inside(time: Long) =
        (query.from == null || time >= query.from) && (query.until == null || time < query.until)

    // "Notes about birthdays" also finds "Birthday 12 March".
    fun said(vararg fields: String?) =
        query.words.all { word ->
            val one = if (word.length > 4) word.removeSuffix("s") else word
            fields.any { it?.contains(one, true) == true }
        }

    fun event(e: Interaction, topic: Boolean) =
        topic && inside(e.timestamp) && said(e.label, e.number, names[e.personId]?.name)

    fun plain() =
        all.events.filter { it.label.contains(raw, true) || it.number.contains(raw) }

    fun paid(vararg kinds: MoneyKind) =
        all.payments.filter {
            it.money.kind in kinds &&
                inside(it.message.timestamp) &&
                (!query.channelUpi || it.money.channel == Channel.Upi) &&
                said(it.message.label, it.sender)
        }
    if (query.topic == null && query.from == null && !query.channelUpi)
        return Found(
            people,
            notes = all.notes.filter { it.text.contains(raw, true) },
            reminders = all.reminders.filter { it.pending && it.text.contains(raw, true) },
            events = plain(),
        )
    return when (query.topic) {
        Topic.Calls -> Found(people, events = all.events.filter { event(it, it.call) })
        Topic.MissedCalls ->
            Found(people, events = all.events.filter { event(it, it.call && it.missed) })
        Topic.LongCalls ->
            Found(people, events = all.events.filter { event(it, it.call && (talkSeconds(it.label) ?: 0) >= LONG) })
        Topic.IncomingCalls ->
            Found(people, events = all.events.filter { event(it, it.call && !it.outgoing) })
        Topic.OutgoingCalls ->
            Found(
                people,
                events = all.events.filter { event(it, it.outgoing) },
            )
        Topic.Messages -> Found(people, events = all.events.filter { event(it, !it.call) })
        Topic.UnreadMessages ->
            Found(people, events = all.events.filter { event(it, !it.call && it.unread) })
        Topic.Photos ->
            Found(people, events = all.events.filter { event(it, it.media.any { m -> m.image }) })
        Topic.Codes -> Found(people, events = all.events.filter { event(it, it.code != null) })
        Topic.Payments -> Found(people, paid(MoneyKind.Spent, MoneyKind.Received))
        Topic.MoneySpent -> Found(people, paid(MoneyKind.Spent))
        Topic.MoneyReceived -> Found(people, paid(MoneyKind.Received))
        Topic.Bills -> Found(people, paid(MoneyKind.Bill, MoneyKind.Reminder))
        Topic.Notes ->
            Found(
                people,
                notes =
                    all.notes.filter {
                        inside(it.timestamp) && said(it.text, names[it.personId]?.name)
                    },
            )
        Topic.Reminders,
        Topic.Birthdays ->
            Found(
                people,
                reminders =
                    all.reminders.filter {
                        it.pending &&
                            inside(it.dueAt) &&
                            (query.topic == Topic.Reminders || it.kind == ReminderKind.Birthday) &&
                            said(it.text, names[it.personId]?.name)
                    },
            )
        null ->
            if (query.channelUpi) Found(people, paid(MoneyKind.Spent, MoneyKind.Received))
            else Found(people, events = all.events.filter { event(it, true) })
    }
}
