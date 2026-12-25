package app.chirl

import app.chirl.look.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.smart.Channel
import app.chirl.smart.MoneyKind
import app.chirl.smart.Payment
import app.chirl.smart.Week
import app.chirl.smart.accounts
import app.chirl.smart.bills
import app.chirl.smart.corrected
import app.chirl.smart.earlierBills
import app.chirl.smart.show
import app.chirl.smart.spending
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val AppState.money: List<Payment>
    get() = payments.corrected(prefs?.money.orEmpty())

/** Bills still to pay, the soonest first: what the texts say, without what you marked as paid. */
internal fun AppState.toPay(today: LocalDate = LocalDate.now()): List<Payment> {
    val paid = prefs?.dismissed.orEmpty()
    // A card may be in both lists. Its newest statement is the one that counts.
    val cards = dues.filter { it.id !in paid }
    val cleared = money.filter { it.money.kind == MoneyKind.Bill && it.money.channel == Channel.Card }.map { it.id } - cards.map { it.id }.toSet()
    return (cards + money.bills(today, paid).filter { it.id !in cleared }).distinctBy { it.id }.sortedBy { it.money.due }
}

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
            if (party != null) listOfNotNull(party, amount).joinToString(", ")
            else if (amount != null) "$amount spent"
            else "Payment, amount unknown"
        MoneyKind.Received -> if (amount != null) "$amount received" else "Money received, amount unknown"
        MoneyKind.Bill -> listOf(billName(), amount ?: "amount unknown").joinToString(", ")
        MoneyKind.Reminder -> listOf(billName(), amount ?: "amount unknown").joinToString(", ")
    }
}

/** "Card ending 4021", or who the bill is from. */
internal fun Payment.billName(): String {
    val digits = money.account?.filter(Char::isDigit)?.takeLast(4)?.ifEmpty { null }
    return when {
        money.kind == MoneyKind.Reminder -> money.party ?: "Upcoming payment"
        money.channel == Channel.Card -> digits?.let { "Card ending $it" } ?: "Credit card bill"
        else -> money.party ?: sender
    }
}

private fun Payment.icon(): ImageVector =
    when (money.kind) {
        MoneyKind.Spent ->
            when (money.channel) {
                Channel.Card -> Glyph.Card
                Channel.Upi -> Glyph.Handset
                Channel.Wallet -> Glyph.Wallet
                else -> Glyph.Bank
            }
        MoneyKind.Received -> Glyph.In
        MoneyKind.Bill -> if (money.channel == Channel.Card) Glyph.Card else Glyph.Receipt
        MoneyKind.Reminder -> Glyph.Repeat
    }

/** One payment: who, how and when, with the amount where the eye runs down. */
@Composable
internal fun PaymentRow(payment: Payment, go: (Screen) -> Unit) {
    val money = payment.money
    val came = money.kind == MoneyKind.Received
    val colors = MaterialTheme.colorScheme
    ChirlRow(
        AnnotatedString(money.party ?: if (came) "Money received" else if (payment.asks()) payment.billName() else "Payment"),
        detail = AnnotatedString(money.channel.label + ", " + inline(dayOf(payment.message.timestamp))),
        lead = { Lead(payment.icon(), colors.surfaceContainerHigh, colors.onSurface) },
        trail = { Sum(money.amount?.show() ?: "Unknown", came) },
    ) {
        go(Screen(Page.Transaction, payment.id))
    }
}

/** A bill that waits, in the reminder colour. */
@Composable
private fun DueRow(bill: Payment, go: (Screen) -> Unit, title: String, trail: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val due = bill.money.due ?: return
    val late = due < LocalDate.now()
    ChirlRow(
        AnnotatedString(title),
        detail =
            AnnotatedString(
                listOfNotNull(
                        if (late) "Was due " + inline(due) else "Due " + nextInline(due),
                        bill.money.minimumDue?.let { "minimum " + it.show() },
                    )
                    .joinToString(", ")
            ),
        alert = late,
        lead = {
            if (late) Lead(bill.icon(), colors.errorContainer, colors.onErrorContainer)
            else Lead(bill.icon(), colors.tertiaryContainer, colors.onTertiaryContainer)
        },
        trail = trail,
    ) {
        go(Screen(Page.Transaction, bill.id))
    }
}

internal fun billReminder(payment: Payment) = Screen(Page.Reminder, null, "bill:" + payment.id)

/** What this month cost, week by week, then what is due and what was paid. */
@Composable
internal fun MoneyScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val all = remember(state.payments, state.prefs?.money) { state.money }
    val today = LocalDate.now()
    val month = remember(all, today) { spending(all, today, ZoneId.systemDefault()) }
    val due = remember(all, state.dues, state.prefs?.dismissed) { state.toPay() }
    val paid = remember(all) { all.filterNot { it.asks() } }
    val months = remember(paid) { paid.groupBy { dayOf(it.message.timestamp).withDayOfMonth(1) }.toList() }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        if (state.messages is Content.Loading || state.messages is Content.Retry || state.messages is Content.Denied) {
            item { TextsMissing(state, model::retry) }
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
        item(key = "total") {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
                Faint("Spent in " + today.format(DateTimeFormatter.ofPattern("MMMM")))
                Huge(month.total.show(), 62)
                Faint("Read from " + (if (month.texts == 1) "1 bank text" else "${month.texts} bank texts") + ", on this phone", 14)
            }
        }
        if (month.total.minor > 0) item(key = "weeks") { Weeks(month.weeks) }
        item(key = "accounts") {
            Box(Modifier.padding(top = 12.dp)) {
                Group { MenuRow(Glyph.Wallet, "Accounts", "Payments and bills, by account") { go(Screen(Page.Accounts)) } }
            }
        }
        if (due.isNotEmpty())
            item(key = "due") {
                SectionHead("Due soon")
                Group {
                    due.take(5).forEach { bill ->
                        DueRow(bill, go, bill.title()) {
                            SpringIconButton({ go(billReminder(bill)) }) { Icon(Glyph.Bell, "Remind me about " + bill.billName()) }
                        }
                    }
                }
            }
        months.forEachIndexed { i, (first, list) ->
            item(key = "head-$first") {
                SectionHead(if (i == 0) "Payments" else first.format(DateTimeFormatter.ofPattern("MMMM yyyy")))
            }
            items(list.size, key = { list[it].id }, contentType = { "payment" }) { at ->
                ListRow(at, list.size) { PaymentRow(list[at], go) }
            }
        }
    }
}

/** A number that fills the page. It shrinks a little with very large text, so it stays on one line. */
@Composable
internal fun Huge(text: String, size: Int, modifier: Modifier = Modifier) {
    val fit = if (text.length > 9) size * 9 / text.length else size
    Capped {
        Text(
            text,
            modifier,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.displayLarge.copy(fontSize = fit.sp, lineHeight = (size + 4).sp, letterSpacing = (-.045).em),
        )
    }
}

@Composable
internal fun Faint(text: String, size: Int = 15) =
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, lineHeight = (size + 5).sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** One bar for each week. The week that is still going is in the main colour. */
@Composable
private fun Weeks(weeks: List<Week>) {
    val colors = MaterialTheme.colorScheme
    val most = weeks.maxOf { it.spent.minor }.coerceAtLeast(1)
    Column(Modifier.padding(top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
        weeks.forEachIndexed { i, week ->
            val now = i == weeks.lastIndex
            val days = if (week.from == week.to) "${week.from}" else "${week.from} to ${week.to}"
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$days: ${week.spent.show()}" },
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Text(
                    days,
                    Modifier.widthIn(min = 62.dp).padding(start = 6.dp).silent(),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                    color = colors.onSurfaceVariant,
                )
                val share = week.spent.minor.toFloat() / most
                // A short bar has its amount beside it, so the words are never cut.
                val inside = share > .34f * LocalDensity.current.fontScale
                Row(Modifier.weight(1f).silent(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (share > 0)
                        Box(
                            Modifier.fillMaxWidth(share.coerceAtLeast(.05f))
                                .heightIn(min = 40.dp)
                                .background(if (now) colors.primary else colors.secondaryContainer, RoundedCornerShape(14.dp))
                                .padding(horizontal = 13.dp),
                            Alignment.CenterEnd,
                        ) {
                            if (inside)
                                Text(
                                    week.spent.show(),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                    color = if (now) colors.onPrimary else colors.onSecondaryContainer,
                                )
                        }
                    if (!inside)
                        Box(Modifier.heightIn(min = 40.dp), Alignment.CenterStart) {
                            Text(week.spent.show(), maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                        }
                }
            }
        }
    }
}

@Composable
internal fun AccountsScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val all = remember(state.payments, state.prefs?.money) { state.money }
    val due = remember(all, state.dues, state.prefs?.dismissed) { state.toPay() }
    val accounts = remember(all) { accounts(all) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (state.messages is Content.Loading || state.messages is Content.Retry || state.messages is Content.Denied) {
            item { TextsMissing(state, model::retry) }
            return@LazyColumn
        }
        if (due.isEmpty() && accounts.isEmpty())
            item { EmptyState(Art.Purse, "No accounts yet", "They appear when a bank’s text names an account or a card.") }
        if (due.isNotEmpty())
            item(key = "due") {
                SectionHead("Due soon")
                Group {
                    due.forEach { bill ->
                        val card = bill.money.channel == Channel.Card
                        DueRow(bill, go, if (card) bill.sender + " " + bill.billName().replaceFirst("Card ending", "card") else bill.billName()) {
                            Sum(bill.money.amount?.show() ?: "Unknown")
                        }
                    }
                }
            }
        accounts.forEach { account ->
            item(key = "head-" + account.name) { SectionHead(account.name) }
            items(account.payments.size, key = { account.payments[it].id }, contentType = { "payment" }) { at ->
                ListRow(at, account.payments.size) { PaymentRow(account.payments[at], go) }
            }
        }
        item(key = "foot") {
            Footnote("Payments your bank texted about. Chirl doesn’t show balances, because a missing text would make them wrong.")
        }
    }
}

/** For a page made of texts, while there are none to read. Never says that something is gone. */
@Composable
internal fun TextsMissing(state: AppState, retry: () -> Unit) {
    when (state.messages) {
        is Content.Denied -> EmptyState(Art.Trays, "Chirl can’t read your texts", "Turn on SMS in Default apps and access.")
        Content.Retry -> Failed("Couldn’t read your texts", retry)
        else -> Loading()
    }
}

/** One payment or bill, with the text it was read from. */
@Composable
internal fun PaymentScreen(route: Screen, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val message = state.events.find { it.id == route.id }
    if (message == null) {
        if (state.messages is Content.Ready || state.messages is Content.Empty) EmptyState(Art.Trays, "This message was deleted")
        else TextsMissing(state, model::retry)
        return
    }
    // The original reading stays available after "Not a payment", so a mistake can be undone.
    val payment = state.payments.find { it.id == route.id }
    val fix = state.prefs?.money?.get(message.id)
    var fixing by remember { mutableStateOf(false) }
    val now = payment?.let { listOf(it).corrected(state.prefs?.money.orEmpty()).singleOrNull() }
    val bill = now?.asks() == true
    PageHead(if (bill) "Bill" else null)
    PageBody {
        if (now != null) {
            val money = now.money
            Column(Modifier.padding(horizontal = 6.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
                Text(if (bill) now.billName() else money.party ?: now.sender, style = MaterialTheme.typography.titleMedium)
                Huge(money.amount?.show() ?: "Unknown", 68)
                Faint(
                    if (bill) money.due?.let { "Due " + fullDay(it) + ", " + daysAway(it) } ?: "No due date in the text"
                    else kindLabel(money.kind) + ", " + inline(dayOf(message.timestamp)),
                    16,
                )
                if (bill) money.minimumDue?.let { Faint("Minimum " + it.show(), 16) }
            }
            if (bill) BillActions(now, state, model, go)
            val before = remember(now, state.payments) { earlierBills(now, state.money) }
            if (bill && before.isNotEmpty())
                Column {
                    SectionHead("Earlier bills")
                    Group {
                        before.take(3).forEach { old ->
                            val sent = dayOf(old.message.timestamp)
                            MenuRow(
                                Glyph.Receipt,
                                sent.format(DateTimeFormatter.ofPattern(if (sent.year == LocalDate.now().year) "MMMM" else "MMMM yyyy")),
                                if (old.id in state.prefs?.dismissed.orEmpty()) "You marked it as paid"
                                else old.money.due?.let { "Was due " + inline(it) }.orEmpty(),
                                quiet = true,
                                trail = { Sum(old.money.amount?.show() ?: "Unknown") },
                            ) {
                                go(Screen(Page.Transaction, old.id))
                            }
                        }
                    }
                }
            if (!bill || money.reference != null || money.account != null)
                Group {
                    MenuRow(
                        now.icon(),
                        money.channel.label,
                        money.account?.let { "Account ending " + it.takeLast(4) } ?: "The text names no account",
                        quiet = true,
                    )
                    money.reference?.let { MenuRow(Glyph.Tag, it, "Reference", quiet = true) }
                }
        } else if (fix == "None") Panel("You marked this text as not about money.")
        Original(message.number, lastDay(dayOf(message.timestamp)) + " " + message.time, message.label) {
            go(Screen(Page.Chat, message.number, message.id))
        }
        if (payment != null)
            Group {
                MenuRow(Glyph.Edit, "Correct this", if (fix != null) "Corrected by you" else "Chirl can misread a text") { fixing = true }
            }
        if (bill) Footnote("Chirl never pays for you.", Modifier.padding(top = 0.dp))
    }
    if (fixing && payment != null) {
        fun set(value: String?) {
            fixing = false
            model.change {
                it.copy(
                    money =
                        if (value == null || value == payment.money.kind.name) it.money - message.id
                        else it.money + (message.id to value)
                )
            }
        }
        ChirlSheet("What is this text about?", { fixing = false }) {
            Group {
                MoneyKind.entries.forEach { kind ->
                    ChoiceRow(kindLabel(kind), (fix ?: payment.money.kind.name) == kind.name) { set(kind.name) }
                }
                ChoiceRow("Not about money", fix == "None") { set("None") }
            }
        }
    }
}

/** Remind, send or mark as paid. Paying itself always happens in your bank's app. */
@Composable
private fun BillActions(bill: Payment, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val paid = bill.id in state.prefs?.dismissed.orEmpty()
    val reminding = (state.reminders as? Content.Ready)?.value?.any { it.pending && it.sourceId == bill.id } == true
    val words =
        listOfNotNull(
                bill.billName() + " bill" + (bill.money.amount?.let { ", " + it.show() } ?: ""),
                bill.money.due?.let { "due " + fullDay(it) },
            )
            .joinToString(", ")
    Joined(
        listOf(
            Part(if (reminding) "Reminder set" else "Remind me", Glyph.Bell, enabled = !reminding && !paid) { go(billReminder(bill)) },
            Part("Send to", Glyph.Forward) {
                model.share(words, emptyList())
                go(Screen(Page.NewMessage))
            },
            Part(if (paid) "Not paid" else "Paid", if (paid) Glyph.Restore else Glyph.Check) {
                model.change { it.copy(dismissed = if (paid) it.dismissed - bill.id else it.dismissed + bill.id) }
                if (!paid) {
                    // A paid bill needs no reminder. Undo brings both back.
                    val set = (state.reminders as? Content.Ready)?.value.orEmpty().filter { it.pending && it.sourceId == bill.id }
                    if (set.isNotEmpty()) model.changeReminders({ set.forEach { delete(it.id) } }) {}
                    model.notices.offer("Marked as paid", "Undo") {
                        model.change { it.copy(dismissed = it.dismissed - bill.id) }
                        if (set.isNotEmpty()) model.changeReminders({ set.forEach { put(it) } }) {}
                    }
                }
            },
        ),
        main = -1,
        tall = true,
    )
    if (paid) return
    // The person you write with most is the likeliest to share a bill. Send only fills in a draft.
    val near =
        remember(state.conversations) {
            state.conversations
                .filter { it.latest.personId.isNotEmpty() && it.latest.members.isEmpty() }
                .maxByOrNull { it.messages.size }
                ?.latest
        } ?: return
    val person = state.directory.person(near.personId) ?: return
    SpeakCard(shape = Corners.SmallCard, padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Face(person, 52.dp)
            Column(Modifier.weight(1f)) {
                Text("Someone else paying?", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Send " + person.name.substringBefore(' ') + " the bill and its due date.",
                    Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Normal, lineHeight = 21.sp),
                )
            }
            SpringButton(
                {
                    model.suggestDraft(near.number, words)
                    go(Screen(Page.Chat, near.number))
                },
                Modifier.heightIn(min = 52.dp),
            ) {
                Text("Send")
            }
        }
    }
}

/** A bill or a payment that will come. */
internal fun Payment.asks() = money.kind == MoneyKind.Bill || money.kind == MoneyKind.Reminder

private fun kindLabel(kind: MoneyKind) =
    when (kind) {
        MoneyKind.Spent -> "Money spent"
        MoneyKind.Received -> "Money received"
        MoneyKind.Bill -> "Bill to pay"
        MoneyKind.Reminder -> "Upcoming payment"
    }
