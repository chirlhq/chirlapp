package app.chirl

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Bills, corrections, trips and codes with the real storage behind them. Only in the gallery app, which holds nobody's data. */
class MoneyFlowTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    private lateinit var model: ConnectModel

    @Suppress("UNCHECKED_CAST")
    private val state
        get() = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }.get(model) as MutableStateFlow<AppState>

    private fun open(screen: Screen) {
        ui.runOnUiThread { model.places.open(screen) }
        ui.waitForIdle()
    }

    private fun await(what: String, ready: () -> Boolean) = ui.waitUntil(what, 10_000) { ready() }

    private fun seen(words: String) = await("see: $words") { ui.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(words: String) {
        val found = (hasText(words, substring = true) or hasContentDescription(words, substring = true)) and hasClickAction()
        await("tap: $words") { ui.onAllNodes(found).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(found)[0].performClick()
        ui.waitForIdle()
    }

    private fun waiting(source: String) = (state.value.reminders as? Content.Ready)?.value.orEmpty().filter { it.pending && it.sourceId == source }

    @Test
    fun aBillATripAndACode() {
        val prefs = Preferences(onboarded = true, movedIn = true, theme = "Light")
        val sample = runBlocking { Sample.state(prefs) }
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        model.change { it }
        await("own settings") { state.value.prefs != null }
        val before = state.value.prefs!!
        model.change { prefs }
        await("settings of the test") { state.value.prefs == prefs }
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        // The phone's own empty lists arrive first, and the made-up ones take their place.
        await("own lists") { state.value.messages !is Content.Loading && state.value.reminders !is Content.Loading }
        Thread.sleep(2_000)
        state.value = sample
        try {
            val bill = sample.payments.first { it.money.due != null && it.message.number.startsWith("VM-CITYPW") }
            open(Screen(Page.Transaction, bill.id))
            tap("Remind me:")
            seen("Reminder set")
            await("one reminder") { waiting(bill.id).size == 1 }
            tap("Mark as paid")
            seen("Not paid yet")
            await("no reminder for a paid bill") { waiting(bill.id).isEmpty() }
            assertTrue(state.value.toPay().none { it.id == bill.id })
            tap("Undo")
            await("the reminder is back") { waiting(bill.id).size == 1 }
            assertTrue(state.value.toPay().any { it.id == bill.id })
            model.changeReminders({ waiting(bill.id).forEach { delete(it.id) } }) {}

            val spent = sample.payments.first { it.money.party == "Green Leaf Grocers" }
            open(Screen(Page.Transaction, spent.id))
            tap("Not right? Correct it")
            tap("Not about money")
            tap("Done")
            seen("You marked this text as not about money")
            assertEquals("None", state.value.prefs!!.money[spent.id])
            tap("Not right? Correct it")
            tap("Money spent")
            tap("Done")
            seen("Paid with")
            assertTrue(state.value.prefs!!.money.isEmpty())

            val trip = "trip:4125558890"
            open(Screen(Page.Trip, "4125558890"))
            tap("Reminder at")
            await("a reminder to leave") { waiting(trip).size == 1 }
            ui.onNode(isToggleable()).assertIsOn()
            tap("Reminder at")
            await("no reminder to leave") { waiting(trip).isEmpty() }
            tap("PNR, tap to copy")
            seen("Copied")

            open(Screen(Page.Codes))
            tap("Copy code")
            await("the copy is remembered") { state.value.copied.isNotEmpty() }
            val clip = tools.targetContext.getSystemService(ClipboardManager::class.java).primaryClipDescription
            assertEquals(true, clip?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))

            open(Screen(Page.Upcoming))
            tap("Add a reminder")
            seen("Save reminder")
        } catch (e: Throwable) {
            // What was on the screen says more than the name of the step.
            val to = java.io.File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
            java.io.File(to, "failed.png").outputStream().use { tools.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            throw e
        } finally {
            model.changeReminders({ (state.value.reminders as? Content.Ready)?.value.orEmpty().filter { it.sourceId.isNotEmpty() }.forEach { delete(it.id) } }) {}
            model.change { before }
            Thread.sleep(800)
        }
    }
}
