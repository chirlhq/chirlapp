package app.chirl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Screens depend on the look files, never the other way round. */
class LookBoundaryTest {
    private val files =
        File("src/main/java/app/chirl/look").walkTopDown().filter { it.extension == "kt" }.toList()

    @Test
    fun lookKnowsNothingOfTheApp() {
        assertTrue("run from the app module", files.isNotEmpty())
        // Only the generated resources may come from outside.
        val outside = Regex("""\bapp\.chirl\.(?!look\b|R\b)\S*""")
        val found = files.flatMap { file -> outside.findAll(file.readText()).map { "${file.name}: ${it.value}" } }
        assertEquals(emptyList<String>(), found)
    }
}
