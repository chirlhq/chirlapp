package app.chirl

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Settings by hand: search, Back, and the pages of Android that a row opens. */
class SettingsFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    private fun start(page: Page, change: (AppState) -> AppState = { it }) {
        val state = change(runBlocking { Sample.state(Preferences(onboarded = true, movedIn = true)) })
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        Thread.sleep(1200)
        val field = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val flow = field.get(model) as MutableStateFlow<AppState>
        flow.value = state
        ui.setContent { ConnectApp(model) }
        ui.runOnUiThread { model.places.open(Screen(page)) }
        ui.waitForIdle()
    }

    /** The app whose window is in front. */
    private fun front(): String {
        Thread.sleep(2000)
        return tools.uiAutomation.executeShellCommand("dumpsys window").let {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readLines().first { line -> "mCurrentFocus" in line }
        }
    }

    private fun leave() {
        tools.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        Thread.sleep(1000)
    }

    @Test
    fun searchFindsASettingAndBackClosesTheSearchFirst() {
        start(Page.Settings)
        ui.onNodeWithContentDescription("Search settings").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("dark")
        ui.onNodeWithText("Look and feel").assertIsDisplayed()
        ui.onNodeWithText("Inbox rules").assertDoesNotExist()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        ui.onNodeWithText("Nothing leaves this phone").assertIsDisplayed()
        ui.onNodeWithText("Inbox rules").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Move to Trash after").assertIsDisplayed()
    }

    @Test
    fun turningOnAlarmsOpensThePageOfAndroid() {
        start(Page.Setup) { it.copy(grants = it.grants + (Access.Alarms to Grant.Settings)) }
        ui.onNodeWithContentDescription("Turn on Alarms and reminders").performScrollTo().performClick()
        val front = front()
        leave()
        assertTrue(front, "com.android.settings" in front)
    }

    @Test
    fun theLockScreenRowOpensThePageOfAndroid() {
        start(Page.Alerts)
        ui.onNodeWithText("Hide what texts say").performScrollTo().performClick()
        val front = front()
        leave()
        assertTrue(front, "com.android.settings" in front)
    }

    @Test
    fun addingATileAsksAndroid() {
        start(Page.Widgets)
        ui.onNodeWithContentDescription("Add Silence unknown").performScrollTo().performClick()
        val front = front()
        leave()
        assertTrue(front, "systemui" in front || "StatusBar" in front || "Tile" in front || "gallery" !in front)
    }
}
