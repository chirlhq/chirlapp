package app.chirl.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.Page
import app.chirl.Screen
import app.chirl.SpringIconButton
import app.chirl.smart.Lane
import app.chirl.smart.Journey
import app.chirl.smart.Parcel
import app.chirl.smart.Payment
import app.chirl.smart.TripKind
import app.chirl.smart.show
import app.chirl.smart.Stage
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Personal, Money, Updates and Offers, each with how many conversations wait unread. */
@Composable
internal fun Lanes(lane: Lane, unread: Map<Lane, Int>, choose: (Lane) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Each button is as wide as its words, and the row scrolls when large text needs more room.
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Lane.entries.forEach { each ->
            val on = each == lane
            val count = unread[each] ?: 0
            Surface(
                selected = on,
                onClick = { choose(each) },
                modifier = Modifier.heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = each.title + if (count > 0) ", $count unread" else ""
                    },
                shape = CircleShape,
                color = if (on) colors.secondaryContainer else colors.surfaceContainer,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        each.title,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (count > 0) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "$count",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                        )
                    }
                }
            }
        }
    }
}

/** A titled card of rows at the top of a lane. Deliveries, trips and card dues share it. */
@Composable
private fun Panel(title: String, rows: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                title,
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rows()
        }
    }
}

/** One thing in a [Panel]. [alert] marks what needs the person, in the error colour. */
@Composable
private fun PanelRow(icon: ImageVector, title: String, detail: String, alert: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(false, role = Role.Button, onClick = open)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (alert) colors.error else colors.primary)
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                detail,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = if (alert) colors.error else colors.onSurfaceVariant,
            )
        }
    }
}

/** Parcels on their way, newest stage first. Tapping one opens the shop's texts. */
@Composable
internal fun Deliveries(parcels: List<Parcel>, go: (Screen) -> Unit) =
    Panel("Deliveries") {
        parcels.take(4).forEach { parcel ->
            val d = parcel.delivery
            PanelRow(
                when (d.stage) {
                    Stage.Delivered -> Icons.Outlined.Inventory2
                    Stage.Missed -> Icons.Outlined.ErrorOutline
                    else -> Icons.Outlined.LocalShipping
                },
                d.item ?: d.order?.let { "Order $it" } ?: "Parcel",
                // A plain phrase, not facts glued together: "Arriving today, from JM-SHOPIX-S".
                stageLine(d.stage, d.expected) + ", from " + parcel.message.number,
                alert = d.stage == Stage.Missed,
            ) {
                go(Screen(Page.Chat, parcel.message.number))
            }
        }
    }

/** Journeys ahead, soonest first. A cancelled one shows until its day passes. */
@Composable
internal fun Trips(journeys: List<Journey>, go: (Screen) -> Unit) =
    Panel("Trips") {
        journeys.take(4).forEach { journey ->
            val t = journey.trip
            val route = if (t.from != null && t.to != null) "${t.from} to ${t.to}" else null
            PanelRow(
                when (t.kind) {
                    TripKind.Train -> Icons.Outlined.Train
                    TripKind.Flight -> Icons.Outlined.Flight
                    TripKind.Bus -> Icons.Outlined.DirectionsBus
                },
                listOfNotNull(route ?: t.kind.title, t.number).joinToString(", "),
                listOfNotNull(
                        if (t.cancelled) "Cancelled" else null,
                        whenLine(t.day, t.time),
                        t.seat?.let { if (t.kind == TripKind.Train) "berth $it" else "seat $it" },
                        "PNR ${t.pnr}",
                    )
                    .joinToString(", ")
                    .replaceFirstChar(Char::uppercase),
                alert = t.cancelled,
            ) {
                go(Screen(Page.Chat, journey.message.number))
            }
        }
    }

/** Credit cards still to pay, the soonest first. Overdue ones show in the error colour. */
@Composable
internal fun CardDues(dues: List<Payment>, go: (Screen) -> Unit) =
    Panel("Card dues") {
        val today = LocalDate.now()
        dues.take(4).forEach { due ->
            val m = due.money
            val day = m.due!!
            val late = day < today
            val digits = m.account?.filter(Char::isDigit)?.takeLast(4)
            PanelRow(
                Icons.Outlined.CreditCard,
                listOfNotNull(m.amount?.show(), digits?.let { "card ending $it" }).joinToString(", ").ifEmpty { "Card bill" },
                listOfNotNull(
                        if (late) "Overdue since " + dayName(day)
                        else if (day == today) "Due today"
                        else "Due " + dayName(day),
                        m.minimumDue?.let { "minimum ${it.show()}" },
                        "from " + due.message.number,
                    )
                    .joinToString(", "),
                alert = late || day == today,
            ) {
                go(Screen(Page.Chat, due.message.number))
            }
        }
    }

private fun dayName(day: LocalDate): String =
    when (day) {
        LocalDate.now() -> "today"
        LocalDate.now().plusDays(1) -> "tomorrow"
        else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM"))
    }

private fun whenLine(day: LocalDate?, time: java.time.LocalTime?): String? {
    val d = day?.let { dayName(it).replaceFirstChar(Char::uppercase) }
    val t = time?.format(DateTimeFormatter.ofPattern("HH:mm"))
    return listOfNotNull(d, t).joinToString(", ").ifEmpty { null }
}

private fun stageLine(stage: Stage, expected: LocalDate?): String {
    val today = LocalDate.now()
    return when {
        stage != Stage.Shipped || expected == null -> stage.title
        expected == today -> "Arriving today"
        expected == today.plusDays(1) -> "Arriving tomorrow"
        else -> "Arriving " + expected.format(DateTimeFormatter.ofPattern("EEE d MMM"))
    }
}

/** Trash and Spam, which no longer need a place of their own at the top. */
@Composable
internal fun MoreMenu(go: (Screen) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SpringIconButton({ open = true }) { Icon(Icons.Outlined.MoreVert, "More") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                { Text("Trash") },
                { open = false; go(Screen(Page.Trash)) },
                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
            )
            DropdownMenuItem(
                { Text("Spam protection") },
                { open = false; go(Screen(Page.Protection)) },
                leadingIcon = { Icon(Icons.Outlined.Shield, null) },
            )
        }
    }
}

/** Where the chosen conversations go from now on. */
@Composable
internal fun MoveDialog(now: Lane?, cancel: () -> Unit, move: (Lane) -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        confirmButton = {},
        dismissButton = { TextButton(cancel) { Text("Cancel") } },
        title = { Text("Move to") },
        text = {
            Column {
                Text(
                    "New texts from this sender will go there too.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Lane.entries.forEach { lane ->
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(lane == now, role = Role.RadioButton) { move(lane) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(lane == now, null)
                        Spacer(Modifier.width(12.dp))
                        Text(lane.title)
                    }
                }
            }
        },
    )
}

/** How long offers stay before they go to Trash. */
@Composable
internal fun KeepDialog(days: Int, cancel: () -> Unit, keep: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        confirmButton = {},
        dismissButton = { TextButton(cancel) { Text("Cancel") } },
        title = { Text("Clear old offers") },
        text = {
            Column {
                Text(
                    "Older offers move to Trash once a day, and you can restore them from there.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                listOf(0 to "Never", 7 to "After 7 days", 30 to "After 30 days").forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(value == days, role = Role.RadioButton) { keep(value) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(value == days, null)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                }
            }
        },
    )
}
