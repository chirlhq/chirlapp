package dev.connect.app.data

import org.junit.Assert.*
import org.junit.Test

class VcardTest {
    private fun wrap(fields: String) = "BEGIN:VCARD\n$fields\nEND:VCARD\n"
    private fun read(fields: String) = readCards(wrap(fields)).single()
    private val card = Card("रीया😀,;\nLee".repeat(12), listOf("+91", "12"), listOf("a@b"), "A;B,\\C", "--02-29")

    @Test fun roundTrip() = assertEquals(card, readCards(writeCards(listOf(card))).single())
    @Test fun folds() = assertTrue(writeCards(listOf(card)).split("\r\n").all { it.toByteArray().size <= 75 })
    @Test fun crlf() = assertFalse(writeCards(listOf(card)).replace("\r\n", "").contains('\n'))
    @Test fun version() = assertTrue(writeCards(listOf(card)).contains("VERSION:3.0\r\nN:"))
    @Test fun privateNote() = assertFalse(writeCards(listOf(card.copy(note = "secret"))).contains("secret"))
    @Test fun note() = assertEquals("a\nb", read("FN:A\nNOTE:a\\nb").note)
    @Test fun structured() = assertEquals("Dr A B Doe Jr", read("N:Doe;A;B;Dr;Jr").name)
    @Test fun preferred() = assertEquals("Bob", read("FN:Bob\nN:Lee;Robert;;;").name)
    @Test fun phoneOnly() = assertEquals("", read("TEL:12").name)
    @Test fun emailOnly() = assertTrue(readCards(wrap("EMAIL:a@b")).isEmpty())
    @Test fun grouped() = assertEquals(listOf("123"), read("item1.TEL;TYPE=CELL:123").phones)
    @Test fun uri() = assertEquals(listOf("+45"), read("VERSION:4.0\nTEL;VALUE=uri:tel:+45").phones)
    @Test fun folded() = assertEquals("AB", read("FN:A\n\tB").name)
    @Test fun softBreak() = assertEquals("é", read("VERSION:2.1\nFN;ENCODING=QUOTED-PRINTABLE:=C3=\n=A9").name)
    @Test fun charset() = assertEquals("é", read("FN;CHARSET=ISO-8859-1;ENCODING=QUOTED-PRINTABLE:=E9").name)
    @Test fun compact() = assertEquals("2000-01-02", read("FN:A\nBDAY:20000102").birthday)
    @Test fun invalidDate() = assertEquals("", read("FN:A\nBDAY:2001-02-29").birthday)
    @Test fun limit() = assertEquals(2, readCards(wrap("FN:A").repeat(4), 2).size)
    @Test fun zero() = assertTrue(readCards(wrap("FN:A"), 0).isEmpty())
    @Test fun broken() = assertEquals("B", readCards("BEGIN:VCARD\nFN:A\n" + wrap("FN:B")).single().name)
    @Test fun malformed() = assertEquals("B", readCards(wrap("FN;ENCODING=QUOTED-PRINTABLE:=ZZ") + wrap("FN:B")).single().name)
    @Test fun large() = assertNull(read("FN:A\nPHOTO;ENCODING=b:" + "AAAA".repeat(350000)).photo)
    @Test fun invalidPhoto() = assertNull(read("FN:A\nPHOTO;ENCODING=b:???").photo)
    @Test fun photo() {
        val original = card.copy(photo = byteArrayOf(1, 2, 3))
        val copy = readCards(writeCards(listOf(original))).single()
        assertEquals(original, copy)
        assertEquals(original.hashCode(), copy.hashCode())
        assertNotEquals(card, copy)
    }
}
