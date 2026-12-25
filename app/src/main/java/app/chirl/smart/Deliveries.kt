package app.chirl.smart

import app.chirl.Interaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Where a parcel is, in the order it happens. Missed sits apart because it needs the person. */
enum class Stage(val title: String) {
    Shipped("On the way"),
    OutForDelivery("Arriving today"),
    Delivered("Delivered"),
    Missed("Delivery missed"),
}

/** What one shop's text says about a parcel. Any part it does not say is null. */
data class Delivery(
    val stage: Stage,
    val item: String? = null,
    val order: String? = null,
    val expected: LocalDate? = null,
)

private fun words(vararg rules: String) = Regex(rules.joinToString("|"), RegexOption.IGNORE_CASE)

// Checked in this order: a missed delivery also says "deliver", and a delivered one "on its way".
private val MISSED =
    words("""\btried to deliver""", """\bdelivery attempt""", """\bcould not (?:be )?deliver""", """\bundelivered\b""", """\bdelivery failed\b""")
private val DELIVERED =
    words("""\b(?:has been|was|is|been|successfully) delivered\b""", """^\s*delivered\b""", """\bhanded over to you\b""")
private val TODAY =
    words("""\bout for delivery\b""", """\b(?:will reach|arriving|arrives|will be delivered) (?:you )?today\b""")
private val SHIPPED =
    words("""\bshipped\b""", """\bdispatched\b""", """\bon (?:its|the) way\b""", """\bin transit\b""", """\bwill be delivered by\b""")

private val ITEM =
    words("""\border (?:\S*\d\S* )?(?:of|for) (.{3,60}?) (?:has been|is|was|will)\b""", """^\s*out for delivery:\s*(.{3,60}?) (?:will|is)\b""")

// "Order ID OD4471829", "Order #442-9918-001". It must have a digit, so "order for" is not one.
private val ORDER = words("""\border\s*(?:id|no\.?|number)?\s*[:#]?\s*([a-z0-9-]*\d[a-z0-9-]{4,})""")

private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val NAMED_DAY = words("""\b(?:by|on)\s+(?:[a-z]{3,9},?\s+)?(\d{1,2})\s+([a-z]{3})[a-z]*\b""")
private val NUMBERED_DAY = words("""\b(?:by|on)\s+(?:[a-z]{3,9},?\s+)?(\d{1,2})[-/](\d{1,2})[-/](\d{2,4})\b""")

/** A day without a year is the next one on or after the day the text came. */
private fun expected(text: String, sent: LocalDate): LocalDate? {
    NUMBERED_DAY.find(text)?.let { m ->
        val (d, mo, y) = m.destructured
        val year = y.toInt().let { if (it < 100) 2000 + it else it }
        return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()
    }
    NAMED_DAY.find(text)?.let { m ->
        val month = MONTHS.indexOf(m.groupValues[2].lowercase()) + 1
        if (month == 0) return null
        val day = runCatching { LocalDate.of(sent.year, month, m.groupValues[1].toInt()) }.getOrNull() ?: return null
        return if (day < sent) day.plusYears(1) else day
    }
    if (Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return sent.plusDays(1)
    if (Regex("""\btoday\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return sent
    return null
}

/** Fixed rules for texts from shops and couriers. Sales texts that only mention delivery are not parcels. */
fun readDelivery(text: String, sender: String, sentAt: Long = 0, zone: ZoneId = ZoneOffset.UTC): Delivery? {
    if (laneOf(sender, text, saved = false) == Lane.Offers) return null
    val stage =
        when {
            MISSED.containsMatchIn(text) -> Stage.Missed
            DELIVERED.containsMatchIn(text) -> Stage.Delivered
            TODAY.containsMatchIn(text) -> Stage.OutForDelivery
            SHIPPED.containsMatchIn(text) -> Stage.Shipped
            else -> return null
        }
    val sent = Instant.ofEpochMilli(sentAt).atZone(zone).toLocalDate()
    return Delivery(
        stage,
        item = ITEM.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.trim(),
        order = ORDER.find(text)?.groupValues?.get(1)?.uppercase(),
        expected = if (stage == Stage.Delivered) null else expected(text, sent),
    )
}

/** A parcel as the card shows it: its latest text and what that text says. */
data class Parcel(val message: Interaction, val delivery: Delivery)

private const val DAY = 24 * 3_600_000L

/**
 * One parcel per order, at its newest stage. Missed comes first because it needs the person, then
 * what arrives today. A parcel delivered more than a day ago, or quiet for two weeks, is done.
 */
fun parcels(texts: List<Interaction>, now: Long, zone: ZoneId): List<Parcel> =
    texts
        .asSequence()
        .filter { it.incoming && fromService(it) && now - it.timestamp in 0..14 * DAY }
        .mapNotNull { text -> readDelivery(text.label, text.number, text.timestamp, zone)?.let { Parcel(text, it) } }
        .groupBy { it.message.number + "/" + (it.delivery.order ?: it.delivery.item ?: it.message.id) }
        .map { (_, same) -> same.maxBy { it.message.timestamp } }
        .filter { it.delivery.stage != Stage.Delivered || now - it.message.timestamp <= DAY }
        .sortedWith(compareBy<Parcel> { order.indexOf(it.delivery.stage) }.thenByDescending { it.message.timestamp })

private val order = listOf(Stage.Missed, Stage.OutForDelivery, Stage.Shipped, Stage.Delivered)

/** The code to give the driver, when the same shop sent one that names this very parcel. */
fun Parcel.handover(codes: List<Interaction>): Code? {
    val item = delivery.item ?: delivery.order ?: return null
    return codes
        .firstOrNull { it.number == message.number && codePurpose(it.label) == "Delivery" && it.label.contains(item, ignoreCase = true) }
        ?.code
}
