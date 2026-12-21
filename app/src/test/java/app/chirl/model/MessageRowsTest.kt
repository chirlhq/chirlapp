package app.chirl.model

import app.chirl.Interaction
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageRowsTest {
    private fun sms(id: Long, time: Long, body: String = "") = Interaction("sms-$id", "", body, "", timestamp = time)

    @Test
    fun oneTextIsReadOnItsOwn() {
        assertEquals(Change.Row(42), messageChange("sms", listOf("42")))
        assertEquals(Change.Row(42), messageChange("sms", listOf("inbox", "42")))
        assertEquals(Change.Row(7), messageChange("sms", listOf("sent", "7")))
    }

    @Test
    fun widerChangesReadEverything() {
        // A whole chat deleted names its thread, not a text.
        assertEquals(Change.Whole(Part.Messages), messageChange("sms", listOf("conversations", "3")))
        assertEquals(Change.Whole(Part.Messages), messageChange("sms", emptyList()))
        assertEquals(Change.Whole(Part.Messages), messageChange("mms", listOf("12")))
        assertEquals(Change.Whole(Part.Messages), messageChange(null, emptyList()))
    }

    @Test
    fun theSharedAddressIsOnlyAHint() {
        // Android repeats every text change here too.
        assertEquals(Change.Hint, messageChange("mms-sms", emptyList()))
        assertEquals(Change.Hint, messageChange("mms-sms", listOf("conversations")))
        assertEquals(Change.Hint, messageChange("sms", listOf("raw")))
    }

    @Test
    fun aNewTextGoesInItsPlace() {
        val shown = listOf(sms(3, 30), sms(1, 10))
        assertEquals(
            listOf("sms-4", "sms-3", "sms-1"),
            mergeRows(shown, setOf(4), listOf(sms(4, 40))).map { it.id },
        )
    }

    @Test
    fun aChangedTextIsReplacedAndAGoneOneLeaves() {
        val shown = listOf(sms(3, 30, "old"), sms(2, 20), sms(1, 10))
        val merged = mergeRows(shown, setOf(3, 2), listOf(sms(3, 30, "read")))
        assertEquals(listOf("sms-3", "sms-1"), merged.map { it.id })
        assertEquals("read", merged.first().label)
    }

    @Test
    fun photoMessagesStay() {
        val photo = Interaction("mms-2", "", "", "", timestamp = 20)
        assertEquals(
            listOf("sms-3", "mms-2"),
            mergeRows(listOf(sms(3, 30), photo), setOf(2), emptyList()).map { it.id },
        )
    }
}
