package dev.connect.app.phone

import org.junit.Assert.*
import org.junit.Test

class LineNameTest {
    @Test
    fun onlyNumberedNamesAreReplaced() {
        for (name in listOf(null, "", " ", "SIM", "SIM1", "SIM 2", "sim-1", "SIM card 1")) assertTrue("$name", plain(name))
        for (name in listOf("Jio", "Vi India", "Work", "Simba", "SIM Work")) assertFalse(name, plain(name))
    }
}
