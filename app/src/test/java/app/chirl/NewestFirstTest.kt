package app.chirl

import org.junit.Assert.assertEquals
import org.junit.Test

class NewestFirstTest {
    private fun at(id: String, time: Long) = Interaction(id, "", "", "", timestamp = time)

    @Test
    fun callsAndTextsJoinNewestFirst() {
        val calls = listOf(at("call-3", 30), at("call-1", 10))
        val texts = listOf(at("sms-4", 40), at("sms-2", 20), at("sms-0", 0))
        assertEquals(
            listOf("sms-4", "call-3", "sms-2", "call-1", "sms-0"),
            newestFirst(calls, texts).map { it.id },
        )
    }

    @Test
    fun oneSideEmpty() {
        assertEquals(listOf("sms-2"), newestFirst(emptyList(), listOf(at("sms-2", 2))).map { it.id })
    }
}
