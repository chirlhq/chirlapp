package app.chirl

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test

/** A notification or shortcut that starts Chirl must end on its own tab, not on Activity. */
class LinkTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test
    fun aLinkThatStartsTheAppOpensItsTab() {
        val link =
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("chirl://open/contacts"),
                ApplicationProvider.getApplicationContext(),
                MainActivity::class.java,
            )
        ActivityScenario.launch<MainActivity>(link).use {
            fun has(text: String) = ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            ui.waitUntil(10_000) { has("Continue") || has("Search contacts") || has("Activity") }
            if (has("Continue")) ui.onNodeWithText("Continue").performScrollTo().performClick()
            ui.waitUntil(10_000) { has("Contacts") }
            ui.waitForIdle()
            ui.onAllNodes(hasText("Contacts") and hasClickAction()).onLast().assertIsSelected()
        }
    }
}
