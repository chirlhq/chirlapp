package app.chirl.smart

import app.chirl.Interaction

private const val SEASON = 90 * 24 * 3_600_000L

/** The addresses you wrote to most in the last three months, the first one most. One text is no habit. */
fun writtenMost(texts: List<Interaction>, now: Long, count: Int = 3): List<String> =
    texts
        .filter { !it.incoming && it.members.isEmpty() && it.address.isNotEmpty() && now - it.timestamp in 0..SEASON }
        .groupBy { it.address }
        .filterValues { it.size > 1 }
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, List<Interaction>>> { it.value.size }.thenByDescending { e -> e.value.maxOf { it.timestamp } })
        .take(count)
        .map { it.key }
