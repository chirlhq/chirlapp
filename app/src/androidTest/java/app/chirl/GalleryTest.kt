package app.chirl

import app.chirl.look.*
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.smart.findCode
import app.chirl.sms.Planned
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import android.net.Uri
import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import android.view.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chirl.phone.*

/** Made-up people, calls and texts, placed around today. The same ones as on the design boards. */
internal object Sample {
    private val zone = ZoneId.systemDefault()
    val today: LocalDate = LocalDate.now()

    fun at(days: Long, hour: Int, minute: Int) =
        today.plusDays(days).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    internal fun ago(minutes: Long) = System.currentTimeMillis() - minutes * 60_000

    fun date(days: Long, pattern: String): String =
        today.plusDays(days).format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))

    val people =
        listOf(
            Person("priya", "Priya Nair", "4155550123", hue = 1, starred = true),
            Person("bela", "Bela Rao", "4155550145", hue = 3),
            Person("akash", "Akash Mehta", "4155550166", hue = 4),
            Person("mum", "Mum", "4155550177", hue = 2, starred = true),
            Person("kabir", "Kabir Shah", "4155557740", hue = 0, starred = true),
            Person("dev", "Dev Thomas", "4155550188", hue = 5),
            Person("anya", "Anya Sen", "4155550199", hue = 1),
        )

    private var next = 1000

    internal fun call(who: String, label: String, time: Long, missed: Boolean = false, new: Boolean = false) =
        Interaction(
            "call-${next++}", "", label, localTime(time), people.first { it.id == who }.phone, time,
            incoming = !label.startsWith("Outgoing"), missed = missed, unread = new,
        )

    internal fun text(from: String, body: String, time: Long, mine: Boolean = false, new: Boolean = false): Interaction {
        val number = people.find { it.id == from }?.phone ?: from
        val code = if (mine) null else findCode(body)
        return Interaction(
            "sms-${next++}", "", body, localTime(time), number, time, incoming = !mine, unread = new,
            thread = from.hashCode().toLong(), delivered = mine, code = code,
            codeExpiry = code?.validFor?.let { time + it },
        )
    }

    internal val calls =
        listOf(
            call("bela", "Incoming call, 6m 0s", ago(25)),
            call("akash", "Missed call", ago(42), missed = true, new = true),
            call("mum", "Incoming call, 24m 0s", ago(180)),
            call("mum", "Missed call", at(-1, 20, 40), missed = true, new = true),
            call("kabir", "Outgoing call, 4m 0s", at(-1, 18, 20)),
            call("dev", "Outgoing call", at(-1, 16, 2)),
            call("mum", "Outgoing call, 18m 0s", at(-1, 9, 30)),
            call("akash", "Outgoing call, 15m 0s", at(-3, 19, 10)),
            call("priya", "Incoming call, 28m 0s", at(-4, 18, 4)),
            call("bela", "Outgoing call, 21m 0s", at(-4, 18, 32)),
        )

    internal val texts =
        listOf(
            text("priya", "Dinner on Friday at 8?", ago(20), mine = true),
            text("priya", "Yes, see you there. Table for two booked", ago(12), new = true),
            text("bela", "Found the photo from the old house", at(-4, 19, 10)),
            text("bela", "You kept it all these years!", at(-4, 19, 14), mine = true),
            text("bela", "Thanks for the call, see you Saturday", ago(15), new = true),
            text("kabir", "Platform 4, near the stairs", ago(100), mine = true),
            text("mum", "Reached safely", ago(170)),
            text("akash", "Call me later", ago(330)),
            text("dev", "Sent the keys with Anya", at(-2, 17, 5), mine = true),
            text("anya", "Look at this one", at(-3, 11, 0)),
            text("QP-QUIKPY-T", "482913 is your Quikpy login OTP. Valid for 10 minutes. Never share this code.", ago(6), new = true),
            text("AD-NOVABK-T", "771204 is the OTP for your payment of Rs.1,240 on card 4021. Do not share.", ago(130)),
            text("JM-SHOPIX-S", "6630 is the delivery code for your Desk lamp. Tell it to the driver.", ago(220)),
            text("AD-NOVABK-T", "Rs.1,240.00 spent on Novabank Card XX4021 at Green Leaf Grocers on ${date(0, "dd-MM-yy")}.", ago(17), new = true),
            text("AD-NOVABK-T", "Rs.500.00 debited from A/c XX2231 to Metro recharge via UPI. Ref 512233445566.", at(-1, 8, 12)),
            text("AD-NOVABK-T", "Rs.850.00 credited to A/c XX2231 from Kabir Shah via UPI. Ref 512233445511.", at(-1, 21, 2)),
            text("AD-NOVABK-T", "Rs.500.00 debited from A/c XX2231 to Corner Books via UPI. Ref 512233441100.", at(-3, 13, 30)),
            text("AD-NOVABK-T", "Rs.4,200.00 debited from A/c XX2231 to Lake View Rent via UPI. Ref 512233440001.", at(-9, 10, 0)),
            text("AD-NOVABK-T", "Rs.6,150.00 spent on Novabank Card XX4021 at Harbour Travel.", at(-14, 10, 0)),
            text("AD-NOVABK-T", "Your Novabank Card XX4021 statement: total due Rs.6,310.00, minimum due Rs.320.00, due on ${date(4, "dd-MM-yyyy")}.", at(-2, 9, 0)),
            text("VM-CITYPW-S", "City Power: your bill of Rs.2,180.00 is due on ${date(4, "dd-MM-yyyy")}. Ignore if paid.", at(-2, 9, 20)),
            text("VM-CITYPW-S", "Your bill of Rs.1,940.00 is due on ${date(-28, "dd-MM-yyyy")}. Ignore if paid.", at(-35, 9, 20)),
            text("JM-RAILTK-S", "PNR 4125558890, Train 01234, ${date(2, "dd-MMM-yyyy")}, Pune to Mumbai, Dep 07:15, C2 41. Status: booked.", at(-22, 9, 20)),
            text("JM-SHOPIX-S", "Your order SX-20418 of Desk lamp is out for delivery today.", ago(300)),
            text("JX-FRESHO-P", "40% off vegetables this week. Use code GREEN40. Offer ends ${date(3, "d MMMM")}. Shop now.", ago(200)),
            text("JD-KITABO-P", "Buy two books, get one free. Use code THIRDFREE before ${date(6, "d MMMM")}. T&C apply.", at(-1, 11, 0)),
            text("AX-MOVIBO-P", "Weekday tickets at a lower price. Book now and save.", at(-2, 11, 0)),
            text("+915555010199", "Dear customer, your electricity will be cut tonight at 9:30 PM. Update your KYC now: http://power-kyc.example/pay", ago(75)),
        )

    internal fun List<Interaction>.sorted() = sortedByDescending { it.timestamp }

    private fun remind(id: String, text: String, time: Long, who: String = "", kind: ReminderKind = ReminderKind.Personal) =
        Reminder(id, text, time, personId = who, kind = kind)

    suspend fun state(prefs: Preferences = Preferences(onboarded = true, movedIn = true)): AppState {
        val starred = texts.filter { it.label.startsWith("PNR") || it.label == "Reached safely" }.map { app.chirl.chat.starKey(addressKey(it.number), it.timestamp) }
        return AppState(
                drafts = emptyList(),
                prefs = prefs.copy(stars = starred.toSet()),
                grants = Access.entries.associateWith { Grant.Ready },
                people = people.content(),
                calls = bindPeople(calls.sorted().content(), people),
                messages = bindPeople(texts.sorted().content(), people),
                notes = listOf(Note("n1", "priya", "Vegetarian. Loves filter coffee. Birthday 12 March.", at(-30, 9, 0))).content(),
                reminders =
                    listOf(
                            remind("r1", "Send Bela the address", ago(33), "bela"),
                            remind("r2", "Return the sketches", at(1, 9, 0), "priya"),
                            remind("r3", "Ask about the train", at(1, 18, 30), "kabir"),
                            remind("r4", "Pay card bill", at(4, 10, 0)),
                        )
                        .content(),
                planned = listOf(Planned("p1", "4155550177", "Happy new year, Mum", at(7, 0, 0), 1)).content(),
                recordings = Content.Empty,
                trash = Content.Empty,
                blocked = listOf("+915555010111", "+915555010112"),
            )
            .withActivity()
    }
}

/**
 * Saves a picture of every screen for comparing with the design boards. It needs the separate
 * gallery app, so a normal test run skips it. See tools/gallery.sh.
 */
class GalleryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val asked = InstrumentationRegistry.getArguments()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    @Suppress("UNCHECKED_CAST")
    private fun put(model: ConnectModel, state: AppState) {
        val field = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }
        (field.get(model) as MutableStateFlow<AppState>).value = state
    }

    private val screens =
        linkedMapOf(
            "Activity" to Screen(Page.Activity),
            "Calls" to Screen(Page.Calls),
            "KeypadEmpty" to Screen(Page.Dial),
            "Keypad" to Screen(Page.Dial, "4155"),
            "Messages" to Screen(Page.Messages),
            "MessagesMoney" to Screen(Page.Messages, item = "Money"),
            "MessagesUpdates" to Screen(Page.Messages, item = "Updates"),
            "MessagesOffers" to Screen(Page.Messages, item = "Offers"),
            "Contacts" to Screen(Page.Contacts),
            "Person" to Screen(Page.Timeline, "priya"),
            "Chat" to Screen(Page.Chat, "4155550145"),
            "Scam" to Screen(Page.Chat, "+915555010199"),
            "Starred" to Screen(Page.Starred),
            "Money" to Screen(Page.Finance),
            "Accounts" to Screen(Page.Accounts),
            "Bill" to Screen(Page.Transaction),
            "Trip" to Screen(Page.Trip, "4125558890"),
            "Rules" to Screen(Page.Rules),
            "SearchEmpty" to Screen(Page.Search, ""),
            "Privacy" to Screen(Page.Privacy),
            "Restore" to Screen(Page.Restore),
            "Setup" to Screen(Page.Setup),
            "Alerts" to Screen(Page.Alerts),
            "ContactTools" to Screen(Page.ContactTools),
            "Scheduled" to Screen(Page.Scheduled),
            "Upcoming" to Screen(Page.Upcoming),
            "Codes" to Screen(Page.Codes),
            "Reminders" to Screen(Page.Reminders),
            "Search" to Screen(Page.Search, "missed calls this week"),
            "Settings" to Screen(Page.Settings),
            "Appearance" to Screen(Page.Appearance),
            "Backup" to Screen(Page.Backup),
            "MoveIn" to Screen(Page.MoveIn),
            "Suggestions" to Screen(Page.Suggestions),
            "Widgets" to Screen(Page.Widgets),
            "Protection" to Screen(Page.Protection),
            "Calling" to Screen(Page.Calling),
            "Notifications" to Screen(Page.Notifications),
            "NewMessage" to Screen(Page.NewMessage),
            "Details" to Screen(Page.Details, "priya"),
            "AddContact" to Screen(Page.AddContact),
            "Reminder" to Screen(Page.Reminder, "priya"),
            "Schedule" to Screen(Page.Schedule, "4155550177"),
        )

    private fun save(name: String) {
        ui.waitForIdle()
        Thread.sleep(450)
        val shot = tools.uiAutomation.takeScreenshot()
        val folder = File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun everyScreen() {
        // Chirl is the phone app when it is really used. The gallery only borrows what that allows.
        tools.uiAutomation.adoptShellPermissionIdentity()
        val only = asked.getString("only")?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        var prefs =
            Preferences(
                onboarded = true,
                movedIn = true,
                theme = if ("dark" in look || "black" in look) "Dark" else "Light",
                black = "black" in look,
                wallpaper = "wallpaper" in look,
            )
        val state = runBlocking { Sample.state(prefs) }
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        // The model reads its own empty storage first. The made-up state then replaces it.
        Thread.sleep(1200)
        put(model, state)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        for ((name, screen) in screens) {
            if (only != null && name !in only) continue
            put(model, state)
            val target =
                when (name) {
                    "Bill" -> state.payments.first { it.money.due != null && it.message.number.startsWith("VM") }.let { Screen(Page.Transaction, it.message.id) }
                    else -> screen
                }
            ui.runOnUiThread {
                target.item?.takeIf { screen.page == Page.Messages }?.let(model.places::lane)
                    ?: if (screen.page == Page.Messages) model.places.lane("Personal") else Unit
                model.places.open(target)
            }
            save(name + look)
        }
        if (only == null || "Welcome" in only) {
            put(model, state.copy(prefs = prefs.copy(onboarded = false), grants = state.grants + (Access.Sms to Grant.Ask) + (Access.Contacts to Grant.Ask)))
            save("Welcome$look")
        }
    }

    private fun set(target: Any, name: String, value: Any?) =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)

    private fun <T> blank(type: Class<T>): T {
        val unsafe = Class.forName("sun.misc.Unsafe")
        val it = unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        @Suppress("UNCHECKED_CAST")
        return unsafe.getMethod("allocateInstance", Class::class.java).invoke(it, type) as T
    }

    /** A call that never was. Android gives apps no way to make one, so its fields are filled by hand. */
    private fun call(number: String, state: Int, seconds: Long = 0, out: Boolean = false, faked: Boolean = false): Call {
        val details = blank(Call.Details::class.java)
        set(details, "mState", state)
        set(details, "mHandle", Uri.fromParts("tel", number, null))
        set(details, "mHandlePresentation", android.telecom.TelecomManager.PRESENTATION_ALLOWED)
        set(details, "mConnectTimeMillis", if (seconds > 0) System.currentTimeMillis() - seconds * 1000 else 0L)
        set(details, "mCallCapabilities", Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_RESPOND_VIA_TEXT)
        set(details, "mCallDirection", if (out) Call.Details.DIRECTION_OUTGOING else Call.Details.DIRECTION_INCOMING)
        if (faked) set(details, "mCallerNumberVerificationStatus", android.telecom.Connection.VERIFICATION_STATUS_FAILED)
        return blank(Call::class.java).also {
            set(it, "mDetails", details)
            set(it, "mState", state)
            set(it, "mConferenceableCalls", ArrayList<Call>())
            set(it, "mUnmodifiableConferenceableCalls", emptyList<Call>())
        }
    }

    /** Run with CLASS=app.chirl.GalleryTest#calls. */
    @Test
    fun calls() {
        val look = asked.getString("look").orEmpty()
        val akash = Sample.people.first { it.id == "akash" }
        val priya = Sample.people.first { it.id == "priya" }
        val mum = Sample.people.first { it.id == "mum" }
        val now = System.currentTimeMillis()
        val missed = Moment.Talk("Missed call", End.Missed, now - 50 * 60_000)
        val later = Moment.Text("Call me later", false, now - 5 * 3_600_000)
        fun talked(minutes: Int, days: Int) = Moment.Talk("You talked for $minutes minutes", End.Other, now - days * 86_400_000L)
        val venkat = Person("venkat", "Venkatanarasimha Subramaniam", "4155550111", hue = 4)
        val longName = call(venkat.phone, Call.STATE_RINGING)
        val ringing = call(akash.phone, Call.STATE_RINGING)
        val unknown = call("+915555010142", Call.STATE_RINGING, faked = true)
        val begun = now - 204_000
        val stranger = call("+915555010142", Call.STATE_ACTIVE, 65)
        val talking = call(akash.phone, Call.STATE_ACTIVE, 204)
        val dialing = call(priya.phone, Call.STATE_DIALING, out = true)
        val connecting = call(priya.phone, Call.STATE_CONNECTING, out = true)
        val second = call(mum.phone, Call.STATE_RINGING)
        // A number from India, so that the card can say where it is from. Nobody has it.
        fun new(faked: Boolean = false) = call("+919800000142", Call.STATE_RINGING, faked = faked)
        val fresh = new()
        val asking = new()
        val answered = new()
        val found = new()
        val faked = new(true)
        val history = Story(known = true)
        val today = java.time.LocalDate.now().atTime(9, 12).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val lamp = "Ravi will bring your desk lamp"
        val written = app.chirl.smart.Written(app.chirl.smart.Arrived("JM-SHOPIX-S", null, lamp, today), true, lamp)
        val film = VideoLink(call(priya.phone, Call.STATE_ACTIVE, 72).also { set(it.details, "mVideoState", VideoProfile.STATE_BIDIRECTIONAL) }, NoVideo)
        val shows =
            linkedMapOf<String, @Composable () -> Unit>(
                "Parts" to { app.chirl.look.LookSamples() },
                "Incoming" to { VoiceScreen(ringing, 0, true, { _, _, _ -> story(listOf(missed, later), null) }) {} },
                "LongName" to { VoiceScreen(longName, 0, true, { _, _, _ -> story(listOf(missed, later), null) }) {} },
                "RingUnknown" to { VoiceScreen(unknown, 0, true, { _, _, _ -> Story(known = true) }) {} },
                "Unknown" to { VoiceScreen(fresh, 0, true, { _, _, _ -> history }) {} },
                "Asking" to { VoiceScreen(asking, 0, true, { _, _, _ -> history }) {} },
                "Asked" to { VoiceScreen(answered, 0, true, { _, _, _ -> history }) {} },
                "AskedLocked" to { VoiceScreen(answered, 0, false, { _, _, _ -> history }) {} },
                "Found" to { VoiceScreen(found, 0, true, { _, _, _ -> history.copy(found = written) }) {} },
                "Faked" to { VoiceScreen(faked, 0, true, { _, _, _ -> history.copy(scam = now) }) {} },
                "CallPill" to {
                    Column(Modifier.statusBarsPadding().padding(8.dp), Arrangement.spacedBy(8.dp)) {
                        CallBar(Away(akash, akash.name, akash.phone, "03:24", false, false), {}, {}, {})
                        CallBar(Away(akash, akash.name, akash.phone, "1:03:24", false, true), {}, {}, {})
                        CallBar(Away(null, "+91 98000 00142", "", "Ringing", true, false), {}, {}, {})
                    }
                },
                "VideoAsk" to { VideoChoice("Priya", listOf("Personal", "Work"), true, 0, {}) {} },
                "VideoLive" to { VideoScreen(film.call, film, Call.STATE_ACTIVE, "01:12", "Personal, HD") {} },
                "RingLocked" to { VoiceScreen(ringing, 0, false, { _, _, _ -> Story() }) {} },
                "CallingNew" to { VoiceScreen(connecting, 0, true, { _, _, _ -> Story() }) {} },
                "CallingOut" to { VoiceScreen(dialing, 0, true, { _, _, _ -> story(listOf(talked(28, 4)), null) }) {} },
                "InCall" to { VoiceScreen(talking, 0, true, { _, _, _ -> Story() }) {} },
                "InCallKeys" to { VoiceScreen(talking, 0, true, { _, _, _ -> Story() }) {} },
                "InCallNote" to { VoiceScreen(talking, 0, true, { _, _, _ -> Story() }) {} },
                "InCallMore" to { VoiceScreen(talking, 0, true, { _, _, _ -> Story() }) {} },
                "Sim" to { SimSheet("Kabir Shah, 415 555 7740", "Kabir", listOf("Personal", "Work"), true, {}) { _, _ -> } },
                "InCallUnknown" to { VoiceScreen(stranger, 0, true, { _, _, _ -> Story() }) {} },
                "SecondCall" to { VoiceScreen(second, 0, true, { _, _, _ -> story(listOf(talked(24, 0)), null) }) {} },
                "CallEnded" to { CallEnded(Ended(akash.name, akash, akash.phone, "Personal", 204, started = begun), true) {} },
                "SetCalls" to {
                    val state = AppState(
                        prefs = Preferences(callLine = ASK, speedDial = mapOf("2" to mum.phone, "3" to priya.phone, "4" to "4155557740")),
                        blocked = listOf("+915555010199", "+915555010104"),
                        recordings = listOf(300L, 200L, 100L, 50L).map { app.chirl.recording.Recording("r$it", mum.phone, it, 1000, "") }.content(),
                    )
                    Column(Modifier.statusBarsPadding().padding(top = 56.dp)) {
                        CallSettingsScreen(state, {}, {}, listOf("a" to "Personal", "b" to "Work"), listOf("Personal"))
                    }
                },
                "MoveSender" to { app.chirl.chat.MoveSheet("Movibo", app.chirl.smart.Lane.Offers, {}, {}) {} },
                "StateCrash" to { CrashPage {} },
                "DeclineSend" to { ReplySheet(akash, akash.name, akash.phone, {}) {} },
            )
        @Suppress("UNCHECKED_CAST")
        val attached = CallRegistry::class.java.getDeclaredField("attached").apply { isAccessible = true }.get(CallRegistry) as MutableMap<Call, Call.Callback>
        val notes = deviceRepositories(tools.targetContext).notes
        runBlocking {
            notes.put(Note("c1", akash.id, "Meet near Indiranagar Metro at 6", begun + 72_000))
            notes.put(Note("c2", akash.id, "Pick up filter coffee on the way", begun + 165_000))
        }
        /** What to tap before the picture. */
        val taps = mapOf("InCallKeys" to listOf("Keypad", "4", "0", "2", "1"), "InCallMore" to listOf("More"), "InCallNote" to listOf("Add to the note"))
        var name by mutableStateOf("")
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent {
            ConnectTheme(if ("dark" in look) "Dark" else "Light", false, false, "wallpaper" in look, false) {
                CallFit {
                    // The emulator does not fold. "-fold" opens it like a book, "-table" stands it half folded.
                    val screen = androidx.compose.ui.platform.LocalConfiguration.current
                    val fold =
                        when {
                            "fold" in look -> Fold(true, screen.screenWidthDp / 2f, screen.screenWidthDp / 2f, false)
                            "table" in look -> Fold(false, screen.screenHeightDp / 2f, screen.screenHeightDp / 2f, true)
                            else -> null
                        }
                    androidx.compose.runtime.CompositionLocalProvider(LocalFold provides fold) {
                        key(name) {
                            val shown = shows[name]
                            if (shown != null) shown()
                        }
                    }
                }
            }
        }
        val only = asked.getString("only")?.split(',')?.toSet()
        for (each in shows.keys) {
            if (only != null && each !in only) continue
            ui.runOnUiThread {
                attached.clear()
                if (each == "SecondCall") listOf(talking, second).forEach { attached[it] = object : Call.Callback() {} }
                CallRegistry.people += mapOf(talking to akash, ringing to akash, dialing to priya, connecting to priya, second to mum, longName to venkat, film.call to priya)
                listOf(unknown, fresh, asking, answered, found, faked).forEach { CallRegistry.strangers[it] = Unit }
                Asks.of[asking] = Ask(Sent.Yes, now)
                Asks.of[answered] = Ask(Sent.Yes, now, "Ravi from Shopix, I have your desk lamp")
                CallRegistry.revision++
                name = each
            }
            Thread.sleep(900)
            for (tap in taps[each].orEmpty()) {
                val found = hasContentDescription(tap) or hasText(tap)
                // Large text leaves no room for the call note.
                if (ui.onAllNodes(found and hasClickAction()).fetchSemanticsNodes().isEmpty()) continue
                val node = ui.onNode(found and hasClickAction())
                // Only large text needs it, and then the node is in something that scrolls.
                runCatching { node.performScrollTo() }
                node.performClick()
                Thread.sleep(300)
            }
            save(each + look)
        }
        runBlocking { listOf("c1", "c2").forEach { notes.delete(it) } }
    }

    /** Money, trips and codes as on their boards. Run with CLASS=app.chirl.GalleryTest#money. */
    @Test
    fun money() {
        tools.uiAutomation.adoptShellPermissionIdentity()
        val only = asked.getString("only")?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = if ("dark" in look || "black" in look) "Dark" else "Light", black = "black" in look)
        val at = Sample::at
        fun ago(minutes: Int) = System.currentTimeMillis() - minutes * 60_000L
        val base = runBlocking { Sample.state(prefs) }
        fun AppState.with(texts: List<Interaction>) =
            copy(messages = bindPeople(texts.sortedByDescending { it.timestamp }.content(), Sample.people)).withActivity()
        val old = (base.messages as Content.Ready).value.filterNot { it.number.startsWith("JM-RAILTK") }
        val journey = Sample.text("JM-RAILTK-S", "PNR 4125558890, Train 01234, ${Sample.date(2, "dd-MMM-yyyy")}, PUNE-MUMBAI, Dep 07:15, C2 41. Status: booked.", at(-22, 9, 20))
        val power = Sample.text("VM-CITYPW-S", "City Power: your bill of Rs.2,310.00 is due on ${Sample.date(-58, "dd-MM-yyyy")}. Ignore if paid.", at(-65, 9, 20))
        val more =
            listOf(
                Sample.text("AD-NOVABK-T", "Rs.980.00 spent on Novabank Card XX4021 at Green Leaf Grocers. Ref 4125580001.", at(-8, 12, 0)),
                Sample.text("AD-NOVABK-T", "Rs.1,115.00 spent on Novabank Card XX4021 at Green Leaf Grocers. Ref 4125580002.", at(-16, 12, 0)),
                Sample.text("AD-NOVABK-T", "Rs.4,200.00 spent on Novabank Card XX4021 at Hill Road Clinic. Ref 4125580003.", at(-22, 12, 0)),
                Sample.text("AD-NOVABK-T", "Rs.9,640.00 debited from A/c XX2231 to Lake View Rent via UPI. Ref 512233440002.", at(-40, 10, 0)),
                Sample.text("AX-CITYPW-T", "905118 is your City Power login OTP. Valid for 10 minutes.", at(-1, 18, 0)),
                power,
                journey,
            )
        val full = base.with(old + more)
        val spent = full.payments.first { it.money.party == "Green Leaf Grocers" }
        val came = full.payments.first { it.money.kind == app.chirl.smart.MoneyKind.Received }
        val city = full.payments.first { it.money.due != null && it.message.number.startsWith("VM") }
        val card = full.payments.first { it.money.due != null && it.money.channel == app.chirl.smart.Channel.Card }
        val bank = full.codes.first { it.number.startsWith("AD-NOVABK") }
        val used = full.copy(copied = mapOf(app.chirl.chat.starKey(bank.address, bank.timestamp) to bank.timestamp + 60_000))
        val far = Sample.text("AX-SKYLNE-S", "Flight SK 417 cancelled. PNR X7YZ9Q, Thiruvananthapuram to Visakhapatnam, ${Sample.date(3, "dd MMM")}, 21:40, seat 14C.", ago(90))
        val flight = base.with(old + far)
        val late = Sample.text("VM-CITYPW-S", "Your bill of Rs.2,05,430.50 is due on ${Sample.date(-3, "dd-MM-yyyy")}. Ignore if paid.", at(-9, 9, 0))
        val paid = full.copy(prefs = full.prefs!!.copy(dismissed = setOf(city.id) + full.payments.filter { it.message.number == city.message.number }.map { it.id }))
        val bare = base.with(old.filter { it.personId.isNotEmpty() })
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        Thread.sleep(1200)
        put(model, full)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        class Board(val name: String, val screen: Screen, val state: AppState = full, val tap: String? = null)
        fun bill(id: String) = Screen(Page.Transaction, id)
        val boards =
            listOf(
                Board("MoneyMonth", Screen(Page.Finance)),
                Board("MoneyMonthPick", Screen(Page.Finance), full, "Pick a month"),
                Board("MoneyDue", Screen(Page.Finance), full, "₹8,490 due"),
                Board("MoneyAccounts", Screen(Page.Accounts)),
                Board("MoneyBill", bill(city.id)),
                Board("MoneyBillCard", bill(card.id)),
                Board("MoneyBillLate", bill(late.id), base.with(old + late)),
                Board("MoneyBillPaid", bill(city.id), paid),
                Board("MoneyPayment", bill(spent.id)),
                Board("MoneyCame", bill(came.id)),
                Board("MoneyFix", bill(spent.id), full, "Not right? Correct it"),
                Board("MoneyNone", bill(spent.id), full.copy(prefs = full.prefs.copy(money = mapOf(spent.id to "None")))),
                Board("MoneyEmpty", Screen(Page.Finance), bare),
                Board("PlansAhead", Screen(Page.Upcoming)),
                Board("PlansEmpty", Screen(Page.Upcoming), bare.copy(reminders = Content.Empty)),
                Board("PlansTrip", Screen(Page.Trip, "4125558890")),
                Board("PlansTripText", Screen(Page.Trip, "4125558890"), full, "Show the original text"),
                Board("PlansTripFar", Screen(Page.Trip, "X7YZ9Q"), flight),
                Board("PlansCodes", Screen(Page.Codes), used),
                Board("PlansCodesEmpty", Screen(Page.Codes), bare),
            )
        for (board in boards) {
            if (only != null && board.name !in only) continue
            put(model, board.state)
            ui.runOnUiThread { model.places.open(board.screen) }
            Thread.sleep(400)
            ui.waitForIdle()
            board.tap?.let { label ->
                val found = (hasContentDescription(label, substring = true) or hasText(label)) and hasClickAction()
                runCatching { ui.onAllNodes(found)[0].performScrollTo() }
                ui.onAllNodes(found)[0].performClick()
                Thread.sleep(600)
            }
            save(board.name + look)
            if (board.tap != null && !board.tap.startsWith("Show")) tools.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.runOnUiThread { model.places.open(Screen(Page.Activity)) }
            Thread.sleep(400)
        }
    }

    /** Reminders and notes as on their boards. Run with CLASS=app.chirl.GalleryTest#plans. */
    @Test
    fun plans() {
        tools.uiAutomation.adoptShellPermissionIdentity()
        val only = asked.getString("only")?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = if ("dark" in look || "black" in look) "Dark" else "Light", black = "black" in look)
        val base = runBlocking { Sample.state(prefs) }
        val at = Sample::at
        val friday = Sample.date(3, "EEEE")
        fun remind(id: String, text: String, time: Long, who: String = "") = Reminder(id, text, time, personId = who)
        val call = (base.calls as Content.Ready).value.first { it.personId == "bela" }
        val notes =
            listOf(
                Note("n1", "bela", "Meet near Indiranagar Metro at 6. Pick up filter coffee on the way.", call.timestamp + 90_000),
                Note("n2", "priya", "Vegetarian. Loves filter coffee.\nHer sister Anu moves in on $friday. Offer to help.", at(-12, 9, 0), said = at(0, 0, 5)),
                Note("n3", "mum", "Locker number is 218. The key is with Sunita aunty.", at(-21, 9, 0)),
                Note("n4", "", "Buy stamps and two large envelopes", at(-33, 9, 0)),
                Note("n5", "kabir", "New job starts in January. Ask how it went.", at(-35, 9, 0)),
            )
        val full =
            base.copy(
                notes = notes.content(),
                reminders =
                    listOf(
                            remind("r1", "Call Akash back", System.currentTimeMillis() - 47 * 60_000, "akash"),
                            remind("r2", "Return the sketches", at(1, 9, 0), "priya"),
                            remind("r3", "Ask Mum about the locker", at(1, 18, 30), "mum"),
                            remind("r5", "Pay the plumber", at(5, 18, 30)),
                            remind("r4", "Wish Kabir a happy birthday", at(11, 9, 0), "kabir").copy(yearly = app.chirl.reminders.YearlyRule(1, 4, 540)),
                        )
                        .content(),
            )
        val many = (0..4).map { remind("m$it", "Something for person $it", at(2, 9 + it, 0), Sample.people[it].id) } + remind("due2", "Send the papers that were asked for last week, all of them, signed", at(-1, 9, 0))
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        Thread.sleep(1200)
        put(model, full)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        fun tap(label: String) {
            val found = (hasContentDescription(label, substring = true) or hasText(label)) and hasClickAction()
            if (ui.onAllNodes(found).fetchSemanticsNodes().isEmpty()) return
            runCatching { ui.onAllNodes(found)[0].performScrollTo() }
            ui.onAllNodes(found)[0].performClick()
            Thread.sleep(500)
        }
        class Board(val name: String, val screen: Screen, val state: AppState = full, vararg val taps: String)
        val list = Screen(Page.Reminders)
        val boards =
            listOf(
                Board("PlansReminders", list),
                Board("RemindMany", list, full.copy(reminders = ((full.reminders as Content.Ready).value + many).content())),
                Board("RemindDay", list, full, Sample.date(4, "d MMMM")),
                Board("RemindEmpty", list, base.copy(reminders = Content.Empty, notes = Content.Empty, planned = Content.Empty)),
                Board("RemindNew", Screen(Page.Reminder, "mum")),
                Board("RemindNobody", Screen(Page.Reminder)),
                Board("RemindNumber", Screen(Page.Reminder, "+915555010142", "call:1")),
                Board("RemindEdit", Screen(Page.Reminder, "mum", "edit:r3")),
                Board("RemindNote", Screen(Page.Reminder, "priya", "note:n2")),
                Board("RemindWhen", Screen(Page.Reminder, "mum", "edit:r3"), full, "Tomorrow"),
                Board("NotesAll", Screen(Page.Notes)),
                Board("NotesEmpty", Screen(Page.Notes), base.copy(notes = Content.Empty)),
                Board("NoteWho", Screen(Page.Notes), full, "New note"),
                Board("NoteWrite", Screen(Page.Note, "priya", "n2")),
                Board("NoteNew", Screen(Page.Note)),
                Board("NotesSearch", Screen(Page.Notes), full, "Search notes"),
            )
        for (board in boards) {
            if (only != null && board.name !in only) continue
            put(model, board.state)
            ui.runOnUiThread { model.places.open(board.screen) }
            Thread.sleep(400)
            ui.waitForIdle()
            board.taps.forEach(::tap)
            save(board.name + look)
            // A sheet is over the page, so the next board starts from the first tab.
            if (board.taps.isNotEmpty()) tools.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.runOnUiThread { model.places.open(Screen(Page.Activity)) }
            Thread.sleep(400)
        }
        if (only != null && "RemindDue" !in only) return
        val context = tools.targetContext.applicationContext
        val mum = Sample.people.first { it.id == "mum" }
        val repos = deviceRepositories(context)
        val reminders = app.chirl.reminders.LocalReminders(context)
        runBlocking {
            repos.contacts.add(mum)
            reminders.put(remind("due", "Ask Mum about the locker", System.currentTimeMillis() - 1000, "mum"))
        }
        Thread.sleep(800)
        tools.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close()
        Thread.sleep(1500)
        save("RemindDue$look")
        tools.uiAutomation.executeShellCommand("cmd statusbar collapse").close()
        runBlocking {
            reminders.delete("due")
            repos.contacts.delete(mum)
        }
    }

    /** Settings, the first run and recordings as on their boards. Run with CLASS=app.chirl.GalleryTest#settings. */
    @Test
    fun settings() {
        tools.uiAutomation.adoptShellPermissionIdentity()
        val only = asked.getString("only")?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val context = tools.targetContext.applicationContext as android.app.Application
        val at = Sample::at
        val prefs =
            Preferences(
                onboarded = true, movedIn = true, theme = if ("dark" in look || "black" in look) "Dark" else "Light", black = "black" in look,
                codesFor = 1, offersFor = 7, blockedFor = 30, filterSpam = true, silencePrivate = true, summaries = true,
                speedDial = mapOf("2" to "4155550177", "3" to "4155550123", "4" to "4155557740"),
            )
        val base = runBlocking { Sample.state(prefs) }
        // Twelve minutes of a made-up sound, so that there is something to play.
        val recordings = app.chirl.model.AppGraph.of(context).recordings
        val sound = File(context.cacheDir, "sound.wav")
        val seconds = 724
        java.io.DataOutputStream(sound.outputStream().buffered()).use { out ->
            fun little(value: Int, bytes: Int) = repeat(bytes) { out.write(value shr (8 * it)) }
            val size = seconds * 8000
            out.writeBytes("RIFF"); little(36 + size, 4); out.writeBytes("WAVEfmt "); little(16, 4); little(1, 2); little(1, 2)
            little(8000, 4); little(8000, 4); little(1, 2); little(8, 2); out.writeBytes("data"); little(size, 4)
            repeat(size) { out.write(128 + (40 * kotlin.math.sin(it / 6.0)).toInt()) }
        }
        val real = runBlocking { recordings.add(Uri.fromFile(sound), "4155550166") }
        val loud = listOf(8, 90, 34, 96, 44, 40, 10, 40, 76, 48, 100, 22, 60, 10, 42, 32, 90, 66, 70, 52, 20, 26, 24, 90, 26, 98, 22, 42, 12, 48, 62, 70, 84, 40, 54, 24, 10, 28, 10, 100, 34, 86, 38, 22, 24, 40, 84, 38, 94)
        fun heard(id: String, number: String, time: Long, length: Int) = app.chirl.recording.Recording(id, number, time, length * 1000L, "")
        val began = at(0, 0, 10)
        val akash = real.copy(at = began, added = false, peaks = loud, text = listOf("Meet at 6 tomorrow near the Metro.", "Pick up the filter coffee on your way.", "The new flat is ready and the keys are with the agent."))
        val list = listOf(akash, heard("a", "4155550177", at(-4, 18, 32), 1690), heard("b", "4155557740", at(-8, 9, 15), 222), heard("c", "4155550145", at(-34, 20, 4), 391))
        val spam = (0..5).map { Interaction("call-spam$it", "", "Missed call", "", "+915555010164", at(-it - 1L, 11, 0), incoming = true, missed = true, address = addressKey("+915555010164")) }
        val full =
            base.copy(
                recordings = list.content(),
                notes = listOf(Note("s1", "akash", "Meet near Indiranagar Metro at 6", began + 72_000), Note("s2", "akash", "Pick up filter coffee on the way", began + 165_000)).content(),
                trash = listOf(app.chirl.sms.TrashEntry("t", "VM-SHOP", count = 14, preview = "Sale", deletedAt = at(-1, 9, 0))).content(),
                blocked = listOf("+915555010199", "+915555010104"),
                calls = ((base.calls as Content.Ready).value + spam).content(),
            )
        val plans = app.chirl.data.BackupPlans(context)
        val safe = app.chirl.data.BackupPlan(app.chirl.data.Every.Weekly, "content://nobody/chirl", "Drive, chirl-backup", key = "x", salt = "x", last = at(-4, 9, 0), count = 4812)
        runBlocking { plans.save(safe) }
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(context, SavedStateHandle()) }
        Thread.sleep(1200)
        put(model, full)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        fun tap(label: String) {
            val found = (hasContentDescription(label) or hasText(label)) and hasClickAction()
            if (ui.onAllNodes(found).fetchSemanticsNodes().isEmpty()) return
            runCatching { ui.onAllNodes(found)[0].performScrollTo() }
            ui.onAllNodes(found)[0].performClick()
            Thread.sleep(500)
        }
        fun write(label: String, words: String) = ui.onNode(androidx.compose.ui.test.hasSetTextAction().let { if (label.isEmpty()) it else it and hasContentDescription(label) }).performTextReplacement(words)
        class Board(val name: String, val page: Screen, val state: AppState = full, val sheet: Boolean = false, val before: () -> Unit = {})
        val change = app.chirl.data.Change(3, 5, 2, 1, listOf("Priya Nair: kept the contact on this device"), 212, 0)
        val empty = app.chirl.data.Backup(made = 0, people = emptyList(), photos = emptyMap(), notes = emptyList(), reminders = emptyList(), preferences = prefs, links = emptyMap(), scheduled = emptyList())
        val some = full.grants + (Access.Sms to Grant.Ask) + (Access.Alarms to Grant.Settings)
        val talk =
            listOf("The landlord agreed to the new rent from next month.", "Can Anya come too?", "Bring the sketches tomorrow at 5 pm.", "The flat has two rooms and a very small kitchen.").mapIndexed { i, words -> Sample.text("kabir", words, at(-1, 10 + i, 0)) }
        val chatty = full.copy(messages = bindPeople(((base.messages as Content.Ready).value + talk).sortedByDescending { it.timestamp }.content(), Sample.people)).withActivity()
        fun turned(change: (Preferences) -> Preferences) = full.copy(prefs = change(full.prefs!!))
        val boards =
            listOf(
                Board("SetWelcome", Screen(Page.Activity), full.copy(prefs = prefs.copy(onboarded = false), grants = some + (Access.Contacts to Grant.Ask))),
                Board("SetMoveIn", Screen(Page.MoveIn)),
                Board("SetHome", Screen(Page.Settings)),
                Board("SetHomeEnd", Screen(Page.Settings)) { runCatching { ui.onNode(hasText("Privacy")).performScrollTo() } },
                Board("SetFind", Screen(Page.Settings), sheet = true) { tap("Search settings"); write("", "dark") },
                Board("SetLook", Screen(Page.Appearance)),
                Board("SetInbox", Screen(Page.Rules)),
                Board("SetInboxEnd", Screen(Page.Rules)) { runCatching { ui.onNode(hasText("Language")).performScrollTo() } },
                Board("SetSign", Screen(Page.Rules), sheet = true) { tap("Signature") },
                Board("SetBackup", Screen(Page.Backup)),
                Board("SetPass", Screen(Page.Backup), sheet = true) { tap("Passphrase"); write("Passphrase", "mango train blue lamp"); write("Once more", "mango train blue lamp"); tap("Show passphrase"); tap("Show once more") },
                Board("SetRestoreFile", Screen(Page.Restore)),
                Board("SetRestore", Screen(Page.Restore)) {
                    val field = ConnectModel::class.java.getDeclaredField("restoreNow").apply { isAccessible = true }
                    @Suppress("UNCHECKED_CAST")
                    (field.get(model) as MutableStateFlow<ConnectModel.Restoring>).value = ConnectModel.Restoring(found = app.chirl.data.Merged(empty, change))
                },
                Board("SetCallsOne", Screen(Page.Calling)),
                Board("SetSpeed", Screen(Page.SpeedDial)),
                Board("SetSpeedKey", Screen(Page.SpeedDial), sheet = true) { tap("Key 3, Priya Nair") },
                Board("SetSpam", Screen(Page.Protection)),
                Board("SetAlerts", Screen(Page.Alerts)),
                Board("SetAccess", Screen(Page.Setup), full.copy(grants = some)),
                Board("SetWidgets", Screen(Page.Widgets)),
                Board("SetReach", Screen(Page.Channels)),
                Board("SetPrivacy", Screen(Page.Privacy)),
                Board("AskChirl", Screen(Page.Suggestions)),
                Board("RecList", Screen(Page.Recordings)),
                Board("RecEmpty", Screen(Page.Recordings), full.copy(recordings = Content.Empty)),
                Board("RecPlay", Screen(Page.Recording, real.id)) {
                    Thread.sleep(1500)
                    ui.onNode(hasContentDescription("Position")).performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .348f, height / 2f)) }
                },
                Board("RecDelete", Screen(Page.Recording, real.id), sheet = true) { Thread.sleep(800); tap("Delete recording") },
                Board("RecSummary", Screen(Page.Summary, "rec:" + real.id)) { Thread.sleep(500) },
                Board("RecSumChat", Screen(Page.Summary, "chat:4155557740"), chatty) { Thread.sleep(500) },
                Board("RecSumOff", Screen(Page.Summary, "chat:4155550123"), turned { it.copy(summaries = false) }),
            )
        for (board in boards) {
            if (only != null && board.name !in only) continue
            put(model, board.state)
            ui.runOnUiThread { model.places.open(board.page) }
            Thread.sleep(600)
            ui.waitForIdle()
            board.before()
            save(board.name + look)
            if (board.sheet) tools.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.runOnUiThread { model.places.open(Screen(Page.Activity)) }
            Thread.sleep(400)
        }
        runBlocking {
            recordings.delete(real.id)
            plans.save(app.chirl.data.BackupPlan())
        }
        sound.delete()
    }

    /** The widgets, then real alerts in the shade. Run with CLASS=app.chirl.GalleryTest#outside. */
    @Test
    fun outside() {
        val look = asked.getString("look").orEmpty()
        val context = tools.targetContext.applicationContext
        val prefs = Preferences(onboarded = true, favourites = mapOf("priya" to true, "mum" to true, "kabir" to true))
        val dial = runBlocking { app.chirl.widget.quickDial(context, Sample.people to prefs) }
        val reminders = app.chirl.reminders.LocalReminders(context)
        val priya = Sample.people.first { it.id == "priya" }
        val soon = app.chirl.reminders.Reminder("later", "Return the sketches", LocalDate.now().plusDays(1).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), personId = "priya")
        runBlocking {
            deviceRepositories(context).contacts.add(priya)
            reminders.put(soon)
        }
        val next = runBlocking { app.chirl.widget.reminder(context) }
        ui.runOnUiThread {
            val box = android.widget.LinearLayout(ui.activity).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(48, 300, 48, 0)
                setBackgroundColor(0xFF7F92D3.toInt())
            }
            val dp = context.resources.displayMetrics.density
            listOf(dial to 112, next to 88).forEach { (views, height) ->
                box.addView(
                    views.apply(context, box),
                    android.widget.LinearLayout.LayoutParams(-1, (height * dp).toInt()).apply { bottomMargin = (10 * dp).toInt() },
                )
            }
            ui.activity.setContentView(box)
        }
        save("HomeWidgets$look")
        val body = "482913 is your Quikpy login OTP. Valid for 10 minutes. Never share this code."
        app.chirl.sms.showCode(
            context,
            app.chirl.sms.SmsGateway.Received(7, "QP-QUIKPY-T", body, 1, true, 1),
            app.chirl.smart.findCode(body)!!,
            "QP-QUIKPY-T",
        )
        runBlocking { reminders.put(soon.copy(id = "due", text = "Call Akash back", personId = "", dueAt = System.currentTimeMillis() - 1000, number = "4155550166")) }
        Thread.sleep(800)
        tools.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close()
        Thread.sleep(1500)
        save("Alerts2$look")
        tools.uiAutomation.executeShellCommand("cmd statusbar collapse").close()
        app.chirl.sms.hideCode(context, 7)
        runBlocking { reminders.delete("due") }
        context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        // Missed calls: with their words, with the SIM, and the ones that did not ring.
        val people = Sample.people.associateBy { it.id }
        val missed = MissedCalls(context)
        fun gone(from: String, times: Int) = List(times) { MissedCall(it.toLong(), from, System.currentTimeMillis() - 60_000L * it) }
        missed.channels()
        missed.hush(gone("+919800000142", 1) + gone("+919800000143", 1))
        missed.alert(gone(people.getValue("mum").phone, 1), people["mum"], "On Work")
        missed.alert(gone(people.getValue("akash").phone, 2), people["akash"], "Texted “Call me later” at 07:46")
        tools.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close()
        Thread.sleep(1500)
        save("Missed$look")
        tools.uiAutomation.executeShellCommand("cmd statusbar collapse").close()
        context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        runBlocking {
            listOf("due", "later").forEach { reminders.delete(it) }
            deviceRepositories(context).contacts.delete(priya)
        }
        app.chirl.sms.hideCode(context, 7)
    }
}

/** The video part of a call that never was. */
private object NoVideo : InCallService.VideoCall() {
    override fun registerCallback(callback: Callback) = Unit
    override fun registerCallback(callback: Callback, handler: android.os.Handler?) = Unit
    override fun unregisterCallback(callback: Callback) = Unit
    override fun setCamera(cameraId: String?) = Unit
    override fun setPreviewSurface(surface: Surface?) = Unit
    override fun setDisplaySurface(surface: Surface?) = Unit
    override fun setDeviceOrientation(rotation: Int) = Unit
    override fun setZoom(value: Float) = Unit
    override fun sendSessionModifyRequest(requestProfile: VideoProfile) = Unit
    override fun sendSessionModifyResponse(responseProfile: VideoProfile) = Unit
    override fun requestCameraCapabilities() = Unit
    override fun requestCallDataUsage() = Unit
    override fun setPauseImage(uri: Uri?) = Unit
}
