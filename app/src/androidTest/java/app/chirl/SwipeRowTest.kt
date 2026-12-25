package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SwipeRowTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun onlyAFarSwipeActs() {
        val done = mutableListOf<String>()
        ui.setContent {
            ConnectTheme("Light", false, false, false, false) {
                SwipeRow(Swipe("Call", Glyph.Phone) { done += "call" }, Swipe("Archive", Glyph.Archive) { done += "archive" }) {
                    Text("Priya", Modifier.height(72.dp))
                }
            }
        }
        val row = ui.onNodeWithText("Priya")
        fun swipe(by: Float) = row.performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(by / 10, 0f)) }; up() }
        val far = with(ui.density) { 160.dp.toPx() }
        swipe(far / 4)
        ui.waitForIdle()
        assertEquals(emptyList<String>(), done)
        swipe(far)
        ui.waitForIdle()
        assertEquals(listOf("call"), done)
        swipe(-far)
        ui.waitForIdle()
        assertEquals(listOf("call", "archive"), done)
    }
}
