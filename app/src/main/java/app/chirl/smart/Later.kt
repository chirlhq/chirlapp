package app.chirl.smart

import java.time.LocalDateTime
import java.time.LocalTime

/** A moment to send a text, with the name people have for it. */
data class Later(val name: String, val at: LocalDateTime)

/** The two moments most texts wait for. One that is nearly here is left out, because it is no wait. */
fun laterChoices(now: LocalDateTime): List<Later> {
    val today = now.toLocalDate()
    val morning = LocalTime.of(9, 0)
    val evening = LocalTime.of(20, 0)
    return listOf(
            Later("This morning", today.atTime(morning)).takeIf { now.hour < 5 },
            Later("Tonight", today.atTime(evening)),
            Later("Tomorrow morning", today.plusDays(1).atTime(morning)),
            Later("Tomorrow evening", today.plusDays(1).atTime(evening)),
        )
        .filterNotNull()
        .filter { it.at > now.plusMinutes(30) }
        .take(2)
}
