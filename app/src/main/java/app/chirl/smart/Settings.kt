package app.chirl.smart

import java.time.LocalDate

private val gaps = Regex("""[^\p{L}\p{N}]+""")

/** Whether each word of [query] begins some word of a setting: its name, its state or what is inside it. */
fun fits(query: String, vararg about: String): Boolean {
    val words = about.flatMap { it.lowercase().split(gaps) }
    return query.lowercase().split(gaps).filter(String::isNotEmpty).all { part -> words.any { it.startsWith(part) } }
}

/** "1 due now, 2 tomorrow". Only what is near, unless nothing is. */
fun remindersAhead(days: List<LocalDate>, due: Int, today: LocalDate): String {
    val later = days.count { it == today }
    val tomorrow = days.count { it == today.plusDays(1) }
    val near = listOfNotNull(
        "$due due now".takeIf { due > 0 },
        "$later later today".takeIf { later > 0 },
        "$tomorrow tomorrow".takeIf { tomorrow > 0 },
    )
    return when {
        near.isNotEmpty() -> near.take(2).joinToString(", ")
        days.isEmpty() -> "Nothing to remember"
        else -> "Next one in ${today.until(days.min(), java.time.temporal.ChronoUnit.DAYS)} days"
    }
}
