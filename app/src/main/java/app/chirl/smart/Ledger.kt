package app.chirl.smart

import app.chirl.Interaction
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** A payment or bill that a text describes. Nothing here is more certain than its [message]. */
data class Payment(
    val message: Interaction,
    val money: MoneyText,
    /** What the bank or shop calls itself. */
    val name: String = friendlySender(message.number, listOf(message.label)),
) {
    val id
        get() = message.id

    /** How [kind] reads in a list when the text names nobody. */
    val sender
        get() = senderName(message.number)
}

/** VM-HDFCBK-S is HDFCBK. The other letters only say which carrier route brought it. */
fun senderName(number: String): String {
    val parts = number.split('-')
    val start = if (parts.size > 1 && parts[0].length == 2) 1 else 0
    val end = if (parts.size - start > 1 && parts.last().length == 1) parts.size - 1 else parts.size
    return parts.subList(start, end).joinToString("-").ifBlank { number }
}

/** A friend who writes "I paid ₹200" is not a bank, so only services count. */
internal fun fromService(event: Interaction) = event.personId.isEmpty() && isService(event.number)

/** A bank, shop or carrier: a sender ID such as JM-JIONET-S, or a short code. People have full numbers. */
fun isService(number: String) = number.any(Char::isLetter) || number.count(Char::isDigit) in 3..6

private val known = ConcurrentHashMap<String, Pair<Int, MoneyText?>>()

private fun read(event: Interaction, zone: ZoneId): MoneyText? {
    val mark = event.label.hashCode()
    known[event.id]?.let { (old, money) -> if (old == mark) return money }
    return readMoney(event.label, event.number, event.timestamp, zone).also {
        known[event.id] = mark to it
    }
}

/** [messages] newest first. A second text about the same payment is left out. */
fun ledger(messages: List<Interaction>, zone: ZoneId, names: Map<String, String> = senderNames(messages)): List<Payment> {
    val references = HashSet<String>()
    val notices = HashSet<List<Any?>>()
    val kept = ArrayList<Payment>()
    for (event in messages) {
        if (!event.incoming || event.code != null || event.media.isNotEmpty() || !fromService(event))
            continue
        val money = read(event, zone) ?: continue
        val reference = money.reference?.lowercase()
        if (reference != null && reference in references) continue
        val notice = money.kind == MoneyKind.Bill || money.kind == MoneyKind.Reminder
        if (notice && money.due != null) {
            val key = listOf(senderName(event.number), money.amount, money.account, money.due)
            if (!notices.add(key)) continue
        } else {
            val again =
                kept.asReversed()
                    .takeWhile { it.message.timestamp - event.timestamp <= 600_000 }
                    .any { sameMoney(it.money, it.message.timestamp, money, event.timestamp) }
            if (again) continue
        }
        reference?.let(references::add)
        kept += Payment(event, money, names[senderName(event.number)] ?: event.number)
    }
    return kept
}

/**
 * What is still to pay, the soonest first: what the texts say, without what the person marked as
 * paid. [money] has the corrections in it. A card may be in both lists. Its newest statement in
 * [cards] is the one that counts.
 */
fun toPay(money: List<Payment>, cards: List<Payment>, today: LocalDate, done: Set<String>): List<Payment> {
    val open = cards.filter { it.id !in done }
    val asked = open.map { it.id }.toSet()
    val cleared = money.filter { it.money.kind == MoneyKind.Bill && it.money.channel == Channel.Card && it.id !in asked }.map { it.id }.toSet()
    return (open + money.bills(today, done).filter { it.id !in cleared }).distinctBy { it.id }.sortedBy { it.money.due }
}

/** Applies what the person corrected. "None" means that the text is not about money at all. */
fun List<Payment>.corrected(fixes: Map<String, String>, zone: ZoneId = ZoneId.systemDefault()): List<Payment> =
    if (fixes.isEmpty()) this
    else
        mapNotNull { payment ->
            when (val fix = fixes[payment.id]) {
                null -> payment
                "None" -> null
                else ->
                    MoneyKind.entries.find { it.name == fix }
                        ?.let { payment.copy(money = payment.money.readAs(it, payment.message.label, payment.message.timestamp, zone)) }
                        ?: payment
            }
        }

/** Bills that are still ahead, the next one first. */
fun List<Payment>.bills(today: LocalDate, done: Set<String>): List<Payment> =
    filter { it.money.due?.let { due -> due >= today } == true && it.id !in done }
        .sortedBy { it.money.due }

/**
 * Credit cards still to pay, the soonest first: one per card, from its newest statement. Payments
 * to that card after the statement that add up to the total clear it. An unpaid card stays three
 * days past its due date, so a missed one is still seen.
 */
fun cardDues(payments: List<Payment>, today: LocalDate): List<Payment> {
    val statements =
        payments.filter { it.money.kind == MoneyKind.Bill && it.money.channel == Channel.Card && it.money.due != null }
    return statements
        .groupBy { it.money.account ?: it.message.number }
        .mapNotNull { (card, same) ->
            val newest = same.maxBy { it.message.timestamp }
            val paid =
                payments
                    .filter {
                        it.money.kind == MoneyKind.Received &&
                            it.money.account == card &&
                            it.message.timestamp > newest.message.timestamp
                    }
                    .sumOf { it.money.amount?.minor ?: 0 }
            val total = newest.money.amount?.minor
            newest.takeUnless { total != null && paid >= total || total == null && paid > 0 }
        }
        .filter { it.money.due!! >= today.minusDays(3) }
        .sortedBy { it.money.due }
}
