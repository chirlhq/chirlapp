package app.chirl.smart

import app.chirl.Interaction
import java.time.ZoneId

/** Texts this close together are one thought, so they share one time. */
private const val BREATH = 5 * 60_000L
private const val DAY = 24 * 3_600_000L

/** True when [next] goes on where [text] stopped: the same person, soon after, with nothing to say about either. */
fun goesOn(text: Interaction, next: Interaction?): Boolean =
    next != null && text.incoming == next.incoming && text.sender == next.sender && next.id.substringBefore('-') == text.id.substringBefore('-') &&
        next.timestamp - text.timestamp in 0..BREATH && !text.failed && !text.undelivered && !next.failed && text.code == null

/**
 * A time that the two of you are talking about right now: the newest of the last few texts that
 * names one still ahead. Only once they answered, and never from a business. [texts] are newest first.
 */
fun chatPlan(texts: List<Interaction>, now: Long, zone: ZoneId): CallPlan? {
    val newest = texts.firstOrNull() ?: return null
    if (!newest.incoming || newest.personId.isEmpty() || newest.members.isNotEmpty() || now - newest.timestamp !in 0..DAY) return null
    val near = texts.take(4).filter { newest.timestamp - it.timestamp <= DAY && it.code == null }
    return callPlan(near.map { (it.caption ?: it.label) to it.timestamp }, now, zone)
}
