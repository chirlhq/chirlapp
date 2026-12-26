package app.chirl

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import org.junit.Rule
import org.junit.Test

class ContactFormUiTest {
    @get:Rule
    val compose =
        androidx.compose.ui.test.junit4.createAndroidComposeRule<
            androidx.activity.ComponentActivity
        >()

    /** The chip that adds a second number has the same word, but nothing can be written in it. */
    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    @Test
    fun invalidPhoneShowsMessageAndReceivesFocus() {
        compose.setContent { MaterialTheme { ContactForm({ _, _, _ -> }, false, null, {}) } }
        field("Name").performClick().performTextInput("Mira Sen")
        compose.onNodeWithText("Save contact").performClick()
        compose.onNodeWithText("Check this number").assertIsDisplayed()
        field("Number").assertIsFocused()
    }

    @Test
    fun invalidNameAndEmailHaveInlineErrors() {
        compose.setContent { MaterialTheme { ContactForm({ _, _, _ -> }, false, null, {}) } }
        compose.onNodeWithText("Save contact").performClick()
        compose.onNodeWithText("Enter a name").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add email").performScrollTo().performClick()
        field("Email").performTextInput("invalid")
        field("Name").performClick().performTextInput("Mira")
        field("Number").performTextInput("1234567")
        compose.onNodeWithText("Save contact").performClick()
        compose.onNodeWithText("Check the email address").assertIsDisplayed()
    }

    @Test
    fun dirtyBackAsksBeforeDiscardAndLargeTextRemainsScrollable() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f)
            ) {
                MaterialTheme { ContactForm({ _, _, _ -> }, false, null, {}) }
            }
        }
        field("Name").performClick().performTextInput("Mira Sen")
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Discard contact?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Save contact").assertIsDisplayed()
    }
}
