package dev.connect.app.sms

import org.junit.Assert.*
import org.junit.Test

class MmsPduTest {
    private fun hex(value: String) =
        value.filterNot(Char::isWhitespace).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun text(value: String) =
        value.toByteArray().joinToString("") { "%02x".format(it) } + "00"

    @Test
    fun readsNotice() {
        val pdu =
            hex(
                "8c82 98" + text("T1") + "8d92 89 18 80" + text("+15555210101/TYPE=PLMN") +
                    "8a80 8e0203e8 8805810303f480 83" + text("http://mmsc/1")
            )
        val notice = parseMms(pdu) as MmsPdu.Notice
        assertEquals("T1", notice.transaction)
        assertEquals("http://mmsc/1", notice.location)
        assertEquals("+15555210101", notice.from)
        assertEquals(1000L, notice.size)
        assertEquals(259200L, notice.expiry)
        assertFalse(notice.absolute)
    }

    @Test
    fun readsMessageWithPhotoCaptionAndUnknownHeaders() {
        val caption = "Hi 🙌".toByteArray().joinToString("") { "%02x".format(it) }
        val photo = "ffd8ffd9"
        val part1 = "9e"
        val part2 = "0383 81ea".replace(" ", "")
        val pdu =
            hex(
                "8c84 98" + text("T1") + text("X-Other") + text("value") + "8d90 8504 65000000" +
                    "8901 81 97" + text("+1555/TYPE=PLMN") + "9605 ea" + text("Hey") +
                    "84 b3 02 01 04" + part1 + photo +
                    "04 %02x".format(caption.length / 2) + part2 + caption
            )
        val message = parseMms(pdu) as MmsPdu.Message
        assertNull(message.from)
        assertEquals(listOf("+1555"), message.to)
        assertEquals(0x65000000L, message.date)
        assertEquals("Hey", message.subject)
        assertEquals(listOf("image/jpeg", "text/plain"), message.parts.map { it.type })
        assertArrayEquals(hex(photo), message.parts[0].data)
        assertEquals("Hi 🙌", message.parts[1].text)
    }

    @Test
    fun composedMessageReadsBack() {
        val photo = ByteArray(40_000) { it.toByte() }
        val sent =
            composeMms(
                "T9",
                listOf("+15555210101"),
                1_700_000_000,
                listOf(
                    MmsPart("image/jpeg", null, photo),
                    MmsPart("text/plain", null, "नमस्ते 🙌".toByteArray()),
                ),
            )
        // A download uses the same layout with another message type.
        assertEquals(0x80, sent[1].toInt() and 0xFF)
        sent[1] = 0x84.toByte()
        val message = parseMms(sent) as MmsPdu.Message
        assertEquals(listOf("+15555210101"), message.to)
        assertEquals(1_700_000_000L, message.date)
        assertEquals(
            listOf("application/smil", "image/jpeg", "text/plain"),
            message.parts.map { it.type },
        )
        assertArrayEquals(photo, message.parts[1].data)
        assertEquals("नमस्ते 🙌", message.parts[2].text)
        assertEquals("part0", message.parts[1].name)
    }

    @Test
    fun readsSendResult() {
        val ok = parseMms(hex("8c81 98" + text("T1") + "8d92 9280 8b" + text("id"))) as MmsPdu.SendResult
        assertEquals(MMS_OK, ok.status)
        assertEquals("id", ok.messageId)
        val refused = parseMms(hex("8c81 8d92 92e4")) as MmsPdu.SendResult
        assertNotEquals(MMS_OK, refused.status)
    }

    @Test
    fun damagedInputNeverHangsOrExhaustsMemory() {
        val good =
            composeMms("T", listOf("+1555"), 1, listOf(MmsPart("text/plain", null, "Hello".toByteArray())))
        good[1] = 0x84.toByte()
        val random = java.util.Random(7)
        for (size in good.indices) runCatching { parseMms(good.copyOf(size)) }
        repeat(20_000) {
            val bad = good.clone()
            repeat(3) { bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
            try {
                parseMms(bad)
            } catch (_: RuntimeException) {
                // Rejected, which is fine.
            }
        }
    }
}
