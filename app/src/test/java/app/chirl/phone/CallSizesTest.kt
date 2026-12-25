package app.chirl.phone

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class CallSizesTest {
    @Test
    fun aLargerScreenDrawsTheBoardLarger() {
        assertEquals(1f, callScale(412, 892), .001f)
        // A phone with a small display size has more room than the boards.
        assertEquals(457 / 412f, callScale(457, 1016), .001f)
        assertTrue(callScale(900, 1300) <= 1.4f)
    }

    @Test
    fun smallAndLyingScreensKeepTheirSize() {
        assertEquals(1f, callScale(360, 640), .001f)
        assertEquals(1f, callScale(892, 412), .001f)
    }

    @Test
    fun buttonsFollowTheHeightAndStayEasyToHit() {
        val short = CallSizes(560f)
        val tall = CallSizes(916f)
        assertTrue(tall.tile > short.tile && tall.answer > short.answer && tall.caller > short.caller)
        for (sizes in listOf(CallSizes(300f), short, tall, CallSizes(2000f))) {
            assertTrue(sizes.pill >= 56.dp && sizes.tile >= 56.dp && sizes.answer >= 72.dp)
            assertTrue(sizes.tile <= 76.dp && sizes.answer <= 104.dp)
        }
    }
}
