package app.brain2.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps `core` free of features: no file under `core/` may import or name a feature package. The app's resource
 * class `app.brain2.R` is allowed. Reads the sources, so it runs from the app module's folder (as Gradle runs tests).
 */
class CoreImportsTest {
    private val feature = Regex("""\bapp\.brain2\.(?!core\b|R\b|BuildConfig\b)[A-Za-z]\w*""")

    @Test fun coreNamesNoFeature() {
        val root = File("src/main/java/app/brain2/core")
        assertTrue("core sources not found from ${File(".").absolutePath}", root.isDirectory)
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().withIndex()
                .filter { (_, line) -> !line.trimStart().startsWith("*") && feature.containsMatchIn(line.substringBefore("//")) }
                .map { (i, line) -> "${f.relativeTo(root)}:${i + 1}: ${line.trim()}" }
        }.toList()
        assertEquals("core must not depend on a feature", emptyList<String>(), offenders)
    }
}
