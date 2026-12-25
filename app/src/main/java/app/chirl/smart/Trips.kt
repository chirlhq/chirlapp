package app.chirl.smart

import app.chirl.Interaction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

enum class TripKind(val title: String) { Train("Train"), Flight("Flight"), Bus("Bus") }

/** What one booking text says about a journey. Any part it does not say is null. */
data class Trip(
    val kind: TripKind,
    val pnr: String,
    val number: String? = null,
    val from: String? = null,
    val to: String? = null,
    val day: LocalDate? = null,
    val time: LocalTime? = null,
    val seat: String? = null,
    val cancelled: Boolean = false,
    /** "Booked", "Confirmed", "Waiting 12" or "RAC 4", as the railway says it. */
    val status: String? = null,
)

private fun rule(text: String) = Regex(text, RegexOption.IGNORE_CASE)

// "PNR:4512345678", "PNR: X7YZ9Q", "PNR No. TT123456". A booking always names its PNR.
private val PNR = rule("""\bpnr\s*(?:no\.?|number)?\s*[:\-]?\s*([a-z0-9]{6,10})\b""")
private val TRAIN = rule("""\btrn\s*:|\btrain\b|\bcoach\b|\bberth\b|\bdoj\s*:""")
private val FLIGHT = rule("""\bflight\b|\bboarding pass\b|\bweb check-?in\b|\bairlines?\b""")
private val BUS = rule("""\bbus\b""")

private val TRAIN_NUMBER = rule("""\b(?:trn|train(?: no\.?)?)\s*[:\-]?\s*(\d{5})\b""")
private val FLIGHT_NUMBER = rule("""\bflight\s+(?:no\.?\s*)?([a-z0-9]{2})\s?(\d{3,4})\b""")
// Station and airport codes are capitals: "BCT-NDLS", "DEL to BOM". Places are names: "Pune to Goa".
private val CODES = Regex("""\b([A-Z]{3,12})\s*(?:-|to)\s*([A-Z]{3,12})\b""")
// Capitals that name a part of the ticket, not a place.
private val PARTS = setOf("PNR", "TRN", "DOJ", "TRAIN", "FLIGHT", "BUS", "COACH", "BERTH", "SEAT", "CLASS", "STATUS", "SMS")
private val PLACES = Regex("""\b([A-Z][a-z]+(?: [A-Z][a-z]+)?) to ([A-Z][a-z]+(?: [A-Z][a-z]+)?)\b""")
private val DOJ = rule("""\bdoj\s*[:\-]?\s*(\d{1,2})-(\d{1,2})-(\d{2,4})\b""")
private val NAMED = rule("""\b(\d{1,2})[\s\-]([a-z]{3})[a-z]*(?:[\s\-,]+(\d{4}))?\b""")
private val CLOCK = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
private val BERTH = Regex("""\b([A-Z]{1,2}\d{1,2})\s+(?:berth\s+)?(\d{1,3})\b""")
private val COACH_BERTH = rule("""\bcoach\s+([a-z]{1,2}\d{1,2})\s*,?\s*berth\s+(\d{1,3})\b""")
private val SEAT = rule("""\bseats?\s*(?:no\.?)?\s*[:\-]?\s*([a-z]?\d{1,3}[a-z]?)\b""")
private val WAITING = Regex("""\b(?:[A-Z]{2})?WL\s*/?\s*(\d{1,3})\b""")
private val RAC = Regex("""\bRAC\s*/?\s*(\d{1,3})?\b""")
private val CONFIRMED = Regex("""\bCNF\b|(?i:\bconfirmed\b)""")
private val BOOKED = rule("""\bbooked\b""")
private val CANCELLED = rule("""\bcancel(?:led|lation)\b""")
private val MONTH_NAMES = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

/** A day without a year is the next one on or after the day the text came. */
private fun journeyDay(text: String, sent: LocalDate): LocalDate? {
    DOJ.find(text)?.let { m ->
        val (d, mo, y) = m.destructured
        val year = y.toInt().let { if (it < 100) 2000 + it else it }
        return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()
    }
    for (m in NAMED.findAll(text)) {
        val month = MONTH_NAMES.indexOf(m.groupValues[2].lowercase()) + 1
        if (month == 0) continue
        val year = m.groupValues[3].toIntOrNull()
        val day = runCatching { LocalDate.of(year ?: sent.year, month, m.groupValues[1].toInt()) }.getOrNull() ?: continue
        return if (year == null && day < sent) day.plusYears(1) else day
    }
    return null
}

/** Fixed rules for booking texts from railways, airlines and bus companies. */
fun readTrip(text: String, sender: String, sentAt: Long = 0, zone: ZoneId = ZoneOffset.UTC): Trip? {
    if (!isService(sender) || laneOf(sender, text, saved = false) == Lane.Offers) return null
    val pnr = PNR.find(text)?.groupValues?.get(1)?.uppercase() ?: return null
    val kind =
        when {
            BUS.containsMatchIn(text) -> TripKind.Bus
            FLIGHT.containsMatchIn(text) -> TripKind.Flight
            TRAIN.containsMatchIn(text) -> TripKind.Train
            // Indian Railways PNRs are ten digits. Airline and bus PNRs have letters.
            pnr.length == 10 && pnr.all(Char::isDigit) -> TripKind.Train
            else -> return null
        }
    val sent = Instant.ofEpochMilli(sentAt).atZone(zone).toLocalDate()
    val route =
        CODES.findAll(text).firstOrNull { it.groupValues[1] !in PARTS && it.groupValues[2] !in PARTS } ?: PLACES.find(text)
    // "PUNE-MUMBAI" are names in capitals. "BCT-NDLS" are codes and stay as they are.
    val named = route != null && route.groupValues.drop(1).any { it.length > 4 }
    fun place(i: Int) =
        route?.groupValues?.get(i)?.let { if (named && it.all(Char::isUpperCase)) it.lowercase().replaceFirstChar(Char::uppercase) else it }
    return Trip(
        kind,
        pnr,
        number =
            when (kind) {
                TripKind.Train -> TRAIN_NUMBER.find(text)?.groupValues?.get(1)
                TripKind.Flight -> FLIGHT_NUMBER.find(text)?.let { it.groupValues[1].uppercase() + " " + it.groupValues[2] }
                TripKind.Bus -> null
            },
        from = place(1),
        to = place(2),
        day = journeyDay(text, sent),
        time = CLOCK.find(text)?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) },
        seat =
            if (kind == TripKind.Train)
                (COACH_BERTH.find(text) ?: BERTH.find(text))?.let { it.groupValues[1].uppercase() + " " + it.groupValues[2] }
            else SEAT.find(text)?.groupValues?.get(1)?.uppercase(),
        cancelled = CANCELLED.containsMatchIn(text),
        status =
            WAITING.findAll(text).lastOrNull()?.let { "Waiting " + it.groupValues[1] }
                ?: RAC.findAll(text).lastOrNull()?.let { ("RAC " + it.groupValues[1]).trim() }
                ?: if (CONFIRMED.containsMatchIn(text)) "Confirmed" else if (BOOKED.containsMatchIn(text)) "Booked" else null,
    )
}

/** A journey as the card shows it: its newest text, and everything its texts said together. */
data class Journey(val message: Interaction, val trip: Trip)

/** Later texts often repeat only the PNR and what changed, so the older ones fill the gaps. */
private fun Trip.filledFrom(older: Trip) =
    copy(
        number = number ?: older.number,
        from = from ?: older.from,
        to = to ?: older.to,
        day = day ?: older.day,
        time = time ?: older.time,
        seat = seat ?: older.seat,
        status = status ?: older.status,
    )

/**
 * One row per PNR, soonest first. A journey stays until its day has passed. One whose day no text
 * gave stays for three days after its last text.
 */
fun trips(texts: List<Interaction>, now: Long, zone: ZoneId): List<Journey> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return texts
        .asSequence()
        .filter { it.incoming && fromService(it) && now - it.timestamp in 0..60 * DAY_MS }
        .mapNotNull { text -> readTrip(text.label, text.number, text.timestamp, zone)?.let { Journey(text, it) } }
        .groupBy { it.trip.pnr }
        .map { (_, same) ->
            val newest = same.sortedByDescending { it.message.timestamp }
            Journey(newest.first().message, newest.drop(1).fold(newest.first().trip) { trip, older -> trip.filledFrom(older.trip) })
        }
        .filter { j -> j.trip.day?.let { it >= today } ?: (now - j.message.timestamp <= 3 * DAY_MS) }
        .sortedWith(compareBy<Journey, LocalDate?>(nullsLast()) { it.trip.day }.thenBy(nullsLast()) { it.trip.time })
}

private const val DAY_MS = 24 * 3_600_000L
