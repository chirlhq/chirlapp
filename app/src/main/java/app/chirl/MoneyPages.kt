package app.chirl

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.reminders.billMorning
import app.chirl.smart.Account
import app.chirl.smart.Amount
import app.chirl.smart.Channel
import app.chirl.smart.MoneyKind
import app.chirl.smart.Payment
import app.chirl.smart.accountName
import app.chirl.smart.accounts
import app.chirl.smart.cardDues
import app.chirl.smart.corrected
import app.chirl.smart.dueTogether
import app.chirl.smart.earlierBills
import app.chirl.smart.hereBefore
import app.chirl.smart.moreThan
import app.chirl.smart.show
import app.chirl.smart.spending
import app.chirl.smart.toPay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val AppState.money: List<Payment>
    get() = payments.corrected(prefs?.money.orEmpty())

/** Bills still to pay, the soonest first. */
internal fun AppState.toPay(today: LocalDate = LocalDate.now()): List<Payment> {
    val money = money
    // The cards were found while loading, before any correction.
    val cards = if (prefs?.money.isNullOrEmpty() || payments.isEmpty()) dues else cardDues(money, today)
    return toPay(money, cards, today, prefs?.dismissed.orEmpty())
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
        else -> money.party ?: name
    }
}

/** The same with the bank's own name: "Novabank card 4021", or who the bill is from. */
internal fun Payment.owed(): String = (if (money.channel == Channel.Card) accountName() else null) ?: billName()

/** In the middle of a line, where the bank says nothing new: "card 4021". */
internal fun Payment.owedInline(): String =
    money.account?.takeIf { money.channel == Channel.Card }?.let { "card " + it.takeLast(4) } ?: billName()

private val ON_RAILS = Regex("""\b(?:metro|rail\w*|trains?|irctc)\b""", RegexOption.IGNORE_CASE)

/** What a payment was, or how it was made when the text names nobody. */
internal fun Payment.icon(): ImageVector =
    when (money.kind) {
        MoneyKind.Received -> Glyph.In
        MoneyKind.Bill -> if (money.channel == Channel.Card) Glyph.Card else Glyph.Receipt
        MoneyKind.Reminder -> Glyph.Repeat
        MoneyKind.Spent ->
            money.party?.let { if (ON_RAILS.containsMatchIn(it)) Glyph.Train else Glyph.Shop }
                ?: when (money.channel) {
                    Channel.Card -> Glyph.Card
                    Channel.Upi -> Glyph.Handset
                    Channel.Wallet -> Glyph.Wallet
                    else -> Glyph.Bank
                }
    }

private fun Payment.who(): String =
    money.party ?: if (money.kind == MoneyKind.Received) "Money received" else if (asks()) billName() else "Payment"

private fun Payment.how(): String = money.channel.label + ", " + lastInline(dayOf(message.timestamp))

/** "today" and "yesterday" in the middle of a line. Names of days keep their capital. */
private fun lastInline(day: LocalDate) = lastDay(day).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }

private val MONTH = DateTimeFormatter.ofPattern("MMMM")

private fun monthName(day: LocalDate): String =
    day.format(if (day.year == LocalDate.now().year) MONTH else DateTimeFormatter.ofPattern("MMMM yyyy"))

/** Hands [words] to another app, or back to Chirl for a text. */
internal fun shareWords(context: Context, words: String) =
    launchExternal(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words), null))

@Composable
private fun PaymentSum(payment: Payment) = Sum(payment.money.amount?.show() ?: "Unknown", payment.money.kind == MoneyKind.Received)

/** One payment: who, how and when, with the amount where the eye runs down. */
@Composable
internal fun PaymentRow(payment: Payment, go: (Screen) -> Unit) {
    val colors = MaterialTheme.colorScheme
    ChirlRow(
        AnnotatedString(payment.who()),
        detail = AnnotatedString(payment.how()),
        lead = { Lead(payment.icon(), colors.surfaceContainer, colors.onSurface) },
        trail = { PaymentSum(payment) },
    ) {
        go(Screen(Page.Transaction, payment.id))
    }
}

/** "Due Monday, or at least ₹320". */
private fun Payment.dueWords(): String {
    val due = money.due ?: return "No due date in the text"
    return listOfNotNull(
            if (due < LocalDate.now()) "Was due " + lastInline(due) else "Due " + nextInline(due),
            money.minimumDue?.let { "or at least " + it.show() },
        )
        .joinToString(", ")
}

/** Something to pay: a dot and strong words, or red words when its day has gone by. */
@Composable
private fun DueRow(title: String, words: String, late: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ChirlRow(
        AnnotatedString(title),
        detail = if (late) AnnotatedString(words) else null,
        alert = late,
        lead = { Lead(Glyph.Card, colors.surfaceContainer, colors.onSurfaceVariant) },
        below = if (late) null else ({ DueLine(words) }),
        trail = { Onward() },
        click = open,
    )
}

internal fun billReminder(payment: Payment) = Screen(Page.Reminder, null, "bill:" + payment.id)

/** All that waits, in one row. One bill opens itself, and several open a list. */
@Composable
private fun DueTogether(due: List<Payment>, go: (Screen) -> Unit) {
    val sum = remember(due) { dueTogether(due) } ?: return
    var listed by rememberSaveable { mutableStateOf(false) }
    val late = sum.first < LocalDate.now()
    val names =
        due.map { it.owedInline() }.let { all ->
            when (all.size) {
                1 -> all[0]
                2 -> all[0] + " and " + all[1]
                else -> all[0] + " and ${all.size - 1} more"
            }
        }
    val day = (if (late) "was due " + lastInline(sum.first) else (if (sum.sameDay) "" else "first on ") + nextInline(sum.first)).replaceFirstChar(Char::uppercase)
    DueRow(
        when {
            sum.total == null -> if (due.size == 1) "1 bill to pay" else "${due.size} bills to pay"
            sum.open -> sum.total.show() + " or more due"
            else -> sum.total.show() + " due"
        },
        "$day, $names",
        late,
    ) {
        if (due.size == 1) go(Screen(Page.Transaction, due[0].id)) else listed = true
    }
    if (listed)
        ChirlSheet("To pay", { listed = false }) {
            Column {
                due.forEach { bill ->
                    DueItem(
                        bill.icon(),
                        bill.owed(),
                        bill.dueWords(),
                        bill.money.amount?.show() ?: "Unknown",
                        bill.money.due!! < LocalDate.now(),
                    ) {
                        listed = false
                        go(Screen(Page.Transaction, bill.id))
                    }
                }
            }
        }
}

/** What one month cost, week by week, then what is due and what was paid. */
@Composable
internal fun MoneyScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val zone = ZoneId.systemDefault()
    val all = remember(state.payments, state.prefs?.money) { state.money }
    val today = LocalDate.now()
    val due = remember(all, state.dues, state.prefs?.dismissed) { state.toPay() }
    val paid = remember(all) { all.filterNot { it.asks() }.groupBy { YearMonth.from(dayOf(it.message.timestamp)) } }
    val now = YearMonth.from(today)
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val month = chosen?.let(YearMonth::parse) ?: now
    val months = remember(paid, now) { (paid.keys + now).sortedDescending() }
    val spent = remember(all, month, today) { spending(all, if (month == now) today else month.atEndOfMonth(), zone) }
    val list = paid[month].orEmpty()
    val missing = state.messages is Content.Loading || state.messages is Content.Retry || state.messages is Content.Denied
    val ready = !missing && all.isNotEmpty()
    PageHead(
        if (ready) monthName(month.atDay(1)) else null,
        end = if (ready && months.size > 1) ({ SpringIconButton({ picking = true }) { Icon(Glyph.Calendar, "Pick a month") } }) else null,
    )
    if (picking)
        ChirlSheet("Which month?", { picking = false }) {
            Column {
                months.forEach { each ->
                    val sum = remember(all, each) { spending(all, if (each == now) today else each.atEndOfMonth(), zone).total }
                    AnswerRow(monthName(each.atDay(1)), sum.show() + " spent", each == month) {
                        chosen = each.toString()
                        picking = false
                    }
                }
            }
        }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        if (missing) {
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
            Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp)) {
                Faint(if (month == now) "Spent so far" else "Spent")
                HugeSum(spent.total.show())
            }
        }
        if (spent.total.minor > 0)
            item(key = "weeks") {
                val most = spent.weeks.maxOf { it.spent.minor }.coerceAtLeast(1)
                SumBars(
                    spent.weeks.mapIndexed { i, week ->
                        val going = month == now && i == spent.weeks.lastIndex
                        Bar(
                            if (going) "This week" else if (week.from == week.to) "${week.from}" else "${week.from} to ${week.to}",
                            week.spent.show(),
                            week.spent.minor.toFloat() / most,
                            going,
                        )
                    },
                    Modifier.padding(top = 8.dp, bottom = 8.dp),
                )
            }
        if (due.isNotEmpty() && month == now) item(key = "due") { DueTogether(due, go) }
        item(key = "head") { SectionHead("Payments", action = "By account") { go(Screen(Page.Accounts)) } }
        if (list.isEmpty()) item(key = "none") { Footnote("No text about a payment in this month.", Modifier.padding(top = 0.dp)) }
        items(list.size, key = { list[it].id }, contentType = { "payment" }) { at -> PaymentRow(list[at], go) }
        item(key = "foot") {
            Footnote(
                "Read from " + (if (spent.texts == 1) "1 bank text" else "${spent.texts} bank texts") + ", on this phone." +
                    if (spent.others > 0) " Payments in other currencies are not added." else ""
            )
        }
    }
}

/** Payments shown under an account before the rest folds away. */
private const val FEW = 4

@Composable
internal fun AccountsScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val all = remember(state.payments, state.prefs?.money) { state.money }
    val due = remember(all, state.dues, state.prefs?.dismissed) { state.toPay() }
    val accounts = remember(all) { accounts(all) }
    var open by rememberSaveable { mutableStateOf(emptyList<String>()) }
    PageHead("By account")
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (state.messages is Content.Loading || state.messages is Content.Retry || state.messages is Content.Denied) {
            item { TextsMissing(state, model::retry) }
            return@LazyColumn
        }
        if (due.isEmpty() && accounts.isEmpty())
            item { EmptyState(Art.Purse, "No accounts yet", "They appear when a bank’s text names an account or a card.") }
        accounts.forEach { account ->
            val name = account.name
            val shown = if (name in open || account.payments.size <= FEW + 1) account.payments else account.payments.take(FEW)
            item(key = "head-$name") { AccountHead(account) }
            items(shown.size, key = { shown[it].id }, contentType = { "payment" }) { at ->
                val payment = shown[at]
                HangingRow(payment.who(), payment.how(), { PaymentSum(payment) }) { go(Screen(Page.Transaction, payment.id)) }
            }
            if (shown.size < account.payments.size)
                item(key = "more-$name") {
                    WordLink("Show ${account.payments.size - shown.size} more", Glyph.Down, Modifier.padding(start = 66.dp)) { open = open + name }
                }
            item(key = "gap-$name") { Spacer(Modifier.height(12.dp)) }
        }
        items(due.size, key = { "due-" + due[it].id }) { at ->
            val bill = due[at]
            val late = bill.money.due!! < LocalDate.now()
            val to = if (bill.money.channel == Channel.Card) " due on " else " due to "
            DueRow((bill.money.amount?.show() ?: "Unknown sum") + to + bill.owedInline(), bill.dueWords().removePrefix("Due ").replaceFirstChar(Char::uppercase), late) {
                go(Screen(Page.Transaction, bill.id))
            }
        }
        if (due.isNotEmpty() || accounts.isNotEmpty())
            item(key = "foot") { Footnote("Chirl shows payments, not balances. One missing text would make a balance wrong.") }
    }
}

/** An account and what left it lately. Money that came in is not taken off. */
@Composable
private fun AccountHead(account: Account) {
    val today = LocalDate.now()
    val spent = remember(account, today) { spending(account.payments, today, ZoneId.systemDefault()) }
    val (words, sum) =
        when {
            spent.weeks.last().spent.minor > 0 -> "Spent this week" to spent.weeks.last().spent
            spent.total.minor > 0 -> "Spent this month" to spent.total
            else -> "Nothing spent this month" to null
        }
    ChirlRow(
        AnnotatedString(account.name),
        Modifier.semantics { heading() },
        detail = AnnotatedString(words),
        lead = { Lead(Glyph.Bank) },
        trail = sum?.let { { Sum(it.show()) } },
    )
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
    val context = LocalContext.current
    val message = state.events.find { it.id == route.id }
    if (message == null) {
        if (state.messages is Content.Ready || state.messages is Content.Empty) EmptyState(Art.Trays, "This message was deleted")
        else TextsMissing(state, model::retry)
        return
    }
    // The original reading stays available after "Not a payment", so a mistake can be undone.
    val payment = state.payments.find { it.id == route.id }
    val fix = state.prefs?.money?.get(message.id)
    var fixing by rememberSaveable { mutableStateOf(false) }
    val now = remember(payment, fix) { payment?.let { listOf(it).corrected(listOfNotNull(fix?.let { f -> it.id to f }).toMap()).singleOrNull() } }
    val bill = now?.asks() == true
    PageHead(
        when {
            now == null -> "Text"
            bill -> now.owed()
            now.money.kind == MoneyKind.Received -> "Money received"
            else -> "Payment"
        },
        end = now?.let { { SpringIconButton({ shareWords(context, it.words()) }) { Icon(Glyph.Share, if (bill) "Send the bill to someone" else "Share") } } },
    )
    val from = message.number + ", " + lastDay(dayOf(message.timestamp)).let { if (it == "Today") message.time else it + " " + message.time }
    fun chat() = go(Screen(Page.Chat, message.number, message.id))
    if (now != null && bill) BillPage(now, state, model, go, from, ::chat) { fixing = true }
    else
        FootPage(
            foot = {
                if (payment != null)
                    BigButton(
                        "Not right? Correct it",
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        ink = MaterialTheme.colorScheme.onSurface,
                        icon = Glyph.Edit,
                    ) {
                        fixing = true
                    }
            }
        ) {
            if (now != null) PaymentFacts(now, message, state, go)
            else if (fix == "None") Footnote("You marked this text as not about money.", Modifier.padding(bottom = 12.dp))
            if (now != null) SectionHead("The text")
            TheText(message.label, from, ::chat)
        }
    if (fixing && payment != null)
        FixSheet(payment, fix, { fixing = false }) { value ->
            fixing = false
            model.change { it.copy(money = if (value == null) it.money - message.id else it.money + (message.id to value)) }
        }
}

@Composable
private fun PaymentFacts(payment: Payment, message: Interaction, state: AppState, go: (Screen) -> Unit) {
    val money = payment.money
    val came = money.kind == MoneyKind.Received
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        LargeLead(payment.icon())
        Column(Modifier.weight(1f)) {
            HugeSum((if (came) "+" else "") + (money.amount?.show() ?: "Unknown"), size = 44)
            Text(payment.who().takeIf { money.party != null } ?: payment.name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
    }
    Fact("When", lastDay(dayOf(message.timestamp)) + ", " + message.time)
    val account = payment.accountName()
    Fact(
        if (came) "Paid into" else "Paid with",
        when {
            account == null -> if (money.channel == Channel.Unknown) "Not in the text" else money.channel.label
            money.channel == Channel.Card || money.channel == Channel.Unknown -> account
            else -> money.channel.label + ", " + account
        },
    )
    money.reference?.let { Fact("Reference", inGroups(it)) }
    val before = remember(payment, state.payments, state.prefs?.money) { hereBefore(payment, state.money).take(3) }
    if (before.isNotEmpty()) {
        SectionHead(if (came) "Sent before" else "Here before")
        before.forEach { old ->
            PlainRow(
                payment.icon(),
                AnnotatedString(shortDay(dayOf(old.message.timestamp))),
                detail = old.money.account?.takeIf { old.money.channel == Channel.Card }?.let { "Card " + it.takeLast(4) } ?: old.money.channel.label,
                lead = 64.dp,
                trail = { PaymentSum(old) },
            ) {
                go(Screen(Page.Transaction, old.id))
            }
        }
    }
}

/** What the text is really about. Nothing changes before Done. */
@Composable
private fun FixSheet(payment: Payment, fix: String?, close: () -> Unit, set: (String?) -> Unit) {
    val read = payment.money.kind.name
    var chosen by rememberSaveable { mutableStateOf(fix ?: read) }
    val month = monthName(dayOf(payment.message.timestamp))
    ChirlSheet("What is this text about?", close, if (fix != null) "You corrected this one." else "Chirl can misread a text.") {
        Column {
            listOf(
                    Triple(MoneyKind.Spent.name, "Money spent", "Counts in $month"),
                    Triple(MoneyKind.Received.name, "Money received", "Shows with a plus"),
                    Triple(MoneyKind.Bill.name, "Bill to pay", "Chirl watches the due date"),
                    Triple(MoneyKind.Reminder.name, "Upcoming payment", "Taken from your account by itself"),
                    Triple("None", "Not about money", "Leaves Money alone"),
                )
                .forEach { (key, title, detail) -> AnswerRow(title, detail, chosen == key) { chosen = key } }
        }
        // What Chirl read by itself needs no correction.
        BigButton("Done") { set(chosen.takeIf { it != read }) }
    }
}

private fun Payment.words(): String =
    if (asks())
        listOfNotNull(billName() + " bill" + (money.amount?.let { ", " + it.show() } ?: ""), money.due?.let { "due " + fullDay(it) }).joinToString(", ")
    else
        listOfNotNull(
                money.amount?.show() ?: "A payment",
                money.party?.let { (if (money.kind == MoneyKind.Received) "from " else "to ") + it },
                "on " + fullDay(dayOf(message.timestamp)),
                money.reference?.let { "reference $it" },
            )
            .joinToString(" ")

/** What is due and when, who else could pay it, and the bills before it. Paying itself always happens in your bank's app. */
@Composable
private fun BillPage(bill: Payment, state: AppState, model: ConnectModel, go: (Screen) -> Unit, from: String, chat: () -> Unit, fix: () -> Unit) {
    val money = bill.money
    val done = state.prefs?.dismissed.orEmpty()
    val paid = bill.id in done
    val colors = MaterialTheme.colorScheme
    val before = remember(bill, state.payments, state.prefs?.money) { earlierBills(bill, state.money) }
    FootPage(foot = { BillButtons(bill, paid, state, model, go) }) {
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp)) {
            val late = money.due != null && money.due < LocalDate.now()
            when {
                paid -> Faint("You marked it as paid")
                money.due == null -> Faint("No due date in the text")
                late -> Text("Was due " + fullDay(money.due) + ", " + daysAway(money.due), style = MaterialTheme.typography.titleSmall, color = colors.error)
                else -> DueLine("Due " + fullDay(money.due) + ", " + daysAway(money.due), style = MaterialTheme.typography.titleSmall)
            }
            HugeSum(money.amount?.show() ?: "Unknown", Modifier.padding(top = 6.dp), 64)
            money.minimumDue?.let { Faint("Or at least " + it.show()) }
            before.firstOrNull()?.let { old ->
                val sent = monthName(dayOf(old.message.timestamp))
                when (val more = moreThan(bill, old)) {
                    null -> Unit
                    0L -> Faint("The same as $sent")
                    else -> Faint(Amount(kotlin.math.abs(more), money.amount!!.currency).show() + (if (more > 0) " more than " else " less than ") + sent)
                }
            }
        }
        money.reference?.let { Fact("Reference", inGroups(it)) }
        if (!paid) SomeoneElse(bill, state, model, go)
        if (before.isNotEmpty()) SectionHead("Earlier")
        before.take(3).forEach { old ->
            val ticked = old.id in done
            PlainRow(
                if (ticked) Glyph.Check else Glyph.Receipt,
                AnnotatedString(monthName(dayOf(old.message.timestamp))),
                detail = if (ticked) "You marked it as paid" else old.money.due?.let { "Was due " + inline(it) }.orEmpty(),
                tint = if (ticked) colors.primary else colors.onSurfaceVariant,
                lead = 52.dp,
                trail = { Sum(old.money.amount?.show() ?: "Unknown") },
            ) {
                go(Screen(Page.Transaction, old.id))
            }
        }
        TextFold(bill.message.label, from, chat)
        WordLink("Not right? Correct it", Glyph.Edit, tap = fix)
        Footnote("Chirl never pays for you.", Modifier.padding(top = 0.dp))
    }
}

/** The person you write with most is the likeliest to share a bill. Send only fills in a draft. */
@Composable
private fun SomeoneElse(bill: Payment, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val near =
        remember(state.conversations) {
            state.conversations
                .filter { it.latest.personId.isNotEmpty() && it.latest.members.isEmpty() }
                .maxByOrNull { it.messages.size }
                ?.latest
        } ?: return
    val person = state.directory.person(near.personId) ?: return
    val send: @Composable (Modifier) -> Unit = { place ->
        SpringTonalButton(
            {
                model.suggestDraft(near.number, bill.words())
                go(Screen(Page.Chat, near.number))
            },
            place.heightIn(min = 48.dp),
            shape = Corners.button(48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Icon(Glyph.Send, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Send", style = MaterialTheme.typography.labelLarge)
        }
    }
    ChirlRow(
        AnnotatedString("Someone else paying?"),
        detail = AnnotatedString("Send " + person.name.substringBefore(' ') + " the amount and date"),
        lead = { Face(person, 52.dp) },
        trail = if (cramped()) null else ({ send(Modifier) }),
    )
    if (cramped()) send(Modifier.fillMaxWidth())
}

@Composable
private fun BillButtons(bill: Payment, paid: Boolean, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val set = (state.reminders as? Content.Ready)?.value.orEmpty().filter { it.pending && it.sourceId == bill.id }
    if (paid) {
        BigButton("Not paid yet", color = MaterialTheme.colorScheme.surfaceContainer, ink = MaterialTheme.colorScheme.onSurface, icon = Glyph.Restore) {
            model.change { it.copy(dismissed = it.dismissed - bill.id) }
        }
        return
    }
    val morning = remember(bill, set.isEmpty()) { bill.money.due?.let { billMorning(it, LocalDateTime.now()) } }
    Joined(
        listOf(
            Part("Mark as paid", Glyph.Check) {
                model.change { it.copy(dismissed = it.dismissed + bill.id) }
                // A paid bill needs no reminder. Undo brings both back.
                if (set.isNotEmpty()) model.changeReminders({ set.forEach { delete(it.id) } }) {}
                model.notices.offer("Marked as paid", "Undo") {
                    model.change { it.copy(dismissed = it.dismissed - bill.id) }
                    if (set.isNotEmpty()) model.changeReminders({ set.forEach { put(it) } }) {}
                }
            },
            when {
                set.isNotEmpty() -> Part("Reminder set", Glyph.Bell, "Reminder set. Change it") { go(Screen(Page.Reminder, null, "edit:" + set.first().id)) }
                // Without a day ahead, you choose it.
                morning == null -> Part("Remind me", Glyph.Bell) { go(billReminder(bill)) }
                else -> {
                    val day = nextDay(morning.toLocalDate())
                    val at = day + " " + morning.format(DateTimeFormatter.ofPattern("HH:mm"))
                    Part("Remind me " + buttonDay(morning.toLocalDate()), Glyph.Bell, "Remind me: $at") {
                        val reminder =
                            Reminder(
                                // The bill names it, so two quick taps make one reminder.
                                "bill:" + bill.id,
                                "Pay " + bill.billName(),
                                morning.millis(),
                                kind = ReminderKind.Bill,
                                sourceId = bill.id,
                                wall = morning.toString(),
                            )
                        model.changeReminders({ put(reminder) }) { saved ->
                            if (saved) model.notices.offer("Reminder set for " + nextInline(morning.toLocalDate()) + ", " + at.substringAfterLast(' '), "Undo") { model.changeReminders({ delete(reminder.id) }) {} }
                            else model.notices.fail("Couldn’t save the reminder. Try again.")
                        }
                    }
                }
            },
        ),
        height = 60.dp,
    )
}

/** Short enough for half a row: "Sunday", but "Wed" and "26 Jan". */
private fun buttonDay(day: LocalDate, today: LocalDate = LocalDate.now()): String =
    if (day == today) "today"
    else if (day >= today.plusDays(7)) day.format(DateTimeFormatter.ofPattern("d MMM"))
    else day.format(DateTimeFormatter.ofPattern("EEEE")).takeIf { it.length <= 6 } ?: day.format(DateTimeFormatter.ofPattern("EEE"))

/** A bill or a payment that will come. */
internal fun Payment.asks() = money.kind == MoneyKind.Bill || money.kind == MoneyKind.Reminder

/** "412 555 8890" and "5122 3344 5566". Easier to read out at a counter. */
internal fun inGroups(number: String): String =
    when {
        !number.all(Char::isDigit) -> number
        number.length == 10 -> number.take(3) + " " + number.substring(3, 6) + " " + number.drop(6)
        number.length == 12 -> number.chunked(4).joinToString(" ")
        else -> number
    }
