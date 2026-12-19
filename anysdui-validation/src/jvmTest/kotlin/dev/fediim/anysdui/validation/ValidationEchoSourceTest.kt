package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #423: a validator message repeats an agent's value or key only through the bounding helpers, and
 * no runtime test can see a message that is not yet reached, so this scans the validators' sources.
 * It fails the build on a new `got: $value`, a new `'$key'`, a `${e.message}` or any other
 * interpolation of a name in a message that no helper bounds.
 *
 * When it fails for a name that is bounded elsewhere, add it to [allowed] or
 * [allowedInterpolations] with the reason; when it fails for a message of an agent's text, pass the
 * text through `echoedValue` or `echoedId`.
 *
 * It also scans the segments of error paths: a `childPath` or `pointerSegment` call takes an
 * agent's key only through `echoedId`. When it fails, pass the key through `echoedId`, or add the
 * `file function segment` to [allowedSegments] with the reason.
 */
class ValidationEchoSourceTest {

    private val helpers = "echoedValue|echoedId|echoedList|jsonKind|jsonTypeName|foundText"

    private val gotPattern = Regex("""\bgot\b[^:'"]*[:'] *\$(?!\{(?:$helpers)\()""")
    private val quotedPattern = Regex("""'\$(\w+)'|'\$\{(?!(?:$helpers)\()[^}]*}'""")
    private val messagePattern = Regex("""\$\{\w+\.message}""")

    /** Names allowed in `'$name'`, each with the reason. */
    private val allowed =
        mapOf(
            "childId" to "cut by echoedId where it is read (TreeValidation.kt)",
            "keyword" to "a schema keyword from the host's catalog (ThemeSchemaValidation.kt:156)",
        )

    /**
     * An interpolation outside single quotes, with the name or expression it holds: not a helper
     * call.
     */
    private val interpolationPattern =
        Regex("""(?<!')\$(\w+)|(?<!')\$\{(?!(?:$helpers)\()([^}]*)}""")

    /** A line that opens the text of a message, and the line that ends it. */
    private val messageStart = Regex("""message ?=|\bfail\(|Validation\(""")
    private val messageEnd = Regex("""^\s*(surfaceId|path|detailCode|code|\))""")

    /** Names and expressions allowed in an interpolation, each with the reason. */
    private val allowedInterpolations =
        mapOf(
            "slot" to
                "a return-slot name cut from the host catalog's `\$ref` (FunctionCallValidation.kt)",
            "prop" to
                "the loop variable over a literal list of property names (ThemeSpecScaleValidation.kt)",
            "removedKey" to
                "the loop variable over REMOVED_EVENT_KEYS (ComponentPropertyValidation.kt)",
            "key" to
                "a literal width or height, or a prop the op declares (Layout and Visual modifier validation)",
            "s" to "a literal scaleX or scaleY (VisualModifierOpValidation.kt)",
            "dim" to "a literal size-bound name (LayoutModifierOpValidation.kt)",
            "coord" to "a literal x or y (LayoutModifierOpValidation.kt)",
            "kind" to "a literal colors or typography (ThemeSpecValidation.kt)",
            "propName" to "equals the literal `weight` where isWeight holds (TreeValidation.kt)",
            "type" to "`number` or `integer`, tested just before (TreeValidation.kt)",
            "shape" to "the literal boolean or number (TreeValidation.kt)",
            "twoWayStringType" to "the literal DynamicBoolean or DynamicNumber (TreeValidation.kt)",
            "parentLabel" to
                "built by the caller through echoedId or a catalog constant (TreeValidation.kt)",
            "at" to "the path text of the host's own ThemeSpec schema (ThemeSchemaValidation.kt)",
            "allowed" to "a literal set of option names (Layout modifier validation)",
            "allowedRoles" to "a literal set of role names (VisualModifierOpValidation.kt)",
            "valid" to "a literal set of option names (BrushAndTextStyleValidation.kt)",
            "idx" to "an Int index (BrushAndTextStyleValidation.kt)",
            "weight" to "an Int (ThemeSpecValidation.kt)",
            "vertexCount" to "an Int count (MeshGradientValidation.kt)",
            "minimum" to "a Double bound of the host's schema (ThemeSchemaValidation.kt)",
            "maximum" to "a Double bound of the host's schema (ThemeSchemaValidation.kt)",
            "notListed" to "an Int count (TreeValidation.kt, ComponentPropertyValidation.kt)",
            "total" to "an Int count (ThemeSpecValidation.kt)",
            "allowedFamilies.joinToString()" to
                "a literal set of font families (ThemeSpecValidation.kt)",
            "allowedStates.joinToString()" to
                "a literal set of state names (ThemeSpecComponentValidation.kt)",
            """types.joinToString(" or ")""" to
                "type names tested against SCHEMA_TYPES (ThemeSchemaValidation.kt)",
            """fontSize ?: "no number"""" to "a Double or a literal (ThemeSpecValidation.kt)",
            """lineHeight ?: "no number"""" to "a Double or a literal (ThemeSpecValidation.kt)",
            "total - MAX_THEME_SPEC_ERRORS" to "an Int count (ThemeSpecValidation.kt)",
            "layerField" to
                "a literal graphicsLayer field name the caller passes (GraphicsLayerOpValidation.kt)",
            "uniformNames" to "names from the ShaderPresets table (ShaderBrushValidation.kt)",
            "rangeText" to "a Float range from the ShaderPresets table (ShaderBrushValidation.kt)",
            "accepted" to
                "a literal description of the accepted values (GraphicsLayerOpValidation.kt)",
        )

    /** A constant by its name, or the size, length or drop count of a collection: never a text. */
    private val boundedByForm =
        Regex("""(?:[\w.]*\.)?[A-Z][A-Z0-9_]+|\w+\.(?:size|length|dropped)""")

    private fun interpolates(line: String): Boolean =
        interpolationPattern.findAll(line).any { match ->
            val name = match.groupValues[1].ifEmpty { match.groupValues[2] }
            name !in allowedInterpolations && !boundedByForm.matches(name)
        }

    /** The indexes of the lines that hold the text of a message, from its start to its end. */
    private fun messageLines(lines: List<String>): List<Int> {
        var inMessage = false
        return lines.indices.filter { index ->
            val code = lines[index].trimStart()
            if (code.startsWith("*") || code.startsWith("/")) return@filter false
            if (messageStart.containsMatchIn(code)) inMessage = true
            else if (messageEnd.containsMatchIn(code)) inMessage = false
            inMessage
        }
    }

    private fun offences(line: String): List<String> {
        val found = mutableListOf<String>()
        if (gotPattern.containsMatchIn(line)) found += "got"
        if (messagePattern.containsMatchIn(line)) found += "message"
        quotedPattern.findAll(line).forEach { match ->
            if (match.groupValues[1] !in allowed) found += "quoted"
        }
        return found
    }

    private val sources =
        listOf("", "../")
            .map { File("${it}anysdui-validation/src/commonMain/kotlin") }
            .first { it.isDirectory }
            .walkTopDown()
            .filter { it.extension == "kt" && it.parentFile.path.endsWith("validation/validation") }
            .toList()

    private fun interpolationOffences(lines: List<String>): List<Int> =
        messageLines(lines).filter { interpolates(lines[it]) }

    @Test
    fun noValidatorMessageEchoesAnAgentValueWhole() {
        assertTrue(sources.size >= 14, "scanned ${sources.size} files")
        val found = sources.flatMap { file ->
            file.readLines().withIndex().mapNotNull { (index, line) ->
                val code = line.trimStart()
                if (code.startsWith("*") || code.startsWith("/")) null
                else offences(line).takeIf { it.isNotEmpty() }?.let { "${file.name}:${index + 1}" }
            }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun noValidatorMessageInterpolatesAnUnboundedName() {
        val found = sources.flatMap { file ->
            val lines = file.readLines()
            interpolationOffences(lines).map { "${file.name}:${it + 1}" }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun theInterpolationPatternFindsAnUnboundedNameInAMessageAndNothingElse() {
        val flagged =
            listOf(
                listOf("""message = "Unknown component: ${'$'}compName","""),
                listOf("""message = "Bad ${'$'}{thing.name} here","""),
                listOf("message =", """    "Unknown component: ${'$'}compName","""),
                listOf("return fail(\"Unknown ${'$'}name\")"),
                listOf("A2uiError.Validation(", """    "Unknown ${'$'}name","""),
            )
        for (lines in flagged) assertTrue(interpolationOffences(lines).isNotEmpty(), "$lines")
        val clean =
            listOf(
                listOf("""message = "Unknown component: ${'$'}{echoedId(compName)}","""),
                listOf("""message = "Limit ${'$'}MAX_TREE_ERRORS and ${'$'}{items.size}","""),
                listOf("""message = "Slot ${'$'}slot","""),
                listOf("""message = "Role '${'$'}role'","""), // quoted names are the other pattern
                listOf("message =", """    "Item ${'$'}{echoedList(names)}","""),
                listOf("""path = "${'$'}path/${'$'}key","""), // a path is not a message
                listOf("message = x,", "surfaceId = s,", """path = "${'$'}path/c","""),
                listOf("""// message = "Unknown component: ${'$'}compName","""),
            )
        for (lines in clean) assertEquals(emptyList(), interpolationOffences(lines), "$lines")
        assertFalse(allowedInterpolations.any { it.value.isBlank() })
    }

    @Test
    fun thePatternsMatchTheUnboundedFormsAndNotTheBoundedOnes() {
        for (line in
            listOf(
                """"Expected X, got: ${'$'}value",""",
                """"Expected X, got primitive: ${'$'}x",""",
                """"Unknown color token '${'$'}strVal' for catalog",""",
                """"Unknown or missing 'type': '${'$'}type'.",""",
                """"failed decoding: ${'$'}{e.message}",""",
                """"Modifier op '${'$'}{e.message}' failed",""",
            )) {
            assertTrue(offences(line).isNotEmpty(), line)
        }
        for (line in
            listOf(
                """"Expected X, got: ${'$'}{echoedValue(value)}",""",
                """"Expected X, got '${'$'}{echoedValue(value)}'",""",
                """"Unknown color token '${'$'}{echoedId(strVal)}'",""",
                """"Expected X, got: ${'$'}{jsonKind(item)}. ${'$'}CHILD_BY_ID",""",
                """"Component '${'$'}childId' under",""",
                """"the keyword '${'$'}keyword' must",""",
                """"found: ${'$'}{foundText(propElem)}",""",
            )) {
            assertTrue(offences(line).isEmpty(), line)
        }
        assertFalse(allowed.any { it.value.isBlank() })
    }

    /** One `childPath` or `pointerSegment` call: where it is, its function, its segment. */
    private inner class SegmentSite(
        val file: String,
        val line: Int,
        val fn: String,
        val segment: String,
    ) {
        val accepted: Boolean
            get() =
                splitTopLevel(segment, "?:").all { part ->
                    val p = part.trim()
                    Regex("""echoedId\([^()]*\)(?:!!)?""").matches(p) ||
                        Regex("\"[^\"$]*\"").matches(p) ||
                        Regex("""(?:\w+(?:\[\w+])?\.)?(?:i|index)\.toString\(\)""").matches(p)
                }

        val allowKey: String
            get() = "$file $fn $segment"

        override fun toString(): String = "$file:$line $fn $segment"
    }

    /** The `file function segment` of each site that takes a name the agent did not choose. */
    private val allowedSegments: Map<String, String> =
        mapOf(
            "ErrorPaths.kt childPath step.take(MAX_ERROR_PATH_CHARS + 1)" to
                "the helper itself: it escapes the step it is given and cuts the whole path",
            "ComponentPropertyValidation.kt rejectBadReservedKeys bindingKey" to
                "the constant A2uiMessageSerializer.KEY_BINDING_PATH",
            "FunctionCallValidation.kt fail templateKey" to
                "a member of templateKeys, the literal set of formatString template keys",
            "FunctionCallValidation.kt validateArgs requiredKey" to
                "a name from the host catalog's args schema `required` list",
            "FunctionCallValidation.kt validateArgs declaredKey" to
                "a property name of the host catalog's args schema (properties[key] is non-null)",
            "FunctionCallValidation.kt walkSchema key" to
                "a property name of the host catalog's schema (properties[key] is non-null)",
            "TreeValidation.kt validateComponentImpl reqProp" to
                "a required property name of the host catalog's component definition",
            "TreeValidation.kt validateComponentImpl declaredName" to
                "a property name the host catalog's component definition declares, or checks or accessibility",
            "TreeValidation.kt validateComponentImpl unknownName" to
                "the agent's unknown property name, kept whole and unbounded on purpose: LENIENT " +
                    "recovery decodes the path back to the key it drops (LenientRecovery.kt:83-87); " +
                    "the message is bounded",
            "CompositionValidation.kt nestedChildEdges slot" to
                "a property name of the host catalog's component definition",
            "CompositionValidation.kt collectChildEdges key" to
                "a property name of the host catalog's nested schema (properties[key] is non-null)",
        )

    private val pathCall = Regex("""\b(childPath|pointerSegment)\(""")
    private val funPattern = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[^(=\n]*\.)?(\w+)\s*\(""")

    /** [text] cut at each top-level [separator], by ()[]{} depth, across lines. */
    private fun splitTopLevel(text: String, separator: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c in "([{") depth++
            else if (c in ")]}") depth--
            else if (depth == 0 && text.startsWith(separator, i)) {
                parts += text.substring(start, i)
                i += separator.length
                start = i
                continue
            }
            i++
        }
        parts += text.substring(start)
        return parts
    }

    /** The text of the arguments of the call whose `(` ends just before [from]. */
    private fun callArguments(text: String, from: Int): List<String> {
        var depth = 0
        var end = from
        while (end < text.length) {
            val c = text[end]
            if (c in "([{") depth++
            else if (c in ")]}") {
                if (depth == 0) break
                depth--
            }
            end++
        }
        return splitTopLevel(text.substring(from, end), ",").map { it.trim() }
    }

    private fun pathSegmentSites(file: String, text: String): List<SegmentSite> =
        pathCall
            .findAll(text)
            .mapNotNull { match ->
                val offset = match.range.first
                val lineStart = text.lastIndexOf('\n', offset - 1) + 1
                val code =
                    text
                        .substring(
                            lineStart,
                            text.indexOf('\n', offset).let { if (it < 0) text.length else it },
                        )
                        .trimStart()
                if (code.startsWith("*") || code.startsWith("/")) return@mapNotNull null
                if (Regex("""\bfun\s+$""").containsMatchIn(text.substring(0, offset)))
                    return@mapNotNull null
                val args = callArguments(text, match.range.last + 1)
                val segment = args.getOrNull(if (match.groupValues[1] == "childPath") 1 else 0)
                if (segment.isNullOrEmpty()) return@mapNotNull null
                val fn =
                    funPattern
                        .findAll(text)
                        .takeWhile { it.range.first < offset }
                        .lastOrNull()
                        ?.groupValues
                        ?.get(1) ?: "-"
                SegmentSite(file, text.substring(0, offset).count { it == '\n' } + 1, fn, segment)
            }
            .toList()

    private fun pathSegmentOffences(file: String, text: String): List<String> =
        pathSegmentSites(file, text).filter { !it.accepted }.map { it.toString() }

    private fun allowKeyOf(offence: String): String = offence.replaceFirst(Regex(""":\d+ """), " ")

    @Test
    fun noErrorPathTakesAnAgentKeyUnbounded() {
        val found =
            sources
                .flatMap { pathSegmentOffences(it.name, it.readText()) }
                .filter { allowKeyOf(it) !in allowedSegments }
        assertEquals(emptyList(), found)
    }

    @Test
    fun theSegmentPatternFindsARawKeyInAPathAndNothingElse() {
        val d = "${'$'}"
        val flagged =
            mapOf(
                "fun at(base: String, key: String) = childPath(base, key)" to
                    listOf("X.kt:1 at key"),
                "fun f() {\n  childPath(\n    path,\n    key,\n  )\n}" to listOf("X.kt:2 f key"),
                "fun f() = \"${d}path/${d}{pointerSegment(key)}\"" to listOf("X.kt:1 f key"),
                "fun f() {\n  if (a) \"${d}path/${d}{pointerSegment(key)}\"\n  else pointerSegment(key)\n}" to
                    listOf("X.kt:2 f key", "X.kt:3 f key"),
                "fun f() = childPath(childPath(path, \"args\"), key)" to listOf("X.kt:1 f key"),
                "fun f() = childPath(out, echoedId(k) ?: k)" to listOf("X.kt:1 f echoedId(k) ?: k"),
                "fun f() = childPath(p, echoedId(a)!! + key)" to
                    listOf("X.kt:1 f echoedId(a)!! + key"),
            )
        for ((text, expected) in flagged) {
            assertEquals(expected, pathSegmentOffences("X.kt", text), text)
        }
        val clean =
            listOf(
                "fun f() = childPath(base, echoedId(key)!!)",
                "fun f() = pointerSegment(echoedId(name)!!)",
                "fun f() = childPath(path, \"args\")",
                "fun f() = childPath(path, index.toString())",
                "fun f() = childPath(out, echoedId(steps[i].key) ?: steps[i].index.toString())",
                "internal fun childPath(parent: String, step: String): String = x",
                "// childPath(base, key)",
                " * [pointerSegment] of key",
            )
        for (text in clean) assertEquals(emptyList(), pathSegmentOffences("X.kt", text), text)
        assertFalse(allowedSegments.any { it.value.isBlank() })
        val used =
            sources
                .flatMap { file -> pathSegmentSites(file.name, file.readText()) }
                .filter { !it.accepted }
                .map { it.allowKey }
                .toSet()
        assertEquals(emptyList(), allowedSegments.keys.filter { it !in used })
        // An allow-list entry names the host's variable, so the agent's key in the same function
        // is still flagged.
        for ((file, fn) in
            listOf(
                "FunctionCallValidation.kt" to "validateArgs",
                "TreeValidation.kt" to "validateComponentImpl",
            )) {
            val raw =
                pathSegmentOffences(file, "fun $fn() = childPath(path, key)") +
                    pathSegmentOffences(file, "fun $fn() = childPath(path, propName)")
            assertEquals(2, raw.count { allowKeyOf(it) !in allowedSegments }, "$file $fn")
        }
    }
}
