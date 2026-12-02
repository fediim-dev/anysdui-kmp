package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.MAX_ERROR_PATH_CHARS
import dev.fediim.anysdui.validation.validation.childPath
import dev.fediim.anysdui.validation.validation.cutPath
import dev.fediim.anysdui.validation.validation.decodePointerSegment
import dev.fediim.anysdui.validation.validation.pointerSegment
import dev.fediim.anysdui.validation.validation.rejectAgentOnlyCalls
import dev.fediim.anysdui.validation.validation.validateCallsBySchema
import dev.fediim.anysdui.validation.validation.validateCheckArgs
import dev.fediim.anysdui.validation.validation.validateFunctionCallValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * #862 part 3: a path built below a long base is cut to its first 256 characters and `…`, at every
 * step the function-call validators build.
 */
class ValidationPathTest {

    private val types = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/"

    private fun dynamic(name: String) = buildJsonObject { put("\$ref", types + name) }

    private val catalog =
        CatalogValidator.fromJsonObject(
            buildJsonObject {
                put("catalogId", "urn:test:paths")
                putJsonObject("components") {}
                putJsonObject("functions") {
                    putJsonObject("formatString") { put("returnType", "string") }
                    putJsonObject("secret") {
                        put("returnType", "string")
                        put("allowedCallers", "agentOnly")
                    }
                    putJsonObject("fn") {
                        put("returnType", "string")
                        putJsonObject("properties") {
                            putJsonObject("args") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("need") {}
                                    put("typed", dynamic("DynamicString"))
                                    putJsonObject("list") {
                                        put("type", "array")
                                        put("items", dynamic("DynamicString"))
                                    }
                                    putJsonObject("rows") {
                                        put("type", "array")
                                        putJsonObject("items") {
                                            put("type", "array")
                                            put("items", dynamic("DynamicString"))
                                        }
                                    }
                                    putJsonObject("loose") {}
                                }
                                putJsonArray("required") { add("need") }
                            }
                        }
                    }
                }
            }
        )
    private val scope =
        FunctionScope(
            catalog.catalogId,
            mapOf(catalog.catalogId to catalog),
            leaf = LeafAllowance(null),
        )

    private val nope = buildJsonObject { put("@call", "nope") }
    private val secret = buildJsonObject { put("@call", "secret") }

    private fun call(name: String, vararg args: Pair<String, JsonElement>) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
    }

    private fun fn(vararg args: Pair<String, JsonElement>) =
        call("fn", "need" to JsonPrimitive("x"), *args)

    /** One position that raises one error, with its path below the base the case is run with. */
    private class Case(
        val name: String,
        val suffix: String,
        val run: (base: String, errors: MutableList<A2uiError.Validation>) -> Unit,
    )

    private fun slot(base: String, value: JsonObject, errors: MutableList<A2uiError.Validation>) =
        catalog.validateFunctionCallValue("DynamicValue", value, "s", base, errors, scope)

    private fun walk(
        schema: JsonObject,
        value: JsonElement,
    ): (String, MutableList<A2uiError.Validation>) -> Unit = { base, errors ->
        catalog.validateCallsBySchema(schema, value, "s", base, errors, scope)
    }

    private fun invoke(value: JsonObject): (String, MutableList<A2uiError.Validation>) -> Unit =
        { base, errors ->
            slot(base, value, errors)
        }

    private val cases: List<Case> =
        listOf(
            // walkSchema
            Case(
                "a Dynamic slot under a property",
                "/k",
                walk(
                    buildJsonObject {
                        putJsonObject("properties") { put("k", dynamic("DynamicString")) }
                    },
                    buildJsonObject { put("k", nope) },
                ),
            ),
            Case(
                "a Dynamic slot under items",
                "/0",
                walk(
                    buildJsonObject {
                        put("type", "array")
                        put("items", dynamic("DynamicString"))
                    },
                    buildJsonArray { add(nope) },
                ),
            ),
            Case(
                "a call in an untyped array item",
                "/0",
                walk(buildJsonObject { put("type", "array") }, buildJsonArray { add(nope) }),
            ),
            Case(
                "a call under an item key",
                "/0/k",
                walk(
                    buildJsonObject { put("type", "array") },
                    buildJsonArray { add(buildJsonObject { put("k", nope) }) },
                ),
            ),
            // validateFunctionCallValue
            Case(
                "args that are not an object",
                "/args",
                invoke(
                    buildJsonObject {
                        put("@call", "fn")
                        put("args", 5)
                    }
                ),
            ),
            Case("an undeclared argument", "/args/zzz", invoke(fn("zzz" to JsonPrimitive(1)))),
            Case("a missing argument", "/args/need", invoke(call("fn"))),
            Case("a typed argument", "/args/typed", invoke(fn("typed" to nope))),
            Case(
                "an array-item argument",
                "/args/list/0",
                invoke(fn("list" to buildJsonArray { add(nope) })),
            ),
            Case(
                "a nested-array argument",
                "/args/rows/0/0",
                invoke(fn("rows" to buildJsonArray { add(buildJsonArray { add(nope) }) })),
            ),
            Case(
                "a call in an array item of an untyped argument",
                "/args/loose/0",
                invoke(fn("loose" to buildJsonArray { add(nope) })),
            ),
            Case(
                "a nested array in an untyped argument",
                "/args/loose/0",
                invoke(fn("loose" to buildJsonArray { add(buildJsonArray { add(1) }) })),
            ),
            Case(
                "an undeclared formatString argument",
                "/args/zzz",
                invoke(
                    call("formatString", "value" to JsonPrimitive("x"), "zzz" to JsonPrimitive(1))
                ),
            ),
            Case("a formatString without value", "/args", invoke(call("formatString"))),
            Case(
                "an invalid formatString template",
                "/args/value",
                invoke(call("formatString", "value" to JsonPrimitive("\${"))),
            ),
            Case(
                "a formatString template that is a call",
                "/args/value",
                invoke(call("formatString", "value" to nope)),
            ),
            Case(
                "an undeclared @index argument",
                "/args/zzz",
                invoke(call("@index", "zzz" to JsonPrimitive(1))),
            ),
            Case(
                "the @index offset",
                "/args/offset",
                invoke(call("@index", "offset" to nope)),
            ),
            // validateCheckArgs
            Case(
                "a check argument",
                "/k",
                { base, errors ->
                    catalog.validateCheckArgs(
                        buildJsonObject { put("k", nope) },
                        "s",
                        base,
                        errors,
                        scope,
                    )
                },
            ),
            Case(
                "a call in an array item of a check argument",
                "/k/0",
                { base, errors ->
                    catalog.validateCheckArgs(
                        buildJsonObject { put("k", buildJsonArray { add(nope) }) },
                        "s",
                        base,
                        errors,
                        scope,
                    )
                },
            ),
            // rejectAgentOnlyCalls
            Case(
                "an agentOnly call under a key",
                "/k",
                { base, errors ->
                    rejectAgentOnlyCalls(
                        buildJsonObject { put("k", secret) },
                        "s",
                        base,
                        errors,
                        scope,
                    )
                },
            ),
            Case(
                "an agentOnly call in an array under a key",
                "/k/0",
                { base, errors ->
                    rejectAgentOnlyCalls(
                        buildJsonObject { put("k", buildJsonArray { add(secret) }) },
                        "s",
                        base,
                        errors,
                        scope,
                    )
                },
            ),
            Case(
                "an agentOnly call two keys down",
                "/a/b",
                { base, errors ->
                    rejectAgentOnlyCalls(
                        buildJsonObject { put("a", buildJsonObject { put("b", secret) }) },
                        "s",
                        base,
                        errors,
                        scope,
                    )
                },
            ),
        )

    private fun cut(path: String) =
        if (path.length <= MAX_ERROR_PATH_CHARS) path else path.take(MAX_ERROR_PATH_CHARS) + "…"

    private fun pathsAt(case: Case, base: String): List<String> {
        val errors = mutableListOf<A2uiError.Validation>()
        case.run(base, errors)
        return errors.map { it.path.orEmpty() }.distinct()
    }

    @Test
    fun testPathsBelowALongBaseAreCutAfterTwoHundredFiftySixCharacters() {
        // 300 characters: every step lands past the bound. 250: the cut falls inside the steps.
        for (length in listOf(300, 250)) {
            val base = "/p" + "b".repeat(length - 2)
            for (case in cases) {
                assertEquals(
                    listOf(cut(base + case.suffix)),
                    pathsAt(case, base),
                    "${case.name}, base of $length characters",
                )
            }
        }
    }

    @Test
    fun testPathsBelowAShortBaseAreExactlyAsBefore() {
        for (case in cases) {
            assertEquals(listOf("/p" + case.suffix), pathsAt(case, "/p"), case.name)
        }
    }

    @Test
    fun testCutPathKeepsTheFirstCharactersAndNeverSplitsASurrogatePair() {
        val exact = "x".repeat(MAX_ERROR_PATH_CHARS)
        assertEquals(exact, cutPath(exact))
        assertEquals(exact + "…", cutPath(exact + "x"))
        // The 256th character is the first half of a pair: the cut drops it too.
        val paired = "x".repeat(MAX_ERROR_PATH_CHARS - 1) + "😀" + "tail"
        assertEquals("x".repeat(MAX_ERROR_PATH_CHARS - 1) + "…", cutPath(paired))
    }

    @Test
    fun testChildPathAppendsOneStepAndLeavesACutParentAsItIs() {
        assertEquals("/p/k", childPath("/p", "k"))
        assertEquals("/p/", childPath("/p", ""))
        val longStep = "s".repeat(10_000)
        assertEquals(cut("/p/$longStep"), childPath("/p", longStep))
        val cutParent = cutPath("/p" + "b".repeat(300))
        assertTrue(cutParent.endsWith("…"))
        assertEquals(cutParent, childPath(cutParent, "k"))
    }

    /** #741: a key's `~` is written `~0` and its `/` is written `~1`; decoding inverts it. */
    @Test
    fun testPointerSegmentEscapesTildeThenSlashAndDecodingInvertsIt() {
        for ((key, escaped) in
            listOf("a/b" to "a~1b", "~x" to "~0x", "~1" to "~01", "x" to "x", "~/" to "~0~1")) {
            assertEquals(escaped, pointerSegment(key), key)
            assertEquals(key, decodePointerSegment(escaped), escaped)
        }
    }

    @Test
    fun testChildPathEscapesItsStep() {
        assertEquals("/p/a~1b", childPath("/p", "a/b"))
        assertEquals("/p/~0x", childPath("/p", "~x"))
    }

    @Test
    fun testCutPathNeverEndsOnTheTildeOfAnEscape() {
        // The 256th character is the `~` of `~1`: the cut drops it, so no half escape is left.
        val path = "/" + "x".repeat(MAX_ERROR_PATH_CHARS - 2) + "~1" + "tail"
        assertEquals('~', path[MAX_ERROR_PATH_CHARS - 1])
        val cut = cutPath(path)
        assertEquals("/" + "x".repeat(MAX_ERROR_PATH_CHARS - 2) + "…", cut)
        assertTrue(ComponentIntegrity.isJsonPointer(cut.removeSuffix("…")), cut)
    }
}
