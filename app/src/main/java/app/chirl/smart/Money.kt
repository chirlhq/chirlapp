package app.chirl.smart

import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import kotlinx.serialization.Serializable

enum class MoneyKind { Spent, Received, Bill, Reminder }
enum class Channel { Upi, Card, Bank, Wallet, Unknown }

@Serializable
data class Amount(val minor: Long, val currency: String)

data class MoneyText(
    val kind: MoneyKind,
    val amount: Amount?,
    val minimumDue: Amount?,
    val channel: Channel,
    val party: String?,
    val account: String?,
    val due: LocalDate?,
    val reference: String?,
)

private val symbols = mapOf("INR" to "₹", "USD" to "$", "EUR" to "€", "GBP" to "£")

fun Amount.show(): String {
    val digits = minor.toString().removePrefix("-").padStart(3, '0')
    val whole = digits.dropLast(2)
    val groups = whole.dropLast(3).reversed().chunked(if (currency == "INR") 2 else 3)
    val prefix = if (groups.isEmpty()) "" else groups.joinToString(",").reversed() + ","
    val fraction = if (digits.endsWith("00")) "" else "." + digits.takeLast(2)
    val sign = if (minor < 0) "-" else ""
    return sign + (symbols[currency] ?: "$currency ") + prefix + whole.takeLast(3) + fraction
}

fun sameMoney(a: MoneyText, aAt: Long, b: MoneyText, bAt: Long): Boolean {
    if (a.reference != null && b.reference != null) return a.reference == b.reference
    return a.kind == b.kind && a.amount != null && a.amount == b.amount &&
        a.account != null && a.account == b.account && maxOf(aAt, bAt) - minOf(aAt, bAt) in 0L..600_000L
}

private fun pattern(rule: String) = Regex(rule, RegexOption.IGNORE_CASE)

private const val UNIT = """(?:rs\.?|inr|usd|eur|gbp|aed|[₹$€£])"""
private const val NUMBER = """(?:\d{1,3}(?:,\d{3})++|\d{1,2}(?:,\d{2}){1,8},\d{3}|\d++)(?:\.\d{1,2})?"""
private val price = pattern("""(?<!\w)(?<!\d[.,])($UNIT)\s*($NUMBER)(?!\d|[.,]\d)|(?<![\w*])(?<!\d[.,])($NUMBER)\s*($UNIT)(?![a-z]|\s*\d)""")
private val excluded = pattern(
    """\b(?:otp\w*|one[- ]?time|verification|security code|passcode|loan offer|apply now|offers?|cashback|discount|promo\w*|pre[- ]?approved|""" +
        """declined|failed|unsuccessful|rejected|reversed|cancelled|not processed|not debited|i|we paid|send me)\b|ओटीपी""",
)
private val labels = pattern(
    """\b(?:bal(?:ance)?|limit|avl|available|avail|available credit|minimum|min\.?|mad|total|tad|debited|credited|spent|paid|received|withdrawn|purchase)\b""",
)
private val accountRule = pattern(
    """\b(?:a/?c|acct|account|card|wallet)\b(?:\s+(?:no|number|ending|ends|in|with|xx))*[ .:#-]*[x*•-]*\s*(\d{2,19})\b""",
)
private val refRule = pattern("""\b(?:ref(?:erence)?|utr|rrn|txn id|transaction id)\s*(?:no\.?|number|id)?[ :#.-]*([a-z0-9-]*\d[a-z0-9-]*)\b""")
private val dateRule = pattern(
    """\b(?:(\d{1,2})[-/ ](\d{1,2}|[a-z]{3,9})|(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec) +(\d{1,2}))(?:[-/ ,]+(\d{4}|\d{2}))?\b""",
)

private fun dueDate(body: String, today: LocalDate): LocalDate? {
    val marker = pattern("""\b(?:due|pay by|scheduled for|debit on|pay before)\b""").find(body)
        ?: pattern("""\bon\b""").find(body) ?: return null
    for (match in dateRule.findAll(body, marker.range.last + 1)) {
        val (first, second, third, fourth, year) = match.destructured
        val day = (first + fourth).toInt()
        val name = (second + third).lowercase()
        val month = name.toIntOrNull() ?: Month.values().find {
            it.name.lowercase() == name || it.name.lowercase().take(3) == name
        }?.value ?: continue
        if (year.isEmpty() && second.toIntOrNull() != null) continue
        val start = when (year.length) {
            0 -> today.year
            2 -> 2000 + year.toInt()
            else -> year.toInt()
        }
        for (y in start..start + (if (year.isEmpty()) 8 else 0)) {
            val date = runCatching { LocalDate.of(y, month, day) }.getOrNull() ?: continue
            if (year.isNotEmpty() || date >= today) return date
        }
        return null
    }
    return null
}

private fun amounts(body: String): Pair<Amount?, Amount?> {
    var amount: Amount? = null
    var minimum: Amount? = null
    var previous = 0
    for (match in price.findAll(body)) {
        val (_, left, before, after, right) = match.groupValues
        val context = body.substring(previous, match.range.first)
        previous = match.range.last + 1
        val label = labels.findAll(context).lastOrNull()?.value?.lowercase()
        if (label in listOf("balance", "bal", "avl", "available", "avail", "limit", "available credit")) continue
        if (pattern("""^\s*(?:is (?:your )?)?(?:available |avl\.? )?(?:balance|credit limit)\b""")
                .containsMatchIn(body.substring(previous, minOf(previous + 40, body.length)))) continue
        val unit = (left + right).uppercase()
        val currency = when (unit) {
            "RS", "RS." -> "INR"
            else -> symbols.entries.find { it.value == unit }?.key ?: unit
        }
        val number = (before + after).replace(",", "")
        val cents = number.substringBefore('.') + number.substringAfter('.', "").padEnd(2, '0')
        val value = Amount(cents.toLongOrNull() ?: continue, currency)
        if (label in listOf("min", "minimum", "mad")) minimum = value
        else if (amount == null || label == "total" || label == "tad") amount = value
    }
    return amount to minimum
}

// Banks end real alerts with this, so its words must not make the alert look like a login code.
private val advice = pattern("""\b(?:never|do not|don't|don’t|pls do not|not) (?:ever )?(?:share|disclose|reveal)\b[^.!]*+""")

fun readMoney(text: String, sender: String, sentAt: Long, zone: ZoneId): MoneyText? {
    val body = advice.replace(text, "")
    if (excluded.containsMatchIn(body)) return null
    fun has(rule: String) = pattern(rule).containsMatchIn(body)
    val channel = when {
        has("""\bupi\b""") -> Channel.Upi
        has("""\bwallet\b""") -> Channel.Wallet
        has("""\b(?:card|visa|mastercard|amex)\b""") -> Channel.Card
        has("""\b(?:a/?c|acct|account|bank|neft|imps|rtgs|atm)\b""") -> Channel.Bank
        else -> Channel.Unknown
    }
    val kind = when {
        has("""\b(?:auto[- ]?pay|mandate|emi|payment request|collect request|requested money|will be debited)\b""") -> MoneyKind.Reminder
        has("""\b(?:amount due|minimum due|total due|bill|statement|payment due|tad)\b""") &&
            has("""\b(?:due|pay by|pay before|tad)\b""") -> MoneyKind.Bill
        has("""\b(?:debited|spent|withdrawn|charged|transferred|paid|sent|purchase|payment successful)\b""") -> MoneyKind.Spent
        has("""\b(?:credited|received|deposited|refunded)\b""") -> MoneyKind.Received
        else -> return null
    }
    val (amount, minimum) = amounts(body)
    val reference = refRule.find(body)?.groupValues?.get(1)
    val account = accountRule.find(body)?.groupValues?.get(1)?.takeLast(4)
    val notice = kind == MoneyKind.Bill || kind == MoneyKind.Reminder
    if (!notice && amount == null && account == null && reference == null) return null
    if (!notice && channel == Channel.Unknown && reference == null &&
        !has("""\b(?:debited|credited|withdrawn|charged|refunded|payment|transaction)\b""") &&
        !pattern("""bank|hdfc|icici|sbi|paypal|paytm""").containsMatchIn(sender)) return null
    val due = if (notice) dueDate(body, Instant.ofEpochMilli(sentAt).atZone(zone).toLocalDate()) else null
    return MoneyText(kind, amount, minimum, channel, party(body, kind), account, due, reference)
}

/** Who was paid, or who paid. */
private fun party(body: String, kind: MoneyKind): String? {
    val prep = if (kind == MoneyKind.Received) "from" else "at|to"
    return pattern("""\b(?:$prep)\s+(?:vpa\s+)?([\p{L}\d@_.&'-]+(?: +[\p{L}\d@_.&'-]+){0,5})""")
        .findAll(body).map { it.groupValues[1] }
        .map { it.split(pattern("""(?:^| +)(?:on|via|using|by|from|for|ref\w*|upi|avl|bal|your|card|account|txn|utr|inr|rs|at|to)\b""")).first().trimEnd('.') }
        .firstOrNull { it.isNotBlank() && it.first().isLetter() && !it.equals("a", true) && !it.matches(pattern("""[x*]+\d+""")) }
}

/**
 * The same text once the person has said what it is about. A payment has no due date, and a bill
 * gets the one in its text. The day of a payment is not a due date, so only a later day counts.
 */
fun MoneyText.readAs(chosen: MoneyKind, text: String, sentAt: Long, zone: ZoneId): MoneyText {
    if (chosen == kind) return this
    val body = advice.replace(text, "")
    val sent = Instant.ofEpochMilli(sentAt).atZone(zone).toLocalDate()
    val waits = chosen == MoneyKind.Bill || chosen == MoneyKind.Reminder
    return copy(
        kind = chosen,
        party = party(body, chosen) ?: party,
        due = if (waits) due ?: dueDate(body, sent)?.takeIf { it > sent } else null,
    )
}
