package app.chirl.smart

import app.chirl.Interaction
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A coupon in a sales text: what it gives, the code if it needs one, and the last day when the text says it. */
data class Offer(val message: Interaction, val title: String, val code: String?, val ends: LocalDate?)

private val I = RegexOption.IGNORE_CASE
private val COUPON =
    Regex("""\b(?:use|apply|with|coupon|promo)?\s*\b(?:code|coupon)\b\s*(?:is\s+)?[:\-]?\s*["'“]?([A-Za-z0-9]{4,15})\b""", I)
private val DEAL =
    Regex("""\d{1,2}\s?% off|\bflat (?:rs\.?|₹|inr)?\s?\d+|\bbuy \w+|\bfree\b|\bsave\b|\boff\b|\bcashback\b|\bdiscount\b|\bget\b""", I)
private val ENDS =
    Regex("""\b(?:till|until|ends?(?: on)?|valid (?:till|until|upto|up to)|expires?(?: on)?|before|by|only)\s+(today|tonight|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)day|\d{1,2}(?:st|nd|rd|th)?[ -](?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*)\b""", I)
private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val TAIL =
    Regex("""[\s,:;-]*\b(?:with|use|using|apply)\s+(?:the\s+)?(?:promo\s+|coupon\s+)?(?:code|coupon)\b.*$|[\s,]*\b(?:till|until|valid|ends?|expires?)\b.*$""", setOf(I, RegexOption.DOT_MATCHES_ALL))

private fun lastDay(text: String, sent: LocalDate): LocalDate? {
    val word = ENDS.find(text)?.groupValues?.get(1)?.lowercase() ?: return null
    if (word == "today" || word == "tonight") return sent
    if (word == "tomorrow") return sent.plusDays(1)
    DayOfWeek.entries.find { it.name.lowercase() == word }?.let { day ->
        return (0L..6L).map(sent::plusDays).first { it.dayOfWeek == day }
    }
    val day = word.takeWhile(Char::isDigit).toInt()
    val month = MONTHS.indexOf(word.split(' ', '-').last().take(3)) + 1
    if (month == 0) return null
    val date = runCatching { LocalDate.of(sent.year, month, day) }.getOrNull() ?: return null
    return if (date < sent) date.plusYears(1) else date
}

/** Fixed rules for one sales text. It is a card when it has a coupon code or a last day. */
fun readOffer(message: Interaction, zone: ZoneId): Offer? {
    if (!message.incoming || !fromService(message)) return null
    val text = message.label
    if (laneOf(message.number, text, saved = false) != Lane.Offers) return null
    // A code is written in capitals or has a digit. "code at checkout" is not one.
    val code =
        COUPON.findAll(text).map { it.groupValues[1] }.firstOrNull { c -> c.any(Char::isDigit) || c.all(Char::isUpperCase) }
    val line = text.split(Regex("""(?<=[!?\n])\s*|\.\s+""")).firstOrNull { DEAL.containsMatchIn(it) } ?: return null
    val title = line.replace(TAIL, "").trim(' ', '.', '!', ',', '-', '\n').replaceFirstChar(Char::uppercase)
    if (title.length < 4) return null
    val ends = lastDay(text, Instant.ofEpochMilli(message.timestamp).atZone(zone).toLocalDate())
    if (code == null && ends == null) return null
    return Offer(message, if (title.length <= 60) title else title.take(57).trimEnd() + "…", code, ends)
}

/** Coupons that still work, the newest of each sender. One without an end shows for a week. */
fun offers(texts: List<Interaction>, now: Long, zone: ZoneId): List<Offer> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return texts
        .asSequence()
        .filter { now - it.timestamp in 0..30 * 24 * 3_600_000L }
        .mapNotNull { readOffer(it, zone) }
        .filter { offer -> offer.ends?.let { it >= today } ?: (now - offer.message.timestamp <= 7 * 24 * 3_600_000L) }
        .distinctBy { it.message.number }
        .toList()
}

/** Sales texts whose last day is over, so nothing is lost with them. */
fun ended(texts: List<Interaction>, today: LocalDate, zone: ZoneId): List<Interaction> =
    texts.filter { text -> readOffer(text, zone)?.ends?.let { it < today } == true }
