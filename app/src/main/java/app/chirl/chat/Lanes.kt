package app.chirl.chat

import app.chirl.look.*
import java.util.Locale
import androidx.annotation.RequiresApi
import android.provider.Settings
import android.os.Build
import android.net.Uri
import android.content.Intent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import app.chirl.smart.Channel
import app.chirl.smart.Code
import app.chirl.smart.Payment
import app.chirl.smart.codePurpose
import app.chirl.smart.ended
import app.chirl.smart.findLinks
import app.chirl.smart.friendlySender
import app.chirl.smart.show
import app.chirl.smart.spending
import app.chirl.sms.Conversation
import app.chirl.sms.copyCode
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.content.Context
import android.app.LocaleManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.smart.Journey
import app.chirl.smart.Lane
import app.chirl.smart.Parcel
import app.chirl.smart.Stage
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Personal, Money, Updates and Offers, each with how many conversations wait unread. */
@Composable
internal fun Lanes(lane: Lane, unread: Map<Lane, Int>, choose: (Lane) -> Unit) {
    ChipBar(Modifier.padding(vertical = 8.dp), chosen = lane.ordinal) {
        Lane.entries.forEach { PickChip(it.title, it == lane, unread[it] ?: 0, inset = 12.dp) { choose(it) } }
    }
}

/** The code of this moment, on top of the people, because it is needed right now. */
@Composable
internal fun LiveStrip(state: AppState) {
    val message = remember(state.codes) { liveCode(state.codes, System.currentTimeMillis()) } ?: return
    val code = message.code ?: return
    val context = LocalContext.current
    val until = message.codeExpiry ?: (message.timestamp + 10 * 60_000L)
    val left by
        produceState(until - System.currentTimeMillis(), until) {
            while (true) {
                value = until - System.currentTimeMillis()
                if (value <= 0) break
                delay(1_000)
            }
        }
    if (left <= 0) return
    Box(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        CodeStrip(
            codeTitle(message.label, message.number, state.owner(message.number)?.name),
            code.spaced,
            code.value.toList().joinToString(" "),
            // A text that says no time gets no clock.
            if (message.codeExpiry == null) message.time else clockLeft(left),
        ) {
            copyCode(context, code.value)
        }
    }
}

/** "4:12", or "2 h" for a code that lasts long. */
internal fun clockLeft(left: Long): String {
    val seconds = (left.coerceAtLeast(0) + 999) / 1000
    return if (seconds >= 3600) "${(seconds + 3599) / 3600} h" else "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}

/** What has to be paid, then what went out this month. */
@Composable
internal fun MoneyTop(state: AppState, go: (Screen) -> Unit) {
    val today = LocalDate.now()
    val due = remember(state.payments, state.dues, state.prefs) { state.toPay(today).take(2) }
    val spent = remember(state.payments, state.prefs, today) { spending(state.money, today, ZoneId.systemDefault()) }
    Column(Modifier.padding(bottom = 8.dp)) {
        if (due.isNotEmpty()) {
            SectionHead("Due next")
            due.forEach { bill ->
                val day = bill.money.due ?: return@forEach
                val late = day < today
                DueItem(
                    if (bill.money.channel == Channel.Card) Glyph.Card else Glyph.Receipt,
                    bill.friendlyName(state),
                    listOfNotNull(
                            if (late) "Was due " + inline(day) else nextDay(day, today),
                            bill.money.minimumDue?.let { "at least " + it.show() },
                        )
                        .joinToString(", "),
                    bill.money.amount?.show().orEmpty(),
                    late,
                ) {
                    go(Screen(Page.Transaction, bill.id))
                }
            }
            val last = due.last()
            Spacer(Modifier.height(4.dp))
            RowActions(
                listOf(
                    Part("Open the bill", Glyph.Receipt, "Open the bill from " + last.friendlyName(state)) { go(Screen(Page.Transaction, last.id)) },
                    Part("Remind me", Glyph.Bell, "Remind me about " + last.friendlyName(state)) { go(billReminder(last)) },
                )
            )
            Spacer(Modifier.height(12.dp))
        }
        if (spent.total.minor > 0) BigSum("Spent in " + today.format(DateTimeFormatter.ofPattern("LLLL")), spent.total.show()) { go(Screen(Page.Finance)) }
        else MenuRow(Glyph.Wallet, "Bills and spending", "What your bank texts say", quiet = true) { go(Screen(Page.Finance)) }
    }
}

/** "Novabank card 4021": the name the bank uses, with the card when there is one. */
private fun Payment.friendlyName(state: AppState): String {
    val name = state.owner(message.number)?.name ?: friendlySender(message.number, listOf(message.label))
    val card = billName()
    return if (card.startsWith("Card ending ")) card.replace("Card ending", "$name card") else card.replace(sender, name)
}

/** What comes to the door today, then what is ahead, then the texts. */
@Composable
internal fun UpdatesTop(state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val coming = comingUp(state).filterNot { it.id.startsWith("parcel-") || it.id.startsWith("bill-") }.take(3)
    val gone = state.journeys.filter { it.trip.cancelled }
    val parcels = state.parcels.take(4)
    Column(Modifier.padding(bottom = 8.dp)) {
        if (parcels.isNotEmpty()) {
            val first = parcels.first()
            SectionHead(first.delivery.stage.title)
            parcels.forEach { parcel ->
                val code = if (parcel === first) driverCode(parcel, state.codes) else null
                ParcelRow(parcel, code?.value, first.delivery.stage == parcel.delivery.stage, go)
                if (parcel === first && parcel.delivery.stage != Stage.Missed) {
                    val done = parcel.delivery.stage.step
                    Steps(done, 4, "Step $done of 4", Modifier.padding(top = 4.dp, bottom = 12.dp))
                    val link = remember(parcel) { findLinks(parcel.message.label).firstOrNull { it.target.startsWith("http") }?.target }
                    RowActions(
                        listOfNotNull(
                            code?.let { Part("Copy ${it.spaced}", Glyph.Copy) { copyText(context, it.value) } },
                            if (link != null) Part("Track", Glyph.Open) { launchExternal(context, Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                            else Part("Open the text", Glyph.Message) { go(Screen(Page.Chat, parcel.message.number)) },
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        gone.forEach { TripRow(it, go) }
        if (coming.isNotEmpty()) {
            SectionHead("Next", action = "See all") { go(Screen(Page.Upcoming)) }
            coming.forEach { next ->
                ChirlRow(
                    AnnotatedString(next.title),
                    detail = AnnotatedString(next.inDay()),
                    lead = { DayMark(next.day) },
                    trail = { Onward() },
                ) {
                    go(next.target)
                }
            }
        } else MenuRow(Glyph.Calendar, "Coming up", "Everything your texts mention, by day", quiet = true) { go(Screen(Page.Upcoming)) }
    }
}

/** The four steps a parcel takes: ordered, sent, on the road today, and at your door. */
private val Stage.step
    get() =
        when (this) {
            Stage.Shipped -> 2
            Stage.OutForDelivery, Stage.Missed -> 3
            Stage.Delivered -> 4
        }

/** The code the driver asks for. It comes in a text of its own, on the same day and from the same shop. */
private fun driverCode(parcel: Parcel, codes: List<Interaction>): Code? =
    codes.firstOrNull {
        it.address == parcel.message.address && codePurpose(it.label) == "Delivery" &&
            kotlin.math.abs(it.timestamp - parcel.message.timestamp) < 24 * 3_600_000L
    }?.code

/** A journey that was called off. It shows until its day passes. */
@Composable
private fun TripRow(journey: Journey, go: (Screen) -> Unit) {
    val t = journey.trip
    MenuRow(
        t.kind.icon(),
        t.route() ?: listOfNotNull(t.kind.title, t.number).joinToString(" "),
        listOfNotNull("Cancelled", t.day?.let { nextInline(it) }, "PNR ${t.pnr}").joinToString(", "),
        alert = true,
    ) {
        go(Screen(Page.Trip, t.pnr))
    }
}

/** A parcel on its way. Tapping it opens the shop's texts. */
@Composable
private fun ParcelRow(parcel: Parcel, code: String?, underHead: Boolean, go: (Screen) -> Unit) {
    val d = parcel.delivery
    val shop = friendlySender(parcel.message.number, listOf(parcel.message.label))
    val stage = if (d.stage != Stage.Shipped || d.expected == null) d.stage.title.takeUnless { underHead } else "Arriving " + nextInline(d.expected)
    MenuRow(
        if (d.stage == Stage.Missed) Glyph.Warn else Glyph.Box,
        (d.item ?: d.order?.let { "Order $it" } ?: "Parcel").replaceFirstChar(Char::uppercase),
        if (code != null) "Give the driver code $code" else listOfNotNull(stage, "from $shop").joinToString(", ").replaceFirstChar(Char::uppercase),
        alert = d.stage == Stage.Missed,
        quiet = true,
        trail = {},
    ) {
        go(Screen(Page.Chat, parcel.message.number))
    }
}

/** Coupons that still work. [texts] are the ones of this lane, and [clear] takes those that are over. */
@Composable
internal fun OffersTop(state: AppState, texts: List<Conversation>, go: (Screen) -> Unit, clear: (List<Interaction>) -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val over by
        produceState(emptyList<Interaction>(), texts, state.prefs?.stars, today) {
            value = withContext(Dispatchers.Default) {
                ended(texts.flatMap { it.messages }, today, ZoneId.systemDefault()).filter { state.prefs?.starred(it) != true }
            }
        }
    Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(Glyph.BellOff, null, Modifier.size(20.dp), quiet)
            Text("Offers never make a sound", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = quiet)
            if (over.isNotEmpty())
                TextButton({ clear(over) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Clear ${over.size} ended", style = MaterialTheme.typography.labelLarge)
                }
        }
        state.offers.take(4).forEach { offer ->
            CouponCard(
                friendlySender(offer.message.number, listOf(offer.message.label)),
                offer.title,
                offer.ends?.let { if (it == today) "Ends tonight" else "Ends " + nextInline(it) },
                offer.ends == today,
                offer.code,
                { go(Screen(Page.Chat, offer.message.number)) },
            ) {
                offer.code?.let { copyText(context, it) }
            }
        }
    }
}

/** What Messages does not need at the top of every day. */
@Composable
internal fun MoreMenu(go: (Screen) -> Unit, select: (() -> Unit)?, unreadOnly: Boolean, unread: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    @Composable
    fun Item(label: String, icon: ImageVector, act: () -> Unit) =
        DropdownMenuItem({ Text(label) }, { open = false; act() }, leadingIcon = { Icon(icon, null) })
    Box {
        SpringIconButton({ open = true }) { Icon(Glyph.More, "More") }
        DropdownMenu(open, { open = false }) {
            select?.let { Item("Select", Glyph.Done, it) }
            unread?.let { Item(if (unreadOnly) "Show all" else "Only unread", Glyph.Message, it) }
            Item("Scheduled texts", Glyph.Clock) { go(Screen(Page.Scheduled)) }
            Item("Archived", Glyph.Archive) { go(Screen(Page.Archived)) }
            Item("Trash", Glyph.Bin) { go(Screen(Page.Trash)) }
            Item("Inbox rules", Glyph.Tune) { go(Screen(Page.Rules)) }
            Item("Spam protection", Glyph.Shield) { go(Screen(Page.Protection)) }
            // On the other tabs these two are buttons in the header.
            Item("Notifications", Glyph.Bell) { go(Screen(Page.Notifications)) }
            Item("Settings", Glyph.Sliders) { go(Screen(Page.Settings)) }
        }
    }
}

/** What each lane holds, in the words of the person who chooses one. */
private val Lane.holds
    get() =
        when (this) {
            Lane.Personal -> "People you know"
            Lane.Money -> "Payments, bills, banks"
            Lane.Updates -> "Codes, parcels, trips"
            Lane.Offers -> "Quiet, no sound"
        }

/** Where the chosen conversations go from now on. [who] is the sender when there is only one. */
@Composable
internal fun MoveSheet(who: String?, now: Lane?, cancel: () -> Unit, block: (() -> Unit)?, move: (Lane) -> Unit) {
    var chosen by remember { mutableStateOf(now) }
    ChirlSheet(
        if (who != null) "Move $who" else "Move to",
        cancel,
        if (who != null) "Every text from them goes there, old and new." else "Every text from these senders goes there, old and new.",
    ) {
        LanePicks(chosen) { chosen = it }
        Joined(
            listOfNotNull(
                block?.let { Part("Block ${who ?: "sender"}", Glyph.Block, danger = true, tap = it) },
                Part(
                    if (chosen == null || chosen == now) "Move" else "Move to ${chosen?.title}",
                    Glyph.Swap,
                    share = 1.3f,
                    enabled = chosen != null && chosen != now,
                ) { chosen?.let(move) },
            ),
            main = if (block != null) 1 else 0,
        )
    }
}

@Composable
private fun LanePicks(chosen: Lane?, choose: (Lane) -> Unit) = Column {
    Lane.entries.forEach { AnswerRow(it.title, it.holds, it == chosen) { choose(it) } }
}

private val OFFER_DAYS = listOf(0 to "Never", 7 to "7 days", 30 to "30 days")

/** How long offers stay before they go to Trash. */
@Composable
internal fun KeepSheet(days: Int, cancel: () -> Unit, keep: (Int) -> Unit) =
    ChirlSheet("Clear old offers", cancel, "Older offers move to Trash once a day, and you can restore them from there.") {
        Column { OFFER_DAYS.forEach { (value, label) -> AnswerRow(if (value == 0) label else "After $label", chosen = value == days) { keep(value) } } }
    }

/** What Messages does on its own: what it clears, where it opens and what it adds to a text. */
@Composable
internal fun RulesScreen(state: AppState, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    var opening by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }
    PageBody(0.dp) {
        app.chirl.look.SectionHead("Clear old texts")
        Column {
            SegmentRow("Codes", "Used or expired login codes", listOf(0 to "Never", 1 to "1 day", 7 to "7 days"), prefs.codesFor) { days ->
                change { it.copy(codesFor = days) }
            }
            SegmentRow("Offers", "Sales texts from businesses", OFFER_DAYS, prefs.offersFor) { days -> change { it.copy(offersFor = days) } }
            SegmentRow("Blocked senders", "Texts from numbers you blocked", OFFER_DAYS, prefs.blockedFor) { days ->
                change { it.copy(blockedFor = days) }
            }
        }
        Footnote("Cleared texts wait in Trash for 30 days. Texts from people and starred texts are never cleared.")
        app.chirl.look.SectionHead("Your inbox", Modifier.padding(top = 8.dp))
        Column {
            MenuRow(Glyph.Message, "Open Messages on", prefs.firstLane) { opening = true }
            SwitchRow(Glyph.Swap, "Swipe a conversation", if (prefs.rowSwipes) "Right to call, left to archive" else "Off. A swipe moves between tabs", prefs.rowSwipes) { on ->
                change { it.copy(rowSwipes = on) }
            }
            MenuRow(Glyph.Edit, "Signature", prefs.signature.ifEmpty { "Off" }) { signing = true }
            // Android 13 and newer keep a language for each app.
            if (Build.VERSION.SDK_INT >= 33) {
                val context = LocalContext.current
                MenuRow(Glyph.Letters, "Language", language(context)) {
                    launchExternal(context, Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }
            }
        }
    }
    if (opening)
        ChirlSheet("Open Messages on", { opening = false }) {
            LanePicks(Lane.entries.find { it.name == prefs.firstLane }) { lane ->
                change { it.copy(firstLane = lane.name) }
                opening = false
            }
        }
    if (signing) {
        var words by remember { mutableStateOf(prefs.signature) }
        ChirlSheet("Signature", { signing = false }, "Added under each text you send. It counts towards the length of the text.") {
            OutlinedTextField(words, { words = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Signature") }, singleLine = true, shape = Corners.button(56.dp))
            BigButton("Save", height = 60.dp) {
                change { it.copy(signature = words.trim()) }
                signing = false
            }
        }
    }
}

/** "English", or "English (India)" once the person chose a region for Chirl. */
@RequiresApi(33)
private fun language(context: Context): String {
    val chosen = context.getSystemService(LocaleManager::class.java).applicationLocales
    return if (chosen.isEmpty) "English" else chosen[0].getDisplayName(Locale.ENGLISH)
}
