package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.chirl.phone.accounts
import app.chirl.phone.key
import app.chirl.phone.lineLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The talk time that a call label ends with when someone answered: ", 6m 12s". */
private val TALKED = Regex(""", (\d+)m (\d+)s$""")

/** Seconds of talk in a call, or null when nobody answered. */
internal fun talkSeconds(label: String): Long? =
    TALKED.find(label)?.let { it.groupValues[1].toLong() * 60 + it.groupValues[2].toLong() }

/** "28 minutes", or seconds for a call under a minute and a half. */
internal fun talkLength(seconds: Long): String =
    when {
        seconds >= 90 -> "${(seconds + 30) / 60} minutes"
        seconds == 1L -> "1 second"
        else -> "$seconds seconds"
    }

/** What happened in a call, as a person would say it. */
internal fun callWords(label: String): String {
    val seconds = talkSeconds(label)
    val video = label.contains("video", ignoreCase = true)
    return when {
        seconds != null -> (if (video) "Video call for " else "Talked for ") + talkLength(seconds)
        label.startsWith("Outgoing") -> if (video) "Video call, no answer" else "No answer"
        else -> label
    }
}

/** One call or text in a list of both. */
internal fun eventWords(event: Interaction): String =
    when {
        event.id.startsWith("call-") -> callWords(event.label)
        event.incoming -> event.summary
        else -> "You: " + event.summary
    }

/** For the end of a sentence: "today", "Monday", "on 3 December". */
internal fun dayWords(day: LocalDate, today: LocalDate = LocalDate.now()): String =
    when {
        day == today -> "today"
        day == today.minusDays(1) -> "yesterday"
        day > today.minusDays(7) && day < today -> day.format(DateTimeFormatter.ofPattern("EEEE"))
        day.year == today.year -> "on " + day.format(DateTimeFormatter.ofPattern("d MMMM"))
        else -> "on " + day.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))
    }

/** The same with the word that a weekday needs: "on Monday", but "today". */
internal fun onDay(day: LocalDate, today: LocalDate = LocalDate.now()): String =
    dayWords(day, today).let { if (it.first().isUpperCase()) "on $it" else it }

/** The last thing between you and someone: "Talked Monday", "Texted today". */
internal fun lastWords(event: Interaction, today: LocalDate = LocalDate.now()): String {
    val day = dayWords(dayOf(event.timestamp), today)
    return when {
        !event.id.startsWith("call-") -> "Texted $day"
        talkSeconds(event.label) != null -> "Talked $day"
        event.missed -> "Missed $day"
        else -> "Called $day"
    }
}

/** Names of the SIMs, by the key a call was made with. Empty with one SIM, where it says nothing. */
@Composable
internal fun callLineNames(state: AppState): Map<String, String> {
    val context = LocalContext.current
    return remember(state.grants) {
        accounts(context).associate { it.key to lineLabel(context, it) }.takeIf { it.size > 1 }.orEmpty()
    }
}

/** "18:04, on Personal". */
internal fun callFoot(call: Interaction, lines: Map<String, String>) =
    listOfNotNull(call.time, lines[call.via]?.let { "on $it" }).joinToString(", ")

/** Which way a call went. */
internal fun callIcon(call: Interaction) =
    when {
        call.missed -> Glyph.Missed
        call.label.startsWith("Outgoing") -> Glyph.Out
        call.label.startsWith("Incoming") -> Glyph.In
        else -> Glyph.Block
    }
