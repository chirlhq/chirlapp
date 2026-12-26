package app.chirl

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun enter() {
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Continue").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText("Activity").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText("Continue").fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithText("Continue").performScrollTo().performClick()
        }
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Activity").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun repeatedLinkAndRecreationKeepASingleDestination() {
        enter()
        repeat(2) {
            ui.runOnUiThread {
                ui.activity.startActivity(
                    Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("chirl://open/notifications"),
                            ui.activity,
                            MainActivity::class.java,
                        )
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
            ui.waitUntil(5_000) {
                ui.onAllNodesWithText("What’s new").fetchSemanticsNodes().isNotEmpty()
            }
            ui.waitForIdle()
        }
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("What’s new").assertIsDisplayed()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Activity").assertIsDisplayed()
    }

    private fun tab(name: String) =
        ui.onAllNodes(hasText(name) and hasClickAction()).onLast()

    @Test
    fun openingAPageLeavesThePreviousScreenStill() {
        enter()
        val before = tab("Activity").fetchSemanticsNode().boundsInRoot
        ui.mainClock.autoAdvance = false
        // The next tab is built beside this one and has the same button.
        ui.onAllNodesWithContentDescription("Settings").onFirst().performClick()
        ui.mainClock.advanceTimeBy(96)
        ui.onNodeWithText("Look and feel").assertExists()
        org.junit.Assert.assertEquals(
            before,
            tab("Activity").fetchSemanticsNode().boundsInRoot,
        )
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        ui.onNode(hasText("Activity") and hasClickAction()).assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Look and feel").assertDoesNotExist()
        tab("Activity").assertIsDisplayed()
    }

    @Test
    fun rapidTabChangesDoNotCrash() {
        enter()
        ui.mainClock.autoAdvance = false
        repeat(3) {
            for (name in listOf("Calls", "Messages", "Calls", "Contacts", "Messages")) {
                tab(name).performClick()
                ui.mainClock.advanceTimeBy(48)
            }
        }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        tab("Messages").assertIsSelected()
    }

    @Test
    fun contactFormRestoresAndPersistsLocalContact() {
        val contacts = deviceRepositories(ui.activity).contacts
        fun people() = runBlocking { (contacts.load() as? Content.Ready)?.value.orEmpty() }
        val before = people().map { it.id }.toSet()
        try {
            saveAContact()
        } finally {
            val added = people().filter { it.id !in before && it.lookupUri == null }
            runBlocking { added.forEach { contacts.delete(it) } }
        }
    }

    private fun saveAContact() {
        enter()
        ui.onNode(hasText("Contacts") and hasClickAction()).performClick()
        ui.onNodeWithText("Add contact").performClick()
        ui.onNode(hasText("Name") and hasSetTextAction()).performTextInput("Mira Sen")
        ui.onNode(hasText("Number") and hasSetTextAction())
            .performTextInput("202555" + System.currentTimeMillis().toString().takeLast(4))
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Mira Sen").assertExists()
        ui.onNodeWithText("Save contact").performClick()
        ui.waitUntil(8_000) { ui.onAllNodesWithText("No calls or texts yet").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Mira Sen").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNode(hasText("Contacts") and hasClickAction()).assertIsSelected()
    }

    @Test
    fun draftsStayWithTheirRecipient() {
        enter()
        // Drafts outlive a run, so each run needs its own numbers and text.
        val run = (System.currentTimeMillis() / 10 % 1000).toString().padStart(3, '0')
        ui.onNode(hasText("Messages") and hasClickAction()).performClick()
        repeat(2) { index ->
            ui.onNodeWithText("New message").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("202555$run$index")
            ui.onNodeWithText("Write message").performClick()
            ui.onNodeWithContentDescription("Call").assertExists()
            ui.onNodeWithContentDescription("More actions").assertExists()
            ui.onNodeWithText("Draft $run-0").assertDoesNotExist()
            ui.onNode(hasSetTextAction()).performTextInput("Draft $run-$index")
            // The page that asked for a number is done, so one Back returns to the list.
            ui.onNodeWithContentDescription("Back").performClick()
        }
        val store = app.chirl.data.PrivateStore(ui.activity.applicationContext)
        ui.waitUntil(5_000) {
            val saved = store.read("drafts.v1").orEmpty()
            saved.contains("Draft $run-0") && saved.contains("Draft $run-1")
        }
        ui.onNodeWithText("Draft $run-0").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("Draft $run-0")
    }

    @org.junit.After
    fun removeTestDrafts() {
        val drafts = app.chirl.model.AppGraph.of(ui.activity.applicationContext).drafts
        drafts.all.value.orEmpty().filter { it.body.matches(Regex("Draft [0-9-]+")) }
            .forEach { drafts.edit(it.number, "") }
    }
}
