package app.chirl.phone

import app.chirl.Interaction
import app.chirl.dayOf
import app.chirl.smart.WEEK
import app.chirl.smart.notCalledBack
import java.time.LocalDate

/* How the history of calls becomes the rows of the Calls page. No drawing, so it can run away from the screen. */

/** What the calls page lists under one filter: "" for all, "missed", or a SIM. */
internal class CallBook(
    val filter: String,
    val waiting: List<List<Interaction>>,
    /** The newest calls of the last week that did not ring, one for each number. */
    val silenced: List<SilencedCall>,
    val days: List<Pair<LocalDate, List<List<Interaction>>>>,
)

internal fun callBook(all: List<Interaction>, silenced: List<SilencedCall>, filter: String, now: Long): CallBook {
    val recent = silenced.filter { now - it.time < WEEK }
    val heard = heard(all, recent)
    val waiting = notCalledBack(heard, now)
    val shown =
        when (filter) {
            "" -> all
            "missed" -> {
                val above = waiting.flatMapTo(HashSet()) { calls -> calls.map { it.id } }
                heard.filter { it.missed && it.id !in above }
            }
            else -> all.filter { it.via == filter }
        }
    return CallBook(filter, waiting, recent.distinctBy { it.number }, callGroups(shown).groupBy { dayOf(it.first().timestamp) }.toList())
}

/** Calls in a row with the same person and kind share one line. */
internal fun callGroups(calls: List<Interaction>): List<List<Interaction>> {
    val groups = ArrayList<MutableList<Interaction>>()
    var last: Interaction? = null
    var lastDay: LocalDate? = null
    for (call in calls) {
        // Thousands of calls pass here, so each one has its day worked out once.
        val day = dayOf(call.timestamp)
        val before = last
        if (before != null && call.address.isNotEmpty() && before.address == call.address && day == lastDay && before.kind == call.kind) groups.last() += call
        else {
            groups += mutableListOf(call)
            last = call
            lastDay = day
        }
    }
    return groups
}

private val Interaction.kind
    get() = label.substringBefore(" /")
