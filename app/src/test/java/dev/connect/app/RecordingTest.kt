package dev.connect.app

import dev.connect.app.recording.Recording
import dev.connect.app.recording.bars
import dev.connect.app.recording.call
import dev.connect.app.recording.lines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingTest {
    private val start = 1_800_000_000_000L
    private val same = { a: String, b: String -> a == b }
    private val call =
        Interaction("call-1", "", "Incoming call / 4m 0s", "", "+15550100", start)

    private fun recording(after: Long, added: Boolean = false, number: String = "+15550100") =
        Recording("r", number, start + after, 1_000, "", added)

    @Test
    fun belongsToTheCallItWasMadeIn() {
        val older = call.copy(id = "call-0", timestamp = start - 3_600_000)
        assertEquals(call, recording(30_000).call(listOf(older, call), same))
        assertNull(recording(30_000, number = "+15550199").call(listOf(call), same))
        assertNull(recording(-60_000).call(listOf(call), same))
    }

    @Test
    fun aFileFromAnotherAppMayBeSavedLater() {
        assertEquals(call, recording(8 * 60_000).call(listOf(call), same))
        assertEquals(call, recording(13 * 60_000, added = true).call(listOf(call), same))
        assertNull(recording(60 * 60_000, added = true).call(listOf(call), same))
    }

    @Test
    fun barsKeepTheLoudestOfEachPart() {
        assertEquals(listOf(50, 100), bars(listOf(1, 5, 10, 2), 2))
        assertEquals(3, bars(listOf(7), 3).size)
        assertEquals(listOf(0, 0), bars(listOf(0, 0), 2))
        assertEquals(emptyList<Int>(), bars(emptyList(), 4))
    }

    @Test
    fun summariesSkipCodesAndOldTexts() {
        fun text(id: String, body: String, ago: Long, mine: Boolean = false) =
            Interaction("sms-$id", "", body, "", "1", start - ago, incoming = !mine)
        val day = 24 * 3_600_000L
        val found =
            lines(
                listOf(
                    text("1", "See you", 10, mine = true),
                    text("2", "Your code is 1234", 20).copy(code = dev.connect.app.smart.findCode("Your code is 123456")),
                    text("3", "Lunch?", 30),
                    text("4", "Old", 15 * day),
                ),
                start,
            )
        assertEquals(listOf("Lunch?", "See you"), found.map { it.text })
        assertEquals(listOf(false, true), found.map { it.mine })
    }

    @Test
    fun politeRepeatsAreTheSamePlan() {
        assertEquals(dev.connect.app.recording.same("Bring the sketches"), dev.connect.app.recording.same("bring the sketches, please."))
        org.junit.Assert.assertNotEquals(dev.connect.app.recording.same("Bring ink"), dev.connect.app.recording.same("Bring paper"))
    }
}
