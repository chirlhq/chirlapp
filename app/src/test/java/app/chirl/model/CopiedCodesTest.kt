package app.chirl.model

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CopiedCodesTest {
    private class Memory(var saved: Map<String, Long> = emptyMap()) : CopiedStore {
        var broken = false

        override fun read() = if (broken) error("locked") else saved

        override fun write(copied: Map<String, Long>) {
            if (broken) error("locked")
            saved = copied
        }
    }

    private fun TestScope.codes(store: CopiedStore) = CopiedCodes(backgroundScope, store, StandardTestDispatcher(testScheduler))

    @Test
    fun aCopyIsRememberedAndTheLastOneCounts() = runTest {
        val store = Memory(mapOf("a" to 1))
        val codes = codes(store)
        codes.mark("b", 2)
        assertEquals(2L, codes.all.value["b"])
        runCurrent()
        codes.mark("b", 9)
        runCurrent()
        assertEquals(mapOf("a" to 1L, "b" to 9L), store.saved)
        assertEquals(store.saved, codes(store).also { runCurrent() }.all.value)
    }

    @Test
    fun aStoreThatCannotBeReadIsNotOverwritten() = runTest {
        val store = Memory(mapOf("a" to 1)).apply { broken = true }
        val codes = codes(store)
        codes.mark("b", 2)
        runCurrent()
        assertEquals(mapOf("a" to 1L), store.saved)
        store.broken = false
        codes.mark("c", 3)
        runCurrent()
        assertEquals(mapOf("a" to 1L, "b" to 2L, "c" to 3L), store.saved)
    }

    @Test
    fun onlyTheNewestAreKept() = runTest {
        val store = Memory()
        val codes = codes(store)
        for (i in 1L..310L) codes.mark("k$i", i)
        runCurrent()
        assertEquals(300, store.saved.size)
        assertEquals(11L, store.saved.values.min())
    }
}
