package app.chirl

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.Sample.ago
import app.chirl.Sample.at
import app.chirl.Sample.call
import app.chirl.Sample.sorted
import app.chirl.Sample.text
import app.chirl.phone.Silenced
import app.chirl.phone.SilencedCall
import app.chirl.phone.SilencedCalls
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.sms.Hold
import app.chirl.sms.Planned
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Pictures of the main tabs in the states of their design boards. Run with
 * CLASS=app.chirl.TabsGalleryTest#boards. All people, calls and texts are made up.
 */
class TabsGalleryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val asked = InstrumentationRegistry.getArguments()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    private class Shot(val name: String, val screen: Screen, val change: (AppState) -> AppState = { it }, val act: (() -> Unit)? = null)

    private val stranger = "+915555010186"

    private fun strange(time: Long) =
        Interaction("call-s$time", "", "Missed call", localTime(time), stranger, time, incoming = true, missed = true, unread = true)

    private fun with(state: AppState, calls: List<Interaction> = Sample.calls, texts: List<Interaction> = Sample.texts, people: List<Person> = Sample.people) =
        runBlocking {
            state.copy(people = people.content(), calls = bindPeople(calls.sorted().content(), people), messages = bindPeople(texts.sorted().content(), people)).withActivity()
        }

    /** Akash tried twice, as on the boards. */
    private val twice = Sample.calls + call("akash", "Missed call", ago(44), missed = true, new = true)

    private fun remind(id: String, text: String, time: Long, who: String = "") = Reminder(id, text, time, personId = who, kind = ReminderKind.Personal)

    private val crowd =
        Sample.people +
            listOf("Farah Khan", "Gita Iyer", "Hari Menon", "Ishaan Roy", "Jaya Das", "Lata Pillai", "Neel Bose", "Omar Ali", "Rhea Kapoor", "Sana Mirza", "Tara Joshi", "Uma Reddy", "Vikram Jain", "Waseem Akhtar", "Chitra Bhat", "Arun Nath", "Bina Shetty", "Kiran Rao")
                .mapIndexed { i, name -> Person("x$i", name, "41555502%02d".format(i), hue = i % 6) }

    private val shots =
        listOf(
            Shot(
                "HomeActivity",
                Screen(Page.Activity),
                {
                    with(it, twice, Sample.texts + text("akash", "Call me later", ago(120)))
                        .copy(reminders = listOf(remind("r2", "Return the sketches", at(1, 9, 0), "priya")).content())
                },
            ),
            Shot("HomeCalls", Screen(Page.Calls, item = ""), { with(it, twice) }),
            Shot("HomeCallsMissed", Screen(Page.Calls, item = "missed"), { with(it, twice) }),
            Shot("HomeKeypad", Screen(Page.Dial, "774")),
            Shot("KeypadEmpty", Screen(Page.Dial, "")) { runCatching { hold("Delete digit") } },
            Shot("HomeContacts", Screen(Page.Contacts), { with(it, twice, people = crowd) }),
            Shot("ContactHeld", Screen(Page.Contacts), { with(it, twice, people = crowd) }) { hold("Akash Mehta") },
            Shot("HomeSearch", Screen(Page.Search, "missed calls this week"), { with(it, twice) }),
            Shot("CallMenu", Screen(Page.Calls, item = ""), { with(it, twice + strange(ago(5)) + strange(ago(7))) }) { hold("010 186") },
            Shot(
                "AlertsNow",
                Screen(Page.Notifications),
                {
                    with(it, twice.map { c -> if (c.personId.isEmpty() && c.missed && c.timestamp < ago(400)) c.copy(missed = false, unread = false) else c } + strange(ago(90)), Sample.texts.map { t -> t.copy(unread = false) })
                        .copy(
                            planned = listOf(Planned("late", "4155550188", "The keys are with Anya", at(0, 8, 0), 1, Hold.Late)).content(),
                            reminders = listOf(remind("due", "Call Akash back", ago(12), "akash")).content(),
                        )
                },
            ),
            Shot("NewTexts", Screen(Page.Notifications), { with(it, emptyList()) }),
            Shot(
                "StateEmpty",
                Screen(Page.Activity),
                {
                    with(it, Sample.calls.filterNot { c -> c.missed }, Sample.texts.filterNot { t -> "due on" in t.label || "SHOPIX" in t.number || t.label == "Reached safely" || t.label == "Call me later" })
                        .copy(reminders = Content.Empty, prefs = it.prefs!!.copy(newsSeen = System.currentTimeMillis()))
                },
            ),
            Shot("NothingAtAll", Screen(Page.Activity), { runBlocking { it.copy(calls = Content.Empty, messages = Content.Empty, reminders = Content.Empty, planned = Content.Empty).withActivity() } }),
            Shot("StateAccess", Screen(Page.Calls, item = ""), { runBlocking { it.copy(calls = Content.Denied(Access.Phone), grants = it.grants + (Access.Phone to Grant.Ask)).withActivity() } }),
            Shot("StateNoResult", Screen(Page.Search, "plumer"), { with(it, texts = Sample.texts + text("anya", "The plumber is Joseph, he is good", at(-9, 11, 0))) }),
            Shot("SearchWords", Screen(Page.Search, "priya"), { with(it, twice) }),
            Shot("Suggestions", Screen(Page.Suggestions)),
            Shot("Upcoming", Screen(Page.Upcoming)),
        )

    /** The one on the screen: the tabs beside this one are built too, just outside its edge. */
    private fun seen(match: SemanticsMatcher) =
        ui.onAllNodes(match).let { nodes -> nodes[nodes.fetchSemanticsNodes().indexOfLast { it.boundsInRoot.center.x in 1f..<ui.activity.window.decorView.width.toFloat() }] }

    private fun hold(words: String) =
        seen((hasText(words, substring = true) or hasContentDescription(words)) and hasClickAction()).performTouchInput { longClick() }.also { ui.waitForIdle() }

    @Suppress("UNCHECKED_CAST")
    private fun put(model: ConnectModel, state: AppState) {
        val field = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }
        (field.get(model) as MutableStateFlow<AppState>).value = state
    }

    /** The app with made-up people, ready for [screen]s. */
    private fun open(prefs: Preferences): Pair<ConnectModel, AppState> {
        tools.uiAutomation.adoptShellPermissionIdentity()
        val state = runBlocking {
            val quiet = SilencedCalls(tools.targetContext)
            if (quiet.load().isEmpty()) {
                quiet.add(SilencedCall("+915555010171", ago(200), Silenced.Unknown))
                quiet.add(SilencedCall("+915555010172", ago(82), Silenced.Unknown))
            }
            Sample.state(prefs).copy(silenced = quiet.load())
        }
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        // The model reads its own empty storage first. The made-up state then replaces it.
        Thread.sleep(1200)
        // Some pages save a setting. It is added to these, so the look of the pictures stays.
        model.change { prefs }
        Thread.sleep(300)
        put(model, state)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        return model to state
    }

    @Test
    fun boards() {
        val only = asked.getString("only")?.takeIf { it.isNotEmpty() }?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = if ("dark" in look || "black" in look) "Dark" else "Light", black = "black" in look)
        val (model, state) = open(prefs)
        for (shot in shots) {
            if (only != null && shot.name !in only) continue
            ui.runOnUiThread { model.places.open(shot.screen) }
            ui.waitForIdle()
            // Opening a page can save a setting, and that brings back the model's own empty state.
            Thread.sleep(500)
            put(model, shot.change(state))
            ui.waitForIdle()
            // A wait inside the app runs on the clock of the test, which stands still by itself.
            ui.mainClock.advanceTimeBy(1000)
            Thread.sleep(400)
            runCatching { shot.act?.invoke() }.onFailure { android.util.Log.w("Gallery", shot.name, it) }
            ui.waitForIdle()
            Thread.sleep(500)
            save(shot.name + look)
            // Closes what stands open over the page. Back on a bare tab would leave the app.
            if (shot.act != null || shot.screen.page == Page.Dial) {
                tools.uiAutomation.executeShellCommand("input keyevent 4").close()
                Thread.sleep(350)
            }
        }
    }

    private fun tap(words: String) = seen((hasText(words) or hasContentDescription(words, substring = true)) and hasClickAction()).performClick().also { rest() }

    private fun rest() {
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(1000)
        Thread.sleep(400)
        ui.waitForIdle()
    }

    private fun shown(words: String) =
        ui.onAllNodes(hasText(words, substring = true) or hasContentDescription(words, substring = true)).fetchSemanticsNodes()
            .any { it.boundsInRoot.center.x in 1f..<ui.activity.window.decorView.width.toFloat() }

    private fun back() {
        tools.uiAutomation.executeShellCommand("input keyevent 4").close()
        Thread.sleep(500)
        rest()
    }

    /** The main things a hand does on the tabs. */
    @Test
    fun flows() {
        val (model, state) = open(Preferences(onboarded = true, movedIn = true, theme = "Light"))
        val shot = shots.first { it.name == "HomeActivity" }
        fun fresh() {
            put(model, shot.change(state))
            rest()
        }
        fresh()
        // Putting a call off takes its row away and the next one gets the buttons. Undo brings it back.
        assertTrue(shown("Call Akash back?"))
        assertTrue(shown("Reply to Mum?"))
        tap("Remind me ")
        save("FlowNext")
        assertFalse("the call left", shown("Call Akash back?"))
        assertTrue("the next has its buttons", shown("Call Mum"))
        tap("Undo")
        assertTrue("it is back", shown("Call Akash back?"))
        fresh()
        hold("Novabank card 4021")
        assertTrue(shown("What Chirl suggests"))
        back()
        tap("What’s new")
        assertTrue(shown("Clear all"))
        // A code is copied where it stands, and a bank text opens its payment.
        put(model, with(state, emptyList()))
        rest()
        seen(hasText("tap to copy", substring = true) and hasClickAction()).performClick()
        rest()
        assertTrue("still on the page", shown("Clear all"))
        seen(hasText("₹1,240", substring = true) and hasClickAction()).performClick()
        rest()
        assertFalse("the payment opened", shown("Clear all"))
        back()
        assertTrue(shown("Clear all"))
        back()
        // A swipe over the faces turns to the next tab.
        fresh()
        tap("Calls")
        assertTrue(shown("Call Mum"))
        seen(hasText("Bela") and hasClickAction()).performTouchInput { swipe(center, center.copy(x = -2.5f * width), 180) }
        rest()
        assertTrue("swiped to Messages", shown("New message"))
        tap("Calls")
        // The page comes back as it was left, with the faces in sight.
        tap("Keypad")
        tap("7")
        tap("Hide keypad")
        fresh()
        assertTrue(shown("Bela Rao"))
        save("FlowKeypadClosed")
        tap("More")
        save("FlowCallsMenu")
        assertTrue(shown("Call settings"))
        back()
        hold("Akash Mehta")
        tap("Block")
        assertTrue(shown("Block Akash Mehta?"))
        tap("Cancel")
        ui.runOnUiThread { model.places.open(Screen(Page.Search, "missed calls this week")) }
        rest()
        tap("Remove Since Monday")
        assertFalse(shown("Since Monday"))
        assertTrue(shown("Remove Missed calls"))
        save("FlowSearch")
    }

    private fun save(name: String) {
        val picture = tools.uiAutomation.takeScreenshot()
        val folder = File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
