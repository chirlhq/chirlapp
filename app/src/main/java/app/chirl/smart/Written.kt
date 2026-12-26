package app.chirl.smart

/** A text the person got. [name] is who sent it, when that is someone saved. */
data class Arrived(val sender: String, val name: String?, val body: String, val at: Long)

/** A text that has a caller's number in it. Nothing here proves that the caller is who it names. */
data class Written(val text: Arrived, val driver: Boolean, val quote: String?) {
    /** Who the text came from, or null for a number that nobody saved. */
    val from: String?
        get() = text.name ?: if (isService(text.sender)) brand(text.sender) else null
}

private val I = RegexOption.IGNORE_CASE
private val DRIVER =
    Regex("""\b(?:driver|rider|captain|courier|delivery (?:partner|agent|person|associate|executive|boy))\b""", I)
private const val DAY = 24 * 3_600_000L

/** The digits that stay the same however a number is written: without the country and a first zero. */
private fun core(number: String): String {
    val digits = number.filter(Char::isDigit)
    val code = originOf(number)?.code.orEmpty()
    return digits.removePrefix(code).trimStart('0')
}

/** Where [number] stands in a text, with or without its country, spaces or dashes. */
internal fun numberIn(text: String, number: String): IntRange? {
    val digits = core(number)
    // A shorter one would also match an order, an account or a date.
    if (digits.length < 7) return null
    val code = originOf(number)?.code
    val body = digits.toList().joinToString("[\\s().-]{0,2}")
    // Another country in front makes it another number. Without a known country, any may stand there.
    val country = if (code == null) """(?:\+|00)\d{1,3}""" else """(?:\+|00)?$code"""
    return Regex("""(?<![\d+])(?:$country[\s().-]{0,2}|0)?$body(?!\d)""")
        .findAll(text)
        .map { it.range }
        .firstOrNull { range -> !Regex("""\+\d{1,3}[\s().-]{0,2}$""").containsMatchIn(text.substring(0, range.first)) }
}

/**
 * The newest text with the caller's number in it. A text that looks like a scam is left out,
 * because it would make its own number look honest.
 */
fun findWritten(number: String, texts: List<Arrived>, now: Long): Written? =
    texts.sortedByDescending { it.at }.firstNotNullOfOrNull { text ->
        val at = numberIn(text.body, number) ?: return@firstNotNullOfOrNull null
        if (text.name == null && scamSigns(text.sender, text.body).isNotEmpty()) return@firstNotNullOfOrNull null
        val stage = readDelivery(text.body, text.sender)?.stage
        val coming = DRIVER.containsMatchIn(text.body) || stage != null
        // A driver calls on the day, not weeks after it.
        val driver = isService(text.sender) && coming && stage != Stage.Delivered && now - text.at in 0..3 * DAY
        Written(text, driver, if (findCode(text.body) == null) quote(text.body, at) else null)
    }

private val SENTENCE = Regex("""(?<=[.!?\n])\s+""")
private val LEFT =
    Regex("""(?:[\s,;:(\-–]|\b(?:please|and|or|on|at|is|him|them|his|her|their|the|a|call|contact|phone|mobile|number|no|tel|reach|dial|ph|mob)\b\.?)+$""", I)

/** The sentence around the number, without the number, or null when nothing useful is left. */
private fun quote(body: String, at: IntRange): String? {
    var start = 0
    val whole = body.split(SENTENCE).firstOrNull { part ->
        val from = body.indexOf(part, start)
        start = from + part.length
        at.first in from..start
    } ?: return null
    val before = body.substring(start - whole.length, at.first)
    val words = before.replace(LEFT, "").replace(Regex("""\s+"""), " ").trim()
    return words.takeIf { it.count(Char::isLetter) >= 8 }?.let(::clipped)
}

/** Ends at a word when it is too long for a card. */
private fun clipped(words: String, most: Int = 90): String =
    if (words.length <= most) words else words.take(most).substringBeforeLast(' ') + "…"

/** SHOPIX reads as Shopix. A short name such as SBI stays as it is. */
fun brand(sender: String): String =
    senderName(sender).let { name ->
        if (name.length > 4 && name.all(Char::isUpperCase)) name.first() + name.drop(1).lowercase() else name
    }

/** The large words about it. They never say for certain who calls. */
fun writtenTitle(found: Written): String =
    if (found.driver) "May be your ${found.from} driver" else writtenIn(found)

/** Which text the number stands in, without a guess about the caller. */
fun writtenIn(found: Written): String =
    when {
        found.text.name != null -> "${found.from!!.substringBefore(' ')} sent you this number"
        found.from != null -> "In a text from ${found.from}"
        else -> "In a text you got"
    }

/** What they answered to "Who's this?", as one line. A code never shows on a ringing phone. */
fun replyWords(texts: List<String>): String? =
    texts.filter { findCode(it) == null }
        .joinToString(" ") { it.trim().replace(Regex("""\s+"""), " ") }
        .trim()
        .ifEmpty { null }
        ?.let { clipped(it, 120) }
