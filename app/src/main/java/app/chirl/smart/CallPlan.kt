package app.chirl.smart

import java.time.ZoneId

/** Something with a time in a call note. [remind] is when to say it, early enough to act. */
data class CallPlan(val text: String, val at: Long, val remind: Long)

private const val EARLY = 30 * 60_000L

/**
 * The newest line of a call note, as its words and when they were written, that names a time still
 * ahead. The reminder comes half an hour before, or at the time itself when that is too close.
 */
fun callPlan(lines: List<Pair<String, Long>>, now: Long, zone: ZoneId): CallPlan? =
    lines.sortedByDescending { it.second }.firstNotNullOfOrNull { (text, written) ->
        val at = whenSaid(text, written, zone)?.takeIf { it > now + 60_000 } ?: return@firstNotNullOfOrNull null
        CallPlan(text, at, if (at - EARLY > now + 60_000) at - EARLY else at)
    }
