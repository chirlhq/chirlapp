package app.chirl.smart

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What was spent on the days [from] to [to] of a month. */
data class Week(val from: Int, val to: Int, val spent: Amount)

/**
 * One month of spending, as far as the texts say. [texts] is how many of them were read for it.
 * [others] were spent in another currency, so they are not in [total].
 */
data class Spending(val total: Amount, val texts: Int, val weeks: List<Week>, val others: Int = 0)

private fun Payment.day(zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(message.timestamp).atZone(zone).toLocalDate()

/**
 * The month of [today] up to that day, in weeks that start on the 1st, 8th, 15th, 22nd and 29th. Sums of different
 * currencies cannot be added, so only the one that most texts use counts.
 */
fun spending(payments: List<Payment>, today: LocalDate, zone: ZoneId): Spending {
    val month = payments.filter { it.day(zone).let { day -> day.year == today.year && day.month == today.month && day <= today } }
    val spent = month.filter { it.money.kind == MoneyKind.Spent && it.money.amount != null }
    val currency = spent.groupingBy { it.money.amount!!.currency }.eachCount().maxByOrNull { it.value }?.key ?: "INR"
    val counted = spent.filter { it.money.amount!!.currency == currency }
    fun sum(list: List<Payment>) = Amount(list.sumOf { it.money.amount!!.minor }, currency)
    val weeks =
        (1..today.dayOfMonth step 7).map { from ->
            val to = minOf(from + 6, today.dayOfMonth)
            Week(from, to, sum(counted.filter { it.day(zone).dayOfMonth in from..to }))
        }
    return Spending(sum(counted), month.size, weeks, spent.size - counted.size)
}

private fun accountKind(list: List<Payment>) = if (list.any { it.money.channel == Channel.Card }) "card" else "account"

/** "Novabank card 4021". Null when the text names no account. */
fun Payment.accountName(): String? =
    money.account?.let { writtenName(sender, message.label) + " " + accountKind(listOf(this)) + " " + it.takeLast(4) }

/** One account or card as the bank's texts name it. */
data class Account(val name: String, val payments: List<Payment>)

/** Payments by account, the one used last first. A text that names no account is left out. */
fun accounts(payments: List<Payment>): List<Account> =
    payments
        .filter { it.money.account != null && (it.money.kind == MoneyKind.Spent || it.money.kind == MoneyKind.Received) }
        .groupBy { it.sender to it.money.account!!.takeLast(4) }
        .map { (key, list) ->
            val (bank, digits) = key
            val name = list.firstNotNullOfOrNull { p -> writtenName(bank, p.message.label).takeIf { it != bank } } ?: bank
            Account("$name ${accountKind(list)} $digits", list.sortedByDescending { it.message.timestamp })
        }
        .sortedByDescending { it.payments.first().message.timestamp }

/** Bills from the same sender before [bill], the newest first. */
fun earlierBills(bill: Payment, payments: List<Payment>): List<Payment> =
    payments
        .filter {
            it.id != bill.id &&
                it.money.kind == MoneyKind.Bill &&
                it.sender == bill.sender &&
                it.money.account == bill.money.account &&
                it.message.timestamp < bill.message.timestamp
        }
        .sortedByDescending { it.message.timestamp }

/** How much more or less [bill] asks than the one before it. Null when that cannot be said. */
fun moreThan(bill: Payment, before: Payment): Long? {
    val now = bill.money.amount ?: return null
    val old = before.money.amount ?: return null
    return if (now.currency == old.currency) now.minor - old.minor else null
}

/** Money that went to the same place before [payment], or came from it, the newest first. */
fun hereBefore(payment: Payment, payments: List<Payment>): List<Payment> {
    val party = payment.money.party ?: return emptyList()
    return payments
        .filter {
            it.id != payment.id &&
                it.money.kind == payment.money.kind &&
                it.money.party.equals(party, ignoreCase = true) &&
                it.message.timestamp < payment.message.timestamp
        }
        .sortedByDescending { it.message.timestamp }
}

/**
 * Everything that waits, in one line. [total] is null when the bills are in different currencies.
 * [open] means that a text named no amount, so there is more to pay than the total says.
 */
data class DueTogether(val total: Amount?, val first: LocalDate, val sameDay: Boolean, val open: Boolean)

/** [bills] must have their due days, as [toPay] gives them. */
fun dueTogether(bills: List<Payment>): DueTogether? {
    val days = bills.mapNotNull { it.money.due }
    val known = bills.mapNotNull { it.money.amount }
    val currency = known.map { it.currency }.distinct().singleOrNull()
    return DueTogether(
        currency?.let { Amount(known.sumOf { sum -> sum.minor }, it) },
        days.minOrNull() ?: return null,
        days.distinct().size == 1,
        known.size < bills.size,
    )
}
