package app.chirl.model

import org.junit.Assert.*
import org.junit.Test

class NoticesTest {
    private val notices = Notices()

    @Test
    fun aNoticeWaitsUntilItWasSeen() {
        var undone = 0
        notices.offer("Deleted", "Undo") { undone++ }
        val shown = notices.current.value!!
        shown.act!!()
        assertEquals(1, undone)
        assertSame(shown, notices.current.value)
        notices.seen(shown)
        assertNull(notices.current.value)
    }

    @Test
    fun theSameWordsTwiceAreTwoNotices() {
        notices.tell("Saved")
        val first = notices.current.value!!
        notices.tell("Saved")
        notices.seen(first)
        assertNotNull(notices.current.value)
    }
}
