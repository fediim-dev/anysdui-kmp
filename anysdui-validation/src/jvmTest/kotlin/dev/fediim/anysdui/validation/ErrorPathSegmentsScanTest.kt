package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #741: every path step built from an agent-chosen key must be escaped as one RFC 6901 segment
 * (`pointerSegment`, or `DataModel.encodeSegment` for data-model paths), or LENIENT recovery and
 * the agent's classifier read a key holding `/` as two. No behavioural test can see a new
 * `"$path/$key"` line that no input reaches yet, so this scans the common sources of validation and
 * runtime.
 *
 * When it fails for an edit that builds no path from an agent key (a new index, a fixed name, a
 * host-declared name), add the step to [integerSteps] or [otherSteps] with a one-line reason. When
 * the key does come from the agent, wrap it in `pointerSegment(` instead; never allowlist it.
 */
class ErrorPathSegmentsScanTest {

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

    /** Template steps that are integers, in any file. */
    private val integerSteps =
        mapOf(
            "index" to "a component or item index",
            "childIndex" to "a component index",
            "componentIndex" to "a component index",
            "parentIndex" to "a component index",
            "i" to "a loop index",
            "idx" to "a loop index",
        )

    /** File name to a whole trimmed code line, and why its steps are not agent keys. */
    private val otherSteps =
        listOf(
            Triple(
                "ThemeSpecScaleValidation.kt",
                """path = "${'$'}itemPath/${'$'}prop",""",
                "prop walks a fixed list of field names",
            ),
            Triple(
                "ThemeSpecScaleValidation.kt",
                """path = "${'$'}basePath/stateLayers/${'$'}prop",""",
                "prop walks the fixed list of state names",
            ),
            Triple(
                "BrushAndTextStyleValidation.kt",
                """path = if (path.isNotEmpty()) "${'$'}path/${'$'}coord" else coord,""",
                "coord is a fixed coordinate name",
            ),
            Triple(
                "TokenReferenceValidation.kt",
                """path = if (path.isNotEmpty()) "${'$'}path/${'$'}corner" else corner,""",
                "corner is a fixed corner name",
            ),
            Triple(
                "TreeValidation.kt",
                """path = "/components/${'$'}parentIndex/${'$'}slot${'$'}childPosition",""",
                "slot is a catalog-declared child slot; childPosition is / and an index, or empty",
            ),
            Triple(
                "ComponentPropertyValidation.kt",
                """path = "${'$'}path/condition/args/${'$'}key",""",
                "key is the fixed min or max",
            ),
            Triple(
                "ComponentPropertyValidation.kt",
                """path = "${'$'}path/event/${'$'}removedKey",""",
                "removedKey is a host-declared event key",
            ),
            Triple(
                "CallArgsTypeCheck.kt",
                """val childPath = if (path.isEmpty()) key else "${'$'}path/${'$'}key"""",
                "message text from host-schema keys, not an error path",
            ),
            Triple(
                "RoutedArgs.kt",
                """val childPath = if (path.isEmpty()) key else "${'$'}path/${'$'}key"""",
                "message text from host-schema keys, not an error path",
            ),
            Triple(
                "ModelSourceGuard.kt",
                """val path = componentIndex?.let { "/components/${'$'}it/src" } ?: "/src"""",
                "it is the component index",
            ),
            Triple(
                "RenderScope.kt",
                """return if (relativePath.isEmpty()) cleanPrefix else "${'$'}cleanPrefix/${'$'}relativePath"""",
                "a data-model path, not an error path",
            ),
            Triple(
                "RenderScope.kt",
                """if (cleanPrefix.startsWith("/")) cleanPrefix else "/${'$'}cleanPrefix"""",
                "a data-model path, not an error path",
            ),
            Triple(
                "CatalogSchemaModel.kt",
                """JsonPrimitive("#/${'$'}section/${'$'}{it.replace("~", "~0").replace("/", "~1")}")""",
                "a schema reference, escaped inline",
            ),
            Triple(
                "CatalogSchemaModel.kt",
                """JsonObject(mapOf("\${'$'}ref" to JsonPrimitive("#/\${'$'}defs/${'$'}{def.name}")))""",
                "a schema reference to a catalog-declared definition",
            ),
            Triple(
                "ComponentProperty.kt",
                """"\${'$'}ref" to JsonPrimitive("common_types.json#/\${'$'}defs/${'$'}definition"),""",
                "a schema reference; definition is one of three fixed common type names",
            ),
        )

    private val constantSteps = setOf("CreateSurface.ANYSDUI_THEME")

    private val step = Regex("""/\$(\{[^}]*\}|[A-Za-z_]\w*)""")

    private fun codeLines(file: File): List<String> =
        file
            .readLines()
            .map { it.trim() }
            .filter {
                !(it.startsWith("*") || it.startsWith("//") || it.startsWith("/*"))
            }

    private fun isAllowed(file: File, line: String, expression: String): Boolean =
        expression.startsWith("pointerSegment(") ||
            expression.startsWith("encodeSegment(") ||
            expression in integerSteps ||
            expression in constantSteps ||
            otherSteps.any { (name, code, _) -> name == file.name && code == line }

    @Test
    fun everyTemplateStepIsEscapedOrNamedAsNotAKey() {
        assertTrue(sources.size >= 30, "scanned ${sources.size} files")
        val bare = sources.flatMap { file ->
            codeLines(file).flatMap { line ->
                step
                    .findAll(line)
                    .map { it.groupValues[1].removeSurrounding("{", "}") }
                    .filterNot { isAllowed(file, line, it) }
                    .map { "${file.name}: $line" }
                    .toList()
            }
        }
        assertEquals(emptyList(), bare.distinct(), "steps built from an unescaped expression")
        // Each allowlisted line must still exist, so the list cannot rot.
        val unused = otherSteps.filter { (name, code, _) ->
            sources.none { it.name == name && code in codeLines(it) }
        }
        assertEquals(emptyList(), unused.map { it.second }, "allowlisted lines that are gone")
    }

    @Test
    fun onlyTheEscapingHelpersJoinPathsWithASlashByHand() {
        val allowedFiles = setOf("ErrorPaths.kt", "DataModel.kt", "PathInvalidation.kt")
        val hand = Regex("""\+ "/" \+|append\('/'\)""")
        val found =
            sources
                .filter { file -> codeLines(file).any { hand.containsMatchIn(it) } }
                .map { it.name }
                .toSet() - allowedFiles
        assertEquals(emptySet(), found, "files that join a path with a hand-written slash")
    }
}
