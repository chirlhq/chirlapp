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

    private fun imports(folder: String, banned: Regex) =
        File("src/main/java/app/chirl/$folder").walkTopDown().filter { it.extension == "kt" }.toList()
            .also { assertTrue(folder, it.isNotEmpty()) }
            .flatMap { file -> file.readLines().filter { banned.containsMatchIn(it) }.map { "${file.name}: $it" } }

    /** The rules are plain Kotlin, so they are tested without a phone. */
    @Test
    fun rulesKnowNothingOfAndroid() =
        assertEquals(emptyList<String>(), imports("smart", Regex("""^import (android|androidx|app\.chirl\.(look|data|model|phone|chat|sms))\.""")))

    @Test
    fun dataAndModelDrawNothing() =
        listOf("data", "model").forEach {
            assertEquals(emptyList<String>(), imports(it, Regex("""^import (androidx\.compose\.(ui|material3|foundation)|app\.chirl\.look)\.""")))
        }
}
