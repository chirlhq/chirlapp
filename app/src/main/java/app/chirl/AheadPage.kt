package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Everything ahead, day by day, with the date standing beside its rows. */
@Composable
internal fun UpcomingScreen(state: AppState, go: (Screen) -> Unit) {
    val coming = comingUp(state)
    val days = remember(coming) { coming.groupBy { it.day }.toList() }
    PageHead { SpringIconButton({ go(Screen(Page.Reminder)) }) { Icon(Glyph.Plus, "Add a reminder") } }
    if (days.isEmpty()) {
        if (state.messages == Content.Loading || state.reminders == Content.Loading) Loading()
        else QuietPage(Glyph.Calendar, "Nothing coming up", "Trips, parcels and bills from your texts appear here, with your reminders.")
        return
    }
    val today = LocalDate.now()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)) {
        days.forEach { (day, list) ->
            item(key = day.toString()) {
                DayGroup(
                    "${day.dayOfMonth}",
                    // The name of the day, until that could mean two of them.
                    if (day == today) "Today" else day.format(DateTimeFormatter.ofPattern(if (day < today.plusDays(7)) "EEE" else "MMM")),
                    nextDay(day),
                    day == today,
                ) {
                    list.forEach { DayRow(it.title, it.inDay(), it.icon) { go(it.target) } }
                }
            }
        }
        item(key = "foot") { Footnote("Found in your texts and reminders.") }
    }
}
