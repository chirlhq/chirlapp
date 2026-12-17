package dev.connect.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.smart.Channel
import dev.connect.app.smart.MoneyKind
import dev.connect.app.smart.Payment
import dev.connect.app.smart.bills
import dev.connect.app.smart.corrected
import dev.connect.app.smart.show
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val AppState.money: List<Payment>
    get() = payments.corrected(prefs?.money.orEmpty())

internal fun dayOf(epoch: Long): LocalDate =
    Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

internal fun shortDay(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else ->
            date.format(
                DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMMM" else "d MMMM yyyy")
            )
    }
}

/** For the middle of a sentence: "due tomorrow", but "due 20 December". */
internal fun inline(date: LocalDate) =
    shortDay(date).let { if (it[0].isDigit()) it else it.lowercase() }

internal val Channel.label
    get() =
        when (this) {
            Channel.Upi -> "UPI"
            Channel.Card -> "Card"
            Channel.Bank -> "Bank transfer"
            Channel.Wallet -> "Wallet"
            Channel.Unknown -> "Unknown method"
        }

/** The words a person would use. What the text leaves out stays unknown. */
internal fun Payment.title(): String {
    val amount = money.amount?.show()
    val party = money.party
    return when (money.kind) {
        MoneyKind.Spent ->
            if (party != null) listOfNotNull(party, amount).joinToString(" / ")
            else if (amount != null) "$amount spent"
            else "Payment, amount unknown"
        MoneyKind.Received ->
            if (amount != null) "$amount received" else "Money received, amount unknown"
        MoneyKind.Bill -> listOf(billName(), amount ?: "amount unknown").joinToString(" / ")
        MoneyKind.Reminder -> listOf("Upcoming payment", amount ?: "amount unknown").joinToString(" / ")
    }
}

internal fun Payment.billName() =
    when {
        money.kind == MoneyKind.Reminder -> money.party ?: "Upcoming payment"
        money.channel == Channel.Card -> "Credit card bill"
        else -> "Bill"
    }

private fun Payment.icon(): ImageVector =
    when (money.kind) {
        MoneyKind.Spent -> Icons.Outlined.NorthEast
        MoneyKind.Received -> Icons.Outlined.SouthWest
        MoneyKind.Bill -> Icons.AutoMirrored.Outlined.ReceiptLong
        MoneyKind.Reminder -> Icons.Outlined.EventRepeat
    }

@Composable
internal fun PaymentRow(payment: Payment, go: (Screen) -> Unit) {
    val from = payment.money.party?.takeIf { payment.money.kind == MoneyKind.Received }
    MenuRow(
        payment.icon(),
        payment.title(),
        listOfNotNull(
                from?.let { "From $it" },
                payment.money.channel.label,
                shortDay(dayOf(payment.message.timestamp)),
            )
            .joinToString(" / "),
    ) {
        go(Screen(Page.Transaction, payment.id))
    }
}

internal fun billReminder(payment: Payment) = Screen(Page.Reminder, null, "bill:" + payment.id)

@Composable
internal fun FinanceScreen(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var show by rememberSaveable { mutableStateOf<MoneyKind?>(null) }
    val all = remember(state.payments, state.prefs?.money) { state.money }
    val bills =
        remember(all, state.prefs?.dismissed) {
            all.bills(LocalDate.now(), state.prefs?.dismissed.orEmpty())
        }
    val shown = remember(all, show) { all.filter { show == null || it.money.kind == show } }
    val months = remember(shown) { shown.groupBy { dayOf(it.message.timestamp).withDayOfMonth(1) } }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.messages == Content.Loading) {
            item { CircularProgressIndicator(Modifier.padding(16.dp)) }
            return@LazyColumn
        }
        if (all.isEmpty()) {
            item {
                EmptyState(
                    Art.Purse,
                    "No bank messages yet",
                    "Payments and bills from your bank’s texts appear here. They’re read only on this device.",
                ) {
                    if (state.grants[Access.Sms] != Grant.Ready)
                        SpringButton({ go(Screen(Page.Setup)) }) { Text("Turn on SMS access") }
                }
            }
            return@LazyColumn
        }
        items(bills, key = { "bill-" + it.id }) { bill ->
            BillCard(
                bill,
                state.reminders.let { r ->
                    (r as? Content.Ready)?.value?.any { it.pending && it.sourceId == bill.id } == true
                },
                go,
            ) {
                change { it.copy(dismissed = it.dismissed + bill.id) }
            }
        }
        item(key = "filter") {
            Row(
                Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(null to "All", MoneyKind.Spent to "Spent", MoneyKind.Received to "Received")
                    .forEach { (kind, label) ->
                        FilterChip(
                            show == kind,
                            {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                show = kind
                            },
                            { Text(label, maxLines = 1) },
                        )
                    }
            }
        }
        item(key = "source") { SmallTitle("From bank messages") }
        if (shown.isEmpty()) item { Text("Nothing here yet", Modifier.padding(16.dp)) }
        months.forEach { (month, list) ->
            if (months.size > 1)
                item(key = month.toString()) {
                    SmallTitle(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")))
                }
            item(key = "list-$month") { Group { list.forEach { PaymentRow(it, go) } } }
        }
    }
}

@Composable
private fun BillCard(bill: Payment, reminding: Boolean, go: (Screen) -> Unit, done: () -> Unit) {
    Surface(
        { go(Screen(Page.Transaction, bill.id)) },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(bill.billName() + " / " + bill.sender, style = MaterialTheme.typography.bodyMedium)
            Text(
                bill.money.amount?.show() ?: "Amount unknown",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            bill.money.due?.let { Text("Due " + inline(it)) }
            bill.money.minimumDue?.let {
                Text("Minimum due " + it.show(), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
            TwoChoices(
                "Paid",
                if (reminding) "Reminder set" else "Remind me",
                enabled = !reminding,
                refuse = done,
            ) {
                go(billReminder(bill))
            }
        }
    }
}

@Composable
internal fun TransactionScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val message = state.events.find { it.id == route.id }
    if (message == null) {
        EmptyState(Art.Trays, "This message was deleted")
        return
    }
    // The original reading stays available after "Not a payment", so a mistake can be undone.
    val payment = state.payments.find { it.id == route.id }
    val fix = state.prefs?.money?.get(message.id)
    var fixing by remember { mutableStateOf(false) }
    PageColumn {
        Panel(message.label)
        Text(
            "Original SMS / On this device",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val now = payment?.let { listOf(it).corrected(state.prefs?.money.orEmpty()).singleOrNull() }
        if (now != null) {
            Group {
                val money = now.money
                MenuRow(
                    now.icon(),
                    money.amount?.show() ?: "Unknown amount",
                    kindLabel(money.kind),
                )
                if (money.party != null || !money(now))
                    MenuRow(Icons.Outlined.Storefront, money.party ?: "Unknown", "With")
                MenuRow(Icons.Outlined.CreditCard, money.channel.label, money.account?.let { "Account ending $it" } ?: "Account unknown")
                money.due?.let { MenuRow(Icons.Outlined.Event, shortDay(it), "Due") }
                money.reference?.let { MenuRow(Icons.Outlined.Tag, it, "Reference") }
            }
            if (money(now)) {
                SpringButton(
                    { go(billReminder(now)) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Notifications, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Remind me")
                }
            }
        } else if (fix == "None")
            Text("You marked this text as not about money.")
        Group {
            MenuRow(Icons.Outlined.ChatBubbleOutline, "Open conversation", now?.sender ?: message.number) {
                go(Screen(Page.Chat, message.number))
            }
            if (payment != null)
                MenuRow(
                    Icons.Outlined.Edit,
                    "Correct this",
                    if (fix != null) "Corrected by you" else "Chirl can misread a text",
                ) {
                    fixing = true
                }
        }
    }
    if (fixing && payment != null) {
        fun set(value: String?) {
            fixing = false
            change {
                it.copy(
                    money =
                        if (value == null || value == payment.money.kind.name) it.money - message.id
                        else it.money + (message.id to value)
                )
            }
        }
        AlertDialog(
            { fixing = false },
            title = { Text("What is this text about?") },
            text = {
                Column {
                    MoneyKind.entries.forEach { kind ->
                        ChoiceRow(kindLabel(kind), (fix ?: payment.money.kind.name) == kind.name) {
                            set(kind.name)
                        }
                    }
                    ChoiceRow("Not about money", fix == "None") { set("None") }
                }
            },
            confirmButton = { TextButton({ fixing = false }) { Text("Close") } },
        )
    }
}

private fun money(payment: Payment) =
    payment.money.kind == MoneyKind.Bill || payment.money.kind == MoneyKind.Reminder

private fun kindLabel(kind: MoneyKind) =
    when (kind) {
        MoneyKind.Spent -> "Money spent"
        MoneyKind.Received -> "Money received"
        MoneyKind.Bill -> "Bill to pay"
        MoneyKind.Reminder -> "Upcoming payment"
    }
