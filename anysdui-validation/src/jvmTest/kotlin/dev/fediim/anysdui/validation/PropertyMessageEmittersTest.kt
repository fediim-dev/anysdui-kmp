package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #741: `LenientRecovery` reads an error as "about a top-level property" from its message alone,
 * which is safe only while one place emits each of the two messages. No runtime test can see a
 * second emitter that is not yet reached, so this scans the runtime's sources.
 *
 * When it fails for an edit that adds no emitter (a comment that quotes one of the texts in code
 * form, a constant named on a new code line), reword the comment or use the constant where it is
 * defined; a new emitter needs `LenientRecovery.classify` and this test changed together.
 */
class PropertyMessageEmittersTest {

    // Both modules' common sources, from the repository root or from this module's directory.
    private val sources =
        listOf("", "../")
            .map { root ->
                listOf("anysdui-validation", "anysdui-runtime").map {
                    File("$root$it/src/commonMain/kotlin")
                }
            }
            .first { roots -> roots.all { it.isDirectory } }
            .flatMap { it.walkTopDown().filter { file -> file.extension == "kt" } }

    /**
     * File name to the number of its lines that contain [text]; comment lines are skipped when
     * [codeOnly].
     */
    private fun linesWith(text: String, codeOnly: Boolean = false): Map<String, Int> =
        sources
            .associate { file ->
                file.name to
                    file.readLines().count { line ->
                        text in line &&
                            !(codeOnly &&
                                line.trimStart().let { it.startsWith("*") || it.startsWith("/") })
                    }
            }
            .filterValues { it > 0 }

    @Test
    fun eachPropertyMessageHasOneEmitter() {
        assertTrue(sources.size >= 30, "scanned ${sources.size} files")
        // The text itself is written once, in the constant.
        assertEquals(mapOf("TreeValidation.kt" to 1), linesWith("\"Unknown property '"))
        assertEquals(
            mapOf("TreeValidation.kt" to 1),
            linesWith("\"Invalid weight for component property '"),
        )
        // Each constant starts one message.
        assertEquals(mapOf("TreeValidation.kt" to 1), linesWith("\"\$UNKNOWN_PROPERTY_PREFIX"))
        assertEquals(mapOf("TreeValidation.kt" to 1), linesWith("\"\$INVALID_WEIGHT_PREFIX"))
        // Each constant is on code lines of TreeValidation.kt (its definition and its one message)
        // and of LenientRecovery.kt (the import and its one read). UNKNOWN_PROPERTY_PREFIX has a
        // third line in TreeValidation.kt: the `startsWith` read in `CappedErrors`, which keeps the
        // path of an unknown-property error uncut so that LenientRecovery finds the key in it. It
        // is a reader, not an emitter.
        assertEquals(
            mapOf("TreeValidation.kt" to 3, "LenientRecovery.kt" to 2),
            linesWith("UNKNOWN_PROPERTY_PREFIX", codeOnly = true),
            "UNKNOWN_PROPERTY_PREFIX",
        )
        assertEquals(
            mapOf("TreeValidation.kt" to 2, "LenientRecovery.kt" to 2),
            linesWith("INVALID_WEIGHT_PREFIX", codeOnly = true),
            "INVALID_WEIGHT_PREFIX",
        )
    }
}
