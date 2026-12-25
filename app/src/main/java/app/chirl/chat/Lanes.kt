package app.chirl.chat

import app.chirl.look.*
import java.util.Locale
import androidx.annotation.RequiresApi
import android.provider.Settings
import android.os.Build
import android.net.Uri
import android.content.Intent
import android.content.Context
import android.app.LocaleManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.chirl.*
import app.chirl.smart.Journey
import app.chirl.smart.Lane
import app.chirl.smart.Offer
import app.chirl.smart.Parcel
import app.chirl.smart.Stage
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Personal, Money, Updates and Offers, each with how many conversations wait unread. */
@Composable
internal fun Lanes(lane: Lane, unread: Map<Lane, Int>, choose: (Lane) -> Unit) {
    PickRow(Modifier.padding(vertical = 8.dp)) {
        Lane.entries.forEach { PickChip(it.title, it == lane, unread[it] ?: 0) { choose(it) } }
    }
}

/** What waits in the Money lane above its senders. */
@Composable
internal fun MoneyTop(go: (Screen) -> Unit) =
    MenuRow(Glyph.Wallet, "Bills and spending", "What your bank texts say") { go(Screen(Page.Finance)) }

/** The code of this moment, then what is on its way to the person, then where the rest is. */
@Composable
internal fun UpdatesTop(state: AppState, go: (Screen) -> Unit) {
    val live = remember(state.codes) { liveCode(state.codes, System.currentTimeMillis()) }
    Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
        live?.let { LiveCode(it, state, large = false) }
        if (state.journeys.isNotEmpty() || state.parcels.isNotEmpty())
            Group {
                state.journeys.take(3).forEach { TripRow(it, go) }
                state.parcels.take(4).forEach { ParcelRow(it, go) }
            }
        Group {
            MenuRow(Glyph.Calendar, "Coming up", "Everything your texts mention, by day") { go(Screen(Page.Upcoming)) }
            MenuRow(
                Glyph.Key,
                "Codes",
                when (val days = state.prefs?.codesFor ?: 1) {
                    0 -> "Kept until you delete them"
                    1 -> "Cleared after a day"
                    else -> "Cleared after $days days"
                },
            ) {
                go(Screen(Page.Codes))
            }
        }
    }
}

/** A journey ahead. A cancelled one shows until its day passes. */
@Composable
private fun TripRow(journey: Journey, go: (Screen) -> Unit) {
    val t = journey.trip
    val (coach, seat) = t.place()
    val at = listOfNotNull(t.day?.let { nextDay(it) }, t.time?.format(DateTimeFormatter.ofPattern("HH:mm"))).joinToString(" ")
    MenuRow(
        t.kind.icon(),
        t.route() ?: listOfNotNull(t.kind.title, t.number).joinToString(" "),
        listOfNotNull(
                if (t.cancelled) "Cancelled" else null,
                at.ifEmpty { null },
                coach?.let { "coach $it" },
                seat?.let { "seat $it" },
                if (seat == null) "PNR ${t.pnr}" else null,
            )
            .joinToString(", "),
        alert = t.cancelled,
    ) {
        go(Screen(Page.Trip, t.pnr))
    }
}

/** A parcel on its way. Tapping it opens the shop's texts. */
@Composable
private fun ParcelRow(parcel: Parcel, go: (Screen) -> Unit) {
    val d = parcel.delivery
    MenuRow(
        if (d.stage == Stage.Missed) Glyph.Warn else Glyph.Box,
        (d.item ?: d.order?.let { "Order $it" } ?: "Parcel").replaceFirstChar(Char::uppercase),
        // A plain phrase, not facts glued together: "Arriving today, from JM-SHOPIX-S".
        stageLine(d.stage, d.expected) + ", from " + parcel.message.number,
        alert = d.stage == Stage.Missed,
    ) {
        go(Screen(Page.Chat, parcel.message.number))
    }
}

private fun stageLine(stage: Stage, expected: LocalDate?): String =
    if (stage != Stage.Shipped || expected == null) stage.title else "Arriving " + nextInline(expected)

/** Coupons that still work, then the rule that clears old ones. */
@Composable
internal fun OffersTop(state: AppState, keep: () -> Unit) {
    val context = LocalContext.current
    val days = state.prefs?.offersFor ?: 0
    Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        state.offers.take(4).forEach { offer -> Coupon(offer) { copyText(context, offer.code) } }
        Group {
            MenuRow(
                Glyph.Bin,
                "Clear old offers",
                if (days == 0) "Off. Offers stay until you delete them" else "Older than $days days go to Trash",
                click = keep,
            )
        }
    }
}

/** One coupon, with its code where scissors would cut. */
@Composable
private fun Coupon(offer: Offer, copy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SpeakCard(
        color = colors.surfaceContainer,
        ink = colors.onSurface,
        shape = Corners.SmallCard,
        padding = PaddingValues(horizontal = 16.dp, vertical = 15.dp),
        gap = 12.dp,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Text(offer.message.number, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            offer.ends?.let { Text("Ends " + nextInline(it), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
        }
        Text(offer.title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val line = colors.outline
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).drawBehind {
                    val width = 2.dp.toPx()
                    drawRoundRect(
                        line,
                        Offset(width / 2, width / 2),
                        Size(size.width - width, size.height - width),
                        CornerRadius(14.dp.toPx()),
                        Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                    )
                }
                    .padding(horizontal = 14.dp),
                Alignment.CenterStart,
            ) {
                Text(offer.code, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, letterSpacing = .05.em))
            }
            CopyDot("Copy " + offer.code, colors.secondaryContainer, copy)
        }
    }
}

/** Select, Trash and Spam, which do not need a place of their own at the top. */
@Composable
internal fun MoreMenu(go: (Screen) -> Unit, select: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        SpringIconButton({ open = true }) { Icon(Glyph.More, "More") }
        DropdownMenu(open, { open = false }) {
            if (select != null)
                DropdownMenuItem(
                    { Text("Select") },
                    { open = false; select() },
                    leadingIcon = { Icon(Glyph.Done, null) },
                )
            DropdownMenuItem(
                { Text("Inbox rules") },
                { open = false; go(Screen(Page.Rules)) },
                leadingIcon = { Icon(Glyph.Tune, null) },
            )
            DropdownMenuItem(
                { Text("Scheduled texts") },
                { open = false; go(Screen(Page.Scheduled)) },
                leadingIcon = { Icon(Glyph.Clock, null) },
            )
            DropdownMenuItem(
                { Text("Trash") },
                { open = false; go(Screen(Page.Trash)) },
                leadingIcon = { Icon(Glyph.Bin, null) },
            )
            DropdownMenuItem(
                { Text("Spam protection") },
                { open = false; go(Screen(Page.Protection)) },
                leadingIcon = { Icon(Glyph.Shield, null) },
            )
        }
    }
}

/** What each lane holds, in the words of the person who chooses one. */
private val Lane.holds
    get() =
        when (this) {
            Lane.Personal -> "People you know"
            Lane.Money -> "Payments, bills, banks"
            Lane.Updates -> "Codes, parcels, trips, tickets"
            Lane.Offers -> "Quiet, no sound"
        }

/** Where the chosen conversations go from now on. [who] is the sender when there is only one. */
@Composable
internal fun MoveSheet(who: String?, now: Lane?, cancel: () -> Unit, block: (() -> Unit)?, move: (Lane) -> Unit) {
    var chosen by remember { mutableStateOf(now) }
    ChirlSheet(
        if (who != null) "Move $who" else "Move to",
        cancel,
        "New texts from this sender will go there too. Your choice always beats Chirl’s.",
    ) {
        LanePicks(chosen) { chosen = it }
        Joined(
            listOfNotNull(
                block?.let { Part("Block sender", Glyph.Shield, tap = it) },
                Part("Move", Glyph.Swap, enabled = chosen != null && chosen != now) { chosen?.let(move) },
            ),
            main = if (block != null) 1 else 0,
            height = 60.dp,
            round = 28.dp,
        )
    }
}

@Composable
private fun LanePicks(chosen: Lane?, choose: (Lane) -> Unit) = Group {
    Lane.entries.forEach { AnswerRow(it.title, it.holds, it == chosen) { choose(it) } }
}

private val OFFER_DAYS = listOf(0 to "Never", 7 to "7 days", 30 to "30 days")

/** How long offers stay before they go to Trash. */
@Composable
internal fun KeepSheet(days: Int, cancel: () -> Unit, keep: (Int) -> Unit) =
    ChirlSheet("Clear old offers", cancel, "Older offers move to Trash once a day, and you can restore them from there.") {
        Group { OFFER_DAYS.forEach { (value, label) -> AnswerRow(if (value == 0) label else "After $label", chosen = value == days) { keep(value) } } }
    }

/** What Messages does on its own: what it clears, where it opens and what it adds to a text. */
@Composable
internal fun RulesScreen(state: AppState, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    var opening by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }
    PageBody(0.dp) {
        app.chirl.look.SectionHead("Clear old texts")
        Group {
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
        Group {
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
            OutlinedTextField(words, { words = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Signature") }, singleLine = true, shape = Corners.Field)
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
