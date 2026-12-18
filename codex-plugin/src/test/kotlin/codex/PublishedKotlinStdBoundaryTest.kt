package codex

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Publication guard for issue #5 (rollout): `codex-plugin` published the
 * workspace BOM platform (its `kotlin-stdlib 2.5.0` constraint) and the
 * transitive `kotlin-stdlib` of `codebase-plugin`, which made a Gradle 9.9.4 +
 * Kotlin 2.4.21 `build.gradle.kts` consumer fail at plugin load. The BOM is
 * build-time only and the stdlib transitives are excluded.
 */
class PublishedKotlinStdBoundaryTest {
    private val build = File(System.getProperty("user.dir")).resolve("build.gradle.kts").readText()

    @Test
    fun `the workspace BOM is build-time only, never published`() {
        assertTrue(build.contains("compileOnly(platform("), "the workspace BOM must stay compileOnly (issue #5)")
        assertFalse(build.contains("implementation(platform("), "publishing the BOM leaks its kotlin-stdlib constraint")
    }

    @Test
    fun `codebase-plugin does not drag a Kotlin stdlib into consumers`() {
        assertTrue(
            build.contains("exclude(group = \"org.jetbrains.kotlin\", module = \"kotlin-stdlib\")"),
            "codebase-plugin's kotlin-stdlib transitive must be excluded (issue #5)",
        )
    }
}
