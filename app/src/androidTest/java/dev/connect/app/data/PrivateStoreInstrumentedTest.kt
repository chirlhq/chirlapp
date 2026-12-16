package dev.connect.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivateStoreInstrumentedTest {
    @Test
    fun keystoreBackedValuesRoundTripAcrossInstancesAndCanBeRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val firstStore = PrivateStore(context)
        val secondStore = PrivateStore(context)
        val key = "instrumentation-${System.currentTimeMillis()}"
        val value = "sensitive local value"

        try {
            firstStore.write(key, value)
            assertEquals(value, secondStore.read(key))
            secondStore.remove(key)
            assertNull(firstStore.read(key))
        } finally {
            firstStore.remove(key)
        }
    }
}
