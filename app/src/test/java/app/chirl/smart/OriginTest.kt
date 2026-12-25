package app.chirl.smart

import org.junit.Assert.*
import org.junit.Test

class OriginTest {
    private fun words(number: String) = originWords(originOf(number))

    @Test
    fun aNumberSaysWhereItIsFrom() {
        assertEquals("India, mobile", words("+919800000001"))
        assertEquals("India, landline", words("+912255550142"))
        assertEquals("India, landline", words("+918025550142"))
        assertEquals("India, toll-free", words("+9118005550142"))
        assertEquals("United Kingdom", words("+447700900142"))
        assertEquals("US or Canada", words("+14155550142"))
    }

    @Test
    fun nothingIsSaidWithoutProof() {
        assertNull(words("4155550142"))
        assertNull(words(""))
        assertNull(words("JM-SHOPIX-S"))
        assertNull(words("+99912345678"))
        assertNull(words("+1415555"))
        // Not a number that India gives out.
        assertEquals("India", words("+910555010142"))
    }

    @Test
    fun onlyNumbersThatTakeTextsAreAsked() {
        assertTrue(takesTexts("+919800000001"))
        assertTrue(takesTexts("+14155550142"))
        assertTrue(takesTexts("4155550142"))
        assertFalse(takesTexts("+912255550142"))
        assertFalse(takesTexts("+18005550142"))
        assertFalse(takesTexts("56767"))
        assertFalse(takesTexts(""))
        assertFalse(takesTexts("JM-SHOPIX-S"))
    }
}
