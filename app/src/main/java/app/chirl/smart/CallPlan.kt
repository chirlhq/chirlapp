package app.chirl.smart

import java.time.ZoneId

/** Something with a time in a note. [remind] is when to say it, early enough to act. */
data class CallPlan(val text: String, val at: Long, val remind: Long)

private const val EARLY = 30 * 60_000L

/**
 * What [text] plans, if that is still ahead. The reminder comes half an hour before, or at the time
 * itself when that is too close. A day without a time is said that morning.
 */
internal fun planSaid(text: String, written: Long, now: Long, zone: ZoneId): CallPlan? {
    val at = whenSaid(text, written, zone)?.takeIf { it > now + 60_000 } ?: return null
    return CallPlan(text, at, if (namesTime(text) && at - EARLY > now + 60_000) at - EARLY else at)
}

/** The newest line of a call note, as its words and when they were written, that plans something. */
fun callPlan(lines: List<Pair<String, Long>>, now: Long, zone: ZoneId): CallPlan? =
    lines.sortedByDescending { it.second }.firstNotNullOfOrNull { (text, written) -> planSaid(text, written, now, zone) }
