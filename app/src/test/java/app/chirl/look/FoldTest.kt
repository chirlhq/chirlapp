package app.chirl.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoldTest {
    private val book = Fold(upright = true, from = 520f, to = 520f, apart = false)
    private val table = Fold(upright = false, from = 440f, to = 448f, apart = true)

    @Test
    fun aPhoneWithoutAFoldStaysAsItIs() {
        assertNull(halves(null, 412f, 892f))
    }

    @Test
    fun theButtonsStandBesideAnUprightFoldAlsoWhenItLiesFlat() {
        assertEquals(Halves.Beside(520f, 0f, 520f), halves(book, 1040f, 892f))
        assertEquals(Halves.Beside(500f, 40f, 500f), halves(Fold(true, 500f, 540f, true), 1040f, 892f))
    }

    @Test
    fun halfFoldedOnATableTheButtonsLieBelow() {
        assertEquals(Halves.Above(440f, 8f, 444f), halves(table, 412f, 892f))
        assertNull("flat, the tray is below the middle already", halves(table.copy(apart = false), 412f, 892f))
    }

    @Test
    fun aHalfThatIsTooSmallIsNotUsed() {
        assertNull(halves(book.copy(from = 200f, to = 200f), 500f, 892f))
        assertNull("the lower half is too low", halves(table, 412f, 700f))
        assertNull("another app is in the other half", halves(Fold(true, -20f, -20f, true), 500f, 892f))
        assertNull("beyond this window", halves(Fold(true, 600f, 600f, true), 500f, 892f))
    }
}
