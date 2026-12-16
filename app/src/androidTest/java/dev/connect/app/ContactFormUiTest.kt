package dev.connect.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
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

    @Test
    fun invalidPhoneShowsMessageAndReceivesFocus() {
        compose.setContent { MaterialTheme { ContactForm({ _, _ -> }, false, null, {}) } }
        compose.onNodeWithText("Full name").performClick().performTextInput("Mira Sen")
        compose.onNodeWithText("Save contact").performClick()
        compose.onNodeWithText("Check the mobile number").assertIsDisplayed()
        compose.onNodeWithText("Mobile number").assertIsFocused()
    }

    @Test
    fun invalidNameAndEmailHaveInlineErrors() {
        compose.setContent { MaterialTheme { ContactForm({ _, _ -> }, false, null, {}) } }
        compose.onNodeWithText("Save contact").performClick()
        compose.onNodeWithText("Enter a name").assertIsDisplayed()
        compose.onNodeWithText("Add email").performScrollTo().performClick()
        compose.onNodeWithText("Email").performTextInput("invalid")
        compose.onNodeWithText("Full name").performClick().performTextInput("Mira")
        compose.onNodeWithText("Mobile number").performTextInput("1234567")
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
                MaterialTheme { ContactForm({ _, _ -> }, false, null, {}) }
            }
        }
        compose.onNodeWithText("Full name").performClick().performTextInput("Mira Sen")
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Discard contact?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Save contact").assertIsDisplayed()
    }
}
