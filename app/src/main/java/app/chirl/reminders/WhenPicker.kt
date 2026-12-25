package app.chirl.reminders

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.fullDay
import app.chirl.localTime
import app.chirl.look.*
import app.chirl.millis
import app.chirl.nextDay
import app.chirl.nextInline
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Date

internal fun clock(context: Context, epoch: Long): String =
    DateFormat.getTimeFormat(context).format(Date(epoch))

internal fun dayLabel(date: LocalDate): String =
    when (date) {
        LocalDate.now().minusDays(1) -> "Yesterday"
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }

/** Day and time as the person would say it. */
internal fun momentLabel(context: Context, epoch: Long): String =
    dayLabel(Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()) +
        " at " +
        clock(context, epoch)

/**
 * A chosen date and time. [exact] is set only for "In 1 hour" and snoozes, which are a fixed moment.
 */
@Stable
internal class When(time: LocalDateTime, exact: Long = 0, preset: String = "") {
    var time by mutableStateOf(time)
        private set

    var exact by mutableLongStateOf(exact)
        private set

    var preset by mutableStateOf(preset)
        private set

    var past by mutableStateOf(false)
        private set

    val epoch
        get() = if (exact > 0) exact else time.epoch(ZoneId.systemDefault())

    fun choose(next: LocalDateTime, label: String = "", instant: Long = 0) {
        time = next
        exact = instant
        preset = label
        past = false
    }

    /** False, with a message on screen, when the chosen time has gone by. */
    fun ready(): Boolean {
        past = epoch <= System.currentTimeMillis()
        return !past
    }

    companion object {
        val Saver =
            listSaver<When, String>(
                { listOf(it.time.toString(), it.exact.toString(), it.preset) },
                { When(LocalDateTime.parse(it[0]), it[1].toLong(), it[2]) },
            )
    }
}

@Composable
internal fun rememberWhen(start: () -> When): When =
    rememberSaveable(saver = When.Saver) { start() }

internal fun tomorrow(): LocalDateTime = LocalDate.now().plusDays(1).atTime(MORNING)

/** Four answers to "when?". The last one opens [WhenSheet], and then shows what was chosen there. */
@Composable
internal fun WhenPicker(chosen: When, title: String) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val quick = quickTimes(LocalDateTime.now())
    fun fits(it: Quick) = if (it.exact) chosen.exact > 0 && chosen.preset == it.label else chosen.exact == 0L && chosen.time == it.time
    val own = quick.none(::fits)
    if (picking)
        WhenSheet(chosen.time, { picking = false }) {
            chosen.choose(it)
            picking = false
        }
    Column {
        SectionHead(title)
        // The last place is null: it stands for any other time.
        val answers: List<Quick?> = quick + null
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            answers.chunked(if (cramped()) 1 else 2).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(4.dp)) {
                    row.forEach { answer ->
                        val place = Modifier.weight(1f).fillMaxHeight()
                        if (answer == null)
                            ChoiceTile(
                                if (own) nextDay(chosen.time.toLocalDate()) else "Another time",
                                if (own) localTime(chosen.epoch) else "Pick a day",
                                own,
                                place,
                            ) {
                                picking = true
                            }
                        else
                            ChoiceTile(answer.label, localTime(answer.time.millis()), fits(answer), place) {
                                // Counted from the tap, not from when the page opened.
                                if (answer.exact) (System.currentTimeMillis() + HOUR).let { chosen.choose(wallTime(it), answer.label, it) }
                                else chosen.choose(answer.time, answer.label)
                            }
                    }
                }
            }
        }
        if (chosen.past) Text("Choose a time in the future", Modifier.padding(start = 4.dp, top = 8.dp), color = MaterialTheme.colorScheme.error)
    }
}

private fun wallTime(epoch: Long): LocalDateTime = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDateTime()

/** Any day and any time. Nothing changes until the button at the bottom says so. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenSheet(start: LocalDateTime, close: () -> Unit, set: (LocalDateTime) -> Unit) {
    val context = LocalContext.current
    // A time that has gone by would open the sheet with nothing to press.
    val chosen = rememberWhen { When(if (start > LocalDateTime.now()) start.truncatedTo(ChronoUnit.MINUTES) else LocalDateTime.now().quarter(later = true)) }
    var dialog by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now()
    val day = chosen.time.toLocalDate()
    /** Keeps the time, unless it has gone by today. Then the next quarter of an hour takes its place. */
    fun moveTo(date: LocalDate) {
        val now = LocalDateTime.now()
        chosen.choose(date.atTime(chosen.time.toLocalTime()).takeIf { it > now } ?: now.quarter(later = true))
    }
    if (dialog == "Date") {
        val picker =
            rememberDatePickerState(
                initialSelectedDateMillis = day.atStartOfDay().epoch(ZoneOffset.UTC),
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) =
                            utcTimeMillis >= LocalDate.now().atStartOfDay().epoch(ZoneOffset.UTC)
                    },
            )
        DatePickerDialog(
            onDismissRequest = { dialog = "" },
            shape = Corners.Dialog,
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let {
                        moveTo(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    dialog = ""
                }) {
                    Text("Set date")
                }
            },
            dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        ) {
            DatePicker(picker)
        }
    }
    if (dialog == "Time") {
        val picker = rememberTimePickerState(chosen.time.hour, chosen.time.minute, DateFormat.is24HourFormat(context))
        ChirlDialog(
            "Exact time",
            "Set time",
            cancel = { dialog = "" },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(picker)
                }
            },
        ) {
            chosen.choose(day.atTime(picker.hour, picker.minute))
            dialog = ""
        }
    }
    ChirlSheet("When?", close) {
        val near = (0L..3L).map(today::plusDays)
        Capped {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                near.forEach { date ->
                    DayTile(
                        if (date == today) "Today" else date.format(DateTimeFormatter.ofPattern("EEE")),
                        "${date.dayOfMonth}",
                        if (date == today) "Today" else fullDay(date),
                        date == day,
                        Modifier.weight(1f),
                    ) {
                        moveTo(date)
                    }
                }
                // A day further away takes the place of the calendar, and still opens it.
                val far = day !in near
                DayTile(
                    if (far) day.format(DateTimeFormatter.ofPattern("MMM")) else "",
                    "${day.dayOfMonth}",
                    if (far) fullDay(day) + ", choose another day" else "Another day",
                    far,
                    Modifier.weight(1f),
                    icon = if (far) null else Glyph.Calendar,
                ) {
                    dialog = "Date"
                }
            }
        }
        TimeStepper(
            localTime(chosen.epoch),
            { chosen.choose(chosen.time.quarter(later = false)) },
            { chosen.choose(chosen.time.quarter(later = true)) },
        ) {
            dialog = "Time"
        }
        Joined(
            listOf(MORNING to Glyph.Sun, LocalTime.of(13, 0) to Glyph.Clock, EVENING to Glyph.Dusk).map { (time, icon) ->
                Part(localTime(day.atTime(time).millis()), icon) { chosen.choose(day.atTime(time)) }
            },
            main = -1,
        )
        val ahead = chosen.epoch > System.currentTimeMillis()
        BigButton(if (ahead) "Set " + nextInline(day) + ", " + localTime(chosen.epoch) else "That time has gone by", enabled = ahead) {
            if (chosen.ready()) set(chosen.time)
        }
    }
}
