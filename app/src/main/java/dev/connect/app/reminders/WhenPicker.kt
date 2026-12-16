package dev.connect.app.reminders

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.connect.app.squish
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
        " / " +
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenPicker(chosen: When, title: String) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val date = chosen.time.toLocalDate()
    var dialog by rememberSaveable { mutableStateOf("") }
    if (dialog == "Date") {
        val picker =
            rememberDatePickerState(
                initialSelectedDateMillis = date.atStartOfDay().epoch(ZoneOffset.UTC),
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) =
                            utcTimeMillis >= LocalDate.now().atStartOfDay().epoch(ZoneOffset.UTC)
                    },
            )
        DatePickerDialog(
            onDismissRequest = { dialog = "" },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let {
                        val day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        chosen.choose(day.atTime(chosen.time.toLocalTime()))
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
        val picker =
            rememberTimePickerState(
                chosen.time.hour,
                chosen.time.minute,
                DateFormat.is24HourFormat(context),
            )
        AlertDialog(
            onDismissRequest = { dialog = "" },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(picker)
                }
            },
            confirmButton = {
                TextButton({
                    chosen.choose(date.atTime(picker.hour, picker.minute))
                    dialog = ""
                }) {
                    Text("Set time")
                }
            },
            dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val evening = LocalDate.now().atTime(EVENING)
            Preset("In 1 hour", Icons.Outlined.Schedule, chosen.preset, Modifier.weight(1f)) {
                val at = System.currentTimeMillis() + HOUR
                chosen.choose(Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime(), it, at)
            }
            Preset(
                "Evening",
                Icons.Outlined.WbTwilight,
                chosen.preset,
                Modifier.weight(1f),
                clock(context, evening.epoch(zone)),
                LocalDateTime.now() < evening,
            ) {
                chosen.choose(evening, it)
            }
            Preset("Tomorrow", Icons.Outlined.WbSunny, chosen.preset, Modifier.weight(1f)) {
                chosen.choose(tomorrow(), it)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PickerField("Date", dayLabel(date), chosen.past, Modifier.weight(1f)) { dialog = "Date" }
            PickerField(
                "Time",
                clock(context, chosen.time.epoch(zone)),
                chosen.past,
                Modifier.weight(1f),
            ) {
                dialog = "Time"
            }
        }
        if (chosen.past)
            Text("Choose a time in the future", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Preset(
    label: String,
    icon: ImageVector,
    current: String,
    modifier: Modifier,
    text: String = label,
    enabled: Boolean = true,
    choose: (String) -> Unit,
) {
    val active = current == label
    val touches = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { choose(label) },
        interactionSource = touches,
        modifier =
            modifier.fillMaxHeight().squish(touches).semantics {
                role = Role.RadioButton
                selected = active
            },
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (active) colors.primary else colors.surfaceContainer,
        contentColor =
            when {
                active -> colors.onPrimary
                enabled -> colors.onSurface
                else -> colors.onSurface.copy(alpha = .38f)
            },
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(icon, null)
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    error: Boolean,
    modifier: Modifier,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(
        onClick = open,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        border =
            BorderStroke(1.dp, if (error) colors.error else colors.outline),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colors.error else colors.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
