package app.chirl.smart

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What was spent on the days [from] to [to] of a month. */
data class Week(val from: Int, val to: Int, val spent: Amount)

/** One month of spending, as far as the texts say. [texts] is how many of them were read for it. */
data class Spending(val total: Amount, val texts: Int, val weeks: List<Week>)

private fun Payment.day(zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(message.timestamp).atZone(zone).toLocalDate()

/**
 * This month so far, in weeks that start on the 1st, 8th, 15th, 22nd and 29th. Sums of different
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
    return Spending(sum(counted), month.size, weeks)
}

/** One account or card as the bank's texts name it. */
data class Account(val name: String, val payments: List<Payment>)

/** Payments by account, the one used last first. A text that names no account is left out. */
fun accounts(payments: List<Payment>): List<Account> =
    payments
        .filter { it.money.account != null && (it.money.kind == MoneyKind.Spent || it.money.kind == MoneyKind.Received) }
        .groupBy { it.sender to it.money.account!!.takeLast(4) }
        .map { (key, list) ->
            val (bank, digits) = key
            val kind = if (list.any { it.money.channel == Channel.Card }) "card" else "account"
            Account("$bank $kind $digits", list.sortedByDescending { it.message.timestamp })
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
