package app.chirl.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    @Test
    fun threeTapsComeBackToNormal() {
        assertEquals(Speed.Faster, Speed.Normal.next())
        assertEquals(Speed.Slower, Speed.Faster.next())
        assertEquals(Speed.Normal, Speed.Slower.next())
    }

    @Test
    fun theWordsAreTrue() {
        assertEquals(1f, Speed.Normal.rate)
        assertTrue(Speed.Faster.rate > 1f)
        assertTrue(Speed.Slower.rate in .5f..<1f)
    }

    @Test
    fun anUnknownNamePlaysAsRecorded() {
        assertEquals(Speed.Faster, Speed.of("Faster"))
        assertEquals(Speed.Normal, Speed.of("Double"))
        assertEquals(Speed.Normal, Speed.of(""))
    }
}
