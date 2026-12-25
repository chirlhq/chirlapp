package app.chirl

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.Sample.ago
import app.chirl.Sample.at
import app.chirl.Sample.sorted
import app.chirl.Sample.text
import app.chirl.sms.Hold
import app.chirl.sms.Planned
import app.chirl.sms.TrashEntry
import app.chirl.sms.groupId
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Pictures of Messages in the states of its design boards. Run with
 * CLASS=app.chirl.MessagesGalleryTest#boards. All people and texts are made up.
 */
class MessagesGalleryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val asked = InstrumentationRegistry.getArguments()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    /** One picture: a page, what is different in its state, and what happens before it is taken. */
    private class Shot(val name: String, val screen: Screen, val change: (AppState) -> AppState = { it }, val act: () -> Unit = {})

    /** The one on the screen: the tabs beside this one are built too, just outside its edge. */
    private fun seen(match: SemanticsMatcher): SemanticsNodeInteraction {
        val width = ui.activity.window.decorView.width
        val nodes = ui.onAllNodes(match)
        return nodes[nodes.fetchSemanticsNodes().indexOfLast { it.boundsInRoot.center.x in 1f..<width.toFloat() }]
    }

    private fun tap(words: String) = seen((hasContentDescription(words) or hasText(words)) and hasClickAction()).performClick().also { ui.waitForIdle() }

    private fun hold(words: String) = seen(hasText(words, substring = true)).performTouchInput { longClick() }.also { ui.waitForIdle() }

    private fun with(state: AppState, texts: List<Interaction>, calls: List<Interaction> = Sample.calls) =
        runBlocking {
            state.copy(messages = bindPeople(texts.sorted().content(), Sample.people), calls = bindPeople(calls.sorted().content(), Sample.people)).withActivity()
        }

    private val priya = "4155550123"
    private val bela = "4155550145"
    private val both = listOf("4155557740", priya)

    private fun group(body: String, time: Long, sender: String?) =
        text(both.first(), body, time, mine = sender == null)
            .copy(number = groupId(both), members = both, sender = sender, delivered = sender == null)

    private fun thread(state: AppState) =
        with(
            state.copy(notes = listOf(Note("n1", "priya", "Vegetarian. Loves filter coffee.", at(-4, 18, 40))).content()),
            Sample.texts.filterNot { it.number == priya } +
                text("priya", "Dinner on Friday at 8?", ago(20), mine = true) +
                text("priya", "Yes, see you there", ago(13)) +
                text("priya", "Table for two booked", ago(12)),
        )

    private val shots =
        listOf(
            Shot("StateLoading", Screen(Page.Messages), { it.copy(messages = Content.Loading, conversations = emptyList(), codes = emptyList()) }),
            Shot("ThreadPriya", Screen(Page.Chat, priya), ::thread),
            Shot("ThreadBela", Screen(Page.Chat, bela), { with(it, Sample.texts + text("bela", "Bringing the album", ago(4), mine = true).copy(delivered = false, failed = true)) }),
            Shot("ThreadNew", Screen(Page.Chat, "+915555010177")),
            Shot("ThreadBank", Screen(Page.Chat, "AD-NOVABK-T")),
            Shot("MsgAttach", Screen(Page.Chat, priya), ::thread) { tap("Add to your text") },
            Shot("SendLater", Screen(Page.Chat, priya), ::thread) {
                ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Happy birthday! Lunch on me today")
                tap("Send later")
            },
            Shot(
                "MsgGroup",
                Screen(Page.Chat, groupId(both)),
                {
                    with(
                        it,
                        Sample.texts + group("Who brings the tent?", ago(50), both[0]) + group("I have one for three", ago(48), both[1]) +
                            group("Then I bring the food", ago(40), null) + group("Deal", ago(30), both[0]),
                    )
                },
            ),
            Shot("MsgNew", Screen(Page.NewMessage), { with(it, Sample.texts + (1..3).map { i -> text("mum", "On my way", at(-i.toLong(), 9, 0), mine = true) } + (1..2).map { i -> text("kabir", "At the gate", at(-i.toLong(), 9, 5), mine = true) }) }) {
                tap("Mum")
                tap("Priya Nair")
            },
            Shot("MsgMenu", Screen(Page.Messages)) { tap("More") },
            Shot("MsgSelect", Screen(Page.Messages)) {
                hold("Kabir Shah")
                tap("Akash Mehta")
            },
            Shot("MoveLane", Screen(Page.Messages, item = "Offers")) {
                hold("Weekday tickets")
                tap("More actions")
                tap("Move to…")
                tap("Updates")
            },
            Shot(
                "MsgScheduled",
                Screen(Page.Scheduled),
                {
                    it.copy(
                        planned =
                            listOf(
                                    Planned("late", "4155550188", "The keys are with Anya", at(0, 8, 0), 1, Hold.Late),
                                    Planned("p1", priya, "Happy birthday! Lunch on me today", at(1, 9, 0), 1),
                                    Planned("p2", "4155550177", "Happy new year, Mum", at(7, 0, 0), 1),
                                )
                                .content(),
                    )
                },
            ),
            Shot(
                "MsgArchived",
                Screen(Page.Archived),
                { state ->
                    val away = state.conversations.filter { it.latest.number.takeLast(3) in setOf("188", "199", "O-P") }
                    state.copy(prefs = state.prefs!!.copy(shelved = away.associate { it.address to it.latest.timestamp }))
                },
            ),
            Shot(
                "MsgTrash",
                Screen(Page.Trash),
                {
                    it.copy(
                        trash =
                            listOf(
                                    TrashEntry("t1", "4155550199", count = 1, preview = "Look at this one", deletedAt = ago(5)),
                                    TrashEntry("t2", "JX-FRESHO-P", count = 12, preview = "40% off vegetables this week", deletedAt = ago(60 * 24 * 3)),
                                    TrashEntry("t3", "+915555010142", count = 1, preview = "You have won a prize", deletedAt = ago(60 * 24 * 29)),
                                )
                                .content(),
                    )
                },
            ),
            Shot("ScamText", Screen(Page.Chat, "+915555010199")),
            Shot("StarredTexts", Screen(Page.Starred)),
        )

    @Suppress("UNCHECKED_CAST")
    private fun put(model: ConnectModel, state: AppState) {
        val field = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }
        (field.get(model) as MutableStateFlow<AppState>).value = state
    }

    @Test
    fun boards() {
        tools.uiAutomation.adoptShellPermissionIdentity()
        val only = asked.getString("only")?.takeIf { it.isNotEmpty() }?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = if ("dark" in look) "Dark" else "Light")
        val state = runBlocking { Sample.state(prefs) }
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        // The model reads its own empty storage first. The made-up state then replaces it.
        Thread.sleep(1200)
        put(model, state)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        for (shot in shots) {
            if (only != null && shot.name !in only) continue
            put(model, shot.change(state))
            ui.runOnUiThread {
                if (shot.screen.page == Page.Messages) model.places.lane(shot.screen.item ?: "Personal")
                model.places.open(shot.screen)
            }
            ui.waitForIdle()
            Thread.sleep(400)
            runCatching(shot.act).onFailure { android.util.Log.w("Gallery", shot.name, it) }
            ui.waitForIdle()
            Thread.sleep(500)
            save(shot.name + look)
            // Lets go of a sheet, a menu or a selection, so the next page starts clean.
            repeat(if (shot.name == "MoveLane") 3 else 2) {
                tools.uiAutomation.executeShellCommand("input keyevent 4").close()
                Thread.sleep(350)
            }
            ui.runOnUiThread { model.editDraft(priya, "") }
        }
    }

    private fun save(name: String) {
        val picture = tools.uiAutomation.takeScreenshot()
        val folder = File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
