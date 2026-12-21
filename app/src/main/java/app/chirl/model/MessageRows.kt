package app.chirl.model

import app.chirl.Interaction
import app.chirl.newestFirst

/** What a change the phone reported means for the lists. */
internal sealed interface Change {
    /** Read the whole part again. */
    data class Whole(val part: Part) : Change

    /** One text, by its row in the phone's SMS table, was added, changed or deleted. */
    data class Row(val id: Long) : Change

    /** Something among the texts changed. Read everything unless a [Row] says what. */
    data object Hint : Change
}

private val BOXES = setOf("inbox", "sent", "outbox", "failed", "queued", "draft")

/** Reads the address Android reports a text change at, given as its authority and path. */
internal fun messageChange(authority: String?, segments: List<String>): Change {
    // The shared address repeats every text change. Raw is where a text waits while it arrives.
    if (authority == "mms-sms" || (authority == "sms" && segments.firstOrNull() == "raw")) return Change.Hint
    val id =
        when {
            authority != "sms" -> null
            segments.size == 1 -> segments[0]
            segments.size == 2 && segments[0] in BOXES -> segments[1]
            else -> null
        }?.toLongOrNull()
    return if (id != null) Change.Row(id) else Change.Whole(Part.Messages)
}

/**
 * [shown] with the texts in [ids] replaced by [fresh], newest first. A text in [ids] that is not in
 * [fresh] was deleted.
 */
internal fun mergeRows(shown: List<Interaction>, ids: Set<Long>, fresh: List<Interaction>): List<Interaction> {
    val names = ids.mapTo(HashSet()) { "sms-$it" }
    return newestFirst(shown.filterNot { it.id in names }, fresh.sortedByDescending { it.timestamp })
}
