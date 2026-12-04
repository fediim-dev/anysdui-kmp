package dev.fediim.anysdui.runtime

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #827: the message of an `A2uiError.Surface`, `Validation` or `FunctionCall` repeats an agent's
 * text only through the bounding helpers. This scans the main sources of runtime, agent and
 * validation (not `.../validation/validation/`, which `ValidationEchoSourceTest` covers) and fails
 * on a `$name` or `${expr}` in a message that is not a helper call, a constant or count, or an
 * entry in [allowed].
 *
 * When it fails for a name that is bounded elsewhere, add it to [allowed] with the count of its
 * occurrences and the reason; when it fails for an agent's text, pass the text through `echoedId`
 * or `echoedText`. It also fails on an entry whose count no longer matches.
 *
 * False negatives: a message argument that is a bare variable or a non-helper call; a `"..." + raw`
 * concatenation with a non-literal operand; a positional `A2uiError.Surface(` or `FunctionCall(`
 * message inside `.../validation/validation/`, which is excluded here and not seen by
 * `ValidationEchoSourceTest`'s `messageStart` (there is none today); a template that starts with a
 * helper call and goes on with raw text (`${echoedId(a) + raw}`); a `'"'` char literal, which the
 * string scanner does not model; and `A2uiError` sites in modules not scanned here, such as
 * `anysdui-transport-ktor` (bounded today through `diagnosticText` or counts).
 */
class A2uiErrorEchoSourceTest {

    private val helperCall =
        Regex(
            """(?:echoedId|echoedText|echoedValue|echoedList|echoed|sanitizeForPrompt|""" +
                """sanitizePathForPrompt|jsonKind|jsonTypeName|foundText)\(.*""",
            RegexOption.DOT_MATCHES_ALL,
        )

    /** A constant by its name, or the size, length or drop count of a collection: never a text. */
    private val boundedByForm =
        Regex("""(?:[\w.]*\.)?[A-Z][A-Z0-9_]+|\w+\.(?:size|length|dropped)""")

    private val errorCall = Regex("""\bA2uiError\.(Surface|Validation|FunctionCall)\(""")

    /** `File.kt expression` to the count of its occurrences and the reason it is bounded. */
    private val allowed: Map<String, Pair<Int, String>> =
        mapOf(
            "SurfaceHost.kt policy.componentName" to
                (1 to "the host's own policy component name (SurfaceHost.kt:306)"),
            "SurfaceHost.kt policy.maxConcurrentModels" to
                (1 to "an Int limit of the host's policy (SurfaceHost.kt:307)"),
            "SurfaceHost.kt total" to (1 to "an Int count (SurfaceHost.kt:338)"),
            "SurfaceHost.kt max" to (1 to "an Int limit (SurfaceHost.kt:338)"),
            "SurfaceHost.kt subject" to
                (1 to "a literal ledger subject (SurfaceHost evaluationLedger, renderLedger)"),
            "SurfaceHost.kt maxSurfaces" to (1 to "an Int limit (SurfaceHost.kt:552)"),
            "SurfaceHost.kt maxModelBytes" to (1 to "an Int limit (SurfaceHost.kt:576)"),
            "SurfaceHost.kt messageKind" to
                (1 to "a literal message kind (SurfaceHost.kt:722, :816)"),
            "SurfaceHost.kt reason" to
                (2 to
                    "bounded at DataModel.kt:176 or a literal at SurfaceState.kt:267 (SurfaceHost.kt:1160, :1176)"),
            "ModelSourceGuard.kt message" to
                (1 to
                    "a host verdict whose texts use echoedId or numbers (ModelSourcePolicy.kt:64-132)"),
            "AgentMessageValidator.kt limits.maxMessagesPerResponse" to
                (1 to "an Int limit (AgentMessageValidator.kt:163)"),
            "AgentMessageValidator.kt errors.size - listed.size" to
                (1 to "an Int count (AgentMessageValidator.kt:239)"),
            "AgentMessageValidator.kt limits.maxSurfaces" to
                (1 to "an Int limit (AgentMessageValidator.kt:266)"),
            "AgentMessageValidator.kt total" to
                (1 to "an Int count (AgentMessageValidator.kt:332)"),
            "AgentMessageValidator.kt max" to (1 to "an Int limit (AgentMessageValidator.kt:332)"),
            "AgentMessageValidator.kt reason" to
                (1 to "a literal reason (AgentMessageValidator.kt:446, literals at :452-461)"),
            "ComponentIntegrity.kt maxDepth" to
                (2 to "an Int limit (ComponentIntegrity.kt:82, :162)"),
            "ComponentIntegrity.kt more" to
                (2 to "a count built at :108 and :215 (ComponentIntegrity.kt:113, :220)"),
            "ComponentIntegrity.kt field" to
                (1 to "a schema field path built through echoedId (ComponentIntegrity.kt:210-214)"),
            "ComponentIntegrity.kt path" to
                (1 to "built through echoedId (ComponentIntegrity.kt:226-231)"),
            "ComponentIntegrity.kt subject" to
                (1 to "built through echoed (ComponentIntegrity.kt:250-252)"),
        )

    private val root =
        listOf(".", "..").map { File(it) }.first { File(it, "anysdui-validation/src").isDirectory }

    private val scanned: List<File> =
        listOf("anysdui-runtime", "anysdui-agent", "anysdui-validation")
            .map { File(root, "$it/src") }
            .flatMap { src ->
                src.listFiles { f -> f.isDirectory && f.name.endsWith("Main") }.orEmpty().toList()
            }
            .flatMap { it.walkTopDown().filter { f -> f.extension == "kt" }.toList() }

    private fun isExcludedValidationRoot(file: File): Boolean =
        file.invariantSeparatorsPath.let {
            it.contains("/runtime/validation/") || it.contains("/validation/validation/")
        }

    private val sources: List<File> = scanned.filterNot(::isExcludedValidationRoot)

    /** [text] cut at each top-level comma, by ()[]{} depth, ignoring brackets inside strings. */
    private fun splitArguments(text: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var inString = false
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && inString) {
                i += 2
                continue
            }
            if (c == '"') inString = !inString
            else if (inString) Unit
            else if (c in "([{") depth++
            else if (c in ")]}") depth--
            else if (depth == 0 && c == ',') {
                parts += text.substring(start, i)
                start = i + 1
            }
            i++
        }
        parts += text.substring(start)
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** The text of the arguments of the call whose `(` ends just before [from]. */
    private fun callArguments(text: String, from: Int): List<String> {
        var depth = 0
        var inString = false
        var end = from
        while (end < text.length) {
            val c = text[end]
            if (c == '\\' && inString) {
                end += 2
                continue
            }
            if (c == '"') inString = !inString
            else if (inString) Unit
            else if (c in "([{") depth++
            else if (c in ")]}") {
                if (depth == 0) break
                depth--
            }
            end++
        }
        return splitArguments(text.substring(from, end))
    }

    /** The message argument of a call to [kind]: `message =`, else position 0 or 1. */
    private fun messageArgument(kind: String, args: List<String>): String? =
        args.firstOrNull { it.startsWith("message =") || it.startsWith("message=") }
            ?: args.getOrNull(if (kind == "Validation") 0 else 1)

    /** The name or expression of each `$name` and `${expr}` in [message]. */
    private fun templates(message: String): List<String> {
        val found = mutableListOf<String>()
        var i = 0
        while (i < message.length) {
            if (message[i] != '$' || i + 1 >= message.length) {
                i++
                continue
            }
            if (message[i + 1] == '{') {
                var depth = 1
                var j = i + 2
                while (j < message.length && depth > 0) {
                    if (message[j] == '{') depth++ else if (message[j] == '}') depth--
                    j++
                }
                found += message.substring(i + 2, j - 1).trim()
                i = j
            } else {
                val name = Regex("""\w+""").matchAt(message, i + 1)
                if (name != null) found += name.value
                i += 1 + (name?.value?.length ?: 0)
            }
        }
        return found
    }

    /** `File.kt expression` of each template in a message that no helper or form bounds. */
    private fun unbounded(fileName: String, text: String): List<String> =
        errorCall
            .findAll(text)
            .filterNot { match ->
                val lineStart = text.lastIndexOf('\n', match.range.first - 1) + 1
                val code = text.substring(lineStart, match.range.first).trimStart()
                code.startsWith("*") || code.startsWith("/")
            }
            .flatMap { match ->
                val args = callArguments(text, match.range.last + 1)
                val message =
                    messageArgument(match.groupValues[1], args) ?: return@flatMap emptyList()
                templates(message)
                    .filterNot { helperCall.matches(it) || boundedByForm.matches(it) }
                    .map { "$fileName $it" }
            }
            .toList()

    @Test
    fun noA2uiErrorMessageInterpolatesAnUnboundedName() {
        assertTrue(sources.size >= 100, "scanned ${sources.size} files")
        assertTrue(scanned.any(::isExcludedValidationRoot), "no file was excluded by the filter")
        val found =
            sources.flatMap { unbounded(it.name, it.readText()) }.groupingBy { it }.eachCount()
        val unexpected = found.filter { (key, count) -> allowed[key]?.first != count }
        val stale = allowed.filter { (key, entry) -> found[key] != entry.first }
        assertEquals(
            emptyMap(),
            unexpected,
            "offences not in the allow-list, or with another count",
        )
        assertEquals(emptyList(), stale.keys.toList(), "allow-list entries that no longer match")
    }

    @Test
    fun theScanFindsAnUnboundedNameInAMessageAndNothingElse() {
        val d = "${'$'}"
        val flagged =
            listOf(
                "A2uiError.Validation(message = \"Unknown ${d}name\", surfaceId = s)",
                "A2uiError.Validation(\n    message = \"Bad ${d}{thing.name} here\",\n    path = p,\n)",
                "A2uiError.Validation(\"Unknown ${d}name\", s)",
                "A2uiError.Surface(s, \"Unknown ${d}name\")",
                "A2uiError.FunctionCall(s, \"a, b ${d}name\")",
            )
        for (text in flagged) assertTrue(unbounded("X.kt", text).isNotEmpty(), text)
        val clean =
            listOf(
                "A2uiError.Validation(message = \"Unknown ${d}{echoedId(name)}\", surfaceId = s)",
                "A2uiError.Validation(message = \"Limit ${d}MAX_TREE_ERRORS and ${d}{items.size}\")",
                "A2uiError.Surface(s, \"Theme ${d}{CreateSurface.ANYSDUI_THEME}\")",
                "A2uiError.Validation(message = \"Kind ${d}{jsonKind(v)}\", path = \"${d}path/c\")",
                "A2uiError.Surface(\"${d}surfaceId\", \"fixed\")",
                "A2uiError.Validation(message = reason, surfaceId = s)",
                "// A2uiError.Validation(message = \"Unknown ${d}name\")",
                " * A2uiError.Validation(message = \"Unknown ${d}name\")",
            )
        for (text in clean) assertEquals(emptyList(), unbounded("X.kt", text), text)
        assertFalse(allowed.any { it.value.second.isBlank() })
    }
}
